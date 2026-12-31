package com.neuvoice.tts.core

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class StockVoicesUpgradeTest {
    private fun assets(): File {
        val candidates = listOf(File("src/main/assets"), File("app/src/main/assets"))
        return candidates.first { it.isDirectory }
    }

    private fun voices(): List<VoiceInfo> =
        VoiceRegistry.parseStockVoicesJson(File(assets(), "voices/voices.json").readText(), "/voices")

    @Test
    fun bundlesTwentyCurrentVoicesWithNamesLanguagesAndFiles() {
        val expected = mapOf(
            "arthur" to "en", "nora" to "en",
            "jonas" to "de", "lena" to "de",
            "javier" to "es", "valeria" to "es",
            "camille" to "fr", "louis" to "fr", "elise" to "fr",
            "giulia" to "it", "luca" to "it",
            "haruka" to "ja", "ren" to "ja",
            "minji" to "ko", "junho" to "ko",
            "rafael" to "pt", "sofia" to "pt",
            "wei" to "zh", "lin" to "zh", "jun" to "zh"
        )
        val list = voices()
        assertEquals(20, list.size)
        assertEquals(expected, list.associate { it.id to it.language })
        val json = JSONObject(File(assets(), "voices/voices.json").readText())
        for (v in list) {
            assertEquals(v.id.replaceFirstChar { it.uppercase() }, v.name)
            assertTrue(v.id, v.gender == "male" || v.gender == "female")
            assertTrue(v.id, File(assets(), "voices/" + v.id + ".mtv").isFile)
            assertTrue(v.id, json.getJSONObject(v.id).getString("transcript").isNotBlank())
            assertFalse(json.getJSONObject(v.id).has("replaced_by"))
        }
        val files = File(assets(), "voices").listFiles()!!.filter { it.extension == "mtv" }
        assertEquals(expected.keys, files.map { it.nameWithoutExtension }.toSet())
        assertEquals("arthur", VoiceRegistry.DEFAULT_STOCK_VOICE_ID)
    }

    @Test
    fun replacedVoicesFallBackToRecommendedVoiceInSameLanguage() {
        val list = voices()
        val old = mapOf(
            "amelia" to "nora", "oscar" to "arthur", "lucia" to "valeria",
            "felix" to "jonas", "carmen" to "valeria", "diego" to "javier",
            "chloe" to "elise", "marco" to "luca", "kenji" to "ren",
            "beatriz" to "sofia", "mei" to "lin", "hao" to "jun"
        )
        assertEquals(old, VoiceRegistry.replacedStockVoices)
        for ((previous, replacement) in old) {
            assertEquals(replacement, VoiceRegistry.migrateVoiceId(previous))
            if (previous != "kenji") {
                assertEquals(replacement, VoiceRegistry.pickVoiceForRequest(list, previous)?.id)
                assertEquals(
                    replacement,
                    VoiceRegistry.pickVoiceForRequest(list, "lin", requestedVoiceName = previous)?.id
                )
            }
        }
        assertEquals("arthur", VoiceRegistry.pickVoiceForRequest(list, "kenji")?.id)
    }

    @Test
    fun preservesCustomAndCurrentPreferencesAndHandlesUnknownVoice() {
        val custom = VoiceInfo(
            id = "custom_narrator_123456",
            name = "Amelia",
            language = "en",
            gender = "custom",
            transcript = "Custom transcript.",
            filePath = "/files/custom_voices/custom_narrator_123456.mtv",
            isStock = false
        )
        val list = voices() + custom
        assertEquals(custom.id, VoiceRegistry.migrateVoiceId(custom.id))
        assertEquals(custom, VoiceRegistry.pickVoiceForRequest(list, custom.id))
        assertEquals(custom, VoiceRegistry.pickVoiceForRequest(list, "arthur", requestedVoiceName = "Amelia"))
        assertEquals("javier", VoiceRegistry.migrateVoiceId("javier"))
        assertEquals("arthur", VoiceRegistry.migrateVoiceId(null))
        assertEquals("arthur", VoiceRegistry.migrateVoiceId("unknown"))
        assertEquals("arthur", VoiceRegistry.pickVoiceForRequest(list, "unknown")?.id)
        assertNull(VoiceRegistry.pickVoiceForRequest(emptyList(), "amelia"))
    }
}
