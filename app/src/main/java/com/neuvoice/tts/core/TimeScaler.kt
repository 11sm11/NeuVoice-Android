package com.neuvoice.tts.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt

/**
 * Lightweight WSOLA (Waveform Similarity Overlap-Add) time scaler for mono 16-bit PCM.
 * Changes speech rate while preserving pitch. Safe for empty or tiny buffers.
 */
object TimeScaler {
    const val MIN_RATE = 0.5f
    const val MAX_RATE = 2.0f

    fun clampRate(rate: Float): Float {
        if (rate.isNaN() || rate.isInfinite()) return 1.0f
        return rate.coerceIn(MIN_RATE, MAX_RATE)
    }

    fun scale(input: ShortArray, sampleRate: Int, rawRate: Float): ShortArray {
        val rate = clampRate(rawRate)
        if (abs(rate - 1.0f) < 0.03f || input.isEmpty() || sampleRate <= 0) {
            return input
        }

        // 20 ms analysis/synthesis window, 50% overlap (10 ms synthesis hop).
        val winSize = (sampleRate * 0.020f).roundToInt().coerceAtLeast(64) and 1.inv()
        val synHop = winSize / 2
        val searchRadius = (winSize / 4).coerceAtLeast(16)
        if (input.size <= winSize + searchRadius) {
            return input
        }

        val window = FloatArray(winSize) { i ->
            (0.5 * (1.0 - cos(2.0 * PI * i / (winSize - 1)))).toFloat()
        }

        val outLen = ((input.size / rate).roundToInt() + winSize).coerceAtLeast(winSize)
        val out = FloatArray(outLen)
        val norm = FloatArray(outLen)

        // Seed first frame directly.
        for (i in 0 until winSize) {
            out[i] += input[i].toFloat() * window[i]
            norm[i] += window[i]
        }

        var synPos = synHop
        var prevBestPos = 0
        var frameIdx = 1

        while (synPos + winSize < outLen) {
            val nominalPos = (frameIdx * synHop * rate).roundToInt()
            if (nominalPos + winSize >= input.size) break

            val expectedCont = prevBestPos + synHop
            val bestPos = if (expectedCont + winSize <= input.size) {
                findBestOffset(
                    input = input,
                    nominalPos = nominalPos,
                    refPos = expectedCont,
                    compareLen = synHop,
                    searchRadius = searchRadius,
                    winSize = winSize
                )
            } else {
                nominalPos
            }

            for (i in 0 until winSize) {
                val w = window[i]
                out[synPos + i] += input[bestPos + i].toFloat() * w
                norm[synPos + i] += w
            }

            prevBestPos = bestPos
            synPos += synHop
            frameIdx++
        }

        val finalLen = (synPos + synHop).coerceAtMost(outLen)
        val result = ShortArray(finalLen)
        for (i in 0 until finalLen) {
            val n = norm[i]
            val v = if (n > 1e-4f) out[i] / n else 0f
            result[i] = v.roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
        return result
    }

    private fun findBestOffset(
        input: ShortArray,
        nominalPos: Int,
        refPos: Int,
        compareLen: Int,
        searchRadius: Int,
        winSize: Int
    ): Int {
        val minPos = (nominalPos - searchRadius).coerceAtLeast(0)
        val maxPos = (nominalPos + searchRadius).coerceAtMost(input.size - winSize)
        if (minPos >= maxPos) return minPos

        var bestPos = nominalPos.coerceIn(minPos, maxPos)
        var bestScore = Long.MIN_VALUE

        // Step by 2 for low CPU overhead on mobile devices.
        var pos = minPos
        while (pos <= maxPos) {
            var corr = 0L
            var i = 0
            while (i < compareLen) {
                corr += input[pos + i].toLong() * input[refPos + i].toLong()
                i += 2
            }
            if (corr > bestScore) {
                bestScore = corr
                bestPos = pos
            }
            pos += 2
        }
        return bestPos
    }
}
