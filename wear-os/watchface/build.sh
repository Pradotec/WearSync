#!/bin/bash
# Builds the watch faces, has Google's validator check each, and puts them into the watch app, with their previews. Only needed
# after a change of a face: the result is kept in the repository, because Wear OS takes updates of a face from the same key only.
#   ANDROID_HOME, VALIDATOR (validator-push-cli.jar), KEYSTORE, KEYSTORE_PASSWORD_FILE, KEY_ALIAS
set -euo pipefail
cd "$(dirname "$0")"
tools=$(ls -d "$ANDROID_HOME"/build-tools/* | tail -1)
platform=$(ls -d "$ANDROID_HOME"/platforms/android-* | tail -1)/android.jar
work=$(mktemp -d)
trap 'rm -r "$work"' EXIT
mkdir -p ../app/src/main/assets/faces
export tools platform work
one() {
    face=$1 name=com.pradotec.wearsync.watchfacepush.$1
    "$tools/aapt2" compile --dir "src/$face/res" -o "$work/$face.zip"
    "$tools/aapt2" link -I "$platform" --manifest src/AndroidManifest.xml --rename-manifest-package "$name" --rename-resources-package "$name" -o "$work/$face.raw" "$work/$face.zip"
    "$tools/zipalign" -f 4 "$work/$face.raw" "$work/$face.aligned"
    "$tools/apksigner" sign --v4-signing-enabled false --ks "$KEYSTORE" --ks-key-alias "$KEY_ALIAS" --ks-pass "file:$KEYSTORE_PASSWORD_FILE" --out "$work/$face.apk" "$work/$face.aligned"
    java -jar "$VALIDATOR" --apk_path="$work/$face.apk" --package_name=com.pradotec.wearsync > "$work/$face.result"
    grep -q 'Validation is successful' "$work/$face.result" || { echo "$face was refused"; cat "$work/$face.result"; exit 1; }
    cp "$work/$face.apk" "../app/src/main/assets/faces/$face.apk"
    grep -oE 'token: *\S+' "$work/$face.result" | sed 's/token: *//' > "$work/$face.token"
    test -s "$work/$face.token"
}
export -f one
xargs -P 4 -I {} bash -euo pipefail -c 'one {}' < faces.txt
{
    printf '<?xml version="1.0" encoding="utf-8"?>\n<!-- Written by watchface/build.sh. -->\n<resources>\n'
    while read -r face; do printf '    <string name="watch_face_token_%s" translatable="false">%s</string>\n' "$face" "$(cat "$work/$face.token")"; done < faces.txt
    printf '</resources>\n'
} > ../app/src/main/res/values/watch_face.xml
