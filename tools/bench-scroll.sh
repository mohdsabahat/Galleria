#!/bin/bash
# Scroll benchmark for the grid spike. usage: tools/bench-scroll.sh <span> <clear-data 1|0> [swipes]. Needs adb + a connected device.
# usage: run.sh <span> <clear: 1|0>
export MSYS_NO_PATHCONV=1
PKG=dev.sabahat.photos
adb shell am force-stop $PKG
[ "$2" = 1 ] && { adb shell pm clear $PKG >/dev/null; adb shell pm grant $PKG android.permission.READ_MEDIA_IMAGES; }
adb logcat -c
adb shell am start -n $PKG/.ui.MainActivity --ei span $1 --ez stress true >/dev/null; sleep 6
adb shell dumpsys gfxinfo $PKG reset >/dev/null
for i in $(seq 1 ${3:-40}); do adb shell input swipe 600 700 600 2300 70; done
sleep 3
adb shell dumpsys gfxinfo $PKG | grep -E "Total frames|^Janky frames:|50th percentile|90th percentile|99th percentile|Frame deadline missed:|Slow bitmap"
adb logcat -d -s GridSpike | grep -E "scroll:|idle:" | tail -6
