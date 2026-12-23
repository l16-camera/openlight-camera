#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
sdk="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
platform="${ANDROID_PLATFORM:-android-36}"
tools="$sdk/build-tools/${ANDROID_BUILD_TOOLS:-36.0.0}"
jar="$sdk/platforms/$platform/android.jar"
out="$(mktemp -d)"
trap 'rm -rf "$out"' EXIT
mkdir "$out/classes" "$out/dex"
javac --release 8 -classpath "$jar" -d "$out/classes" ProbeActivity.java
"$tools/d8" --min-api 23 --lib "$jar" --output "$out/dex" "$out"/classes/co/openlight/moduleprobe/*.class
"$tools/aapt2" link -I "$jar" --manifest AndroidManifest.xml -o "$out/base.apk"
(cd "$out/dex" && zip -q "$out/base.apk" classes.dex)
"$tools/zipalign" -f 4 "$out/base.apk" "$out/aligned.apk"
"$tools/apksigner" sign --ks "${ANDROID_DEBUG_KEYSTORE:-$HOME/.android/debug.keystore}" \
  --ks-pass pass:android --out "${1:-/tmp/l16-module-probe.apk}" "$out/aligned.apk"
