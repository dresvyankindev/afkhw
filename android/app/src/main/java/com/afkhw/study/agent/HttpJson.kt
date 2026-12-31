package com.afkhw.study.agent

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException

/** Небольшая обёртка над OkHttp для JSON-запросов к LLM API. */
internal object HttpJson {
    private val JSON_TYPE = "application/json; charset=utf-8".toMediaType()

    fun get(http: OkHttpClient, url: String, headers: Map<String, String>): Pair<Int, String> = execute(
        http,
        Request.Builder().url(url).apply { headers.forEach { (k, v) -> header(k, v) } }.get().build(),
    )

    fun post(http: OkHttpClient, url: String, headers: Map<String, String>, body: JsonElement): Pair<Int, String> = execute(
        http,
        Request.Builder().url(url)
            .apply { headers.forEach { (k, v) -> header(k, v) } }
            .post(body.toString().toRequestBody(JSON_TYPE))
            .build(),
    )

    private fun execute(http: OkHttpClient, request: Request): Pair<Int, String> {
        try {
            http.newCall(request).execute().use { resp ->
                return resp.code to (resp.body?.string() ?: "")
            }
        } catch (e: IOException) {
            throw LlmException("Нет связи с API: ${e.message ?: e.javaClass.simpleName}", 0, LlmException.KIND_NETWORK)
        } catch (e: IllegalArgumentException) {
            throw LlmException("Некорректный адрес API: ${e.message ?: ""}", 0)
        }
    }
}

internal fun parseJsonObjectOrNull(text: String): JsonObject? =
    runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull()

/** Достаёт человекочитаемое сообщение об ошибке из ответа OpenAI- или Anthropic-подобного API. */
internal fun extractErrorMessage(root: JsonObject?, rawText: String): String {
    val err = root?.get("error")
    val msg = when (err) {
        is JsonObject -> err["message"]?.let { if (it is kotlinx.serialization.json.JsonPrimitive) it.content else it.toString() }
        null -> null
        else -> err.toString()
    }
    if (msg != null && msg.isNotBlank()) return msg
    val message = root?.get("message")?.let { runCatching { it.jsonPrimitive.content }.getOrNull() }
    if (!message.isNullOrBlank()) return message
    return rawText.take(300).ifBlank { "пустой ответ" }
}
