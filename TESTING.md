# Testing

xAgent CV 1.0, tested on December 6, 2026.

This file lists what was run, on what, and what came out. Numbers are copied from the logs.
Where something was not checked, it says so.

## Summary

| Area | Where | Result |
| --- | --- | --- |
| Notebook, all cells | Linux desktop, Python 3.12, CPU | Ran top to bottom, 0 cell errors. Not run inside Colab itself (see below). |
| `assembleDebug`, `assembleRelease` (R8), `lint` | Linux desktop | Pass. Lint: 0 errors, 5 warnings (explained below). |
| Unit tests | JVM | 129 of 129 pass. |
| Tests with the real models | **Pixel 8a** | 17 of 17 pass. |
| Tests with the real models | Emulator (x86_64) | 17 of 17 pass. |
| Signed release APK starts and loads the models | **Pixel 8a** | Pass. No crash, no link error. |
| Thread count 2, 3, 4 | **Pixel 8a** | 4 is fastest for both models. Default stays 4. |
| Thermal status override | **Pixel 8a** (log) and emulator (screen) | Pass. |
| Screens, camera, file picker, themes, font size | Emulator | Pass. |
| Screens and Live camera on the phone itself | Pixel 8a | **Not checked.** The phone's screen was locked during testing. |

## Test devices

**Google Pixel 8a (real phone).** Read from the phone with `adb shell getprop` and
`/proc/meminfo`, not assumed:

| Property | Value |
| --- | --- |
| `ro.product.model`, `ro.product.device` | Pixel 8a, akita |
| `ro.soc.model` | Tensor G3 |
| CPU cores | 9 (4 at 1.70 GHz, 4 at 2.37 GHz, 1 at 2.91 GHz) |
| `MemTotal` | 7,754,796 kB (the "8 GB" model) |
| `ro.product.cpu.abilist` | arm64-v8a |
| Screen (`wm size`, `wm density`) | 1080 x 2400, 420 dpi |
| Android | 17 (API 37), build CP3A.261005.005 |
| Page size (`getconf PAGE_SIZE`) | 4096 |

**Emulator.** Android Emulator on the desktop, Pixel 8a device profile, Android 17 (API 37),
x86_64, Google Play system image with 16 KB pages. Emulator numbers say nothing about the
speed of a phone and are listed separately.

## Pixel 8a results

### How these were measured

- The tests ran with the **debug build** (`PipelineInstrumentedTest`, started with
  `am instrument`), with the phone's **screen off and locked**. Android put the test process
  in the `foreground` CPU set, which on this phone is cores 0 to 7. The fastest core (core 8,
  2.91 GHz) is only given to the app on screen, so these times were measured **without** it.
- Thermal status was 0 (none) for every run. Battery temperature went from 27.4 to 30.2 °C.
  Battery 35%, charging over USB.
- Model files: `yolo.pt` 9,839,315 bytes, `smolvlm.pte` 348,382,080 bytes.
- Not measured: times inside the app with the screen on (Live mode), frame rate of the camera
  preview, battery drain, and behaviour during long runs.

### Thread count

Both runtimes were set to the same thread count. Two rounds, in the order 2, 3, 4, 4, 3, 2.
YOLO: 3 warm-up runs, then the median of 10 runs on `bus.jpg` (preprocess + model + decode
and NMS). VLM: one run per image, prompt "What is in this image?" (81 prompt tokens with the
image), 24 new tokens.

| Threads | YOLO median, round 1 / 2 | VLM first token (bus.jpg) | VLM total, 24 tokens (bus.jpg) | VLM total, 24 tokens (zidane.jpg) |
| --- | --- | --- | --- | --- |
| 2 | 266 ms / 269 ms | 2571 ms / 2329 ms | 3514 ms / 3279 ms | 3141 ms / 3077 ms |
| 3 | 194 ms / 201 ms | 1805 ms / 1939 ms | 2674 ms / 2819 ms | 2417 ms / 2476 ms |
| **4** | **168 ms / 166 ms** | **1482 ms / 1474 ms** | **2384 ms / 2378 ms** | **2233 ms / 2309 ms** |

