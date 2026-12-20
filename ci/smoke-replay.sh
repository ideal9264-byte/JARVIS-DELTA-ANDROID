#!/usr/bin/env bash
# A disposable runner only, never a user's physical device.
set -euo pipefail
: "${GITHUB_ACTIONS:?}"
APK=app/build/outputs/apk/debug/app-debug.apk
"$ANDROID_HOME/build-tools/35.0.0/apksigner" verify --verbose "$APK"
sha256sum "$APK"
mkdir -p build/tactical-smoke
if [[ ! -w /dev/kvm ]]; then sudo setfacl -m "u:$(id -un):rw" /dev/kvm; fi
export PATH="$ANDROID_HOME/emulator:$ANDROID_HOME/platform-tools:$PATH"
sdk="$(find -L "$ANDROID_HOME/cmdline-tools" -name sdkmanager | sort -V | tail -1)"
export PATH="$(dirname "$sdk"):$PATH"
image='system-images;android-35;google_apis;x86_64'
sdkmanager --install emulator "$image"
export ANDROID_AVD_HOME="$HOME/.android/avd"
mkdir -p "$ANDROID_AVD_HOME"
echo no | avdmanager create avd --name tactical_ci --device pixel_6 --package "$image" --force
emulator -avd tactical_ci -port 5554 -no-window -grpc 8554 -grpc-use-token -no-snapshot -no-boot-anim \
  -gpu swiftshader_indirect -accel on -cores 2 -memory 3072 > build/tactical-smoke/emulator.log 2>&1 &
emu=$!
voice_dir=
inject_pid=
cleanup() {
  [[ -z "$inject_pid" ]] || kill "$inject_pid" 2>/dev/null || true
  kill "$emu" 2>/dev/null || true
  [[ -z "$voice_dir" ]] || rm -rf "$voice_dir"
}
trap cleanup EXIT
export ANDROID_SERIAL=emulator-5554
adb start-server
for attempt in {1..100}; do
  if ! kill -0 "$emu" 2>/dev/null; then cat build/tactical-smoke/emulator.log; exit 1; fi
  if [[ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" == 1 ]]; then break; fi
  sleep 2
done
test "$(adb shell getprop sys.boot_completed | tr -d '\r')" = 1
adb shell svc power stayon true
adb shell settings put system screen_off_timeout 1800000
adb shell input keyevent KEYCODE_WAKEUP
adb shell wm dismiss-keyguard
adb shell settings put global window_animation_scale 0
adb shell settings put global transition_animation_scale 0
adb shell settings put global animator_duration_scale 0
adb install -r "$APK"
adb shell am start -W -n com.jarvis.delta/.MainActivity
python3 - <<'PY'
import re
import subprocess as sp
import time
import xml.etree.ElementTree as E
from pathlib import Path

def adb(*args):
    return sp.check_output(("adb",) + args)

def wait_text(text, artifact):
    for _ in range(6):
        try:
            adb("shell", "uiautomator", "dump", "/sdcard/tactical-ui.xml")
            xml = adb("exec-out", "cat", "/sdcard/tactical-ui.xml")
            Path("build/tactical-smoke", artifact + ".xml").write_bytes(xml)
            for node in E.fromstring(xml).iter("node"):
                if node.get("text") == text:
                    return node
        except (sp.CalledProcessError, E.ParseError):
            pass
        time.sleep(1)
    raise RuntimeError(f"Missing UI element: {text}")

button = wait_text("打开本地录屏复盘", "home")
x1, y1, x2, y2 = (int(n) for n in re.findall(r"\d+", button.get("bounds", "")))
adb("shell", "input", "tap", str((x1 + x2)//2), str((y1 + y2)//2))
wait_text("JARVIS  /  录屏复盘", "replay")
wait_text("请选择一段录屏", "replay")
Path("build/tactical-smoke/replay.png").write_bytes(adb("exec-out", "screencap", "-p"))
print("Verified exact signed APK installed, launcher opened, and replay screen opened by touch")
PY

# After the physical screen check, verify real import and marker persistence
# using a generated test video and the standard document result contract.
python3 - <<'PY'
from zipfile import ZipFile
with ZipFile("app/build/outputs/apk/debug/app-debug.apk") as target:
    names = set(target.namelist())
    for abi in ("x86_64", "arm64-v8a"):
        for lib in ("libjnidispatch.so", "libvosk.so"):
            assert f"lib/{abi}/{lib}" in names, f"Internal target missing {abi}/{lib}"
    assert "assets/replay-cn-model.zip" in names and "assets/replay-voice-qa.pcm" not in names
with ZipFile("app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk") as test:
    names = set(test.namelist())
    assert "assets/replay-cn-model.zip" in names and "assets/replay-voice-qa.pcm" in names
print("Verified debug Mandarin engine and model packaging; speech fixture is test-only")
PY
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell pm grant com.jarvis.delta android.permission.RECORD_AUDIO
# The only audio sent is the checksum-verified public fixture, via this runner's loopback.
voice_dir="$(mktemp -d)"
python3 -m venv "$voice_dir/venv"
py="$voice_dir/venv/bin/python"
"$py" -m pip -q install grpcio-tools==1.76.0
proto="$ANDROID_HOME/emulator/lib"
"$py" -m grpc_tools.protoc -I "$proto" --python_out="$voice_dir" --grpc_python_out="$voice_dir" "$proto/emulator_controller.proto"
ffmpeg -v error -y -f s16le -ar 16000 -ac 1 -i app/src/androidTest/assets/replay-voice-qa.pcm "$voice_dir/zh.wav"
(
  for ((i=0;i<650;i++)); do
    if adb shell run-as com.jarvis.delta test -f no_backup/replay-qa-voice-ready >/dev/null 2>&1; then
      PYTHONPATH="$voice_dir" "$py" ci/inject-replay-mandarin.py "$voice_dir/zh.wav"
      sleep 0.35
      adb shell run-as com.jarvis.delta touch no_backup/replay-qa-voice-done
      exit 0
    fi
    sleep 0.2
  done
  echo 'Timed out waiting for foreground recording' >&2
  exit 1
) >build/tactical-smoke/voice-injector.txt 2>&1 &
inject_pid=$!
adb shell am instrument -w -r com.jarvis.delta.test/com.jarvis.delta.smoke.ReplaySmoke \
  | tr -d '\r' | tee build/tactical-smoke/replay-integration.txt
adb logcat -d -s JarvisReplayAudio:W JarvisLocalVoice:W | tee build/tactical-smoke/audio-diagnostics.txt
grep -Fxq 'Verified Android replay import, seek, create marker and reopen marker' build/tactical-smoke/replay-integration.txt
grep -Fxq 'Verified importing a local video automatically starts the extraction frame scan' build/tactical-smoke/replay-integration.txt
grep -Fxq 'INSTRUMENTATION_CODE: -1' build/tactical-smoke/replay-integration.txt
grep -Fxq 'Verified visible countdown reminders at 30 and 20 seconds, expiration and cancellation' build/tactical-smoke/replay-integration.txt
grep -Fxq 'Verified bounded replay stereo decode without inferring event type' build/tactical-smoke/replay-integration.txt
grep -Fq 'Verified Android offline Mandarin fixture and silence:' build/tactical-smoke/replay-integration.txt
grep -Fxq 'Verified Android foreground microphone start, cancel and reopen' build/tactical-smoke/replay-integration.txt
grep -Fxq 'Verified active Android microphone transcribed the public Mandarin speech fixture' build/tactical-smoke/replay-integration.txt
wait "$inject_pid"
inject_pid=
