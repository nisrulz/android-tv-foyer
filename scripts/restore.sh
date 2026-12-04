#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
# restore.sh - undo debloat.sh from a rollback file.
#
#   TV=192.168.0.10:5555 ./restore.sh rollback.txt
#   TV=192.168.0.10:5555 ./restore.sh rollback.txt com.google.android.tvlauncher

set -uo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
. "$HERE/lib.sh"

FILE="${1:-}"
[ -n "$FILE" ] || die "usage: TV=<serial> ./restore.sh <rollback.txt> [extra.package ...]"
[ -f "$FILE" ] || die "no such rollback file: $FILE"
shift

SERIAL="${TV:-127.0.0.1:5555}"
require_device "$SERIAL"

TMP="$(mktemp "${TMPDIR:-/tmp}/restore.XXXXXX")"
trap 'rm -f "$TMP"' EXIT

# Accept both "cmd package install-existing <pkg>" lines and bare package names.
sed -n 's/^cmd package install-existing //p; s/^restore //p; s/^ *//p' "$FILE" > "$TMP"
for extra in "$@"; do printf '%s\n' "$extra" >> "$TMP"; done
grep -E '^[A-Za-z0-9_.]+$' "$TMP" | sort -u > "$TMP.u" && mv "$TMP.u" "$TMP"

COUNT="$(wc -l < "$TMP" | tr -d ' ')"
[ "$COUNT" -gt 0 ] || die "no package names found in $FILE"

head1 "Restore"
say "$COUNT package(s) to $SERIAL"
OK=0; FAIL=0
while IFS= read -r pkg; do
  OUT="$(aadb "$SERIAL" shell cmd package install-existing "$pkg" < /dev/null)"
  case "$OUT" in
    *installed*) OK=$((OK + 1)); printf '  %s%-52s%s restored\n' "$C_GRN" "$pkg" "$C_OFF" ;;
    *) FAIL=$((FAIL + 1)); printf '  %s%-52s%s %s\n' "$C_YEL" "$pkg" "$C_OFF" "$OUT" ;;
  esac
done < "$TMP"

head1 "Result"
say "restored $OK, failed $FAIL"
if [ "$FAIL" -gt 0 ]; then
  hint "a package that ships in /data cannot come back this way; reboot and check the TV"
  exit 1
fi
ok "all restored. Reboot to reload the stock home: adb -s $SERIAL reboot"
