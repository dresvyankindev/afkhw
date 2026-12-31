package com.afkhw.study.agent

import com.afkhw.study.data.EposDefaults
import com.afkhw.study.data.arrOrEmpty
import com.afkhw.study.data.str
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer

class AttachmentPayloadTest {
    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer().also { it.start() }
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun ok(body: String) = MockResponse().setResponseCode(200).setHeader("Content-Type", "application/json").setBody(body)

    @Test
    fun `openai sends prepared text and image data url`() = runTest {
        server.enqueue(ok("""{"choices":[{"message":{"role":"assistant","content":"Вижу кота."}}]}"""))
        val client = OpenAiClient(server.url("/v1").toString().trimEnd('/'), "k", "gpt-4o-mini", EposDefaults.httpClient())
        val msg = UserMsg("Что на фото?", images = listOf(ImagePart("image/png", "AAAA")), preparedText = "Что на фото?\n\n[Вложение «a.txt»]\nтекст")
        val reply = client.chat(listOf(msg), emptyList())
        assertEquals("Вижу кота.", reply.text)

        val body = Json.parseToJsonElement(server.takeRequest().body.readUtf8()) as JsonObject
        val m = body["messages"].arrOrEmpty()[0] as JsonObject
        assertEquals("user", m.str("role"))
        val content = m["content"] as JsonArray
        assertEquals(2, content.size)
        val textPart = content[0] as JsonObject
        assertEquals("text", textPart.str("type"))
        assertTrue(textPart.str("text")!!.contains("текст"))
        val imgPart = content[1] as JsonObject
        assertEquals("image_url", imgPart.str("type"))
        assertEquals("data:image/png;base64,AAAA", (imgPart["image_url"] as JsonObject).str("url"))
    }

    @Test
    fun `openai keeps plain string content without images`() = runTest {
        server.enqueue(ok("""{"choices":[{"message":{"role":"assistant","content":"ok"}}]}"""))
        val client = OpenAiClient(server.url("/v1").toString().trimEnd('/'), "k", "gpt-4o-mini", EposDefaults.httpClient())
        client.chat(listOf(UserMsg("просто текст", preparedText = "подготовленный текст")), emptyList())
        val body = Json.parseToJsonElement(server.takeRequest().body.readUtf8()) as JsonObject
        val m = body["messages"].arrOrEmpty()[0] as JsonObject
        assertEquals("подготовленный текст", m.str("content"))
    }

    @Test
    fun `anthropic sends text and image blocks`() = runTest {
        server.enqueue(ok("""{"content":[{"type":"text","text":"Ответ"}]}"""))
        val client = AnthropicClient(server.url("/").toString(), "k", "claude-sonnet-5-6", EposDefaults.httpClient())
        val history = listOf<AgentMsg>(
            UserMsg("Реши", images = listOf(ImagePart("image/jpeg", "BBBB")), preparedText = "Реши\n\n[Вложение «a.txt»]\nусловие"),
            AssistantMsg("хорошо"),
            UserMsg("и ещё"),
        )
        val reply = client.chat(history, emptyList())
        assertEquals("Ответ", reply.text)

        val body = Json.parseToJsonElement(server.takeRequest().body.readUtf8()) as JsonObject
        val msgs = body["messages"].arrOrEmpty()
        val first = (msgs[0] as JsonObject)["content"] as JsonArray
        assertEquals("text", (first[0] as JsonObject).str("type"))
        assertTrue((first[0] as JsonObject).str("text")!!.contains("условие"))
        val img = first[1] as JsonObject
        assertEquals("image", img.str("type"))
        val src = img["source"] as JsonObject
        assertEquals("base64", src.str("type"))
        assertEquals("image/jpeg", src.str("media_type"))
        assertEquals("BBBB", src.str("data"))
    }

    @Test
    fun `anthropic image-only message gets no empty text block`() = runTest {
        server.enqueue(ok("""{"content":[{"type":"text","text":"ok"}]}"""))
        val client = AnthropicClient(server.url("/").toString(), "k", "m", EposDefaults.httpClient())
        client.chat(listOf(UserMsg("", images = listOf(ImagePart("image/png", "CCCC")))), emptyList())
        val body = Json.parseToJsonElement(server.takeRequest().body.readUtf8()) as JsonObject
        val first = ((body["messages"].arrOrEmpty()[0] as JsonObject)["content"] as JsonArray)
        assertEquals(1, first.size)
        assertEquals("image", (first[0] as JsonObject).str("type"))
    }

    @Test
    fun `user message attachments survive serialization`() {
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; explicitNulls = false }
        val msg: AgentMsg = UserMsg(
            "вопрос",
            listOf(ChatAttachment("id1", "a.txt", "text/plain", 10)),
            preparedText = "не сохраняется",
            images = listOf(ImagePart("image/png", "AAAA")),
        )
        val encoded = json.encodeToString(AgentMsg.serializer(), msg)
        assertTrue(encoded.contains("a.txt"))
        assertTrue(!encoded.contains("не сохраняется"))
        assertTrue(!encoded.contains("AAAA"))
        val decoded = json.decodeFromString(AgentMsg.serializer(), encoded) as UserMsg
        assertEquals(listOf(ChatAttachment("id1", "a.txt", "text/plain", 10)), decoded.attachments)
        assertEquals(null, decoded.preparedText)
        assertTrue(decoded.images.isEmpty())
        // старый формат без attachments читается
        val old = json.decodeFromString(AgentMsg.serializer(), """{"type":"user","text":"привет"}""") as UserMsg
        assertEquals("привет", old.text)
        assertTrue(old.attachments.isEmpty())
        assertTrue(JsonPrimitive("x").content == "x")
    }
}
