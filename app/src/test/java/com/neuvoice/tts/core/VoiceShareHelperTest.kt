package com.neuvoice.tts.core

import java.io.File
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class VoiceShareHelperTest {
    private lateinit var cacheDir: File
    private val mtvFile = File("custom_timmy_abc123.mtv")

    private fun voice(transcript: String) = VoiceInfo(
        id = "custom_timmy_abc123",
        name = "Timmy",
        language = "en-US",
        gender = "custom",
        transcript = transcript,
        filePath = mtvFile.path,
        isStock = false
    )

    @Before
    fun setUp() {
        cacheDir = Files.createTempDirectory("voice-share-test").toFile()
    }

    @After
    fun tearDown() {
        cacheDir.deleteRecursively()
    }

    @Test
    fun writesExactTranscriptAsUtf8() {
        val transcript = "  Hello, café! 你好 🎤\nSecond line.  "
        val result = VoiceShareHelper.writeTranscriptFile(cacheDir, mtvFile, voice(transcript))!!

        assertEquals(File(cacheDir, "shared_voices/custom_timmy_abc123_transcript.txt"), result)
        assertArrayEquals(transcript.toByteArray(Charsets.UTF_8), result.readBytes())
    }

    @Test
    fun overwritesPreviousSharedTranscript() {
        VoiceShareHelper.writeTranscriptFile(cacheDir, mtvFile, voice("A longer previous transcript"))
        val result = VoiceShareHelper.writeTranscriptFile(cacheDir, mtvFile, voice("New"))!!

        assertEquals("New", result.readText(Charsets.UTF_8))
    }

    @Test
    fun blankTranscriptDoesNotCreateSharedFile() {
        assertNull(VoiceShareHelper.writeTranscriptFile(cacheDir, mtvFile, voice("")))
        assertNull(VoiceShareHelper.writeTranscriptFile(cacheDir, mtvFile, voice(" \n\t")))
        assertFalse(File(cacheDir, "shared_voices").exists())
    }

    @Test
    fun shareTextIncludesVoiceNameLanguageAndTranscript() {
        val text = VoiceShareHelper.shareText(voice("I wish I was a superhero!"))

        assertTrue(text.contains("Timmy"))
        assertTrue(text.contains("en-US"))
        assertTrue(text.contains("I wish I was a superhero!"))
    }
}
