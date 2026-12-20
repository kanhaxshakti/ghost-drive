#!/bin/bash
mkdir -p shots; cd "$(dirname "$0")/.."
APK=$(ls app/build/outputs/apk/release/*x86_64*.apk | head -1); echo "APK=$APK"
adb install -r "$APK" || exit 1
adb shell settings put system accelerometer_rotation 0
shot(){ adb exec-out screencap -p > "shots/$1.png"; python3 capture/ui.py texts > "shots/$1.txt" 2>&1; echo "shot $1"; }
tap(){ python3 capture/ui.py tap "$1"; }
adb logcat -c
sleep 60
for i in 1 2 3 4; do tap "Wait" || break; sleep 5; done
adb shell pm grant com.ghostsensei.driveweb android.permission.POST_NOTIFICATIONS
adb shell monkey -p com.ghostsensei.driveweb -c android.intent.category.LAUNCHER 1
sleep 25; for i in 1 2 3; do tap "Wait" || break; sleep 5; done; shot 01_launch
tap "Hinglish"; sleep 4; shot 01b_hinglish
tap "Continue" || tap "Next" || tap "Get started"; sleep 3; shot 01c_after_continue
OK=0
for N in 9996621111 9996621234 9996622222 9996623333 9996625555 9996626666 9996627777 9996628888; do
  tap "Phone"; sleep 1
  adb shell input text "$N"; sleep 1
  tap "Code bhejo"; sleep 7
  if python3 capture/ui.py has "OTP code"; then
    tap "Code (" ; sleep 1; adb shell input text "22222"; sleep 1
    tap "Verify"; sleep 10
    OK=1; break
  fi
  shot "02_try_$N"
  tap "Back" || tap "Number badlo"; sleep 2
  for i in $(seq 1 12); do adb shell input keyevent KEYCODE_DEL; done
done
echo "LOGIN_OK=$OK"
if [ $OK = 1 ]; then
  for i in 1 2 3; do tap "Agree" && break; sleep 2; done; sleep 4
  tap "Continue"; sleep 6
  adb shell input swipe 5 800 700 800 300; sleep 2
  tap "Web"; sleep 6; shot 00_web_home
  visit(){
    NAME=$1; URL=$2; WAIT=$3
    tap "Search or type"; sleep 1
    adb shell input text "$URL"; sleep 1
    adb shell input keyevent KEYCODE_ENTER
    sleep 5; shot "${NAME}_early"
    sleep "$WAIT"; shot "${NAME}_late"
    adb logcat -d -s GhostShield:D GhostNav:D > "shots/${NAME}_log.txt" 2>&1
    echo "$NAME blocked lines: $(grep -c 'blocked \[' shots/${NAME}_log.txt)"
  }
  visit d3ward "d3ward.github.io/toolz/adblock.html" 60
  visit canyoublockit "canyoublockit.com" 45
  visit cnn "edition.cnn.com" 30
  visit youtube "m.youtube.com" 30
fi
adb logcat -d -s GhostShield:D GhostNav:D > shots/all_log.txt 2>&1
adb logcat -d > shots/full_logcat.txt 2>&1
