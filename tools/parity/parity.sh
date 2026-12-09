#!/bin/bash
# The plugin's watch.hashOf and the native's WatchPlaceRow.hashOf over the same recorded fixtures (SCHEMA.md); fails on any difference.
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
root="$here/../.."
N="$root/lampa-native"
JSON="$N/tools/lib/json-20260814.jar"
shopt -s nullglob
fixtures=("$here"/fixtures/*.json "$here"/sample/*.json)
[ ${#fixtures[@]} -gt 0 ] || { echo "parity: no fixtures"; exit 1; }
out=$(mktemp -d "${TMPDIR:-/tmp}/lampax-parity.XXXXXX")
trap 'rm -rf "$out"' EXIT
pure=()
while IFS= read -r f; do pure+=("$f"); done < <(grep -L '^import android\.' "$N"/app/src/local/lampanative/*.java)
javac --release 21 -nowarn -encoding UTF-8 -cp "$JSON" -d "$out/cls" "${pure[@]}" "$here/NativeParity.java"
java -cp "$out/cls:$JSON" local.lampanative.NativeParity "${fixtures[@]}" > "$out/native.json"
node "$here/plugin.mjs" "${fixtures[@]}" > "$out/plugin.json"
node "$here/compare.mjs" "$out/plugin.json" "$out/native.json"
