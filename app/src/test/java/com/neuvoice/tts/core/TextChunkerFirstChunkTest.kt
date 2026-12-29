package com.neuvoice.tts.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TextChunkerFirstChunkTest {
    private val paragraph =
        "The old lighthouse stood at the edge of the cliff, watching over the harbour for more than a century. " +
            "Every evening, the keeper climbed the narrow stairs to light the lamp. " +
            "Sailors trusted that light through storms and fog, and many owed their lives to it. " +
            "When the new electric beacon arrived, the old lamp was finally retired."

    @Test
    fun longParagraphStartsWithItsFirstSentenceOnly() {
        val chunks = TextChunker.chunk(paragraph, "en")
        assertTrue(chunks.size >= 2)
        assertEquals(
            "The old lighthouse stood at the edge of the cliff, watching over the harbour for more than a century.",
            chunks[0]
        )
    }

    @Test
    fun splittingFirstChunkKeepsAllTextInOrder() {
        val chunks = TextChunker.chunk(paragraph, "en")
        val normalize = { s: String -> s.replace(Regex("\\s+"), " ").trim() }
        assertEquals(normalize(paragraph), normalize(chunks.joinToString(" ")))
        chunks.forEach { assertTrue(it.length <= TextChunker.DEFAULT_MAX_LATIN_CHARS) }
    }

    @Test
    fun giantRunOnSentenceStartsAtFirstClause() {
        val runOn = "When the train finally arrived at the station after hours of delay, the passengers who had been waiting " +
            "on the cold platform gathered their bags and hurried toward the doors, hoping to find a seat before the " +
            "carriages filled up, and the conductor waved them aboard with a tired smile, checking each ticket as they passed."
        val chunks = TextChunker.chunk(runOn, "en")
        assertTrue(chunks.size >= 2)
        assertEquals("When the train finally arrived at the station after hours of delay,", chunks[0])
        assertEquals(runOn.replace(Regex("\\s+"), " "), chunks.joinToString(" ").replace(Regex("\\s+"), " "))
    }

    @Test
    fun semicolonAndDashRunOnsStartAtClauseBoundary() {
        val semi = "The recipe is simple; first you gather the flour, the butter and the sugar from the pantry and let them " +
            "warm to room temperature; then you cream the butter and sugar together until the mixture turns pale and fluffy."
        val semiChunks = TextChunker.chunk(semi, "en")
        assertTrue(semiChunks.size >= 2)
        assertEquals("The recipe is simple;", semiChunks[0])

        val dash = "She opened the door slowly and looked down the long dark corridor that stretched ahead of her — " +
            "nothing moved, and the only sound was the ticking of the clock in the hall, steady and patient as always, " +
            "while the rain kept falling against the windows outside in the cold night."
        val dashChunks = TextChunker.chunk(dash, "en")
        assertTrue(dashChunks.size >= 2)
        assertTrue("first chunk: ${dashChunks[0]}", dashChunks[0].endsWith("—"))
        assertTrue(dashChunks[0].length < dash.length / 2)
    }

    @Test
    fun shortTextAndNormalSentencesAreNotChopped() {
        val short = "Hello world. This is short."
        assertEquals(listOf(short), TextChunker.chunk(short, "en"))

        val oneSentence = "The quick brown fox jumps over the lazy dog, and then it runs away."
        assertEquals(listOf(oneSentence), TextChunker.chunk(oneSentence, "en"))
    }

    @Test
    fun completeFirstSentenceWithCommasStaysWhole() {
        val text = "Although the morning was cold, and the wind was blowing hard from the north, the children, " +
            "who had been waiting all week, ran outside to play in the fresh snow. " +
            "Their mother watched from the kitchen window, smiling, as they rolled the first snowballs across the yard. " +
            "By noon the whole garden was covered with crooked little snowmen and half-finished forts."
        val chunks = TextChunker.chunk(text, "en")
        assertTrue(chunks.size >= 2)
        assertEquals(
            "Although the morning was cold, and the wind was blowing hard from the north, the children, " +
                "who had been waiting all week, ran outside to play in the fresh snow.",
            chunks[0]
        )
    }

    @Test
    fun firstSentenceIsNeverCutAtCommas() {
        val chunks = TextChunker.chunk(paragraph, "en")
        // The first sentence contains a comma but must stay whole.
        assertTrue(chunks[0].contains(","))
        assertTrue(chunks[0].endsWith("."))
    }
}
