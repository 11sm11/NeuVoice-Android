package com.neuvoice.tts.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceRegistryTest {
    private val sampleStockJson = """
        {
          "amelia": {"language": "en", "transcript": "Sample English transcript."},
          "oscar":  {"language": "en", "transcript": "Another English transcript."},
          "camille":{"language": "fr", "transcript": "Exemple de transcription."},
          "haruka": {"language": "ja", "transcript": "この共鳴では"},
          "wei":    {"language": "zh", "transcript": "原子如此微小", "gender": "male"}
        }
    """.trimIndent()

    @Test
    fun parsesStockVoicesWithGenderTableAndMarksJapaneseUnavailable() {
        val voices = VoiceRegistry.parseStockVoicesJson(sampleStockJson, "/data/voices")
        assertEquals(5, voices.size)

        val amelia = voices.first { it.id == "amelia" }
        assertEquals("female", amelia.gender)
        assertEquals("en", amelia.language)
        assertTrue(amelia.isStock)
        assertTrue(amelia.isAvailable)
        assertTrue(amelia.filePath.endsWith("amelia.mtv"))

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
        val explicit = VoiceRegistry.pickVoiceForRequest(voices, activeVoiceId = "amelia", requestedVoiceName = "oscar", requestedLanguage = "en")
        assertEquals("oscar", explicit?.id)

        // Matching language keeps active voice (en-GB matches base "en").
        val activeGb = VoiceRegistry.pickVoiceForRequest(voices, activeVoiceId = "amelia", requestedLanguage = "en-GB")
        assertEquals("amelia", activeGb?.id)

        // No voice name means "use the active voice", even if its language differs.
        val french = VoiceRegistry.pickVoiceForRequest(voices, activeVoiceId = "amelia", requestedLanguage = "fr")
        assertEquals("amelia", french?.id)

        // Unavailable language falls back to active voice.
        val fallback = VoiceRegistry.pickVoiceForRequest(voices, activeVoiceId = "amelia", requestedLanguage = "ja")
        assertNotNull(fallback)
        assertEquals("amelia", fallback?.id)
    }
@Test
    fun dynamicDefaultVoiceNameResolvesToActiveVoiceAndFollowsChanges() {
        val voices = VoiceRegistry.parseStockVoicesJson(sampleStockJson, "/voices")
        assertEquals("neuvoice-default-en", VoiceRegistry.dynamicDefaultVoiceName("en"))
        assertEquals("neuvoice-default-en-GB", VoiceRegistry.dynamicDefaultVoiceName("en-GB"))
        assertTrue(VoiceRegistry.isDynamicDefaultVoiceName("neuvoice-default"))
        assertTrue(VoiceRegistry.isDynamicDefaultVoiceName("NEUVOICE-DEFAULT-EN"))
        assertFalse(VoiceRegistry.isDynamicDefaultVoiceName("oscar"))
        assertFalse(VoiceRegistry.isDynamicDefaultVoiceName(null))

        val first = VoiceRegistry.pickVoiceForRequest(voices, activeVoiceId = "amelia", requestedVoiceName = "neuvoice-default-en", requestedLanguage = "en")
        assertEquals("amelia", first?.id)

        // Switching the active voice takes effect on the next request with the same cached default name.
        val switched = VoiceRegistry.pickVoiceForRequest(voices, activeVoiceId = "oscar", requestedVoiceName = "neuvoice-default-en", requestedLanguage = "en")
        assertEquals("oscar", switched?.id)

        val bare = VoiceRegistry.pickVoiceForRequest(voices, activeVoiceId = "oscar", requestedVoiceName = "neuvoice-default", requestedLanguage = "en")
        assertEquals("oscar", bare?.id)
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
        assertEquals("oscar", VoiceRegistry.pickVoiceForRequest(voices, activeVoiceId = "oscar", requestedVoiceName = "  ", requestedLanguage = "fr")?.id)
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
        assertEquals("oscar", VoiceRegistry.pickVoiceForRequest(voices, activeVoiceId = "camille", requestedVoiceName = "oscar", requestedLanguage = "en")?.id)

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
        assertEquals("custom_narrator_123456", VoiceRegistry.pickVoiceForRequest(voices + custom, activeVoiceId = "amelia", requestedVoiceName = "custom_narrator_123456", requestedLanguage = "fr")?.id)
    }
}
