# Sticker Creator

Android 16 (API 36) app that turns photos of paper drawings into stickers: cutout with a
transparent background, smooth line art / high-contrast / color modes, tone & color controls,
a white sticker border and presets. It also has a **scan mode** that stacks many frames into
one cleaner image.

## Build

Requires JDK 17+ and the Android SDK (platform 36). On this machine:

```bash
export JAVA_HOME="$LOCALAPPDATA/Programs/Temurin-21"
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

`local.properties` points at `%LOCALAPPDATA%/Android/Sdk`. Opening the folder in Android Studio also works.

## How it works

| Stage | Where | What |
|---|---|---|
| Paper light correction | `image/PaperIllumination.kt` (CPU, OpenCV) | Finds white paper, interpolates the light falling on it (glare-robust), divides it out in linear light: removes shadows, gradients, color cast. |
| Cutout | `image/Segmentation.kt` | Ink = dark or saturated; gaps in the outline are bridged (distance-transform closing, fast for any radius); paper connected to the lasso edge becomes transparent, everything enclosed by the outline stays. |
| Border | `Segmentation.border` | Distance transform → round, anti-aliased offset. |
| Look | `image/StickerShader.kt` (GPU, AGSL) | Temperature/tint, exposure, shadows/highlights, contrast, saturation, hue, mode (color / high contrast / line art), compositing over the border. Rendered off-screen by `GpuRenderer`, so preview = export. |
| Scan mode | `scan/` | See below. |

### Projects

Every photo, import or scan is a project (`scan/Project.kt`): reference image, aligned extra
shots, stack checkpoint (+ backup), current source image, editor state and selection mask.
"Add shots" in the editor and Scan mode both stack more shots onto the same project; the
editor's selection tells alignment and the paper-light estimate where the drawing is.

### Editor

- Selection = automatic cutout (optional) + a list of operations, each New / Add / Remove:
  Tap (whole drawing), Lasso, Polygon (straight lines), Brush (Paint / Elements / White space /
  Refine). Refine judges each pixel on the raw ink (no gap closing), so it reaches narrow corners.
  Lasso and polygon are "smart" by default (keep only the drawing inside the loop).
- The mask is computed on its own fully light-corrected copy: Tone/Color/Ink settings never
  change it. Each ink-dependent step (tap, smart lasso, element/white space/refine brush,
  outline cleanup) can get its own Sensitivity / Close gaps right after it was added.
- Outline cleanup: keeps what neutral dark outlines enclose plus all dark strokes; removes
  color splats outside, narrow paper slivers and non-dark crumbs.
- Border: Fill slits (closing of the sticker shape) and Fill inside (enclosed holes).
- Undo/redo = snapshots of settings + operations; export replays them at full resolution.
- Two-finger pan/zoom; preview backgrounds (light/dark checker, moving stripes, pure R/G/B);
  "Show removed area in red" view rendered by the shader; before/after compare bar.
- New photos and imports go through a crop/rotate step first ("Fit drawing" suggests a crop).

### Detail burst (`scan/BurstStacker.kt`, `ui/burst/`)

Hold the phone still; 8–20 frames are taken back to back (saved as JPEGs immediately). The
sharpest frame is upscaled (up to 2x, max 3600 px); every other frame is aligned onto it
(homography + dense flow) and resampled once from its own pixels onto that finer grid. Natural
hand tremor means the frames sample between each other's pixels, so the average recovers detail
and removes noise (multi-frame super-resolution). Motion-blurred frames are skipped. The result
is gravity angle-corrected and becomes the project's high-resolution reference.

### Remove glare (`scan/RobustStack.kt`)

1. **Reference**: a burst result, single photo or import (undistorted, gravity-rectified).
2. **Shots** with the light moved: each is undistorted (bicubic) → ORB + RANSAC homography →
   dense optical flow (DIS, lighting-normalized, smoothed, used only if it lowers the error) →
   **one** bicubic resampling → paper flat-field. Kept compactly in native memory (as many as
   fit ~360 MB; beyond that the best-weighted ones).
3. Per pixel: the lower median of all shots' brightness is the anchor. The reference stays
   wherever it is not the bright outlier, so its detail is kept; where it is (glare), it is
   replaced (feathered) by the mean of the shots that are not glare at that spot.
4. source.jpg remembers which shots it was computed from, so reopening is instant.

## Status / next steps

- Not yet tested on a device.
- Ideas: brush to fix the mask by hand, zoom/pan in the editor, manual 4-corner perspective
  for drawings that aren't lying flat, WebP/WhatsApp sticker-pack export, R8 for release.
