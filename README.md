# April Tag Generator

An Android app that displays AprilTag / ArUco fiducial markers on screen at a
selectable frame rate, for testing computer-vision pipelines.

Point a camera at the phone and your detector should:

1. **Identify the marker** being displayed (family + tag ID are selectable), and
2. **Detect a frozen camera feed** — if the camera (or its capture pipeline)
   freezes, everything on screen that should be changing stops changing in
   the captured frames.

## Freeze-detection aids

All of these update once per displayed frame, at the selected frame rate:

- **Bouncing ball** — a red ball moves horizontally and bounces vertically
  below the tag. Its position is a pure function of the frame counter, so
  consecutive frames always differ.
- **Binary frame counter** — a row of 16 black/white squares encoding the
  frame number (MSB first, wraps every 65536 frames). A CV program can read
  the exact frame number without OCR and check that it keeps advancing.
- **Toggling corner square** — the top-left corner flips black/white every
  frame, so even a single-pixel check catches a freeze.
- **Frame counter text** — frame number, target fps, and measured fps are
  shown under the counter row.
- **Optional alternating tag ID** — when enabled, the displayed marker
  alternates ID, ID+1, ID, ID+1 … every frame, so a frozen feed is obvious
  from the marker detection itself.

## Controls

- **Tag family** — AprilTag 36h11, 25h9, 16h5; ArUco 4x4_50, 5x5_100,
  6x6_250, 7x7_1000.
- **Tag ID** — type a number or use Prev/Next; clamped to the family's range.
- **Frame rate** — 1, 2, 5, 10, 15, 24, 30, 60, 120, 144, 170, or 185 fps. Frame pacing uses
  `Choreographer` with frame-time accumulation, and the app also requests
  the display mode whose refresh rate is closest to the selection. The
  measured fps is shown on screen.
- **Tag size** — slider, 20–100% of screen width.
- **Alternate tag ID each frame** — see above (default off).
- **Maximum brightness** — forces full screen brightness for easier detection.
- **Play/Pause**, **Fullscreen** (immersive), **Reset frame**.
- The screen is kept on while running. Tap the marker area to show/hide the
  controls.

## Supported families

| Family          | IDs       | Source |
|-----------------|-----------|--------|
| AprilTag 36h11  | 0–586     | AprilRobotics/apriltag `tag36h11.c` |
| AprilTag 25h9   | 0–34      | AprilRobotics/apriltag `tag25h9.c` |
| AprilTag 16h5   | 0–29      | AprilRobotics/apriltag `tag16h5.c` |
| ArUco 4x4_50    | 0–49      | OpenCV `predefined_dictionaries.hpp` |
| ArUco 5x5_100   | 0–99      | OpenCV `predefined_dictionaries.hpp` |
| ArUco 6x6_250   | 0–249     | OpenCV `predefined_dictionaries.hpp` |
| ArUco 7x7_1000  | 0–999     | OpenCV `predefined_dictionaries.hpp` |

AprilTag rendering follows `apriltag_to_image()` from the official library
(white outer ring, black border, white data cells for set bits, bit order
MSB-first over the family's `bit_x`/`bit_y` positions). ArUco rendering
follows OpenCV's `generateImageMarker()` (black border, set bits are white
cells, row-major MSB-first within each dictionary byte), plus a white quiet
zone. See the comments in `AprilTagData.kt`, `ArucoData.kt`, and
`TagFamily.kt` for details.

## Building

### GitHub Actions (no local setup)

Every push to `main` (or a manual run via *Actions → Build debug APK → Run
workflow*) builds a debug APK and uploads it as the **`app-debug`** artifact.
Download it from the workflow run page and install it on the phone
(`adb install app-debug.apk`, or copy it over and open it).

### Android Studio / local Gradle

This repo intentionally has **no Gradle wrapper** (the wrapper jar is a
binary). To build locally, either:

- open the project in Android Studio and let it generate/use its own Gradle,
  or
- install Gradle 8.9+ and JDK 17, then run `gradle assembleDebug`
  (you can generate a wrapper afterwards with `gradle wrapper`).

