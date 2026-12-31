package com.afkhw.study.markdown

/**
 * Превращает блок Markdown с формулами (после [MathText.protect]) в HTML-фрагмент и целую страницу
 * для WebView с офлайн-KaTeX. Без Android-зависимостей — тестируется на JVM.
 */
object MathHtml {
    /** База для относительных путей: в APK файлы KaTeX лежат в assets/katex/. */
    const val KATEX_BASE_URL = "file:///android_asset/katex/"

    /** HTML-фрагмент блока, если в нём есть формулы; null — формул нет, рисуем обычным Compose-текстом. */
    fun blockFragment(block: MdBlock, formulas: List<MathText.Formula>): String? {
        if (block is MdBlock.Table) return tableFragment(block, formulas)
        val nodes: List<MdInline> = when (block) {
            is MdBlock.Paragraph -> block.inlines
            is MdBlock.Heading -> block.inlines
            is MdBlock.ListItem -> block.inlines
            is MdBlock.Quote -> block.inlines
            else -> return null
        }
        if (!containsMarker(nodes)) return null
        val inner = inlineHtml(nodes, formulas).replace("\n", "<br>")
        return when (block) {
            is MdBlock.Heading -> "<h${block.level}>$inner</h${block.level}>"
            is MdBlock.ListItem -> {
                val marker = listMarker(block)
                "<div class=\"li\" style=\"margin-left:${block.depth * 14}px\"><span class=\"mk\">${esc(marker)}</span>$inner</div>"
            }
            is MdBlock.Quote -> "<blockquote>$inner</blockquote>"
            else -> "<p>$inner</p>"
        }
    }

    /** Маркер пункта списка: для пунктов-задач — галочка. */
    fun listMarker(block: MdBlock.ListItem): String = when (block.checked) {
        true -> "☑"
        false -> "☐"
        null -> block.marker
    }

    private fun tableFragment(table: MdBlock.Table, formulas: List<MathText.Formula>): String? {
        val all = listOf(table.header) + table.rows
        if (!all.any { row -> row.any { containsMarker(it) } }) return null
        val cols = table.columns
        if (cols == 0) return null
        return buildString {
            append("<div class=\"tbl\"><table><thead><tr>")
            for (c in 0 until cols) {
                append("<th style=\"text-align:${cssAlign(table.alignAt(c))}\">")
                append(inlineHtml(table.header.getOrElse(c) { emptyList() }, formulas))
                append("</th>")
            }
            append("</tr></thead><tbody>")
            for (row in table.rows) {
                append("<tr>")
                for (c in 0 until cols) {
                    append("<td style=\"text-align:${cssAlign(table.alignAt(c))}\">")
                    append(inlineHtml(row.getOrElse(c) { emptyList() }, formulas))
                    append("</td>")
                }
                append("</tr>")
            }
            append("</tbody></table></div>")
        }
    }

    private fun cssAlign(a: MdAlign): String = when (a) {
        MdAlign.LEFT -> "left"
        MdAlign.CENTER -> "center"
        MdAlign.RIGHT -> "right"
    }

    private fun containsMarker(nodes: List<MdInline>): Boolean {
        for (n in nodes) {
            when (n) {
                is MdInline.Text -> if (MathText.hasMarker(n.text)) return true
                is MdInline.Bold -> if (containsMarker(n.children)) return true
                is MdInline.Italic -> if (containsMarker(n.children)) return true
                is MdInline.Strike -> if (containsMarker(n.children)) return true
                is MdInline.Link -> if (containsMarker(n.children)) return true
                is MdInline.Code -> Unit
            }
        }
        return false
    }

    private fun inlineHtml(nodes: List<MdInline>, formulas: List<MathText.Formula>): String = buildString {
        for (n in nodes) {
            when (n) {
                is MdInline.Text -> append(textWithMath(n.text, formulas))
                is MdInline.Bold -> append("<strong>").append(inlineHtml(n.children, formulas)).append("</strong>")
                is MdInline.Italic -> append("<em>").append(inlineHtml(n.children, formulas)).append("</em>")
                is MdInline.Strike -> append("<s>").append(inlineHtml(n.children, formulas)).append("</s>")
                is MdInline.Code -> append("<code>").append(esc(n.text)).append("</code>")
                is MdInline.Link -> append("<a href=\"").append(attr(n.url)).append("\">")
                    .append(inlineHtml(n.children, formulas)).append("</a>")
            }
        }
    }

    /** Экранированный текст, в котором маркеры формул заменены на span'ы с data-tex. */
    private fun textWithMath(text: String, formulas: List<MathText.Formula>): String {
        if (!MathText.hasMarker(text)) return esc(text)
        val escaped = esc(text)
        return MathText.placeholderRegex.replace(escaped) { m ->
            val idx = m.groupValues[1].toIntOrNull()
            val f = idx?.let { formulas.getOrNull(it) }
            if (f == null) "" else mathSpan(f)
        }
    }

    fun mathSpan(f: MathText.Formula): String =
        "<span class=\"math\" data-display=\"${if (f.display) 1 else 0}\" data-tex=\"${attr(f.tex)}\"></span>"

