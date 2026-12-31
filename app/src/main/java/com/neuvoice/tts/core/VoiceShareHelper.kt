package com.neuvoice.tts.core

import java.io.File

internal object VoiceShareHelper {
    fun writeTranscriptFile(cacheDir: File, mtvFile: File, voice: VoiceInfo): File? {
        if (voice.transcript.isBlank()) return null
        val dir = File(cacheDir, "shared_voices")
        dir.mkdirs()
        return File(dir, "${mtvFile.nameWithoutExtension}_transcript.txt").apply {
            writeText(voice.transcript, Charsets.UTF_8)
        }
    }

    fun shareText(voice: VoiceInfo): String =
        "Voice: ${voice.name}\nLanguage: ${voice.language}\nReference transcript:\n${voice.transcript}"
}
