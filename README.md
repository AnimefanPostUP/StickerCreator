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

### Scan mode (multi-frame)

1. **Reference**: one full shot. It is lens-undistorted (Camera2 calibration, or the camera's
   hardware correction when available) and **perspective-corrected from gravity** (IMU) into a
   top-down view, assuming the paper lies flat.
2. **Frames**: captured automatically whenever gyro and accelerometer say the phone is still.
   Move the light and tilt the phone between shots.
3. Each frame: undistort → ORB + RANSAC homography onto the reference → per-tile phase-correlation
   refinement on detailed tiles (smooth displacement field) → paper flat-field → stack.
4. **Stack**: running sums only (like a sensor accumulating light): a plain average plus a
   glare-rejecting soft minimum; the soft-min value is used only where glare was present.
5. **Detail mode** (toggle): every frame is weighted per pixel by local sharpness, so close-ups
   of parts of the drawing add detail where they are sharper than the reference.
6. **Checkpoints** every 3 frames (`stack.bin`, previous one kept as `stack.bin.prev`); sessions
   can be resumed from the home screen.

## Status / next steps

- Not yet tested on a device.
- Ideas: brush to fix the mask by hand, zoom/pan in the editor, manual 4-corner perspective
  for drawings that aren't lying flat, WebP/WhatsApp sticker-pack export, R8 for release.
