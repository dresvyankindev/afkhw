package com.afkhw.study.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color as AndroidColor
import android.view.View
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckBox
import androidx.compose.material.icons.rounded.CheckBoxOutlineBlank
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.LinkInteractionListener
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.afkhw.study.markdown.MarkdownParser
import com.afkhw.study.markdown.MathHtml
import com.afkhw.study.markdown.MathText
import com.afkhw.study.markdown.MdAlign
import com.afkhw.study.markdown.MdBlock
import com.afkhw.study.markdown.MdInline

/** Открытие страницы учебника по ссылке afkhw-book://id/страница; задаётся экраном чата. */
val LocalBookPageOpener = staticCompositionLocalOf<((bookId: String, pdfPage: Int) -> Unit)?> { null }

/**
 * Вес полужирного текста в ответах: ExtraBold (800) заметно жирнее обычного Roboto Bold
 * на тёмном фоне, а на шрифтах без 800 подставляется ближайший жирный (700/900).
 */
private val StrongWeight = FontWeight.ExtraBold

/**
 * Текст, в котором работают ссылки (http/https/www и [текст](url)), **жирный**, *курсив*.
 * Подходит для короткого однострочного/многострочного текста вроде домашнего задания.
 */
@Composable
fun InlineMarkdownText(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.bodyMedium,
    color: Color = MaterialTheme.colorScheme.onSurface,
) {
    val uriHandler = LocalUriHandler.current
    val linkColor = MaterialTheme.colorScheme.primary
    val openLink = rememberAppLinkOpener(uriHandler)
    val inlines = remember(text) { MarkdownParser.parseInline(text) }
    val annotated = remember(inlines, linkColor, openLink) {
        buildInlineString(inlines, linkColor, openLink = openLink)
    }
    Text(annotated, modifier = modifier, style = style, color = color)
}

/**
 * Открытие ссылок: обычные url — в браузере, afkhw-file://… — локальный созданный документ,
 * afkhw-book://id/страница — страница учебника в просмотрщике приложения.
 */
