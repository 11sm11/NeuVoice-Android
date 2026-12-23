package com.neuvoice.tts.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

class PcmAudioTest {
    @Test
    fun floatToInt16ClipsAndHandlesNaN() {
        assertEquals(Short.MAX_VALUE, PcmAudio.floatToInt16(1.0f))
        assertEquals(Short.MAX_VALUE, PcmAudio.floatToInt16(2.5f))
        assertEquals((-32767).toShort(), PcmAudio.floatToInt16(-1.0f))
        assertEquals((-32767).toShort(), PcmAudio.floatToInt16(-4.0f))
        assertEquals(0.toShort(), PcmAudio.floatToInt16(0.0f))
        assertEquals(0.toShort(), PcmAudio.floatToInt16(Float.NaN))
    }

    @Test
    fun floatsAndShortsConvertAccurately() {
        val input = floatArrayOf(-1.0f, -0.5f, 0.0f, 0.5f, 1.0f)
        val shorts = PcmAudio.floatsToShorts(input)
        val back = PcmAudio.shortsToFloats(shorts)
        for (i in input.indices) {
            assertTrue("Mismatch at $i: ${input[i]} vs ${back[i]}", abs(input[i] - back[i]) < 0.001f)
        }
    }

    @Test
    fun stereoToMonoDownmixAveragesChannels() {
        val stereoFloats = floatArrayOf(1.0f, -1.0f, 0.5f, 0.5f, -0.4f, 0.0f)
        val monoFloats = PcmAudio.downmixToMono(stereoFloats, channels = 2)
        assertArrayEquals(floatArrayOf(0.0f, 0.5f, -0.2f), monoFloats, 1e-5f)

        val stereoShorts = shortArrayOf(1000, -1000, 2000, 4000)
        val monoShorts = PcmAudio.downmixShortsToMono(stereoShorts, channels = 2)
        assertArrayEquals(shortArrayOf(0, 3000), monoShorts)
    }

    @Test
    fun wavHeaderAndEncodeDecodeRoundTrip() {
        val samples = shortArrayOf(0, 1000, -1000, 16384, -16384, 32767, -32768)
        val wavBytes = PcmAudio.encodeWav(samples, sampleRate = 24000, channels = 1)
        assertEquals(44 + samples.size * 2, wavBytes.size)

        val header = PcmAudio.parseWavHeader(wavBytes)
        assertNotNull(header)
        assertEquals(24000, header!!.sampleRate)
        assertEquals(1, header.channels)
        assertEquals(16, header.bitsPerSample)
        assertEquals(44, header.dataOffset)
        assertEquals(samples.size * 2, header.dataSize)

        val decoded = PcmAudio.decodeWavPcm16(wavBytes)
        assertNotNull(decoded)
        assertEquals(24000, decoded!!.sampleRate)
        assertEquals(1, decoded.channels)
        assertArrayEquals(samples, decoded.samples)
    }

    @Test
    fun wavParserSkipsExtraChunksAndRejectsInvalidData() {
        val header = PcmAudio.writeWavHeader(dataSizeBytes = 4, sampleRate = 16000, channels = 1)
        // Build a WAV with an extra "LIST" chunk between "fmt " and "data".
        val total = 12 + 24 + 12 + 12
        val buf = ByteBuffer.allocate(total).order(ByteOrder.LITTLE_ENDIAN)
        buf.put("RIFF".toByteArray())
        buf.putInt(total - 8)
        buf.put("WAVE".toByteArray())
        // Copy fmt chunk (bytes 12..35)
        buf.put(header, 12, 24)
        // Extra LIST chunk (size 4)
        buf.put("LIST".toByteArray())
        buf.putInt(4)
        buf.put("INFO".toByteArray())
        // data chunk (size 4)
        buf.put("data".toByteArray())
        buf.putInt(4)
        buf.putShort(123)
        buf.putShort(-456)

        val parsed = PcmAudio.decodeWavPcm16(buf.array())
        assertNotNull(parsed)
        assertEquals(16000, parsed!!.sampleRate)
        assertArrayEquals(shortArrayOf(123, -456), parsed.samples)

        assertNull(PcmAudio.parseWavHeader(byteArrayOf(1, 2, 3, 4)))
    }

    @Test
    fun timeScalerClampsAndScalesSafely() {
        assertEquals(TimeScaler.MIN_RATE, TimeScaler.clampRate(0.1f), 1e-5f)
        assertEquals(TimeScaler.MAX_RATE, TimeScaler.clampRate(5.0f), 1e-5f)
        assertEquals(1.0f, TimeScaler.clampRate(Float.NaN), 1e-5f)

        val sr = 24000
        val tone = ShortArray(sr) { i ->
            (sin(2.0 * PI * 220.0 * i / sr) * 12000.0).toInt().toShort()
        }
        val normal = TimeScaler.scale(tone, sr, 1.0f)
        assertEquals(tone.size, normal.size)

        val faster = TimeScaler.scale(tone, sr, 1.5f)
        assertTrue("Expected faster output to be shorter: ${faster.size} vs ${tone.size}", faster.size < tone.size)

        val slower = TimeScaler.scale(tone, sr, 0.75f)
        assertTrue("Expected slower output to be longer: ${slower.size} vs ${tone.size}", slower.size > tone.size)

        assertEquals(0, TimeScaler.scale(ShortArray(0), sr, 1.5f).size)
    }
}
