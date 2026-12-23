package com.neuvoice.tts.core

import java.util.Locale

object LanguageMap {
    const val LANG_AVAILABLE = 0
    const val LANG_COUNTRY_AVAILABLE = 1
    const val LANG_COUNTRY_VAR_AVAILABLE = 2
    const val LANG_NOT_SUPPORTED = -2

    data class LanguageSpec(
        val neuTtsCode: String,
        val iso3: String,
        val countryIso3: String,
        val displayName: String,
        val sampleText: String,
        val isCjk: Boolean = false
    )

    val supportedSpecs: List<LanguageSpec> = listOf(
        LanguageSpec(
            neuTtsCode = "en",
            iso3 = "eng",
            countryIso3 = "USA",
            displayName = "English (US)",
            sampleText = "Hello! This is NeuVoice speaking directly on your device."
        ),
        LanguageSpec(
            neuTtsCode = "en-GB",
            iso3 = "eng",
            countryIso3 = "GBR",
            displayName = "English (UK)",
            sampleText = "Hello! This is NeuVoice reading aloud on your device."
        ),
        LanguageSpec(
            neuTtsCode = "fr",
            iso3 = "fra",
            countryIso3 = "FRA",
            displayName = "French",
            sampleText = "Bonjour ! Voici NeuVoice, une synthèse vocale locale."
        ),
        LanguageSpec(
            neuTtsCode = "de",
            iso3 = "deu",
            countryIso3 = "DEU",
            displayName = "German",
            sampleText = "Hallo! Dies ist NeuVoice, die Sprachausgabe auf Ihrem Gerät."
        ),
        LanguageSpec(
            neuTtsCode = "es",
            iso3 = "spa",
            countryIso3 = "ESP",
            displayName = "Spanish",
            sampleText = "¡Hola! Esta es NeuVoice hablando directamente en tu dispositivo."
        ),
        LanguageSpec(
            neuTtsCode = "pt",
            iso3 = "por",
            countryIso3 = "BRA",
            displayName = "Portuguese",
            sampleText = "Olá! Esta é a NeuVoice falando diretamente no seu dispositivo."
        ),
        LanguageSpec(
            neuTtsCode = "it",
            iso3 = "ita",
            countryIso3 = "ITA",
            displayName = "Italian",
            sampleText = "Ciao! Questa è NeuVoice che parla direttamente sul tuo dispositivo."
        ),
        LanguageSpec(
            neuTtsCode = "ko",
            iso3 = "kor",
            countryIso3 = "KOR",
            displayName = "Korean",
            sampleText = "안녕하세요! 기기에서 직접 실행되는 음성 합성 엔진입니다.",
            isCjk = true
        ),
        LanguageSpec(
            neuTtsCode = "zh",
            iso3 = "zho",
            countryIso3 = "CHN",
            displayName = "Chinese",
            sampleText = "你好！这是在你的设备上本地运行的 NeuVoice 语音合成。",
            isCjk = true
        )
    )

    val supportedCodes: Set<String> = supportedSpecs.map { it.neuTtsCode }.toSet()

    val availableVoiceStrings: List<String> = supportedSpecs.map { "${it.iso3}-${it.countryIso3}" }

    val specByCode: Map<String, LanguageSpec> = supportedSpecs.associateBy { it.neuTtsCode }

    private val isoAliases: Map<String, String> = mapOf(
        "en" to "en",
        "eng" to "en",
        "fr" to "fr",
        "fra" to "fr",
        "fre" to "fr",
        "de" to "de",
        "deu" to "de",
        "ger" to "de",
        "es" to "es",
        "spa" to "es",
        "pt" to "pt",
        "por" to "pt",
        "it" to "it",
        "ita" to "it",
        "ko" to "ko",
        "kor" to "ko",
        "zh" to "zh",
        "zho" to "zh",
        "chi" to "zh",
        "cmn" to "zh"
    )

    private val gbCountries: Set<String> = setOf("GB", "GBR", "UK")

