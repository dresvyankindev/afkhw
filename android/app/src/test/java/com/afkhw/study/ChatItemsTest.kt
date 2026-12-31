package com.afkhw.study

import com.afkhw.study.agent.AgentMsg
import com.afkhw.study.agent.AssistantMsg
import com.afkhw.study.agent.ChatAttachment
import com.afkhw.study.agent.SystemMsg
import com.afkhw.study.agent.ToolCall
import com.afkhw.study.agent.ToolResultMsg
import com.afkhw.study.agent.UserMsg
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatItemsTest {

    @Test
    fun `history becomes feed with tool details from tool calls`() {
        val history: List<AgentMsg> = listOf(
            SystemMsg("система"),
            UserMsg("Что задали?", listOf(ChatAttachment("a1", "фото.jpg"))),
            AssistantMsg(toolCalls = listOf(ToolCall("c1", "get_homework", """{"from":"2026-12-30","to":"2026-12-31"}"""))),
            ToolResultMsg("c1", "get_homework", """{"days":[{"date":"2026-12-30"}]}"""),
            AssistantMsg(toolCalls = listOf(ToolCall("c2", "web_search", """{"query":"теорема пифагора"}"""))),
            ToolResultMsg("c2", "web_search", """{"results":[]}"""),
            AssistantMsg("Ничего не задали."),
        )
        val items = ChatItems.fromHistory(history)
        assertEquals(4, items.size)
        val user = items[0] as ChatItem.User
        assertEquals("Что задали?", user.text)
        assertEquals(1, user.attachments.size)

        val t1 = items[1] as ChatItem.Tool
        assertEquals("get_homework", t1.name)
        assertEquals("c1", t1.callId)
        assertTrue(t1.text.startsWith("Посмотрел домашние задания"))
        assertTrue(t1.text.contains("2026-12-30 – 2026-12-31"))
        assertTrue(t1.args.contains("\"from\": \"2026-12-30\""))
        assertTrue(t1.result.contains("\"date\": \"2026-12-30\""))

        val t2 = items[2] as ChatItem.Tool
        assertEquals("Поиск в интернете · «теорема пифагора»", t2.text)

        assertEquals(ChatItem.Assistant("Ничего не задали."), items[3])
    }

    @Test
    fun `tool without known call keeps label and raw args missing`() {
        val items = ChatItems.fromHistory(listOf(ToolResultMsg("x", "unknown_tool", "просто текст")))
        val t = items.single() as ChatItem.Tool
        assertEquals("Инструмент: unknown_tool", t.text)
        assertEquals("", t.args)
        assertEquals("просто текст", t.result)
    }

    @Test
    fun `tool result is truncated`() {
        val big = "a".repeat(5000)
        val items = ChatItems.fromHistory(listOf(ToolResultMsg("c", "read_url", big)))
        val t = items.single() as ChatItem.Tool
        assertTrue(t.result.length < 3200)
        assertTrue(t.result.endsWith("симв.)"))
    }

    @Test
    fun `pretty formats json`() {
        val obj = ChatItems.pretty("""{"a":1}""")
        assertTrue(obj.startsWith("{"))
        assertTrue(obj.contains("\"a\": 1"))
        assertTrue(obj.lines().size >= 3)
        val arr = ChatItems.pretty("[1,2]")
        assertTrue(arr.startsWith("[") && arr.trimEnd().endsWith("]"))
        assertTrue(arr.contains("\n"))
        assertEquals("просто текст", ChatItems.pretty("  просто текст "))
        assertEquals("", ChatItems.pretty("   "))
        assertEquals("42", ChatItems.pretty("42"))
    }

    @Test
    fun `shortArgs for different tools`() {
        assertEquals("https://example.com/x", ChatItems.shortArgs("read_url", """{"url":"https://example.com/x"}"""))
        assertEquals("https://example.com/x", ChatItems.shortArgs("read_url", """{"url":"https://example.com/x"}"""))
        assertEquals("Реферат, docx", ChatItems.shortArgs("create_document", """{"title":"Реферат","format":"docx"}"""))
        assertEquals("Алгебра, стр. 120", ChatItems.shortArgs("read_textbook", """{"book":"Алгебра","page":120}"""))
        assertEquals("Алгебра, «Ньютон»", ChatItems.shortArgs("search_textbook", """{"book":"Алгебра","query":"Ньютон"}"""))
        assertEquals("2026-12-30", ChatItems.shortArgs("get_schedule", """{"date":"2026-12-30"}"""))
        assertEquals("", ChatItems.shortArgs("web_search", "{}"))
        assertEquals("", ChatItems.shortArgs("get_tasks", "не json"))
    }

    @Test
    fun `tool labels cover all tools`() {
        assertEquals("Посмотрел расписание", ChatItems.toolLabel("get_schedule"))
        assertEquals("Прочитал страницу учебника", ChatItems.toolLabel("read_textbook"))
        assertEquals("Создал таблицу", ChatItems.toolLabel("create_spreadsheet"))
        assertFalse(ChatItems.toolLabel("make_coffee").isBlank())
    }

    @Test
    fun `empty assistant messages are skipped`() {
        val items = ChatItems.fromHistory(
            listOf(AssistantMsg(toolCalls = listOf(ToolCall("c", "get_tasks", "{}"))), AssistantMsg(""), AssistantMsg("   "), AssistantMsg("Ответ"))
        )
        assertEquals(1, items.size)
        assertEquals(ChatItem.Assistant("Ответ"), items[0])
    }
}
