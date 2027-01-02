#!/usr/bin/env bash
# Runs the keyboard's tests with real touches on emulators, sharing the work between them:
#   ./gradlew :app:assembleDebug :app:assembleDebugAndroidTest
#   tools/test_on_device.sh "emulator-5580 emulator-5582" [test,test…]
# They wipe Keyora's settings, so they refuse to run on a phone.
set -u
export MSYS_NO_PATHCONV=1
adb=${ADB:-adb}
read -ra devices <<< "${1:-emulator-5554}"
read -ra tests <<< "$(echo "${2:-monkey,everyTool,openAndClose,sideways,everyKey,game,fastThumbs,editPanel,arrangeTools,privacy,typingHelp,emojiAndClipboard,holding,gestures,cyrillic,indic,arabic,korean,composing,autocorrect}" | tr , ' ')"
out=build/device-tests; mkdir -p $out
queue=$out/queue; printf '%s\n' "${tests[@]}" > $queue; rm -f $out/*.log

run() {
  local d=$1 t
  "$adb" -s "$d" install -r -t app/build/outputs/apk/debug/app-debug.apk > /dev/null &&
  "$adb" -s "$d" install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk > /dev/null || { echo "FAIL installing on $d" > "$out/$d.log"; return; }
  "$adb" -s "$d" shell mkdir -p /data/local/tmp/keyora-lists && "$adb" -s "$d" push languages/. /data/local/tmp/keyora-lists/ > /dev/null
  for s in window_animation_scale transition_animation_scale animator_duration_scale; do "$adb" -s "$d" shell settings put global $s 0; done
  while :; do
    # One at a time takes the next test off the list
    until mkdir $queue.lock 2> /dev/null; do sleep 0.1; done
    t=$(head -1 $queue); sed -i 1d $queue; rmdir $queue.lock
    [ -n "$t" ] || break
    "$adb" -s "$d" shell am instrument -w -r -e only "$t" com.keyora.ime.test/com.keyora.ime.DeviceTests > "$out/$t.log" 2>&1
    grep -q "INSTRUMENTATION_CODE: -1" "$out/$t.log" || echo "FAIL $t did not finish cleanly" >> "$out/$t.log"
  done
}
for d in "${devices[@]}"; do run "$d" & done
wait
grep -hE "PASS|FAIL|^    |shortMsg|longMsg|stack=" $out/*.log | sed 's/INSTRUMENTATION_[A-Z]*: //'
! grep -qE "FAIL" $out/*.log
