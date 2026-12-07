# Testing

xAgent CV 1.0, tested on December 6, 2026.

This file lists what was run, on what, and what came out. Numbers are copied from the logs.
Where something was not checked, it says so.

## Summary

| Area | Where | Result |
| --- | --- | --- |
| Notebook, all cells | Linux desktop, Python 3.12, CPU | Ran top to bottom, 0 cell errors. Not run inside Colab itself (see below). |
| `assembleDebug`, `assembleRelease` (R8), `lint` | Linux desktop | Pass. Lint: 0 errors, 5 warnings (explained below). |
| Unit tests | JVM | 134 of 134 pass (current code). |
| Reflex limit in Settings | **Pixel 8a** | Slider read and moved on the phone's screen: the label, the Reflex action text and Live mode follow it, and it is kept after a restart. |
| Tests with the real models | **Pixel 8a** | 21 of 21 pass (current code): the 18 pipeline tests and 3 new tests for the shared model manager. |
| Default action descriptions | **Pixel 8a** | 30 wordings compared on the same pictures with the real models. The chosen one: 24 of 34 pictures as expected (before: 21 of 34). See "Choosing the default action descriptions". |
| Tests with the real models | Emulator (x86_64) | 17 of 17 pass (first version only). |
| Signed release APK starts and loads the models | **Pixel 8a** | Pass (final APK). No crash, no link error. |
| Thread count 2, 3, 4 | **Pixel 8a** | 4 is fastest for both models. Default stays 4. |
| Live mode with the real camera | **Pixel 8a** | Runs: camera, detection every second, VLM, decisions. Read from the log, not from the screen (see below). |
| One copy of the models when Android restarts the app after an update | **Pixel 8a** | 7 installs over the running app: the models were loaded once each time (before: twice, about 1.2 GB for a moment). |
| Thermal status override | **Pixel 8a** (log) and emulator (screen) | Pass (first versions). The cooling rule was removed in the last change. |
| Screens, file picker, themes, font size | Emulator | Pass (first version only). |
| The second version on the phone's screen | **Pixel 8a** | New labels, reflex decision and Live timing read from the screen text and the log. No picture of the screen was looked at. |
| The final version on the phone's screen | **Pixel 8a** | Live mode with the default scenario for about 90 seconds: 64 frames, 10 VLM runs, 10 reflex decisions, no crash. Screenshots of Detect, Prompt and Actions, Settings and About were looked at (dark theme, portrait). See "Live mode on the phone's screen". |

## Versions tested

The app changed twice after the first test round. This is what each version was tested with.

**First version** (commit `5f41a7d`): everything in this file, on the emulator and on the phone.

**Second version** (commit `329d0cf`):

- `MainActivity` is `singleTask` (fixes the double model load, see the bug table).
- Removed: the reflex limit slider (the limit is fixed at 25%), the debug line, "Send actions
  to robot from file mode", "Test on current image", and two lines on the About screen.
- The configurable fallback action is gone. When the VLM fails, the decision is the standard
  `ERROR`. `ERROR` is a reserved name and cannot be used for an action.
- The result panel is labelled "CNN-Based Detector (YOLOv26n)", "VLM-Based Decision Making
  (SmolVLM2-256M)" and "Decision Output".
- Settings keeps the two thread counts.

**Final version:** only the default options changed. The default scenario is a robot arm that
collects items for software development and robot assembly, with the actions `GRAB`,
`DO_NOT_GRAB`, `MOVE_AROUND` and `WAIT` (reflex action `WAIT`). Before, it was a small robot
with `MOVE_FORWARD`, `TURN_LEFT`, `TURN_RIGHT` and `STOP`. One bug in loading the settings was
fixed with it (see the bug table). As the last change, one sentence that named the test phone
was removed from the Settings card. The app's own screens no longer name a phone model.

