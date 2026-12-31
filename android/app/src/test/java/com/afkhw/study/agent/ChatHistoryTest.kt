package com.afkhw.study.agent

import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** История чата должна переживать перезапуск приложения: сериализация туда-обратно. */
class ChatHistoryTest {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; explicitNulls = false }

    private val sample: List<AgentMsg> = listOf(
        UserMsg("Привет! Что задали на завтра?"),
        AssistantMsg(
            text = "",
            toolCalls = listOf(ToolCall("call_1", "get_homework", """{"from":"2026-12-30","to":"2026-12-30"}""")),
        ),
        ToolResultMsg("call_1", "get_homework", """{"days":[{"date":"2026-12-30","items":[{"subject":"Алгебра","text":"№ 12"}]}]}"""),
        AssistantMsg(text = "На завтра:\n- **Алгебра** — № 12\nСсылка: https://example.com/hw"),
        UserMsg("Спасибо!\nВторая строка со скобками (тест) и \"кавычками\""),
        AssistantMsg(text = "Пожалуйста 🙂"),
    )

    @Test
    fun `chat messages round trip through json`() {
        val encoded = json.encodeToString(ListSerializer(AgentMsg.serializer()), sample)
        val decoded = json.decodeFromString(ListSerializer(AgentMsg.serializer()), encoded)
        assertEquals(sample, decoded)
    }

    @Test
    fun `encoded chat uses type discriminator`() {
        val encoded = json.encodeToString(ListSerializer(AgentMsg.serializer()), sample)
        assertTrue(encoded.contains("\"type\":\"user\""))
        assertTrue(encoded.contains("\"type\":\"assistant\""))
        assertTrue(encoded.contains("\"type\":\"tool\""))
        assertTrue(encoded.contains("\"toolCalls\""))
    }

    @Test
    fun `empty chat round trips`() {
        val encoded = json.encodeToString(ListSerializer(AgentMsg.serializer()), emptyList<AgentMsg>())
        val decoded = json.decodeFromString(ListSerializer(AgentMsg.serializer()), encoded)
        assertEquals(emptyList<AgentMsg>(), decoded)
    }
}
