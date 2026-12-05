#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
# debloat.sh - remove packages for user 0, with a rollback file for every success.
#
#   ./debloat.sh packages.txt --dry-run        # show what would go
#   TV=192.168.0.10:5555 ./debloat.sh packages.txt
#   TV=192.168.0.10:5555 ./debloat.sh packages.txt --rollback rollback.txt
#
# Safe by design:
#   - a package that is not installed is reported, not retried forever
#   - every success is written to the rollback file as it happens
#   - a protected-package pattern aborts the run before it starts

set -uo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
. "$HERE/lib.sh"

LIST="${1:-}"
[ -n "$LIST" ] || die "usage: TV=<serial> ./debloat.sh <packages.txt> [--dry-run] [--rollback <file>]"
[ -f "$LIST" ] || die "no such list: $LIST"
shift

DRY=0
ROLLBACK=""
while [ $# -gt 0 ]; do
  case "$1" in
    --dry-run) DRY=1 ;;
    --rollback) ROLLBACK="${2:-}"; [ -n "$ROLLBACK" ] || die "--rollback needs a file"; shift ;;
    *) die "unknown option: $1" ;;
  esac
  shift
done

SERIAL="${TV:-127.0.0.1:5555}"
require_device "$SERIAL"

# Never remove these, whatever the list says.
PROTECTED='^(android|com\.android\.systemui|com\.android\.settings|com\.android\.providers\..*|com\.android\.bluetooth|com\.android\.inputmethod\..*|com\.google\.android\.gms|com\.google\.android\.gsf|com\.google\.android\.gms\.setupwizard|com\.android\.vending|com\.android\.webview|com\.google\.android\.tv\.frameworkpackagestubs|com\.google\.android\.apps\.mediashell|com\.netflix\.(ninja|mediaclient)|com\.amazon\.amazonvideo\.livingroom|com\.amazon\.avod(\..*)?|com\.google\.android\.youtube\.tv|com\.google\.android\.youtube\.tvmusic|com\.google\.android\.apps\.youtube\.music|com\.google\.android\.youtube|com\.google\.android\.katniss|com\.google\.android\.apps\.googleassistant|app\.github\.nisrulz\.foyer\.tv)$'

TMPLIST="$(mktemp "${TMPDIR:-/tmp}/debloat.XXXXXX")"
INSTALLED="$(mktemp "${TMPDIR:-/tmp}/debloat-installed.XXXXXX")"
MISSING="$(mktemp "${TMPDIR:-/tmp}/debloat-missing.XXXXXX")"
trap 'rm -f "$TMPLIST" "$INSTALLED" "$MISSING"' EXIT

# Read the installed set once. Every adb call inside a read loop needs stdin from
# /dev/null, otherwise adb eats the loop's input and the loop stops after one line.
aadb "$SERIAL" shell pm list packages < /dev/null 2>/dev/null \
  | sed 's/^package://' | tr -d '\r' | sort -u > "$INSTALLED"

# Pass 1: validate every name. Nothing is touched until the whole list is safe.
while IFS= read -r pkg; do
  case "$pkg" in ""|\#*) continue ;; esac
  pkg="$(printf '%s' "$pkg" | tr -d '[:space:]')"
  [ -n "$pkg" ] || continue
  if ! printf '%s' "$pkg" | grep -Eq '^[A-Za-z0-9_]+(\.[A-Za-z0-9_]+)+$'; then
    die "invalid package name '$pkg' in $LIST. Nothing was changed."
  fi
  if printf '%s' "$pkg" | grep -Eq "$PROTECTED"; then
    die "refusing to remove protected package '$pkg'. Nothing was changed. Edit the list."
  fi
done < "$LIST"

# Pass 2: keep only the ones that are actually installed.
while IFS= read -r pkg; do
  case "$pkg" in ""|\#*) continue ;; esac
  pkg="$(printf '%s' "$pkg" | tr -d '[:space:]')"
  [ -n "$pkg" ] || continue
  if ! grep -qx "$pkg" "$INSTALLED"; then
    printf '%s\n' "$pkg" >> "$MISSING"
    continue
  fi
  printf '%s\n' "$pkg" >> "$TMPLIST"
done < "$LIST"

MISS_COUNT="$(wc -l < "$MISSING" | tr -d ' ')"
if [ "$MISS_COUNT" -gt 0 ]; then
  warn "$MISS_COUNT package(s) from the list are not installed on this TV, skipped"
  if [ "$MISS_COUNT" -le 12 ]; then
    while IFS= read -r pkg; do hint "$pkg"; done < "$MISSING"
  else
    hint "this is normal: the list covers many brands. Only installed names are touched."
  fi
fi

COUNT="$(wc -l < "$TMPLIST" | tr -d ' ')"
[ "$COUNT" -gt 0 ] || die "nothing to remove: every package is missing or commented out"

head1 "Plan"
say "$COUNT package(s) for $SERIAL"
if [ -n "$ROLLBACK" ]; then
  : > "$ROLLBACK"
  say "rollback file: $ROLLBACK"
fi
if [ "$DRY" = "1" ]; then
  sed 's/^/  /' "$TMPLIST"
  ok "dry run, nothing changed"
  exit 0
fi

head1 "Remove"
OK=0; MISS=0; ERR=0
while IFS= read -r pkg; do
  OUT="$(aadb "$SERIAL" shell pm uninstall --user 0 "$pkg" < /dev/null)"
  case "$OUT" in
    *Success*)
      OK=$((OK + 1)); printf '  %s%-52s%s removed\n' "$C_GRN" "$pkg" "$C_OFF"
      [ -n "$ROLLBACK" ] && printf 'cmd package install-existing %s\n' "$pkg" >> "$ROLLBACK" ;;
    *"not installed"*)
      MISS=$((MISS + 1)); printf '  %-52s already gone\n' "$pkg" ;;
    *)
      ERR=$((ERR + 1)); printf '  %s%-52s%s %s\n' "$C_YEL" "$pkg" "$C_OFF" "$OUT" ;;
  esac
done < "$TMPLIST"

head1 "Result"
say "removed $OK, already gone $MISS, failed $ERR"
aadb "$SERIAL" shell pm trim-caches 2048M < /dev/null >/dev/null 2>&1
LEFT="$(aadb "$SERIAL" shell pm list packages < /dev/null 2>/dev/null | wc -l | tr -d ' ')"
say "packages left: $LEFT"

head1 "Next"
if [ -n "$ROLLBACK" ]; then
  say "Restore later with: TV=$SERIAL scripts/restore.sh $ROLLBACK"
else
  warn "no rollback file was written. Next time pass --rollback rollback.txt"
fi
say "Reboot and check the TV: adb -s $SERIAL reboot"
[ "$ERR" -eq 0 ] || exit 1
