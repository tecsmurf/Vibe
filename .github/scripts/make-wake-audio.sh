#!/usr/bin/env bash
# Synthesises test speech for WakeWordOnDeviceTest: yes-* should wake VIBE, no-* must not.
set -euo pipefail
out=app/src/androidTest/assets/wake
mkdir -p "$out"
say() { # name text voice speed
  espeak-ng -v "$3" -s "$4" -w /tmp/raw.wav "$2"
  sox /tmp/raw.wav -r 16000 -c 1 -b 16 -e signed-integer "$out/$1.wav" pad 0.3 0.5
}
for v in en-us en; do
  say "yes-hey-$v" "hey vibe" "$v" 150
  say "yes-hello-$v" "hello vibe" "$v" 150
  say "yes-hey-slow-$v" "hey, vibe" "$v" 120
  say "no-next-$v" "next song please" "$v" 150
  say "no-weather-$v" "what is the weather today" "$v" 150
done
ls -la "$out"
