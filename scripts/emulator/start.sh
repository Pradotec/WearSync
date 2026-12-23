#!/usr/bin/env bash
# Starts a Wear OS 6 emulator, as the OnePlus Watch 4 runs, and waits until it is usable.
set -euo pipefail
image='system-images;android-36;android-wear-signed;x86_64'
export PATH=$PATH:$ANDROID_HOME/platform-tools
sdkmanager=$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager
yes | "$sdkmanager" --licenses >/dev/null || true
"$sdkmanager" emulator platform-tools "$image" >/dev/null
echo no | "$ANDROID_HOME/cmdline-tools/latest/bin/avdmanager" create avd --force -n watch -k "$image" -d wearos_large_round
nohup "$ANDROID_HOME/emulator/emulator" -avd watch -no-window -no-audio -no-boot-anim -no-snapshot -camera-back none \
  -gpu swiftshader_indirect -memory 3072 > "$1/emulator.txt" 2>&1 &
timeout 60 adb wait-for-device
timeout 300 adb shell 'until [ "$(getprop sys.boot_completed)" = 1 ]; do sleep 1; done'
adb shell settings put global stay_on_while_plugged_in 7
adb shell getprop ro.build.fingerprint