4 threads was the fastest in every column of both rounds. The app default (4 for both) is
unchanged. The setting is on the Prompt and Actions screen.

### Stage times at 4 threads

| Stage | Time |
| --- | --- |
| YOLO preprocess (letterbox to 640 x 640) | 4 ms |
| YOLO model | 160 to 163 ms |
| YOLO decode + NMS | 1 to 2 ms |
| YOLO total (median of 10) | 166 to 168 ms |
| VLM image encoder (`vision_encoder`) | 1308 to 1748 ms |
| VLM first token (image encoder + prompt pass), 81-token prompt | 1474 to 1912 ms |
| VLM, each further token | about 39 ms (23 tokens in about 0.9 s) |
| Full pipeline on `bus.jpg`, default prompt, one-action answer | first token 1501 to 1798 ms, total 1983 to 2274 ms |

The ranges are the lowest and highest of three runs at 4 threads (the full test run and the
two benchmark rounds).

The first YOLO call after loading is slower (model 475 to 501 ms).

### Loading and memory

| What | Value | Conditions |
| --- | --- | --- |
| Load tokenizer / YOLO / VLM | 425 to 562 ms / 338 to 397 ms / 591 to 643 ms | test process, files already in the file cache |
| Load tokenizer / YOLO / VLM | 843 ms / 2216 ms / 4529 ms | release app, first load after copying, app behind the lock screen (cores 0 to 3 only) |
| Process memory before loading | 18 MB total PSS | release app |
| Process memory after loading both models | 679 MB total PSS (625 MB native) | release app, `XAgentMemory` log |
| Same, `dumpsys meminfo` a few seconds later | 696 MB total PSS, 821 MB RSS | release app |
| Free device memory before / after loading | 2981 MB / 2399 MB | release app |
| Process memory after running both models and decoding a 64 MP photo | 915 to 920 MB total PSS | test process (debug build) |

The target of "near 2 GB or less" holds with a wide margin in these runs. Memory after a VLM
run inside the release app was not measured (it needs the app on screen).

### Tests with the real models (`PipelineInstrumentedTest`)

17 of 17 pass on the Pixel 8a (30 seconds for the whole class).

| Test | What it proves | From the phone's log |
| --- | --- | --- |
| `a0_tokenizer_matchesTheHuggingFaceVectors_onAndroid` | The Kotlin tokenizer gives the same ids as the Hugging Face tokenizer | 23 reference vectors match |
| `a1_yolo_findsTheBusAndThePeople_likeTheNotebook` | The `.pt` file runs in PyTorch Mobile and finds what the notebook found | output `[1, 84, 8400]`; bus 0.90, person 0.85, 0.85, 0.84, 0.56 (notebook: 0.91, 0.86, 0.85, 0.83, 0.53) |
| `a2_yolo_timing` | Timing | see above |
| `b1_pngAndWebpDecodeAndDetect` | PNG and WebP files | pass |
| `b2_exifRotationIsApplied` | EXIF orientation 6 and 3 | pass |
| `b3_64MegapixelPhotoIsDecodedSmall` | A 6936 x 9248 photo is never decoded at full size | decoded at 1/8 to 867 x 1156 (3.9 MB bitmap), PSS 915 to 920 MB |
| `b4_brokenFileGivesAMessageNotACrash` | A file that is not an image | "broken.jpg is not an image the app can read. Use JPG, PNG or WebP (or an MP4 video)." |
| `b5_videoFramesAtOneSecondSteps` | MP4 video (H.264 and MPEG-4), frames at 1-second steps | both clips open; the last second shows the two people |
| `c0_vlm_imageTensorMatchesThePythonReference` | The VLM image input (resize, `x / 127.5 - 1`, RGB order) matches the Python reference | largest difference 0.006 to 0.008 (limits 0.01 to 0.02) |
| `c1_vlm_describesWhatIsInTheImage` | The `.pte` file runs in ExecuTorch with the app's own tokenizer, chat template and decoding loop | "In the image, there is a large blue and white bus parked on a street. The bus is adorned with a logo"; "Two men are standing on a soccer field, ..." |
| `c2_vlm_canBeCancelledBetweenTokens` | Cancel | stopped after 3 tokens |
| `c3_vlm_tooLongPromptIsRefusedInKotlin_noNativeCrash` | A 676-token prompt is refused with a message before any native call | pass |
| `c4_vlm_stopsAtTheContextLimitInsteadOfOverrunning` | Generation stops at 512 tokens | prompt 506, 6 new tokens, stop `CONTEXT_FULL` |
| `d1_pipeline_fileMode_alwaysRunsTheVlmAndReturnsAnAction` | Whole pipeline | answer "TURN_LEFT: there is an obstacle on the right", action `TURN_LEFT` (from the VLM) |
| `d2_pipeline_reflexFiresOnTheSecondFrameAndSkipsTheVlm` | Reflex rule | largest box 47%, action `STOP` (reflex), VLM not run |
| `d3_pipeline_cancelledRunReturnsNoAction` | A cancelled run sends no action | pass |
| `d4_pipeline_sceneTextIsShortenedWhenThePromptIsNearlyFull` | Detector text is shortened to fit | prompt 478 tokens, note shown |

