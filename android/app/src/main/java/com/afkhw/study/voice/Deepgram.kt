package com.afkhw.study.voice

import com.afkhw.study.data.arrOrEmpty
import com.afkhw.study.data.objOrNull
import com.afkhw.study.data.str
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException

/** Ошибка голосового ввода с понятным пользователю текстом. */
class DeepgramException(message: String) : Exception(message)

/**
 * Голосовой ввод через Deepgram Speech-to-Text (pre-recorded API).
 * Запись отправляется одним WAV-файлом: POST https://api.deepgram.com/v1/listen с заголовком Authorization: Token <ключ>.
 * Ключ хранится зашифрованным на устройстве, аудио никуда больше не уходит.
 */
object Deepgram {
    const val ENDPOINT = "https://api.deepgram.com/v1/listen"
    const val MODEL = "nova-2"
    const val LANGUAGE = "ru"
    const val SAMPLE_RATE = 16000

    fun url(model: String = MODEL, language: String = LANGUAGE, endpoint: String = ENDPOINT): String =
        "$endpoint?model=$model&language=$language&smart_format=true&punctuate=true"

    /** WAV (RIFF, PCM 16 бит, моно) из сырого PCM-потока. */
    fun wav(pcm: ByteArray, sampleRate: Int = SAMPLE_RATE): ByteArray {
        val out = ByteArray(44 + pcm.size)
        fun putAscii(offset: Int, s: String) { for (k in s.indices) out[offset + k] = s[k].code.toByte() }
        fun putIntLe(offset: Int, v: Int) {
            out[offset] = (v and 0xFF).toByte()
            out[offset + 1] = (v shr 8 and 0xFF).toByte()
            out[offset + 2] = (v shr 16 and 0xFF).toByte()
            out[offset + 3] = (v shr 24 and 0xFF).toByte()
        }
        val channels = 1
        val bits = 16
        val byteRate = sampleRate * channels * bits / 8
        val blockAlign = channels * bits / 8
        putAscii(0, "RIFF")
        putIntLe(4, 36 + pcm.size)
        putAscii(8, "WAVE")
        putAscii(12, "fmt ")
        putIntLe(16, 16)
        out[20] = 1 // PCM
        out[21] = 0
        out[22] = channels.toByte(); out[23] = 0
        putIntLe(24, sampleRate)
        putIntLe(28, byteRate)
        out[32] = blockAlign.toByte(); out[33] = 0
        out[34] = bits.toByte(); out[35] = 0
        putAscii(36, "data")
        putIntLe(40, pcm.size)
        System.arraycopy(pcm, 0, out, 44, pcm.size)
        return out
    }

    /** Достаёт текст из ответа Deepgram: results.channels[0].alternatives[0].transcript. */
    fun parseTranscript(json: String): String? {
        val root = runCatching { Json.parseToJsonElement(json) as? JsonObject }.getOrNull() ?: return null
        val alt = root["results"].objOrNull()?.get("channels").arrOrEmpty().firstOrNull().objOrNull()
            ?.get("alternatives").arrOrEmpty().firstOrNull().objOrNull()
        return alt?.str("transcript")
    }

    private fun errorMessage(text: String): String? {
        val root = runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: return null
        return root.str("errmsg") ?: root.str("message") ?: (root["error"] as? JsonObject)?.str("message")
    }

    /** Распознаёт русскую речь из WAV. Возвращает текст (может быть пустым, если ничего не распознано). */
    suspend fun transcribe(http: OkHttpClient, apiKey: String, wav: ByteArray, endpoint: String = ENDPOINT): String = withContext(Dispatchers.IO) {
        val key = apiKey.trim()
        if (key.isEmpty()) throw DeepgramException("Сначала укажи ключ Deepgram в Настройках → Голосовой ввод")
        val request = Request.Builder()
            .url(url(endpoint = endpoint))
            .header("Authorization", "Token $key")
            .header("Accept", "application/json")
            .post(wav.toRequestBody("audio/wav".toMediaType()))
            .build()
        val code: Int
        val text: String
        try {
            http.newCall(request).execute().use { resp ->
                code = resp.code
                text = resp.body?.string().orEmpty()
            }
        } catch (e: IOException) {
            throw DeepgramException("Нет связи с Deepgram: ${e.message ?: e.javaClass.simpleName}")
        }
        when (code) {
            200, 201 -> parseTranscript(text)?.trim().orEmpty()
            401, 403 -> throw DeepgramException("Deepgram не принял ключ ($code). Проверь ключ в Настройках → Голосовой ввод.")
            429 -> throw DeepgramException("Deepgram: превышен лимит запросов (429). Подожди немного и попробуй снова.")
            else -> {
                val msg = errorMessage(text)?.takeIf { it.isNotBlank() } ?: text.take(200)
                throw DeepgramException("Ошибка Deepgram ($code): $msg")
            }
        }
    }
}
