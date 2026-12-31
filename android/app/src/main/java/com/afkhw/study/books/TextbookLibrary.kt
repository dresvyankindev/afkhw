package com.afkhw.study.books

import android.content.Context
import android.net.Uri
import com.afkhw.study.agent.BooksHost
import com.afkhw.study.agent.ImagePart
import com.afkhw.study.agent.ToolResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Base64
import java.util.UUID

/**
 * Локальная библиотека учебников: импорт PDF (копия в filesDir/books), постраничный текст,
 * поиск по тексту, отрисовка страницы-скана для vision-модели.
 * Наружу ничего не отправляет: агент получает только запрошенные страницы.
 */
class TextbookLibrary(context: Context) : BooksHost {
    private val app: Context = context.applicationContext
    private val dir = File(app.filesDir, "books").apply { runCatching { mkdirs() } }
    private val store = TextbookStore(dir)

    private val _books = MutableStateFlow(store.load())
    val books: StateFlow<List<Textbook>> = _books

    /** Текст текущей операции импорта («Копирую PDF…», «Извлекаю текст… 12 из 340»); null — ничего не идёт. */
    private val _progress = MutableStateFlow<String?>(null)
    val progress: StateFlow<String?> = _progress

    fun pdfFile(bookId: String): File = store.pdfFile(bookId)

    private fun sanitizeId(id: String): String? = id.takeIf { it.matches(Regex("[A-Za-z0-9_-]+")) }

    // ---------- Импорт / удаление ----------

    /** Импортирует PDF из uri: копирует файл, считает страницы, извлекает текст постранично. */
    suspend fun import(uri: Uri, title: String, subject: String, offset: Int): Result<Textbook> = withContext(Dispatchers.IO) {
        runCatching {
            val id = UUID.randomUUID().toString().replace("-", "").take(12)
            val part = File(dir, "$id.pdf.part")
            try {
                _progress.value = "Копирую PDF…"
                copyLimited(uri, part)
                if (!looksLikePdf(part)) throw BookException("Это не PDF-файл")
                val pageCount = PdfBook.countPages(part)
                if (pageCount <= 0) throw BookException("В PDF нет страниц")
                if (pageCount > MAX_PAGES) throw BookException("В PDF $pageCount страниц — больше лимита $MAX_PAGES")

                _progress.value = "Извлекаю текст… 0 из $pageCount"
                val pages: List<String> = try {
                    PdfBook.extractPages(part, tempDir = app.cacheDir) { done, total ->
                        _progress.value = "Извлекаю текст… $done из $total"
                    }
                } catch (e: BookException) {
                    // Защищённый/битый PDF — импортировать нечего
                    throw e
                } catch (e: Throwable) {
                    // Текст не извлёкся, но PDF открывается — сохраняем как книгу-скан
                    List(pageCount) { "" }
                }
                val padded = if (pages.size == pageCount) pages else List(pageCount) { pages.getOrElse(it) { "" } }
                val textPages = padded.count { it.isNotBlank() }

                store.savePages(id, padded)
                val target = store.pdfFile(id)
                if (!part.renameTo(target)) {
                    part.copyTo(target, overwrite = true)
                    part.delete()
                }
                val book = Textbook(
                    id = id,
                    title = title.trim().ifBlank { "Учебник" }.take(200),
                    subject = subject.trim().take(80),
                    pageCount = pageCount,
                    textPages = textPages,
                    offset = offset.coerceIn(-MAX_OFFSET, MAX_OFFSET),
                    addedAt = System.currentTimeMillis(),
                    sizeBytes = target.length(),
                )
                val list = _books.value + book
                store.save(list)
                _books.value = list
                book
            } catch (e: Throwable) {
                runCatching { part.delete() }
                runCatching { store.delete(id) }
                throw when (e) {
                    is BookException -> e
                    is OutOfMemoryError -> BookException("Не хватило памяти для импорта PDF")
                    else -> BookException(e.message ?: "Не удалось импортировать PDF")
                }
            }
        }.also { _progress.value = null }
    }

    fun delete(bookId: String) {
        val id = sanitizeId(bookId) ?: return
        store.delete(id)
        val list = _books.value.filterNot { it.id == id }
        store.save(list)
        _books.value = list
    }

