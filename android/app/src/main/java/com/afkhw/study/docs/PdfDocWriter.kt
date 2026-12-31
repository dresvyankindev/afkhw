package com.afkhw.study.docs

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import com.afkhw.study.markdown.MarkdownParser
import com.afkhw.study.markdown.MdBlock
import com.afkhw.study.markdown.MdInline
import java.io.ByteArrayOutputStream

/**
 * Генератор PDF средствами Android (android.graphics.pdf.PdfDocument).
 * Поддерживает кириллицу за счёт системных шрифтов. A4, простые абзацы/заголовки/списки/код.
 */
object PdfDocWriter {
    private const val PAGE_W = 595
    private const val PAGE_H = 842
    private const val MARGIN = 48f
    private const val CONTENT_W = PAGE_W - 2 * MARGIN

    fun build(markdown: String, title: String = ""): ByteArray {
        val doc = PdfDocument()
        val regular = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(27, 31, 36); textSize = 11.5f; typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL) }
        val bold = Paint(regular).apply { typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD) }
        val italic = Paint(regular).apply { typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.ITALIC); color = Color.rgb(90, 96, 104) }
        val mono = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(27, 31, 36); textSize = 9.5f; typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL) }

        var page: PdfDocument.Page? = null
        var canvas: Canvas? = null
        var pageNum = 0
        var y = 0f

        fun newPage() {
            page?.let { doc.finishPage(it) }
            pageNum++
            val p = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_W, PAGE_H, pageNum).create())
            page = p
            canvas = p.canvas
            y = MARGIN
        }

        fun ensure(height: Float) {
            if (canvas == null || y + height > PAGE_H - MARGIN) newPage()
        }

        // Разбиение текста на строки по ширине
        fun wrap(text: String, paint: Paint, maxWidth: Float): List<String> {
            val out = ArrayList<String>()
            for (para in text.split("\n")) {
                if (para.isEmpty()) { out.add(""); continue }
                var line = StringBuilder()
                for (word in para.split(' ')) {
                    var w = word
                    // слишком длинное слово — режем по символам
                    while (paint.measureText(w) > maxWidth && w.length > 1) {
                        if (line.isNotEmpty()) { out.add(line.toString()); line = StringBuilder() }
                        var cut = 1
                        while (cut < w.length && paint.measureText(w.substring(0, cut + 1)) <= maxWidth) cut++
                        out.add(w.substring(0, cut))
                        w = w.substring(cut)
                    }
                    val candidate = if (line.isEmpty()) w else "$line $w"
                    if (paint.measureText(candidate) <= maxWidth) {
                        line = StringBuilder(candidate)
                    } else {
                        out.add(line.toString())
                        line = StringBuilder(w)
                    }
                }
                out.add(line.toString())
            }
            return out
        }

        fun drawText(text: String, paint: Paint, x: Float, maxWidth: Float, lineHeight: Float) {
            for (line in wrap(text, paint, maxWidth)) {
                ensure(lineHeight)
                if (line.isNotEmpty()) canvas?.drawText(line, x, y + paint.textSize, paint)
                y += lineHeight
            }
        }

        fun inlineText(nodes: List<MdInline>): String = buildString {
            for (n in nodes) {
                when (n) {
                    is MdInline.Text -> append(n.text)
                    is MdInline.Bold -> append(inlineText(n.children))
                    is MdInline.Italic -> append(inlineText(n.children))
                    is MdInline.Strike -> append(inlineText(n.children))
                    is MdInline.Code -> append(n.text)
                    is MdInline.Link -> append(inlineText(n.children)).append(" (").append(n.url).append(")")
                }
            }
        }

        try {
            if (title.isNotBlank()) {
                val blocks = MarkdownParser.parse(markdown)
                val hasH1 = blocks.any { it is MdBlock.Heading && it.level == 1 }
                if (!hasH1) {
                    newPage()
                    drawText(title, Paint(bold).apply { textSize = 20f }, MARGIN, CONTENT_W, 26f)
                    y += 8f
                }
            }
            for (b in MarkdownParser.parse(markdown)) {
                when (b) {
                    is MdBlock.Heading -> {
                        val size = when (b.level) { 1 -> 20f; 2 -> 16f; else -> 13.5f }
                        val p = Paint(bold).apply { textSize = size }
                        y += if (b.level == 1) 10f else 8f
                        ensure(size * 1.5f)
                        drawText(inlineText(b.inlines), p, MARGIN, CONTENT_W, size * 1.35f)
                        y += 3f
                    }
                    is MdBlock.Paragraph -> {
                        drawText(inlineText(b.inlines), regular, MARGIN, CONTENT_W, 16f)
                        y += 5f
                    }
                    is MdBlock.ListItem -> {
                        val indent = 14f + b.depth * 16f
                        ensure(16f)
                        val marker = when (b.checked) { true -> "☑"; false -> "☐"; null -> b.marker }
                        canvas?.drawText(marker, MARGIN + indent - 12f, y + regular.textSize, regular)
                        drawText(inlineText(b.inlines), regular, MARGIN + indent, CONTENT_W - indent, 16f)
                        y += 2f
                    }
                    is MdBlock.Table -> {
                        val cols = b.columns
                        if (cols > 0) {
                            val gap = 8f
                            val colW = (CONTENT_W - gap * (cols - 1)) / cols
                            val border = Paint().apply { color = Color.rgb(160, 168, 180); strokeWidth = 1f }
                            for ((ri, row) in (listOf(b.header) + b.rows).withIndex()) {
                                val paint = if (ri == 0) bold else regular
                                val wrapped = List(cols) { c -> wrap(inlineText(row.getOrElse(c) { emptyList() }), paint, colW) }
                                val lines = wrapped.maxOfOrNull { it.size } ?: 0
                                ensure(15f * lines + 6f)
                                val top = y
                                for (li in 0 until lines) {
                                    for (c in 0 until cols) {
                                        val line = wrapped[c].getOrNull(li).orEmpty()
                                        if (line.isNotEmpty()) canvas?.drawText(line, MARGIN + c * (colW + gap), y + paint.textSize, paint)
                                    }
                                    y += 14f
                                }
                                y += 2f
                                canvas?.drawLine(MARGIN, y, MARGIN + CONTENT_W, y, border)
                                if (ri == 0 && canvas != null && y > top) canvas?.drawRect(MARGIN, top + 1f, MARGIN + CONTENT_W, y, border)
                            }
                            y += 6f
                        }
                    }
                    is MdBlock.Quote -> {
                        val startY = y
                        drawText(inlineText(b.inlines), italic, MARGIN + 14f, CONTENT_W - 14f, 16f)
                        // полоса слева (если помещается на странице)
                        if (canvas != null && y > startY) {
                            val bar = Paint().apply { color = Color.rgb(157, 177, 255) }
                            canvas?.drawRect(MARGIN + 2f, startY + 2f, MARGIN + 6f, minOf(y, PAGE_H - MARGIN), bar)
                        }
                        y += 5f
                    }
                    is MdBlock.CodeBlock -> {
                        val lines = b.code.split("\n")
                        ensure(20f)
                        val boxTop = y
                        for (line in lines) {
                            ensure(13f)
                            if (line.isNotEmpty()) canvas?.drawText(line.take(110), MARGIN + 8f, y + mono.textSize, mono)
                            y += 13f
                        }
                        if (canvas != null) {
                            val bg = Paint().apply { color = Color.rgb(241, 243, 245) }
                            // рисуем подложку поверх уже нарисованного фона нельзя — рисуем рамку
                            val frame = Paint().apply { style = Paint.Style.STROKE; color = Color.rgb(220, 224, 230); strokeWidth = 1f }
                            canvas?.drawRect(MARGIN, boxTop, PAGE_W - MARGIN, minOf(y + 3f, PAGE_H - MARGIN), frame)
                        }
                        y += 8f
                    }
                    MdBlock.Divider -> {
                        ensure(12f)
                        val line = Paint().apply { color = Color.rgb(200, 205, 212); strokeWidth = 1f }
                        canvas?.drawLine(MARGIN, y + 6f, PAGE_W - MARGIN, y + 6f, line)
                        y += 12f
                    }
                }
            }
            if (canvas == null) newPage()
            page?.let { doc.finishPage(it) }
            page = null
            val out = ByteArrayOutputStream()
            doc.writeTo(out)
            return out.toByteArray()
        } finally {
            runCatching { doc.close() }
        }
    }
}
