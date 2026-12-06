#!/bin/bash
# Runs instrumented tests on one device and prints one line per test with its real status.
# "OK" from the plain runner is not enough: a test skipped by an assumption also counts as OK.
#
# Usage: scripts/itest.sh <adb serial> <Class or Class#method> [extra "am instrument" args]
# Example: scripts/itest.sh <serial from "adb devices"> PipelineInstrumentedTest -e yoloThreads 4 -e vlmThreads 4
set -u
SERIAL="$1"; TEST="$2"; shift 2
ADB="${ANDROID_HOME:-$HOME/Android/Sdk}/platform-tools/adb"
OUT="${TMPDIR:-/tmp}/xagentcv_itest_raw.txt"

"$ADB" -s "$SERIAL" shell am instrument -w -r "$@" -e class "com.deniz.xagentcv.$TEST" \
    com.deniz.xagentcv.test/androidx.test.runner.AndroidJUnitRunner > "$OUT" 2>&1

python3 - "$OUT" <<'PY'
import re, sys

lines = open(sys.argv[1], errors="replace").read().splitlines()
names = {0: "PASS", -1: "ERROR", -2: "FAIL", -3: "IGNORED", -4: "SKIPPED (assumption)"}
results, test, stack = [], None, ""
i = 0
while i < len(lines):
    line = lines[i]
    m = re.match(r"INSTRUMENTATION_STATUS: test=(.*)", line)
    if m:
        test = m.group(1)
    m = re.match(r"INSTRUMENTATION_STATUS: stack=(.*)", line)
    if m:
        stack = m.group(1)
        j = i + 1
        while j < len(lines) and not lines[j].startswith("INSTRUMENTATION_"):
            stack += "\n" + lines[j]
            j += 1
    m = re.match(r"INSTRUMENTATION_STATUS_CODE: (-?\d+)", line)
    if m:
        code = int(m.group(1))
        if code != 1:  # 1 = test started
            results.append((test, code, stack))
        stack = ""
    i += 1

for test, code, stack in results:
    print(f"{names.get(code, code):22} {test}")
    if code in (-1, -2, -4) and stack:
        print("    " + "\n    ".join(stack.splitlines()[:6]))

tail = [l for l in lines if l.startswith(("INSTRUMENTATION_RESULT", "INSTRUMENTATION_CODE", "OK ("))
        or "Process crashed" in l or "Tests run" in l]
print("\n".join(tail[-6:]))
PY
