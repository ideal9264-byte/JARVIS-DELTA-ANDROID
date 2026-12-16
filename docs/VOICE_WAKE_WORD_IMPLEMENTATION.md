# J.A.R.V.I.S. C — Offline Voice Wake Word Implementation

## Target experience

The user explicitly enables wake mode, grants microphone permission, and sees an ongoing Android foreground-service notification. The device performs wake-word detection locally. The microphone stream is not uploaded. On detecting the configured phrase ("你好，JARVIS"), the app moves into a short speech-capture session, converts the request to text, sends it to the assistant backend when configured, and speaks the reply. The user can stop wake mode from the app or its notification.

## Implementation decisions

- Use sherpa-onnx keyword spotting (KWS) for on-device wake detection, not Android's general-purpose SpeechRecognizer and not keyboard dictation.
- Start with the official Chinese/English Zipformer KWS model and validate a custom phrase configuration for "你好，JARVIS". If that exact phrase is not reliably recognized, expose a small set of tested alternatives rather than claiming arbitrary phrase support.
- Keep wake detection and audio buffering local. Only the post-wake request may be sent to a configured AI service; disclose that separately and provide an offline/stop path.
- Use an explicit user action to start/stop wake mode. Implement a foreground microphone service with a persistent notification and Android's microphone foreground-service permissions/type. Do not silently restart microphone capture after the user stops it.
- Handle Android 14+ foreground-service restrictions and microphone permission denial. Test lock-screen/background behavior on the target iQOO device before calling it supported.
- Keep the existing text input as a fallback, but remove the keyboard-dictation flow from the primary voice-assistant path.

## Delivery stages

1. **KWS integration:** Add the Android runtime, Chinese KWS model assets/download-and-integrity flow, and a foreground service. The app must show model readiness and explicit listening/stopped state.
2. **Wake-to-command handoff:** On wake detection, stop/coordinate KWS capture, record the user's command, detect end-of-speech, and return to wake mode after the spoken reply.
3. **Assistant brain:** Add a backend interface for a cloud LLM. Never embed provider secrets in the APK. No cloud response is claimed until a backend and authorized credentials are configured.
4. **Device validation:** Build debug APK, test foreground and screen-off behavior, false activations, battery use, permission revocation, and stop control on a real iQOO handset.

## Acceptance criteria

- Wake detection works offline and does not upload ambient audio.
- A persistent system indicator is visible while the microphone is active.
- The user can stop listening immediately.
- The app does not claim wake support until the model is bundled/installed and a real-device test passes.
- AI network transmission is separate, disclosed, and disabled until a backend is configured.
