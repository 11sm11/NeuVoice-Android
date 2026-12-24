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
    /**
     * Genders for the 22 bundled stock voices from VOICES.md.
     */
    val stockGenders: Map<String, String> = mapOf(
        "amelia" to "female",
        "oscar" to "male",
        "jonas" to "male",
        "lucia" to "female",
        "camille" to "female",
        "wei" to "male",
        "lena" to "female",
        "felix" to "male",
        "carmen" to "female",
        "diego" to "male",
        "chloe" to "female",
        "louis" to "male",
        "giulia" to "female",
        "marco" to "male",
        "haruka" to "female",
        "kenji" to "male",
        "minji" to "female",
        "junho" to "male",
        "rafael" to "male",
        "beatriz" to "female",
        "mei" to "female",
        "hao" to "male"
    )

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
        }

        val active = activeVoiceId?.let { id ->
            available.firstOrNull { it.id == id }
        }

        if (followsActive) {
            if (active != null) return active
            if (!requestedLanguage.isNullOrBlank()) {
                languageMatch(available, requestedLanguage)?.let { return it }
            }
            return available.first()
        }

        if (requestedLanguage.isNullOrBlank()) {
            return active ?: available.first()
        }

        val targetBase = LanguageMap.baseLanguage(requestedLanguage)
        if (active != null && LanguageMap.baseLanguage(active.language) == targetBase) {
            return active
        }

        return languageMatch(available, requestedLanguage) ?: active ?: available.first()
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
