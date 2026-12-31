package com.afkhw.study.books

import kotlinx.serialization.Serializable

/**
 * Учебник (PDF), загруженный пользователем в локальную библиотеку.
 * Файлы: filesDir/books/<id>.pdf (исходный PDF), <id>.pages.json (текст по страницам), books.json (список).
 */
@Serializable
data class Textbook(
    val id: String,
    val title: String,
    val subject: String = "",
    /** Всего страниц в PDF. */
    val pageCount: Int = 0,
    /** Сколько страниц содержат текстовый слой (0 — похоже на скан). */
    val textPages: Int = 0,
    /** Страница PDF = печатная страница + offset. */
    val offset: Int = 0,
    val addedAt: Long = 0,
    val sizeBytes: Long = 0,
) {
    /** Печатная страница (номер в книге) → страница PDF (1-based) или null, если такой страницы нет. */
    fun pdfPageFor(printed: Int): Int? {
        val p = printed + offset
        return p.takeIf { it in 1..pageCount }
    }

    /** Страница PDF → печатная страница. */
    fun printedFor(pdfPage: Int): Int = pdfPage - offset

    /** Диапазон печатных страниц, которые реально есть в PDF. */
    val printedRange: IntRange get() = maxOf(1, 1 - offset)..maxOf(0, pageCount - offset)
}

/** Найденное в учебнике место: страница PDF, печатная страница и фрагмент текста вокруг совпадения. */
data class PageHit(val pdfPage: Int, val printedPage: Int, val snippet: String)

/** Чистые функции поиска и обрезки текста учебника — тестируются на JVM. */
object TextbookText {
    const val MAX_TEXT_CHARS = 12000
    const val MAX_PAGES_PER_READ = 5

    /** Обрезает текст до maxChars; второй элемент — было ли обрезано. */
    fun truncate(text: String, maxChars: Int = MAX_TEXT_CHARS): Pair<String, Boolean> {
        if (text.length <= maxChars) return text to false
        return (text.take(maxChars) + "\n…(текст сокращён)") to true
    }

    private fun words(query: String): List<String> =
        query.lowercase().split(Regex("\\s+")).map { it.trim('«', '»', '"', '\'', ',', '.', '?', '!', ':', ';', '(', ')') }.filter { it.length >= 2 }.distinct()

    /**
     * Ищет страницы, где встречаются все слова запроса (без учёта регистра).
     * Если в запросе нет слов (однобуквенные/пусто) — ищет точную подстроку.
     */
    fun findHits(pages: List<String>, query: String, maxHits: Int = 8, offset: Int = 0): List<PageHit> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return emptyList()
        val words = words(q)
        val hits = ArrayList<PageHit>()
        for ((idx, page) in pages.withIndex()) {
            if (page.isBlank()) continue
            val lower = page.lowercase()
            val pos: Int = if (words.isEmpty()) {
                lower.indexOf(q).takeIf { it >= 0 } ?: continue
            } else {
                if (!words.all { lower.contains(it) }) continue
                val first = words.map { lower.indexOf(it) }.filter { it >= 0 }
                // Отдаём предпочтение странице, где есть вся фраза целиком, иначе — первое слово
                lower.indexOf(q).takeIf { it >= 0 } ?: first.minOrNull() ?: 0
            }
            hits.add(PageHit(pdfPage = idx + 1, printedPage = idx + 1 - offset, snippet = snippet(page, pos, q.length.coerceAtLeast(1))))
            if (hits.size >= maxHits) break
        }
        return hits
    }

    /** Фрагмент вокруг позиции совпадения: до ~90 символов до и до ~140 после, по границам слов. */
    fun snippet(text: String, matchPos: Int, matchLen: Int, before: Int = 90, after: Int = 160): String {
        val flat = text.replace(Regex("\\s+"), " ").trim()
        if (flat.length <= before + after + matchLen) return flat
        // Позиция в «плоском» тексте может отличаться от исходной — ищем по началу совпадения заново
        val start = matchPos.coerceIn(0, flat.length)
        var a = (start - before).coerceAtLeast(0)
        var b = (start + matchLen + after).coerceAtMost(flat.length)
        if (a > 0) {
            val sp = flat.indexOf(' ', a)
            if (sp in a until start) a = sp + 1
        }
        if (b < flat.length) {
            val sp = flat.lastIndexOf(' ', b)
            if (sp > start + matchLen) b = sp
        }
        val core = flat.substring(a, b).trim()
        return (if (a > 0) "…" else "") + core + (if (b < flat.length) "…" else "")
    }
}
