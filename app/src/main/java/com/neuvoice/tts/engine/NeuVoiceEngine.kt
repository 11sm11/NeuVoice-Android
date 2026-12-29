package com.neuvoice.tts.engine

import android.content.Context
import android.util.Log
import com.neuvoice.tts.core.LanguageMap
import com.neuvoice.tts.core.TextChunker
import com.neuvoice.tts.core.TimeScaler
import com.neuvoice.tts.core.VoiceInfo
import com.neuvoice.tts.core.VoiceRegistry
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlin.math.abs

data class SynthesisResult(
    val success: Boolean,
    val cancelled: Boolean = false,
    val cutShort: Boolean = false,
    val errorMessage: String? = null
)

data class CloneResult(
    val success: Boolean,
    val voice: VoiceInfo? = null,
    val warnings: List<String> = emptyList(),
    val warningMask: Int = 0,
    val errorMessage: String? = null
)

/**
 * Process-wide singleton managing the single NeuTTS native model and active voice.
 * All native calls on the model are serialized via [engineLock].
 */
object NeuVoiceEngine {
    private const val TAG = "NeuVoiceEngine"
    private const val MAX_SPLIT_DEPTH = 4

    private val engineLock = ReentrantLock()
    private val cancelFlag = AtomicBoolean(false)

    private var modelPtr: Long = 0L
    private var voicePtr: Long = 0L
    private var loadedVoiceId: String? = null
    private var loadedVoicePath: String? = null
    private var loadedVoiceTranscript: String? = null
    private var loadedVoiceLanguage: String? = null
    private var loadedPrefsVersion: Long = -1L

    fun requestStop() {
        cancelFlag.set(true)
    }

    fun clearStop() {
        cancelFlag.set(false)
    }

    fun isStopped(): Boolean = cancelFlag.get()

    fun getVersion(): String = try {
        NeuTtsNative.nativeVersion()
    } catch (_: Throwable) {
        "unavailable"
    }

    fun ensureModelOpen(context: Context): Result<Long> {
        val extracted = AssetExtractor.ensureExtracted(context)
        if (extracted.isFailure) {
            return Result.failure(extracted.exceptionOrNull() ?: IllegalStateException("Extraction failed"))
        }

        engineLock.withLock {
            if (modelPtr != 0L) return Result.success(modelPtr)

            val backbone = AssetExtractor.backboneFile(context)
            val decoder = AssetExtractor.decoderFile(context)
            val dataDir = AssetExtractor.dataDir(context)

            if (!backbone.exists() || !decoder.exists()) {
                return Result.failure(IllegalStateException("Model files missing after extraction"))
            }

            Log.i(TAG, "Opening NeuTTS model...")
            val ptr = NeuTtsNative.nativeModelOpen(
                backbonePath = backbone.absolutePath,
                decoderPath = decoder.absolutePath,
                dataDir = dataDir.absolutePath,
                nThreads = 0
            )
            if (ptr == 0L) {
                val err = NeuTtsNative.nativeLastError().ifBlank { "neutts_model_open returned null" }
                Log.e(TAG, "Failed to open model: $err")
                return Result.failure(IllegalStateException(err))
            }
            modelPtr = ptr
            Log.i(TAG, "NeuTTS model opened (version=${NeuTtsNative.nativeVersion()})")
            return Result.success(ptr)
        }
    }

    fun supportsLanguage(context: Context, language: String): Boolean {
        val modelRes = ensureModelOpen(context)
        val ptr = modelRes.getOrNull() ?: return false
        engineLock.withLock {
            if (modelPtr == 0L) return false
            return NeuTtsNative.nativeSupportsLanguage(ptr, language)
        }
    }

