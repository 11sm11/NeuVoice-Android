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

        // Different language selects stock voice in that language.
        val french = VoiceRegistry.pickVoiceForRequest(voices, activeVoiceId = "amelia", requestedLanguage = "fr")
        assertEquals("camille", french?.id)

        // Unavailable language falls back to active voice.
        val fallback = VoiceRegistry.pickVoiceForRequest(voices, activeVoiceId = "amelia", requestedLanguage = "ja")
        assertNotNull(fallback)
        assertEquals("amelia", fallback?.id)
    }
}
