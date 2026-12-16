#!/bin/bash
# Builds build/lampax-mobile.apk with plain SDK tools, as lampa-native/app/build.sh builds the TV app: this repository's
# own classes (src/) on top of the TV app's (the lampa-native submodule: PlayProxy, Alloha, Turbo… are shared).
# CRONET=1: Cronet inside (lampa-native/tools/cronet.sh), for Android 9 to 13, whose system has no Chromium network
#           stack: Alloha's CDN cuts off any other handshake. Written to build/lampax-mobile-cronet.apk.
# UPDATE_REPO=owner/name: the releases the app updates itself from (manifest meta-data update_repo); none: it never asks.
# DEBUGGABLE=1: for the emulator. KEYSTORE, KS_PASS, KEY_ALIAS: release signing; else the local debug key.
set -euo pipefail
cd "$(dirname "$0")"
N=lampa-native
[ -f "$N/app/build.sh" ] || { echo "the lampa-native submodule is missing: git submodule update --init" >&2; exit 1; }
SDK="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
BT="$SDK/build-tools/36.1.0"
JAR="$SDK/platforms/android-36/android.jar"
for j in okhttp-3.12.13 okio-1.17.5; do # fetched and checked by lampa-native/tools/check.sh
    [ -f "$N/tools/lib/$j.jar" ] || { echo "$N/tools/lib/$j.jar is missing: run tools/check.sh" >&2; exit 1; }
done
CP="$JAR:$N/tools/lib/okhttp-3.12.13.jar:$N/tools/lib/okio-1.17.5.jar"
D8_LIBS=("$N/tools/lib/okhttp-3.12.13.jar" "$N/tools/lib/okio-1.17.5.jar")
SRC=("$N"/app/src/local/lampanative/*.java src/local/lampanative/*.java)
OUT=lampax-mobile
if [ "${CRONET:-}" = 1 ]; then
    "$N/tools/cronet.sh"
    for j in "$N"/tools/lib/cronet/jars/*.jar; do CP="$CP:$j"; D8_LIBS+=("$j"); done
    SRC+=("$N"/app/cronet/local/lampanative/*.java "$N"/app/cronet/androidx/core/os/*.java)
    OUT=lampax-mobile-cronet
fi

UPDATE_REPO=${UPDATE_REPO:-}
if [ -n "$UPDATE_REPO" ] && [[ ! $UPDATE_REPO =~ ^[A-Za-z0-9._-]+/[A-Za-z0-9._-]+$ ]]; then
    echo "UPDATE_REPO must be owner/name" >&2
    exit 1
fi

rm -rf build && mkdir -p build/classes build/res
sed -e "s|android:name=\"update_repo\" android:value=\"\"|android:name=\"update_repo\" android:value=\"$UPDATE_REPO\"|" AndroidManifest.xml > build/AndroidManifest.xml
cp -R "$N/app/res/." build/res/ # the TV app's drawables (icon) and its network config, which TurboCheck's screen uses
cp -R res/. build/res/
DEBUG=()
if [ "${DEBUGGABLE:-}" = 1 ]; then DEBUG=(--debug-mode); fi
at=$(git log -1 --format=%ct 2>/dev/null || date +%s)
"$BT/aapt2" compile --dir build/res -o build/res.zip
"$BT/aapt2" link -o build/unsigned.apk -I "$JAR" --manifest build/AndroidManifest.xml -R build/res.zip \
    --target-sdk-version 30 --replace-version --version-code $(((at - 1577836800) / 60)) \
    --version-name "$(git describe --tags --always 2>/dev/null || echo dev)" ${DEBUG[@]+"${DEBUG[@]}"}
javac -encoding UTF-8 --release 21 -nowarn -classpath "$CP" -d build/classes "${SRC[@]}"
DEX=(build/classes/local/lampanative/*.class)
if [ "${CRONET:-}" = 1 ]; then DEX+=(build/classes/androidx/core/os/*.class); fi
"$BT/d8" --release --min-api 28 --lib "$JAR" --output build "${D8_LIBS[@]}" "${DEX[@]}"
stamp=$(date -u -r "$at" +%Y%m%d%H%M.%S 2>/dev/null || date -u -d "@$at" +%Y%m%d%H%M.%S)
(cd build && TZ=UTC touch -t "$stamp" classes.dex && TZ=UTC zip -qX unsigned.apk classes.dex)
if [ "${CRONET:-}" = 1 ]; then
    rm -rf build/lib && cp -R "$N/tools/lib/cronet/jni" build/lib
    find build/lib -type f -exec env TZ=UTC touch -t "$stamp" {} +
    (cd build && TZ=UTC zip -qXr unsigned.apk lib)
fi
"$BT/zipalign" -f 4 build/unsigned.apk build/aligned.apk
if [ -n "${KEYSTORE:-}" ]; then
    sign=(--ks "$KEYSTORE" --ks-pass env:KS_PASS ${KEY_ALIAS:+--ks-key-alias "$KEY_ALIAS"})
else
    sign=(--ks "$HOME/.android/debug.keystore" --ks-pass pass:android)
fi
"$BT/apksigner" sign "${sign[@]}" --v1-signing-enabled false --v4-signing-enabled false --out "build/$OUT.apk" build/aligned.apk
echo "Built build/$OUT.apk"
