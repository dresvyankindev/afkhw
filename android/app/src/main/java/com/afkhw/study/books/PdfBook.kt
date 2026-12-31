package com.afkhw.study.books

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.ByteArrayOutputStream
import java.io.File

/** Исключение с понятным пользователю текстом (повреждённый/защищённый PDF и т. п.). */
class BookException(message: String) : Exception(message)

/** Операции с PDF-учебником через системный PdfRenderer (страницы, картинки) и pdfbox-android (текст). Android-only. */
object PdfBook {
    /** Число страниц через PdfRenderer. Бросает BookException, если PDF не открывается. */
    fun countPages(file: File): Int {
        try {
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { r -> return r.pageCount }
            }
        } catch (e: SecurityException) {
            throw BookException("PDF защищён паролем — такой учебник не подойдёт")
        } catch (e: Exception) {
            throw BookException("Не удалось открыть PDF: файл повреждён или защищён паролем")
        }
    }

    /**
     * Извлекает текст постранично (1-based индексы сохраняются: pages[0] — страница 1).
     * Страницы без текстового слоя (сканы) дают пустую строку.
     */
    fun extractPages(file: File, tempDir: File? = null, onProgress: (done: Int, total: Int) -> Unit = { _, _ -> }): List<String> {
        val mem = MemoryUsageSetting.setupMixed(MIXED_MEMORY_BYTES)
        if (tempDir != null) runCatching { mem.setTempDir(tempDir) }
        val doc: PDDocument = try {
            PDDocument.load(file, mem)
        } catch (e: InvalidPasswordException) {
            throw BookException("PDF защищён паролем — такой учебник не подойдёт")
        } catch (e: OutOfMemoryError) {
            throw BookException("Не хватило памяти, чтобы разобрать PDF. Файл слишком большой.")
        } catch (e: Exception) {
            throw BookException("Не удалось разобрать PDF: ${e.message ?: e.javaClass.simpleName}")
        }
        doc.use {
            val total = it.numberOfPages
            val out = ArrayList<String>(total)
            val stripper = PDFTextStripper()
            stripper.sortByPosition = true
            for (i in 1..total) {
                val text = runCatching {
                    stripper.startPage = i
                    stripper.endPage = i
                    stripper.getText(it)
                }.getOrDefault("")
                out.add(normalize(text))
                onProgress(i, total)
            }
            return out
        }
    }

    private fun normalize(raw: String): String =
        raw.replace("\r\n", "\n").replace('\r', '\n').replace("\u0000", "")
            .lines().joinToString("\n") { line -> line.trimEnd() }
            .replace(Regex("\n{3,}"), "\n\n")
            .trim()

    /** Отрисовывает страницу PDF (1-based) в Bitmap: белый фон, ширина не больше maxWidth пикселей. */
    fun renderPage(file: File, page: Int, maxWidth: Int = 1400): Bitmap {
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { renderer ->
                if (page !in 1..renderer.pageCount) throw BookException("В PDF нет страницы $page")
                renderer.openPage(page - 1).use { p ->
                    val scale = (maxWidth.toFloat() / p.width.toFloat()).coerceIn(0.5f, 2.5f)
                    val w = (p.width * scale).toInt().coerceAtLeast(1)
                    val h = (p.height * scale).toInt().coerceAtLeast(1)
                    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    bmp.eraseColor(Color.WHITE)
                    p.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    return bmp
                }
            }
        }
    }

    /** Страница → JPEG для vision-модели (компактно: качество снижается, если файл большой). */
    fun renderJpeg(file: File, page: Int, maxWidth: Int = 1240, maxBytes: Int = 2_500_000): ByteArray {
        val bmp = renderPage(file, page, maxWidth)
        try {
            for (quality in intArrayOf(82, 64, 45)) {
                val out = ByteArrayOutputStream()
                bmp.compress(Bitmap.CompressFormat.JPEG, quality, out)
                if (out.size() <= maxBytes) return out.toByteArray()
            }
            return ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.JPEG, 35, it) }.toByteArray()
        } finally {
            bmp.recycle()
        }
    }

    private const val MIXED_MEMORY_BYTES = 48L * 1024 * 1024
}

/** Страница учебника для просмотра в приложении (номер страницы PDF, 1-based). */
fun renderBookPage(pdfFile: File, page: Int): Bitmap = PdfBook.renderPage(pdfFile, page)
