package com.neuvoice.tts.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LanguageMapTest {
    @Test
    fun resolvesIso3CodesAndCountries() {
        assertEquals("en", LanguageMap.resolveNeuTtsLanguage("eng", "USA", ""))
        assertEquals("en-GB", LanguageMap.resolveNeuTtsLanguage("eng", "GBR", ""))
        assertEquals("fr", LanguageMap.resolveNeuTtsLanguage("fra", "FRA", ""))
        assertEquals("de", LanguageMap.resolveNeuTtsLanguage("deu", "DEU", ""))
        assertEquals("de", LanguageMap.resolveNeuTtsLanguage("ger", "DEU", ""))
        assertEquals("es", LanguageMap.resolveNeuTtsLanguage("spa", "ESP", ""))
        assertEquals("pt", LanguageMap.resolveNeuTtsLanguage("por", "BRA", ""))
        assertEquals("it", LanguageMap.resolveNeuTtsLanguage("ita", "ITA", ""))
        assertEquals("ko", LanguageMap.resolveNeuTtsLanguage("kor", "KOR", ""))
        assertEquals("zh", LanguageMap.resolveNeuTtsLanguage("zho", "CHN", ""))
        assertEquals("zh", LanguageMap.resolveNeuTtsLanguage("cmn", "CHN", ""))
    }

    @Test
    fun resolvesIso2Inputs() {
        assertEquals("en", LanguageMap.resolveNeuTtsLanguage("en"))
        assertEquals("en-GB", LanguageMap.resolveNeuTtsLanguage("en-GB"))
        assertEquals("en-GB", LanguageMap.resolveNeuTtsLanguage("en_gb"))
        assertEquals("en-GB", LanguageMap.resolveNeuTtsLanguage("en", "GB"))
        assertEquals("fr", LanguageMap.resolveNeuTtsLanguage("fr"))
        assertEquals("zh", LanguageMap.resolveNeuTtsLanguage("zh-CN"))
    }

    @Test
    fun unsupportedLocalesReturnNullAndNotSupported() {
        assertNull(LanguageMap.resolveNeuTtsLanguage("ja"))
        assertNull(LanguageMap.resolveNeuTtsLanguage("jpn", "JPN"))
        assertNull(LanguageMap.resolveNeuTtsLanguage("ru"))
        assertNull(LanguageMap.resolveNeuTtsLanguage(""))
        assertEquals(LanguageMap.LANG_NOT_SUPPORTED, LanguageMap.checkAvailability("jpn", "JPN"))
        assertEquals(LanguageMap.LANG_NOT_SUPPORTED, LanguageMap.checkAvailability("xyz"))
        assertFalse(LanguageMap.isSupported("ja"))
    }

    @Test
    fun availabilityReflectsCountryAndVariant() {
        assertEquals(LanguageMap.LANG_AVAILABLE, LanguageMap.checkAvailability("eng"))
        assertEquals(LanguageMap.LANG_COUNTRY_AVAILABLE, LanguageMap.checkAvailability("eng", "USA"))
        assertEquals(LanguageMap.LANG_COUNTRY_AVAILABLE, LanguageMap.checkAvailability("eng", "GBR"))
        assertEquals(LanguageMap.LANG_COUNTRY_VAR_AVAILABLE, LanguageMap.checkAvailability("fra", "FRA", "paris"))
        assertEquals(LanguageMap.LANG_AVAILABLE, LanguageMap.checkAvailability("fra", "CAN"))
    }

    @Test
    fun tripletsAndAvailableVoicesContainExpectedEntries() {
        assertEquals(Triple("eng", "GBR", ""), LanguageMap.toIso3Triplet("en-GB"))
        assertEquals(Triple("zho", "CHN", ""), LanguageMap.toIso3Triplet("cmn"))
        assertTrue(LanguageMap.availableVoiceStrings.contains("eng-USA"))
        assertTrue(LanguageMap.availableVoiceStrings.contains("eng-GBR"))
        assertTrue(LanguageMap.availableVoiceStrings.contains("zho-CHN"))
        assertFalse(LanguageMap.availableVoiceStrings.contains("jpn-JPN"))
    }
}