    fun synthesize(
        context: Context,
        text: String,
        requestedVoiceName: String? = null,
        requestedLanguage: String? = null,
        seed: Long = 0L,
        speechRate: Float = 1.0f,
        onPcmChunk: (ShortArray) -> Boolean
    ): SynthesisResult {
        val cleanText = text.trim()
        if (cleanText.isEmpty()) return SynthesisResult(success = true)

        cancelFlag.set(false)

        val modelRes = ensureModelOpen(context)
        if (modelRes.isFailure) {
            return SynthesisResult(
                success = false,
                errorMessage = modelRes.exceptionOrNull()?.message ?: "Failed to open engine"
            )
        }

        val clampedRate = TimeScaler.clampRate(speechRate)
        val applyTimeScale = abs(clampedRate - 1.0f) >= 0.03f

        engineLock.withLock {
            if (cancelFlag.get()) {
                return SynthesisResult(success = false, cancelled = true)
            }
            if (modelPtr == 0L) {
                return SynthesisResult(success = false, errorMessage = "Model not open")
            }

            val prefsVersion = VoicePreferences.getVersion(context)
            val allVoices = CustomVoiceStore.loadAllVoices(context)
            val activeId = VoicePreferences.getActiveVoiceId(context)
            val selectedVoice = VoiceRegistry.pickVoiceForRequest(
                voices = allVoices,
                activeVoiceId = activeId,
                requestedVoiceName = requestedVoiceName,
                requestedLanguage = requestedLanguage
            ) ?: return SynthesisResult(success = false, errorMessage = "No available voice found")

            val synthLang = resolveSynthLanguage(requestedLanguage, selectedVoice.language)
            if (!ensureVoiceLoadedLocked(selectedVoice, prefsVersion)) {
                return SynthesisResult(
                    success = false,
                    errorMessage = NeuTtsNative.nativeLastError().ifBlank { "Failed to load voice ${selectedVoice.name}" }
                )
            }

            val chunks = TextChunker.chunk(cleanText, synthLang)
            var anyCutShort = false

            for (chunk in chunks) {
                if (cancelFlag.get()) {
                    return SynthesisResult(success = false, cancelled = true, cutShort = anyCutShort)
                }
                val chunkRes = synthesizeChunkRecursiveLocked(
                    chunk = chunk,
                    language = synthLang,
                    seed = seed,
                    rate = clampedRate,
                    applyTimeScale = applyTimeScale,
                    depth = 0,
                    onPcmChunk = onPcmChunk
                )
                if (chunkRes.cutShort) anyCutShort = true
                if (chunkRes.cancelled) {
                    return SynthesisResult(success = false, cancelled = true, cutShort = anyCutShort)
                }
                if (!chunkRes.success) {
                    return SynthesisResult(
                        success = false,
                        cutShort = anyCutShort,
                        errorMessage = chunkRes.errorMessage
                    )
                }
            }

            return SynthesisResult(success = true, cutShort = anyCutShort)
        }
    }

    private fun synthesizeChunkRecursiveLocked(
        chunk: String,
        language: String,
        seed: Long,
        rate: Float,
        applyTimeScale: Boolean,
        depth: Int,
        onPcmChunk: (ShortArray) -> Boolean
    ): SynthesisResult {
        if (cancelFlag.get()) return SynthesisResult(success = false, cancelled = true)
        if (chunk.isBlank()) return SynthesisResult(success = true)

        val cutShortOut = booleanArrayOf(false)
        var emittedAny = false
        var deliveryFailed = false
        // Speech rate != 1.0: scale incrementally so audio is delivered while the chunk is still
        // being synthesized, instead of buffering the whole chunk first.
        val scaler = if (applyTimeScale) TimeScaler.Stream(rate, NeuTtsNative.SAMPLE_RATE) else null

        val callback = object : NeuTtsNative.AudioStreamCallback {
            override fun onAudio(pcm: ShortArray): Boolean {
                if (cancelFlag.get()) return false
                if (pcm.isEmpty()) return true
                val toDeliver = if (scaler != null) scaler.push(pcm) else pcm
                if (toDeliver.isEmpty()) return true
                emittedAny = true
                val ok = onPcmChunk(toDeliver)
                if (!ok) deliveryFailed = true
                return ok
            }
        }

        val status = NeuTtsNative.nativeSynthesizeStream(
            modelPtr = modelPtr,
            voicePtr = voicePtr,
            text = chunk,
            language = language,
            seed = seed,
            callback = callback,
            outCutShort = cutShortOut
        )

        if (cancelFlag.get()) {
            return SynthesisResult(success = false, cancelled = true)
        }

        val wasCutShort = cutShortOut[0]

        // If refused as too long before emitting audio, split and retry both halves.
        if (status == NeuTtsNative.NEUTTS_ERR_INVALID_ARG && !emittedAny && depth < MAX_SPLIT_DEPTH) {
            val parts = TextChunker.splitFurther(chunk)
            if (parts.size > 1) {
                Log.w(TAG, "Chunk refused as too long (len=${chunk.length}); splitting into ${parts.size}")
                return synthesizePartsLocked(parts, language, seed, rate, applyTimeScale, depth + 1, onPcmChunk)
            }
        }

        // If we are time-scaling (rate != 1.0) and the chunk hit the 30 s limit before any scaled
        // audio was delivered, discard & split cleanly. Once audio has been delivered it cannot be
        // taken back, so keep it (same as the rate == 1.0 streaming path).
        if (status == NeuTtsNative.NEUTTS_OK && wasCutShort && scaler != null && !emittedAny && depth < MAX_SPLIT_DEPTH) {
            val parts = TextChunker.splitFurther(chunk)
            if (parts.size > 1) {
                Log.w(TAG, "Chunk cut short (len=${chunk.length}); splitting into ${parts.size} and retrying")
                return synthesizePartsLocked(parts, language, seed, rate, applyTimeScale, depth + 1, onPcmChunk)
            }
        }

        if (status != NeuTtsNative.NEUTTS_OK) {
            val err = NeuTtsNative.nativeLastError()
                .ifBlank { "Synthesis failed (${NeuTtsNative.statusName(status)})" }
            Log.e(TAG, "Synthesis error for chunk len=${chunk.length}: $err")
            return SynthesisResult(success = false, cutShort = wasCutShort, errorMessage = err)
        }

        if (scaler != null && deliveryFailed) {
            return SynthesisResult(success = false, cancelled = true, cutShort = wasCutShort)
        }

        if (scaler != null) {
            val tail = scaler.flush()
            if (tail.isNotEmpty()) {
                val ok = onPcmChunk(tail)
                if (!ok || cancelFlag.get()) {
                    return SynthesisResult(success = false, cancelled = true, cutShort = wasCutShort)
                }
            }
        }

        return SynthesisResult(success = true, cutShort = wasCutShort)
    }

