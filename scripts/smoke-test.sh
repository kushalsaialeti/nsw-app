#!/usr/bin/env bash
# Runs inside the CI Android emulator: install the APK, hand it a picture,
# let it convert, and fail unless the app logs a finished design.
set -u
APK="$1"; IMG="$2"
PKG=com.navyasree.nsw
adb install -r "$APK" || exit 1
adb shell am start -W -n $PKG/.app.MainActivity
sleep 5
adb shell mkdir -p /sdcard/Android/data/$PKG/files
adb push "$IMG" /sdcard/Android/data/$PKG/files/smoke.jpg
adb logcat -c
adb shell am start -n $PKG/.app.MainActivity -a android.intent.action.SEND -t image/jpeg \
  --es nsw_test_file smoke.jpg --ez nsw_autoconvert true
for i in $(seq 1 120); do
  if adb logcat -d -s NSW:* AndroidRuntime:E | grep -q -E "RESULT|conversion failed|open failed|FATAL"; then break; fi
  sleep 2
done
sleep 2
echo "----- app log -----"
adb logcat -d -s NSW:* AndroidRuntime:E | tail -60
adb exec-out screencap -p > smoke-screen.png || true
adb shell ls -l /data/data/$PKG/files/designs/ 2>/dev/null || true
adb logcat -d -s NSW:* | grep -q "RESULT ok"
