package com.afkhw.study.files

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream

/** Извлечение текста из офисных форматов (docx / pptx / xlsx — это zip с XML). */
object OoxmlText {
    fun zipEntries(bytes: ByteArray): Map<String, ByteArray> {
        val out = LinkedHashMap<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break
                if (e.isDirectory) continue
                val buf = ByteArrayOutputStream()
                zip.copyTo(buf)
                out[e.name] = buf.toByteArray()
            }
        }
        return out
    }

    fun xmlUnescape(s: String): String {
        if (!s.contains('&')) return s
        return s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")
            .replace("&apos;", "'")
            .replace(Regex("&#x([0-9a-fA-F]+);")) { m -> m.groupValues[1].toIntOrNull(16)?.let { String(Character.toChars(it)) } ?: m.value }
            .replace(Regex("&#([0-9]+);")) { m -> m.groupValues[1].toIntOrNull()?.let { String(Character.toChars(it)) } ?: m.value }
            .replace("&amp;", "&")
    }

    private fun entryText(entries: Map<String, ByteArray>, name: String): String? =
        entries[name]?.toString(Charsets.UTF_8)

    /** word/document.xml: </w:p> → перевод строки, <w:t>…</w:t> → текст. */
    fun docxFromEntries(entries: Map<String, ByteArray>): String? {
        val xml = entryText(entries, "word/document.xml") ?: return null
        return docxXmlToText(xml)
    }

    fun docxXmlToText(xml: String): String {
        val sb = StringBuilder()
        var i = 0
        while (i < xml.length) {
            val lt = xml.indexOf('<', i)
            if (lt < 0) break
            val gt = xml.indexOf('>', lt)
            if (gt < 0) break
            val tag = xml.substring(lt + 1, gt)
            when {
                tag.startsWith("w:t") && (tag.length == 3 || tag[3] == ' ' || tag[3] == '>') -> {
                    val close = xml.indexOf("</w:t>", gt)
                    if (close < 0) break
                    sb.append(xmlUnescape(xml.substring(gt + 1, close)))
                    i = close + 6
                    continue
                }
                tag == "/w:p" || tag.startsWith("/w:p ") -> sb.append('\n')
                tag.startsWith("w:tab ") || tag == "w:tab/" || tag == "w:br/" || tag == "w:br" -> sb.append('\n')
            }
            i = gt + 1
        }
        return sb.toString().lines().joinToString("\n") { it.trimEnd() }.replace(Regex("\n{3,}"), "\n\n").trim()
    }

    /** pptx: слайды по порядку, абзацы через перевод строки. */
    fun pptxFromEntries(entries: Map<String, ByteArray>): String? {
        val slideNames = entries.keys.filter { Regex("^ppt/slides/slide\\d+\\.xml$").matches(it) }
            .sortedBy { Regex("(\\d+)").find(it)?.groupValues?.get(1)?.toIntOrNull() ?: 0 }
        if (slideNames.isEmpty()) return null
        val sb = StringBuilder()
        slideNames.forEachIndexed { idx, name ->
            val xml = entries[name]?.toString(Charsets.UTF_8) ?: return@forEachIndexed
            if (sb.isNotEmpty()) sb.append("\n\n")
            sb.append("Слайд ${idx + 1}\n")
            sb.append(pptxSlideToText(xml))
        }
        return sb.toString().trim()
    }

    private fun pptxSlideToText(xml: String): String {
        val sb = StringBuilder()
        var i = 0
        while (i < xml.length) {
            val lt = xml.indexOf('<', i)
            if (lt < 0) break
            val gt = xml.indexOf('>', lt)
            if (gt < 0) break
            val tag = xml.substring(lt + 1, gt)
            when {
                tag.startsWith("a:t") && (tag.length == 3 || tag[3] == ' ' || tag[3] == '>') -> {
                    val close = xml.indexOf("</a:t>", gt)
                    if (close < 0) break
                    sb.append(xmlUnescape(xml.substring(gt + 1, close)))
                    i = close + 6
                    continue
                }
                tag == "/a:p" -> sb.append('\n')
                tag == "a:br/" || tag == "a:br" -> sb.append('\n')
            }
            i = gt + 1
        }
        return sb.toString().lines().filter { it.isNotBlank() }.joinToString("\n").trim()
    }

    /** xlsx: строки листа через табуляцию (inline-строки и sharedStrings). */
    fun xlsxFromEntries(entries: Map<String, ByteArray>): String? {
        val sheetName = entries.keys.filter { Regex("^xl/worksheets/sheet\\d+\\.xml$").matches(it) }.minOrNull() ?: return null
        val sheet = entries[sheetName]?.toString(Charsets.UTF_8) ?: return null
        val shared: List<String> = entries["xl/sharedStrings.xml"]?.toString(Charsets.UTF_8)?.let { parseSharedStrings(it) } ?: emptyList()
        return xlsxSheetToText(sheet, shared)
    }

    fun parseSharedStrings(xml: String): List<String> {
        val out = ArrayList<String>()
        val siRe = Regex("(?s)<si>(.*?)</si>")
        val tRe = Regex("(?s)<t[^>]*>(.*?)</t>")
        for (m in siRe.findAll(xml)) {
            val sb = StringBuilder()
            for (t in tRe.findAll(m.groupValues[1])) sb.append(xmlUnescape(t.groupValues[1]))
            out.add(sb.toString())
        }
        return out
    }

    fun xlsxSheetToText(sheetXml: String, shared: List<String>): String {
        val rows = ArrayList<String>()
        val rowRe = Regex("(?s)<row[^>]*>(.*?)</row>")
        val cellRe = Regex("(?s)<c\\b([^>]*?)(?:/>|>(.*?)</c>)")
        for (rm in rowRe.findAll(sheetXml)) {
            val cells = ArrayList<String>()
            for (cm in cellRe.findAll(rm.groupValues[1])) {
                val attrs = cm.groupValues[1]
                val body = cm.groupValues[2]
                val value: String
                if (body.isBlank()) {
                    value = ""
                } else {
                    val type = Regex("\\bt=\"([^\"]+)\"").find(attrs)?.groupValues?.get(1)
                    val raw = when (type) {
                        "s" -> Regex("<v>(\\d+)</v>").find(body)?.groupValues?.get(1)?.toIntOrNull()?.let { shared.getOrNull(it) } ?: ""
                        "inlineStr" -> Regex("(?s)<t[^>]*>(.*?)</t>").find(body)?.groupValues?.get(1)?.let { xmlUnescape(it) } ?: ""
                        else -> Regex("<v>(.*?)</v>").find(body)?.groupValues?.get(1)?.let { xmlUnescape(it) } ?: ""
                    }
                    value = raw.replace('\n', ' ').replace('\t', ' ')
                }
                // позиция ячейки по ссылке вида r="B3": пустые ячейки в начале/середине строки сохраняют колонки
                val colRef = Regex("\\br=\"([A-Za-z]+)\\d*\"").find(attrs)?.groupValues?.get(1)?.uppercase()
                val col = colRef?.let { ref ->
                    var n = 0
                    for (ch in ref) n = n * 26 + (ch - 'A' + 1)
                    n - 1
                }
                if (col != null && col >= 0 && col <= 16384) {
                    while (cells.size <= col) cells.add("")
                    cells[col] = value
                } else {
                    cells.add(value)
                }
            }
            while (cells.isNotEmpty() && cells.last().isEmpty()) cells.removeAt(cells.size - 1)
            if (cells.isNotEmpty()) rows.add(cells.joinToString("\t"))
        }
        return rows.joinToString("\n")
    }
}

