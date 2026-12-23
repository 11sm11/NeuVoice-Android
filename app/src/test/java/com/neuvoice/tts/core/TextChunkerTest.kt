package com.neuvoice.tts.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TextChunkerTest {
    @Test
    fun emptyAndBlankReturnEmptyList() {
        assertEquals(emptyList<String>(), TextChunker.chunk(""))
        assertEquals(emptyList<String>(), TextChunker.chunk("   \n\t  "))
    }

    @Test
    fun shortTextReturnsSingleChunk() {
        val text = "Hello world. This is short."
        val chunks = TextChunker.chunk(text, "en")
        assertEquals(listOf(text), chunks)
    }

    @Test
    fun multiSentenceRespectsMaxLength() {
        val sentence = "This is a clear test sentence with several words inside it."
        val longText = List(8) { sentence }.joinToString(" ")
        val chunks = TextChunker.chunk(longText, "en", maxLatinChars = 150)
        assertTrue(chunks.size >= 4)
        chunks.forEach { chunk ->
            assertTrue("Chunk too long: ${chunk.length}", chunk.length <= 150)
            assertTrue(chunk.endsWith("."))
        }
    }

    @Test
    fun preservesParagraphBreaks() {
        val text = "First paragraph here.\n\nSecond paragraph here."
        val chunks = TextChunker.chunk(text, "en")
        assertEquals(listOf("First paragraph here.", "Second paragraph here."), chunks)
    }

    @Test
    fun longSentenceWithoutPunctuationSplitsOnWords() {
        val words = List(60) { "word$it" }.joinToString(" ")
        val chunks = TextChunker.chunk(words, "en", maxLatinChars = 80)
        assertTrue(chunks.size >= 4)
        chunks.forEach { chunk ->
            assertTrue("Chunk exceeded max: ${chunk.length}", chunk.length <= 80)
        }
        assertEquals(words, chunks.joinToString(" "))
    }

    @Test
    fun hugeSingleTokenHardSplits() {
        val token = "a".repeat(250)
        val chunks = TextChunker.chunk(token, "en", maxLatinChars = 80)
        assertEquals(4, chunks.size)
        assertEquals(token, chunks.joinToString(""))
        chunks.forEach { assertTrue(it.length <= 80) }
    }

    @Test
    fun cjkPunctuationAndLimitApplied() {
        val cjk = "今天天气非常好。我们一起去公园散步吧！你觉得怎么样？如果时间合适，我们可以带上咖啡和书，在湖边坐一会儿，享受安静的下午时光。"
        val chunks = TextChunker.chunk(cjk, "zh", maxCjkChars = 35)
        assertTrue(chunks.size >= 2)
        chunks.forEach { chunk ->
            assertTrue("CJK chunk too long: ${chunk.length} -> $chunk", chunk.length <= 35)
        }
    }

    @Test
    fun decimalAndTimePunctuationNotBroken() {
        val text = "Pi is 3.14159 and the meeting starts at 12:30 sharp."
        val chunks = TextChunker.chunk(text, "en", maxLatinChars = 200)
        assertEquals(listOf(text), chunks)
    }

    @Test
    fun splitFurtherHalvesClauseAndWord() {
        val sentence = "First clause here, second clause here, third clause here."
        val parts = TextChunker.splitFurther(sentence)
        assertTrue("Expected at least 2 parts, got $parts", parts.size >= 2)
        parts.forEach { assertTrue(it.isNotEmpty()) }

        val noPunct = "alpha beta gamma delta epsilon zeta eta theta"
        val wordParts = TextChunker.splitFurther(noPunct)
        assertEquals(2, wordParts.size)
        assertEquals(noPunct, wordParts.joinToString(" "))
    }
}
