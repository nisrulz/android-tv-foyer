#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
# Shared helpers for the android-tv-foyer scripts.
# Source this file, do not run it.

# --- output -----------------------------------------------------------------
if [ -t 1 ] && [ -z "${NO_COLOR:-}" ]; then
  C_RED=$'\033[31m'; C_GRN=$'\033[32m'; C_YEL=$'\033[33m'
  C_DIM=$'\033[2m'; C_BLD=$'\033[1m'; C_OFF=$'\033[0m'
else
  C_RED=''; C_GRN=''; C_YEL=''; C_DIM=''; C_BLD=''; C_OFF=''
fi

say()  { printf '%s\n' "$*"; }
ok()   { printf '%sPASS%s %s\n' "$C_GRN" "$C_OFF" "$*"; }
bad()  { printf '%sFAIL%s %s\n' "$C_RED" "$C_OFF" "$*"; }
warn() { printf '%sWARN%s %s\n' "$C_YEL" "$C_OFF" "$*"; }
hint() { printf '%s     %s%s\n' "$C_DIM" "$*" "$C_OFF"; }
head1() { printf '\n%s%s%s\n' "$C_BLD" "$*" "$C_OFF"; }

# die MESSAGE [EXIT_CODE]
die() {
  printf '%sSTOP%s %s\n' "$C_RED" "$C_OFF" "$1" >&2
  [ $# -gt 1 ] && exit "$2"
  exit 1
}

# need COMMAND [HINT]
need() {
  command -v "$1" >/dev/null 2>&1 || die "missing '$1'. ${2:-Install it and retry.}"
}

# valid_pkg NAME -> dies unless the name is a safe Android package id.
# The name goes to `adb shell`, which joins its words into one device command,
# so a value with ; or $ would run on the TV.
valid_pkg() {
  case "$1" in
    ""|*[!A-Za-z0-9._]*) die "invalid package name: $1" ;;
  esac
  printf '%s' "$1" | grep -Eq '^[A-Za-z0-9_]+(\.[A-Za-z0-9_]+)+$' \
    || die "invalid package name: $1"
}

# --- adb --------------------------------------------------------------------
# aadb SERIAL ARGS...  -> adb against one device, CR stripped
aadb() {
  local serial="$1"; shift
  adb -s "$serial" "$@" 2>&1 | tr -d '\r'
}

# require_device SERIAL -> dies unless adb reports "device"
require_device() {
  local serial="$1"
  need adb "Install platform-tools."
  local state
  state="$(adb -s "$serial" get-state 2>&1 | tr -d '\r')"
  case "$state" in
    device) return 0 ;;
    offline|unauthorized)
      die "adb state for $serial is '$state'. Reconnect: adb disconnect $serial; adb connect $serial" ;;
    *)
      die "cannot reach $serial ($state). Enable network debugging, then: adb connect $serial
If this host is macOS and 'nc -z ${serial%:*} 5555' works, run scripts/adbproxy.sh and use 127.0.0.1:6555." ;;
  esac
}

# --- device facts -----------------------------------------------------------
prop() { aadb "$1" shell getprop "$2"; }
pkg_path() { aadb "$1" shell pm path "$2" | head -1; }
has_pkg() { [ -n "$(pkg_path "$1" "$2")" ]; }

# The TV's LAN IPv4. Skips loopback, which every device reports first.
tv_ip() {
  local ip
  ip="$(aadb "$1" shell ip -f inet addr show 2>/dev/null \
    | awk '/inet /{gsub(/\/.*/,"",$2); if($2!="127.0.0.1"){print $2; exit}}')"
  if [ -z "$ip" ]; then
    ip="$(prop "$1" dhcp.wlan0.ipaddress)"
  fi
  printf '%s' "$ip"
}
