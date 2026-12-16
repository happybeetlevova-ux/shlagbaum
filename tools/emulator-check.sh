#!/usr/bin/env bash
set -euo pipefail

sdkmanager="$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager"
avdmanager="$ANDROID_HOME/cmdline-tools/latest/bin/avdmanager"
emulator="$ANDROID_HOME/emulator/emulator"
adb="$ANDROID_HOME/platform-tools/adb"
image='system-images;android-35;google_apis;x86_64'
avd=shlagbaum-api35
device=emulator-5554
export ANDROID_AVD_HOME="$RUNNER_TEMP/shlagbaum-avd"
mkdir -p "$ANDROID_AVD_HOME"

sudo install -m 0644 /dev/null /etc/udev/rules.d/99-kvm.rules
printf '%s\n' 'KERNEL=="kvm", GROUP="kvm", MODE="0666"' | sudo tee /etc/udev/rules.d/99-kvm.rules >/dev/null
sudo udevadm control --reload-rules
sudo udevadm trigger --name-match=kvm
"$sdkmanager" "$image"
printf 'no\n' | "$avdmanager" create avd --name "$avd" --package "$image" \
  --device pixel_2 --path "$ANDROID_AVD_HOME/$avd.avd"
test -r "$ANDROID_AVD_HOME/$avd.ini"
"$emulator" -list-avds | grep -Fx "$avd"
"$emulator" -avd "$avd" -port 5554 -no-window -no-snapshot -no-audio \
  -no-boot-anim -gpu swiftshader_indirect > "$RUNNER_TEMP/emulator.log" 2>&1 &
emulator_pid=$!
trap 'kill "$emulator_pid" 2>/dev/null || true' EXIT
if ! timeout 240 bash -c 'until [[ "$(timeout 5 "$1" -s "$2" shell getprop sys.boot_completed 2>/dev/null | tr -d "\r")" == 1 ]]; do
  kill -0 "$3" 2>/dev/null || exit 1
  sleep 2
done' _ "$adb" "$device" "$emulator_pid"; then
  tail -80 "$RUNNER_TEMP/emulator.log"
  exit 1
fi

"$adb" -s "$device" shell wm size 720x1280
"$adb" -s "$device" shell wm density 320
"$adb" -s "$device" shell input keyevent KEYCODE_WAKEUP
"$adb" -s "$device" shell wm dismiss-keyguard
for flag in window_animation_scale transition_animation_scale animator_duration_scale; do
  "$adb" -s "$device" shell settings put global "$flag" 0
done
"$adb" -s "$device" install app/build/outputs/apk/debug/app-debug.apk
"$adb" -s "$device" install app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
"$adb" -s "$device" install build/paid/app/outputs/apk/debug/app-debug.apk
"$adb" -s "$device" install build/paid/app/outputs/apk/androidTest/debug/app-debug-androidTest.apk

original_package=ru.vladimir.shlagbaum
paid_package=ru.vladimir.shlagbaum.paid
run_smoke() {
  local package="$1" mode="$2"
  local log="$RUNNER_TEMP/release-smoke-$package-$mode.txt"
  if ! timeout 120 "$adb" -s "$device" shell am instrument -w -e mode "$mode" \
    "$package.test/ru.vladimir.shlagbaum.ReleaseSmoke" | tee "$log"; then
    return 1
  fi
  grep -q RELEASE_SMOKE_OK "$log"
}

passed=true
if run_smoke "$original_package" portrait && run_smoke "$paid_package" portrait; then
  "$adb" -s "$device" shell wm size 1280x720
  run_smoke "$original_package" landscape || passed=false
  run_smoke "$paid_package" landscape || passed=false
else
  passed=false
fi

mkdir -p build/rustore-screenshots
for name in 01-settings 02-panel 03-about 04-panel-landscape; do
  if "$adb" -s "$device" shell run-as ru.vladimir.shlagbaum test -s "files/$name.png"; then
    "$adb" -s "$device" exec-out run-as ru.vladimir.shlagbaum cat "files/$name.png" \
      > "build/rustore-screenshots/$name.png"
    test -s "build/rustore-screenshots/$name.png"
  else
    passed=false
  fi
done
if [[ "$passed" != true ]]; then
  "$adb" -s "$device" logcat -b crash -d -s AndroidRuntime
  exit 1
fi