@Composable
private fun rememberAppLinkOpener(uriHandler: UriHandler): (String) -> Unit {
    val context = LocalContext.current
    val bookOpener = LocalBookPageOpener.current
    return remember(context, uriHandler, bookOpener) {
        { url ->
            when {
                url.startsWith(AFKHW_FILE_SCHEME) -> {
                    val id = url.removePrefix(AFKHW_FILE_SCHEME).trim('/')
                    val file = java.io.File(java.io.File(context.filesDir, "generated"), id)
                    val ok = id.matches(Regex("[A-Za-z0-9._-]+")) && file.exists() &&
                        com.afkhw.study.files.FileOpener.open(context, file)
                    if (!ok) Toast.makeText(context, "Не удалось открыть файл", Toast.LENGTH_SHORT).show()
                }
                url.startsWith(AFKHW_BOOK_SCHEME) -> {
                    val parts = url.removePrefix(AFKHW_BOOK_SCHEME).trim('/').split('/')
                    val bookId = parts.getOrNull(0).orEmpty()
                    val page = parts.getOrNull(1)?.toIntOrNull()
                    if (bookId.matches(Regex("[A-Za-z0-9_-]+")) && page != null && page > 0 && bookOpener != null) {
                        bookOpener(bookId, page)
                    } else {
                        Toast.makeText(context, "Не удалось открыть страницу учебника", Toast.LENGTH_SHORT).show()
                    }
                }
                else -> runCatching { uriHandler.openUri(url) }.onFailure {
                    Toast.makeText(context, "Не удалось открыть ссылку", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }
}

const val AFKHW_FILE_SCHEME = "afkhw-file://"
const val AFKHW_BOOK_SCHEME = "afkhw-book://"

/**
 * Полноценный рендер ответа агента: абзацы, заголовки, списки и списки-задачи, таблицы,
 * блоки кода с копированием, цитаты, разделители, ссылки, выделения и формулы LaTeX.
 */
@Composable
fun MarkdownContent(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.bodyLarge,
    color: Color = MaterialTheme.colorScheme.onSurface,
) {
    val uriHandler = LocalUriHandler.current
    // Формулы LaTeX прячем за маркерами, чтобы Markdown-парсер их не портил (подчёркивания, звёздочки и т. п.)
    val protected = remember(text) { MathText.protect(text) }
    val blocks = remember(protected) { MarkdownParser.parse(protected.text) }
    val linkColor = MaterialTheme.colorScheme.primary
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val openLink = rememberAppLinkOpener(uriHandler)
    val fontSizePx = style.fontSize.takeIf { it.isSp && it.value > 0f }?.value?.toInt() ?: 16

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        blocks.forEach { block ->
            // Блоки с формулами рисуем целиком в WebView с KaTeX (включая таблицы и пункты списков с формулами)
            val mathFragment = remember(block, protected) { MathHtml.blockFragment(block, protected.formulas) }
            if (mathFragment != null) {
                MathWebBlock(mathFragment, color = color, linkColor = linkColor, openLink = openLink, fontSizePx = fontSizePx)
                return@forEach
            }
            when (block) {
                is MdBlock.Paragraph -> {
                    val annotated = buildInlineString(block.inlines, linkColor, openLink)
                    Text(annotated, style = style, color = color)
                }

                is MdBlock.Heading -> {
                    val annotated = buildInlineString(block.inlines, linkColor, openLink)
                    val hs = when (block.level) {
                        1 -> MaterialTheme.typography.titleLarge
                        2 -> MaterialTheme.typography.titleMedium
                        else -> MaterialTheme.typography.titleSmall
                    }
                    Text(
                        annotated,
                        style = hs.copy(fontWeight = StrongWeight, lineHeight = hs.fontSize * 1.3f),
                        color = color,
                        modifier = Modifier.padding(top = if (block.level == 1) 4.dp else 2.dp),
                    )
                }

                is MdBlock.ListItem -> MarkdownListItem(block, style, color, linkColor, muted, openLink)

                is MdBlock.CodeBlock -> MarkdownCodeBlock(block, color, muted)

                is MdBlock.Quote -> {
                    val annotated = buildInlineString(block.inlines, linkColor, openLink)
                    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                        Box(
                            Modifier
                                .width(3.dp)
                                .fillMaxHeight()
                                .background(linkColor.copy(alpha = 0.6f), RoundedCornerShape(2.dp))
                        )
                        Text(
                            annotated,
                            style = style,
                            color = muted,
                            modifier = Modifier.padding(start = 12.dp),
                        )
                    }
                }

                is MdBlock.Table -> MarkdownTable(block, style, color, linkColor, openLink)

                MdBlock.Divider -> HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
        }
    }
}

@Composable
private fun MarkdownListItem(
    block: MdBlock.ListItem,
    style: TextStyle,
    color: Color,
    linkColor: Color,
    muted: Color,
    openLink: (String) -> Unit,
) {
    val annotated = buildInlineString(block.inlines, linkColor, openLink)
    Row(Modifier.fillMaxWidth().padding(start = (block.depth * 16).dp)) {
        if (block.checked == null) {
            Text(
                block.marker,
                style = style,
                color = muted,
                modifier = Modifier.width(if (block.marker == "•") 16.dp else 26.dp),
            )
        } else {
            Box(Modifier.width(26.dp).padding(top = 2.dp)) {
                Icon(
                    if (block.checked) Icons.Rounded.CheckBox else Icons.Rounded.CheckBoxOutlineBlank,
                    contentDescription = if (block.checked) "Выполнено" else "Не выполнено",
                    tint = if (block.checked) MaterialTheme.colorScheme.primary else muted,
                    modifier = Modifier.size(19.dp),
                )
            }
        }
        Text(annotated, style = style, color = color, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun MarkdownCodeBlock(block: MdBlock.CodeBlock, color: Color, muted: Color) {
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    val shape = RoundedCornerShape(12.dp)
    val bg = MaterialTheme.colorScheme.surfaceVariant
    val border = MaterialTheme.colorScheme.outlineVariant
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(bg)
            .border(1.dp, border, shape)
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                block.lang?.takeIf { it.isNotBlank() }?.lowercase() ?: "код",
                style = MaterialTheme.typography.labelSmall,
                color = muted,
                modifier = Modifier.weight(1f),
            )
            TextButton(
                onClick = {
                    clipboard.setText(AnnotatedString(block.code))
                    Toast.makeText(context, "Код скопирован", Toast.LENGTH_SHORT).show()
                },
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                modifier = Modifier.height(30.dp),
            ) {
                Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(4.dp))
                Text("Копировать", style = MaterialTheme.typography.labelSmall)
            }
        }
        Text(
            block.code,
            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace, lineHeight = 1.45.em, fontSize = 13.sp),
            color = color,
            softWrap = false,
            modifier = Modifier.horizontalScroll(rememberScrollState()).padding(start = 12.dp, end = 12.dp, top = 2.dp, bottom = 10.dp),
        )
    }
}

@Composable
private fun MarkdownTable(
    table: MdBlock.Table,
    style: TextStyle,
    color: Color,
    linkColor: Color,
    openLink: (String) -> Unit,
) {
    val cols = table.columns
    if (cols == 0) return
    val cellStyle = remember(style) { style.copy(fontSize = 14.sp, lineHeight = 19.sp) }
    val fontScale = LocalDensity.current.fontScale
    val weights = remember(table, fontScale) {
        val rows = listOf(table.header) + table.rows
        FloatArray(cols) { c ->
            val maxLen = rows.maxOf { row -> plainLength(row.getOrNull(c).orEmpty()) }
            // Ширина в dp с отступами. Длинные абзацы всё равно переносим внутри ячейки.
            20f + maxLen.coerceIn(9, 32) * 8f * fontScale
        }
    }
    val shape = RoundedCornerShape(14.dp)
    val grid = MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)
    val headerBg = MaterialTheme.colorScheme.surfaceVariant
    val bodyBg = MaterialTheme.colorScheme.surface
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val tableWidth = maxOf(maxWidth, weights.sum().dp)
        val scroll = rememberScrollState()
        Box(Modifier.fillMaxWidth().drawWithContent {
            drawContent()
            val range = scroll.maxValue
            if (range > 0 && range != Int.MAX_VALUE) {
                val thumb = size.width * size.width / (size.width + range)
                val x = (size.width - thumb) * scroll.value / range
                val y = size.height - 2.dp.toPx()
                drawLine(linkColor.copy(alpha = 0.6f), Offset(x, y), Offset(x + thumb, y), 3.dp.toPx())
            }
        }.padding(bottom = if (tableWidth > maxWidth) 6.dp else 0.dp).horizontalScroll(scroll)) {
            Column(
                Modifier
                    .width(tableWidth)
                    .clip(shape)
                    .background(bodyBg)
                    .border(1.dp, grid, shape)
            ) {
                TableRowView(table.header, true, weights, table, cellStyle, color, linkColor, openLink, grid, headerBg)
                table.rows.forEach { row ->
                    HorizontalDivider(thickness = 1.dp, color = grid)
                    TableRowView(row, false, weights, table, cellStyle, color, linkColor, openLink, grid, Color.Transparent)
                }
            }
        }
    }
}

