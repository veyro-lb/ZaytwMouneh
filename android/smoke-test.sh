#!/usr/bin/env bash
# Run only with a connected test device/emulator and installed preview APK.
set -euo pipefail
pkg=com.zaytwmouneh.app.debug
activity=com.zaytwmouneh.app.NativeShopActivity
adb shell am force-stop "$pkg"
adb logcat -c
adb shell am start -W -n "$pkg/$activity"
sleep 8
adb shell pidof "$pkg" >/dev/null
if adb logcat -d -s AndroidRuntime:E | grep -F "Process: $pkg"; then
  echo "FAIL: native preview crashed during startup" >&2
  exit 1
fi
echo "PASS: native activity survived initial launch. Manually verify in-app page, offline retry, checkout, language and login."
