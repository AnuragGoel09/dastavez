#!/usr/bin/env bash
# Installs the APK that people will get on a virtual phone, and checks that it starts and stays open.
set -u
apk="$1"
app=com.anurag.dastavez

fail() {
  echo "::error::$1"
  adb logcat -d -b crash | tail -60
  exit 1
}

start() {
  adb shell am start -W -n "$app/.MainActivity" || fail "The app did not start."
  for _ in $(seq 1 20); do
    sleep 3
    adb shell uiautomator dump /sdcard/screen.xml >/dev/null 2>&1
    adb shell cat /sdcard/screen.xml 2>/dev/null | grep -q "Get started" && return 0
  done
  fail "The welcome screen did not appear."
}

adb uninstall "$app" >/dev/null 2>&1
adb install "$apk" || fail "The APK could not be installed."
adb logcat -b all -c
start
adb shell am force-stop "$app"
start
sleep 10
[ -n "$(adb shell pidof "$app")" ] || fail "The app closed by itself."
adb logcat -d -b crash | grep -q "$app" && fail "The app crashed."
adb shell dumpsys package "$app" | grep "flags=" | grep -q DEBUGGABLE && fail "This is a test build, not a release."
echo "The release starts, stays open and is not a test build."
