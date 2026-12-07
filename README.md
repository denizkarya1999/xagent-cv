# xAgent CV

An on-device robot-vision agent for Android, built for the Google Pixel 8a.

A fast CNN-based detector (YOLO26n) finds the objects in the camera frame. A small
vision-language model (SmolVLM2-256M) then looks at the image and the detector text and makes
one decision from a list you define, such as `GRAB` or `WAIT`. Both models run on the phone.
The app has no internet permission, so no image leaves the device.

The app works on a live camera feed and on local files (photos and MP4 videos).

## Default scenario

Out of the box the app plays a robot arm that collects the items needed for software
development and for assembling a robot: a laptop, a keyboard, a mouse, a cell phone, tools,
cables and electronic parts. For every frame it gives one of four decisions:

| Decision | When |
| --- | --- |
| `GRAB` | a laptop, keyboard, mouse, cell phone, tool, cable or electronic part is in view |
| `DO_NOT_GRAB` | a person, an animal or another thing is in view |
| `MOVE_AROUND` | no objects detected |
| `WAIT` | something is very close or the view is not clear (also the reflex action) |

The scenario is only a set of options: the instruction, the action list and the reflex action
on the **Prompt and Actions** screen. Change them there for another robot or another task.
No code change is needed.

The action descriptions were chosen by measurement: 30 wordings were compared on the phone with
the same test pictures (see "Choosing the default action descriptions" in
[TESTING.md](TESTING.md)).

## Screenshots

Taken on the phone with the final build on December 6, 2026 (dark theme, status bar cut off).

| Detect, Live mode | Result of one run | Prompt and Actions |
| --- | --- | --- |
| ![Live camera with detection boxes around a cell phone and a mouse](docs/screenshots/detect_live.png) | ![Detector text, VLM answer and the decision DO_NOT_GRAB](docs/screenshots/detect_result.png) | ![Instruction text and answer options](docs/screenshots/prompt.png) |

| Actions | Reflex action and final prompt | Token use and Settings |
| --- | --- | --- |
| ![The four default actions](docs/screenshots/actions.png) | ![Reflex action picker and the final prompt](docs/screenshots/reflex_and_final_prompt.png) | ![Token bar and thread settings](docs/screenshots/settings.png) |

| About | Models missing |
| --- | --- |
| ![About screen](docs/screenshots/about.png) | ![Models not found](docs/screenshots/models_missing.png) |

The "Result of one run" picture was taken before the action descriptions were reworded, so
its answer text shows the earlier wording. The "Models missing" picture is from the Android
emulator (light theme), not from the phone.

## Features

- **Detect, Live mode.** CameraX preview with a box overlay. The detector runs about once a
  second. The VLM runs when the set of detected objects changes (at most every 5 seconds) or
  when you tap **Run now**.
- **Detect, File mode.** Pick a JPG, PNG or WebP image or an MP4 video with the system file
  picker. No storage permission is needed, and File mode works when the camera permission is
  denied. Videos get a frame slider (one step per second). Large photos (64 MP) are decoded
  scaled down, never at full size. EXIF rotation is applied.
- **One pipeline for both modes.** Bitmap in; detections, scene text, VLM answer and decision
  out. Scene text looks like `person (92%) left, near`. The result panel shows three parts:
  "CNN-Based Detector (YOLOv26n)", "VLM-Based Decision Making (SmolVLM2-256M)" and
  "Decision Output".
- **Reflex rule.** When one box covers more than the reflex limit (25% of the frame by default)
  on two frames in a row, the reflex action is used at once and the VLM is skipped.
- **Standard error.** If the VLM fails (it cannot run, its answer is empty, or the answer names
  no allowed action), the decision is the fixed `ERROR`, shown with the reason.
- **Prompt and Actions.** Edit the instruction, the reasoning mode (Off or Short), the answer
  length and the action list (add, edit, delete, reorder). Choose the reflex action. A live
  preview shows the exact final prompt and its token count, warns when it may overflow the
  512-token context, and blocks saving when it clearly does not fit.
