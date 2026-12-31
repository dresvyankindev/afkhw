package com.afkhw.study.docs

import com.afkhw.study.markdown.MarkdownParser
import com.afkhw.study.markdown.MdBlock
import com.afkhw.study.markdown.MdInline
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

internal object ZipPack {
    fun pack(entries: List<Pair<String, ByteArray>>): ByteArray {
        val bos = ByteArrayOutputStream()
        ZipOutputStream(bos).use { zip ->
            for ((name, data) in entries) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(data)
                zip.closeEntry()
            }
        }
        return bos.toByteArray()
    }

    fun packStrings(entries: List<Pair<String, String>>): ByteArray =
        pack(entries.map { it.first to it.second.toByteArray(Charsets.UTF_8) })
}

/** Экранирование для XML и удаление недопустимых управляющих символов. */
internal fun xmlEsc(s: String): String {
    val sb = StringBuilder(s.length + 16)
    for (ch in s) {
        when {
            ch == '&' -> sb.append("&amp;")
            ch == '<' -> sb.append("&lt;")
            ch == '>' -> sb.append("&gt;")
            ch == '"' -> sb.append("&quot;")
            ch == '\'' -> sb.append("&apos;")
            ch == '\n' || ch == '\t' || ch.code >= 0x20 -> sb.append(ch)
            else -> Unit
        }
    }
    return sb.toString()
}

private const val XML_HEADER = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"

// =====================================================================================
// DOCX
// =====================================================================================

/** Генератор документов Word (.docx) из Markdown. Без внешних библиотек: zip + OOXML. */
object DocxWriter {
    private const val W_NS = "http://schemas.openxmlformats.org/wordprocessingml/2006/main"
    private const val R_NS = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"

