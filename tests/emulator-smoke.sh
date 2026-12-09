#!/usr/bin/env bash
set -uo pipefail
mkdir -p screenshots
adb logcat -c || true
gradle --no-daemon :app:connectedDebugAndroidTest --stacktrace
RESULT=$?
adb logcat -d -v threadtime > screenshots/emulator-logcat.txt || true
adb shell wm size 1440x3120 || true
adb shell wm density 512 || true
adb shell am start -n com.soniq.music/.MainActivity || true
sleep 5
adb exec-out screencap -p > screenshots/soniq-home.png || true
exit "$RESULT"
