#!/bin/bash
# The shared code's checks (lampa-native/tools/check.sh: lint, javac -Werror, its host tests), then this repository's:
# its classes compiled against the TV app's with every lint an error, and its host tests.
set -euo pipefail
cd "$(dirname "$0")/.."
N=lampa-native
"$N/tools/check.sh"
SDK="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
JAR="$SDK/platforms/android-36/android.jar"
JSON=$N/tools/lib/json-20260814.jar
shellcheck build.sh tools/*.sh
out=$(mktemp -d "${TMPDIR:-/tmp}/lampax-mobile-check.XXXXXX")
javac --release 21 -nowarn -encoding UTF-8 -cp "$JAR:$N/tools/lib/okhttp-3.12.13.jar:$N/tools/lib/okio-1.17.5.jar" \
    -d "$out/app" "$N"/app/src/local/lampanative/*.java
javac --release 21 -Xlint:all -Xlint:-deprecation -Werror -encoding UTF-8 -cp "$JAR:$out/app" -d "$out/mobile" src/local/lampanative/*.java
# The pure classes (no android.*) and their tests on the Mac's JVM, by lampa-native's runner.
pure=()
while IFS= read -r f; do pure+=("$f"); done < <(grep -L '^import android\.' src/local/lampanative/*.java)
javac --release 21 -Xlint:all -Werror -encoding UTF-8 -cp "$JSON" -d "$out/test" \
    ${pure[@]+"${pure[@]}"} test/local/lampanative/*.java "$N/tools/TestRunner.java"
java -ea -cp "$out/test:$JSON" TestRunner "$out/test"
tools/parity/parity.sh
