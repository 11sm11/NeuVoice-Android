package com.neuvoice.tts.engine

import android.content.Context
import com.neuvoice.tts.core.LanguageMap
import com.neuvoice.tts.core.VoiceInfo
import com.neuvoice.tts.core.VoiceRegistry
import java.io.File
import java.io.InputStream
import java.util.UUID

object CustomVoiceStore {
    private const val METADATA_FILE = "custom_voices.json"
    private val lock = Any()

    private fun metadataFile(context: Context): File =
        File(AssetExtractor.customVoicesDir(context), METADATA_FILE)

    fun loadStockVoices(context: Context): List<VoiceInfo> {
        val voicesFile = AssetExtractor.stockVoicesJsonFile(context)
        val jsonText = if (voicesFile.exists()) {
            voicesFile.readText(Charsets.UTF_8)
        } else {
            context.assets.open("voices/voices.json").bufferedReader(Charsets.UTF_8).use { it.readText() }
        }
        return VoiceRegistry.parseStockVoicesJson(
            jsonText = jsonText,
            voicesDir = AssetExtractor.stockVoicesDir(context).absolutePath,
            supportedLanguages = LanguageMap.supportedCodes
        )
    }

    fun loadCustomVoices(context: Context): List<VoiceInfo> {
        synchronized(lock) {
            val file = metadataFile(context)
            if (!file.exists()) return emptyList()
            return try {
                VoiceRegistry.parseCustomVoicesJson(
                    jsonText = file.readText(Charsets.UTF_8),
                    supportedLanguages = LanguageMap.supportedCodes
                ).filter { File(it.filePath).exists() }
            } catch (_: Exception) {
                emptyList()
            }
        }
    }

    fun loadAllVoices(context: Context): List<VoiceInfo> {
        return loadStockVoices(context) + loadCustomVoices(context)
    }

    fun newOutputMtvFile(context: Context, id: String): File {
        val dir = AssetExtractor.customVoicesDir(context)
        dir.mkdirs()
        return File(dir, "$id.mtv")
    }

    fun generateId(name: String): String {
        val slug = name.lowercase()
            .replace(Regex("[^a-z0-9]+"), "_")
            .trim('_')
            .take(24)
            .ifEmpty { "voice" }
        val suffix = UUID.randomUUID().toString().substring(0, 6)
        return "custom_${slug}_$suffix"
    }

    fun registerCustomVoice(context: Context, voice: VoiceInfo) {
        synchronized(lock) {
            val current = loadCustomVoicesUnsafe(context).toMutableList()
            current.removeAll { it.id == voice.id }
            current.add(voice)
            saveCustomVoicesUnsafe(context, current)
            VoicePreferences.bumpVersion(context)
        }
    }

    fun importMtvVoice(
        context: Context,
        name: String,
        language: String,
        transcript: String,
        inputStream: InputStream
    ): VoiceInfo {
        synchronized(lock) {
            val id = generateId(name)
            val dest = newOutputMtvFile(context, id)
            val tmp = File(dest.parentFile, "${dest.name}.tmp")
            inputStream.use { input ->
                tmp.outputStream().use { out ->
                    input.copyTo(out)
                    out.flush()
                }
            }
            if (dest.exists()) dest.delete()
            if (!tmp.renameTo(dest)) {
                tmp.copyTo(dest, overwrite = true)
                tmp.delete()
            }
            val voice = VoiceInfo(
                id = id,
                name = name.trim(),
                language = language.trim(),
                gender = "custom",
                transcript = transcript.trim(),
                filePath = dest.absolutePath,
                isStock = false,
                isAvailable = LanguageMap.isSupported(language)
            )
            registerCustomVoice(context, voice)
            return voice
        }
    }

    fun deleteCustomVoice(context: Context, voiceId: String): Boolean {
        synchronized(lock) {
            val current = loadCustomVoicesUnsafe(context).toMutableList()
            val target = current.firstOrNull { it.id == voiceId } ?: return false
            current.removeAll { it.id == voiceId }
            saveCustomVoicesUnsafe(context, current)
            val file = File(target.filePath)
            if (file.exists()) file.delete()
            if (VoicePreferences.getActiveVoiceId(context) == voiceId) {
                VoicePreferences.setActiveVoiceId(context, VoicePreferences.DEFAULT_VOICE_ID)
            } else {
                VoicePreferences.bumpVersion(context)
            }
            return true
        }
    }

    private fun loadCustomVoicesUnsafe(context: Context): List<VoiceInfo> {
        val file = metadataFile(context)
        if (!file.exists()) return emptyList()
        return try {
            VoiceRegistry.parseCustomVoicesJson(
                jsonText = file.readText(Charsets.UTF_8),
                supportedLanguages = LanguageMap.supportedCodes
            )
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun saveCustomVoicesUnsafe(context: Context, voices: List<VoiceInfo>) {
        val file = metadataFile(context)
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, "${file.name}.tmp")
        tmp.writeText(VoiceRegistry.serializeCustomVoicesJson(voices), Charsets.UTF_8)
        if (file.exists()) file.delete()
        if (!tmp.renameTo(file)) {
            tmp.copyTo(file, overwrite = true)
            tmp.delete()
        }
    }
}
