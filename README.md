# SmarterScale

*Let's make that smart scale a little less dumb*

This is a simple app that reads weighing scale numbers using your phone camera (OCR),
and writes them to [Android Health Connect](https://health.google/health-connect-android/).

> This fork ([imediax/SmarterScale](https://github.com/imediax/SmarterScale), based on
> [drinkcat/SmarterScale](https://github.com/drinkcat/SmarterScale)) adds support for the
> **Fitbit Aria** blue dot-matrix display alongside the original **Fitbit Aria Air** 7-segment display.

Interested? Download and install the [apk](https://github.com/imediax/SmarterScale/releases/download/v1.3/smarterscale-v1.3.apk).
*(You will need to authorize installing apps from "Unknown Sources", the flow on your
particular Android flavor may vary. If you previously installed an upstream release from
`drinkcat/SmarterScale`, uninstall it first before installing this fork's APK because it is signed with a different key.)*

## What's new in v1.3

- **Fitbit Aria (blue dot-matrix LCD) OCR (`AriaDotMatrixCore.java`)**:
  - **Blue-excess color extraction**: Uses `B - R` channel separation (`b >= 80`, adaptive threshold `max(55, round(maxB * 0.42))`) so bright white glass reflections, scratches, and the silver circular bezel are ignored instead of swamping grayscale thresholding.
  - **Overexposed LED core recovery**: Recovers white-clipped LED dot centers when surrounded by blue glow in at least 3 of 4 cardinal directions.
  - **Automatic tilt deskew (`±25°`)**: Uses an aliasing-free two-pass horizontal projection-energy search to straighten handheld overhead shots before segmentation.
  - **Multi-band & dot-matrix segmentation**: Isolates the primary digit band, skips outer upper progress-arc pills/icons, merges intra-digit column gaps (for sharp/unbloomed dots), and splits overly wide segments merged by LED bloom.
  - **Template matching & validation**: Classifies digits `0`–`9` via `16×28` Gaussian-blurred zero-normalized cross-correlation (ZNCC) templates matched to the Fitbit Aria dot-matrix font and detects the decimal dot `.` directly. Strict `^\d{1,3}\.\d$` (`1.0..500.0`) validation rejects tare (`0.0`), body fat (`22.5%`), and text screens (`SENSING`, `ERR`, `GUEST`).
  - **Faster consensus**: Locks after `> 5` matching frames (within the 30-frame buffer) for dot-decimal Aria readings so weights lock in before the scale cycles to body fat `%`, while keeping the `> 10` frame consensus for 7-segment displays.
- **Scale mode selector & persisted preferences (`Digitizer.java`, `MainActivity.kt`, `main_menu.xml`)**:
  - Added a `Scale: Auto` (default) / `Scale: Fitbit Aria (dots)` / `Scale: 7-segment (Aria Air)` radio group to the `...` menu. `Auto` detects blue dot-matrix digits on the RGBA frame and automatically falls back to the 7-segment grayscale pipeline when none are present.
  - Persists both `displayMode` and weight `unit` (`kg`/`lb`) across restarts.
  - Updated the on-screen help prompt (`strings.xml`) to reflect framing for both display types.
- **Health Connect improvements (`SmarterHealthConnect.kt`)**:
  - Explicitly attaches `Metadata(recordingMethod = Metadata.RECORDING_METHOD_MANUAL_ENTRY)` when inserting `WeightRecord`.
  - Shows the saved weight and unit in the confirmation toast (e.g., `"Recorded 67.6 kg to Health Connect!"`).
- **Stability & unit tests**:
  - Prevents double-dotting readings that already contain a decimal point (`MainActivity.kt`).
  - Cleans up OpenCV `Mat` ownership/release using `try/finally` blocks so caller-owned frames are never double-released.
  - Added JVM unit tests in `AriaDotMatrixCoreTest.java` covering digits `0`–`9`, rotations (`±15°`), upper progress-arc pills, glare, white-clipped dot cores, 3-channel RGB buffers, and non-weight screen rejections.

## Usage

To use the app, follow these steps:
 1. Step on scale, wait for a reading.
 2. Open SmarterScale app on your phone.
 3. Point at the number, keeping it straight:
    - Frame the number inside the red box (for 7-segment displays, pinch to zoom so digits sit between the inner and outer red rectangles; zoom level is remembered across readouts).
    - You might want to get your phone closer to the ground for a better reading, e.g. hold it at arm's length.
    - Open the `...` menu to switch `Unit: kg` / `Unit: lb` or force `Scale: Auto`, `Scale: Fitbit Aria (dots)`, or `Scale: 7-segment (Aria Air)`.
 4. Once the number is recognized, press "Submit" (or enable "Automatically submit" in the menu).
 5. This writes the weight to the Android Health Connect API, which can then be read by apps such as Google Fit or Google Health / Fitbit.
    - **Note for Google Health / Fitbit / Google Fit users**: Make sure **Weight (Read)** access is enabled for your target app under **Android Settings → Health Connect → App permissions** so it pulls the weight entries written by Smarter Scale.

Or in video form (original 7-segment flow), takes less than 10 seconds:

![video](docs/sample-flow.webp)

## Background

I have a smart scale that is supposed to be able to connect via Bluetooth, but the connection often fails,
so I was looking for a simplified flow to record the weight (that doesn't require Bluetooth, or buying
a new scale...).

The original flow is supposed to look like this:
 1. Step on scale, wait for weight to be measured (the display blinks and holds the measured wait).
 2. Open scale app
 3. Press on "+" then "Weight" (that steps wasn't necessary at some point in the past?).
 4. Wait at this screen, and hope that it automatically connects to the scale (in my experience this often fails).
 5. Press submit.

As you can see, the flow isn't _that_ different from what SmarterScale does, and in my (limited) experience, SmarterScale is more reliable.

## Supported hardware

- **Fitbit Aria** (original Wi-Fi scale with circular blue dot-matrix backlit LCD): supported in `Auto` and `Fitbit Aria (dots)` modes.
- **Fitbit Aria Air** (Bluetooth scale with large, spaced 7-segment LCD): supported in `Auto` and `7-segment (Aria Air)` modes.

You're welcome to try it out on other scales, and report how it works.

If it does not work properly, it would be awesome if you can enable **Debug mode** in the
menu, and then press **Save images (debug)**, then share the images in a
[github issue](https://github.com/imediax/SmarterScale/issues/new). But please be aware
that the tracker is public, so _PLEASE_ upload images of fake weights (e.g. add a large
item on the scale, or press with one leg, etc.).

## More technical background

Depending on the selected scale mode (`Auto` tries Fitbit Aria dot detection first and falls back to 7-segment when no blue dots are present), SmarterScale uses one of two OpenCV / computer vision pipelines:

### Fitbit Aria (blue dot-matrix LCD)
1. Crop the centered `72%` RGBA ROI (downscaled to at most `480×480`) and score blue excess (`B - R`), ignoring glass glare and bezel reflections.
2. Recover saturated white LED cores surrounded by blue glow and deskew tilted shots (`±25°`) via two-pass projection-energy maximization.
3. Segment horizontal bands (ignoring outer upper progress-arc pills), merge intra-digit column gaps or split bloom-merged digits, and match `16×28` blurred patches against Fitbit Aria dot-matrix templates using ZNCC.
4. Validate `^\d{1,3}\.\d$` (`1.0..500.0`) and lock once `> 5` frames in the last 30 frames agree.

### Fitbit Aria Air / 7-segment displays
1. Threshold the grayscale ROI (`medianBlur`, local `adaptiveThreshold`, X-kernel morphological opening).
2. Look for horizontal and vertical segments (assuming enough gap between segments).
3. Group segments into digits and decode 7-segment signatures (`DIGITMAP`).
4. Lock once `> 10` frames in the last 30 frames agree (inserting a decimal point before the last digit for `XX.Y` readouts).

Caveats/limitations:
 - 7-segment mode does not extract the decimal dot position and assumes `XX.Y` format (Fitbit Aria dot-matrix mode detects `.` explicitly and validates `^\d{1,3}\.\d$`).
 - Supports `kg` and `lb` unit selection in the menu (`Unit: kg` / `Unit: lb`).
 - Computer vision thresholds/templates are tuned for Fitbit Aria and Fitbit Aria Air displays and *may* need adjustment for other scales.
 - AI? I wonder if the code could be more reliable if we had smarter digit detection.
   I considered using [ML Kit Text Recognition v2](https://developers.google.com/ml-kit/vision/text-recognition/v2)
   but that doesn't seem to support 7-segment displays, and I didn't want to use an online
   solution (e.g. [Cloud Vision API](https://cloud.google.com/vision/docs/ocr)), as this
   has other issues (privacy, cost, etc.).

### What about openScale?

I even tried to understand if I could add support for my Fitbit Aria Air in
[openScale](https://github.com/oliexdev/openScale), but sadly the data appears to be
[encrypted](https://github.com/oliexdev/openScale/issues/1105). And even if I could add support,
this may not have helped, as I'm not sure if the connectivity(?) issues with my scale
would be fixed with another app.
