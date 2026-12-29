package com.neuvoice.tts.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.random.Random

class TimeScalerStreamTest {
    private val sr = 24000
    private val rates = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f)

    /** Speech-like signal: a few harmonics with a slow amplitude envelope plus light noise. */
    private fun speechLike(samples: Int, seed: Int = 1): ShortArray {
        val rnd = Random(seed)
        return ShortArray(samples) { i ->
            val t = i.toDouble() / sr
            val env = 0.6 + 0.4 * sin(2.0 * PI * 3.0 * t)
            val v = env * (sin(2.0 * PI * 140.0 * t) * 9000.0 +
                sin(2.0 * PI * 280.0 * t) * 4000.0 +
                sin(2.0 * PI * 700.0 * t) * 1500.0) + (rnd.nextDouble() - 0.5) * 300.0
            v.toInt().coerceIn(-32768, 32767).toShort()
        }
    }

    private fun streamAll(input: ShortArray, rate: Float, piece: Int): Pair<ShortArray, Int> {
        val s = TimeScaler.Stream(rate, sr)
        val out = ArrayList<Short>()
        var emittedBeforeFlush = 0
        var pos = 0
        while (pos < input.size) {
            val end = minOf(pos + piece, input.size)
            val part = input.copyOfRange(pos, end)
            for (v in s.push(part)) out.add(v)
            pos = end
        }
        emittedBeforeFlush = out.size
        for (v in s.flush()) out.add(v)
        return out.toShortArray() to emittedBeforeFlush
    }

    @Test
    fun streamingMatchesBatchExactlyForAllRatesAndPieceSizes() {
        val input = speechLike(sr * 3)
        for (rate in rates) {
            val batch = TimeScaler.scale(input, sr, rate)
            for (piece in listOf(1, 7, 160, 480, 1024, 4096, input.size)) {
                val (streamed, _) = streamAll(input, rate, piece)
                assertArrayEquals("rate=$rate piece=$piece", batch, streamed)
            }
        }
    }

    @Test
    fun emitsIncrementallyBeforeFlush() {
        val input = speechLike(sr * 3)
        for (rate in rates) {
            val (streamed, beforeFlush) = streamAll(input, rate, 480)
            assertTrue("rate=$rate emitted nothing before flush", beforeFlush > 0)
            // Most of the audio should already be out before the chunk ends.
            assertTrue(
                "rate=$rate only $beforeFlush of ${streamed.size} emitted before flush",
                beforeFlush >= streamed.size * 0.8
            )
        }
    }

    @Test
    fun firstAudioArrivesEarlyInTheChunk() {
        // At 1.5x the old path waited for the whole chunk; streaming should deliver audio after
        // only a small fraction of the input has arrived.
        val input = speechLike(sr * 4)
        val s = TimeScaler.Stream(1.5f, sr)
        var consumed = 0
        var firstOutAt = -1
        var pos = 0
        while (pos < input.size) {
            val end = minOf(pos + 240, input.size)
            val o = s.push(input.copyOfRange(pos, end))
            consumed = end
            if (o.isNotEmpty() && firstOutAt < 0) firstOutAt = consumed
            pos = end
        }
        s.flush()
        assertTrue("no early output", firstOutAt > 0)
        assertTrue("first output too late: $firstOutAt of ${input.size}", firstOutAt < sr / 4)
    }

    @Test
    fun totalDurationMatchesBatchAcrossRates() {
        val input = speechLike(sr * 2, seed = 7)
        for (rate in rates) {
            val batch = TimeScaler.scale(input, sr, rate)
            val (streamed, _) = streamAll(input, rate, 333)
            assertEquals("rate=$rate", batch.size, streamed.size)
            if (rate < 0.97f) assertTrue(streamed.size > input.size)
            if (rate > 1.03f) assertTrue(streamed.size < input.size)
            // Duration should be close to input / rate (batch WSOLA trims up to a few windows).
            val expected = input.size / rate
            assertTrue(
                "rate=$rate duration off: ${streamed.size} vs $expected",
                abs(streamed.size - expected) <= expected * 0.03
            )
        }
    }

    @Test
    fun pitchIsPreserved() {
        val freq = 220.0
        val input = ShortArray(sr * 2) { i -> (sin(2.0 * PI * freq * i / sr) * 12000.0).toInt().toShort() }
        for (rate in rates) {
            val (streamed, _) = streamAll(input, rate, 512)
            // Count zero crossings in the middle portion.
            val start = streamed.size / 4
            val end = streamed.size * 3 / 4
            var crossings = 0
            for (i in start + 1 until end) {
                if ((streamed[i - 1] < 0 && streamed[i] >= 0) || (streamed[i - 1] >= 0 && streamed[i] < 0)) crossings++
            }
            val seconds = (end - start).toDouble() / sr
            val measured = crossings / 2.0 / seconds
            assertTrue("rate=$rate pitch $measured Hz vs $freq Hz", abs(measured - freq) < freq * 0.05)
        }
    }

    @Test
    fun noClippingOrDiscontinuitiesAtPushBoundaries() {
        val input = speechLike(sr * 3, seed = 3)
        for (rate in rates) {
            val batch = TimeScaler.scale(input, sr, rate)
            val (streamed, _) = streamAll(input, rate, 300)
            var maxIn = 0
            for (v in input) maxIn = maxOf(maxIn, abs(v.toInt()))
            var maxOut = 0
            for (v in streamed) maxOut = maxOf(maxOut, abs(v.toInt()))
            assertTrue("rate=$rate amplitude grew: $maxOut vs $maxIn", maxOut <= maxIn + 64)

            // Largest sample-to-sample jump in streamed output must not exceed the batch output's.
            fun maxJump(a: ShortArray): Int {
                var m = 0
                for (i in 1 until a.size) m = maxOf(m, abs(a[i].toInt() - a[i - 1].toInt()))
                return m
            }
            assertTrue("rate=$rate discontinuity", maxJump(streamed) <= maxJump(batch))
        }
    }

    @Test
    fun emptyAndTinyInputs() {
        for (rate in rates) {
            val s = TimeScaler.Stream(rate, sr)
            assertEquals(0, s.push(ShortArray(0)).size)
            assertEquals(0, s.flush().size)
            assertEquals(0, s.flush().size)

            for (n in listOf(1, 50, 300, 600)) {
                val tiny = speechLike(n, seed = n)
                val batch = TimeScaler.scale(tiny, sr, rate)
                val (whole, _) = streamAll(tiny, rate, tiny.size)
                assertArrayEquals("rate=$rate n=$n whole", batch, whole)
                val (split, _) = streamAll(tiny, rate, 13)
                assertArrayEquals("rate=$rate n=$n split", batch, split)
            }

            // Just above the tiny threshold.
            for (n in listOf(601, 602, 700, 961)) {
                val small = speechLike(n, seed = n)
                val batch = TimeScaler.scale(small, sr, rate)
                val (split, _) = streamAll(small, rate, 64)
                assertArrayEquals("rate=$rate n=$n", batch, split)
            }
        }
    }

    @Test
    fun emptyPushesBetweenAudioDoNotChangeOutput() {
        val input = speechLike(sr, seed = 9)
        val rate = 1.5f
        val s = TimeScaler.Stream(rate, sr)
        val out = ArrayList<Short>()
        var pos = 0
        while (pos < input.size) {
            val end = minOf(pos + 400, input.size)
            for (v in s.push(ShortArray(0))) out.add(v)
            for (v in s.push(input.copyOfRange(pos, end))) out.add(v)
            pos = end
        }
        for (v in s.flush()) out.add(v)
        assertArrayEquals(TimeScaler.scale(input, sr, rate), out.toShortArray())
    }

    @Test
    fun irregularChunkSizesMatchBatch() {
        val input = speechLike(sr * 2, seed = 11)
        val rnd = Random(5)
        for (rate in rates) {
            val s = TimeScaler.Stream(rate, sr)
            val out = ArrayList<Short>()
            var pos = 0
            while (pos < input.size) {
                val end = minOf(pos + rnd.nextInt(1, 2000), input.size)
                for (v in s.push(input.copyOfRange(pos, end))) out.add(v)
                pos = end
            }
            for (v in s.flush()) out.add(v)
            assertArrayEquals("rate=$rate", TimeScaler.scale(input, sr, rate), out.toShortArray())
        }
    }

    @Test
    fun nearUnityRatePassesThrough() {
        val input = speechLike(sr, seed = 4)
        val (streamed, before) = streamAll(input, 1.01f, 256)
        assertArrayEquals(input, streamed)
        assertEquals(input.size, before)
    }
}
