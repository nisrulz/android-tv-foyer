#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
# inventory.sh - classify the packages on a TV before any removal.
#
#   ./inventory.sh 192.168.0.10:5555            # full report
#   ./inventory.sh 192.168.0.10:5555 --unknown  # only the packages to ask about
#
# Classes, in this order:
#   KEEP        the usual apps. Never asked about, never removed.
#   STOCK HOME  the current launcher. Remove only after Foyer runs on screen.
#   BLOAT       matches packages-to-remove.txt or a known telemetry pattern.
#   CORE        system and Google plumbing. Never touched.
#   UNKNOWN     the apps nobody can classify from the name. Ask the user.
#
# Ask one question: do any UNKNOWN apps need to stay? Everything else stays
# unless the user says otherwise.

set -uo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
. "$HERE/lib.sh"

SERIAL="${1:-${TV:-}}"
[ -n "$SERIAL" ] || die "usage: inventory.sh <serial> [--unknown]"
case "${2:-}" in
  ""|--unknown) ;;
  *) die "unknown option: $2" ;;
esac
ONLY_UNKNOWN=0
[ "${2:-}" = "--unknown" ] && ONLY_UNKNOWN=1

require_device "$SERIAL"
PKG="${PKG:-app.github.nisrulz.foyer.tv}"

# The household defaults. Change this list only if the household says so.
KEEP='^(com\.netflix\.(ninja|mediaclient)|com\.amazon\.amazonvideo\.livingroom|com\.amazon\.avod(\..*)?|com\.google\.android\.youtube\.tv|com\.google\.android\.youtube\.tvmusic|com\.google\.android\.apps\.youtube\.music|com\.google\.android\.youtube|com\.android\.vending|com\.google\.android\.katniss|com\.google\.android\.apps\.googleassistant|app\.github\.nisrulz\.foyer\.tv)$'

# System and Google plumbing. Removing any of this breaks the TV.
CORE='^(android|com\.android\.|com\.google\.android\.(gms|gsf|gms\.setupwizard|webview|ext\.services|ext\.shared|packageinstaller|apps\.mediashell|tv\.frameworkpackagestubs|tv\.remote\.service|inputmethod(\..*)?|tts(\..*)?|speech(\..*)?))'

# Names that are almost always vendor telemetry or an ad service.
PATTERN='analytics|statistic|advertise|updateservice|tvmanager|autoinstalls|partnercustomizer|deviceid|recommend|tracking|telemetry'

# Launchers other than the one in use. Same rule: remove only after Foyer runs.
LAUNCH='^(com\.google\.android\.(tvlauncher|leanbacklauncher|apps\.tv\.launcherx)|com\.mitv\.tvhome\..*|com\.oneplus\.tv\.launcher|com\.haier\.launcher\..*)$'

TMP="$(mktemp "${TMPDIR:-/tmp}/foyer-inv.XXXXXX")"
KEEPF="$TMP.keep"; HOMEF="$TMP.home"; BLOATF="$TMP.bloat"
COREF="$TMP.core"; UNKF="$TMP.unknown"
KNOWN="$(mktemp "${TMPDIR:-/tmp}/foyer-known.XXXXXX")"
trap 'rm -f "$TMP" "$TMP".* "$KNOWN"' EXIT

aadb "$SERIAL" shell pm list packages < /dev/null 2>/dev/null \
  | sed 's/^package://' | tr -d '\r' | sort -u > "$TMP"
[ -s "$TMP" ] || die "no packages from $SERIAL. Run scripts/doctor.sh $SERIAL"

# The current launcher, whatever the brand calls it.
HOME_PKG="$(aadb "$SERIAL" shell cmd package resolve-activity --brief \
  -a android.intent.action.MAIN -c android.intent.category.HOME < /dev/null \
  | tail -1 | tr -d '\r')"
HOME_PKG="${HOME_PKG%%/*}"

# The example list is a starting point, not a decision about this TV.
sed 's/#.*//' "$HERE/packages-to-remove.txt" | tr -d ' \r\t' | grep -v '^$' | sort -u > "$KNOWN"

: > "$KEEPF"; : > "$HOMEF"; : > "$BLOATF"; : > "$COREF"; : > "$UNKF"
while IFS= read -r pkg; do
  [ -n "$pkg" ] || continue
  if printf '%s' "$pkg" | grep -Eq "$KEEP"; then
    printf '%s\n' "$pkg" >> "$KEEPF"
  elif { [ -n "$HOME_PKG" ] && [ "$pkg" = "$HOME_PKG" ]; } || printf '%s' "$pkg" | grep -Eq "$LAUNCH"; then
    printf '%s\n' "$pkg" >> "$HOMEF"
  elif grep -qxF "$pkg" "$KNOWN" || printf '%s' "$pkg" | grep -Eqi "$PATTERN"; then
    printf '%s\n' "$pkg" >> "$BLOATF"
  elif printf '%s' "$pkg" | grep -Eq "$CORE"; then
    printf '%s\n' "$pkg" >> "$COREF"
  else
    printf '%s\n' "$pkg" >> "$UNKF"
  fi
done < "$TMP"

count() { wc -l < "$1" | tr -d ' '; }

if [ "$ONLY_UNKNOWN" = "1" ]; then
  cat "$UNKF"
  exit 0
fi

head1 "Keep (default, do not ask)"
sed 's/^/  /' "$KEEPF"
[ -s "$KEEPF" ] || warn "none of the usual apps are installed"

head1 "Stock home and other launchers (remove only after Foyer runs)"
if [ -s "$HOMEF" ]; then
  sed 's/^/  /' "$HOMEF"
  say "Remove a launcher only after install.sh passes verify.sh."
else
  say "none. Foyer is already the home screen."
fi

head1 "Ask the user about these ($(count "$UNKF"))"
if [ -s "$UNKF" ]; then
  sed 's/^/  /' "$UNKF"
  say ""
  say "Ask: do any of these need to stay? Everything else stays by default."
  say "Only build the removal list from packages the user agreed to lose."
else
  say "none. Every package is known."
fi

head1 "Known bloat, removal candidates ($(count "$BLOATF"))"
if [ -s "$BLOATF" ]; then
  sed 's/^/  /' "$BLOATF"
else
  say "none from the example list on this TV"
fi

head1 "Core, untouched ($(count "$COREF"))"

head1 "Next"
say "1. Ask only about the 'Ask the user' list."
say "2. Build the list from the agreed removals."
say "3. TV=$SERIAL scripts/debloat.sh <list> --dry-run"
say "4. scripts/install.sh $SERIAL --build"
