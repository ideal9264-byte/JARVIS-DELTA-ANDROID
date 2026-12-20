#!/usr/bin/env bash
set -euo pipefail
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
asset=app/src/androidTest/assets
mkdir -p "$asset"
curl -fsSL --retry 2 --max-time 150 'https://alphacephei.com/vosk/models/vosk-model-small-cn-0.22.zip' -o "$work/model.zip"
printf '%s  %s\n' '3af8b0e7e0f835ae9d414ce5df580237a3cfb08d586c9fbbb0f7ff29ad5b14ba' "$work/model.zip" | sha256sum --check -
fixture=sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2024-07-17
curl -fsSL --retry 2 --max-time 180 "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/$fixture.tar.bz2" -o "$work/fixture.tar.bz2"
tar -xjOf "$work/fixture.tar.bz2" "$fixture/test_wavs/zh.wav" > "$work/zh.wav"
printf '%s  %s\n' 'b77f1794fe374a0ba1ee1dc458bfaf9349496cbbfc32780c50ba3c5a7ad8e373' "$work/zh.wav" | sha256sum --check -
ffmpeg -v error -y -i "$work/zh.wav" -f s16le -ar 16000 -ac 1 "$asset/replay-voice-qa.pcm"
cp "$work/model.zip" "$asset/replay-cn-model.zip"
mkdir -p app/src/debug/assets
cp "$work/model.zip" app/src/debug/assets/replay-cn-model.zip
