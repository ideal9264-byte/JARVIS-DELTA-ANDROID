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
    # In queued mode the emulator's sample clock supplies backpressure.
    # Avoid synthetic host sleeps, which can starve the small virtual queue
    # if host and guest clocks drift. Each packet stays well below its 300ms cap.
    with wave.open(wav, "rb") as audio:
        if (audio.getnchannels(), audio.getsampwidth(), audio.getframerate()) != (1, 2, 16000):
            raise ValueError("Expected 16 kHz mono PCM16")
        fmt = pb.AudioFormat(samplingRate=16000, channels=pb.AudioFormat.Mono,
                             format=pb.AudioFormat.AUD_FMT_S16,
                             mode=pb.AudioFormat.MODE_UNSPECIFIED)
        content = b"\x00" * (16000 * 2 // 2)
        content += audio.readframes(audio.getnframes())
        content += b"\x00" * (16000 * 2)
        packet_bytes = 3200  # 100 ms of PCM16, below the documented queue capacity.
        for offset in range(0, len(content), packet_bytes):
            yield pb.AudioPacket(format=fmt, audio=content[offset:offset + packet_bytes])
        print(f"Queued {len(content) // 2} samples")

started = time.monotonic()
with grpc.insecure_channel("127.0.0.1:8554") as channel:
    rpc.EmulatorControllerStub(channel).injectAudio(
        packets(), timeout=9, metadata=(("authorization", "Bearer " + token),))

print(f"Virtual microphone fixture stream completed in {time.monotonic() - started:.2f} s")
