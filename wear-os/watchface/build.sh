#!/bin/bash
# Builds the watch face, has Google's validator check it, and puts it into the watch app. Only needed after a change of the
# face: the result is kept in the repository, because Wear OS takes updates of a face from the same key only.
#   ANDROID_HOME, VALIDATOR (validator-push-cli.jar), KEYSTORE, KEYSTORE_PASSWORD_FILE, KEY_ALIAS
set -euo pipefail
cd "$(dirname "$0")"
tools=$(ls -d "$ANDROID_HOME"/build-tools/* | tail -1)
platform=$(ls -d "$ANDROID_HOME"/platforms/android-* | tail -1)/android.jar
work=$(mktemp -d)
trap 'rm -r "$work"' EXIT
"$tools/aapt2" compile --dir src/main/res -o "$work/res.zip"
"$tools/aapt2" link -I "$platform" --manifest src/main/AndroidManifest.xml -o "$work/raw.apk" "$work/res.zip"
"$tools/zipalign" -f 4 "$work/raw.apk" "$work/aligned.apk"
"$tools/apksigner" sign --v4-signing-enabled false --ks "$KEYSTORE" --ks-key-alias "$KEY_ALIAS" --ks-pass "file:$KEYSTORE_PASSWORD_FILE" --out "$work/face.apk" "$work/aligned.apk"
java -jar "$VALIDATOR" --apk_path="$work/face.apk" --package_name=com.pradotec.wearsync | tee "$work/result"
token=$(grep -oE 'token: *\S+' "$work/result" | sed 's/token: *//')
test -n "$token"
mkdir -p ../app/src/main/assets
cp "$work/face.apk" ../app/src/main/assets/watchface.apk
printf '<?xml version="1.0" encoding="utf-8"?>\n<!-- Written by watchface/build.sh. -->\n<resources>\n    <string name="watch_face_token" translatable="false">%s</string>\n</resources>\n' "$token" > ../app/src/main/res/values/watch_face.xml
