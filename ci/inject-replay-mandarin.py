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
    # Use sample-clock pacing. Sleeping a full chunk after each gRPC send
    # accumulates transport/scheduler time as a gap in the virtual microphone.
    with wave.open(wav, "rb") as audio:
        if (audio.getnchannels(), audio.getsampwidth(), audio.getframerate()) != (1, 2, 16000):
            raise ValueError("Expected 16 kHz mono PCM16")
        fmt = pb.AudioFormat(samplingRate=16000, channels=0, format=1, mode=0)
        packet_frames = 320  # 20 ms
        packet_bytes = packet_frames * 2
        content = b"\x00" * (16000 * 2 * lead_frames // 10)
        content += audio.readframes(audio.getnframes())
        content += b"\x00" * (16000 * 2)
        started = time.monotonic()
        late_ms = []
        for offset in range(0, len(content), packet_bytes):
            when = started + offset / 32000
            delay = when - time.monotonic()
            if delay > 0:
                time.sleep(delay)
            late_ms.append(max(0, (time.monotonic() - when) * 1000))
            yield pb.AudioPacket(format=fmt, audio=content[offset:offset + packet_bytes])
        print(f"Injected {len(content) // 2} samples; worst packet delay {max(late_ms):.1f} ms")

with grpc.insecure_channel("127.0.0.1:8554") as channel:
    rpc.EmulatorControllerStub(channel).injectAudio(
        packets(), timeout=60, metadata=(("authorization", "Bearer " + token),))

print("Virtual microphone fixture stream completed")
