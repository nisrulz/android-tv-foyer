#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
# install.sh - build (optional), install, grant, set home, verify.
#
#   ./install.sh 192.168.0.10:5555
#   ./install.sh 192.168.0.10:5555 --build
#
# Idempotent: safe to run again after a failed attempt. Stops at the first
# hard error and prints the exact next command.

set -uo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
. "$HERE/lib.sh"

SERIAL="${1:-${TV:-}}"
[ -n "$SERIAL" ] || die "usage: install.sh <serial> [--build]
  serial example: 192.168.0.10:5555 or 127.0.0.1:6555"
BUILD=0
[ "${2:-}" = "--build" ] && BUILD=1
PKG="${PKG:-app.github.nisrulz.foyer.tv}"
valid_pkg "$PKG"
APK="${APK:-$HERE/../app/foyer.apk}"

require_device "$SERIAL"

if [ "$BUILD" = "1" ]; then
  head1 "Build"
  need javac "Install JDK 17+."
  ( cd "$HERE/../app" && ./build.sh ) || die "build failed. Run app/build.sh to see the full output."
  ok "built $APK"
fi

[ -f "$APK" ] || die "APK not found at $APK. Run with --build, or point APK=... at your build."

head1 "Install"
OUT="$(adb -s "$SERIAL" install -r "$APK" 2>&1 | tr -d '\r')"
case "$OUT" in
  *Success*) ok "installed $APK" ;;
  *INSTALL_FAILED_UPDATE_INCOMPATIBLE*|*INSTALL_FAILED_VERSION_DOWNGRADE*)
    die "$OUT
The APK is signed with a different key. Uninstall first: adb -s $SERIAL uninstall $PKG" ;;
  *INSTALL_FAILED_INSUFFICIENT_STORAGE*)
    die "$OUT
Free space: adb -s $SERIAL shell pm trim-caches 2048M" ;;
  *) die "install failed: $OUT" ;;
esac

head1 "Permissions"
SDK="$(prop "$SERIAL" ro.build.version.sdk)"
if [ -n "$SDK" ] && [ "$SDK" -ge 30 ]; then
  # Android 11 and newer: direct file access needs All files access.
  if aadb "$SERIAL" shell appops set "$PKG" MANAGE_EXTERNAL_STORAGE allow >/dev/null 2>&1; then
    ok "granted all files access"
  else
    warn "could not grant all files access"
    hint "on the TV: Settings -> Apps -> Foyer -> All files access"
  fi
else
  for perm in READ_EXTERNAL_STORAGE WRITE_EXTERNAL_STORAGE; do
    if aadb "$SERIAL" shell pm grant "$PKG" "android.permission.$perm" >/dev/null 2>&1; then
      ok "granted $perm"
    else
      warn "could not grant $perm (already granted, or the ROM refuses)"
    fi
  done
fi

head1 "Home"
aadb "$SERIAL" shell cmd package set-home-activity "$PKG/.MainActivity" >/dev/null 2>&1
aadb "$SERIAL" shell am start -a android.intent.action.MAIN -c android.intent.category.HOME >/dev/null 2>&1
sleep 4
HOME_ACT="$(aadb "$SERIAL" shell cmd package resolve-activity --brief \
  -a android.intent.action.MAIN -c android.intent.category.HOME | tail -1)"
case "$HOME_ACT" in
  "$PKG"/*) ok "default home is $HOME_ACT" ;;
  *)
    warn "default home is still '$HOME_ACT'"
    hint "On Android 9 vendor ROMs set-home-activity can print Success and do nothing."
    hint "The reliable fix is to remove the stock launcher for user 0, which is reversible:"
    hint "  adb -s $SERIAL shell pm uninstall --user 0 <stock.launcher.package>"
    hint "  adb -s $SERIAL shell cmd package install-existing <stock.launcher.package>" ;;
esac

head1 "Verify"
"$HERE/verify.sh" "$SERIAL"
STATUS=$?

head1 "Done"
if [ "$STATUS" -eq 0 ]; then
  ok "launcher is live"
  say "Next: open the gear on the TV to get the phone URL, or run scripts/doctor.sh"
else
  warn "install finished but verification found problems"
  say "Run scripts/doctor.sh $SERIAL for a full report."
fi
exit "$STATUS"
