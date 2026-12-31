package com.neuvoice.tts.core

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale

data class VoiceInfo(
    val id: String,
    val name: String,
    val language: String,
    val gender: String,
    val transcript: String,
    val filePath: String,
    val isStock: Boolean,
    val isAvailable: Boolean = true
)

object VoiceRegistry {
    const val DEFAULT_STOCK_VOICE_ID = "arthur"

    /**
     * Genders for the 20 bundled stock voices from VOICES.md.
     */
    val stockGenders: Map<String, String> = mapOf(
        "arthur" to "male",
        "nora" to "female",
        "jonas" to "male",
        "lena" to "female",
        "javier" to "male",
        "valeria" to "female",
        "camille" to "female",
        "louis" to "male",
        "elise" to "female",
        "giulia" to "female",
        "luca" to "male",
        "haruka" to "female",
        "ren" to "male",
        "minji" to "female",
        "junho" to "male",
        "rafael" to "male",
        "sofia" to "female",
        "wei" to "male",
        "lin" to "female",
        "jun" to "male",
    )

    /** Stock voices removed in NeuTTS 2.1.0 and their recommended replacements. */
    val replacedStockVoices: Map<String, String> = mapOf(
        "amelia" to "nora",
        "oscar" to "arthur",
        "lucia" to "valeria",
        "felix" to "jonas",
        "carmen" to "valeria",
        "diego" to "javier",
        "chloe" to "elise",
        "marco" to "luca",
        "kenji" to "ren",
        "beatriz" to "sofia",
        "mei" to "lin",
        "hao" to "jun",
    )

    /** Maps a saved preference to a current stock voice, preserving custom voices. */
    fun migrateVoiceId(id: String?): String {
        if (id == null) return DEFAULT_STOCK_VOICE_ID
        replacedStockVoices[id]?.let { return it }
        if (id in stockGenders || id.startsWith("custom_")) return id
        return DEFAULT_STOCK_VOICE_ID
    }

    /** Resolves a replaced stock voice or an Android TTS name for one. */
    fun findReplacement(voices: List<VoiceInfo>, name: String?): VoiceInfo? {
        if (name == null) return null
        val n = name.trim().lowercase(Locale.ROOT)
        val replacement = replacedStockVoices[n]
            ?: replacedStockVoices[n.removePrefix("neuvoice-")]
            ?: return null
        return voices.firstOrNull { it.isStock && it.isAvailable && it.id == replacement }
    }

    fun parseStockVoicesJson(
        jsonText: String,
        voicesDir: String,
        supportedLanguages: Set<String> = LanguageMap.supportedCodes
    ): List<VoiceInfo> {
        val root = JSONObject(jsonText)
        val keys = root.keys().asSequence().toList()
        val result = mutableListOf<VoiceInfo>()
        for (id in keys) {
            val obj = root.getJSONObject(id)
            val language = obj.getString("language").trim()
            val transcript = obj.getString("transcript")
            val gender = obj.optString("gender", "")
                .ifBlank { stockGenders[id.lowercase(Locale.ROOT)] ?: "unknown" }
            val displayName = id.replaceFirstChar {
                if (it.isLowerCase()) it.titlecase(Locale.ROOT) else it.toString()
            }
            val filePath = if (voicesDir.isEmpty()) "$id.mtv" else File(voicesDir, "$id.mtv").path
            val available = isLanguageAvailableForVoice(language, supportedLanguages)
            result.add(
                VoiceInfo(
                    id = id,
                    name = displayName,
                    language = language,
                    gender = gender,
                    transcript = transcript,
                    filePath = filePath,
                    isStock = true,
                    isAvailable = available
                )
            )
        }
        return result.sortedWith(
            compareByDescending<VoiceInfo> { it.isAvailable }
                .thenBy { it.language }
                .thenBy { it.name.lowercase(Locale.ROOT) }
        )
    }

    fun parseCustomVoicesJson(
        jsonText: String,
        supportedLanguages: Set<String> = LanguageMap.supportedCodes
    ): List<VoiceInfo> {
        val trimmed = jsonText.trim()
        if (trimmed.isEmpty()) return emptyList()
        val array = JSONArray(trimmed)
        val out = mutableListOf<VoiceInfo>()
        for (i in 0 until array.length()) {
            val obj = array.getJSONObject(i)
            val id = obj.getString("id")
            val name = obj.optString("name", id)
            val language = obj.getString("language").trim()
            val gender = obj.optString("gender", "custom")
            val transcript = obj.getString("transcript")
            val filePath = obj.getString("filePath")
            out.add(
                VoiceInfo(
                    id = id,
                    name = name,
                    language = language,
                    gender = gender,
                    transcript = transcript,
                    filePath = filePath,
                    isStock = false,
                    isAvailable = isLanguageAvailableForVoice(language, supportedLanguages)
                )
            )
        }
        return out
    }