Requirements: JDK 17, Android SDK platform 35. `minSdk` 26, `targetSdk` 35.
The app has no external runtime dependencies — framework `Activity` plus a
custom Canvas view.

## Known limits

- **Display refresh caps the real rate.** The app paces updates at the
  selected fps, but the panel can only show new frames at its refresh rate
  (typically 60/90/120 Hz; some gaming phones go to 144/165/185 Hz). Selecting
  185 fps on a 60 Hz panel still only shows 60 distinct frames per second;
  the on-screen measured fps shows what is actually being achieved. Some
  phones also drop to a lower refresh rate to save power.
- **Camera exposure / rolling shutter.** At higher frame rates, a camera
  with a long exposure may blend two displayed frames (ghosting), and a
  rolling-shutter sensor can capture the top and bottom of the screen from
  different frames. For crisp per-frame captures, use a short camera
  exposure and a display fps comfortably below the camera fps — or match
  them deliberately if that is what you are testing.
- **Long runs on OLED.** Enable **OLED dark mode**: the background and UI go
  black and the tag's white cells become grey (brightness set by the
  **Tag brightness in OLED mode** slider, 10–100%), so far fewer pixels are lit
  (less power, less burn-in) while the marker keeps black-on-light contrast
  for detection. The optional **slow pixel shift** orbits the tag by a few
  pixels over 10 minutes to spread burn-in further; leave it off if the
  camera measures marker pose. For 12+ hour runs also prefer the lowest
  brightness your camera still detects reliably at, and keep the phone
  plugged in with bypass charging if available.
- **Brightness / moiré.** Screen pixel grids can moiré at some distances;
  max brightness and a slight defocus or angle usually help detection.
- The binary counter wraps every 65536 frames (≈18 minutes at 60 fps,
  ≈18 hours at 1 fps).

## Consistent debug signing (in-place updates)

By default each GitHub Actions runner generates a fresh debug key, so a new
APK cannot install over the previous one. To sign every CI debug build with
the same key:

1. Generate a keystore once, locally (or reuse an existing debug keystore):

   ```
   keytool -genkeypair -v -keystore debug.keystore -alias androiddebugkey \
     -keyalg RSA -keysize 2048 -validity 10000 \
     -storepass android -keypass android \
     -dname "CN=Android Debug,O=Android,C=US"
   ```

2. Base64-encode it and add it as a repository secret
   (Settings -> Secrets and variables -> Actions):

   - `DEBUG_KEYSTORE_BASE64` — output of `base64 -w0 debug.keystore`
     (PowerShell: `[Convert]::ToBase64String([IO.File]::ReadAllBytes("debug.keystore"))`)
   - `DEBUG_KEYSTORE_PASSWORD` — keystore password
   - `DEBUG_KEY_ALIAS` — key alias
   - `DEBUG_KEY_PASSWORD` — key password

3. In `.github/workflows/build.yml`, decode the keystore before the build
   step and pass the variables to Gradle:

   ```yaml
      - name: Decode debug keystore
        env:
          DEBUG_KEYSTORE_BASE64: ${{ secrets.DEBUG_KEYSTORE_BASE64 }}
        run: echo "$DEBUG_KEYSTORE_BASE64" | base64 -d > "$RUNNER_TEMP/debug.keystore"

      - name: Build debug APK
        env:
          DEBUG_KEYSTORE_FILE: ${{ runner.temp }}/debug.keystore
          DEBUG_KEYSTORE_PASSWORD: ${{ secrets.DEBUG_KEYSTORE_PASSWORD }}
          DEBUG_KEY_ALIAS: ${{ secrets.DEBUG_KEY_ALIAS }}
          DEBUG_KEY_PASSWORD: ${{ secrets.DEBUG_KEY_PASSWORD }}
        run: gradle assembleDebug --stacktrace
   ```

`app/build.gradle` picks these up automatically; without them, local builds
use the default local debug key. The first build signed with the new key
still requires uninstalling the old app once; after that, updates install
in place. Never commit the keystore or its passwords to the repo.
