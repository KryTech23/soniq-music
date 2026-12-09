#!/usr/bin/env bash
set -uo pipefail
mkdir -p screenshots
adb logcat -c || true
gradle --no-daemon :app:connectedDebugAndroidTest --stacktrace
RESULT=$?
adb logcat -d -v threadtime > screenshots/emulator-logcat.txt || true
# connectedAndroidTest removes the application after the test.
# Reinstall before capturing the screenshot so we image SONIQ, not the launcher.
gradle --no-daemon :app:installDebug || true
adb shell pm grant com.soniq.music android.permission.READ_EXTERNAL_STORAGE || true
adb shell wm size 1440x3120 || true
adb shell wm density 512 || true
adb shell am start -n com.soniq.music/.MainActivity || true
sleep 5
adb exec-out screencap -p > screenshots/soniq-home.png || true
adb shell input tap 422 2860 || true
sleep 2
adb exec-out screencap -p > screenshots/soniq-search.png || true
adb shell input tap 720 2860 || true
sleep 2
adb exec-out screencap -p > screenshots/soniq-discover.png || true
adb shell input tap 1010 2860 || true
sleep 2
adb exec-out screencap -p > screenshots/soniq-library.png || true
adb shell input tap 1300 2860 || true
sleep 2
adb exec-out screencap -p > screenshots/soniq-settings.png || true
exit "$RESULT"
