"""Send only a public fixture to the disposable emulator's virtual microphone."""
import os
from pathlib import Path
import sys
import time
import wave
import grpc
import emulator_controller_pb2 as pb
import emulator_controller_pb2_grpc as rpc

wav = sys.argv[1]
lead_frames = 5
candidates = (Path(os.environ.get("XDG_RUNTIME_DIR") or f"/run/user/{os.getuid()}") / "avd" / "running",
              Path.home() / ".android" / "avd" / "running", Path("/tmp/android-" + os.environ["USER"]))
token = None
for directory in candidates:
    for ini in directory.glob("pid_*.ini"):
        props = dict(line.split("=", 1) for line in ini.read_text().splitlines() if "=" in line)
        if props.get("grpc.port") == "8554" and props.get("grpc.token"):
            token = props["grpc.token"]
            break
    if token:
        break
if not token:
    raise RuntimeError("Authenticated emulator discovery record not found")

def packets():
    with wave.open(wav, "rb") as audio:
        if (audio.getnchannels(), audio.getsampwidth(), audio.getframerate()) != (1, 2, 16000):
            raise ValueError("Expected 16 kHz mono PCM16")
        fmt = pb.AudioFormat(samplingRate=16000, channels=0, format=1, mode=0)
        for _ in range(lead_frames):
            yield pb.AudioPacket(format=fmt, audio=b"\x00" * 3200)
            time.sleep(0.1)
        while data := audio.readframes(1600):
            yield pb.AudioPacket(format=fmt, audio=data)
            time.sleep(len(data) / 32000)
        for _ in range(8):
            yield pb.AudioPacket(format=fmt, audio=b"\x00" * 3200)
            time.sleep(0.1)

with grpc.insecure_channel("127.0.0.1:8554") as channel:
    rpc.EmulatorControllerStub(channel).injectAudio(
        packets(), timeout=60, metadata=(("authorization", "Bearer " + token),))

print("Virtual microphone fixture stream completed")
