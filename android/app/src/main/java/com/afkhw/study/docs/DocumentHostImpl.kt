package com.afkhw.study.docs

import android.content.Context
import com.afkhw.study.agent.DocHost
import com.afkhw.study.files.FileOpener
import com.afkhw.study.files.FileSaver
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File
import java.util.UUID

/**
 * Создание документов агентом: генерирует файл, кладёт копию в «Загрузки/AFKHW»
 * и во внутреннюю папку generated/ (для открытия по ссылке afkhw-file://…).
 */
class DocumentHostImpl(context: Context) : DocHost {
    private val app = context.applicationContext
    private val generatedDir = File(app.filesDir, "generated").apply { mkdirs() }

    override fun createDocument(title: String, format: String, content: String): String {
        val fmt = format.trim().lowercase().removePrefix(".")
        val md = content.trim()
        if (md.isEmpty()) return err("Пустое содержимое документа (content)")
        val bytes: ByteArray
        val ext: String
        val mime: String
        when (fmt) {
            "docx", "doc", "word" -> { bytes = DocxWriter.build(md, title); ext = "docx"; mime = FileOpener.mimeForName("a.docx") }
            "pdf" -> { bytes = PdfDocWriter.build(md, title); ext = "pdf"; mime = "application/pdf" }
            "md", "markdown" -> { bytes = (if (title.isNotBlank() && !md.startsWith("# ")) "# $title\n\n$md\n" else "$md\n").toByteArray(); ext = "md"; mime = "text/markdown" }
            "txt", "text" -> { bytes = TextFormat.toPlain(md).toByteArray(); ext = "txt"; mime = "text/plain" }
            "html", "htm" -> { bytes = TextFormat.toHtml(md, title).toByteArray(); ext = "html"; mime = "text/html" }
            "csv" -> { bytes = md.toByteArray(); ext = "csv"; mime = "text/csv" }
            else -> return err("Формат «$format» не поддерживается в create_document. Доступны: docx, pdf, md, txt, html, csv. Для таблиц xlsx используй create_spreadsheet, для презентаций — create_presentation.")
        }
        return saveAndDescribe(title, ext, mime, bytes, fmt)
    }

    override fun createPresentation(title: String, slides: List<SlideSpec>): String {
        if (slides.isEmpty()) return err("Нет слайдов: передай slides — список объектов {title, bullets}")
        val clean = slides.map { s ->
            SlideSpec(
                title = s.title.trim().take(120),
                bullets = s.bullets.map { it.trim() }.filter { it.isNotEmpty() }.take(12).map { if (it.length > 220) it.take(219) + "…" else it },
            )
        }
        val bytes = PptxWriter.build(title, clean)
        return saveAndDescribe(title.ifBlank { "Презентация" }, "pptx", FileOpener.mimeForName("a.pptx"), bytes, "pptx")
    }

    override fun createSpreadsheet(title: String, format: String, rows: List<List<String>>): String {
        val fmt = format.trim().lowercase().removePrefix(".").ifEmpty { "xlsx" }
        if (rows.isEmpty()) return err("Нет данных: передай rows — список строк таблицы")
        val clean = rows.take(500).map { r -> r.take(50).map { cell -> if (cell.length > 300) cell.take(300) else cell } }
        val (bytes, ext, mime) = when (fmt) {
            "csv" -> Triple(CsvWriter.build(clean).toByteArray(), "csv", "text/csv")
            "xlsx", "xls", "excel" -> Triple(XlsxWriter.build(clean, title.ifBlank { "Лист1" }), "xlsx", FileOpener.mimeForName("a.xlsx"))
            else -> return err("Формат «$format» не поддерживается в create_spreadsheet. Доступны: xlsx, csv.")
        }
        return saveAndDescribe(title.ifBlank { "Таблица" }, ext, mime, bytes, fmt)
    }

    private fun saveAndDescribe(title: String, ext: String, mime: String, bytes: ByteArray, format: String): String {
        val base = FileSaver.sanitizeFileName(title.ifBlank { "Документ" }).removeSuffix(".$ext")
        val displayName = "$base.$ext"
        val id = "${UUID.randomUUID().toString().take(8)}.$ext"
        val local = File(generatedDir, id)
        local.writeBytes(bytes)
        val where = runCatching { FileSaver.saveToDownloads(app, displayName, mime, bytes) }.getOrElse { local.absolutePath }
        return buildJsonObject {
            put("ok", true)
            put("title", title)
            put("format", format)
            put("file", displayName)
            put("size", bytes.size)
            put("location", where)
            put("open_url", "afkhw-file://$id")
            put("markdown", "[$displayName](afkhw-file://$id)")
            put("hint", "Файл создан. Обязательно дай пользователю ссылку в ответе: [$displayName](afkhw-file://$id) — по ней файл откроется; копия лежит в $where.")
        }.toString()
    }

    private fun err(message: String): String = buildJsonObject { put("error", message) }.toString()
}
