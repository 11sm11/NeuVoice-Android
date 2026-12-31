# NeuVoice Android

NeuVoice is an offline, on-device Android system text-to-speech engine (`com.neuvoice.tts`) powered by [**NeuTTS**](https://github.com/neuphonic/neutts) and [**NeuTTS Mini 1**](https://huggingface.co/neuphonic/neutts-mini-1) by Neuphonic — an amazing, fast, natural-sounding on-device TTS engine with local voice cloning. Nothing is sent to a server: synthesis and voice cloning run entirely on your phone.

> **Quick install:** Prebuilt APKs on the [Releases](https://github.com/11sm11/NeuVoice-Android/releases) page are self-contained and already include all three `.gguf` model weights — just install and open.

> **Looking for Windows desktop / SAPI 5?** Check out [NeuVoice Windows](https://github.com/11sm11/NeuVoice-Windows) — shares `.mtv` custom voices with Android.

## Features

- **Android system TTS engine.** NeuVoice registers as a `TextToSpeechService`, so any app that uses Android text-to-speech can speak through it.
- **Languages:** English (US and UK), French, German, Spanish, Portuguese (Brazil), Italian, Korean and Chinese.
- **[NeuTTS 2.1.0](https://github.com/neuphonic/neutts/releases/tag/v2.1.0)** runtime, with faster voice cloning and improved text normalization for reading numbers, dates, abbreviations and other real-world text.
- **20 stock voices** (with language and gender labels), including `arthur`, `nora` and `javier`, plus custom voices.
- **On-device voice cloning.** Record 3–15 seconds from the microphone or import an audio file, type the transcript of what is said, and NeuVoice creates a new `.mtv` voice on the phone.
- **Import `.mtv` voices**, and preview, select, share/export or delete custom voices.
- **Share custom voices with transcripts.** Tap **Share** on a custom voice to export both the `.mtv` file and its `_transcript.txt` reference transcript (the transcript is also copied to the clipboard), making it easy to import on another Android or Windows device.
- **Streaming synthesis & long text.** Audio streams as it is generated (including at custom speech rates) and long text is split at sentence boundaries with fast first-chunk startup for smooth reading in e-book readers.
- **Speech rate.** Android's speech-rate setting is applied with a streaming pitch-preserving time-scale (clamped to 0.5x–2x).
- **Built-in Help Guide.** Tap the **Info** icon in the top bar for step-by-step default TTS setup, battery optimization shortcuts for screen-off playback, and notification permission controls.
- arm64-v8a only, Android 8.0 (API 26) or newer. Output is 24 kHz 16-bit mono PCM.

## Set NeuVoice as the phone's TTS engine

1. Install the APK and open **NeuVoice** once so it can unpack its models (about 140 MB) on first run.
2. In the app, tap **Open Android TTS Settings** (or go to Android **Settings › Text-to-speech output**).
3. Choose **NeuVoice** as the preferred engine.
4. Pick a voice in the NeuVoice app's **Voices** tab; tap a voice to make it the active system voice, and use the play button to preview it.

## Battery optimization & background playback

To keep NeuVoice speaking smoothly when the screen turns off (especially in e-book readers):

1. Open NeuVoice and tap the **Info** icon in the top bar to open the **Help Guide**.
2. Tap **Battery settings** and set NeuVoice's battery usage to **Unrestricted** (or disable battery optimization for NeuVoice).
3. On Android 13+, you can also allow **Notification permission** (prompted once on first launch, or anytime from the Info Help Guide) to help prevent the system from restricting background use.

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
- **Stock voices** are made from recordings in Google FLEURS (CC BY 4.0) and the VCTK Corpus 0.92 (CC BY 4.0, Yamagishi, Veaux and MacDonald, University of Edinburgh). FLEURS transcripts are from FLoRes, Meta (CC BY-SA 4.0).
- **KleidiAI** (Copyright 2024-2026 Arm Limited and/or its affiliates, and 2026 Fujitsu Limited) — licensed under the **Apache License 2.0**.

The same attributions and the full texts of both the NeuTTS Open License v1.1 and Apache License 2.0 are shown inside the app below the Help Guide: tap the **Info** icon in the top bar.