/** Тип файла по имени/расширению. */
enum class FileKind { TEXT, IMAGE, PDF, DOCX, PPTX, XLSX, OTHER }

/**
 * Извлечение текста из файлов, приложенных к чату/ДЗ, или скачанных по ссылке.
 * PDF разбирается через подключаемый экстрактор (pdfbox-android на устройстве).
 */
object FileTextExtractor {
    /** Подключается в StudyApp: pdfbox-android. На JVM в тестах может быть null. */
    @Volatile
    var pdfExtractor: ((ByteArray) -> String?)? = null

    const val MAX_CHARS = 12000

    fun extension(name: String): String = name.substringAfterLast('.', "").lowercase().trim()

    fun kindOf(name: String, mime: String? = null): FileKind {
        val ext = extension(name)
        val m = mime?.lowercase().orEmpty()
        return when {
            ext in setOf("png", "jpg", "jpeg", "webp", "gif", "bmp", "heic", "heif") || m.startsWith("image/") -> FileKind.IMAGE
            ext == "pdf" || m == "application/pdf" -> FileKind.PDF
            ext == "docx" || m == "application/vnd.openxmlformats-officedocument.wordprocessingml.document" -> FileKind.DOCX
            ext == "pptx" || m == "application/vnd.openxmlformats-officedocument.presentationml.presentation" -> FileKind.PPTX
            ext == "xlsx" || m == "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" -> FileKind.XLSX
            ext in setOf("txt", "md", "markdown", "csv", "tsv", "json", "xml", "html", "htm", "log", "rtf", "kt", "java", "js", "py", "css", "yml", "yaml", "ini") ||
                m.startsWith("text/") || m == "application/json" || m == "application/xml" -> FileKind.TEXT
            else -> FileKind.OTHER
        }
    }

