package com.neuvoice.tts

import android.media.AudioFormat
import android.speech.tts.SynthesisCallback
import android.speech.tts.SynthesisRequest
import android.speech.tts.TextToSpeech
import android.speech.tts.TextToSpeechService
import android.speech.tts.Voice
import android.util.Log
import com.neuvoice.tts.core.LanguageMap
import com.neuvoice.tts.core.VoiceRegistry
import com.neuvoice.tts.engine.CustomVoiceStore
import com.neuvoice.tts.engine.NeuTtsNative
import com.neuvoice.tts.engine.NeuVoiceEngine
import com.neuvoice.tts.engine.VoicePreferences
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

class NeuVoiceTtsService : TextToSpeechService() {
    companion object {
        private const val TAG = "NeuVoiceTtsService"
    }

    private val stopRequested = AtomicBoolean(false)
    @Volatile private var currentLanguage: String = "en"

    override fun onCreate() {
        super.onCreate()
        Log.i(TAG, "NeuVoiceTtsService created")
    }

    override fun onIsLanguageAvailable(lang: String?, country: String?, variant: String?): Int {
        return LanguageMap.checkAvailability(lang, country, variant)
    }

    override fun onGetLanguage(): Array<String> {
        val activeLang = resolveActiveVoiceLanguage()
        val triplet = LanguageMap.toIso3Triplet(activeLang) ?: Triple("eng", "USA", "")
        return arrayOf(triplet.first, triplet.second, triplet.third)
    }

    override fun onLoadLanguage(lang: String?, country: String?, variant: String?): Int {
        val avail = LanguageMap.checkAvailability(lang, country, variant)
        if (avail >= TextToSpeech.LANG_AVAILABLE) {
            currentLanguage = LanguageMap.resolveNeuTtsLanguage(lang, country, variant) ?: "en"
        }
        return avail
    }

    override fun onGetVoices(): List<Voice> {
        return try {
            val real = CustomVoiceStore.loadAllVoices(this)
                .filter { it.isAvailable }
                .map { voiceInfo ->
                    val tag = LanguageMap.localeTagFor(voiceInfo.language)
                    val locale = Locale.forLanguageTag(tag)
                    Voice(
                        voiceInfo.id,
                        locale,
                        Voice.QUALITY_HIGH,
                        Voice.LATENCY_NORMAL,
                        false,
                        emptySet()
                    )
                }
            // Virtual per-language default voices ("neuvoice-default-<lang>") that always
            // resolve to whichever voice is active in NeuVoice.
            val defaults = LanguageMap.supportedCodes.sorted().map { code ->
                Voice(
                    VoiceRegistry.dynamicDefaultVoiceName(code),
                    Locale.forLanguageTag(LanguageMap.localeTagFor(code)),
                    Voice.QUALITY_HIGH,
                    Voice.LATENCY_NORMAL,
                    false,
                    emptySet()
                )
            }
            real + defaults
        } catch (e: Exception) {
            Log.e(TAG, "Failed to list voices", e)
            emptyList()
        }
    }

    override fun onIsValidVoiceName(voiceName: String?): Int {
        if (voiceName.isNullOrBlank()) return TextToSpeech.ERROR
        if (VoiceRegistry.isDynamicDefaultVoiceName(voiceName)) return TextToSpeech.SUCCESS
        val all = CustomVoiceStore.loadAllVoices(this)
        return if (all.any { it.isAvailable && it.id.equals(voiceName, ignoreCase = true) } ||
            VoiceRegistry.findReplacement(all, voiceName) != null) {
            TextToSpeech.SUCCESS
        } else {
            TextToSpeech.ERROR
        }
    }

