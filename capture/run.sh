#!/bin/bash
mkdir -p shots; cd "$(dirname "$0")/.."
APK=$(ls app/build/outputs/apk/release/*x86_64*.apk | head -1); echo "APK=$APK"
adb install -r "$APK" || exit 1
adb shell settings put system accelerometer_rotation 0
shot(){ adb exec-out screencap -p > "shots/$1.png"; python3 capture/ui.py texts > "shots/$1.txt" 2>&1; echo "shot $1"; }
tap(){ python3 capture/ui.py tap "$1"; }
adb shell monkey -p com.ghostsensei.driveweb -c android.intent.category.LAUNCHER 1
sleep 2; shot 01_splash
sleep 8; shot 02_login_number
# try test-server numbers until one has an account
OK=0
for N in 9996621111 9996621234 9996622222 9996623333 9996625555 9996626666 9996627777 9996628888; do
  tap "Phone"; sleep 1
  adb shell input text "$N"; sleep 1
  [ $OK = 0 ] && shot 03_login_number_filled
  tap "Code bhejo"; sleep 7
  if python3 capture/ui.py has "OTP code"; then
    shot 04_login_otp
    tap "Code (" ; sleep 1; adb shell input text "22222"; sleep 1; shot 05_login_otp_filled
    tap "Verify"; sleep 10; shot 06_after_verify
    OK=1; break
  fi
  shot "03b_try_$N"
  tap "Back" || tap "Number badlo"; sleep 2
  for i in $(seq 1 12); do adb shell input keyevent KEYCODE_DEL; done
done
echo "LOGIN_OK=$OK"
if [ $OK = 1 ]; then
  for i in 1 2 3; do tap "Agree" && break; sleep 2; done; sleep 4; shot 07_after_terms
  tap "Continue" ; sleep 3; shot 07b
  sleep 3; shot 08_home
  adb shell input swipe 5 800 700 800 300; sleep 2; shot 09_drawer
  n=10
  for item in Web Recent Uploads Offline Starred Bots Bin "Camera backup" Settings "Help" About; do
    adb shell input swipe 5 800 700 800 300; sleep 2
    if tap "$item"; then sleep 4; shot "${n}_$(echo $item | tr ' ' '_')"; n=$((n+1)); adb shell input keyevent KEYCODE_BACK; sleep 2; fi
  done
  adb shell input swipe 5 800 700 800 300; sleep 2; tap "Settings"; sleep 3
  for row in Look Bhasha Ghost\ AI Reading Player Upload Storage Notifications Privacy About; do
    if tap "$row"; then sleep 3; shot "30_settings_$(echo $row | tr ' ' '_')"; adb shell input keyevent KEYCODE_BACK; sleep 2; fi
  done
fi