@Composable
private fun TableRowView(
    cells: List<List<MdInline>>,
    header: Boolean,
    weights: FloatArray,
    table: MdBlock.Table,
    cellStyle: TextStyle,
    color: Color,
    linkColor: Color,
    openLink: (String) -> Unit,
    grid: Color,
    rowBg: Color,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .background(rowBg)
    ) {
        for (c in 0 until table.columns) {
            if (c > 0) Box(Modifier.width(1.dp).fillMaxHeight().background(grid))
            val annotated = buildInlineString(cells.getOrElse(c) { emptyList() }, linkColor, openLink)
            val align = when (table.alignAt(c)) {
                MdAlign.CENTER -> TextAlign.Center
                MdAlign.RIGHT -> TextAlign.End
                MdAlign.LEFT -> TextAlign.Start
            }
            Box(Modifier.weight(weights[c]).padding(horizontal = 10.dp, vertical = 8.dp)) {
                Text(
                    annotated,
                    style = if (header) cellStyle.copy(fontWeight = StrongWeight) else cellStyle,
                    color = color,
                    textAlign = align,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

private fun plainLength(nodes: List<MdInline>): Int {
    var n = 0
    for (node in nodes) {
        n += when (node) {
            is MdInline.Text -> node.text.length
            is MdInline.Code -> node.text.length
            is MdInline.Bold -> plainLength(node.children)
            is MdInline.Italic -> plainLength(node.children)
            is MdInline.Strike -> plainLength(node.children)
            is MdInline.Link -> plainLength(node.children)
        }
    }
    return n
}

// ---------- Формулы LaTeX через офлайн-KaTeX в WebView ----------

@SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
@Composable
private fun MathWebBlock(
    fragmentHtml: String,
    color: Color,
    linkColor: Color,
    openLink: (String) -> Unit,
    fontSizePx: Int = 16,
    modifier: Modifier = Modifier,
) {
    val heightState = remember(fragmentHtml) { mutableIntStateOf(0) }
    val latestOpenLink by rememberUpdatedState(openLink)
    val html = remember(fragmentHtml, color, linkColor, fontSizePx) {
        MathHtml.page(fragmentHtml, cssColor(color), cssColor(linkColor), fontSizePx = fontSizePx)
    }
    AndroidView(
        modifier = modifier.fillMaxWidth().height(if (heightState.intValue > 0) heightState.intValue.dp else 44.dp),
        factory = { ctx -> MathWebView(ctx) },
        update = { wv ->
            wv.bridge.onHeight = { h -> wv.post { heightState.intValue = h.coerceIn(1, 6000) } }
            wv.bridge.onLink = { url -> wv.post { latestOpenLink(url) } }
            wv.loadOnce(html)
        },
    )
}

private fun cssColor(c: Color): String = String.format("#%06X", 0xFFFFFF and c.toArgb())

private class MathBridge {
    @Volatile var onHeight: ((Int) -> Unit)? = null
    @Volatile var onLink: ((String) -> Unit)? = null

    @JavascriptInterface
    fun height(h: Int) {
        onHeight?.invoke(h)
    }

    @JavascriptInterface
    fun link(url: String) {
        onLink?.invoke(url)
    }
}

@SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
private class MathWebView(context: Context) : WebView(context) {
    val bridge = MathBridge()
    private var loadedHtml: String? = null

    init {
        setBackgroundColor(AndroidColor.TRANSPARENT)
        overScrollMode = View.OVER_SCROLL_NEVER
        isVerticalScrollBarEnabled = false
        isHorizontalScrollBarEnabled = false
        settings.apply {
            javaScriptEnabled = true
            // KaTeX лежит в assets/katex/ и грузится по base URL file:///android_asset/katex/
            allowFileAccess = true
            allowContentAccess = false
            @Suppress("DEPRECATION")
            allowFileAccessFromFileURLs = false
            @Suppress("DEPRECATION")
            allowUniversalAccessFromFileURLs = false
            domStorageEnabled = false
            databaseEnabled = false
            setSupportZoom(false)
            builtInZoomControls = false
            displayZoomControls = false
            textZoom = 100
            cacheMode = WebSettings.LOAD_NO_CACHE
            mediaPlaybackRequiresUserGesture = true
        }
        addJavascriptInterface(bridge, "Afkhw")
        webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                return intercept(request.url?.toString())
            }

            @Deprecated("Deprecated in Java")
            override fun shouldOverrideUrlLoading(view: WebView, url: String): Boolean {
                return intercept(url)
            }

            private fun intercept(url: String?): Boolean {
                if (url == null) return true
                if (url.startsWith(MathHtml.KATEX_BASE_URL)) return false
                bridge.onLink?.invoke(url)
                return true
            }
        }
    }

    fun loadOnce(html: String) {
        if (loadedHtml == html) return
        loadedHtml = html
        loadDataWithBaseURL(MathHtml.KATEX_BASE_URL, html, "text/html", "utf-8", null)
    }
}

private fun buildInlineString(
    nodes: List<MdInline>,
    linkColor: Color,
    openLink: (String) -> Unit,
): AnnotatedString = buildAnnotatedString {
    appendInlines(this, nodes, linkColor, openLink)
}

private fun appendInlines(
    b: AnnotatedString.Builder,
    nodes: List<MdInline>,
    linkColor: Color,
    openLink: (String) -> Unit,
) {
    nodes.forEach { node ->
        when (node) {
            is MdInline.Text -> b.append(node.text)
            is MdInline.Bold -> b.withStyle(SpanStyle(fontWeight = StrongWeight)) {
                appendInlines(this, node.children, linkColor, openLink)
            }
            is MdInline.Italic -> b.withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                appendInlines(this, node.children, linkColor, openLink)
            }
            is MdInline.Strike -> b.withStyle(SpanStyle(textDecoration = TextDecoration.LineThrough)) {
                appendInlines(this, node.children, linkColor, openLink)
            }
            is MdInline.Code -> b.withStyle(
                SpanStyle(
                    fontFamily = FontFamily.Monospace,
                    background = linkColor.copy(alpha = 0.14f),
                    fontSize = 0.92.em,
                )
            ) {
                append(node.text)
            }
            is MdInline.Link -> {
                val styles = TextLinkStyles(
                    style = SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline, fontWeight = FontWeight.Medium),
                )
                b.withLink(LinkAnnotation.Url(node.url, styles, object : LinkInteractionListener {
                    override fun onClick(link: LinkAnnotation) {
                        openLink(node.url)
                    }
                })) {
                    appendInlines(this, node.children, linkColor, openLink)
                }
            }
        }
    }
}
