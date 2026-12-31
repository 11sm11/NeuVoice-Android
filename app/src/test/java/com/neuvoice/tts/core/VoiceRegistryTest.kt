package com.neuvoice.tts.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceRegistryTest {
    private val sampleStockJson = """
        {
          "nora": {"language": "en", "transcript": "Sample English transcript."},
          "arthur":  {"language": "en", "transcript": "Another English transcript."},
          "camille":{"language": "fr", "transcript": "Exemple de transcription."},
          "haruka": {"language": "ja", "transcript": "この共鳴では"},
          "wei":    {"language": "zh", "transcript": "原子如此微小", "gender": "male"}
        }
    """.trimIndent()

    @Test
    fun parsesStockVoicesWithGenderTableAndMarksJapaneseUnavailable() {
        val voices = VoiceRegistry.parseStockVoicesJson(sampleStockJson, "/data/voices")
        assertEquals(5, voices.size)

        val nora = voices.first { it.id == "nora" }
        assertEquals("female", nora.gender)
        assertEquals("en", nora.language)
        assertTrue(nora.isStock)
        assertTrue(nora.isAvailable)
        assertTrue(nora.filePath.endsWith("nora.mtv"))

        val haruka = voices.first { it.id == "haruka" }
        assertEquals("female", haruka.gender)
        assertFalse(haruka.isAvailable)

        val wei = voices.first { it.id == "wei" }
        assertEquals("male", wei.gender)
        assertTrue(wei.isAvailable)
    }

    @Test
    fun customVoicesSerializeAndParseRoundTrip() {
        val custom = listOf(
            VoiceInfo(
                id = "custom_narrator_123456",
                name = "Narrator",
                language = "en-GB",
                gender = "custom",
                transcript = "Every word spoken in the clip.",
                filePath = "/files/custom_voices/custom_narrator_123456.mtv",
                isStock = false,
                isAvailable = true
            )
        )
        val json = VoiceRegistry.serializeCustomVoicesJson(custom)
        val parsed = VoiceRegistry.parseCustomVoicesJson(json)
        assertEquals(custom, parsed)
    }

    @Test
    fun pickVoicePrefersRequestedNameThenLanguageMatchThenFallback() {
        val voices = VoiceRegistry.parseStockVoicesJson(sampleStockJson, "/voices")

        // Explicit voice name wins.
        val explicit = VoiceRegistry.pickVoiceForRequest(voices, activeVoiceId = "nora", requestedVoiceName = "arthur", requestedLanguage = "en")
        assertEquals("arthur", explicit?.id)

        // Matching language keeps active voice (en-GB matches base "en").
        val activeGb = VoiceRegistry.pickVoiceForRequest(voices, activeVoiceId = "nora", requestedLanguage = "en-GB")
        assertEquals("nora", activeGb?.id)

        // No voice name means "use the active voice", even if its language differs.
        val french = VoiceRegistry.pickVoiceForRequest(voices, activeVoiceId = "nora", requestedLanguage = "fr")
        assertEquals("nora", french?.id)

        // Unavailable language falls back to active voice.
        val fallback = VoiceRegistry.pickVoiceForRequest(voices, activeVoiceId = "nora", requestedLanguage = "ja")
        assertNotNull(fallback)
        assertEquals("nora", fallback?.id)
    }
@Test
    fun dynamicDefaultVoiceNameResolvesToActiveVoiceAndFollowsChanges() {
        val voices = VoiceRegistry.parseStockVoicesJson(sampleStockJson, "/voices")
        assertEquals("neuvoice-default-en", VoiceRegistry.dynamicDefaultVoiceName("en"))
        assertEquals("neuvoice-default-en-GB", VoiceRegistry.dynamicDefaultVoiceName("en-GB"))
        assertTrue(VoiceRegistry.isDynamicDefaultVoiceName("neuvoice-default"))
        assertTrue(VoiceRegistry.isDynamicDefaultVoiceName("NEUVOICE-DEFAULT-EN"))
        assertFalse(VoiceRegistry.isDynamicDefaultVoiceName("arthur"))
        assertFalse(VoiceRegistry.isDynamicDefaultVoiceName(null))

        val first = VoiceRegistry.pickVoiceForRequest(voices, activeVoiceId = "nora", requestedVoiceName = "neuvoice-default-en", requestedLanguage = "en")
        assertEquals("nora", first?.id)

        // Switching the active voice takes effect on the next request with the same cached default name.
        val switched = VoiceRegistry.pickVoiceForRequest(voices, activeVoiceId = "arthur", requestedVoiceName = "neuvoice-default-en", requestedLanguage = "en")
        assertEquals("arthur", switched?.id)

        val bare = VoiceRegistry.pickVoiceForRequest(voices, activeVoiceId = "arthur", requestedVoiceName = "neuvoice-default", requestedLanguage = "en")
        assertEquals("arthur", bare?.id)
    }

    @Test
    fun dynamicDefaultVoiceHonorsActiveVoiceAcrossLanguages() {
        val voices = VoiceRegistry.parseStockVoicesJson(sampleStockJson, "/voices")
        // Active French stock voice requested through the English default voice.
        val frenchActive = VoiceRegistry.pickVoiceForRequest(voices, activeVoiceId = "camille", requestedVoiceName = "neuvoice-default-en", requestedLanguage = "en")
        assertEquals("camille", frenchActive?.id)

        // Active custom voice in another language.
        val custom = VoiceInfo(
            id = "custom_narrator_123456",
            name = "Narrator",
            language = "de",
            gender = "custom",
            transcript = "Every word spoken in the clip.",
            filePath = "/files/custom_voices/custom_narrator_123456.mtv",
            isStock = false,
            isAvailable = true
        )
        val withCustom = voices + custom
        val customActive = VoiceRegistry.pickVoiceForRequest(withCustom, activeVoiceId = "custom_narrator_123456", requestedVoiceName = "neuvoice-default-en", requestedLanguage = "en")
        assertEquals("custom_narrator_123456", customActive?.id)
    }

    @Test
    fun nullOrBlankVoiceNameResolvesToActiveVoice() {
        val voices = VoiceRegistry.parseStockVoicesJson(sampleStockJson, "/voices")
        assertEquals("camille", VoiceRegistry.pickVoiceForRequest(voices, activeVoiceId = "camille", requestedVoiceName = null, requestedLanguage = "en")?.id)
        assertEquals("arthur", VoiceRegistry.pickVoiceForRequest(voices, activeVoiceId = "arthur", requestedVoiceName = "  ", requestedLanguage = "fr")?.id)
    }

    @Test
    fun missingActiveVoiceFallsBackToLanguageThenFirstAvailable() {
        val voices = VoiceRegistry.parseStockVoicesJson(sampleStockJson, "/voices")
        assertEquals("camille", VoiceRegistry.pickVoiceForRequest(voices, activeVoiceId = "deleted_custom", requestedVoiceName = "neuvoice-default-fr", requestedLanguage = "fr")?.id)
        assertNotNull(VoiceRegistry.pickVoiceForRequest(voices, activeVoiceId = null, requestedVoiceName = null, requestedLanguage = "ja"))
    }

    @Test
    fun explicitVoiceNameStillOverridesActiveVoice() {
        val voices = VoiceRegistry.parseStockVoicesJson(sampleStockJson, "/voices")
        assertEquals("arthur", VoiceRegistry.pickVoiceForRequest(voices, activeVoiceId = "camille", requestedVoiceName = "arthur", requestedLanguage = "en")?.id)

        val custom = VoiceInfo(
            id = "custom_narrator_123456",
            name = "Narrator",
            language = "en",
            gender = "custom",
            transcript = "Every word spoken in the clip.",
            filePath = "/files/custom_voices/custom_narrator_123456.mtv",
            isStock = false,
            isAvailable = true
        )
        assertEquals("custom_narrator_123456", VoiceRegistry.pickVoiceForRequest(voices + custom, activeVoiceId = "nora", requestedVoiceName = "custom_narrator_123456", requestedLanguage = "fr")?.id)
    }
}
