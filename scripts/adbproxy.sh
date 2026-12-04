#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
# adbproxy.sh - macOS only. Forward a local port to the TV's adbd.
#
# Use this when adb says "No route to host" while `nc -z <ip> 5555` succeeds.
# That is the macOS Local Network privacy gate hitting non-Apple binaries.
#
#   ./adbproxy.sh 192.168.0.10            # forwards 127.0.0.1:6555 -> TV:5555
#   adb connect 127.0.0.1:6555            # in another shell
#   adb -s 127.0.0.1:6555 devices
#
# Keep this running while you work. Ctrl-C stops it.

set -uo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
. "$HERE/lib.sh"

TV_IP="${1:-}"
[ -n "$TV_IP" ] || die "usage: adbproxy.sh <TV_IP> [local_port] [remote_port]"
LOCAL_PORT="${2:-6555}"
REMOTE_PORT="${3:-5555}"

need nc "macOS ships nc. On Linux use: adb connect <ip>:5555 directly."
case "$(uname)" in
  Darwin) : ;;
  *) warn "this proxy exists for macOS; on Linux plain 'adb connect $TV_IP:$REMOTE_PORT' usually works" ;;
esac

if nc -z -G 2 "$TV_IP" "$REMOTE_PORT" >/dev/null 2>&1; then
  ok "$TV_IP:$REMOTE_PORT answers"
else
  die "$TV_IP:$REMOTE_PORT does not answer. Enable network debugging on the TV, then retry."
fi

if nc -z -G 1 127.0.0.1 "$LOCAL_PORT" >/dev/null 2>&1; then
  die "127.0.0.1:$LOCAL_PORT is already in use. Pick another: ./adbproxy.sh $TV_IP 6556"
fi

D="${TMPDIR:-/tmp}/adbproxy-$$"
mkdir -p "$D"
BP="$D/fifo"
mkfifo "$BP"
cleanup() {
  printf '\n%s\n' "stopping proxy"
  trap - INT TERM EXIT
  [ -n "${LOOP_PID:-}" ] && kill "$LOOP_PID" 2>/dev/null
  rm -f "$BP" 2>/dev/null || true
  rmdir "$D" 2>/dev/null || true
  exit 0
}
trap cleanup INT TERM EXIT

head1 "Proxy"
say "127.0.0.1:$LOCAL_PORT -> $TV_IP:$REMOTE_PORT"
hint "in another shell: adb connect 127.0.0.1:$LOCAL_PORT"
hint "Ctrl-C to stop"

while true; do
  nc -l 127.0.0.1 "$LOCAL_PORT" < "$BP" | nc "$TV_IP" "$REMOTE_PORT" > "$BP" &
  LOOP_PID=$!
  wait "$LOOP_PID"
  sleep 0.2
done
