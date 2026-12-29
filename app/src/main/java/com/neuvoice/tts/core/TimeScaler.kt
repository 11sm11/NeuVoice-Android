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

    /**
     * Stateful streaming WSOLA time scaler. Uses the same window, hop, search and overlap-add
     * math as [scale], but emits scaled PCM incrementally as input arrives via [push], so callers
     * do not have to buffer a whole synthesis chunk before changing its tempo.
     *
     * Overlap-add state carries across [push] calls, and a frame is only produced once all input
     * it could read (including the full similarity-search range) has arrived, so the concatenated
     * output of every [push] plus [flush] is identical to [scale] on the concatenated input.
     */
    class Stream(rate: Float, private val sampleRate: Int = 24000) {
        private val rate: Float = clampRate(rate)
        private val passthrough: Boolean = abs(this.rate - 1.0f) < 0.03f || sampleRate <= 0

        private val winSize: Int = if (sampleRate > 0) {
            (sampleRate * 0.020f).roundToInt().coerceAtLeast(64) and 1.inv()
        } else {
            64
        }
        private val synHop: Int = winSize / 2
        private val searchRadius: Int = (winSize / 4).coerceAtLeast(16)
        private val window: FloatArray = FloatArray(winSize) { i ->
            (0.5 * (1.0 - cos(2.0 * PI * i / (winSize - 1)))).toFloat()
        }

        private var input = ShortArray(sampleRate.coerceAtLeast(winSize) * 2)
        private var inputSize = 0

        private var out = FloatArray(winSize * 4)
        private var norm = FloatArray(winSize * 4)

        private var seeded = false
        private var synPos = synHop
        private var prevBestPos = 0
        private var frameIdx = 1
        private var emitted = 0
        private var flushed = false

        /** Total input samples received so far. */
        val inputSamples: Int get() = inputSize

        /** Total scaled samples emitted so far (including [flush]). */
        val outputSamples: Int get() = emitted

        /**
         * Appends [pcm] and returns whatever scaled samples are now final. May return an empty
         * array while not enough input has accumulated for the next frame.
         */
        fun push(pcm: ShortArray): ShortArray {
            if (flushed || pcm.isEmpty()) return EMPTY
            if (passthrough) {
                emitted += pcm.size
                return pcm
            }
            append(pcm)
            // Until the input is longer than the tiny-buffer threshold used by [scale], we cannot
            // yet know whether the whole chunk will be returned unscaled, so hold it.
            if (!seeded && inputSize <= winSize + searchRadius) return EMPTY
            if (!seeded) seed()
            runFrames(endOfInput = false)
            // Samples before synPos are covered only by frames already written.
            return emitUpTo(synPos)
        }

        /**
         * Finishes the stream and returns the remaining scaled samples. Safe to call more than
         * once (later calls return an empty array).
         */
        fun flush(): ShortArray {
            if (flushed) return EMPTY
            flushed = true
            if (passthrough) return EMPTY
            if (!seeded) {
                // Same tiny-buffer behaviour as [scale]: returned unchanged.
                if (inputSize <= winSize + searchRadius) {
                    emitted += inputSize
                    return input.copyOf(inputSize)
                }
                seed()
            }
            runFrames(endOfInput = true)
            val outLen = outLenFor(inputSize)
            val finalLen = (synPos + synHop).coerceAtMost(outLen)
            return emitUpTo(finalLen)
        }

        private fun outLenFor(size: Int): Int =
            ((size / rate).roundToInt() + winSize).coerceAtLeast(winSize)

        private fun append(pcm: ShortArray) {
            if (inputSize + pcm.size > input.size) {
                var newSize = input.size * 2
                while (newSize < inputSize + pcm.size) newSize *= 2
                input = input.copyOf(newSize)
            }
            System.arraycopy(pcm, 0, input, inputSize, pcm.size)
            inputSize += pcm.size
        }

        private fun ensureOut(len: Int) {
            if (len > out.size) {
                var newSize = out.size * 2
                while (newSize < len) newSize *= 2
                out = out.copyOf(newSize)
                norm = norm.copyOf(newSize)
            }
        }

        private fun seed() {
            ensureOut(winSize)
            for (i in 0 until winSize) {
                out[i] += input[i].toFloat() * window[i]
                norm[i] += window[i]
            }
            seeded = true
        }

        private fun runFrames(endOfInput: Boolean) {
            while (true) {
                val nominalPos = (frameIdx * synHop * rate).roundToInt()
                if (!endOfInput) {
                    // Without knowing the final length, only emit a frame if it would be produced
                    // for the input received so far and its result cannot change when more arrives.
                    val known = inputSize
                    if (synPos + winSize >= outLenFor(known)) return
                    if (nominalPos + winSize >= known) return
                    // If the continuation reference is not fully available yet, later input could
                    // turn the nominal placement into a similarity search, so wait.
                    val expectedCont = prevBestPos + synHop
                    if (expectedCont + winSize > known) return
                    // Search range must be fully available, otherwise a later sample could
                    // extend it and change the chosen offset.
                    if (nominalPos + searchRadius + winSize > known) return
                    writeFrame(nominalPos, known)
                } else {
                    val outLen = outLenFor(inputSize)
                    if (synPos + winSize >= outLen) return
                    if (nominalPos + winSize >= inputSize) return
                    writeFrame(nominalPos, inputSize)
                }
            }
        }

        private fun writeFrame(nominalPos: Int, size: Int) {
            val expectedCont = prevBestPos + synHop
            val bestPos = if (expectedCont + winSize <= size) {
                findBestOffset(
                    input = input,
                    nominalPos = nominalPos,
                    refPos = expectedCont,
                    compareLen = synHop,
                    searchRadius = searchRadius,
                    winSize = winSize,
                    inputSize = size
                )
            } else {
                nominalPos
            }

            ensureOut(synPos + winSize)
            for (i in 0 until winSize) {
                val w = window[i]
                out[synPos + i] += input[bestPos + i].toFloat() * w
                norm[synPos + i] += w
            }

            prevBestPos = bestPos
            synPos += synHop
            frameIdx++
        }

        private fun emitUpTo(end: Int): ShortArray {
            val stop = end.coerceAtMost(out.size)
            if (stop <= emitted) return EMPTY
            val result = ShortArray(stop - emitted)
            for (i in emitted until stop) {
                val n = norm[i]
                val v = if (n > 1e-4f) out[i] / n else 0f
                result[i - emitted] = v.roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
            }
            emitted = stop
            return result
        }

        private companion object {
            val EMPTY = ShortArray(0)
        }
    }

    private fun findBestOffset(
        input: ShortArray,
        nominalPos: Int,
        refPos: Int,
        compareLen: Int,
        searchRadius: Int,
        winSize: Int,
        inputSize: Int = input.size
    ): Int {
        val minPos = (nominalPos - searchRadius).coerceAtLeast(0)
        val maxPos = (nominalPos + searchRadius).coerceAtMost(inputSize - winSize)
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
