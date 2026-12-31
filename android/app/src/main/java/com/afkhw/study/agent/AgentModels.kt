package com.afkhw.study.agent

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlinx.serialization.json.JsonObject

/** Файл, прикреплённый пользователем к сообщению в чате (сам файл лежит в filesDir/chat-files/<id>). */
@Serializable
data class ChatAttachment(
    val id: String,
    val name: String,
    val mime: String = "",
    val size: Long = 0,
)

/** Картинка для vision-модели (base64 без префикса data:). Заполняется на лету, не сохраняется. */
class ImagePart(val mime: String, val base64: String)

/** Сообщение диалога с ИИ в нейтральном (не привязанном к провайдеру) виде. */
@Serializable
sealed interface AgentMsg

@Serializable
@SerialName("system")
data class SystemMsg(val text: String) : AgentMsg

@Serializable
@SerialName("user")
data class UserMsg(
    val text: String,
    val attachments: List<ChatAttachment> = emptyList(),
    /** Текст + извлечённый текст вложений; готовится перед запросом к модели. */
    @Transient val preparedText: String? = null,
    /** Изображения-вложения для vision-моделей; готовятся перед запросом. */
    @Transient val images: List<ImagePart> = emptyList(),
) : AgentMsg

@Serializable
@SerialName("assistant")
data class AssistantMsg(val text: String = "", val toolCalls: List<ToolCall> = emptyList()) : AgentMsg

@Serializable
@SerialName("tool")
data class ToolResultMsg(
    val callId: String,
    val name: String,
    val content: String,
    /** Картинки из результата инструмента (например, скан страницы учебника). В историю не сохраняются. */
    @Transient val images: List<ImagePart> = emptyList(),
) : AgentMsg

@Serializable
data class ToolCall(val id: String, val name: String, val arguments: String = "{}")

/** Описание инструмента для модели (JSON Schema параметров). */
class ToolDef(val name: String, val description: String, val parameters: JsonObject)

@Serializable
enum class ProviderKind(val label: String) {
    OPENAI("OpenAI"),
    ANTHROPIC("Anthropic"),
    CUSTOM("Свой API");

    val defaultBaseUrl: String
        get() = when (this) {
            OPENAI -> "https://api.openai.com/v1"
            ANTHROPIC -> "https://api.anthropic.com"
            CUSTOM -> ""
        }

    val basePlaceholder: String
        get() = when (this) {
            OPENAI -> "https://api.openai.com/v1"
            ANTHROPIC -> "https://api.anthropic.com"
            CUSTOM -> "https://openrouter.ai/api/v1"
        }

    val hint: String
        get() = when (this) {
            OPENAI -> "Ключ с platform.openai.com. Список моделей загрузится автоматически."
            ANTHROPIC -> "Ключ с console.anthropic.com. Список моделей загрузится автоматически."
            CUSTOM -> "Любой OpenAI-совместимый API: OpenRouter, DeepSeek, Ollama, LM Studio и т. п. Укажите адрес до /v1."
        }
}

/** Настройки одного провайдера (без API-ключа — ключ хранится зашифрованным отдельно). */
@Serializable
data class ProviderConfig(
    val kind: ProviderKind = ProviderKind.OPENAI,
    val baseUrl: String = "",
    val model: String = "",
    val models: List<String> = emptyList(),
) {
    val effectiveBaseUrl: String get() = baseUrl.trim().ifEmpty { kind.defaultBaseUrl }
}

interface LlmClient {
    suspend fun chat(messages: List<AgentMsg>, tools: List<ToolDef>): AssistantMsg
    suspend fun listModels(): List<String>
}

/** Веб-инструменты агента: поиск и чтение страницы/файла по ссылке. */
interface WebHost {
    suspend fun search(query: String, maxResults: Int): String
    suspend fun readUrl(url: String): String
}

/** Чтение вложения из домашнего задания ЭПОС (по id или по ссылке). */
interface HomeworkFileHost {
    suspend fun readAttachment(id: Long?, url: String?, name: String?): String
}

/** Создание документов (docx, pdf, pptx, xlsx, csv, …). Возвращает JSON-результат для инструмента. */
interface DocHost {
    fun createDocument(title: String, format: String, content: String): String
    fun createPresentation(title: String, slides: List<com.afkhw.study.docs.SlideSpec>): String
    fun createSpreadsheet(title: String, format: String, rows: List<List<String>>): String
}

/** Результат инструмента: текст (обычно JSON) и, возможно, изображения для vision-моделей. */
data class ToolResult(val content: String, val images: List<ImagePart> = emptyList())

/** Библиотека учебников, загруженных пользователем (PDF). */
interface BooksHost {
    suspend fun listTextbooks(): String

    /** Читает страницы учебника: page — печатная страница, count — сколько подряд. */
    suspend fun readTextbook(book: String, page: Int, count: Int, vision: Boolean): ToolResult
    suspend fun searchTextbook(book: String, query: String, maxHits: Int): String
}

/**
 * Грубая эвристика: поддерживает ли модель изображения (vision).
 * Нужна, чтобы не отправлять картинки сканов страниц текстовым моделям (API вернул бы ошибку).
 */
object VisionSupport {
    private val known = listOf(
        "gpt-4o", "gpt-4.1", "gpt-4.5", "gpt-5", "chatgpt-4o", "o1", "o3", "o4",
        "claude", "gemini", "vision", "-vl", "_vl", "llava", "pixtral", "grok-2v", "grok-2-vision", "grok-3", "grok-4",
        "glm-4v", "internvl", "minicpm-v", "phi-3.5-vision", "phi-4-multimodal",
    )

    fun modelSupportsVision(model: String): Boolean {
        val m = model.trim().lowercase()
        if (m.isEmpty()) return false
        return known.any { m.contains(it) }
    }
}

class LlmException(message: String, val status: Int = 0, val kind: String = KIND_ERROR) : Exception(message) {
    companion object {
        const val KIND_ERROR = "error"
        const val KIND_NETWORK = "network"
    }
}

object LlmClients {
    fun create(
        config: ProviderConfig,
        apiKey: String,
        http: okhttp3.OkHttpClient,
    ): LlmClient = when (config.kind) {
        ProviderKind.ANTHROPIC -> AnthropicClient(config.effectiveBaseUrl, apiKey, config.model, http)
        else -> OpenAiClient(config.effectiveBaseUrl, apiKey, config.model, http)
    }
}