    private fun copyLimited(uri: Uri, dest: File) {
        val ins = app.contentResolver.openInputStream(uri) ?: throw BookException("Не удалось открыть выбранный файл")
        ins.use { input ->
            dest.outputStream().use { out ->
                val buf = ByteArray(256 * 1024)
                var total = 0L
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    total += n
                    if (total > MAX_BYTES) throw BookException("PDF больше ${MAX_BYTES / 1024 / 1024} МиБ — такой учебник не поместится в библиотеку")
                    out.write(buf, 0, n)
                }
            }
        }
        if (dest.length() == 0L) throw BookException("Выбранный файл пустой")
    }

    private fun looksLikePdf(file: File): Boolean {
        val head = ByteArray(5)
        val n = runCatching { file.inputStream().use { it.read(head) } }.getOrDefault(0)
        return n >= 4 && head[0] == '%'.code.toByte() && head[1] == 'P'.code.toByte() && head[2] == 'D'.code.toByte() && head[3] == 'F'.code.toByte()
    }

    // ---------- Инструменты агента (BooksHost) ----------

    override suspend fun listTextbooks(): String = TextbookFormat.listResult(_books.value)

    override suspend fun searchTextbook(book: String, query: String, maxHits: Int): String = withContext(Dispatchers.IO) {
        val found = TextbookFormat.findBook(_books.value, book) ?: return@withContext TextbookFormat.error(TextbookFormat.notFoundMessage(_books.value, book))
        val pages = store.loadPages(found.id)
        val hits = TextbookText.findHits(pages, query, maxHits.coerceIn(1, 15), found.offset)
        TextbookFormat.searchResult(found, query, hits)
    }

    /**
     * Читает страницы учебника для агента. page — печатная страница (номер в книге), count — сколько подряд (1..5).
     * Текстовые страницы возвращаются текстом; страницы-сканы (нет текстового слоя) — картинкой JPEG, если модель видит изображения.
     */
    override suspend fun readTextbook(book: String, page: Int, count: Int, vision: Boolean): ToolResult = withContext(Dispatchers.IO) {
        val found = TextbookFormat.findBook(_books.value, book)
            ?: return@withContext ToolResult(TextbookFormat.error(TextbookFormat.notFoundMessage(_books.value, book)))
        val n = count.coerceIn(1, TextbookText.MAX_PAGES_PER_READ)
        val pdfPage = found.pdfPageFor(page)
            ?: return@withContext ToolResult(
                TextbookFormat.error(
                    "В учебнике «${found.title}» нет страницы $page: доступны страницы ${found.printedRange.first}–${found.printedRange.last} " +
                        "(всего страниц PDF: ${found.pageCount}, смещение: ${found.offset})."
                )
            )
        val pages = store.loadPages(found.id)
        val textPages = ArrayList<Pair<Int, String>>()
        val scanPages = ArrayList<Int>()
        for (i in 0 until n) {
            val printed = page + i
            val pdf = found.pdfPageFor(printed) ?: break
            val text = pages.getOrNull(pdf - 1).orEmpty()
            if (text.isNotBlank()) textPages.add(printed to text) else scanPages.add(printed)
        }
        if (textPages.isEmpty()) {
            val images = ArrayList<ImagePart>()
            if (vision) {
                for (printed in scanPages) {
                    val pdf = found.pdfPageFor(printed) ?: continue
                    runCatching { PdfBook.renderJpeg(store.pdfFile(found.id), pdf) }.getOrNull()?.let { jpeg ->
                        images.add(ImagePart("image/jpeg", Base64.getEncoder().encodeToString(jpeg)))
                    }
                }
            }
            val content = TextbookFormat.scanResult(found, scanPages, images.isNotEmpty())
            return@withContext ToolResult(content, images)
        }
        val images = ArrayList<ImagePart>()
        if (vision && scanPages.isNotEmpty()) {
            for (printed in scanPages) {
                val pdf = found.pdfPageFor(printed) ?: continue
                runCatching { PdfBook.renderJpeg(store.pdfFile(found.id), pdf) }.getOrNull()?.let { jpeg ->
                    images.add(ImagePart("image/jpeg", Base64.getEncoder().encodeToString(jpeg)))
                }
            }
        }
        val content = TextbookFormat.readResult(
            found,
            textPages,
            maxChars = if (images.isEmpty()) TextbookText.MAX_TEXT_CHARS else TextbookText.MAX_TEXT_CHARS / 2,
            scanPages = scanPages,
            imagesAttached = images.isNotEmpty(),
        )
        ToolResult(content, images)
    }

    companion object {
        const val MAX_BYTES = 200L * 1024 * 1024
        const val MAX_PAGES = 2000
        const val MAX_OFFSET = 2000
    }
}
