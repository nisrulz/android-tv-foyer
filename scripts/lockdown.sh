#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
# lockdown.sh - turn off adb over TCP after setup.
#
#   ./lockdown.sh 192.168.0.10:5555
#
# The TV can still be managed over USB. Re-enable network debugging on the TV
# when you need remote access again.

set -uo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
. "$HERE/lib.sh"

SERIAL="${1:-${TV:-}}"
[ -n "$SERIAL" ] || die "usage: lockdown.sh <serial>"
require_device "$SERIAL"

head1 "Network ADB"
OUT="$(aadb "$SERIAL" shell 'setprop service.adb.tcp.port -1; stop adbd; start adbd' 2>&1 || true)"
case "$OUT" in
  *"not allowed"*|*"Permission denied"*|*"error"*)
    warn "could not turn off network adb from adb"
    hint "on the TV: Developer options -> Network debugging off" ;;
  *)
    ok "network adb is off" ;;
esac
say "Re-enable it on the TV: Developer options -> Network debugging"
