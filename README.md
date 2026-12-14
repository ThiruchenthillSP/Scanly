# Scanly – Android document scanner

Native Android app (Kotlin, Jetpack Compose, CameraX, OpenCV, ML Kit). Fully offline, no accounts, no server.

## Build
1. Install **Android Studio** (Koala or newer) with Android SDK 35.
2. `File > Open` this folder and let Gradle sync (it generates the Gradle wrapper and downloads dependencies).
3. Plug in a phone (USB debugging on) and press **Run**. Or `Build > Build APK(s)`.

Min SDK 29 (Android 10). Camera needs a real device; the emulator camera will not give useful scans.

## How the speed / sharpness / accuracy goals are handled
- **In-app camera** (CameraX `ImageCapture`, `MINIMIZE_LATENCY`, highest available 4:3 resolution). The system camera app is never launched.
- **Shutter does not wait for processing.** The JPEG is saved, then edge detection, warping, filtering and thumbnailing run on a background queue, so the next page can be shot immediately.
- **Auto-capture** only fires when all four hold: corners stable, gyroscope below the shake threshold, centre sharpness (Laplacian variance) near the recent best, and the previous page has been removed or changed. This is what avoids blurry and duplicate shots on long documents.
- **Edge detection** (`scan/EdgeDetector.kt`) runs four independent segmentations (luminance Canny, per-channel Canny, background-colour distance, Otsu), builds quad candidates from each, scores them on edge support / corner angles / parallelism / area, then refines corners with `cornerSubPix`. Corners can be corrected in the crop screen with edge handles and a magnifier.

## Features
Scan modes: Batch (auto), Single, ID card (front+back on one A4 page), Book (splits a spread into two pages), Whiteboard, QR/barcode.
Editing: auto/manual crop, 8 filters (Magic, B&W, Gray, Lighten, No shadow, Sharpen, Eco ink, Original), brightness/contrast, rotate, apply-to-all.
Markup: pen, highlighter, text, saved signature, watermark.
Documents: search (names + OCR text), favourites, folders, trash, grid/list, sort, rename, reorder, duplicate, delete, multi-select.
OCR (on-device): Latin, Devanagari, Chinese, Japanese, Korean.
Export: PDF (A4/Letter/fit, 3 quality levels), images, save to Downloads / gallery, print, share text.
Import: images from gallery, PDF pages.
Other: app lock (biometric / device PIN), light/dark theme.

## Not included (be aware)
PDF password protection, searchable (text-layer) PDF, Word/Excel export, handwriting removal, cloud sync/backup, collaboration, in-app translation, Tamil OCR (ML Kit has no Tamil model).