    override fun onLoadVoice(voiceName: String?): Int {
        if (voiceName.isNullOrBlank()) return TextToSpeech.ERROR
        if (VoiceRegistry.isDynamicDefaultVoiceName(voiceName)) {
            val suffix = voiceName.trim().substringAfter('-', "").substringAfter('-', "")
            LanguageMap.resolveNeuTtsLanguage(suffix)?.let { currentLanguage = it }
            return TextToSpeech.SUCCESS
        }
        val match = CustomVoiceStore.loadAllVoices(this)
            .let { all ->
                all.firstOrNull { it.isAvailable && it.id.equals(voiceName, ignoreCase = true) }
                    ?: VoiceRegistry.findReplacement(all, voiceName)
            }
            ?: return TextToSpeech.ERROR
        currentLanguage = match.language
        return TextToSpeech.SUCCESS
    }

    override fun onGetDefaultVoiceNameFor(lang: String?, country: String?, variant: String?): String? {
        val resolved = LanguageMap.resolveNeuTtsLanguage(lang, country, variant) ?: return null
        // Return a virtual default voice name instead of the concrete active voice id.
        // Android caches this name and sends it back as request.voiceName; a concrete id
        // (e.g. "amelia") would override the voice later picked in NeuVoice.
        return VoiceRegistry.dynamicDefaultVoiceName(resolved)
    }

    override fun onStop() {
        stopRequested.set(true)
        NeuVoiceEngine.requestStop()
    }

    override fun onSynthesizeText(request: SynthesisRequest?, callback: SynthesisCallback?) {
        if (request == null || callback == null) return
        stopRequested.set(false)

        val text = request.charSequenceText?.toString()?.trim().orEmpty()
        if (text.isEmpty()) {
            callback.done()
            return
        }

        val reqLang = LanguageMap.resolveNeuTtsLanguage(
            request.language,
            request.country,
            request.variant
        ) ?: currentLanguage

        val ratePercent = request.speechRate
        val rateFactor = if (ratePercent > 0) ratePercent / 100.0f else 1.0f

        val startCode = callback.start(
            NeuTtsNative.SAMPLE_RATE,
            AudioFormat.ENCODING_PCM_16BIT,
            1
        )
        if (startCode != TextToSpeech.SUCCESS) {
            Log.e(TAG, "callback.start failed: $startCode")
            return
        }

        val maxBufBytes = callback.maxBufferSize.coerceAtLeast(2)

        val result = NeuVoiceEngine.synthesize(
            context = this,
            text = text,
            requestedVoiceName = request.voiceName,
            requestedLanguage = reqLang,
            seed = 0L,
            speechRate = rateFactor,
            onPcmChunk = { pcm ->
                writePcmToCallback(pcm, maxBufBytes, callback)
            }
        )

        if (stopRequested.get() || result.cancelled) {
            callback.done()
            return
        }

        if (!result.success) {
            Log.e(TAG, "Synthesis failed: ${result.errorMessage}")
            callback.error()
            return
        }

        callback.done()
    }

    override fun onDestroy() {
        stopRequested.set(true)
        NeuVoiceEngine.requestStop()
        NeuVoiceEngine.close()
        super.onDestroy()
    }

    private fun writePcmToCallback(
        pcm: ShortArray,
        maxBufBytes: Int,
        callback: SynthesisCallback
    ): Boolean {
        if (stopRequested.get()) return false
        val totalBytes = pcm.size * 2
        val raw = ByteArray(totalBytes)
        ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().put(pcm)

        // Ensure chunk size is even (16-bit aligned) and <= callback.maxBufferSize.
        val step = (maxBufBytes and 1.inv()).coerceAtLeast(2)
        var offset = 0
        while (offset < totalBytes && !stopRequested.get()) {
            val len = minOf(step, totalBytes - offset)
            val res = callback.audioAvailable(raw, offset, len)
            if (res != TextToSpeech.SUCCESS) {
                return false
            }
            offset += len
        }
        return !stopRequested.get()
    }

    private fun resolveActiveVoiceLanguage(): String {
        return try {
            val activeId = VoicePreferences.getActiveVoiceId(this)
            val all = CustomVoiceStore.loadAllVoices(this)
            all.firstOrNull { it.id == activeId }?.language ?: currentLanguage
        } catch (_: Exception) {
            currentLanguage
        }
    }
}