    /** MIME картинки для vision-моделей или null, если формат не поддерживается. */
    fun imageMime(name: String, mime: String? = null): String? {
        val ext = extension(name)
        val m = mime?.lowercase().orEmpty()
        return when {
            ext == "png" || m == "image/png" -> "image/png"
            ext == "jpg" || ext == "jpeg" || m == "image/jpeg" || m == "image/jpg" -> "image/jpeg"
            ext == "webp" || m == "image/webp" -> "image/webp"
            ext == "gif" || m == "image/gif" -> "image/gif"
            else -> null
        }
    }

    fun decodeText(bytes: ByteArray): String {
        var b = bytes
        // UTF-8 BOM
        if (b.size >= 3 && b[0] == 0xEF.toByte() && b[1] == 0xBB.toByte() && b[2] == 0xBF.toByte()) b = b.copyOfRange(3, b.size)
        // UTF-16 BOM
        if (b.size >= 2 && ((b[0] == 0xFF.toByte() && b[1] == 0xFE.toByte()) || (b[0] == 0xFE.toByte() && b[1] == 0xFF.toByte()))) {
            return runCatching { String(b, Charsets.UTF_16) }.getOrDefault("")
        }
        // бинарный мусор?
        val sample = b.take(512)
        val bad = sample.count { it == 0.toByte() }
        if (sample.isNotEmpty() && bad > sample.size / 10) return ""
        return String(b, Charsets.UTF_8)
    }

    /** Вернуть текст файла или null, если формат не текстовый/не удалось разобрать. */
    fun extractText(bytes: ByteArray, name: String, mime: String? = null, maxChars: Int = MAX_CHARS): String? {
        val kind = kindOf(name, mime)
        val raw: String = when (kind) {
            FileKind.TEXT -> {
                val t = decodeText(bytes)
                if (extension(name) in setOf("html", "htm")) HtmlToText.extract(t) else t
            }
            FileKind.DOCX -> runCatching { OoxmlText.docxFromEntries(OoxmlText.zipEntries(bytes)) }.getOrNull()
            FileKind.PPTX -> runCatching { OoxmlText.pptxFromEntries(OoxmlText.zipEntries(bytes)) }.getOrNull()
            FileKind.XLSX -> runCatching { OoxmlText.xlsxFromEntries(OoxmlText.zipEntries(bytes)) }.getOrNull()
            FileKind.PDF -> pdfExtractor?.let { fn -> runCatching { fn(bytes) }.getOrNull() }
            FileKind.IMAGE, FileKind.OTHER -> null
        } ?: return null
        val text = raw.replace("\r\n", "\n").replace('\r', '\n').trim()
        if (text.isEmpty()) return null
        return if (text.length > maxChars) text.take(maxChars) + "\n…(текст сокращён)" else text
    }

    fun kindLabel(kind: FileKind): String = when (kind) {
        FileKind.TEXT -> "текст"
        FileKind.IMAGE -> "изображение"
        FileKind.PDF -> "PDF"
        FileKind.DOCX -> "документ Word"
        FileKind.PPTX -> "презентация PowerPoint"
        FileKind.XLSX -> "таблица Excel"
        FileKind.OTHER -> "файл"
    }

    fun humanSize(bytes: Long): String = when {
        bytes <= 0 -> ""
        bytes < 1024 -> "$bytes Б"
        bytes < 1024 * 1024 -> "${(bytes + 512) / 1024} КБ"
        else -> String.format(java.util.Locale.US, "%.1f МБ", bytes / 1024.0 / 1024.0)
    }
}