    private fun synthesizePartsLocked(
        parts: List<String>,
        language: String,
        seed: Long,
        rate: Float,
        applyTimeScale: Boolean,
        depth: Int,
        onPcmChunk: (ShortArray) -> Boolean
    ): SynthesisResult {
        var anyCutShort = false
        for (part in parts) {
            val res = synthesizeChunkRecursiveLocked(part, language, seed, rate, applyTimeScale, depth, onPcmChunk)
            if (res.cutShort) anyCutShort = true
            if (res.cancelled || !res.success) {
                return res.copy(cutShort = anyCutShort)
            }
        }
        return SynthesisResult(success = true, cutShort = anyCutShort)
    }

    fun createVoice(
        context: Context,
        name: String,
        language: String,
        transcript: String,
        monoSamples: FloatArray,
        sampleRate: Int,
        gender: String = "custom"
    ): CloneResult {
        val cleanName = name.trim()
        val cleanTranscript = transcript.trim()
        val resolvedLang = LanguageMap.resolveNeuTtsLanguage(language) ?: language.trim()

        if (cleanName.isEmpty()) {
            return CloneResult(success = false, errorMessage = "Voice name is required.")
        }
        if (cleanTranscript.isEmpty()) {
            return CloneResult(success = false, errorMessage = "Reference transcript is required.")
        }
        if (monoSamples.isEmpty()) {
            return CloneResult(success = false, errorMessage = "Audio recording is empty.")
        }
        if (sampleRate < 8000 || sampleRate > 192000) {
            return CloneResult(
                success = false,
                errorMessage = "Sample rate $sampleRate Hz is outside supported range (8000–192000 Hz)."
            )
        }
        if (!LanguageMap.isSupported(resolvedLang)) {
            return CloneResult(
                success = false,
                errorMessage = "Language '$language' is not supported by this build."
            )
        }

        val modelRes = ensureModelOpen(context)
        if (modelRes.isFailure) {
            return CloneResult(
                success = false,
                errorMessage = modelRes.exceptionOrNull()?.message ?: "Failed to open engine"
            )
        }

        val encoderFile = AssetExtractor.encoderFile(context)
        if (!encoderFile.exists()) {
            return CloneResult(success = false, errorMessage = "Voice encoder model file not found.")
        }

        val id = CustomVoiceStore.generateId(cleanName)
        val outFile = CustomVoiceStore.newOutputMtvFile(context, id)
        val tmpFile = File(outFile.parentFile, "${outFile.name}.tmp")
        if (tmpFile.exists()) tmpFile.delete()

        val warningsOut = intArrayOf(0)
        val status: Int
        val lastErr: String

        engineLock.withLock {
            if (modelPtr == 0L) {
                return CloneResult(success = false, errorMessage = "Model is not open.")
            }
            status = NeuTtsNative.nativeVoiceCreateEx(
                modelPtr = modelPtr,
                encoderPath = encoderFile.absolutePath,
                samples = monoSamples,
                sampleRate = sampleRate,
                transcript = cleanTranscript,
                language = resolvedLang,
                outPath = tmpFile.absolutePath,
                outWarnings = warningsOut
            )
            lastErr = if (status != NeuTtsNative.NEUTTS_OK) {
                NeuTtsNative.nativeLastError()
            } else {
                ""
            }
        }

        if (status != NeuTtsNative.NEUTTS_OK) {
            tmpFile.delete()
            return CloneResult(
                success = false,
                errorMessage = lastErr.ifBlank { "Voice creation failed (${NeuTtsNative.statusName(status)})" }
            )
        }

        if (outFile.exists()) outFile.delete()
        if (!tmpFile.renameTo(outFile)) {
            tmpFile.copyTo(outFile, overwrite = true)
            tmpFile.delete()
        }

        val voice = VoiceInfo(
            id = id,
            name = cleanName,
            language = resolvedLang,
            gender = gender,
            transcript = cleanTranscript,
            filePath = outFile.absolutePath,
            isStock = false,
            isAvailable = true
        )
        CustomVoiceStore.registerCustomVoice(context, voice)

        val mask = warningsOut[0]
        return CloneResult(
            success = true,
            voice = voice,
            warnings = NeuTtsNative.formatWarnings(mask),
            warningMask = mask
        )
    }

