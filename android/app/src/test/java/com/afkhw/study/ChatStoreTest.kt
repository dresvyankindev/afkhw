package com.afkhw.study

import com.afkhw.study.agent.AgentMsg
import com.afkhw.study.agent.AssistantMsg
import com.afkhw.study.agent.ToolCall
import com.afkhw.study.agent.ToolResultMsg
import com.afkhw.study.agent.UserMsg
import com.afkhw.study.data.ChatArchive
import com.afkhw.study.data.ChatStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ChatStoreTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private fun sample(question: String): List<AgentMsg> = listOf(
        UserMsg(question),
        AssistantMsg(text = "", toolCalls = listOf(ToolCall("call_1", "get_homework", "{}"))),
        ToolResultMsg(callId = "call_1", name = "get_homework", content = "{\"ok\":true}"),
        AssistantMsg(text = "Завтра: алгебра — №12."),
    )

    @Test
    fun `save and load keeps active conversation`() {
        val file = File(tmp.root, "chats.json")
        val store = ChatStore(file)
        val msgs = sample("Что задали на завтра?")
        val archive = ChatArchive().withActiveMessages(msgs, 1000L) { "c1" }
        store.save(archive)

        val loaded = ChatStore(file).load()
        assertEquals("c1", loaded.activeId)
        assertEquals(msgs, loaded.activeMessages)
        assertEquals("Что задали на завтра?", loaded.active?.title)
        assertEquals(1, loaded.conversations.size)
    }

    @Test
    fun `new chat archives previous and keeps both in history`() {
        var now = 1000L
        var counter = 0
        var archive = ChatArchive()
        archive = archive.withActiveMessages(sample("Первый вопрос"), now) { "c${++counter}" }
        archive = archive.startNew()
        assertNull(archive.active)
        archive = archive.withActiveMessages(sample("Второй вопрос"), ++now) { "c${++counter}" }

        assertEquals("c2", archive.activeId)
        assertEquals(2, archive.history.size)
        assertEquals(listOf("Второй вопрос", "Первый вопрос"), archive.history.map { it.title })

        val reopened = archive.open("c1")
        assertEquals("c1", reopened.activeId)
        assertEquals("Первый вопрос", reopened.activeMessages.first().let { (it as UserMsg).text })
    }

    @Test
    fun `title is first line trimmed and truncated`() {
        val long = "Очень длинный вопрос ".repeat(5)
        assertEquals(ChatArchive.TITLE_MAX, ChatArchive.titleFrom(listOf(UserMsg("\n\n  $long"))).length)
        assertTrue(ChatArchive.titleFrom(listOf(UserMsg("a\nb"))).startsWith("a"))
        assertEquals("Диалог", ChatArchive.titleFrom(emptyList()))
    }

    @Test
    fun `delete removes conversation and resets active`() {
        val archive = ChatArchive()
            .withActiveMessages(sample("Q1"), 1L) { "a" }
            .withActiveMessages(sample("Q1"), 2L) { "a" }
        val b = archive.startNew().withActiveMessages(sample("Q2"), 3L) { "b" }
        val deleted = b.delete("b")
        assertEquals(1, deleted.conversations.size)
        assertNull(deleted.activeId)
        assertEquals(listOf("a"), deleted.history.map { it.id })
    }

    @Test
    fun `empty messages do not create conversation`() {
        val archive = ChatArchive().withActiveMessages(emptyList(), 1L) { "x" }
        assertTrue(archive.conversations.isEmpty())
        assertNull(archive.activeId)
    }

    @Test
    fun `legacy chat json is migrated`() {
        val dir = tmp.root
        File(dir, "chat.json").writeText(
            """[{"type":"user","text":"Старый вопрос"},{"type":"assistant","text":"Старый ответ"}]"""
        )
        val store = ChatStore(File(dir, "chats.json"))
        val loaded = store.load()
        assertEquals(1, loaded.conversations.size)
        assertEquals("Старый вопрос", loaded.active?.title)
        assertEquals(2, loaded.activeMessages.size)
    }

    @Test
    fun `corrupted file does not crash`() {
        val file = File(tmp.root, "chats.json")
        file.writeText("{ not json at all ][")
        val loaded = ChatStore(file).load()
        assertTrue(loaded.conversations.isEmpty())

        // и после этого сохранение снова работает
        val archive = ChatArchive().withActiveMessages(sample("После сбоя"), 5L) { "z" }
        ChatStore(file).save(archive)
        assertEquals("z", ChatStore(file).load().activeId)
        assertTrue(file.readText().contains("После сбоя"))
    }

    @Test
    fun `load missing file returns empty archive`() {
        val loaded = ChatStore(File(tmp.root, "nope.json")).load()
        assertNotNull(loaded)
        assertTrue(loaded.conversations.isEmpty())
        assertNull(loaded.activeId)
    }
}
