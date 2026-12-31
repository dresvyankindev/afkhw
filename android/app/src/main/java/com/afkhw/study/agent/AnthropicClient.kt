package com.afkhw.study.agent

import com.afkhw.study.data.arrOrEmpty
import com.afkhw.study.data.asStr
import com.afkhw.study.data.objOrNull
import com.afkhw.study.data.str
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.OkHttpClient

/** Клиент Anthropic Messages API (tools, tool_result). */
class AnthropicClient(
    baseUrl: String,
    private val apiKey: String,
    private val model: String,
    private val http: OkHttpClient,
) : LlmClient {

    private val apiRoot: String = run {
        val root = baseUrl.trim().trimEnd('/')
        when {
            root.endsWith("/v1/messages") -> root.removeSuffix("/messages")
            root.endsWith("/v1") -> root
            else -> "$root/v1"
        }
    }

    override suspend fun chat(messages: List<AgentMsg>, tools: List<ToolDef>): AssistantMsg = withContext(Dispatchers.IO) {
        requireKeyAndModel()
        val system = messages.filterIsInstance<SystemMsg>().joinToString("\n\n") { it.text }
        val body = buildJsonObject {
            put("model", model)
            put("max_tokens", 4096)
            if (system.isNotBlank()) put("system", system)
            put("messages", buildMessages(messages))
            if (tools.isNotEmpty()) {
                putJsonArray("tools") {
                    for (t in tools) {
                        addJsonObject {
                            put("name", t.name)
                            put("description", t.description)
                            put("input_schema", t.parameters)
                        }
                    }
                }
            }
        }
        val (code, text) = HttpJson.post(http, "$apiRoot/messages", headers(), body)
        val root = parseJsonObjectOrNull(text)
        if (code !in 200..299) {
            throw LlmException("Ошибка API ($code): ${extractErrorMessage(root, text)}", code)
        }
        val out = StringBuilder()
        val calls = ArrayList<ToolCall>()
        for (block in root?.get("content").arrOrEmpty()) {
            val o = block as? JsonObject ?: continue
            when (o.str("type")) {
                "text" -> out.append(o.str("text") ?: "")
                "tool_use" -> calls.add(
                    ToolCall(
                        id = o.str("id") ?: "toolu_${System.nanoTime()}",
                        name = o.str("name") ?: "",
                        arguments = (o["input"] ?: JsonObject(emptyMap())).toString(),
                    )
                )
            }
        }
        AssistantMsg(text = out.toString().trim(), toolCalls = calls)
    }

    override suspend fun listModels(): List<String> = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) throw LlmException("Сначала укажите API-ключ")
        val (code, text) = HttpJson.get(http, "$apiRoot/models", headers())
        val root = parseJsonObjectOrNull(text)
        if (code !in 200..299) {
            throw LlmException("Ошибка API ($code): ${extractErrorMessage(root, text)}", code)
        }
        root?.get("data").arrOrEmpty().mapNotNull { (it as? JsonObject)?.str("id") }.distinct().sorted()
    }

    private fun requireKeyAndModel() {
        if (apiKey.isBlank()) throw LlmException("Не указан API-ключ. Откройте «Настройки» → «ИИ-агент».")
        if (model.isBlank()) throw LlmException("Не выбрана модель. Откройте «Настройки» → «ИИ-агент».")
    }

    private fun headers(): Map<String, String> = mapOf(
        "x-api-key" to apiKey,
        "anthropic-version" to "2023-06-01",
        "Content-Type" to "application/json",
        "Accept" to "application/json",
    )

    /**
     * Anthropic требует чередования ролей user/assistant, поэтому подряд идущие сообщения
     * одной роли склеиваются в один блок content.
     */
    private fun buildMessages(messages: List<AgentMsg>): JsonArray {
        val turns = ArrayList<Pair<String, MutableList<JsonElement>>>()
        fun push(role: String, block: JsonElement) {
            if (turns.isNotEmpty() && turns.last().first == role) {
                turns.last().second.add(block)
            } else {
                turns.add(role to mutableListOf(block))
            }
        }
        for (m in messages) {
            when (m) {
                is SystemMsg -> Unit
                is UserMsg -> {
                    val text = m.preparedText ?: m.text
                    if (text.isNotBlank() || m.images.isEmpty()) push("user", textBlock(text))
                    for (img in m.images) {
                        push(
                            "user",
                            buildJsonObject {
                                put("type", "image")
                                putJsonObject("source") {
                                    put("type", "base64")
                                    put("media_type", img.mime)
                                    put("data", img.base64)
                                }
                            },
                        )
                    }
                }
                is AssistantMsg -> {
                    if (m.text.isNotBlank()) push("assistant", textBlock(m.text))
                    for (c in m.toolCalls) {
                        val input = runCatching { Json.parseToJsonElement(c.arguments) }.getOrNull() as? JsonObject
                            ?: JsonObject(emptyMap())
                        push(
                            "assistant",
                            buildJsonObject {
                                put("type", "tool_use")
                                put("id", c.id)
                                put("name", c.name)
                                put("input", input)
                            },
                        )
                    }
                }
                is ToolResultMsg -> push(
                    "user",
                    if (m.images.isEmpty()) {
                        buildJsonObject {
                            put("type", "tool_result")
                            put("tool_use_id", m.callId)
                            put("content", m.content)
                        }
                    } else {
                        // Anthropic допускает массив блоков в content tool_result: текст + картинки
                        buildJsonObject {
                            put("type", "tool_result")
                            put("tool_use_id", m.callId)
                            put("content", buildJsonArray {
                                add(textBlock(m.content))
                                for (img in m.images) {
                                    addJsonObject {
                                        put("type", "image")
                                        putJsonObject("source") {
                                            put("type", "base64")
                                            put("media_type", img.mime)
                                            put("data", img.base64)
                                        }
                                    }
                                }
                            })
                        }
                    },
                )
            }
        }
        return buildJsonArray {
            for ((role, blocks) in turns) {
                addJsonObject {
                    put("role", role)
                    put("content", JsonArray(blocks))
                }
            }
        }
    }

    private fun textBlock(text: String): JsonElement = buildJsonObject {
        put("type", "text")
        put("text", text)
    }
}
