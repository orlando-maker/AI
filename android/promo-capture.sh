#!/usr/bin/env bash
# Emulator side of the promo capture: tidy status bar, run the capture test, pull the pictures.
set -x
O=capture-out
adb root; sleep 4; adb wait-for-device
adb shell cmd alarm set-timezone America/Los_Angeles || adb shell setprop persist.sys.timezone America/Los_Angeles
adb shell settings put global auto_time 0
adb shell "date -u 123018002026.00"
adb shell wm size 1280x2856; adb shell wm density 480
adb shell settings put global window_animation_scale 0; adb shell settings put global transition_animation_scale 0
adb shell settings put system screen_off_timeout 1800000
adb shell cmd uimode night no
adb shell cmd overlay enable com.android.internal.systemui.navbar.gestural
adb install -r -g android/app/build/outputs/apk/debug/app-debug.apk
adb install -r -g android/app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell settings put global sysui_demo_allowed 1
D="adb shell am broadcast -a com.android.systemui.demo -e command"
$D enter; $D clock -e hhmm 1000; $D battery -e level 100 -e plugged false; $D network -e wifi show -e level 4 -e fully true; $D network -e mobile show -e datatype none -e level 4 -e fully true; $D notifications -e visible false
sleep 2
timeout 1500 adb shell am instrument -w -e class com.orlandonell.tailtrack.PromoCapture com.orlandonell.tailtrack.test/androidx.test.runner.AndroidJUnitRunner | tee $O/instrument.log
adb pull /sdcard/Android/data/com.orlandonell.tailtrack/files/promo $O/ || true
adb logcat -d -t 3000 | grep -iE 'tailtrack|AndroidRuntime|maplibre' | tail -400 > $O/logcat.txt
true
