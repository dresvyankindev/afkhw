package com.afkhw.study

import com.afkhw.study.agent.AgentMsg
import com.afkhw.study.agent.AssistantMsg
import com.afkhw.study.agent.ChatAttachment
import com.afkhw.study.agent.SystemMsg
import com.afkhw.study.agent.ToolResultMsg
import com.afkhw.study.agent.UserMsg
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/** Элемент ленты чата для отображения. Чистый Kotlin — тестируется на JVM. */
sealed interface ChatItem {
    data class User(val text: String, val attachments: List<ChatAttachment> = emptyList()) : ChatItem
    data class Assistant(val text: String) : ChatItem

    /**
     * Действие агента (вызов инструмента).
     * text — короткая подпись («Посмотрел расписание»), name — имя инструмента,
     * args/result — отформатированные аргументы и результат (показываются в раскрывающемся списке).
     */
    data class Tool(
        val text: String,
        val name: String = "",
        val args: String = "",
        val result: String = "",
        val callId: String = "",
    ) : ChatItem

    data class Error(val text: String) : ChatItem
}

/** Преобразование истории сообщений агента в элементы ленты и подписи инструментов. */
object ChatItems {
    const val MAX_TOOL_DETAIL_CHARS = 3000

    private val prettyJson = Json { prettyPrint = true }

    private val earlyToolLabels = mapOf(
        "get_schedule" to "Посмотрел расписание",
        "get_homework" to "Посмотрел домашние задания",
        "get_grades" to "Посмотрел оценки",
        "get_tasks" to "Посмотрел задачи",
        "add_task" to "Добавил задачу",
        "complete_task" to "Отметил задачу",
        "web_search" to "Поиск в интернете",
        "read_url" to "Чтение ссылки",
        "read_homework_file" to "Чтение вложения из ДЗ",
        "create_document" to "Создал документ",
        "create_presentation" to "Создал презентацию",
        "create_spreadsheet" to "Создал таблицу",
        "list_textbooks" to "Посмотрел список учебников",
        "read_textbook" to "Прочитал страницу учебника",
        "search_textbook" to "Поиск по учебнику",
    )

    fun toolLabel(name: String): String = earlyToolLabels[name] ?: "Инструмент: $name"

    /** Краткое описание аргументов вызова для строки действия (например, «1–14» или «алгебра»). */
    fun shortArgs(name: String, arguments: String): String {
        val obj = runCatching { Json.parseToJsonElement(arguments.trim().ifEmpty { "{}" }) as? JsonObject }.getOrNull() ?: return ""
        fun s(k: String) = (obj[k] as? kotlinx.serialization.json.JsonPrimitive)?.takeIf { it.isString }?.content?.trim().orEmpty()
        fun any(k: String) = (obj[k] as? kotlinx.serialization.json.JsonPrimitive)?.content?.trim().orEmpty()
        val parts = ArrayList<String>()
        when (name) {
            "web_search" -> s("query").takeIf { it.isNotEmpty() }?.let { parts.add("«$it»") }
            "read_url" -> s("url").takeIf { it.isNotEmpty() }?.let(parts::add)
            "read_homework_file" -> (s("name").ifEmpty { s("url").ifEmpty { any("id") } }).takeIf { it.isNotEmpty() }?.let(parts::add)
            "create_document", "create_presentation", "create_spreadsheet", "add_task" -> {
                s("title").takeIf { it.isNotEmpty() }?.let(parts::add)
                s("format").takeIf { it.isNotEmpty() }?.let(parts::add)
            }
            "complete_task" -> any("id").takeIf { it.isNotEmpty() }?.let(parts::add)
            "get_schedule", "get_grades", "get_homework" -> {
                val from = s("from"); val to = s("to"); val date = s("date")
                when {
                    date.isNotEmpty() -> parts.add(date)
                    from.isNotEmpty() && to.isNotEmpty() && from != to -> parts.add("$from – $to")
                    from.isNotEmpty() -> parts.add(from)
                    to.isNotEmpty() -> parts.add(to)
                }
            }
            "read_textbook" -> {
                s("book").takeIf { it.isNotEmpty() }?.let(parts::add)
                any("page").takeIf { it.isNotEmpty() }?.let { parts.add("стр. $it") }
            }
            "search_textbook" -> {
                s("book").takeIf { it.isNotEmpty() }?.let(parts::add)
                s("query").takeIf { it.isNotEmpty() }?.let { parts.add("«$it»") }
            }
        }
        return parts.joinToString(", ").take(80)
    }

    /** Красивый JSON (с отступами) или обычный текст, обрезанный до maxChars. */
    fun pretty(text: String, maxChars: Int = MAX_TOOL_DETAIL_CHARS): String {
        val t = text.trim()
        if (t.isEmpty()) return ""
        val formatted = runCatching {
            val el = Json.parseToJsonElement(t)
            if (el is JsonObject || el is JsonArray) prettyJson.encodeToString(JsonElement.serializer(), el) else null
        }.getOrNull() ?: t
        if (formatted.length <= maxChars) return formatted
        return formatted.take(maxChars).trimEnd() + "\n… (ещё ${formatted.length - maxChars} симв.)"
    }

    /**
     * История [AgentMsg] → лента для экрана. Аргументы вызовов инструментов берутся из
     * предшествующих сообщений ассистента (toolCalls), чтобы их можно было показать в раскрытом действии.
     * Вложения и картинки в ленту не попадают.
     */
    fun fromHistory(messages: List<AgentMsg>): List<ChatItem> {
        val argsByCall = HashMap<String, Pair<String, String>>() // callId → (name, arguments)
        val out = ArrayList<ChatItem>()
        for (m in messages) {
            when (m) {
                is SystemMsg -> Unit
                is UserMsg -> out.add(ChatItem.User(m.text, m.attachments))
                is AssistantMsg -> {
                    for (c in m.toolCalls) argsByCall[c.id] = c.name to c.arguments
                    if (m.text.isNotBlank()) out.add(ChatItem.Assistant(m.text))
                }
                is ToolResultMsg -> {
                    val call = argsByCall[m.callId]
                    val args = call?.second.orEmpty()
                    val short = shortArgs(m.name, args)
                    val label = toolLabel(m.name)
                    out.add(
                        ChatItem.Tool(
                            text = if (short.isEmpty()) label else "$label · $short",
                            name = m.name,
                            args = pretty(args),
                            result = pretty(m.content),
                            callId = m.callId,
                        )
                    )
                }
            }
        }
        return out
    }
}