    fun build(markdown: String, title: String = ""): ByteArray {
        val blocks = MarkdownParser.parse(markdown)
        val links = ArrayList<String>()
        val body = StringBuilder()

        if (title.isNotBlank() && blocks.none { it is MdBlock.Heading && it.level == 1 }) {
            body.append(paragraph("Heading1", run("", title)))
        }

        for (b in blocks) {
            when (b) {
                is MdBlock.Heading -> body.append(paragraph("Heading${b.level.coerceIn(1, 3)}", runs(b.inlines, links)))
                is MdBlock.Paragraph -> body.append(paragraph(null, runs(b.inlines, links)))
                is MdBlock.ListItem -> {
                    val indent = 360 + b.depth * 360
                    val marker = when (b.checked) { true -> "☑"; false -> "☐"; null -> b.marker }
                    val pPr = "<w:pPr><w:ind w:left=\"$indent\" w:hanging=\"270\"/><w:spacing w:after=\"60\"/></w:pPr>"
                    body.append("<w:p>$pPr${run("", marker + " ")}${runs(b.inlines, links)}</w:p>")
                }
                is MdBlock.Table -> {
                    body.append(wordTable(b, links))
                    body.append("<w:p/>")
                }
                is MdBlock.Quote -> body.append(paragraph("Quote", runs(b.inlines, links)))
                is MdBlock.CodeBlock -> {
                    val lines = b.code.split("\n")
                    val sb = StringBuilder("<w:p><w:pPr><w:shd w:val=\"clear\" w:color=\"auto\" w:fill=\"F1F3F5\"/><w:spacing w:after=\"0\"/></w:pPr>")
                    lines.forEachIndexed { i, line ->
                        sb.append(run("code", line))
                        if (i != lines.lastIndex) sb.append("<w:r><w:br/></w:r>")
                    }
                    sb.append("</w:p>")
                    body.append(sb)
                }
                MdBlock.Divider -> body.append(paragraph(null, run("", "──────────────")))
            }
        }

        val document = XML_HEADER +
            "<w:document xmlns:w=\"$W_NS\" xmlns:r=\"$R_NS\"><w:body>$body" +
            "<w:sectPr><w:pgSz w:w=\"11906\" w:h=\"16838\"/>" +
            "<w:pgMar w:top=\"1134\" w:right=\"850\" w:bottom=\"1134\" w:left=\"1134\" w:header=\"708\" w:footer=\"708\" w:gutter=\"0\"/>" +
            "</w:sectPr></w:body></w:document>"

        val rels = StringBuilder(XML_HEADER)
        rels.append("<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">")
        rels.append("<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles\" Target=\"styles.xml\"/>")
        links.forEachIndexed { i, url ->
            rels.append("<Relationship Id=\"rId${i + 2}\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/hyperlink\" Target=\"${xmlEsc(url)}\" TargetMode=\"External\"/>")
        }
        rels.append("</Relationships>")

        val contentTypes = XML_HEADER +
            "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">" +
            "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>" +
            "<Default Extension=\"xml\" ContentType=\"application/xml\"/>" +
            "<Override PartName=\"/word/document.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml\"/>" +
            "<Override PartName=\"/word/styles.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.styles+xml\"/>" +
            "</Types>"

        val rootRels = XML_HEADER +
            "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
            "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"word/document.xml\"/>" +
            "</Relationships>"

        return ZipPack.packStrings(
            listOf(
                "[Content_Types].xml" to contentTypes,
                "_rels/.rels" to rootRels,
                "word/document.xml" to document,
                "word/styles.xml" to STYLES,
                "word/_rels/document.xml.rels" to rels.toString(),
            )
        )
    }

    private fun paragraph(style: String?, inner: String): String {
        val pPr = if (style != null) "<w:pPr><w:pStyle w:val=\"$style\"/></w:pPr>" else ""
        return "<w:p>$pPr$inner</w:p>"
    }

    /** Настоящая таблица Word: рамки, строка заголовка с заливкой и полужирным текстом. */
    private fun wordTable(t: MdBlock.Table, links: MutableList<String>): String {
        val cols = t.columns
        if (cols == 0) return ""
        val totalW = 9922
        val colW = totalW / cols
        val sb = StringBuilder("<w:tbl><w:tblPr><w:tblW w:w=\"$totalW\" w:type=\"dxa\"/><w:tblBorders>")
        for (edge in listOf("top", "left", "bottom", "right", "insideH", "insideV")) {
            sb.append("<w:$edge w:val=\"single\" w:sz=\"4\" w:space=\"0\" w:color=\"A0A8B4\"/>")
        }
        sb.append("</w:tblBorders></w:tblPr><w:tblGrid>")
        repeat(cols) { sb.append("<w:gridCol w:w=\"$colW\"/>") }
        sb.append("</w:tblGrid>")
        val rows = listOf(t.header) + t.rows
        rows.forEachIndexed { ri, row ->
            sb.append("<w:tr>")
            for (c in 0 until cols) {
                val cell = row.getOrElse(c) { emptyList() }
                val cellRuns = if (ri == 0) runsBold(cell, links) else runs(cell, links)
                val fill = if (ri == 0) "<w:shd w:val=\"clear\" w:color=\"auto\" w:fill=\"EEF1F6\"/>" else ""
                sb.append("<w:tc><w:tcPr><w:tcW w:w=\"$colW\" w:type=\"dxa\"/>$fill</w:tcPr><w:p>$cellRuns</w:p></w:tc>")
            }
            sb.append("</w:tr>")
        }
        sb.append("</w:tbl>")
        return sb.toString()
    }

    /** То же, что runs, но простой текст — полужирный (шапка таблицы). */
    private fun runsBold(nodes: List<MdInline>, links: MutableList<String>): String {
        val sb = StringBuilder()
        for (n in nodes) {
            when (n) {
                is MdInline.Text -> sb.append(run("bold", n.text))
                is MdInline.Bold -> sb.append(run("bold", plain(n.children, links)))
                is MdInline.Italic -> sb.append(run("bold", plain(n.children, links)))
                is MdInline.Strike -> sb.append(run("bold", plain(n.children, links)))
                is MdInline.Code -> sb.append(run("bold", n.text))
                is MdInline.Link -> {
                    val id = links.size + 2
                    links.add(n.url)
                    sb.append("<w:hyperlink r:id=\"rId$id\">${run("link", plain(n.children, links))}</w:hyperlink>")
                }
            }
        }
        return sb.toString()
    }

    private fun runs(nodes: List<MdInline>, links: MutableList<String>): String {
        val sb = StringBuilder()
        for (n in nodes) {
            when (n) {
                is MdInline.Text -> sb.append(run("", n.text))
                is MdInline.Bold -> sb.append(run("bold", plain(n.children, links)))
                is MdInline.Italic -> sb.append(run("italic", plain(n.children, links)))
                is MdInline.Strike -> sb.append(run("strike", plain(n.children, links)))
                is MdInline.Code -> sb.append(run("code", n.text))
                is MdInline.Link -> {
                    val id = links.size + 2
                    links.add(n.url)
                    val inner = run("link", renderRunsWithFormat(n.children, links, links.size + 2))
                    sb.append("<w:hyperlink r:id=\"rId$id\">$inner</w:hyperlink>")
                }
            }
        }
        return sb.toString()
    }

    /** Для вложенных стилей внутри ссылки — простая конкатенация текста. */
    private fun renderRunsWithFormat(nodes: List<MdInline>, links: MutableList<String>, linkId: Int): String {
        val sb = StringBuilder()
        for (n in nodes) {
            when (n) {
                is MdInline.Text -> sb.append(n.text)
                is MdInline.Bold -> sb.append("**").append(plain(n.children, links)).append("**")
                is MdInline.Italic -> sb.append(plain(n.children, links))
                else -> sb.append(plain(listOf(n), links))
            }
        }
        return sb.toString()
    }

    private fun plain(nodes: List<MdInline>, links: MutableList<String>): String = buildString {
        for (n in nodes) {
            when (n) {
                is MdInline.Text -> append(n.text)
                is MdInline.Bold -> append(plain(n.children, links))
                is MdInline.Italic -> append(plain(n.children, links))
                is MdInline.Strike -> append(plain(n.children, links))
                is MdInline.Code -> append(n.text)
                is MdInline.Link -> append(plain(n.children, links))
            }
        }
    }

    private fun run(style: String, text: String): String {
        if (text.isEmpty()) return ""
        val rPr = when (style) {
            "bold" -> "<w:rPr><w:b/><w:bCs/></w:rPr>"
            "italic" -> "<w:rPr><w:i/><w:iCs/></w:rPr>"
            "strike" -> "<w:rPr><w:strike/></w:rPr>"
            "code" -> "<w:rPr><w:rFonts w:ascii=\"Consolas\" w:hAnsi=\"Consolas\" w:cs=\"Consolas\"/><w:sz w:val=\"19\"/><w:szCs w:val=\"19\"/></w:rPr>"
            "link" -> "<w:rPr><w:color w:val=\"0563C1\"/><w:u w:val=\"single\"/></w:rPr>"
            else -> ""
        }
        val parts = text.split("\n")
        return buildString {
            append("<w:r>").append(rPr)
            parts.forEachIndexed { i, line ->
                if (i > 0) append("<w:br/>")
                if (line.isNotEmpty()) append("<w:t xml:space=\"preserve\">${xmlEsc(line)}</w:t>")
            }
            append("</w:r>")
        }
    }

    private val STYLES = XML_HEADER +
        "<w:styles xmlns:w=\"$W_NS\">" +
        "<w:docDefaults><w:rPrDefault><w:rPr><w:rFonts w:ascii=\"Calibri\" w:hAnsi=\"Calibri\" w:cs=\"Calibri\"/><w:sz w:val=\"22\"/><w:szCs w:val=\"22\"/><w:lang w:val=\"ru-RU\"/></w:rPr></w:rPrDefault>" +
        "<w:pPrDefault><w:pPr><w:spacing w:after=\"120\" w:line=\"276\" w:lineRule=\"auto\"/></w:pPr></w:pPrDefault></w:docDefaults>" +
        "<w:style w:type=\"paragraph\" w:default=\"1\" w:styleId=\"Normal\"><w:name w:val=\"Normal\"/><w:qFormat/></w:style>" +
        "<w:style w:type=\"paragraph\" w:styleId=\"Heading1\"><w:name w:val=\"heading 1\"/><w:basedOn w:val=\"Normal\"/><w:next w:val=\"Normal\"/><w:qFormat/><w:pPr><w:keepNext/><w:spacing w:before=\"280\" w:after=\"120\"/><w:outlineLvl w:val=\"0\"/></w:pPr><w:rPr><w:b/><w:bCs/><w:sz w:val=\"36\"/><w:szCs w:val=\"36\"/></w:rPr></w:style>" +
        "<w:style w:type=\"paragraph\" w:styleId=\"Heading2\"><w:name w:val=\"heading 2\"/><w:basedOn w:val=\"Normal\"/><w:next w:val=\"Normal\"/><w:qFormat/><w:pPr><w:keepNext/><w:spacing w:before=\"220\" w:after=\"100\"/><w:outlineLvl w:val=\"1\"/></w:pPr><w:rPr><w:b/><w:bCs/><w:sz w:val=\"30\"/><w:szCs w:val=\"30\"/></w:rPr></w:style>" +
        "<w:style w:type=\"paragraph\" w:styleId=\"Heading3\"><w:name w:val=\"heading 3\"/><w:basedOn w:val=\"Normal\"/><w:next w:val=\"Normal\"/><w:qFormat/><w:pPr><w:keepNext/><w:spacing w:before=\"180\" w:after=\"80\"/><w:outlineLvl w:val=\"2\"/></w:pPr><w:rPr><w:b/><w:bCs/><w:sz w:val=\"26\"/><w:szCs w:val=\"26\"/></w:rPr></w:style>" +
        "<w:style w:type=\"paragraph\" w:styleId=\"Quote\"><w:name w:val=\"Quote\"/><w:basedOn w:val=\"Normal\"/><w:qFormat/><w:pPr><w:ind w:left=\"567\"/></w:pPr><w:rPr><w:i/><w:iCs/><w:color w:val=\"666666\"/></w:rPr></w:style>" +
        "</w:styles>"
}

// =====================================================================================
// PPTX
// =====================================================================================

data class SlideSpec(val title: String = "", val bullets: List<String> = emptyList())

/** Генератор презентаций PowerPoint (.pptx) из списка слайдов. Минимальный валидный OOXML-пакет. */
object PptxWriter {
    private const val A_NS = "http://schemas.openxmlformats.org/drawingml/2006/main"
    private const val R_NS = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
    private const val P_NS = "http://schemas.openxmlformats.org/presentationml/2006/main"
    private const val REL = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"

