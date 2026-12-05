#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
set -e
case "$(uname)" in
  Darwin) DEF_SDK="$HOME/Library/Android/sdk" ;;
  *)      DEF_SDK="$HOME/Android/Sdk" ;;
esac
SDK="${ANDROID_SDK:-$DEF_SDK}"
P="$(cd "$(dirname "$0")" && pwd)"
cd "$P"

# Highest numeric version under a directory, rc builds skipped.
pick_dir() {
  for d in "$1"/*; do
    [ -e "$d" ] || continue
    case "$(basename "$d")" in *-rc*) continue ;; esac
    v="$(basename "$d" | grep -oE '[0-9]+(\.[0-9]+)*' | head -1)"
    [ -n "$v" ] || continue
    printf '%s\t%s\n' "$v" "$d"
  done | sort -k1,1n | tail -1 | cut -f2
}

BT="${BUILD_TOOLS:-}"
[ -n "$BT" ] || BT="$(pick_dir "$SDK/build-tools")"
[ -n "$BT" ] || BT="$SDK/build-tools/36.0.0"
AJ="${ANDROID_JAR:-}"
[ -n "$AJ" ] || AJ="$(pick_dir "$SDK/platforms")/android.jar"

KOTLINC="${KOTLINC:-$(command -v kotlinc || true)}"
if [ -z "$KOTLINC" ] || [ ! -x "$KOTLINC" ]; then
  for candidate in /opt/homebrew/bin/kotlinc /usr/local/bin/kotlinc; do
    if [ -x "$candidate" ]; then KOTLINC="$candidate"; break; fi
  done
fi
[ -n "$KOTLINC" ] || {
  echo "kotlinc not found. Install Kotlin: brew install kotlin, or sdk install kotlin" >&2
  exit 1
}
[ -f "$AJ" ] || {
  echo "android.jar not found at $AJ. Set ANDROID_JAR." >&2
  exit 1
}
[ -f proguard-rules.pro ] || {
  echo "proguard-rules.pro is missing. Restore it from the repo." >&2
  exit 1
}

echo "kotlinc   $("$KOTLINC" -version 2>&1 | head -1)"
echo "tools     $(basename "$BT")"
echo "android   $AJ"

# Intermediates go to a temp dir. The APK is the only file left in the repo.
WORK="$(mktemp -d "${TMPDIR:-/tmp}/foyer-build-XXXXXX")"
mkdir -p "$WORK/dex"

# Vector icons live in res/drawable. Compile them first, then link.
"$BT/aapt2" compile --dir res -o "$WORK/res.zip"

"$BT/aapt2" link -o "$WORK/base.apk" --manifest AndroidManifest.xml \
  -A assets -I "$AJ" --min-sdk-version 24 --target-sdk-version 36 "$WORK/res.zip"

"$KOTLINC" -no-reflect -jvm-target 17 -classpath "$AJ" -include-runtime \
  -d "$WORK/classes.jar" $(find src -name '*.kt')

# R8 shrinks the Kotlin stdlib, so the APK stays small. d8 is the fallback.
if java -cp "$BT/lib/d8.jar" com.android.tools.r8.R8 --version >/dev/null 2>&1; then
  java -cp "$BT/lib/d8.jar" com.android.tools.r8.R8 --release --min-api 24 \
    --lib "$AJ" --pg-conf proguard-rules.pro \
    --output "$WORK/dex" "$WORK/classes.jar"
else
  "$BT/d8" --lib "$AJ" --min-api 24 --output "$WORK/dex" "$WORK/classes.jar"
fi

cp "$WORK/base.apk" "$WORK/unaligned.apk"
zip -q -j "$WORK/unaligned.apk" "$WORK/dex/classes.dex"

"$BT/zipalign" -f 4 "$WORK/unaligned.apk" "$WORK/aligned.apk"
KS="${KEYSTORE:-$HOME/.android/debug.keystore}"
KS_PASS="${KS_PASS:-android}"
KEY_PASS="${KEY_PASS:-$KS_PASS}"
"$BT/apksigner" sign --ks "$KS" \
  --ks-pass "pass:$KS_PASS" --key-pass "pass:$KEY_PASS" \
  --out foyer.apk "$WORK/aligned.apk"

"$BT/apksigner" verify --print-certs foyer.apk | head -2
ls -lh foyer.apk
