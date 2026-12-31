package com.afkhw.study.voice

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import java.io.ByteArrayOutputStream

/**
 * Запись голоса с микрофона: PCM 16 бит, моно, 16 кГц (формат Deepgram linear16).
 * Пишет в фоновом потоке в ByteArrayOutputStream. Нужно разрешение RECORD_AUDIO.
 */
class VoiceRecorder {
    private var record: AudioRecord? = null
    private var thread: Thread? = null
    @Volatile
    private var running = false
    private val out = ByteArrayOutputStream()
    @Volatile
    private var startedAt = 0L

    /** Начинает запись. false — микрофон недоступен (нет разрешения, занят) или уже идёт запись. */
    @SuppressLint("MissingPermission")
    fun start(): Boolean {
        if (record != null) return false
        val rate = Deepgram.SAMPLE_RATE
        val minBuf = try {
            AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        } catch (e: Exception) {
            return false
        }
        if (minBuf <= 0) return false
        val rec = try {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                rate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minBuf * 2, 4096),
            )
        } catch (e: Exception) {
            return false
        }
        if (rec.state != AudioRecord.STATE_INITIALIZED) {
            runCatching { rec.release() }
            return false
        }
        out.reset()
        record = rec
        running = true
        startedAt = System.currentTimeMillis()
        try {
            rec.startRecording()
        } catch (e: Exception) {
            running = false
            runCatching { rec.release() }
            record = null
            return false
        }
        thread = Thread {
            val buf = ByteArray(3200)
            try {
                while (running) {
                    val n = rec.read(buf, 0, buf.size)
                    if (n > 0) {
                        synchronized(out) { out.write(buf, 0, n) }
                        // страховка от бесконечной записи (2 минуты)
                        if (out.size() >= MAX_PCM_BYTES) running = false
                    } else if (n < 0) {
                        break
                    }
                }
            } catch (_: Exception) {
                // запись остановлена — выходим
            }
        }.apply {
            name = "afkhw-voice-recorder"
            isDaemon = true
            start()
        }
        return true
    }

    val isRecording: Boolean get() = record != null && running

    /** Останавливает запись и возвращает сырой PCM (16 кГц, моно, 16 бит LE). */
    fun stop(): ByteArray {
        running = false
        runCatching { record?.stop() }
        runCatching { thread?.join(1500) }
        release()
        return synchronized(out) { out.toByteArray() }
    }

    /** Отменяет запись, данные отбрасываются. */
    fun cancel() {
        running = false
        runCatching { record?.stop() }
        runCatching { thread?.join(500) }
        release()
        synchronized(out) { out.reset() }
    }

    private fun release() {
        runCatching { record?.release() }
        record = null
        thread = null
    }

    companion object {
        /** 2 минуты: 16000 Гц × 2 байта × 120 с. */
        const val MAX_PCM_BYTES = 120 * Deepgram.SAMPLE_RATE * 2
    }
}
