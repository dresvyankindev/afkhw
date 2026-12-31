package com.afkhw.study.data

import com.afkhw.study.agent.AgentMsg
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Файловое хранилище истории чатов (чистый Kotlin, без Android API — тестируется на JVM).
 * Основной файл — chats.json. Если его ещё нет, а есть старый chat.json (список сообщений),
 * он автоматически переносится в историю как один диалог.
 */
class ChatStore(private val file: File) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; explicitNulls = false }

    fun load(): ChatArchive {
        if (file.exists()) {
            val loaded = runCatching { json.decodeFromString<ChatArchive>(file.readText()) }.getOrNull()
            if (loaded != null) return loaded
            // файл повреждён — пробуем восстановить из старого формата, иначе начинаем с чистого листа
            return migrateLegacy()
        }
        return migrateLegacy()
    }

    private fun migrateLegacy(): ChatArchive {
        val legacy = File(file.parentFile, LEGACY_NAME)
        if (!legacy.exists() || legacy.absolutePath == file.absolutePath) return ChatArchive()
        val messages = runCatching {
            json.decodeFromString(ListSerializer(AgentMsg.serializer()), legacy.readText())
        }.getOrNull()
        if (messages.isNullOrEmpty()) return ChatArchive()
        val now = System.currentTimeMillis()
        val conv = Conversation(
            id = "legacy",
            title = ChatArchive.titleFrom(messages),
            createdAt = now,
            updatedAt = now,
            messages = messages,
        )
        return ChatArchive(activeId = conv.id, conversations = listOf(conv))
    }

    /** Атомарная запись: сначала во временный файл, потом замена основного. */
    fun save(archive: ChatArchive) {
        runCatching {
            val parent = file.parentFile ?: return
            parent.mkdirs()
            val text = json.encodeToString(archive)
            val tmp = File(parent, file.name + ".tmp")
            tmp.writeText(text)
            if (!tmp.renameTo(file)) {
                file.writeText(text)
                tmp.delete()
            }
        }
    }

    companion object {
        const val LEGACY_NAME = "chat.json"
    }
}