    private const val SLIDE_W = 12192000
    private const val SLIDE_H = 6858000

    fun build(title: String, slides: List<SlideSpec>): ByteArray {
        val list = if (slides.isEmpty()) listOf(SlideSpec(title.ifBlank { "Презентация" })) else slides
        val n = list.size
        val entries = ArrayList<Pair<String, String>>()

        // [Content_Types].xml
        val ct = StringBuilder(XML_HEADER)
        ct.append("<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">")
        ct.append("<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>")
        ct.append("<Default Extension=\"xml\" ContentType=\"application/xml\"/>")
        ct.append("<Override PartName=\"/ppt/presentation.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.presentationml.presentation.main+xml\"/>")
        ct.append("<Override PartName=\"/ppt/slideMasters/slideMaster1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.presentationml.slideMaster+xml\"/>")
        ct.append("<Override PartName=\"/ppt/slideLayouts/slideLayout1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.presentationml.slideLayout+xml\"/>")
        ct.append("<Override PartName=\"/ppt/theme/theme1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.theme+xml\"/>")
        for (i in 1..n) {
            ct.append("<Override PartName=\"/ppt/slides/slide$i.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.presentationml.slide+xml\"/>")
        }
        ct.append("<Override PartName=\"/docProps/core.xml\" ContentType=\"application/vnd.openxmlformats-package.core-properties+xml\"/>")
        ct.append("<Override PartName=\"/docProps/app.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.extended-properties+xml\"/>")
        ct.append("</Types>")
        entries.add("[Content_Types].xml" to ct.toString())

        // _rels/.rels
        entries.add(
            "_rels/.rels" to XML_HEADER +
                "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
                "<Relationship Id=\"rId1\" Type=\"$REL/officeDocument\" Target=\"ppt/presentation.xml\"/>" +
                "<Relationship Id=\"rId2\" Type=\"http://schemas.openxmlformats.org/package/2006/relationships/metadata/core-properties\" Target=\"docProps/core.xml\"/>" +
                "<Relationship Id=\"rId3\" Type=\"$REL/extended-properties\" Target=\"docProps/app.xml\"/>" +
                "</Relationships>"
        )

        // docProps
        entries.add(
            "docProps/core.xml" to XML_HEADER +
                "<cp:coreProperties xmlns:cp=\"http://schemas.openxmlformats.org/package/2006/metadata/core-properties\" " +
                "xmlns:dc=\"http://purl.org/dc/elements/1.1/\" xmlns:dcterms=\"http://purl.org/dc/terms/\" xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\">" +
                "<dc:title>${xmlEsc(title)}</dc:title><dc:creator>AFKHW</dc:creator></cp:coreProperties>"
        )
        entries.add(
            "docProps/app.xml" to XML_HEADER +
                "<Properties xmlns=\"http://schemas.openxmlformats.org/officeDocument/2006/extended-properties\">" +
                "<Application>AFKHW</Application><PresentationFormat>On-screen Show (16:9)</PresentationFormat><Slides>$n</Slides></Properties>"
        )

        // presentation.xml
        val pres = StringBuilder(XML_HEADER)
        pres.append("<p:presentation xmlns:a=\"$A_NS\" xmlns:r=\"$R_NS\" xmlns:p=\"$P_NS\" saveSubsetFonts=\"1\">")
        pres.append("<p:sldMasterIdLst><p:sldMasterId id=\"2147483648\" r:id=\"rId1\"/></p:sldMasterIdLst>")
        pres.append("<p:sldIdLst>")
        for (i in 1..n) pres.append("<p:sldId id=\"${255 + i}\" r:id=\"rId${i + 1}\"/>")
        pres.append("</p:sldIdLst>")
        pres.append("<p:sldSz cx=\"$SLIDE_W\" cy=\"$SLIDE_H\"/>")
        pres.append("<p:notesSz cx=\"6858000\" cy=\"9144000\"/>")
        pres.append("</p:presentation>")
        entries.add("ppt/presentation.xml" to pres.toString())

        val presRels = StringBuilder(XML_HEADER)
        presRels.append("<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">")
        presRels.append("<Relationship Id=\"rId1\" Type=\"$REL/slideMaster\" Target=\"slideMasters/slideMaster1.xml\"/>")
        for (i in 1..n) presRels.append("<Relationship Id=\"rId${i + 1}\" Type=\"$REL/slide\" Target=\"slides/slide$i.xml\"/>")
        presRels.append("</Relationships>")
        entries.add("ppt/_rels/presentation.xml.rels" to presRels.toString())

        // master
        entries.add(
            "ppt/slideMasters/slideMaster1.xml" to XML_HEADER +
                "<p:sldMaster xmlns:a=\"$A_NS\" xmlns:r=\"$R_NS\" xmlns:p=\"$P_NS\">" +
                "<p:cSld><p:bg><p:bgRef idx=\"1001\"><a:schemeClr val=\"bg1\"/></p:bgRef></p:bg>" +
                "<p:spTree><p:nvGrpSpPr><p:cNvPr id=\"1\" name=\"\"/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr>" +
                "<p:grpSpPr><a:xfrm><a:off x=\"0\" y=\"0\"/><a:ext cx=\"0\" cy=\"0\"/><a:chOff x=\"0\" y=\"0\"/><a:chExt cx=\"0\" cy=\"0\"/></a:xfrm></p:grpSpPr>" +
                "</p:spTree></p:cSld>" +
                "<p:clrMap bg1=\"lt1\" tx1=\"dk1\" bg2=\"lt2\" tx2=\"dk2\" accent1=\"accent1\" accent2=\"accent2\" accent3=\"accent3\" accent4=\"accent4\" accent5=\"accent5\" accent6=\"accent6\" hlink=\"hlink\" folHlink=\"folHlink\"/>" +
                "<p:sldLayoutIdLst><p:sldLayoutId id=\"2147483649\" r:id=\"rId1\"/></p:sldLayoutIdLst>" +
                "<p:txStyles><p:titleStyle/><p:bodyStyle/><p:otherStyle/></p:txStyles>" +
                "</p:sldMaster>"
        )
        entries.add(
            "ppt/slideMasters/_rels/slideMaster1.xml.rels" to XML_HEADER +
                "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
                "<Relationship Id=\"rId1\" Type=\"$REL/slideLayout\" Target=\"../slideLayouts/slideLayout1.xml\"/>" +
                "<Relationship Id=\"rId2\" Type=\"$REL/theme\" Target=\"../theme/theme1.xml\"/>" +
                "</Relationships>"
        )

        // layout
        entries.add(
            "ppt/slideLayouts/slideLayout1.xml" to XML_HEADER +
                "<p:sldLayout xmlns:a=\"$A_NS\" xmlns:r=\"$R_NS\" xmlns:p=\"$P_NS\" type=\"blank\" preserve=\"1\">" +
                "<p:cSld name=\"Blank\"><p:spTree><p:nvGrpSpPr><p:cNvPr id=\"1\" name=\"\"/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr>" +
                "<p:grpSpPr><a:xfrm><a:off x=\"0\" y=\"0\"/><a:ext cx=\"0\" cy=\"0\"/><a:chOff x=\"0\" y=\"0\"/><a:chExt cx=\"0\" cy=\"0\"/></a:xfrm></p:grpSpPr>" +
                "</p:spTree></p:cSld>" +
                "<p:clrMapOvr><a:masterClrMapping/></p:clrMapOvr></p:sldLayout>"
        )
        entries.add(
            "ppt/slideLayouts/_rels/slideLayout1.xml.rels" to XML_HEADER +
                "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
                "<Relationship Id=\"rId1\" Type=\"$REL/slideMaster\" Target=\"../slideMasters/slideMaster1.xml\"/>" +
                "</Relationships>"
        )

        entries.add("ppt/theme/theme1.xml" to THEME)

        for ((idx, slide) in list.withIndex()) {
            val num = idx + 1
            entries.add("ppt/slides/slide$num.xml" to slideXml(slide))
            entries.add(
                "ppt/slides/_rels/slide$num.xml.rels" to XML_HEADER +
                    "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
                    "<Relationship Id=\"rId1\" Type=\"$REL/slideLayout\" Target=\"../slideLayouts/slideLayout1.xml\"/>" +
                    "</Relationships>"
            )
        }

        return ZipPack.packStrings(entries)
    }

    private fun slideXml(slide: SlideSpec): String {
        val sb = StringBuilder(XML_HEADER)
        sb.append("<p:sld xmlns:a=\"$A_NS\" xmlns:r=\"$R_NS\" xmlns:p=\"$P_NS\"><p:cSld><p:spTree>")
        sb.append("<p:nvGrpSpPr><p:cNvPr id=\"1\" name=\"\"/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr>")
        sb.append("<p:grpSpPr><a:xfrm><a:off x=\"0\" y=\"0\"/><a:ext cx=\"0\" cy=\"0\"/><a:chOff x=\"0\" y=\"0\"/><a:chExt cx=\"0\" cy=\"0\"/></a:xfrm></p:grpSpPr>")

        if (slide.title.isNotBlank()) {
            sb.append("<p:sp><p:nvSpPr><p:cNvPr id=\"2\" name=\"Title\"/><p:cNvSpPr><a:spLocks noGrp=\"1\"/></p:cNvSpPr>")
            sb.append("<p:nvPr><p:ph type=\"title\"/></p:nvPr></p:nvSpPr>")
            sb.append("<p:spPr><a:xfrm><a:off x=\"457200\" y=\"274638\"/><a:ext cx=\"11277600\" cy=\"1143000\"/></a:xfrm>")
            sb.append("<a:prstGeom prst=\"rect\"><a:avLst/></a:prstGeom></p:spPr>")
            sb.append("<p:txBody><a:bodyPr anchor=\"b\"/><a:lstStyle/><a:p><a:r><a:rPr lang=\"ru-RU\" sz=\"3200\" b=\"1\" dirty=\"0\"/>")
            sb.append("<a:t>${xmlEsc(slide.title)}</a:t></a:r></a:p></p:txBody></p:sp>")
        }

        if (slide.bullets.isNotEmpty()) {
            sb.append("<p:sp><p:nvSpPr><p:cNvPr id=\"3\" name=\"Content\"/><p:cNvSpPr><a:spLocks noGrp=\"1\"/></p:cNvSpPr>")
            sb.append("<p:nvPr><p:ph idx=\"1\"/></p:nvPr></p:nvSpPr>")
            sb.append("<p:spPr><a:xfrm><a:off x=\"457200\" y=\"1600200\"/><a:ext cx=\"11277600\" cy=\"4525963\"/></a:xfrm>")
            sb.append("<a:prstGeom prst=\"rect\"><a:avLst/></a:prstGeom></p:spPr>")
            sb.append("<p:txBody><a:bodyPr><a:normAutofit/></a:bodyPr><a:lstStyle/>")
            for (bullet in slide.bullets) {
                sb.append("<a:p><a:pPr marL=\"342900\" indent=\"-342900\"><a:spcBef><a:spcPts val=\"600\"/></a:spcBef>")
                sb.append("<a:buFont typeface=\"Arial\"/><a:buChar char=\"•\"/></a:pPr>")
                sb.append("<a:r><a:rPr lang=\"ru-RU\" sz=\"2000\" dirty=\"0\"/><a:t>${xmlEsc(bullet)}</a:t></a:r></a:p>")
            }
            sb.append("</p:txBody></p:sp>")
        }

        sb.append("</p:spTree></p:cSld><p:clrMapOvr><a:masterClrMapping/></p:clrMapOvr></p:sld>")
        return sb.toString()
    }

    private val THEME = XML_HEADER +
        "<a:theme xmlns:a=\"$A_NS\" name=\"Office Theme\"><a:themeElements>" +
        "<a:clrScheme name=\"Office\">" +
        "<a:dk1><a:sysClr val=\"windowText\" lastClr=\"000000\"/></a:dk1><a:lt1><a:sysClr val=\"window\" lastClr=\"FFFFFF\"/></a:lt1>" +
        "<a:dk2><a:srgbClr val=\"44546A\"/></a:dk2><a:lt2><a:srgbClr val=\"E7E6E6\"/></a:lt2>" +
        "<a:accent1><a:srgbClr val=\"4472C4\"/></a:accent1><a:accent2><a:srgbClr val=\"ED7D31\"/></a:accent2><a:accent3><a:srgbClr val=\"A5A5A5\"/></a:accent3>" +
        "<a:accent4><a:srgbClr val=\"FFC000\"/></a:accent4><a:accent5><a:srgbClr val=\"5B9BD5\"/></a:accent5><a:accent6><a:srgbClr val=\"70AD47\"/></a:accent6>" +
        "<a:hlink><a:srgbClr val=\"0563C1\"/></a:hlink><a:folHlink><a:srgbClr val=\"954F72\"/></a:folHlink></a:clrScheme>" +
        "<a:fontScheme name=\"Office\"><a:majorFont><a:latin typeface=\"Calibri Light\"/><a:ea typeface=\"\"/><a:cs typeface=\"\"/></a:majorFont>" +
        "<a:minorFont><a:latin typeface=\"Calibri\"/><a:ea typeface=\"\"/><a:cs typeface=\"\"/></a:minorFont></a:fontScheme>" +
        "<a:fmtScheme name=\"Office\">" +
        "<a:fillStyleLst><a:solidFill><a:schemeClr val=\"phClr\"/></a:solidFill><a:solidFill><a:schemeClr val=\"phClr\"/></a:solidFill><a:solidFill><a:schemeClr val=\"phClr\"/></a:solidFill></a:fillStyleLst>" +
        "<a:lnStyleLst><a:ln w=\"6350\"><a:solidFill><a:schemeClr val=\"phClr\"/></a:solidFill></a:ln><a:ln w=\"6350\"><a:solidFill><a:schemeClr val=\"phClr\"/></a:solidFill></a:ln><a:ln w=\"6350\"><a:solidFill><a:schemeClr val=\"phClr\"/></a:solidFill></a:ln></a:lnStyleLst>" +
        "<a:effectStyleLst><a:effectStyle><a:effectLst/></a:effectStyle><a:effectStyle><a:effectLst/></a:effectStyle><a:effectStyle><a:effectLst/></a:effectStyle></a:effectStyleLst>" +
        "<a:bgFillStyleLst><a:solidFill><a:schemeClr val=\"phClr\"/></a:solidFill><a:solidFill><a:schemeClr val=\"phClr\"/></a:solidFill><a:solidFill><a:schemeClr val=\"phClr\"/></a:solidFill></a:bgFillStyleLst>" +
        "</a:fmtScheme></a:themeElements><a:objectDefaults/><a:extraClrSchemeLst/></a:theme>"
}

// =====================================================================================
// XLSX
// =====================================================================================

/** Генератор таблиц Excel (.xlsx): строки и столбцы, inline-строки. */
object XlsxWriter {
    private const val MAIN_NS = "http://schemas.openxmlformats.org/spreadsheetml/2006/main"

    fun build(rows: List<List<String>>, sheetName: String = "Лист1"): ByteArray {
        val safeName = sheetName.replace(Regex("[\\[\\]:*?/\\\\]"), " ").trim().take(31).ifEmpty { "Лист1" }

        val sheet = StringBuilder(XML_HEADER)
        sheet.append("<worksheet xmlns=\"$MAIN_NS\"><sheetData>")
        rows.forEachIndexed { r, row ->
            val rn = r + 1
            sheet.append("<row r=\"$rn\">")
            row.forEachIndexed { c, value ->
                if (value.isEmpty()) return@forEachIndexed
                val ref = colName(c) + rn
                sheet.append("<c r=\"$ref\" t=\"inlineStr\"><is><t xml:space=\"preserve\">${xmlEsc(value)}</t></is></c>")
            }
            sheet.append("</row>")
        }
        sheet.append("</sheetData></worksheet>")

        val workbook = XML_HEADER +
            "<workbook xmlns=\"$MAIN_NS\" xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\">" +
            "<sheets><sheet name=\"${xmlEsc(safeName)}\" sheetId=\"1\" r:id=\"rId1\"/></sheets></workbook>"

        val wbRels = XML_HEADER +
            "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
            "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet\" Target=\"worksheets/sheet1.xml\"/>" +
            "</Relationships>"

        val rootRels = XML_HEADER +
            "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
            "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"xl/workbook.xml\"/>" +
            "</Relationships>"

        val contentTypes = XML_HEADER +
            "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">" +
            "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>" +
            "<Default Extension=\"xml\" ContentType=\"application/xml\"/>" +
            "<Override PartName=\"/xl/workbook.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml\"/>" +
            "<Override PartName=\"/xl/worksheets/sheet1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/>" +
            "</Types>"

        return ZipPack.packStrings(
            listOf(
                "[Content_Types].xml" to contentTypes,
                "_rels/.rels" to rootRels,
                "xl/workbook.xml" to workbook,
                "xl/_rels/workbook.xml.rels" to wbRels,
                "xl/worksheets/sheet1.xml" to sheet.toString(),
            )
        )
    }

    /** 0 -> A, 25 -> Z, 26 -> AA */
    fun colName(index: Int): String {
        var n = index
        val sb = StringBuilder()
        while (true) {
            sb.insert(0, ('A' + (n % 26)))
            n = n / 26 - 1
            if (n < 0) break
        }
        return sb.toString()
    }
}

/** CSV с корректным экранированием (разделитель — запятая, для Excel с русской локалью — точка с запятой). */
object CsvWriter {
    fun build(rows: List<List<String>>, delimiter: Char = ';'): String = rows.joinToString("\r\n") { row ->
        row.joinToString(delimiter.toString()) { cell ->
            if (cell.contains(delimiter) || cell.contains('"') || cell.contains('\n') || cell.contains('\r')) {
                "\"" + cell.replace("\"", "\"\"") + "\""
            } else cell
        }
    }
}