    fun serializeCustomVoicesJson(voices: List<VoiceInfo>): String {
        val array = JSONArray()
        for (v in voices) {
            val obj = JSONObject()
                .put("id", v.id)
                .put("name", v.name)
                .put("language", v.language)
                .put("gender", v.gender)
                .put("transcript", v.transcript)
                .put("filePath", v.filePath)
            array.put(obj)
        }
        return array.toString(2)
    }

    /** Prefix of the virtual, per-language "default" voice names exposed to Android TTS. */
    const val DYNAMIC_DEFAULT_PREFIX = "neuvoice-default"

    /** Virtual default voice name for a resolved NeuTTS language, e.g. "neuvoice-default-en". */
    fun dynamicDefaultVoiceName(resolvedLanguage: String): String =
        "$DYNAMIC_DEFAULT_PREFIX-$resolvedLanguage"

    /**
     * True for "neuvoice-default" or "neuvoice-default-<lang>". Android's TextToSpeech caches the
     * engine's default voice name, so these virtual names always mean "the voice active in NeuVoice".
     */
    fun isDynamicDefaultVoiceName(voiceName: String?): Boolean {
        if (voiceName.isNullOrBlank()) return false
        val n = voiceName.trim().lowercase(Locale.ROOT)
        return n == DYNAMIC_DEFAULT_PREFIX || n.startsWith("$DYNAMIC_DEFAULT_PREFIX-")
    }

    /**
     * Picks the best voice for a TTS synthesis request.
     * Priority:
     * 1. Explicit requested voice name (if available)
     * 2. If no voice name, or a virtual dynamic default name ("neuvoice-default[-<lang>]"):
     *    active voice whenever available (even if its language differs from the requested language),
     *    else first available voice matching the requested language, else first available voice
     * 3. Unknown explicit name: previous fallback (active if language matches, language match,
     *    active, first available)
     */
    fun pickVoiceForRequest(
        voices: List<VoiceInfo>,
        activeVoiceId: String?,
        requestedVoiceName: String? = null,
        requestedLanguage: String? = null
    ): VoiceInfo? {
        val available = voices.filter { it.isAvailable }
        if (available.isEmpty()) return null

        val followsActive = requestedVoiceName.isNullOrBlank() || isDynamicDefaultVoiceName(requestedVoiceName)

        if (!followsActive) {
            val req = requestedVoiceName!!.trim()
            val match = available.firstOrNull {
                it.id.equals(req, ignoreCase = true) ||
                    it.name.equals(req, ignoreCase = true) ||
                    "neuvoice-${it.id}".equals(req, ignoreCase = true)
            }
            if (match != null) return match
            findReplacement(available, req)?.let { return it }
        }

        val active = activeVoiceId?.let { id ->
            available.firstOrNull { it.id == id } ?: findReplacement(available, id)
        }
        val fallback = available.firstOrNull { it.isStock && it.id == DEFAULT_STOCK_VOICE_ID }
            ?: available.first()

        if (followsActive) {
            if (active != null) return active
            if (!requestedLanguage.isNullOrBlank()) {
                languageMatch(available, requestedLanguage)?.let { return it }
            }
            return fallback
        }

        if (requestedLanguage.isNullOrBlank()) {
            return active ?: fallback
        }

        val targetBase = LanguageMap.baseLanguage(requestedLanguage)
        if (active != null && LanguageMap.baseLanguage(active.language) == targetBase) {
            return active
        }

        return languageMatch(available, requestedLanguage) ?: active ?: fallback
    }

    private fun languageMatch(available: List<VoiceInfo>, requestedLanguage: String): VoiceInfo? {
        val targetBase = LanguageMap.baseLanguage(requestedLanguage)
        return available.firstOrNull {
            it.isStock && LanguageMap.baseLanguage(it.language) == targetBase
        } ?: available.firstOrNull {
            LanguageMap.baseLanguage(it.language) == targetBase
        }
    }

    private fun isLanguageAvailableForVoice(language: String, supportedLanguages: Set<String>): Boolean {
        if (language in supportedLanguages) return true
        val base = LanguageMap.baseLanguage(language)
        return supportedLanguages.any { LanguageMap.baseLanguage(it) == base }
    }
}
