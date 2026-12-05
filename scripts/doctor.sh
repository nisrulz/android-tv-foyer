#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
# doctor.sh - one command that answers "why is this not working?".
#
#   ./doctor.sh                 # check the default transport 127.0.0.1:5555
#   ./doctor.sh 192.168.0.10:5555
#   ./doctor.sh 127.0.0.1:6555  # the macOS proxy transport
#
# Exit code 0 means every hard check passed. Warnings do not fail the run.

set -uo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
. "$HERE/lib.sh"

SERIAL="${1:-${TV:-127.0.0.1:5555}}"
PKG="${PKG:-app.github.nisrulz.foyer.tv}"
valid_pkg "$PKG"
HOST="${SERIAL%%:*}"
FAILED=0
fail() { bad "$*"; FAILED=$((FAILED + 1)); }

head1 "Host"
say "serial      $SERIAL"
if command -v adb >/dev/null 2>&1; then
  ok "adb $(adb version 2>/dev/null | head -1 | awk '{print $NF}')"
else
  fail "adb not found. Install platform-tools."
fi
if command -v javac >/dev/null 2>&1; then
  ok "javac $(javac -version 2>&1 | awk '{print $2}')"
else
  warn "javac not found; only needed to build the APK"
fi
# The nc probe only matters when adb cannot reach the device, and only for a real LAN address.
if [ "$(uname)" = "Darwin" ] && [ "$HOST" != "127.0.0.1" ]; then
  if adb -s "$SERIAL" get-state >/dev/null 2>&1; then
    ok "adb reaches $SERIAL"
  elif nc -z -G 2 "$HOST" "${SERIAL##*:}" >/dev/null 2>&1; then
    warn "nc reaches $HOST:${SERIAL##*:} but adb does not: this is the macOS Local Network gate"
    hint "./adbproxy.sh $HOST 6555   then   adb connect 127.0.0.1:6555"
  else
    warn "$HOST:${SERIAL##*:} does not answer either. Is network debugging on?"
  fi
fi

head1 "Transport"
if ! adb -s "$SERIAL" get-state >/dev/null 2>&1; then
  fail "adb cannot talk to $SERIAL"
  hint "adb connect $SERIAL"
  hint "if 'No route to host' but nc works: scripts/adbproxy.sh $HOST 6555, then adb connect 127.0.0.1:6555"
  head1 "Result"
  say "$FAILED hard failure(s). Fix the transport first."
  exit 1
fi
STATE="$(adb -s "$SERIAL" get-state 2>&1 | tr -d '\r')"
if [ "$STATE" = "device" ]; then ok "state device"; else fail "state $STATE"; fi

head1 "Device"
say "model       $(prop "$SERIAL" ro.product.model)"
say "android     $(prop "$SERIAL" ro.build.version.release) (sdk $(prop "$SERIAL" ro.build.version.sdk))"
say "abi         $(prop "$SERIAL" ro.product.cpu.abi)"
say "wm size     $(aadb "$SERIAL" shell wm size | tr -d '\r')"
say "wm density  $(aadb "$SERIAL" shell wm density | tr -d '\r')"
say "ip          $(tv_ip "$SERIAL")"
ADB_TCP="$(prop "$SERIAL" service.adb.tcp.port)"
if [ -n "$ADB_TCP" ] && [ "$ADB_TCP" != "-1" ]; then
  warn "network ADB is on (port $ADB_TCP). Turn it off after setup: scripts/lockdown.sh $SERIAL"
fi
say "free /data  $(aadb "$SERIAL" shell df -h /data | tail -1 | awk '{print $4}')"
SDK="$(prop "$SERIAL" ro.build.version.sdk)"
if [ -n "$SDK" ] && [ "$SDK" -lt 24 ]; then
  warn "API $SDK is below 24; this launcher targets 21+ but is only tested on 7+"
fi

head1 "Launcher"
if ! has_pkg "$SERIAL" "$PKG"; then
  fail "$PKG is not installed"
  hint "scripts/install.sh $SERIAL"
else
  ok "$PKG installed at $(pkg_path "$SERIAL" "$PKG")"
  HOME_ACT="$(aadb "$SERIAL" shell cmd package resolve-activity --brief \
    -a android.intent.action.MAIN -c android.intent.category.HOME | tail -1)"
  case "$HOME_ACT" in
    "$PKG"/*) ok "default home $HOME_ACT" ;;
    *) fail "default home is '$HOME_ACT', not $PKG"
       hint "cmd package set-home-activity $PKG/.MainActivity"
       hint "if that prints Success and changes nothing: pm uninstall --user 0 <stock launcher>" ;;
  esac
  PERM="READ_EXTERNAL_STORAGE"
  [ -n "$SDK" ] && [ "$SDK" -ge 33 ] && PERM="READ_MEDIA_IMAGES"
  if aadb "$SERIAL" shell dumpsys package "$PKG" | grep -q "android.permission.$PERM: granted=true"; then
    ok "permission $PERM"
  else
    fail "permission $PERM not granted"
    hint "pm grant $PKG android.permission.$PERM"
  fi
  RESUMED="$(aadb "$SERIAL" shell dumpsys activity activities | grep -m1 mResumedActivity)"
  case "$RESUMED" in
    *"$PKG"*) ok "in foreground: $RESUMED" ;;
    *) warn "not in foreground: $RESUMED" ;;
  esac
fi

head1 "Server"
IP="$(tv_ip "$SERIAL")"
if [ -z "$IP" ]; then
  fail "no IPv4 address on the TV (Wi-Fi down?)"
else
  PORT=""
  for p in 8488 8489 8490 8491 8492 8080; do
    CODE="$(curl -s -m 3 -o /dev/null -w '%{http_code}' "http://$IP:$p/")"
    case "$CODE" in 200|401) PORT="$p"; break ;; esac
  done
  if [ -z "$PORT" ]; then
    fail "no photo server answering on $IP"
    hint "the launcher starts it on boot and on resume; open the launcher, then retry"
    hint "port is saved in foyer.xml as 'port'; first run tries 8488"
  else
    ok "http://$IP:$PORT answers"
    if [ -n "${FOYER_TOKEN:-}" ]; then
      PHOTOS="$(curl -fsS -m 3 -H "X-Foyer-Token: $FOYER_TOKEN" "http://$IP:$PORT/count" 2>/dev/null)"
      say "photos      ${PHOTOS:-unknown}"
      say "timer ms    $(curl -fsS -m 3 -H "X-Foyer-Token: $FOYER_TOKEN" "http://$IP:$PORT/settings.json" 2>/dev/null)"
      if [ -n "$PHOTOS" ] && [ "$PHOTOS" -gt 0 ] 2>/dev/null; then
        ok "photo library has images"
      else
        warn "no photos in the library yet"
      fi
    else
      hint "set FOYER_TOKEN to read the photo count and timer; the QR link on the TV holds it"
    fi
    if [ -n "$(command -v swift || true)" ] && [ "$(uname)" = "Darwin" ]; then
      hint "visual check: adb -s $SERIAL exec-out screencap -p > /tmp/home.png"
    fi
  fi
fi

head1 "Result"
if [ "$FAILED" -eq 0 ]; then
  say "${C_GRN}All hard checks passed.${C_OFF}"
  exit 0
fi
say "${C_RED}$FAILED hard failure(s).${C_OFF} Fix the first one, then run doctor.sh again."
exit 1
