package com.afkhw.study.voice

import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class DeepgramTest {
    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer().also { it.start() }
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun leInt(b: ByteArray, off: Int): Int =
        (b[off].toInt() and 0xFF) or ((b[off + 1].toInt() and 0xFF) shl 8) or
            ((b[off + 2].toInt() and 0xFF) shl 16) or ((b[off + 3].toInt() and 0xFF) shl 24)

    private fun leShort(b: ByteArray, off: Int): Int =
        (b[off].toInt() and 0xFF) or ((b[off + 1].toInt() and 0xFF) shl 8)

    private fun ascii(b: ByteArray, off: Int, len: Int) = String(b, off, len, Charsets.US_ASCII)

    private fun endpoint() = server.url("/v1/listen").toString()

    private suspend fun failure(block: suspend () -> Unit): DeepgramException {
        try {
            block()
        } catch (e: DeepgramException) {
            return e
        }
        throw AssertionError("Ожидалось исключение DeepgramException")
    }

    @Test
    fun `url contains model language and formatting flags`() {
        assertEquals(
            "https://api.deepgram.com/v1/listen?model=nova-2&language=ru&smart_format=true&punctuate=true",
            Deepgram.url(),
        )
        assertTrue(Deepgram.url(model = "nova-3", language = "en").contains("model=nova-3&language=en"))
        assertTrue(Deepgram.url(endpoint = "http://localhost:1/listen").startsWith("http://localhost:1/listen?model=nova-2"))
    }

    @Test
    fun `wav builds valid 16 bit mono header`() {
        val pcm = byteArrayOf(1, 2, 3, 4)
        val wav = Deepgram.wav(pcm)
        assertEquals(48, wav.size)
        assertEquals("RIFF", ascii(wav, 0, 4))
        assertEquals(40, leInt(wav, 4))
        assertEquals("WAVE", ascii(wav, 8, 4))
        assertEquals("fmt ", ascii(wav, 12, 4))
        assertEquals(16, leInt(wav, 16))
        assertEquals(1, leShort(wav, 20))
        assertEquals(1, leShort(wav, 22))
        assertEquals(16000, leInt(wav, 24))
        assertEquals(32000, leInt(wav, 28))
        assertEquals(2, leShort(wav, 32))
        assertEquals(16, leShort(wav, 34))
        assertEquals("data", ascii(wav, 36, 4))
        assertEquals(4, leInt(wav, 40))
        assertArrayEquals(pcm, wav.copyOfRange(44, 48))

        val wav8 = Deepgram.wav(ByteArray(100), sampleRate = 8000)
        assertEquals(144, wav8.size)
        assertEquals(8000, leInt(wav8, 24))
        assertEquals(16000, leInt(wav8, 28))
        assertEquals(100, leInt(wav8, 40))
    }

    @Test
    fun `parseTranscript extracts text and tolerates bad json`() {
        val ok = """{"metadata":{},"results":{"channels":[{"alternatives":[{"transcript":"Привет, мир!","confidence":0.99}]}]}}"""
        assertEquals("Привет, мир!", Deepgram.parseTranscript(ok))
        assertEquals("", Deepgram.parseTranscript("""{"results":{"channels":[{"alternatives":[{"transcript":""}]}]}}"""))
        assertNull(Deepgram.parseTranscript("не json"))
        assertNull(Deepgram.parseTranscript("[]"))
        assertNull(Deepgram.parseTranscript("""{"results":{"channels":[]}}"""))
        assertNull(Deepgram.parseTranscript("""{"results":{}}"""))
        assertNull(Deepgram.parseTranscript(""))
    }

    @Test
    fun `transcribe posts wav with token header and returns transcript`() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(200).setHeader("Content-Type", "application/json")
                .setBody("""{"results":{"channels":[{"alternatives":[{"transcript":"  реши задачу номер пять  "}]}]}}""")
        )
        val pcm = ByteArray(3200) { (it % 7).toByte() }
        val wav = Deepgram.wav(pcm)
        val text = Deepgram.transcribe(OkHttpClient(), "  key123  ", wav, endpoint = endpoint())
        assertEquals("реши задачу номер пять", text)

        val req = server.takeRequest()
        assertEquals("POST", req.method)
        assertEquals("/v1/listen?model=nova-2&language=ru&smart_format=true&punctuate=true", req.path)
        assertEquals("Token key123", req.getHeader("Authorization"))
        assertTrue(req.getHeader("Content-Type")!!.startsWith("audio/wav"))
        assertEquals("application/json", req.getHeader("Accept"))
        assertArrayEquals(wav, req.body.readByteArray())
    }

    @Test
    fun `transcribe returns empty string for empty transcript`() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(201).setHeader("Content-Type", "application/json")
                .setBody("""{"results":{"channels":[{"alternatives":[{"transcript":""}]}]}}""")
        )
        val text = Deepgram.transcribe(OkHttpClient(), "key", Deepgram.wav(ByteArray(10)), endpoint = endpoint())
        assertEquals("", text)
    }

    @Test
    fun `transcribe maps auth errors to message about key`() = runTest {
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"errmsg":"Invalid credentials"}"""))
        val e = failure { Deepgram.transcribe(OkHttpClient(), "bad", Deepgram.wav(ByteArray(10)), endpoint = endpoint()) }
        assertTrue(e.message!!.contains("ключ"))
        assertTrue(e.message!!.contains("401"))

        server.enqueue(MockResponse().setResponseCode(403).setBody("""{"errmsg":"Forbidden"}"""))
        val e2 = failure { Deepgram.transcribe(OkHttpClient(), "bad", Deepgram.wav(ByteArray(10)), endpoint = endpoint()) }
        assertTrue(e2.message!!.contains("403"))
        assertTrue(e2.message!!.contains("ключ"))
    }

    @Test
    fun `transcribe maps rate limit and server errors`() = runTest {
        server.enqueue(MockResponse().setResponseCode(429).setBody("""{"errmsg":"Quota exceeded"}"""))
        val e = failure { Deepgram.transcribe(OkHttpClient(), "key", Deepgram.wav(ByteArray(10)), endpoint = endpoint()) }
        assertTrue(e.message!!.contains("лимит"))
        assertTrue(e.message!!.contains("429"))

        server.enqueue(MockResponse().setResponseCode(500).setBody("""{"errmsg":"Internal boom"}"""))
        val e2 = failure { Deepgram.transcribe(OkHttpClient(), "key", Deepgram.wav(ByteArray(10)), endpoint = endpoint()) }
        assertEquals("Ошибка Deepgram (500): Internal boom", e2.message)

        server.enqueue(MockResponse().setResponseCode(400).setBody("""{"error":{"message":"Bad audio"}}"""))
        val e3 = failure { Deepgram.transcribe(OkHttpClient(), "key", Deepgram.wav(ByteArray(10)), endpoint = endpoint()) }
        assertEquals("Ошибка Deepgram (400): Bad audio", e3.message)

        server.enqueue(MockResponse().setResponseCode(502).setBody("plain gateway error"))
        val e4 = failure { Deepgram.transcribe(OkHttpClient(), "key", Deepgram.wav(ByteArray(10)), endpoint = endpoint()) }
        assertTrue(e4.message!!.contains("502"))
        assertTrue(e4.message!!.contains("plain gateway error"))
    }

    @Test
    fun `transcribe rejects blank key without network`() = runTest {
        val e = failure { Deepgram.transcribe(OkHttpClient(), "   ", Deepgram.wav(ByteArray(10)), endpoint = endpoint()) }
        assertTrue(e.message!!.contains("ключ"))
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `transcribe reports network failure`() = runTest {
        val url = endpoint()
        server.shutdown()
        val e = failure { Deepgram.transcribe(OkHttpClient(), "key", Deepgram.wav(ByteArray(10)), endpoint = url) }
        assertTrue(e.message!!.contains("Нет связи с Deepgram"))
    }
}
