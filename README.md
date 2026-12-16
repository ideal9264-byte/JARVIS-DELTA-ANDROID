# J.A.R.V.I.S. C — Android 4.6.0

Native Android assistant prototype. This release focuses on clearer and more reliable Chinese voice-input handoff, local conversation history, and explicit capability boundaries.

## Available in 4.6.0
- Chinese dictation through the user's currently selected Android keyboard/IME (for example, Doubao Input Method). The user starts dictation from the keyboard microphone and taps Send after recognition.
- Chinese text-to-speech when the device has a compatible Mandarin voice.
- Local rule-based chat for help, version, privacy, and supported-feature questions.
- App-private local chat history, capped at the latest 80 messages, with a clear-history control.
- Voice service diagnostic screen to list Android RecognitionService providers.

## Not implemented yet
- Hands-free wake word ("你好，JARVIS") and continuous listening.
- Cloud AI model connection. No API key is embedded in the APK.
- Real-time game prices or game-audio analysis.

## Privacy and fair-play boundaries
- This build does not request internet access and does not automatically upload chat content.
- It does not read game memory, inject into games, automate gameplay, or bypass anti-cheat systems.
- Microphone use is initiated by the user through the keyboard's voice-input control.

## Build
Pushing to `main` triggers the Android APK workflow. The generated debug APK is uploaded as a GitHub Actions artifact.

## Requirements
- Android 8.0 (API 26) or newer.
- A keyboard with voice dictation enabled for voice input.
- A compatible Chinese text-to-speech voice for spoken replies.