- **Settings.** The reflex limit (5% to 90% of the frame in steps of 5, default 25%) and the CPU
  threads for each model (2, 3 or 4, default 4).
- **Decision hook.** In Live mode every decision is passed to `RobotLink.onAction(action)`,
  including `ERROR`. File mode only shows the decision.
- **Heat aware.** When the phone reports thermal status MODERATE or worse, detection drops to
  every 2 seconds, automatic VLM runs pause and the app shows "Cooling down".
- **Maize and blue Material 3 theme**, light and dark (follows the system), edge to edge, with a
  themed (monochrome) launcher icon.

## How it works

```
frame (camera or file)
  -> YOLO26n      PyTorch Mobile lite interpreter, 1x3x640x640, letterboxed, NMS in the app
  -> scene text   "bus (90%) center, near; person (85%) left, near"
  -> reflex rule  large box on 2 frames in a row -> reflex action, VLM skipped
  -> SmolVLM2     ExecuTorch, 512x512 image (64 image tokens) + prompt, greedy decoding
  -> parser       first allowed action name in the answer, else the standard ERROR
  -> Decision Output, and RobotLink.onAction(action) in Live mode
```

The detector and the VLM share one inference thread, so they never run at the same time, and
only one VLM job runs at once.

### Runtimes

| Model | File | Runtime on Android |
| --- | --- | --- |
| YOLO26n | `yolo.pt` (TorchScript, mobile-optimized, lite interpreter format) | `org.pytorch:pytorch_android_lite:2.1.0` (`org.pytorch.Module`) |
| SmolVLM2-256M | `smolvlm.pte` (ExecuTorch, XNNPACK, 8-bit weights) | `org.pytorch:executorch-android:1.5.1` (`org.pytorch.executorch.Module`) |

Two things differ from what you might expect:

- **The VLM is driven with ExecuTorch's generic `Module`, not `LlmModule`.** The prebuilt
  `.pte` has three methods (`vision_encoder`, `token_embeddings`, `text_model`) and none of the
  metadata `LlmModule` needs, so `LlmModule` cannot load it. The app calls the three methods
  itself and has its own tokenizer (byte-level BPE read from `tokenizer.json`) and decoding
  loop. The token sequence follows the SmolVLM chat template and was checked against the
  Hugging Face tokenizer and the ExecuTorch Python runtime.
- **`optimize=True` is not used in the Ultralytics export.** Current Ultralytics rejects it for
  TorchScript. The notebook exports plain TorchScript and then runs PyTorch's
  `optimize_for_mobile` and `_save_for_lite_interpreter` in a separate PyTorch 2.2 environment.

## Requirements

- Android 8.0 (API 26) or later, 64-bit ARM (`arm64-v8a`). Built with compileSdk 37.2, targetSdk 37.
- About 450 MB of free storage for the app and the model files.
- Built for the Google Pixel 8a (Tensor G3, 8 GB RAM). It should run on other recent 64-bit
  ARM phones.

## Measured on the Pixel 8a

Measured on a real Pixel 8a (Tensor G3, Android 17) on December 6, 2026, with 4 threads for
each model. Details, conditions and the 2, 3 and 4 thread comparison are in
[TESTING.md](TESTING.md).

**In the app, Live mode, screen on** (release build, real camera):

| What | Measured |
| --- | --- |
| YOLO26n per frame, one frame per second | 193 to 331 ms in 63 of 64 frames, 742 ms in one, median 246 ms |
| SmolVLM2 first token (221 to 257 prompt tokens), 10 runs | 1.9 to 2.4 s, median 2.0 s |
| SmolVLM2 whole answer (15 to 23 tokens), 10 runs | 3.0 to 3.8 s, median 3.4 s |
| App memory after loading both models | 675 to 680 MB (PSS), 772 MB on screen with the camera |
| App memory in Live mode after VLM runs | 906 to 948 MB (PSS) |

