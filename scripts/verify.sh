#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
# verify.sh - proof that the launcher works, after install or after a change.
#
#   ./verify.sh 192.168.0.10:5555
#
# Exit 0 only when every check passes. Each failure prints the next command.

set -uo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
. "$HERE/lib.sh"

SERIAL="${1:-${TV:-}}"
[ -n "$SERIAL" ] || die "usage: verify.sh <serial>"
PKG="${PKG:-app.github.nisrulz.foyer.tv}"
FAILED=0
fail() { bad "$*"; FAILED=$((FAILED + 1)); }

require_device "$SERIAL"

head1 "Package"
if has_pkg "$SERIAL" "$PKG"; then ok "$PKG installed"; else fail "$PKG missing. Run scripts/install.sh $SERIAL"; fi

head1 "Home"
HOME_ACT="$(aadb "$SERIAL" shell cmd package resolve-activity --brief \
  -a android.intent.action.MAIN -c android.intent.category.HOME | tail -1)"
case "$HOME_ACT" in
  "$PKG"/*) ok "default home $HOME_ACT" ;;
  *) fail "default home is '$HOME_ACT'" ;;
esac

head1 "Permissions"
SDK="$(prop "$SERIAL" ro.build.version.sdk)"
if [ -n "$SDK" ] && [ "$SDK" -ge 30 ]; then
  if aadb "$SERIAL" shell appops get "$PKG" MANAGE_EXTERNAL_STORAGE 2>/dev/null \
      | grep -q "MANAGE_EXTERNAL_STORAGE: allow"; then
    ok "all files access granted"
  else
    fail "all files access missing"
    hint "run: adb -s $SERIAL shell appops set $PKG MANAGE_EXTERNAL_STORAGE allow"
  fi
else
  for perm in READ_EXTERNAL_STORAGE WRITE_EXTERNAL_STORAGE; do
    if aadb "$SERIAL" shell dumpsys package "$PKG" | grep -q "android.permission.$perm: granted=true"; then
      ok "$perm granted"
    else
      fail "$perm missing. Run: adb -s $SERIAL shell pm grant $PKG android.permission.$perm"
    fi
  done
fi

head1 "Foreground"
aadb "$SERIAL" shell input keyevent 3 >/dev/null 2>&1
sleep 2
RESUMED="$(aadb "$SERIAL" shell dumpsys activity activities | grep -m1 mResumedActivity)"
case "$RESUMED" in
  *"$PKG"*) ok "launcher is in front" ;;
  *) fail "front activity is not the launcher: $RESUMED" ;;
esac

head1 "HTTP API"
IP="$(tv_ip "$SERIAL")"
PORT=""
if [ -n "$IP" ]; then
  for p in 8488 8489 8490 8491 8492 8080; do
    if curl -fsS -m 3 "http://$IP:$p/count" >/dev/null 2>&1; then PORT="$p"; break; fi
  done
fi
if [ -z "$PORT" ]; then
  fail "no server on ${IP:-the TV}"
  hint "the server starts with the launcher; if it is stuck, restart it:"
  hint "  adb -s $SERIAL shell am force-stop $PKG; adb -s $SERIAL shell input keyevent 3"
else
  ok "server on http://$IP:$PORT"
  for path in / /photos.json /settings.json; do
    CODE="$(curl -s -m 5 -o /dev/null -w '%{http_code}' "http://$IP:$PORT$path")"
    if [ "$CODE" = "200" ]; then ok "GET $path 200"; else fail "GET $path $CODE"; fi
  done
  NAME="$(curl -fsS -m 5 "http://$IP:$PORT/photos.json" 2>/dev/null \
    | tr -d '\n' | sed -n 's/.*"name"[[:space:]]*:[[:space:]]*"\([^"]*\)".*/\1/p')"
  if [ -n "$NAME" ]; then
    ENC="$(printf '%s' "$NAME" | sed 's/ /%20/g')"
    CODE="$(curl -s -m 10 -o /dev/null -w '%{http_code}' "http://$IP:$PORT/thumb?name=$ENC")"
    if [ "$CODE" = "200" ]; then ok "thumbnail of '$NAME' 200"; else fail "thumbnail of '$NAME' $CODE"; fi
  else
    warn "no photos yet, thumbnail check skipped"
  fi
  RAW="$(curl -fsS -m 5 "http://$IP:$PORT/photos.json" 2>/dev/null)"
  case "$RAW" in
    \[*\]) ok "photos.json parses" ;;
    *) fail "photos.json is not a JSON array: ${RAW:0:60}" ;;
  esac
fi

head1 "Screen"
adb -s "$SERIAL" exec-out screencap -p > "${TMPDIR:-/tmp}/foyer-verify.png" 2>/dev/null \
  && ok "screenshot at ${TMPDIR:-/tmp}/foyer-verify.png" \
  || warn "screenshot failed"

head1 "Result"
if [ "$FAILED" -eq 0 ]; then
  say "${C_GRN}All checks passed.${C_OFF}"
  exit 0
fi
say "${C_RED}$FAILED check(s) failed.${C_OFF}"
say "Run scripts/doctor.sh $SERIAL for context."
exit 1
