package com.afkhw.study.agent

import com.afkhw.study.docs.DocxWriter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.Base64

class AttachmentPreparerTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private fun save(name: String, bytes: ByteArray): File = File(tmp.root, name).apply { writeBytes(bytes) }

    @Test
    fun `text file content is appended to prepared text`() {
        val f = save("notes.txt", "Условие: 2+2=?".toByteArray())
        val att = ChatAttachment(id = "a1", name = "notes.txt", mime = "text/plain", size = f.length())
        val prepared = AttachmentPreparer.prepare(UserMsg("Реши задачу", listOf(att))) { if (it.id == "a1") f else null }
        assertEquals("Реши задачу", prepared.text)
        val text = prepared.preparedText!!
        assertTrue(text.startsWith("Реши задачу"))
        assertTrue(text.contains("[Вложение «notes.txt»]"))
        assertTrue(text.contains("Условие: 2+2=?"))
        assertTrue(prepared.images.isEmpty())
    }

    @Test
    fun `image attachment goes to images base64`() {
        val bytes = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 1, 2, 3)
        val f = save("photo.png", bytes)
        val att = ChatAttachment(id = "img", name = "photo.png", mime = "image/png", size = f.length())
        val prepared = AttachmentPreparer.prepare(UserMsg("Что на фото?", listOf(att))) { f }
        assertEquals(1, prepared.images.size)
        assertEquals("image/png", prepared.images[0].mime)
        assertTrue(bytes.contentEquals(Base64.getDecoder().decode(prepared.images[0].base64)))
        assertFalse(prepared.preparedText!!.contains("photo.png"))
    }

    @Test
    fun `docx attachment text extracted`() {
        val docx = DocxWriter.build("# Тема\n\nТекст реферата")
        val f = save("ref.docx", docx)
        val att = ChatAttachment(id = "d", name = "ref.docx", mime = "", size = f.length())
        val prepared = AttachmentPreparer.prepare(UserMsg("", listOf(att))) { f }
        assertTrue(prepared.preparedText!!.contains("Текст реферата"))
    }

    @Test
    fun `missing file and unsupported image produce notes`() {
        val png = save("x.bmp", byteArrayOf(1, 2, 3))
        val att = ChatAttachment(id = "b", name = "x.bmp", mime = "image/bmp", size = 3)
        val missing = ChatAttachment(id = "m", name = "gone.txt", mime = "text/plain", size = 10)
        val prepared = AttachmentPreparer.prepare(UserMsg("Смотри", listOf(att, missing))) { if (it.id == "b") png else null }
        assertTrue(prepared.preparedText!!.contains("недоступно"))
        assertTrue(prepared.preparedText!!.contains("формат не поддерживается"))
        assertTrue(prepared.images.isEmpty())
    }

    @Test
    fun `prepareAll replaces user messages in place and skips plain messages`() {
        val f = save("a.md", "**жирный** текст".toByteArray())
        val att = ChatAttachment(id = "a", name = "a.md", mime = "text/markdown", size = f.length())
        val plain = UserMsg("Без файлов")
        val history = mutableListOf<AgentMsg>(SystemMsg("sys"), plain, UserMsg("С файлом", listOf(att)), AssistantMsg("ок"))
        AttachmentPreparer.prepareAll(history) { f }
        assertEquals("sys", (history[0] as SystemMsg).text)
        assertEquals(plain, history[1])
        val prepared = history[2] as UserMsg
        assertTrue(prepared.preparedText!!.contains("**жирный** текст"))
        assertEquals("ок", (history[3] as AssistantMsg).text)
    }

    @Test
    fun `large image is rejected with note`() {
        val big = ByteArray(AttachmentPreparer.MAX_IMAGE_BYTES + 1)
        val f = save("big.jpg", big)
        val att = ChatAttachment(id = "big", name = "big.jpg", mime = "image/jpeg", size = big.size.toLong())
        val prepared = AttachmentPreparer.prepare(UserMsg("", listOf(att))) { f }
        assertTrue(prepared.images.isEmpty())
        assertTrue(prepared.preparedText!!.contains("слишком большое"))
    }
}
