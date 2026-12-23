package com.neuvoice.tts.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.neuvoice.tts.engine.NeuTtsNative

class AudioPreviewPlayer(private val sampleRate: Int = NeuTtsNative.SAMPLE_RATE) {
    private var track: AudioTrack? = null
    @Volatile private var stopped = false

    fun start() {
        stop()
        stopped = false
        val minBuf = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(4096)

        val audioTrack = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(sampleRate)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(minBuf * 2)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()

        audioTrack.play()
        track = audioTrack
    }

    fun write(pcm: ShortArray): Boolean {
        if (stopped) return false
        val t = track ?: return false
        var offset = 0
        while (offset < pcm.size && !stopped) {
            val written = t.write(pcm, offset, pcm.size - offset, AudioTrack.WRITE_BLOCKING)
            if (written <= 0) break
            offset += written
        }
        return !stopped
    }

    fun finish() {
        val t = track ?: return
        try {
            if (!stopped) {
                t.stop()
            }
        } catch (_: Exception) {
        }
        release()
    }

    fun stop() {
        stopped = true
        val t = track
        track = null
        if (t != null) {
            try {
                t.pause()
                t.flush()
                t.stop()
            } catch (_: Exception) {
            }
            try {
                t.release()
            } catch (_: Exception) {
            }
        }
    }

    private fun release() {
        val t = track
        track = null
        if (t != null) {
            try {
                t.release()
            } catch (_: Exception) {
            }
        }
    }
}
