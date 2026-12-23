# NeuVoice Android

NeuVoice is an offline, on-device Android system text-to-speech engine (`com.neuvoice.tts`) powered by [**NeuTTS**](https://github.com/neuphonic/neutts) and [**NeuTTS Mini 1**](https://huggingface.co/neuphonic/neutts-mini-1) by Neuphonic — an amazing, fast, natural-sounding on-device TTS engine with local voice cloning. Nothing is sent to a server: synthesis and voice cloning run entirely on your phone.

> **Quick install:** Prebuilt APKs on the [Releases](https://github.com/11sm11/NeuVoice-Android/releases) page are self-contained and already include all three `.gguf` model weights — just install and open.

## Features

- **Android system TTS engine.** NeuVoice registers as a `TextToSpeechService`, so any app that uses Android text-to-speech can speak through it.
- **Languages:** English (US and UK), French, German, Spanish, Portuguese (Brazil), Italian, Korean and Chinese.
- **22 stock voices** (with language and gender labels), plus custom voices.
- **On-device voice cloning.** Record 3–15 seconds from the microphone or import an audio file, type the transcript of what is said, and NeuVoice creates a new `.mtv` voice on the phone.
- **Import `.mtv` voices**, and preview, select, share/export or delete custom voices.
- **Long text** is split at sentence boundaries, so text longer than NeuTTS's ~30 s per-call limit is spoken in full.
- **Speech rate.** Android's speech-rate setting is applied with a lightweight pitch-preserving time-scale (clamped to 0.5x–2x).
- arm64-v8a only, Android 8.0 (API 26) or newer. Output is 24 kHz 16-bit mono PCM.

## Set NeuVoice as the phone's TTS engine

1. Install the APK and open **NeuVoice** once so it can unpack its models (about 140 MB) on first run.
2. In the app, tap **Open Android TTS Settings** (or go to Android **Settings › Text-to-speech output**).
3. Choose **NeuVoice** as the preferred engine.
4. Pick a voice in the NeuVoice app's **Voices** tab; tap a voice to make it the active system voice, and use the play button to preview it.

## Clone a voice

1. Open the **Clone Voice** tab.
2. Record from the microphone (3–15 s recommended) or import an audio file.
3. Enter a voice name, choose the language, and type the reference transcript (every word spoken in the clip; required by the voice encoder).
4. Tap to create the voice. It is saved under the app's `filesDir/neutts/custom_voices/` and appears in the Voices list.
5. Only clone a voice you have the right to use.

## Build from source

Requirements: JDK 17, Android SDK (platform 35, build-tools 35), Android NDK r30 (`30.0.16248370`). The native bridge is built with `ndk-build`, so no CMake install is needed.

Prebuilt release APKs already bundle the models, while the git source tree keeps them out via `.gitignore`. If you are building from source, accept the model terms on [neuphonic/neutts-mini-1](https://huggingface.co/neuphonic/neutts-mini-1), download these files, and place them in `app/src/main/assets/models/`:

- `neutts-backbone-q8_0.gguf`
- `neutts-decoder-q8_0.gguf`
- `neutts-voice-encoder-q8_0.gguf`

The prebuilt `libneutts.so` (arm64-v8a) goes in `app/src/main/jniLibs/arm64-v8a/`, the text front-end data in `app/src/main/assets/neutts-data/`, and the stock voices in `app/src/main/assets/voices/`. Create `local.properties` with `sdk.dir=<path to Android SDK>`.

```bash
./gradlew testDebugUnitTest
./gradlew assembleDebug
# APK: app/build/outputs/apk/debug/app-debug.apk
```

See `BUILD_NOTES.md` for the project layout and verification details.

## Licenses & Attribution

NeuVoice bundles components from [NeuTTS](https://github.com/neuphonic/neutts) by Neuphonic Limited:

- **NeuTTS Mini 1 & NeuTTS runtime** (`libneutts.so`, the backbone and decoder models `neutts-backbone-q8_0.gguf` and `neutts-decoder-q8_0.gguf`, the stock `.mtv` voices, and the G2P data in `neutts-data/`) — Copyright Neuphonic Limited, licensed under the **NeuTTS Open License v1.1**. The full license text is in [`LICENSE_NEUTTS.txt`](LICENSE_NEUTTS.txt). It allows free non-commercial and research use, and commercial use by entities under US$1M annual revenue; larger commercial deployments need a paid license from Neuphonic.
- **NeuTTS Voice Encoder** (`neutts-voice-encoder-q8_0.gguf`, derived from Qwen3-TTS by Alibaba Cloud) — Copyright Neuphonic Limited, licensed under the **Apache License 2.0 (full text in `LICENSE_APACHE_2.0.txt`)**.
- **Stock voices** are made from recordings in Google FLEURS (CC BY 4.0) and Mozilla Common Voice (CC0 1.0).

The same attributions and the full texts of both the NeuTTS Open License v1.1 and Apache License 2.0 are shown inside the app: tap the **Licenses** (info) icon in the top bar.
