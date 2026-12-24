#!/usr/bin/env bash
# Installs the app on a running emulator and lets FlowTest use it. Run by .github/workflows/android.yml.
set -u
mkdir -p out
(cd site && python3 "$OLDPWD/android/range-server.py" 8000 >../out/server.log 2>&1) &
server=$!
adb wait-for-device
adb install -g apks/debug/app-debug.apk || exit 1
adb install -g apks/androidTest/debug/app-debug-androidTest.apk || exit 1
adb logcat -c
adb shell am instrument -w io.github.chunkymusk.stashr.test/androidx.test.runner.AndroidJUnitRunner | tee out/result.txt
adb pull /data/local/tmp/shots out/ >/dev/null
adb logcat -d >out/logcat.txt
grep StashrTest out/logcat.txt
grep -A30 "FATAL EXCEPTION" out/logcat.txt | head -60
kill $server
grep -q '^OK (' out/result.txt
