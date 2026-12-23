package com.neuvoice.tts.audio

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import com.neuvoice.tts.core.PcmAudio
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean

data class RecordingResult(
    val samples: FloatArray,
    val sampleRate: Int,
    val wavFile: File?,
    val durationSeconds: Double
)

class AudioRecorder(val sampleRate: Int = 24000, val maxDurationSeconds: Int = 20) {
    private val recording = AtomicBoolean(false)
    private var audioRecord: AudioRecord? = null

    val isRecording: Boolean get() = recording.get()

    @SuppressLint("MissingPermission")
    suspend fun recordToMemoryAndWav(
        outWavFile: File,
        onElapsedSeconds: (Double) -> Unit
    ): Result<RecordingResult> = withContext(Dispatchers.IO) {
        if (!recording.compareAndSet(false, true)) {
            return@withContext Result.failure(IllegalStateException("Already recording"))
        }

        val minBuf = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBuf <= 0) {
            recording.set(false)
            return@withContext Result.failure(IllegalStateException("AudioRecord unavailable for $sampleRate Hz"))
        }

        val bufferSize = maxOf(minBuf * 2, sampleRate / 5 * 2)
        val recorder = try {
            AudioRecord(
                MediaRecorder.AudioSource.MIC,
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                bufferSize
            )
        } catch (e: Exception) {
            recording.set(false)
            return@withContext Result.failure(e)
        }

        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder.release()
            recording.set(false)
            return@withContext Result.failure(IllegalStateException("Failed to initialize microphone recorder"))
        }

        audioRecord = recorder
        val maxSamples = sampleRate * maxDurationSeconds
        val pcmBytes = ByteArrayOutputStream()
        val readBuf = ByteArray(4096)
        var totalSamples = 0

        try {
            recorder.startRecording()
            while (recording.get() && totalSamples < maxSamples) {
                val toRead = minOf(readBuf.size, (maxSamples - totalSamples) * 2)
                val read = recorder.read(readBuf, 0, toRead)
                if (read > 0) {
                    val aligned = read - (read % 2)
                    if (aligned > 0) {
                        pcmBytes.write(readBuf, 0, aligned)
                        totalSamples += aligned / 2
                        onElapsedSeconds(PcmAudio.durationSeconds(totalSamples, sampleRate))
                    }
                } else if (read < 0) {
                    break
                }
            }
        } finally {
            recording.set(false)
            try {
                recorder.stop()
            } catch (_: Exception) {
            }
            recorder.release()
            audioRecord = null
        }

        val raw = pcmBytes.toByteArray()
        if (raw.isEmpty()) {
            return@withContext Result.failure(IllegalStateException("No audio was captured from the microphone."))
        }

        val nSamples = raw.size / 2
        val shorts = ShortArray(nSamples)
        ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(shorts)

        outWavFile.parentFile?.mkdirs()
        outWavFile.writeBytes(PcmAudio.encodeWav(shorts, sampleRate, channels = 1))

        val floats = PcmAudio.shortsToFloats(shorts)
        Result.success(
            RecordingResult(
                samples = floats,
                sampleRate = sampleRate,
                wavFile = outWavFile,
                durationSeconds = PcmAudio.durationSeconds(nSamples, sampleRate)
            )
        )
    }

    fun stop() {
        recording.set(false)
    }
}
