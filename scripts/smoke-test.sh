#!/usr/bin/env bash
# Runs inside the CI Android emulator: install the APK, hand it a picture,
# let it convert, and fail unless the app logs a finished design.
set -u
APK="$1"; IMG="$2"
PKG=com.navyasree.nsw
# Some emulator boots ignore the configured heap and give apps 16 MB. Set a phone-like heap
# (a 6 GB phone gives large-heap apps ~512 MB) and restart the Android runtime to apply it.
adb root >/dev/null 2>&1 && sleep 3 && adb wait-for-device
adb shell setprop dalvik.vm.heapgrowthlimit 256m
adb shell setprop dalvik.vm.heapsize 512m
adb shell stop && sleep 2 && adb shell start
for i in $(seq 1 90); do
  [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = "1" ] && break
  sleep 2
done
sleep 10
echo "heap: $(adb shell getprop dalvik.vm.heapgrowthlimit) / $(adb shell getprop dalvik.vm.heapsize)"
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
