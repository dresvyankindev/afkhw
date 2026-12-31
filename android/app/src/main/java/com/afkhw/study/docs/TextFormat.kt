package com.afkhw.study.docs

import com.afkhw.study.markdown.MarkdownParser
import com.afkhw.study.markdown.MdBlock
import com.afkhw.study.markdown.MdInline

/** Markdown → обычный текст и HTML. */
object TextFormat {

    /** Markdown → текст без разметки (для .txt и подсказок). */
    fun toPlain(markdown: String): String {
        val sb = StringBuilder()
        for (b in MarkdownParser.parse(markdown)) {
            when (b) {
                is MdBlock.Heading -> sb.append(plain(b.inlines)).append('\n')
                is MdBlock.Paragraph -> sb.append(plain(b.inlines)).append('\n')
                is MdBlock.ListItem -> sb.append("  ".repeat(b.depth)).append(listMarker(b)).append(' ').append(plain(b.inlines)).append('\n')
                is MdBlock.CodeBlock -> sb.append(b.code).append('\n')
                is MdBlock.Quote -> sb.append(plain(b.inlines).lines().joinToString("\n") { "> $it" }).append('\n')
                is MdBlock.Table -> {
                    for (row in listOf(b.header) + b.rows) sb.append(row.joinToString(" | ") { plain(it) }).append('\n')
                }
                MdBlock.Divider -> sb.append("──────────────\n")
            }
        }
        return sb.toString().trim() + "\n"
    }

    private fun plain(nodes: List<MdInline>): String = buildString {
        for (n in nodes) {
            when (n) {
                is MdInline.Text -> append(n.text)
                is MdInline.Bold -> append(plain(n.children))
                is MdInline.Italic -> append(plain(n.children))
                is MdInline.Strike -> append(plain(n.children))
                is MdInline.Code -> append(n.text)
                is MdInline.Link -> append(plain(n.children))
            }
        }
    }

    /** Markdown → HTML-документ (для .html). */
    fun toHtml(markdown: String, title: String = ""): String {
        val sb = StringBuilder()
        sb.append("<!DOCTYPE html>\n<html lang=\"ru\"><head><meta charset=\"utf-8\">")
        sb.append("<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">")
        sb.append("<title>").append(htmlEsc(title.ifBlank { "Документ" })).append("</title>")
        sb.append("<style>body{font-family:system-ui,-apple-system,'Segoe UI',Roboto,Arial,sans-serif;max-width:820px;margin:24px auto;padding:0 16px;line-height:1.55;color:#1b1f24}h1,h2,h3{line-height:1.25}pre{background:#f3f4f6;padding:12px;border-radius:8px;overflow:auto}code{background:#f3f4f6;padding:1px 4px;border-radius:4px;font-family:Consolas,monospace}blockquote{border-left:4px solid #c7d2fe;margin:8px 0;padding:4px 12px;color:#555}hr{border:none;border-top:1px solid #ddd;margin:20px 0}a{color:#2563eb}table{border-collapse:collapse;margin:12px 0;width:100%}th,td{border:1px solid #d5dbe3;padding:6px 10px;text-align:left;vertical-align:top}th{background:#f3f4f6;font-weight:700}</style></head><body>\n")
        for (b in MarkdownParser.parse(markdown)) {
            when (b) {
                is MdBlock.Heading -> sb.append("<h${b.level}>").append(inlineHtml(b.inlines)).append("</h${b.level}>\n")
                is MdBlock.Paragraph -> sb.append("<p>").append(inlineHtml(b.inlines).replace("\n", "<br>\n")).append("</p>\n")
                is MdBlock.ListItem -> {
                    // простой список: каждый пункт отдельной строкой с маркером
                    sb.append("<p style=\"margin-left:").append(16 + b.depth * 20).append("px\">")
                    sb.append(htmlEsc(listMarker(b))).append(' ').append(inlineHtml(b.inlines)).append("</p>\n")
                }
                is MdBlock.CodeBlock -> sb.append("<pre><code>").append(htmlEsc(b.code)).append("</code></pre>\n")
                is MdBlock.Quote -> sb.append("<blockquote>").append(inlineHtml(b.inlines).replace("\n", "<br>")).append("</blockquote>\n")
                is MdBlock.Table -> {
                    val cols = b.columns
                    val alignCss = { c: Int -> when (b.alignAt(c)) { com.afkhw.study.markdown.MdAlign.CENTER -> "center"; com.afkhw.study.markdown.MdAlign.RIGHT -> "right"; else -> "left" } }
                    sb.append("<table><thead><tr>")
                    for (c in 0 until cols) {
                        sb.append("<th style=\"text-align:").append(alignCss(c)).append("\">")
                            .append(inlineHtml(b.header.getOrElse(c) { emptyList() })).append("</th>")
                    }
                    sb.append("</tr></thead><tbody>")
                    for (row in b.rows) {
                        sb.append("<tr>")
                        for (c in 0 until cols) {
                            sb.append("<td style=\"text-align:").append(alignCss(c)).append("\">")
                                .append(inlineHtml(row.getOrElse(c) { emptyList() })).append("</td>")
                        }
                        sb.append("</tr>")
                    }
                    sb.append("</tbody></table>\n")
                }
                MdBlock.Divider -> sb.append("<hr>\n")
            }
        }
        sb.append("</body></html>")
        return sb.toString()
    }

    private fun listMarker(b: MdBlock.ListItem): String = when (b.checked) {
        true -> "☑"
        false -> "☐"
        null -> b.marker
    }

    private fun htmlEsc(s: String): String = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    private fun inlineHtml(nodes: List<MdInline>): String = buildString {
        for (n in nodes) {
            when (n) {
                is MdInline.Text -> append(htmlEsc(n.text))
                is MdInline.Bold -> append("<strong>").append(inlineHtml(n.children)).append("</strong>")
                is MdInline.Italic -> append("<em>").append(inlineHtml(n.children)).append("</em>")
                is MdInline.Strike -> append("<s>").append(inlineHtml(n.children)).append("</s>")
                is MdInline.Code -> append("<code>").append(htmlEsc(n.text)).append("</code>")
                is MdInline.Link -> append("<a href=\"").append(htmlEsc(n.url)).append("\" target=\"_blank\" rel=\"noopener\">")
                    .append(inlineHtml(n.children)).append("</a>")
            }
        }
    }
}