    /**
     * Resolves an Android TTS language (ISO-3 or ISO-2, optionally with country/tag like "en-GB")
     * to the NeuTTS language code, or null if unsupported in this build.
     */
    fun resolveNeuTtsLanguage(lang: String?, country: String? = null, variant: String? = null): String? {
        if (lang.isNullOrBlank()) return null
        val normalized = lang.trim().replace('_', '-')
        val parts = normalized.split('-').filter { it.isNotEmpty() }
        val langPart = parts.firstOrNull()?.lowercase(Locale.ROOT) ?: return null
        val base = isoAliases[langPart] ?: return null

        val countryPart = when {
            !country.isNullOrBlank() -> country.trim().uppercase(Locale.ROOT)
            parts.size >= 2 -> parts[1].uppercase(Locale.ROOT)
            else -> ""
        }

        if (base == "en" && countryPart in gbCountries) {
            return "en-GB"
        }
        return base
    }

    /**
     * Returns TextToSpeech.LANG_* availability code for the requested locale.
     */
    fun checkAvailability(lang: String?, country: String? = null, variant: String? = null): Int {
        val resolved = resolveNeuTtsLanguage(lang, country, variant) ?: return LANG_NOT_SUPPORTED
        val spec = specByCode[resolved] ?: return LANG_NOT_SUPPORTED
        if (country.isNullOrBlank()) return LANG_AVAILABLE
        val upperCountry = country.trim().uppercase(Locale.ROOT)
        val matchesCountry = when (resolved) {
            "en-GB" -> upperCountry in gbCountries
            "en" -> upperCountry == "USA" || upperCountry == "US"
            else -> upperCountry == spec.countryIso3 || upperCountry == countryIso2For(resolved)
        }
        return if (matchesCountry) {
            if (!variant.isNullOrBlank()) LANG_COUNTRY_VAR_AVAILABLE else LANG_COUNTRY_AVAILABLE
        } else {
            LANG_AVAILABLE
        }
    }

    private fun countryIso2For(code: String): String = when (code) {
        "en" -> "US"
        "en-GB" -> "GB"
        "fr" -> "FR"
        "de" -> "DE"
        "es" -> "ES"
        "pt" -> "BR"
        "it" -> "IT"
        "ko" -> "KR"
        "zh" -> "CN"
        else -> ""
    }

    fun toIso3Triplet(neuTtsLang: String): Triple<String, String, String>? {
        val resolved = resolveNeuTtsLanguage(neuTtsLang) ?: return null
        val spec = specByCode[resolved] ?: return null
        return Triple(spec.iso3, spec.countryIso3, "")
    }

    fun baseLanguage(lang: String?): String {
        if (lang.isNullOrBlank()) return ""
        val resolved = resolveNeuTtsLanguage(lang)
        if (resolved != null) {
            return if (resolved == "en-GB") "en" else resolved
        }
        return lang.trim().replace('_', '-').substringBefore('-').lowercase(Locale.ROOT)
    }

    fun displayName(code: String): String {
        val resolved = resolveNeuTtsLanguage(code)
        if (resolved != null) {
            return specByCode[resolved]?.displayName ?: code
        }
        return when (code.lowercase(Locale.ROOT)) {
            "ja", "jpn" -> "Japanese"
            else -> code.uppercase(Locale.ROOT)
        }
    }

    fun sampleText(code: String): String {
        val resolved = resolveNeuTtsLanguage(code) ?: return specByCode["en"]!!.sampleText
        return specByCode[resolved]?.sampleText ?: specByCode["en"]!!.sampleText
    }

    fun isSupported(code: String?): Boolean = resolveNeuTtsLanguage(code) != null

    fun isCjkLanguage(code: String?): Boolean {
        val resolved = resolveNeuTtsLanguage(code) ?: return code == "ja"
        return specByCode[resolved]?.isCjk == true
    }

    fun localeTagFor(code: String): String = when (code) {
        "en" -> "en-US"
        "en-GB" -> "en-GB"
        "fr" -> "fr-FR"
        "de" -> "de-DE"
        "es" -> "es-ES"
        "pt" -> "pt-BR"
        "it" -> "it-IT"
        "ko" -> "ko-KR"
        "zh" -> "zh-CN"
        else -> code
    }
}