    /** Полная HTML-страница для WebView: тёмный/светлый цвет берётся из темы приложения. */
    fun page(fragmentHtml: String, textColor: String, linkColor: String, fontSizePx: Int = 16): String {
        val fs = fontSizePx.coerceIn(10, 28)
        val h1 = fs + 4
        val h2 = fs + 2
        val h3 = fs
        return buildString {
            append("<!DOCTYPE html><html lang=\"ru\"><head><meta charset=\"utf-8\">")
            append("<meta name=\"viewport\" content=\"width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no\">")
            append("<link rel=\"stylesheet\" href=\"katex.min.css\">")
            append("<script src=\"katex.min.js\"></script>")
            append("<style>")
            append("html,body{margin:0;padding:0;background:transparent;color:$textColor;")
            append("font-family:system-ui,-apple-system,'Segoe UI',Roboto,Arial,sans-serif;font-size:${fs}px;line-height:1.42;")
            append("overflow:hidden;word-wrap:break-word;overflow-wrap:anywhere;-webkit-tap-highlight-color:transparent;}")
            append("p{margin:0 0 0.25em 0}p:last-child{margin-bottom:0}")
            append("h1{font-size:${h1}px;font-weight:700;margin:0 0 0.2em 0}h2{font-size:${h2}px;font-weight:700;margin:0 0 0.2em 0}")
            append("h3{font-size:${h3}px;font-weight:700;margin:0 0 0.2em 0}")
            append(".li{margin:0.1em 0}.mk{display:inline-block;min-width:1.1em;opacity:0.7}")
            append("blockquote{margin:0;padding:0 0 0 10px;border-left:3px solid $linkColor;opacity:0.9}")
            append("a{color:$linkColor;text-decoration:underline}")
            append("code{font-family:monospace;background:rgba(127,127,127,0.2);padding:0 4px;border-radius:4px}")
            append("strong,b{font-weight:800}")
            append("#c{display:flow-root}")
            append(".tbl,.math{max-width:100%;overflow-x:auto;overflow-y:hidden;overscroll-behavior-x:contain;scrollbar-width:none}")
            append(".tbl::-webkit-scrollbar,.math::-webkit-scrollbar{display:none}")
            append(".wide{padding-bottom:6px;background:linear-gradient($linkColor,$linkColor) no-repeat left bottom}")
            append(".tbl{margin:0.35em 0}")
            append("table{border-collapse:collapse;min-width:100%;font-size:0.95em}")
            append("th,td{min-width:5.5em;border:1px solid rgba(127,127,127,0.35);padding:5px 8px;vertical-align:top}")
            append("th{font-weight:800;background:rgba(127,127,127,0.14)}")
            append(".math{display:inline-block;vertical-align:middle;white-space:nowrap;overflow-wrap:normal}")
            append(".math[data-display='1']{display:block;margin:0.35em 0}")
            append(".katex{font-size:1.06em}.math>.katex-display{width:max-content;min-width:100%;margin:0;text-align:center}")
            append(".tbl .math{overflow:visible;max-width:none}")
            append("</style></head><body><div id=\"c\">")
            append(fragmentHtml)
            append("</div><script>")
            append("(function(){")
            append("var root=document.getElementById('c');")
            // Индикатор виден и в WebView, где системные полосы прокрутки скрыты.
            append("""
                function positionBar(el){
                    var range=el.scrollWidth-el.clientWidth;
                    el.style.backgroundPositionX=(range>0 ? 100*el.scrollLeft/range : 0)+'%';
                }
                function report(){
                    root.querySelectorAll('.tbl,.math').forEach(function(el){
                        if(el.closest('table')) return;
                        var wide=el.scrollWidth>el.clientWidth+1;
                        el.classList.toggle('wide',wide);
                        if(wide){
                            el.style.backgroundSize=(100*el.clientWidth/el.scrollWidth)+'% 3px';
                            positionBar(el);
                        }
                    });
                    var h=Math.ceil(root.getBoundingClientRect().height)+2;
                    if(window.Afkhw&&window.Afkhw.height)window.Afkhw.height(h);
                }
                root.addEventListener('scroll',function(e){positionBar(e.target);},true);
            """)
            append("function render(){var els=document.querySelectorAll('[data-tex]');for(var i=0;i<els.length;i++){var el=els[i];")
            append("try{katex.render(el.getAttribute('data-tex'),el,{displayMode:el.getAttribute('data-display')==='1',throwOnError:false,strict:'ignore',trust:false});}")
            append("catch(e){el.textContent=el.getAttribute('data-tex');}}report();}")
            append("document.addEventListener('click',function(e){var t=e.target;while(t&&t.tagName!=='A'){t=t.parentElement;}")
            append("if(t){e.preventDefault();var u=t.getAttribute('href');if(u&&window.Afkhw&&window.Afkhw.link)window.Afkhw.link(u);}},true);")
            append("try{render();}catch(e){report();}")
            append("if(document.fonts&&document.fonts.ready){document.fonts.ready.then(report).catch(function(){});}")
            append("window.addEventListener('resize',report);")
            append("})();")
            append("</script></body></html>")
        }
    }

    private fun esc(s: String): String = buildString(s.length + 8) {
        for (ch in s) {
            when (ch) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                else -> append(ch)
            }
        }
    }

    private fun attr(s: String): String = buildString(s.length + 8) {
        for (ch in s) {
            when (ch) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                '\n' -> append("&#10;")
                '\r' -> Unit
                else -> append(ch)
            }
        }
    }
}