    fun close() {
        cancelFlag.set(true)
        engineLock.withLock {
            closeVoiceLocked()
            if (modelPtr != 0L) {
                Log.i(TAG, "Closing NeuTTS model")
                NeuTtsNative.nativeModelClose(modelPtr)
                modelPtr = 0L
            }
        }
    }

    private fun ensureVoiceLoadedLocked(voice: VoiceInfo, prefsVersion: Long): Boolean {
        val voiceLang = LanguageMap.baseLanguage(voice.language).ifEmpty { voice.language }
        val sameVoice = voicePtr != 0L &&
            loadedVoiceId == voice.id &&
            loadedVoicePath == voice.filePath &&
            loadedVoiceTranscript == voice.transcript &&
            loadedVoiceLanguage == voiceLang &&
            loadedPrefsVersion == prefsVersion

        if (sameVoice) return true

        closeVoiceLocked()

        val mtvFile = File(voice.filePath)
        if (!mtvFile.exists()) {
            Log.e(TAG, "Voice file missing: ${mtvFile.absolutePath}")
            return false
        }

        Log.i(TAG, "Loading voice '${voice.id}' (lang=$voiceLang)")
        val ptr = NeuTtsNative.nativeVoiceOpen(
            modelPtr = modelPtr,
            voicePath = mtvFile.absolutePath,
            transcript = voice.transcript,
            language = voiceLang
        )
        if (ptr == 0L) {
            return false
        }

        voicePtr = ptr
        loadedVoiceId = voice.id
        loadedVoicePath = voice.filePath
        loadedVoiceTranscript = voice.transcript
        loadedVoiceLanguage = voiceLang
        loadedPrefsVersion = prefsVersion
        return true
    }

    private fun closeVoiceLocked() {
        if (voicePtr != 0L) {
            NeuTtsNative.nativeVoiceClose(voicePtr)
            voicePtr = 0L
        }
        loadedVoiceId = null
        loadedVoicePath = null
        loadedVoiceTranscript = null
        loadedVoiceLanguage = null
        loadedPrefsVersion = -1L
    }

    private fun resolveSynthLanguage(requestedLanguage: String?, voiceLanguage: String): String {
        if (!requestedLanguage.isNullOrBlank()) {
            val resolved = LanguageMap.resolveNeuTtsLanguage(requestedLanguage)
            if (resolved != null) return resolved
        }
        return LanguageMap.resolveNeuTtsLanguage(voiceLanguage) ?: voiceLanguage
    }
}
