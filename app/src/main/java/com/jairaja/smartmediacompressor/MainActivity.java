package com.jairaja.smartmediacompressor;

import android.app.Activity;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.provider.MediaStore;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.VideoView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.media3.common.MediaItem;
import androidx.media3.transformer.Composition;
import androidx.media3.common.MimeTypes;
import androidx.media3.transformer.EditedMediaItem;
import androidx.media3.transformer.ExportException;
import androidx.media3.transformer.ExportResult;
import androidx.media3.transformer.Transformer;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Locale;

public class MainActivity extends AppCompatActivity {
    private static final int REQ_REPLACE = 41;
    private Uri sourceUri;
    private String mimeType = "";
    private File compressedFile;
    private boolean isVideo;
    private int quality = 85;

    private TextView fileName, originalInfo, resultInfo, qualityLabel, placeholder;
    private ImageView imagePreview, resultImage;
    private VideoView videoPreview, resultVideo;
    private Button compressButton, replaceButton, saveAsButton, discardButton;

    private final ActivityResultLauncher<String[]> openFile =
            registerForActivityResult(new ActivityResultContracts.OpenDocument(), uri -> {
                if (uri != null) {
                    getContentResolver().takePersistableUriPermission(uri,
                            Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    loadSource(uri);
                }
            });

    private final ActivityResultLauncher<String> createFile =
            registerForActivityResult(new ActivityResultContracts.CreateDocument("application/octet-stream"),
                    uri -> {
                        if (uri != null && compressedFile != null) copyCompressedTo(uri);
                    });

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        bindViews();

        chooseButton().setOnClickListener(v -> openFile.launch(new String[]{"image/*", "video/*"}));
        findViewById(R.id.qualitySeek).setOnClickListener(v -> {});
        SeekBar seek = findViewById(R.id.qualitySeek);
        seek.setProgress(75);
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean user) {
                quality = Math.max(10, Math.min(100, p + 10));
                qualityLabel.setText("Quality: " + quality + "%");
            }
            @Override public void onStartTrackingTouch(SeekBar s) {}
            @Override public void onStopTrackingTouch(SeekBar s) {}
        });

        compressButton.setOnClickListener(v -> compress());
        replaceButton.setOnClickListener(v -> replaceOriginal());
        saveAsButton.setOnClickListener(v -> {
            if (compressedFile != null) createFile.launch(defaultOutputName());
        });
        discardButton.setOnClickListener(v -> discardResult());

        handleIncomingIntent(getIntent());
    }

    private Button chooseButton() { return findViewById(R.id.chooseButton); }

    private void bindViews() {
        fileName = findViewById(R.id.fileName);
        originalInfo = findViewById(R.id.originalInfo);
        resultInfo = findViewById(R.id.resultInfo);
        qualityLabel = findViewById(R.id.qualityLabel);
        placeholder = findViewById(R.id.previewPlaceholder);
        imagePreview = findViewById(R.id.imagePreview);
        videoPreview = findViewById(R.id.videoPreview);
        resultImage = findViewById(R.id.resultImage);
        resultVideo = findViewById(R.id.resultVideo);
        compressButton = findViewById(R.id.compressButton);
        replaceButton = findViewById(R.id.replaceButton);
        saveAsButton = findViewById(R.id.saveAsButton);
        discardButton = findViewById(R.id.discardButton);
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIncomingIntent(intent);
    }

    private void handleIncomingIntent(Intent intent) {
        if (intent == null) return;
        Uri incoming = null;
        String action = intent.getAction();
        if (Intent.ACTION_SEND.equals(action)) {
            if (android.os.Build.VERSION.SDK_INT >= 33)
                incoming = intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri.class);
            else incoming = intent.getParcelableExtra(Intent.EXTRA_STREAM);
        } else if (Intent.ACTION_SEND_MULTIPLE.equals(action)) {
            if (android.os.Build.VERSION.SDK_INT >= 33) {
                java.util.ArrayList<Uri> list = intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri.class);
                if (list != null && !list.isEmpty()) incoming = list.get(0);
            } else {
                java.util.ArrayList<Uri> list = intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
                if (list != null && !list.isEmpty()) incoming = list.get(0);
            }
            if (incoming != null) Toast.makeText(this,
                    "This starter version opens the first shared file. Batch processing is planned next.",
                    Toast.LENGTH_LONG).show();
        }
        if (incoming != null) loadSource(incoming);
    }

    private void loadSource(Uri uri) {
        clearResult();
        sourceUri = uri;
        mimeType = getContentResolver().getType(uri);
        if (mimeType == null) mimeType = "";
        isVideo = mimeType.startsWith("video/");
        String name = queryName(uri);
        long size = querySize(uri);
        fileName.setText(name);
        originalInfo.setText("Original size: " + humanSize(size) + "   •   " + mimeType);
        placeholder.setVisibility(View.GONE);
        imagePreview.setVisibility(View.GONE);
        videoPreview.setVisibility(View.GONE);
        if (isVideo) {
            videoPreview.setVisibility(View.VISIBLE);
            videoPreview.setVideoURI(uri);
            videoPreview.setOnPreparedListener(mp -> {
                mp.setVolume(0f, 0f);
                videoPreview.start();
            });
        } else {
            try (InputStream in = getContentResolver().openInputStream(uri)) {
                Bitmap bitmap = BitmapFactory.decodeStream(in);
                if (bitmap == null) throw new IllegalStateException("Unsupported image");
                imagePreview.setImageBitmap(bitmap);
                imagePreview.setVisibility(View.VISIBLE);
            } catch (Exception e) {
                Toast.makeText(this, "Cannot preview this file: " + e.getMessage(), Toast.LENGTH_LONG).show();
            }
        }
        compressButton.setEnabled(true);
    }

    private void compress() {
        if (sourceUri == null) return;
        compressButton.setEnabled(false);
        resultInfo.setText("Compressing…");
        new Thread(() -> {
            try {
                File out = new File(getCacheDir(), "compressed_" + System.currentTimeMillis()
                        + (isVideo ? ".mp4" : ".jpg"));
                if (isVideo) runOnUiThread(() -> startVideoTranscode(out));
                else {
                    try (InputStream in = getContentResolver().openInputStream(sourceUri)) {
                        Bitmap bitmap = BitmapFactory.decodeStream(in);
                        if (bitmap == null) throw new IllegalStateException("Could not decode image");
                        try (FileOutputStream fos = new FileOutputStream(out)) {
                            bitmap.compress(Bitmap.CompressFormat.JPEG, quality, fos);
                            fos.flush();
                        }
                        bitmap.recycle();
                    }
                    runOnUiThread(() -> showCompressed(out));
                }
            } catch (Exception e) {
                runOnUiThread(() -> {
                    compressButton.setEnabled(true);
                    resultInfo.setText("Compression failed: " + e.getMessage());
                });
            }
        }).start();
    }

    private void startVideoTranscode(File out) {
        try {
            Transformer transformer = new Transformer.Builder(this)
                    .setVideoMimeType(MimeTypes.VIDEO_H264)
                    .setAudioMimeType(MimeTypes.AUDIO_AAC)
                    .addListener(new Transformer.Listener() {
                        @Override public void onCompleted(Composition composition, ExportResult exportResult) {
                            showCompressed(out);
                        }
                        @Override public void onError(Composition composition, ExportResult exportResult,
                                                      ExportException exportException) {
                            compressButton.setEnabled(true);
                            resultInfo.setText("Video compression failed: " + exportException.getMessage());
                        }
                    }).build();
            EditedMediaItem editedItem = new EditedMediaItem.Builder(MediaItem.fromUri(sourceUri)).build();
            transformer.start(editedItem, out.getAbsolutePath());
        } catch (Exception e) {
            compressButton.setEnabled(true);
            resultInfo.setText("Video compression failed: " + e.getMessage());
        }
    }

    private void showCompressed(File file) {
        compressedFile = file;
        resultInfo.setText("Compressed size: " + humanSize(file.length()) +
                "   •   Saved " + savingsPercent(querySize(sourceUri), file.length()));
        if (isVideo) {
            resultVideo.setVisibility(View.VISIBLE);
            resultVideo.setVideoURI(Uri.fromFile(file));
            resultVideo.setOnPreparedListener(mp -> {
                mp.setVolume(0f, 0f);
                resultVideo.start();
            });
        } else {
            Bitmap bmp = BitmapFactory.decodeFile(file.getAbsolutePath());
            resultImage.setImageBitmap(bmp);
            resultImage.setVisibility(View.VISIBLE);
        }
        boolean safeContainerMatch = isVideo ? "video/mp4".equalsIgnoreCase(mimeType)
                : "image/jpeg".equalsIgnoreCase(mimeType) || "image/jpg".equalsIgnoreCase(mimeType);
        replaceButton.setEnabled(safeContainerMatch);
        if (!safeContainerMatch) replaceButton.setText("Replace unavailable for this format");
        else replaceButton.setText("Replace original");
        saveAsButton.setEnabled(true);
        discardButton.setEnabled(true);
        compressButton.setEnabled(true);
    }

    private void replaceOriginal() {
        if (compressedFile == null || sourceUri == null) return;
        new androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle("Replace original?")
                .setMessage("This will attempt to overwrite the selected file. The original is not backed up by this app. Continue only if you have another copy of important media.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Replace", (d, w) -> {
                    try {
                        String mode = "rwt";
                        try (OutputStream out = getContentResolver().openOutputStream(sourceUri, mode);
                             InputStream in = new java.io.FileInputStream(compressedFile)) {
                            if (out == null) throw new IllegalStateException("Provider did not allow writing");
                            byte[] buffer = new byte[64 * 1024];
                            int n;
                            while ((n = in.read(buffer)) != -1) out.write(buffer, 0, n);
                            out.flush();
                        }
                        Toast.makeText(this, "Original replaced successfully", Toast.LENGTH_LONG).show();
                        discardResult();
                        loadSource(sourceUri);
                    } catch (Exception e) {
                        Toast.makeText(this, "This file manager did not grant write access. Use Save as new file or choose the original through a writable document provider. Details: " + e.getMessage(), Toast.LENGTH_LONG).show();
                    }
                }).show();
    }

    private void copyCompressedTo(Uri destination) {
        try (InputStream in = new java.io.FileInputStream(compressedFile);
             OutputStream out = getContentResolver().openOutputStream(destination, "w")) {
            if (out == null) throw new IllegalStateException("Cannot write destination");
            byte[] buffer = new byte[64 * 1024];
            int n;
            while ((n = in.read(buffer)) != -1) out.write(buffer, 0, n);
            out.flush();
            Toast.makeText(this, "Compressed file saved", Toast.LENGTH_LONG).show();
        } catch (Exception e) {
            Toast.makeText(this, "Save failed: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private String defaultOutputName() {
        String base = queryName(sourceUri);
        int dot = base.lastIndexOf('.');
        if (dot > 0) base = base.substring(0, dot);
        return base + "_compressed" + (isVideo ? ".mp4" : ".jpg");
    }

    private void discardResult() {
        clearResult();
        resultInfo.setText("Compressed result: —");
        compressButton.setEnabled(sourceUri != null);
    }

    private void clearResult() {
        if (compressedFile != null && compressedFile.exists()) compressedFile.delete();
        compressedFile = null;
        resultImage.setImageDrawable(null);
        resultImage.setVisibility(View.GONE);
        resultVideo.stopPlayback();
        resultVideo.setVisibility(View.GONE);
        replaceButton.setEnabled(false);
        saveAsButton.setEnabled(false);
        discardButton.setEnabled(false);
    }

    private String queryName(Uri uri) {
        try (Cursor c = getContentResolver().query(uri, null, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (i >= 0) return c.getString(i);
            }
        } catch (Exception ignored) {}
        return uri.getLastPathSegment() == null ? "Selected media" : uri.getLastPathSegment();
    }

    private long querySize(Uri uri) {
        try (Cursor c = getContentResolver().query(uri,
                new String[]{OpenableColumns.SIZE}, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int i = c.getColumnIndex(OpenableColumns.SIZE);
                if (i >= 0 && !c.isNull(i)) return c.getLong(i);
            }
        } catch (Exception ignored) {}
        return -1;
    }

    private String humanSize(long bytes) {
        if (bytes < 0) return "Unknown";
        if (bytes < 1024) return bytes + " B";
        return String.format(Locale.US, "%.2f MB", bytes / (1024.0 * 1024.0));
    }

    private String savingsPercent(long original, long result) {
        if (original <= 0) return "size comparison unavailable";
        double pct = (1.0 - (double) result / original) * 100.0;
        return String.format(Locale.US, "%.1f%% size reduction", pct);
    }
}