The time rows are from the build before the action descriptions were reworded (about 90
seconds, the camera was moved between scenes; the default prompt was one token shorter). The
Live mode memory rows are from the build before that one. Only the default texts changed
between these builds.

**In the automated tests** (models called back to back, screen off):

| What | Measured |
| --- | --- |
| YOLO26n, one frame (preprocess + model + decode and NMS), median of 10 | 166 to 194 ms |
| SmolVLM2 image encoder | 1.3 to 1.7 s |
| SmolVLM2 first token (81-token prompt) | 1.5 to 1.9 s |
| SmolVLM2 each further token | about 39 ms |
| Thread count | 4 is fastest (YOLO: 266 ms with 2, 194 ms with 3, 168 ms with 4) |

Not measured: battery use, heat over long runs, and the camera preview frame rate.

## Setup

### 1. Make the model files

Open `xAgent_CV_Model_Export.ipynb` in Google Colab (free CPU runtime is enough) and run it
from top to bottom. It writes four files to `Machine Learning/Exports` on your Google Drive:

| File | Size | What it is |
| --- | --- | --- |
| `yolo.pt` | about 10 MB | YOLO26n for the PyTorch Mobile lite interpreter |
| `labels.txt` | under 1 kB | the 80 class names, one per line |
| `smolvlm.pte` | about 348 MB | SmolVLM2-256M for ExecuTorch |
| `tokenizer.json` | about 3.5 MB | the SmolVLM2 tokenizer |

The model files are not in this repository and not in the APK.

### 2. Install the app

Build it (see below) or copy `Install xAgent.apk` to the phone and open it with a file
manager. Android asks you to allow "Install unknown apps" for that file manager the first time.

### 3. Give the app the model files

Either way works. The app reads from the first folder that has all four files.

**From a computer**, with the phone connected by USB:

```bash
adb shell mkdir -p /sdcard/Android/data/com.deniz.xagentcv/files/models
adb push yolo.pt        /sdcard/Android/data/com.deniz.xagentcv/files/models/
adb push labels.txt     /sdcard/Android/data/com.deniz.xagentcv/files/models/
adb push smolvlm.pte    /sdcard/Android/data/com.deniz.xagentcv/files/models/
adb push tokenizer.json /sdcard/Android/data/com.deniz.xagentcv/files/models/
```

Open the app once before pushing, so that the folder exists and belongs to the app.

**On the phone:** download the four files (for example with the Google Drive app), open
xAgent CV, tap **Import models** and select them. The app copies them into its own storage and
shows the progress.

If files are missing, the app starts on a "Models not found" screen that lists which ones.

### 4. Run order

1. Run the notebook in Colab.
2. Install the app and open it once.
3. Copy the four model files (adb or Import models) and tap **Check again**.
4. Open **Detect**. Live mode asks for the camera. File mode does not need it.

## Build from source

```bash
./gradlew assembleDebug        # debug APK
./gradlew assembleRelease      # release APK (R8, arm64-v8a only)
./gradlew testDebugUnitTest    # JVM unit tests
./gradlew lint
```

Requirements: JDK 17 or later (tested with JDK 21) and the Android SDK (platform 37.2).

Release signing reads a properties file that is kept outside the repository:
`~/.xagentcv/keystore.properties`, or the path in `XAGENTCV_KEYSTORE_PROPERTIES`, with
`storeFile`, `storePassword`, `keyAlias` and `keyPassword`. Without it the release build is
signed with the debug key so that it still installs.

For an x86_64 emulator add `-PemulatorAbi` (the delivered APK is built without it).

## Connecting a robot or another system

All decisions leave the app through one function, in
`app/src/main/java/com/deniz/xagentcv/robot/RobotLink.kt`:

```kotlin
RobotLink.handler = { action -> /* send "GRAB", "WAIT", ... to your robot */ }
```

