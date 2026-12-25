#!/usr/bin/env bash
# Runs inside the emulator: installs VIBE and its on-device tests, then prints results.
set -uo pipefail
adb shell settings put global window_animation_scale 0
adb shell settings put global transition_animation_scale 0
adb shell settings put global animator_duration_scale 0
./gradlew --no-daemon -Pvibe.emulator=true connectedDebugAndroidTest
status=$?
echo "==================== Test output ===================="
for f in app/build/outputs/androidTest-results/connected/debug/*.xml app/build/outputs/androidTest-results/connected/*/*.xml; do
  [ -f "$f" ] && python3 .github/scripts/print-junit.py "$f"
done
echo "==================== Crashes in logcat ===================="
adb logcat -d -b crash || true
adb logcat -d | grep -E "AndroidRuntime|FATAL|com.vibe|System.out" | tail -400 || true
exit $status
