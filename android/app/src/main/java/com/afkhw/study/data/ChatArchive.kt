package com.afkhw.study.data

import com.afkhw.study.agent.AgentMsg
import com.afkhw.study.agent.UserMsg
import kotlinx.serialization.Serializable

/** Один сохранённый диалог с агентом. */
@Serializable
data class Conversation(
    val id: String,
    val title: String,
    val createdAt: Long,
    val updatedAt: Long,
    val messages: List<AgentMsg> = emptyList(),
)

/** Вся история чатов: список диалогов + id активного. */
@Serializable
data class ChatArchive(
    val activeId: String? = null,
    val conversations: List<Conversation> = emptyList(),
) {
    val active: Conversation? get() = conversations.firstOrNull { it.id == activeId }

    val activeMessages: List<AgentMsg> get() = active?.messages ?: emptyList()

    /** Для списка истории: непустые диалоги, сначала самые свежие. */
    val history: List<Conversation>
        get() = conversations.filter { it.messages.any { m -> m is UserMsg } }.sortedByDescending { it.updatedAt }

    /** Записать сообщения в активный диалог (или создать новый, если активного нет). */
    fun withActiveMessages(messages: List<AgentMsg>, now: Long, newId: () -> String): ChatArchive {
        if (messages.isEmpty()) return this
        val cur = active
        val conv = if (cur == null) {
            Conversation(id = newId(), title = titleFrom(messages), createdAt = now, updatedAt = now, messages = messages)
        } else {
            cur.copy(messages = messages, updatedAt = now, title = cur.title.ifBlank { titleFrom(messages) })
        }
        val list = if (cur == null) listOf(conv) + conversations else conversations.map { if (it.id == conv.id) conv else it }
        return ChatArchive(activeId = conv.id, conversations = list)
    }

    /** Начать новый чат; текущий остаётся в истории. */
    fun startNew(): ChatArchive = copy(activeId = null)

    fun open(id: String): ChatArchive = if (conversations.any { it.id == id }) copy(activeId = id) else this

    fun delete(id: String): ChatArchive =
        copy(conversations = conversations.filterNot { it.id == id }, activeId = if (activeId == id) null else activeId)

    companion object {
        const val TITLE_MAX = 44

        /** Заголовок диалога — первая строка первого вопроса пользователя. */
        fun titleFrom(messages: List<AgentMsg>): String {
            val first = messages.firstOrNull { it is UserMsg } as? UserMsg ?: return "Диалог"
            val line = first.text.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() }.orEmpty()
            if (line.isEmpty()) return "Диалог"
            return if (line.length > TITLE_MAX) line.take(TITLE_MAX - 1).trimEnd() + "…" else line
        }
    }
}
