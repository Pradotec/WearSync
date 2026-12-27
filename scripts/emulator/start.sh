#!/usr/bin/env bash
# Starts a Wear OS emulator and waits until it is usable: Wear OS 6, as the OnePlus Watch 4 is sold with, unless
# WEAR_API asks for another, such as 37.2 for Wear OS 7.1.
set -euo pipefail
image="system-images;android-${WEAR_API:-36};android-wear-signed;x86_64"
export PATH=$PATH:$ANDROID_HOME/platform-tools
sdkmanager=$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager
yes | "$sdkmanager" --licenses >/dev/null || true
"$sdkmanager" emulator platform-tools "$image" >/dev/null
echo no | "$ANDROID_HOME/cmdline-tools/latest/bin/avdmanager" create avd --force -n watch -k "$image" -d wearos_large_round
# The emulator reads this key when it starts, so it must exist before.
mkdir -p ~/.android && { [ -f ~/.android/adbkey ] || adb keygen ~/.android/adbkey; }
adb start-server
ready=0
# It sometimes hangs while it starts, so a second attempt.
for attempt in 1 2; do
  nohup "$ANDROID_HOME/emulator/emulator" -avd watch -no-window -no-audio -no-boot-anim -no-snapshot -camera-back none \
    -gpu swiftshader_indirect -memory 3072 > "$1/emulator-$attempt.txt" 2>&1 &
  emulator=$!
  # The connection drops while Android starts: ask until it has answered several times in a row.
  for _ in $(seq 180); do
    if [ "$(timeout 5 adb shell getprop sys.boot_completed 2>/dev/null)" = 1 ]; then ready=$((ready + 1)); else ready=0; fi
    [ "$ready" -lt 10 ] || break 2
    sleep 1
  done
  echo "Attempt $attempt did not start."
  kill "$emulator" || true
  sleep 10
done
[ "$ready" -ge 10 ] || { echo 'The emulator did not start.'; exit 1; }
# A watch on its charger covers apps with its own screen, and a watch at rest covers them with the time.
adb shell dumpsys battery unplug
adb logcat -G 16M
adb shell settings put system screen_off_timeout 2147483647
adb shell settings put global ambient_enabled 0
adb shell getprop ro.build.fingerprint
