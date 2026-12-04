#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
# find-tv.sh - find Android TV devices on the LAN by scanning for adb.
#
#   ./find-tv.sh                 # scan the /24 of this host
#   ./find-tv.sh 192.168.0       # scan 192.168.0.0/24
#   ./find-tv.sh 192.168.0.0/24  # same, CIDR form
#
# Exit 0 when at least one device answers, 1 otherwise.
# A device that answers adb but says "unauthorized" is still reported: the
# user must accept the prompt on the TV.

set -uo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
. "$HERE/lib.sh"

need adb "Install platform-tools."
need nc "Install netcat. On Debian/Ubuntu: apt install netcat-openbsd."

# nc_probe IP PORT -> 0 when the port accepts a connection.
nc_probe() {
  if [ "$(uname)" = "Darwin" ]; then
    nc -z -G 1 "$1" "$2" >/dev/null 2>&1
  else
    nc -z -w 1 "$1" "$2" >/dev/null 2>&1
  fi
}

# scan_port BASE PORT OUTFILE -> writes one IP per line, 32 probes at a time.
scan_port() {
  local base="$1" port="$2" out="$3" i
  : > "$out"
  for i in $(seq 1 254); do
    ( nc_probe "$base.$i" "$port" && printf '%s\n' "$base.$i" >> "$out" ) &
    if [ $((i % 32)) -eq 0 ]; then wait; fi
  done
  wait
}

# lan_bases -> the /24 prefix of every non-loopback IPv4 address on this host.
lan_bases() {
  if [ "$(uname)" = "Darwin" ]; then
    ifconfig 2>/dev/null | awk '/inet /{print $2}'
  else
    ip -4 -o addr show 2>/dev/null | awk '{print $4}' | cut -d/ -f1
  fi | awk '$1 != "127.0.0.1" && $1 !~ /^169\.254\./ { sub(/\.[0-9]+$/, ""); print }' | sort -u
}

case "${1:-}" in
  -h|--help) sed -n '3,11p' "$0" | sed 's/^# \{0,1\}//'; exit 0 ;;
esac

BASES=""
case "${1:-}" in
  "")       BASES="$(lan_bases)" ;;
  */*)      BASES="$(printf '%s' "${1%/*}" | awk -F. '{print $1"."$2"."$3}')" ;;
  *.*.*.*)  BASES="$(printf '%s' "$1" | awk -F. '{print $1"."$2"."$3}')" ;;
  *.*.*)    BASES="$1" ;;
  *)        die "usage: find-tv.sh [192.168.0 | 192.168.0.0/24]" ;;
esac
[ -n "$BASES" ] || die "no LAN address on this host. Connect Wi-Fi or Ethernet, then retry."

TMP="${TMPDIR:-/tmp}/foyer-find.$$"
trap 'rm -f "$TMP".* 2>/dev/null' EXIT

head1 "Already connected"
FOUND=0
while read -r serial state; do
  [ -n "$serial" ] || continue
  case "$state" in
    device)  ok "$serial" ;;
    *)       warn "$serial ($state)" ;;
  esac
  FOUND=1
done < <(adb devices | awk 'NR>1 && NF{print $1, $2}')

for base in $BASES; do
  head1 "Scan $base.0/24"
  say "probing ${base}.1-254 on port 5555 ..."
  scan_port "$base" 5555 "$TMP.adb"
  scan_port "$base" 8488 "$TMP.foyer"

  if [ -s "$TMP.adb" ]; then
    while read -r ip; do
      adb connect "$ip:5555" >/dev/null 2>&1
      state="$(aadb "$ip:5555" get-state)"
      case "$state" in
        device)
          model="$(prop "$ip:5555" ro.product.model)"
          sdk="$(prop "$ip:5555" ro.build.version.sdk)"
          ok "adb $ip:5555  ${model:-unknown model} (sdk ${sdk:-?})"
          hint "next: scripts/doctor.sh $ip:5555"
          FOUND=1 ;;
        unauthorized)
          warn "adb $ip:5555 is unauthorized"
          hint "allow the USB debugging prompt on the TV screen, then retry"
          FOUND=1 ;;
        *)
          warn "$ip:5555 answers but adb says '${state:-no response}'"
          hint "enable Network debugging on the TV. USB debugging alone is not enough." ;;
      esac
    done < "$TMP.adb"
  fi

  if [ -s "$TMP.foyer" ]; then
    while read -r ip; do
      ok "foyer server http://$ip:8488"
      hint "adb is closed on $ip, so the TV is usable but cannot be managed yet"
    done < "$TMP.foyer"
  fi

  if [ ! -s "$TMP.adb" ] && [ ! -s "$TMP.foyer" ]; then
    warn "nothing on $base.0/24"
  fi
done

head1 "Result"
if [ "$FOUND" -eq 0 ]; then
  bad "no Android TV found"
  hint "check that the TV and this computer are on the same Wi-Fi, not a guest network"
  hint "on the TV: Developer options -> Network debugging on"
  hint "android 11+: Wireless debugging shows a port. Use adb pair, then adb connect"
  hint "the router's client list shows the TV address if the scan misses it"
  exit 1
fi
say "use the serial above as <serial>, for example:"
say "  scripts/doctor.sh 192.168.0.10:5555"
exit 0