**Final version, checked:** unit tests (133), lint, debug and release builds, all 18 tests
with the real models on the Pixel 8a, Live mode on the phone's screen, install of the final
signed APK on the phone and loading of both models there. The texts in the built APK were
searched: the new labels and the new default actions are in it, the removed texts and the old
default actions are not. The 18 tests and the Live mode check ran on the build before the
Settings sentence was removed. After that removal: unit tests, lint, release build, install
over the previous build and loading of both models (675 MB total PSS). Then the owner unlocked
the phone and used this final APK in Live mode for about 90 seconds. Screenshots of every
screen were taken with `adb` and looked at (see "Final APK" under "Live mode on the phone's
screen").

**Current version (reworded action descriptions).** After the final version, the descriptions
of three default actions were changed, because the small VLM answered `DO_NOT_GRAB` almost
always:

| Action | Before | Now |
| --- | --- | --- |
| `GRAB` | an item for software development or robot assembly is in view | a laptop, keyboard, mouse, cell phone, tool, cable or electronic part is in view |
| `DO_NOT_GRAB` | the object is not such an item, or it is a person or an animal | a person, an animal or another thing is in view |
| `MOVE_AROUND` | no object is in view | no objects detected |

Nothing else changed: the instruction, `WAIT`, the action names and their order, and the code
are the same. In this file "final version" and "final APK" mean the version before this
change.

Checked with the reworded descriptions: unit tests, lint (0 errors, 5 warnings), debug and
release builds, all 18 tests with the real models on the Pixel 8a, the comparison of the
wordings on the phone, install of the signed release APK and loading of both models there
(778 MB total PSS with the camera on). The new texts were read from the Prompt and Actions
screen ("Uses 249 of 512 tokens (text 142, image 64, chat markers 11, answer 32)") and the
old descriptions are not in the APK. Live mode was watched for about four minutes (see the
end of "Choosing the default action descriptions"). Not repeated: the 90-second timing run.

**Reflex limit in Settings.** The reflex limit can be set again: a slider in the
Settings card, 5% to 90% of the frame in steps of 5, default 25%. (The second version had
removed it and fixed the limit at 25%.) The value is saved with the other settings, and
"Reset to defaults" sets it back to 25%.

Checked with that build: unit tests (134, one new for the stored value and its range),
lint (0 errors, 5 warnings), release build, install over the previous build, loading of both
models. On the phone's screen, read with `adb`:

| What | Result |
| --- | --- |
| Settings card | "Reflex limit: 25% of the frame", a slider, "The reflex action is used when one object fills more than this share of the frame. The default is 25%." (text and one screenshot) |
| Slider moved to 50% | Label "Reflex limit: 50% of the frame". Reflex action card: "... when one object fills more than 50% of the frame on two frames in a row." |
| App stopped and started again | Still 50% |
| Live mode at 50%, laptop in view | No reflex for 5 frames, then "Reflex: one object fills 51% of the frame (limit 50%). The VLM was skipped." |
| Live mode at 25%, same scene | Reflex on 8 of 8 frames: "Reflex: one object fills 53% of the frame (limit 25%). The VLM was skipped." |
| Slider at its lowest stop | "Reflex limit: 5% of the frame", then "... fills 40% of the frame (limit 5%)" in Live mode |
| Left at | 25% (the default) |
| File mode through the system file picker | "Choose file", then `phone_mouse.jpg` from `Pictures/xAgent/Samples`: "cell phone (40%) center, near", answer "GRAB: a laptop, keyboard, mouse, cell phone, tool, cable or electronic part is in view.", decision `GRAB`, "From the VLM answer". The same answer as in `DecisionQualityTest`. (Screenshot looked at.) |
| Live mode again, "Run now" tapped 10 times in about a minute | With the laptop in view every decision that was read was `DO_NOT_GRAB` (5 readings). In 4 of them the answer was the name `DO_NOT_GRAB` followed by the description of `GRAB`. With only a mouse in view and with two bottles: `DO_NOT_GRAB`. Once the decision field showed `GRAB` while the next answer was being written; the scene of that run is not known. |
| Later in the same session | The phone reported thermal status 2 and no automatic VLM run was seen for about 40 seconds while the scene changed. The app pauses automatic VLM runs while the phone cools down. The "Cooling down" banner itself was not looked at. (The cooling rule was removed in the next change.) |

Not repeated with that build: the 18 tests with the real models (they ran on the build
before it and again on the build after it, see below).

**One copy of the models, no cooling rule (last change).** Two changes:

- *One model manager for the whole app.* Before, every view model made its own
  `ModelManager`. When the app was open while a new APK was installed, Android started it,
  then finished that screen and started a second one ("clear-task"), before the first one
  was destroyed. Each of the two view models loaded the models, so two copies were in memory
  for a moment (total PSS 1173 to 1179 MB). Now the application owns one `ModelManager`. A
  view model calls `acquire()` and `ensureLoaded()` when it starts and `release()` when it is
  cleared. A second screen finds the models loaded (or waits for the load that is running on
  the one inference thread) and loads nothing. The models are released when the last screen
  is gone.
- *The cooling rule is removed.* Before, at thermal status "moderate" or worse, Live mode ran
  detection every 2 seconds, paused automatic VLM runs and showed "Cooling down". Now Live
  mode runs the same at any temperature, and the app no longer reads the thermal status
  (`ThermalMonitor` is deleted). The 5-second minimum between two automatic VLM runs is a
  different rule and stays.

Checked with this last build: unit tests (134 of 134), lint (0 errors, 5 warnings), debug and
release builds, the 18 pipeline tests and the 3 new `ModelManagerTest` tests with the real
models on the Pixel 8a (21 of 21), and the signed release APK on the phone:

| What | Result |
| --- | --- |
| Release APK installed over the running app, then started (7 times: 6 with the shared manager, 1 more with the final APK) | One "before loading models" and one "Models loaded" line every time, no "Models released", no crash, one activity at the end. Total PSS was read 9 or 10 times in the first seconds after the start in 6 of the runs: highest value 814 to 885 MB. About 10 seconds after the start: 821 to 927 MB (the highest values are from the final APK, where Live mode was already running the VLM). Before the fix: two loads, 1173 to 1179 MB. |
| The same runs, order of events | In 5 of the 7 runs the log shows the second screen: "Models are already loaded" right after the load. In the 4 runs where the activity events were recorded, the second screen was created 0.2 to 1.3 s after the first one and before the first one was destroyed. In the other 2 runs the second start by the system and a single load were logged, and the activity events were not recorded. |
| Plain stop and start | One load, 771 MB after loading. |
| Live mode at thermal status 2 (the phone was warm from the tests, no override) | No "Cooling down" text on the screen. Detector-only frames 0.97 to 1.04 s apart (the old rule: 2 s). The VLM ran 3 times in 27 seconds with no tap sent (the old rule: paused). The warm phone was slow: 3.5 s to the first token and 5.4 s in total in the run that was read. |
| "Cooling down" and "Thermal status" in the APK | Not there (searched in the dex files). |
| After the tests | The test build was removed and the release APK installed again: one load (773 MB), camera bound, no crash. |

Not checked with this last build: the release of the models when the last screen is closed in
the real app (it is covered by `ModelManagerTest`; with the app's single screen Android
normally ends the process instead), the thread pickers on screen, File mode on screen, and
the 90-second timing run.

**Final version, not checked:** the emulator checks (the emulator was not used after the first
version), the thread comparison and the `RuntimeSmokeTest` runs. The model files, both runtimes
and the detector and VLM code did not change after the first version.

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
- Times inside the app with the screen on are in "Live mode on the phone's screen" below.
- Not measured: frame rate of the camera preview, battery drain, and behaviour during long
  runs.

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
| Process memory after loading, app on screen, camera starting | 772 MB total PSS | release app, Live mode |
| Process memory after about 30 s of Live mode with one VLM run | 906 MB total PSS, 1036 MB RSS | release app, `dumpsys meminfo` |
| Process memory after running both models and decoding a 64 MP photo | 915 to 920 MB total PSS | test process (debug build) |

The target of "near 2 GB or less" holds with a wide margin in these runs. The APKs of the
second and the final version loaded with 675 to 681 MB total PSS, the same as the first
version.

### Live mode on the phone's screen

The phone's owner unlocked it for a few minutes. The app was on screen in Live mode with the
real camera (release build with the `singleTask` fix, before the user interface changes).
Android put the app in the `top-app` CPU set, which includes the fastest core. Thermal status
0, battery 32.8 °C. Everything below was read from logcat and `dumpsys`. The screen content
was not looked at.

| What | Result |
| --- | --- |
| Camera | Bound: analysis 640 x 480, preview 1600 x 1200. Unbound when the Detect tab was left. |
| YOLO per frame, 27 frames in 30 s, one per second | 192 to 260 ms, median 206 ms |
| VLM first token / whole answer (159 prompt tokens, 12 new) | 1649 ms / 2299 ms |
| Two more VLM runs (173 and 210 prompt tokens, 12 new) | 1795 ms / 2237 ms and 1946 ms / 2596 ms. These ran while the double-load bug was active (see the bug table). |
| Decisions | `onAction(MOVE_FORWARD)` and `onAction(TURN_LEFT)` in the `XAgentRobot` log |
| Screen stays on in Live mode | One window with `KEEP_SCREEN_ON` |
| Second start by intent | Delivered to the running activity. One activity instance, one model load. |
| Crashes | None |

YOLO is slower here than in the test (206 ms against 166 ms) although the fastest core is
available. In Live mode the camera, the preview and the user interface run at the same time,
and the phone was warmer.

**Second version.** Later the owner used the APK of the second version in Live mode. Read from the screen text
(`uiautomator`) and the log, thermal status 0, battery 29.7 °C:

| What | Result |
| --- | --- |
| Result panel texts on the screen | "CNN-Based Detector (YOLOv26n)", "VLM-Based Decision Making (SmolVLM2-256M)", "Decision Output", decision `STOP` with "Reflex rule" |
| Reflex rule with the real camera | "Reflex: one object fills 98% of the frame (limit 25%). The VLM was skipped." `onAction(STOP)` once a second, 4 times |
| YOLO per frame, 8 frames (4 reflex, 4 detector only) | 208 to 260 ms |
| VLM first token / whole answer, 2 runs (164 and 159 prompt tokens, 12 new) | 1708 ms / 2149 ms and 2555 ms / 3267 ms |
| YOLO on the two frames that also ran the VLM | 469 ms (first frame after unlocking) and 367 ms |
| Process memory after these runs | 948 MB total PSS, 1079 MB RSS |
| Prompt and Actions screen | Instruction, Answer and Actions cards present (text read from the screen) |
| Crashes | None |

**Final version.** The owner used the APK with the new default scenario in Live mode, pointed
at a desk. Read from the screen text and the log, thermal status 0:

| What | Result |
| --- | --- |
| Detector text on the screen | "keyboard (28%) center, far; book (30%) center, far; clock (32%) center, far; bottle (68%) left, far" |
| VLM answer and decision on the screen | "DO_NOT_GRAB: the object is not such an item, or it is a person or an animal", decision `DO_NOT_GRAB`, "From the VLM answer". `onAction(DO_NOT_GRAB)` in the log. |
| YOLO per frame, 8 frames | 213 to 285 ms |
| VLM first token / whole answer, 2 runs (230 and 239 prompt tokens, 23 new) | 1856 ms / 3176 ms and 2046 ms / 3403 ms |
| Token budget of the default prompt (Prompt and Actions screen) | "Uses 248 of 512 tokens (text 141, image 64, chat markers 11, answer 32)" |
| One screenshot looked at (dark theme) | Final prompt card, Save and Reset buttons and the Settings card with both thread pickers are laid out correctly and readable |

The VLM said `DO_NOT_GRAB` although a keyboard was in view.

**Final APK** (after the Settings sentence was removed). The owner unlocked the phone and
moved the camera over a desk and a shelf for about 90 seconds. Read from the log, the screen
text and screenshots taken with `adb`:

| What | Result |
| --- | --- |
| Camera | Bound: analysis 640 x 480, preview 1600 x 1200 |
| YOLO per frame, 64 frames, one per second | 193 to 331 ms in 63 frames, 742 ms in one, median 246 ms |
| VLM first token, 10 runs (221 to 257 prompt tokens) | 1924 to 2445 ms, median 2017 ms |
| VLM whole answer, 10 runs (15 to 23 new tokens) | 3007 to 3842 ms, median 3363 ms |
| Decisions in the `XAgentRobot` log | `WAIT` 10 times (all from the reflex rule), `DO_NOT_GRAB` 9 times, `GRAB` once |
| Reflex state on the screen (screenshot) | Red banner "Reflex: one object fills 30% of the frame (limit 25%). The VLM was skipped.", red decision `WAIT` with "Reflex rule" |
| Box overlay (screenshots, portrait) | The boxes sit on the objects: cell phone, mouse, book and two bottles |
| Screens looked at in screenshots (dark theme) | Detect in Live mode with the Live and File switch, the result panel with its three labels, Prompt and Actions (Instruction, Answer, Actions, Reflex action, Final prompt with the token bar, Settings), About. All readable, nothing cut off. No screen names a phone model. |
| Crashes | None |

The scenes had bottles and a book, a laptop with a mouse (reflex, the laptop filled the frame),
a cell phone with a mouse, and a TV with a bottle. The VLM said `DO_NOT_GRAB` in 9 of its 10
runs, also with the cell phone and the mouse in view. Which scene gave the one `GRAB` was not
recorded. So with the default texts the small model leans to `DO_NOT_GRAB`. A test with a
fixed set of pictures and expected decisions was not made.

One display detail was seen while the camera moved: the panel showed the reflex banner and,
under the VLM label, "Thinking" at the same time. The two texts came from different frames.
It was not changed.

### Choosing the default action descriptions (`DecisionQualityTest`)

`DecisionQualityTest` runs the real detector and the real VLM on pictures that have an
expected decision, once for each wording of the action list. Decoding is greedy, so a run
gives the same answers every time. It ran on the Pixel 8a with 4 threads and the screen off
(about 4.4 seconds per picture).

**Pictures.** 17 pictures in set 1 and the same 17 changed for set 2 (mirrored, 4% cut off
each side, 15% darker):

| Group | Pictures | Expected |
| --- | --- | --- |
| Items | laptop with keyboard, laptop screen, keyboard, cell phone with mouse, cell phone | `GRAB` |
| People | bus with four people, two people, a portrait, one person in front of a bus | `DO_NOT_GRAB` |
| Other things | two bottles, a book | `DO_NOT_GRAB` |
| With a cable in view | shelf with bottles and a book, a pouch | `GRAB` or `DO_NOT_GRAB` |
| Nothing to grab | a flower, a building | `DO_NOT_GRAB` or `MOVE_AROUND` |
| Empty | a wall, a desk surface | `MOVE_AROUND` |

The desk pictures are camera frames of the owner's desk, cut out of screenshots of the app
with the box overlay painted out. They are not in the repository. The other pictures are
sample photos that come with Ultralytics, Matplotlib and scikit-learn.

**Result for the old and the new default, 34 pictures:**

| | Old descriptions | New descriptions |
| --- | --- | --- |
| Decision as expected | 21 of 34 | 24 of 34 |
| Items: `GRAB` | 4 of 10 | 8 of 10 |
| People: `DO_NOT_GRAB` | 5 of 8 (3 times `MOVE_AROUND`) | 8 of 8 |
| Pictures where the detector found nothing: `GRAB` | 2 of 9 | 7 of 9 |
| `GRAB` where it is not an expected decision | 2 | 8 |
| All decisions | 20 `DO_NOT_GRAB`, 8 `MOVE_AROUND`, 6 `GRAB` | 18 `GRAB`, 15 `DO_NOT_GRAB`, 1 `MOVE_AROUND` |

So the new wording finds the items and the people more often. Its price: when the detector
finds nothing, the model now mostly says `GRAB`, and it almost never says `MOVE_AROUND`.

**What was tried.** 30 wordings in four rounds (12, 17, 17 and 23 pictures):

- More concrete lists in both descriptions ("only other things are in view, such as a
  person, an animal, food or furniture"): 5 of 12, worse than the old default (7 of 12).
- No description for `DO_NOT_GRAB`: `GRAB` for all 5 items, but also for all 4 empty pictures.
- `DO_NOT_GRAB` listed before `GRAB`: `DO_NOT_GRAB` for all 12 pictures.
- A rule in the instruction ("If the detector says no objects detected, answer MOVE_AROUND."):
  `MOVE_AROUND` for nearly every picture (4 or 5 of 17 as expected).
- "or nothing" in the `DO_NOT_GRAB` description, a shorter `GRAB` list, other texts for
  `MOVE_AROUND`: each either lost the items again or said `GRAB` on more empty pictures.

The model seems to have one answer it falls back to when it is not sure, and the wording
decides which one. No wording was right for items, people and empty frames at the same time.

**Live mode with the new wording** (release APK, owner's desk, about four minutes, read from
the screen text and the log). The phone was warm after an hour of tests (thermal status 2,
battery 39 °C), so times from this run are not comparable and are not listed.

| Scene (detector text) | VLM answer | Decision |
| --- | --- | --- |
| laptop (94%), mouse (83%) | "DO_NOT_GRAB: a laptop, keyboard, mouse, cell phone, tool, cable or electronic part is in view" | `DO_NOT_GRAB` |
| laptop, bottle, mouse | "DO_NOT_GRAB: a person, an animal or another thing is in view" | `DO_NOT_GRAB` |
| laptop (94%), mouse (87%) | "GRAB: a laptop, keyboard, mouse, cell phone, tool, cable or ..." | `GRAB` |
| laptop (95%), mouse (83%) | "DO_NOT_GRAB: a laptop, keyboard, mouse, cell phone, tool, ..." | `DO_NOT_GRAB` |

These are the four VLM runs that could be matched to a scene, all with the laptop in view:
`GRAB` once, `DO_NOT_GRAB` three times. Later the camera was moved to a shelf, and the log
shows `DO_NOT_GRAB` for those runs. In two answers the model
wrote the name `DO_NOT_GRAB` followed by the description of `GRAB`. The parser takes the
name, so the decision was `DO_NOT_GRAB`. The reflex rule gave `WAIT` many times in the same
minutes, because the laptop filled about a quarter of the frame. A second look with the
last build (see "Reflex limit in Settings" under "Versions tested") gave `DO_NOT_GRAB` in 5 of
5 readings with the laptop in view. Together: `GRAB` once in 9 runs with a laptop in view. So
the gain on the test pictures did not show in Live mode on this desk.

### Tests with the real models (`PipelineInstrumentedTest`)

18 of 18 pass on the Pixel 8a with the current code (last change: one model manager, no cooling
rule; 73 seconds for the whole class on a warm phone). The first version had 17 tests and all 17
passed (30 seconds for the whole class). The values in the last column are from that first
run, except in the rows `d1`, `d2` and `d5`. The answers in `d1` are from the current run. The
times in `d1` and the rows `d2` and `d5` are from the final run, where the YOLO median was
194 ms (first version: 166 to 168 ms). The run with the reworded descriptions came right
after 45 minutes of comparison runs on a warm phone, and the last run was on a warm phone
too. Their times are not comparable (for example 3.2 s to the first token in `d1`) and are
not listed.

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
| `d1_pipeline_fileMode_alwaysRunsTheVlmAndReturnsAnAction` | Whole pipeline with the default scenario | `bus.jpg`: answer "DO_NOT_GRAB: a person, an animal or another thing is in view", decision `DO_NOT_GRAB` (with the old descriptions: `MOVE_AROUND`). `zidane.jpg` (two people): the same answer, decision `DO_NOT_GRAB`. In the final run: first token 1809 ms, total 2304 ms. |
| `d2_pipeline_reflexFiresOnTheSecondFrameAndSkipsTheVlm` | Reflex rule | largest box 47%, decision `WAIT` (reflex), VLM not run |
| `d3_pipeline_cancelledRunReturnsNoAction` | A cancelled run sends no action | pass |
| `d4_pipeline_sceneTextIsShortenedWhenThePromptIsNearlyFull` | Detector text is shortened to fit | prompt 478 tokens, note shown |
| `d5_pipeline_vlmFailureGivesTheStandardError` (new) | With a stand-in VLM: the answer "do not grab" gives `DO_NOT_GRAB`; an empty answer, an answer with no allowed action and a VLM that cannot run all give `ERROR` with a note that starts with "VLM error:" | pass |

The VLM answer on the phone starts with the same words as the answer from the ExecuTorch
Python runtime in the notebook ("In the image, there is a large blue and white bus parked on
a street. The bus is adorned with a ..."). The texts differ after that, which is expected:
the exact wording depends on the image resize filter.

### One copy of the models (`ModelManagerTest`)

3 of 3 pass on the Pixel 8a with the current code (27 seconds). The tests play two screens of
the app on one `ModelManager` with the real models and compare the loaded pipeline objects.

| Test | What it shows |
| --- | --- |
| `secondScreenUsesTheModelsOfTheFirst` | A second screen gets the pipeline of the first one (nothing is loaded again). When the first screen ends, the models stay. When the last screen ends, they are released. A screen that starts later loads them again. |
| `screenThatStartsWhileTheOldOneEndsKeepsTheModels` | The old screen ends first while the inference thread is busy, and the new screen starts before the release has run: the models are kept, not released and loaded again. |
| `newVlmThreadCountAndExplicitLoadLoadAgain` | Another VLM thread count needs a new load, and an explicit load (after an import) always loads again. |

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
  was removed again. (First version and the `singleTask` build. The app no longer reads the
  thermal status.)
- The APKs of the second and the final version were installed the same way: Success, both
  models loaded (675 to 681 MB total PSS), one activity instance, no crash.
- The current APK (reworded action descriptions) was installed after an uninstall of the test
  build: Success, both models loaded (778 MB total PSS with the camera on), camera bound, no
  crash.
- The last APK (reflex limit in Settings) was installed over it: Success, both models loaded,
  no crash. It was copied to `/sdcard/Apps/Install xAgent.apk`: 72,703,251 bytes, SHA-256 on
  the phone equal to the local file.
- **Found with that APK, fixed in the next one:** when the app was open while the new APK was
  installed, Android (system UI) started it again with a cleared task about 0.7 seconds after
  the first start. The app then loaded its models twice in one process: total PSS 1173 to
  1179 MB for a moment, then the first copy was released ("Models released" in the log) and
  the app ran normally (one activity, camera bound, detection every second). Seen 2 times out
  of 2 with an install over the running app, and not after a plain stop and start (one load,
  772 MB).
- The current APK (one model manager, no cooling rule) was installed over the running app 7
  times: one load each time (see "Versions tested"). After the device tests it was installed
  again after an uninstall of the test build: Success, both models loaded, camera bound, no
  crash. It was copied to `/sdcard/Apps/Install xAgent.apk`: 72,703,251 bytes, SHA-256 on the
  phone equal to the local file.

### Not checked on the Pixel 8a

The test tooling never unlocked the phone. The owner unlocked it, and the screen was then read
with `adb` (screen text and screenshots). These were **not** checked on the real phone (most
were checked on the emulator with the first version, see the next section):

- Live mode in landscape. The camera permission was granted with `adb`, so the permission
  dialog was not seen either.
- File mode with a video and its slider. (Decoding of images and videos and the whole pipeline
  on files are covered by the tests above. One picture was picked through the system file
  picker with the last build, see "Versions tested".)
- Light theme and large font on the phone's own screen. All screenshots are in dark theme.
- Live mode runs longer than about 90 seconds.
- Installing by tapping the APK in a file manager ("Install unknown apps" prompt).

## Emulator results

Checked by driving the app with `adb` and reading screenshots and logs. Debug build, then the
R8 release build (same results, no crash, no link error).

These checks were made with the **first version** and were not repeated after the later
changes. Rows marked "(removed later)" describe features the final app no longer has.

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
| Prompt and Actions: delete `STOP`, the reflex action falls back to `MOVE_FORWARD` with a notice (the fallback action too; removed later) | Pass |
| Prompt and Actions: settings survive an app restart | Pass |
| Token budget: OK at 184 tokens, warning at 438, save blocked at 528 | Pass |
| Reset to defaults | Pass |
| Test on current image: shows the action, does not call the robot (removed later) | Pass |
| About screen contents | Pass |
| Dark theme | Pass |
| Largest font (2.0) and largest display size | Pass, after two fixes (see below) |
| Thermal override 3: "Cooling down", detection every 2 s, automatic VLM paused; reset: back to 1 s (removed later) | Pass |
| Screen stays on in Live mode only (`FLAG_KEEP_SCREEN_ON`) | Pass |
| App on a 16 KB page-size system image | Runs, with Android's page-size compatibility notice at start (see Known warnings) |

Not checked on the emulator either: the red reflex state in Live mode, overlay alignment on
real moving objects, real physical rotation, and the "Send actions to robot from file mode"
switch with its debug line (both removed later).

Emulator numbers, for completeness only (x86_64 desktop CPU, **not** phone numbers): memory
after loading 790 to 836 MB PSS, after a VLM run 910 to 921 MB; YOLO median 108 to 116 ms in
the test.

## Unit tests

`./gradlew testDebugUnitTest`: 134 tests, 0 failures, 0 errors, 0 skipped.

| Class | Tests | Covers |
| --- | --- | --- |
| `ActionRulesTest` | 17 | the default actions; action name rules (also the reserved name `ERROR`), add, rename, delete, reorder, reflex action reset |
| `AnswerParserTest` | 13 | first allowed action in the answer; `GRAB` is not found inside `DO_NOT_GRAB`; an empty answer and an answer with no allowed action count as failed |
| `BpeTokenizerTest` | 10 | 23 reference vectors from the Hugging Face tokenizer, special tokens, Unicode |
| `ContrastTest` | 6 | the official brand color values; WCAG AA contrast of the text pairs in both themes and on the overlay (4.5:1), lines and icons (3:1) |
| `LetterboxTest` | 9 | letterbox scale and padding, mapping boxes back |
| `ModelFilesTest` | 15 | folder scan, missing files, accepted file names, import target |
| `NmsTest` | 10 | IoU and non-maximum suppression |
| `OverlayGeometryTest` | 6 | where the image and its boxes sit on screen |
| `PromptBuilderTest` | 16 | final prompt text, validation, token budget levels |
| `ReflexRuleTest` | 9 | 2 frames in a row, threshold, reset |
| `SceneTextTest` | 7 | "person (92%) left, near" wording and shortening |
| `SettingsCodecTest` | 8 | saving and loading settings, bad values, the reflex action of a fresh install, the range of the reflex limit |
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

Release APK (`Install xAgent.apk`, current): 72,703,251 bytes, signed with APK Signature
Scheme v2, `lib/arm64-v8a` only, no model files inside, zip-aligned for 16 KB. SHA-256:
`c8364c46f7d7826d1c3201b23e0fb2d5832aaf19f8bc71cda941023bd203bdc9`. (Earlier APKs had the
same size: `3b7aad10...80b3` with the reflex limit setting, `a0e3ccae...a7d0` with the
reworded descriptions and without that setting, `4fb3e922...4477` before the rewording.)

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
| Both models were loaded twice (1381 MB instead of about 700 MB) when the app was started by an intent while it was already open: Android made a second `MainActivity`, and with it a second view model and a second copy of the models | Memory reading on the Pixel 8a | `android:launchMode="singleTask"`. Checked on the phone: the second start is delivered to the running activity, one instance, one load. |
| After the default actions changed, a fresh install would have used the first action (`GRAB`) as the reflex action instead of `WAIT`: with nothing stored, the settings loader fell back to "`STOP`, else the first action" | Unit test `nothingStoredGivesDefaults` | The loader uses the default reflex action when the list has it. New unit test. |
| Both models were loaded twice again (1173 to 1179 MB for a moment) when the app was open while a new APK was installed: Android started the app, then finished that screen and started a second one before the first was destroyed. `singleTask` does not prevent this. Each view model had its own `ModelManager` | Log and memory reading on the Pixel 8a | One `ModelManager` for the whole app, owned by the application and shared by the view models. 7 installs over the running app: one load each time. New device tests (`ModelManagerTest`). |

## Known warnings and limits

- **The answer parser looks for action names only.** "Don't grab it" is read as `GRAB`
  (`AnswerParserTest.aNegationInOtherWordsIsNotUnderstood`). `DO_NOT_GRAB`, "do not grab" and
  "Do-not-grab" are read as `DO_NOT_GRAB`.
- **The small VLM is often wrong in the default scenario.** 24 of 34 test pictures as
  expected. When the detector finds nothing it mostly says `GRAB` (7 of 9 pictures), and it
  almost never says `MOVE_AROUND`. In Live mode with a laptop in view it said `GRAB` once in
  9 runs. 30 wordings were compared and none fixed all of this
  (see "Choosing the default action descriptions").
- **No slowdown when the phone is warm.** The cooling rule was removed. In a long Live session
  the phone gets warm and Android slows the processor: a VLM run took 5.4 s at thermal status 2
  and 3.8 to 4.5 s at status 1 (about 2.5 s on a cool phone). Long runs (heat, battery) were
  not measured.
- **Deleting the reflex action** moves the reflex role to `STOP` if the list has it, else to
  the first action. With the default list, deleting `WAIT` makes `GRAB` the reflex action. The
  app shows a notice when this happens.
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
- How good the decisions are outside the 34 test pictures. The pictures show one desk and a
  few sample photos; the wording was chosen on the same pictures it is reported on. No tools,
  cables alone, animals or food were in the set.
- The notebook inside Google Colab, including the Google Drive cells.
- Other phones, other Android versions, a real 16 KB device.
- A real robot or other receiver. `RobotLink.onAction` was only checked through its log line
  and counter.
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
scripts/itest.sh <serial> ModelManagerTest

# 5b. Decisions on your own pictures (optional). The first run creates the folder and is skipped.
#     Then copy decision_test.json and the pictures it names, and run it again.
scripts/itest.sh <serial> DecisionQualityTest
adb push decision_test.json laptop.jpg /sdcard/Android/data/com.deniz.xagentcv/files/test_media/decision/
scripts/itest.sh <serial> DecisionQualityTest
adb shell cat /sdcard/Android/data/com.deniz.xagentcv/files/test_media/decision/results.txt

# 6. One copy of the models: install the release APK while the app is open, start it, read the log.
#    Expected: one "before loading models" line and no "Models released" line.
adb install -r "release/Install xAgent.apk"
adb shell am start -n com.deniz.xagentcv/.MainActivity
adb logcat -d -s XAgentModels:I XAgentMemory:I
```

Notes:

- Do not create the folders under `Android/data/com.deniz.xagentcv` with `adb shell mkdir`.
  Folders made by the shell are not readable by the app.
- `adb uninstall` and `pm clear` delete the model files in that folder.
- For an x86_64 emulator add `-PemulatorAbi` to the Gradle commands.
- Run `RuntimeSmokeTest` one method at a time (`RuntimeSmokeTest#b1_...`), because `b2` and
  `b3` end the process on purpose.
