# VIBECODED APP WITH CLINE THAT USED A FEW MILLION TOKENS AND DOESNT WORK


# SliceStitch

Remove a horizontal slice from an image and get the rest stitched back together —
perfect for screenshots: pick a screenshot of a comment thread, mark one comment,
and the comments above and below it are joined into a single new image.

## What it does

1. **Pick an image** — from the system gallery (photo picker) or from any file
   browser (`Browse files`).
2. **Mark the slice** — the editor shows the image with two draggable horizontal
   lines. The cut always spans the **full image width** (the left/right edges are
   fixed to the image ends; only the two horizontal lines move, exactly as
   intended). Shaded band = what will be removed. Pinch to zoom for pixel-accurate
   placement, drag anywhere else to pan, double-tap to reset the view. A live
   mini-preview shows the stitched output while you drag.
3. **Stitch** — everything above the top line and below the bottom line is
   concatenated into one bitmap (top part + bottom part, nothing else changes).
4. **Output** — preview the result, **Save to gallery** (stored as PNG in
   `Pictures/SliceStitch`), **Share** via any app, or **Keep editing this result**
   to remove another slice from the stitched output iteratively.

## Tech

- Kotlin + Jetpack Compose (Material 3), single Activity, no XML layouts.
- `ActivityResultContracts.PickVisualMedia` (gallery) and `OpenDocument` (files).
- EXIF-aware bitmap decoding with a ~20 MP pixel budget for OOM safety.
- Stitching is pure `Canvas`/`Bitmap` slicing on a background dispatcher.
- Saves via `MediaStore` and shares via `FileProvider` — **no storage permissions
  required anywhere**.
- minSdk 26, target/compile SDK 35, AGP 8.7.3, Kotlin 2.0.21, Compose BOM 2024.12.01.

## Build

### Android Studio
Open the `SliceStitch` folder, let Gradle sync, then Run ▶.

### Command line
```bash
cd SliceStitch
./gradlew :app:assembleDebug
# APK: app/build/outputs/apk/debug/app-debug.apk
```

`local.properties` (not committed) must point `sdk.dir` at your Android SDK, e.g.:
```
sdk.dir=/home/you/Android/Sdk
```

## Notes / limitations

- Images above ~20 MP are downsampled once at load time to keep memory safe.
- Output is PNG (lossless — chosen because screenshots/text benefit most).
- The in-progress edit is kept across rotation (ViewModel) but not across process
  death; simply re-pick the image.
