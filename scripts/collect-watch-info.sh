#!/usr/bin/env bash
# Collects what docs/HARDWARE_COMPATIBILITY.md needs from a watch connected with ADB.
# Read-only on the watch. Serial numbers and Bluetooth addresses are removed from the report.
set -euo pipefail

command -v adb > /dev/null || { echo "adb is missing: install Android platform-tools." >&2; exit 1; }
[ "$(adb get-state 2> /dev/null || true)" = device ] || { echo "Connect exactly one watch with ADB (see docs/INSTALLATION.md)." >&2; exit 1; }

directory="$(cd "$(dirname "$0")/.." && pwd)/hardware-reports"
mkdir -p "$directory"
report="$directory/watch-$(date +%Y%m%d-%H%M%S).md"

shell() { adb shell "$@" 2>&1 < /dev/null | tr -d '\r' || true; }
section() { printf '\n## %s\n\n```\n' "$1"; cat; printf '```\n'; }
redact() {
  sed -E -e 's/([0-9A-Fa-f]{2}:){5}[0-9A-Fa-f]{2}/<address>/g' -e 's/([Xx]{2}:){4}[0-9A-Fa-f]{2}:[0-9A-Fa-f]{2}/<address>/g' \
    -e 's/(name|alias): .*/\1: <redacted>/I'
}

{
  echo "# Watch report, $(date +%Y-%m-%d)"
  for property in ro.product.manufacturer ro.product.model ro.product.device ro.build.version.release \
    ro.build.version.sdk ro.build.version.security_patch ro.build.display.id ro.soc.model; do
    echo "$property = $(shell getprop $property)"
  done | section "System"
  shell pm list features | sort | section "Features"
  shell dumpsys sensorservice | grep -E '^0x|\) ' | head -60 | section "Sensors"
  shell dumpsys bluetooth_manager | grep -iE 'enabled|state|le_|advertis|version|mtu' | head -60 | section "Bluetooth"
  shell pm list packages | grep -iE 'health|fit|sleep|heytap|oneplus|telecom' | sort | section "Related packages"
  shell dumpsys package com.pradotec.wearsync | grep -E 'versionName|granted=' | sort -u | section "WearSync permissions"
  shell dumpsys deviceidle whitelist | grep -E 'wearsync|healthservices' | section "Battery exemptions"
  shell dumpsys battery | section "Battery"
} | redact > "$report"

echo "Report written to $report. Read it before sharing it."