The VLM answer on the phone starts with the same words as the answer from the ExecuTorch
Python runtime in the notebook ("In the image, there is a large blue and white bus parked on
a street. The bus is adorned with a ..."). The texts differ after that, which is expected:
the exact wording depends on the image resize filter.

### Both runtimes in one process (`RuntimeSmokeTest`, one test per process)

| Test | Pixel 8a |
| --- | --- |
| `a1_pytorchLite_mobileOptimized_yolo_pt` | Pass. Load 185 ms, first forward 475 ms, second 178 ms, output `[1, 84, 8400]`. |
| `b1_executorch_module_runsAllThreeMethods` | Pass. Methods `text_model`, `token_embeddings`, `vision_encoder`. |
| `b2_llmModule_cannotDriveThePrebuiltFile` | The process ends with SIGBUS inside ExecuTorch, as expected. This is why the app does not use `LlmModule`. |
| `b3_executorch_errorBecomesJavaException` | The process ends with SIGSEGV, as expected. ExecuTorch 1.5.1 does not turn this error into a Java exception, so the app checks its inputs before every native call. |
| `a2`, `a3` | Not run on the phone: they need extra model variants (`yolo_lite_noopt.pt`, `yolo26n.torchscript`) that were not copied to it. |

### Release APK on the phone

- `adb install "Install xAgent.apk"`: Success. Package `com.deniz.xagentcv`, version 1.0 (1),
  `primaryCpuAbi=arm64-v8a`, not debuggable.
- The app found the four files in
  `/storage/emulated/0/Android/data/com.deniz.xagentcv/files/models` and loaded both models.
- No `FATAL EXCEPTION`, `UnsatisfiedLinkError`, `ClassNotFoundException` or native crash in
  logcat (R8 build).
- `adb shell cmd thermalservice override-status 3`: the app logged `Thermal status 3 (severe)`.
  After `adb shell cmd thermalservice reset` it logged `Thermal status 0 (none)`. The override
  was removed again.
- The APK was copied to `/sdcard/Apps/Install xAgent.apk`: 72,703,219 bytes, SHA-256 on the
  phone equal to the local file.

### Not checked on the Pixel 8a

The phone was locked, and it was not unlocked by the test tooling. So these were **not**
checked on the real phone (they were checked on the emulator, see the next section):

- Live mode with the real camera: preview, box overlay alignment, portrait and landscape,
  the red reflex state, the permission dialog.
- File mode through the system file picker, the video slider.
- Prompt and Actions, About, dark theme, large font on the phone's own screen.
- The "Cooling down" banner on screen (only the log line was checked on the phone).
- Times and memory inside the app with the screen on.
- Installing by tapping the APK in a file manager ("Install unknown apps" prompt).

## Emulator results

Checked by driving the app with `adb` and reading screenshots and logs. Debug build, then the
R8 release build (same results, no crash, no link error).

| Check | Result |
| --- | --- |
| First start without model files: "Models not found" screen lists the 4 missing files | Pass |
| Import models through the system picker: multi-select, progress bar, files copied to the app's storage, models load | Pass |
| Camera permission denied: Live shows an explanation and an "Allow camera" button, File mode still works | Pass |
| File mode: JPG, PNG, WebP | Pass |
| File mode: EXIF orientation 6 is shown upright | Pass |
| File mode: 64 MP photo (6936 x 9248) is decoded at 1/8 (867 x 1156) | Pass |
| File mode: broken file gives a message, no crash | Pass |
| File mode: MP4 video with the frame slider | Pass |
| Live mode with the emulated camera, portrait and landscape | Pass |
| Camera is released in File mode and when the app goes to the background | Pass |
| A running VLM job is cancelled when switching Live to File and File to Live | Pass |
| Prompt and Actions: delete `STOP`, reflex and fallback fall back to `MOVE_FORWARD` with a notice | Pass |
| Prompt and Actions: settings survive an app restart | Pass |
| Token budget: OK at 184 tokens, warning at 438, save blocked at 528 | Pass |
| Reset to defaults | Pass |
| Test on current image: shows the action, does not call the robot | Pass |
| About screen contents | Pass |
| Dark theme | Pass |
| Largest font (2.0) and largest display size | Pass, after two fixes (see below) |
| Thermal override 3: "Cooling down", detection every 2 s, automatic VLM paused; reset: back to 1 s | Pass |
| Screen stays on in Live mode only (`FLAG_KEEP_SCREEN_ON`) | Pass |
| App on a 16 KB page-size system image | Runs, with Android's page-size compatibility notice at start (see Known warnings) |

Not checked on the emulator either: the red reflex state in Live mode, overlay alignment on
real moving objects, real physical rotation, and the "Send actions to robot from file mode"
switch with its debug line.

Emulator numbers, for completeness only (x86_64 desktop CPU, **not** phone numbers): memory
after loading 790 to 836 MB PSS, after a VLM run 910 to 921 MB; YOLO median 108 to 116 ms in
the test.

## Unit tests

`./gradlew testDebugUnitTest`: 129 tests, 0 failures, 0 errors, 0 skipped.

| Class | Tests | Covers |
| --- | --- | --- |
| `ActionRulesTest` | 16 | action name rules, add, rename, delete, reorder, reflex and fallback reset |
| `AnswerParserTest` | 11 | first allowed action in the answer, fallback |
| `BpeTokenizerTest` | 10 | 23 reference vectors from the Hugging Face tokenizer, special tokens, Unicode |
| `ContrastTest` | 6 | the official brand color values; WCAG AA contrast of the text pairs in both themes and on the overlay (4.5:1), lines and icons (3:1) |
| `LetterboxTest` | 9 | letterbox scale and padding, mapping boxes back |
| `ModelFilesTest` | 15 | folder scan, missing files, accepted file names, import target |
| `NmsTest` | 10 | IoU and non-maximum suppression |
| `OverlayGeometryTest` | 6 | where the image and its boxes sit on screen |
| `PromptBuilderTest` | 16 | final prompt text, validation, token budget levels |
| `ReflexRuleTest` | 9 | 2 frames in a row, threshold, reset |
| `SceneTextTest` | 7 | "person (92%) left, near" wording and shortening |
| `SettingsCodecTest` | 6 | saving and loading settings, bad values |
| `YoloDecoderTest` | 8 | `[1, 84, 8400]` decoding, confidence threshold |

## Build and lint

`./gradlew assembleDebug assembleRelease lint`: BUILD SUCCESSFUL.
compileSdk 37.2, targetSdk 37, minSdk 26, AGP 9.5.3, Kotlin 2.5.0, Gradle 9.6.0, JDK 21.

Lint: 0 errors, 5 warnings. None is hidden with a baseline.

| Warning | Why it stays |
| --- | --- |
| `Aligned16KB` (3 times) | `libc++_shared.so` from `pytorch_android_lite:2.1.0` is aligned for 4 KB pages. PyTorch Mobile has no newer release. See Known warnings. |
| `AndroidGradlePluginVersion` | Gradle 9.9.3 exists. The project stays on 9.6.0, the version it was tested with. |
| `NewerVersionAvailable` | fbjni 0.8.1 exists. 0.7.0 is pinned on purpose: it is what ExecuTorch 1.5.1 is built against. |

Release APK (`Install xAgent.apk`): 72,703,219 bytes, signed with APK Signature Scheme v2,
`lib/arm64-v8a` only, no model files inside, zip-aligned for 16 KB.

## Notebook

`xAgent_CV_Model_Export.ipynb` was run from the first cell to the last on a Linux desktop
(Python 3.12.16, torch 2.15.0+cpu, executorch 1.6.0, ultralytics 8.4.228): 0 cells with
errors. It was **not** run inside Google Colab. Three cells behave differently outside Colab
and were therefore not exercised: mounting Google Drive, copying to
`MyDrive/Machine Learning/Exports`, and the browser download. Outside Colab the notebook
writes the same folder layout locally.

What the run showed:

- `optimize=True` is rejected by current Ultralytics for TorchScript, so the notebook exports
  plain TorchScript.
- `optimize_for_mobile` fails in torch 2.15 (internal assert in `xnnpack_rewrite.cpp`). The
  notebook then makes a small separate environment with torch 2.2.2 and does the mobile
  optimization and the lite-interpreter save there. Result: `yolo.pt`, 9.84 MB,
  mobile-optimized.
- `yolo.pt`: input `[1, 3, 640, 640]` float32, RGB, 0 to 1. Output `[1, 84, 8400]`
  (4 box values + 80 class scores per anchor). No NMS inside the model. Scores are already
  0 to 1.
- Check image `bus.jpg`: bus 0.91, person 0.86, 0.85, 0.83, 0.53.
- `smolvlm.pte` (348.4 MB) loads in the ExecuTorch Python runtime and has the methods
  `vision_encoder`, `token_embeddings` and `text_model`. Test answer for `bus.jpg`:
  "In the image, there is a large blue and white bus parked on a street. ..."
- Files written: `yolo.pt` 9,839,315 bytes, `labels.txt` 621 bytes, `smolvlm.pte`
  348,382,080 bytes, `tokenizer.json` 3,548,256 bytes.

## Bugs found by testing, and fixed

| Bug | Found by | Fix |
| --- | --- | --- |
| Tokenizer crashed on Android at first use: `Pattern.UNICODE_CHARACTER_CLASS` is not supported by Android's regex engine (it works on the desktop JVM, so unit tests passed) | Tests on the emulator | Explicit Unicode white-space class. 5 more reference vectors. A tokenizer test that runs on the device. |
| Every picked file failed with "could not be opened": a size-only decode returns `null` by design and was treated as an error | Tests on the emulator | Fixed in `MediaLoader`. |
| Device tests reported "OK" in 2 seconds although they had been skipped: the media folder made with `adb shell mkdir` was not readable by the app | Reading the raw test output | The test creates its own folder. `scripts/itest.sh` prints the real status of every test. |
| VLM input for large photos differed from the Python reference | Numeric comparison with Python | Large images are first halved exactly, then resized. The test compares a 4 x 4 grid of block means. |
| Small videos were scaled up to 2048 px | Log review | Frames are only scaled down. |
| "Allow camera" button was invisible (same color as the background) | Emulator screenshot | Maize button with blue text. |
| VLM answer was shown with a leading space | Emulator screenshot | Trimmed for display. |
| Empty part of sliders and progress bars was maize and looked filled | Emulator screenshot | Neutral track color. |
| Landscape: the bottom bar left too little height | Emulator screenshot | Navigation rail when the window is lower than 480 dp. |
| Box labels became huge at font scale 2.0 | Emulator screenshot | Label font scale is capped at 1.3. |
| Lint errors: CameraX target rotation (`WrongConstant`, 4 places) | `lint` | Fixed. |
| Free-space check for the import used a value that can be too optimistic | `lint` | `StorageManager.getAllocatableBytes`. |
| The adb help text showed a fixed `/sdcard` path | `lint` | Path comes from the system. |

## Known warnings and limits

- **16 KB pages.** `libpytorch_jni_lite.so`, `libfbjni.so` and `libc++_shared.so` (PyTorch
  Mobile 2.1.0) have 4 KB segment alignment. The APK itself is zip-aligned for 16 KB. On a
  16 KB system image Android starts the app in compatibility mode with a notice. The app
  worked there on the emulator. The Pixel 8a uses 4 KB pages.
- **ExecuTorch ends the process on some errors** (see `RuntimeSmokeTest` `b2`, `b3`). The app
  avoids these calls by checking first.
- `libtorch-code-gen.so not found` appears once in logcat at debug level when PyTorch Mobile
  loads. It is an optional library and not an error.
- The manifest contains `ACCESS_NETWORK_STATE`. It is added by a library (CameraX brings
  `androidx.media3`). The app has no `INTERNET` permission.

## Not verified

- Everything in "Not checked on the Pixel 8a" above.
- The notebook inside Google Colab, including the Google Drive cells.
- Other phones, other Android versions, a real 16 KB device.
- A real robot. `RobotLink.onAction` was only checked through its log line and counter.
- Long runs: heat, battery, memory over time.

## How to repeat

```bash
# 1. Unit tests, builds, lint
./gradlew testDebugUnitTest assembleDebug assembleRelease lint

# 2. Install the debug build and the test APK on a connected phone
./gradlew assembleDebug assembleDebugAndroidTest
adb install -r -t app/build/outputs/apk/debug/app-debug.apk
adb install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk

# 3. Start the app once, so that it creates its own folders. Then copy the models.
adb shell am start -n com.deniz.xagentcv/.MainActivity
adb push yolo.pt labels.txt tokenizer.json smolvlm.pte /sdcard/Android/data/com.deniz.xagentcv/files/models/

# 4. Make the test media, run one test (it creates the media folder), copy the media
python3 scripts/make_test_media.py /tmp/xagentcv_media
scripts/itest.sh <serial> 'PipelineInstrumentedTest#a0_tokenizer_matchesTheHuggingFaceVectors_onAndroid'
adb push /tmp/xagentcv_media/. /sdcard/Android/data/com.deniz.xagentcv/files/test_media/

# 5. All tests with the real models, then the log
scripts/itest.sh <serial> PipelineInstrumentedTest -e yoloThreads 4 -e vlmThreads 4
adb logcat -d -s XAgentTest:I

# 6. Thermal check
adb shell cmd thermalservice override-status 3
adb logcat -d -s XAgentThermal:I
adb shell cmd thermalservice reset
```

Notes:

- Do not create the folders under `Android/data/com.deniz.xagentcv` with `adb shell mkdir`.
  Folders made by the shell are not readable by the app.
- `adb uninstall` and `pm clear` delete the model files in that folder.
- For an x86_64 emulator add `-PemulatorAbi` to the Gradle commands.
- Run `RuntimeSmokeTest` one method at a time (`RuntimeSmokeTest#b1_...`), because `b2` and
  `b3` end the process on purpose.