It is called on a background thread, in Live mode only. When the VLM fails the value is
`ERROR`. Until you set a handler, decisions are only logged (`adb logcat -s XAgentRobot`).

## Logs

| Tag | What it shows |
| --- | --- |
| `XAgentPerf` | stage times per run: preprocess, YOLO, decode + NMS, VLM first token, VLM total |
| `XAgentMemory` | process memory (PSS, native heap) before and after loading the models |
| `XAgentModels` | which folder the models were loaded from, and load times |
| `XAgentRobot` | every decision passed to `onAction` |

## Known limits

- **16 KB page size.** Three native libraries from PyTorch Mobile 2.1.0 (`libpytorch_jni_lite.so`,
  `libfbjni.so`, `libc++_shared.so`) are aligned for 4 KB pages only. The Pixel 8a uses 4 KB
  pages and is not affected. On a device with 16 KB pages Android runs the app in
  compatibility mode and shows a notice at start. PyTorch Mobile is no longer developed, so the
  way to remove this limit is to move YOLO to ExecuTorch (`yolo.pte`).
- **512-token context.** The image takes 64 tokens and the chat markers 11. The rest is shared
  by the prompt and the answer. The app shortens the detector text when needed.
- **A running VLM call cannot be interrupted in the middle of one model call.** Cancelling (mode
  switch, new file) takes effect between the image encoder, the prompt pass and each new token.
- **ExecuTorch 1.5.1 ends the process on some native errors instead of throwing.** The app
  checks the files, the method names and the token count before it calls into ExecuTorch.
- **The answer parser looks for action names only.** It takes the first allowed name in the
  VLM answer and does not understand sentences. `DO_NOT_GRAB`, "do not grab" and "Do-not-grab"
  give `DO_NOT_GRAB`, but "Don't grab it" gives `GRAB`. Check decisions before a real robot
  acts on them.
- **The reflex rule comes before the VLM.** An object that fills more than the reflex limit on
  two frames in a row gives the reflex action (`WAIT` by default) and the VLM is not asked.
- **Models are loaded twice when Android restarts the app right after an update.** For about a
  second both copies are in memory (about 1.2 GB instead of 0.8 GB). Then the first copy is
  released and the app works normally. A normal start loads them once.
- **A 256M-parameter VLM makes mistakes.** With the default scenario the decision was as
  expected on 24 of 34 test pictures (8 of 10 with a laptop, a keyboard or a cell phone, 8 of 8
  with people). When the detector finds nothing, the model mostly says `GRAB` (7 of 9
  pictures), and it almost never says `MOVE_AROUND`. In Live mode with a laptop and a mouse in
  view it said `GRAB` once and `DO_NOT_GRAB` three times. No wording that was tried fixed this.
  The decisions are a demonstration, not a safety system.
- CPU only. No NNAPI, GPU or TPU.

## Models, licenses and credits

- **YOLO26n** by [Ultralytics](https://github.com/ultralytics/ultralytics), AGPL-3.0 (or an
  Ultralytics Enterprise license). The weights are downloaded by the notebook and are not part
  of this repository or the APK.
- **SmolVLM2-256M-Video-Instruct** by
  [Hugging Face TB](https://huggingface.co/HuggingFaceTB/SmolVLM2-256M-Video-Instruct),
  Apache-2.0. The prebuilt ExecuTorch file comes from
  [mlboydaisuke/SmolVLM2-256M-ExecuTorch](https://huggingface.co/mlboydaisuke/SmolVLM2-256M-ExecuTorch).
- [PyTorch Mobile](https://pytorch.org/mobile/) and
  [ExecuTorch](https://github.com/pytorch/executorch), BSD-style licenses.
- The app code in this repository is under the [MIT License](LICENSE).

The maize and blue colors are a personal choice. The app uses no university logo or trademark.

Not an official University of Michigan app.

---

xAgent CV 1.0, December 6, 2026, Developer Deniz K. Acikbas, https://denizkarya1999.github.io
