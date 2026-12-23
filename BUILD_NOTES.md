# NeuVoice Build Notes

## Overview

NeuVoice (`com.neuvoice.tts`) is a fully offline, on-device Android `TextToSpeechService` powered by `libneutts.so` (`arm64-v8a`).

## Project Structure

- `app/src/main/cpp/` — NDK `ndk-build` JNI bridge (`neuvoice_jni.c`, `Android.mk`, `Application.mk`, `include/neutts.h`) linked against prebuilt `libneutts.so` with `-Wl,-z,max-page-size=16384`.
- `app/src/main/jniLibs/arm64-v8a/libneutts.so` — prebuilt NeuTTS runtime (telemetry stub excluded).
- `app/src/main/assets/` — bundled uncompressed (`.gguf`, `.mtv`, `.bin`) models, `neutts-data/`, 22 stock `.mtv` voices + `voices.json`, and `asset_manifest.txt` for version-stamped extraction with exact byte progress.
- `app/src/main/java/com/neuvoice/tts/core/` — pure Kotlin, JVM-testable modules:
  - `LanguageMap.kt` — ISO-3 / ISO-2 locale resolution and Android TTS availability mapping (`en`, `en-GB`, `fr`, `de`, `es`, `pt`, `it`, `ko`, `zh`; Japanese unavailable due to missing dictionary).
  - `TextChunker.kt` — conservative sentence/clause/word/CJK chunking under NeuTTS's 30 s synthesis limit, plus recursive `splitFurther()` for overlong/cut-short retries.
  - `VoiceRegistry.kt` — `voices.json` and `custom_voices.json` parsing/serialization, bundled gender table for the 22 stock voices, and request voice selection fallback logic.
  - `PcmAudio.kt` — float/int16 PCM conversions, mono downmix, and WAV header encode/decode helpers.
  - `TimeScaler.kt` — lightweight WSOLA (overlap-add) speech-rate scaler for mono 16-bit PCM.
- `app/src/main/java/com/neuvoice/tts/engine/` — JNI wrapper (`NeuTtsNative`), thread-safe version-stamped `AssetExtractor`, `VoicePreferences`, `CustomVoiceStore`, and serialized singleton `NeuVoiceEngine` (one lock for all model calls, `AtomicBoolean` cancellation flag).
- `app/src/main/java/com/neuvoice/tts/audio/` — microphone `AudioRecorder`, `AudioFileDecoder` (`MediaExtractor` + `MediaCodec` + fast-path PCM WAV), and `AudioTrack`-based `AudioPreviewPlayer`.
- `app/src/main/java/com/neuvoice/tts/` — `NeuVoiceTtsService`, `CheckVoiceData`, `GetSampleText`, and `MainActivity`.
- `app/src/main/java/com/neuvoice/tts/ui/` — Material 3 dark-friendly Compose UI (`Theme.kt`, `VoicesScreen.kt`, `CloneVoiceScreen.kt`).
- `app/src/test/java/com/neuvoice/tts/core/` — JUnit 4 JVM unit tests using `org.json:json:20240303`.

## Speech-Rate Handling

- Android passes `SynthesisRequest.speechRate` as a percentage (`100` = normal speed).
- Rate is clamped to `[0.5x, 2.0x]` in `TimeScaler`.
- When `|rate - 1.0| < 0.03`, audio chunks stream straight from `neutts_synthesize_stream` to the TTS callback with zero buffering and no time-scaling overhead.
- When `|rate - 1.0| >= 0.03`, each sentence chunk is buffered and processed once with Hann-windowed WSOLA (20 ms window, 10 ms hop, cross-correlation search) to change tempo while preserving pitch and avoiding inter-chunk seam clicks. If a buffered chunk hits `cut_short`, it is discarded, split further, and retried cleanly.

## Manifest Actions Note

Android's `TextToSpeech.Engine` constants use:
- `android.speech.tts.engine.CHECK_TTS_DATA` (`CheckVoiceData`)
- `android.speech.tts.engine.GET_SAMPLE_TEXT` (`GetSampleText`)
- `android.intent.action.TTS_SERVICE` (`NeuVoiceTtsService`, protected by `android.permission.BIND_TTS_SERVICE`)

## Build & Verification

- Built with `ndk-build` (NDK r30 `30.0.16248370`), Gradle 8.13, AGP 8.13.2, Kotlin 2.3.21, Compose BOM `2026.06.01`, `compileSdk`/`targetSdk` 35, `minSdk` 26, `arm64-v8a` only.
- `packaging.jniLibs.useLegacyPackaging = false` and `androidResources.noCompress += ['gguf', 'mtv', 'bin']` keep all native libs, models, voices, and `zh_g2p.bin` stored uncompressed in the APK.
- Both `libneutts.so` and `libneuvoice_jni.so` verified with `llvm-readelf -lW` to have `LOAD` segment alignment `0x4000` (16 KB).
- All 12 dynamically imported `neutts_*` symbols in `libneuvoice_jni.so` verified against `libneutts.so` exports.
- `libneutts_telemetry.so` is not included in the APK.
- Unit tests (`./gradlew testDebugUnitTest`): 23 tests, 0 failures, 0 errors.
- Debug APK: `app/build/outputs/apk/debug/app-debug.apk` (165,930,266 bytes).
