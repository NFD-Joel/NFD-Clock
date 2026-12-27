#!/usr/bin/env bash
# Installiert App und Tests auf dem Emulator, führt sie aus und holt die Bildschirmfotos.
set -uo pipefail
APP=$(sed -n "s/^id=//p" app.properties | tr -d "\r")
# Hängt der Startbildschirm des Emulators, soll das keine Tests verdecken.
adb shell settings put global hide_error_dialogs 1
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb logcat -c
adb shell am instrument -w $APP.test/androidx.test.runner.AndroidJUnitRunner | tee result.txt | sed 's/^/RESULT /'
mkdir -p shots
adb exec-out run-as $APP tar c -C files shots 2>/dev/null | tar x -C . || true
adb logcat -d -s AndroidRuntime:E NFD:E > shots/log.txt
sed "s/^/RESULT LOG /" shots/log.txt | head -60
cp result.txt shots/
# Neustart mit PIN: Der Wecker muss klingeln, bevor jemand entsperrt.
adb shell am instrument -w -e reboot yes -e class com.xaytag.app.RebootSeed $APP.test/androidx.test.runner.AndroidJUnitRunner | sed 's/^/BOOT /'
adb shell locksettings set-pin 1234 | sed 's/^/BOOT /'
adb reboot; sleep 20; adb wait-for-device
for i in $(seq 60); do [ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = 1 ] && break; sleep 3; done
echo "BOOT gestartet $(adb shell date | tr -d '\r')"
for i in $(seq 90); do adb logcat -d -s NFD:I | grep -q "klingelt Wecker" && break; sleep 4; done
sleep 4
adb exec-out screencap -p > shots/40-after-restart.png
{
  adb shell dumpsys user | tr -d '\r' | grep -m2 -E "State:|RUNNING"
  adb logcat -d -s NFD:V AndroidRuntime:E | tail -20
  adb shell dumpsys audio | tr -d '\r' | grep -E "USAGE_ALARM" | grep -m2 started
} | sed 's/^/BOOT /' | tee boot.txt
cp boot.txt shots/
grep -q "klingelt Wecker" boot.txt && grep -q "RUNNING_LOCKED" boot.txt || { echo "RESULT Neustart: klingelt nicht vor dem Entsperren"; exit 1; }
grep -q '^OK (' result.txt
