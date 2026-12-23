package com.neuvoice.tts.core

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.roundToInt

data class WavHeader(
    val sampleRate: Int,
    val channels: Int,
    val bitsPerSample: Int,
    val dataOffset: Int,
    val dataSize: Int
)

data class WavData(
    val sampleRate: Int,
    val channels: Int,
    val samples: ShortArray
)

object PcmAudio {
    fun floatToInt16(sample: Float): Short {
        if (sample.isNaN()) return 0
        val clamped = sample.coerceIn(-1.0f, 1.0f)
        val scaled = (clamped * 32767.0f).roundToInt()
        return scaled.coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
    }

    fun floatsToShorts(samples: FloatArray): ShortArray {
        val out = ShortArray(samples.size)
        for (i in samples.indices) {
            out[i] = floatToInt16(samples[i])
        }
        return out
    }

    fun int16ToFloat(sample: Short): Float {
        return (sample.toInt() / 32768.0f).coerceIn(-1.0f, 1.0f)
    }

    fun shortsToFloats(samples: ShortArray): FloatArray {
        val out = FloatArray(samples.size)
        for (i in samples.indices) {
            out[i] = int16ToFloat(samples[i])
        }
        return out
    }

    fun downmixToMono(interleaved: FloatArray, channels: Int): FloatArray {
        if (channels <= 1) return interleaved.copyOf()
        val frames = interleaved.size / channels
        val mono = FloatArray(frames)
        val inv = 1.0f / channels.toFloat()
        for (i in 0 until frames) {
            var sum = 0.0f
            val base = i * channels
            for (c in 0 until channels) {
                sum += interleaved[base + c]
            }
            mono[i] = (sum * inv).coerceIn(-1.0f, 1.0f)
        }
        return mono
    }

    fun downmixShortsToMono(interleaved: ShortArray, channels: Int): ShortArray {
        if (channels <= 1) return interleaved.copyOf()
        val frames = interleaved.size / channels
        val mono = ShortArray(frames)
        for (i in 0 until frames) {
            var sum = 0
            val base = i * channels
            for (c in 0 until channels) {
                sum += interleaved[base + c].toInt()
            }
            mono[i] = (sum / channels).coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
        return mono
    }

    fun durationSeconds(nSamples: Int, sampleRate: Int): Double {
        if (sampleRate <= 0 || nSamples <= 0) return 0.0
        return nSamples.toDouble() / sampleRate.toDouble()
    }

    fun writeWavHeader(
        dataSizeBytes: Int,
        sampleRate: Int,
        channels: Int = 1,
        bitsPerSample: Int = 16
    ): ByteArray {
        val byteRate = sampleRate * channels * (bitsPerSample / 8)
        val blockAlign = channels * (bitsPerSample / 8)
        val buf = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        buf.put('R'.code.toByte())
        buf.put('I'.code.toByte())
        buf.put('F'.code.toByte())
        buf.put('F'.code.toByte())
        buf.putInt(36 + dataSizeBytes)
        buf.put('W'.code.toByte())
        buf.put('A'.code.toByte())
        buf.put('V'.code.toByte())
        buf.put('E'.code.toByte())
        buf.put('f'.code.toByte())
        buf.put('m'.code.toByte())
        buf.put('t'.code.toByte())
        buf.put(' '.code.toByte())
        buf.putInt(16) // PCM fmt chunk size
        buf.putShort(1) // PCM format tag
        buf.putShort(channels.toShort())
        buf.putInt(sampleRate)
        buf.putInt(byteRate)
        buf.putShort(blockAlign.toShort())
        buf.putShort(bitsPerSample.toShort())
        buf.put('d'.code.toByte())
        buf.put('a'.code.toByte())
        buf.put('t'.code.toByte())
        buf.put('a'.code.toByte())
        buf.putInt(dataSizeBytes)
        return buf.array()
    }

    fun parseWavHeader(bytes: ByteArray): WavHeader? {
        if (bytes.size < 44) return null
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        if (readFourCC(bytes, 0) != "RIFF" || readFourCC(bytes, 8) != "WAVE") return null

        var offset = 12
        var foundFmt = false
        var sampleRate = 0
        var channels = 0
        var bitsPerSample = 0

        while (offset + 8 <= bytes.size) {
            val id = readFourCC(bytes, offset)
            val chunkSize = buf.getInt(offset + 4)
            if (chunkSize < 0) return null
            val payloadOffset = offset + 8
            when (id) {
                "fmt " -> {
                    if (chunkSize < 16 || payloadOffset + 16 > bytes.size) return null
                    val audioFormat = buf.getShort(payloadOffset).toInt() and 0xFFFF
                    if (audioFormat != 1) return null // PCM only
                    channels = buf.getShort(payloadOffset + 2).toInt() and 0xFFFF
                    sampleRate = buf.getInt(payloadOffset + 4)
                    bitsPerSample = buf.getShort(payloadOffset + 14).toInt() and 0xFFFF
                    if (channels <= 0 || sampleRate <= 0 || bitsPerSample <= 0) return null
                    foundFmt = true
                }
                "data" -> {
                    if (!foundFmt) return null
                    val available = (bytes.size - payloadOffset).coerceAtLeast(0)
                    val safeSize = minOf(chunkSize, available)
                    return WavHeader(
                        sampleRate = sampleRate,
                        channels = channels,
                        bitsPerSample = bitsPerSample,
                        dataOffset = payloadOffset,
                        dataSize = safeSize
                    )
                }
            }
            val paddedSize = chunkSize + (chunkSize and 1)
            val next = payloadOffset.toLong() + paddedSize.toLong()
            if (next > bytes.size.toLong() || next <= offset.toLong()) break
            offset = next.toInt()
        }
        return null
    }

    fun encodeWav(samples: ShortArray, sampleRate: Int, channels: Int = 1): ByteArray {
        val dataBytes = samples.size * 2
        val header = writeWavHeader(dataBytes, sampleRate, channels, 16)
        val out = ByteArray(header.size + dataBytes)
        System.arraycopy(header, 0, out, 0, header.size)
        val buf = ByteBuffer.wrap(out, header.size, dataBytes).order(ByteOrder.LITTLE_ENDIAN)
        for (s in samples) {
            buf.putShort(s)
        }
        return out
    }

    fun decodeWavPcm16(bytes: ByteArray): WavData? {
        val header = parseWavHeader(bytes) ?: return null
        if (header.bitsPerSample != 16) return null
        val sampleCount = header.dataSize / 2
        val buf = ByteBuffer.wrap(bytes, header.dataOffset, sampleCount * 2)
            .order(ByteOrder.LITTLE_ENDIAN)
        val samples = ShortArray(sampleCount)
        for (i in 0 until sampleCount) {
            samples[i] = buf.getShort()
        }
        return WavData(header.sampleRate, header.channels, samples)
    }

    private fun readFourCC(bytes: ByteArray, offset: Int): String {
        return String(
            charArrayOf(
                (bytes[offset].toInt() and 0xFF).toChar(),
                (bytes[offset + 1].toInt() and 0xFF).toChar(),
                (bytes[offset + 2].toInt() and 0xFF).toChar(),
                (bytes[offset + 3].toInt() and 0xFF).toChar()
            )
        )
    }
}
