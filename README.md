# SmartMedia Compressor (Android / Java)

A starter Android Studio project for Android 12+ that receives images/videos through Android's Share menu, previews the selected media, compresses locally, and lets the user save a separate compressed file or attempt an in-place replacement.

## Open in Android Studio
1. Extract the ZIP.
2. Open the `SmartMediaCompressor` folder in Android Studio.
3. Allow Gradle sync and install the Android SDK Platform 35 if prompted.
4. Run on an Android 12+ device.

## Current features
- Android Sharesheet support for `ACTION_SEND` with `image/*` and `video/*`.
- `ACTION_SEND_MULTIPLE` support currently opens the first shared item and informs the user.
- In-app file picker using Storage Access Framework.
- Image preview and JPEG quality compression.
- Video preview and H.264/AAC re-encoding through AndroidX Media3 Transformer.
- Compressed preview, size comparison, discard, Save As.
- Explicit confirmation before attempting to replace the source.

## Important limitations / safety
- A shared `content://` URI is not guaranteed to be writable. Many file managers grant read access only. The Replace button tries to open the same URI in write/truncate mode and reports failure if the provider denies it. Android cannot guarantee overwrite of arbitrary shared files.
- For reliable replacement, a future iteration should add a SAF "choose original file for replacement" flow and handle MediaStore write-consent (`MediaStore.createWriteRequest`) for media owned by other apps.
- Image compression currently converts the output to JPEG. Transparency is not preserved, and original EXIF metadata (camera date/GPS/orientation) is not copied. Use Save As for testing; back up important originals before attempting replacement.
- Video re-encoding can sometimes produce a larger file, depending on the source. The app shows the resulting size so the user can discard it.
- Batch processing is not implemented yet; multiple-share currently opens only the first item.
- This is a starter project, not a production-tested release. Test with copies of media first.

## Share flow
Files app -> select image/video -> Share -> SmartMedia Compressor.

## Dependencies
AndroidX AppCompat, Activity, ExifInterface, and Media3 Transformer.
