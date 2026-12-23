package com.neuvoice.tts.engine

object NeuTtsNative {
    const val SAMPLE_RATE = 24000

    const val NEUTTS_OK = 0
    const val NEUTTS_ERR_INVALID_ARG = 1
    const val NEUTTS_ERR_NOT_FOUND = 2
    const val NEUTTS_ERR_INVALID_MODEL = 3
    const val NEUTTS_ERR_INVALID_VOICE = 4
    const val NEUTTS_ERR_UNSUPPORTED_LANGUAGE = 5
    const val NEUTTS_ERR_OUT_OF_MEMORY = 6
    const val NEUTTS_ERR_INTERNAL = 7

    const val WARN_SHORT = 1 shl 0
    const val WARN_LONG = 1 shl 1
    const val WARN_EDGE_NOISE = 1 shl 2
    const val WARN_TIMING = 1 shl 3

    interface AudioStreamCallback {
        fun onAudio(pcm: ShortArray): Boolean
    }

    init {
        System.loadLibrary("neutts")
        System.loadLibrary("neuvoice_jni")
    }

    @JvmStatic external fun nativeVersion(): String
    @JvmStatic external fun nativeLastError(): String
    @JvmStatic external fun nativeSampleRate(): Int

    @JvmStatic external fun nativeModelOpen(
        backbonePath: String,
        decoderPath: String,
        dataDir: String?,
        nThreads: Int
    ): Long

    @JvmStatic external fun nativeModelClose(modelPtr: Long)

    @JvmStatic external fun nativeSupportsLanguage(modelPtr: Long, language: String): Boolean

    @JvmStatic external fun nativeVoiceOpen(
        modelPtr: Long,
        voicePath: String,
        transcript: String,
        language: String
    ): Long

    @JvmStatic external fun nativeVoiceClose(voicePtr: Long)

    @JvmStatic external fun nativeVoiceCreateEx(
        modelPtr: Long,
        encoderPath: String,
        samples: FloatArray,
        sampleRate: Int,
        transcript: String,
        language: String,
        outPath: String,
        outWarnings: IntArray?
    ): Int

    @JvmStatic external fun nativeSynthesizeStream(
        modelPtr: Long,
        voicePtr: Long,
        text: String,
        language: String,
        seed: Long,
        callback: AudioStreamCallback,
        outCutShort: BooleanArray?
    ): Int

    fun formatWarnings(mask: Int): List<String> {
        val list = mutableListOf<String>()
        if ((mask and WARN_SHORT) != 0) {
            list.add("Recording is under 3 seconds of speech; voice similarity may be lower.")
        }
        if ((mask and WARN_LONG) != 0) {
            list.add("Recording is over 15 seconds of speech; synthesis will be slower.")
        }
        if ((mask and WARN_EDGE_NOISE) != 0) {
            list.add("Detected possible noise just before the first word or after the last word.")
        }
        if ((mask and WARN_TIMING) != 0) {
            list.add("Some word timing alignments may be slightly off.")
        }
        return list
    }

    fun statusName(status: Int): String = when (status) {
        NEUTTS_OK -> "OK"
        NEUTTS_ERR_INVALID_ARG -> "INVALID_ARG"
        NEUTTS_ERR_NOT_FOUND -> "NOT_FOUND"
        NEUTTS_ERR_INVALID_MODEL -> "INVALID_MODEL"
        NEUTTS_ERR_INVALID_VOICE -> "INVALID_VOICE"
        NEUTTS_ERR_UNSUPPORTED_LANGUAGE -> "UNSUPPORTED_LANGUAGE"
        NEUTTS_ERR_OUT_OF_MEMORY -> "OUT_OF_MEMORY"
        NEUTTS_ERR_INTERNAL -> "INTERNAL"
        else -> "ERR_$status"
    }
}
