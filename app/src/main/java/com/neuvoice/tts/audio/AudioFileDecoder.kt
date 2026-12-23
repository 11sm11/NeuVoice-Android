package com.neuvoice.tts.audio

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.Build
import com.neuvoice.tts.core.PcmAudio
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

data class DecodedAudio(
    val monoSamples: FloatArray,
    val sampleRate: Int,
    val durationSeconds: Double
)

object AudioFileDecoder {
    private const val MAX_DECODE_SECONDS = 25.0

    fun decode(context: Context, uri: Uri): Result<DecodedAudio> {
        // Fast path: if the URI is a plain 16-bit PCM WAV file, decode directly.
        try {
            val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            if (bytes != null) {
                val wav = PcmAudio.decodeWavPcm16(bytes)
                if (wav != null && wav.sampleRate in 8000..192000) {
                    val monoShorts = PcmAudio.downmixShortsToMono(wav.samples, wav.channels)
                    val maxSamples = (wav.sampleRate * MAX_DECODE_SECONDS).toInt()
                    val trimmed = if (monoShorts.size > maxSamples) monoShorts.copyOf(maxSamples) else monoShorts
                    val floats = PcmAudio.shortsToFloats(trimmed)
                    return Result.success(
                        DecodedAudio(
                            monoSamples = floats,
                            sampleRate = wav.sampleRate,
                            durationSeconds = PcmAudio.durationSeconds(floats.size, wav.sampleRate)
                        )
                    )
                }
            }
        } catch (_: Exception) {
            // Fall through to MediaExtractor + MediaCodec.
        }

        return decodeWithMediaCodec(context, uri)
    }

    private fun decodeWithMediaCodec(context: Context, uri: Uri): Result<DecodedAudio> {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(context, uri, null)

            var audioTrackIndex = -1
            var trackFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) {
                    audioTrackIndex = i
                    trackFormat = fmt
                    break
                }
            }

            if (audioTrackIndex < 0 || trackFormat == null) {
                return Result.failure(IllegalArgumentException("No audio track found in selected file."))
            }

            extractor.selectTrack(audioTrackIndex)
            val mime = trackFormat.getString(MediaFormat.KEY_MIME)
                ?: return Result.failure(IllegalArgumentException("Audio track missing MIME type."))

            var sampleRate = if (trackFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                trackFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            } else {
                24000
            }
            var channelCount = if (trackFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                trackFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            } else {
                1
            }
            var pcmEncoding = AudioFormat.ENCODING_PCM_16BIT

            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(trackFormat, null, null, 0)
            codec.start()

            val info = MediaCodec.BufferInfo()
            val outBytes = ByteArrayOutputStream()
            var inputDone = false
            var outputDone = false
            val maxFrames = (sampleRate * MAX_DECODE_SECONDS).toLong()
            var decodedFrames = 0L

            while (!outputDone && decodedFrames < maxFrames) {
                if (!inputDone) {
                    val inIndex = codec.dequeueInputBuffer(10_000L)
                    if (inIndex >= 0) {
                        val inBuf = codec.getInputBuffer(inIndex) ?: continue
                        val sampleSize = extractor.readSampleData(inBuf, 0)
                        if (sampleSize < 0) {
                            codec.queueInputBuffer(
                                inIndex, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM
                            )
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(
                                inIndex, 0, sampleSize, extractor.sampleTime, 0
                            )
                            extractor.advance()
                        }
                    }
                }

                val outIndex = codec.dequeueOutputBuffer(info, 10_000L)
                when {
                    outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val fmt = codec.outputFormat
                        if (fmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                            sampleRate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        }
                        if (fmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                            channelCount = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        }
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N &&
                            fmt.containsKey(MediaFormat.KEY_PCM_ENCODING)
                        ) {
                            pcmEncoding = fmt.getInteger(MediaFormat.KEY_PCM_ENCODING)
                        }
                    }
                    outIndex >= 0 -> {
                        val outBuf = codec.getOutputBuffer(outIndex)
                        if (outBuf != null && info.size > 0) {
                            outBuf.position(info.offset)
                            outBuf.limit(info.offset + info.size)
                            val chunk = ByteArray(info.size)
                            outBuf.get(chunk)
                            outBytes.write(chunk)

                            val bytesPerSample = if (pcmEncoding == AudioFormat.ENCODING_PCM_FLOAT) 4 else 2
                            val frames = info.size / (bytesPerSample * maxOf(1, channelCount))
                            decodedFrames += frames
                        }
                        codec.releaseOutputBuffer(outIndex, false)
                        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            outputDone = true
                        }
                    }
                }
            }

            if (sampleRate !in 8000..192000) {
                return Result.failure(
                    IllegalArgumentException("Decoded sample rate $sampleRate Hz is outside 8000–192000 Hz.")
                )
            }

            val raw = outBytes.toByteArray()
            if (raw.isEmpty()) {
                return Result.failure(IllegalArgumentException("Decoded audio is empty."))
            }

            val interleavedFloats = if (pcmEncoding == AudioFormat.ENCODING_PCM_FLOAT) {
                val count = raw.size / 4
                val floats = FloatArray(count)
                ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(floats)
                floats
            } else {
                val count = raw.size / 2
                val shorts = ShortArray(count)
                ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(shorts)
                PcmAudio.shortsToFloats(shorts)
            }

            val mono = PcmAudio.downmixToMono(interleavedFloats, maxOf(1, channelCount))
            val trimmed = if (mono.size > (sampleRate * MAX_DECODE_SECONDS).toInt()) {
                mono.copyOf((sampleRate * MAX_DECODE_SECONDS).toInt())
            } else {
                mono
            }

            return Result.success(
                DecodedAudio(
                    monoSamples = trimmed,
                    sampleRate = sampleRate,
                    durationSeconds = PcmAudio.durationSeconds(trimmed.size, sampleRate)
                )
            )
        } catch (e: Exception) {
            return Result.failure(e)
        } finally {
            try {
                codec?.stop()
            } catch (_: Exception) {
            }
            try {
                codec?.release()
            } catch (_: Exception) {
            }
            try {
                extractor.release()
            } catch (_: Exception) {
            }
        }
    }
}
