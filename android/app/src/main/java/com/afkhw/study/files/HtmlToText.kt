package com.afkhw.study.files

/** Превращение HTML-страницы в читаемый текст (без зависимостей). */
object HtmlToText {
    private val scriptRe = Regex("(?is)<(script|style|noscript|svg|template)\\b[^>]*>.*?</\\1\\s*>")
    private val commentRe = Regex("(?s)<!--.*?-->")
    private val titleRe = Regex("(?is)<title[^>]*>(.*?)</title>")
    private val entityRe = Regex("&(#x[0-9a-fA-F]+|#[0-9]+|[a-zA-Z][a-zA-Z0-9]+);")

    private val entities = mapOf(
        "nbsp" to " ", "amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'",
        "laquo" to "«", "raquo" to "»", "mdash" to "—", "ndash" to "–", "hellip" to "…",
        "lsquo" to "‘", "rsquo" to "’", "ldquo" to "“", "rdquo" to "”", "copy" to "©",
        "reg" to "®", "trade" to "™", "bull" to "•", "middot" to "·", "times" to "×",
        "deg" to "°", "plusmn" to "±", "numero" to "№", "sect" to "§", "euro" to "€",
        "pound" to "£", "yen" to "¥", "cent" to "¢", "frac12" to "½", "frac14" to "¼",
        "frac34" to "¾", "rarr" to "→", "larr" to "←", "harr" to "↔", "infin" to "∞",
        "ne" to "≠", "le" to "≤", "ge" to "≥", "minus" to "−", "sum" to "∑", "radic" to "√",
        "alpha" to "α", "beta" to "β", "gamma" to "γ", "delta" to "δ", "pi" to "π", "mu" to "μ",
        "shy" to "", "zwj" to "", "zwnj" to "",
    )

    fun decodeEntities(s: String): String = entityRe.replace(s) { m ->
        val e = m.groupValues[1]
        when {
            e.startsWith("#x") || e.startsWith("#X") -> e.substring(2).toIntOrNull(16)?.let { codeToStr(it) } ?: m.value
            e.startsWith("#") -> e.substring(1).toIntOrNull()?.let { codeToStr(it) } ?: m.value
            else -> entities[e.lowercase()] ?: m.value
        }
    }

    private fun codeToStr(code: Int): String {
        if (code <= 0 || code > 0x10FFFF) return ""
        // управляющие символы не нужны
        if (code < 32 && code != 9 && code != 10 && code != 13) return ""
        return String(Character.toChars(code))
    }

    fun title(html: String): String? {
        val m = titleRe.find(html) ?: return null
        val t = decodeEntities(m.groupValues[1].replace(Regex("<[^>]+>"), "")).replace(Regex("\\s+"), " ").trim()
        return t.ifEmpty { null }
    }

    fun extract(html: String): String {
        var s = html
        s = commentRe.replace(s, " ")
        s = scriptRe.replace(s, " ")
        // <head> без title нам не нужен, но если там есть текст — оставим только body
        val bodyStart = s.indexOf("<body", ignoreCase = true)
        if (bodyStart >= 0) {
            val open = s.indexOf('>', bodyStart)
            if (open > 0) s = s.substring(open + 1)
        }
        s = s.replace(Regex("(?i)<br\\s*/?>"), "\n")
        s = s.replace(Regex("(?i)</(p|div|li|tr|h[1-6]|section|article|header|footer|blockquote|pre|table|ul|ol|dd|dt)\\s*>"), "\n")
        s = s.replace(Regex("(?i)<(li|tr|dt)\\b[^>]*>"), "\n• ")
        s = s.replace(Regex("(?i)</t[dh]\\s*>"), "  ")
        s = s.replace(Regex("(?i)<hr\\b[^>]*>"), "\n——————\n")
        s = s.replace(Regex("(?s)<[^>]+>"), "")
        s = decodeEntities(s)
        val lines = s.replace("\r\n", "\n").replace('\r', '\n').split('\n').map { line ->
            line.replace('\u00A0', ' ').replace(Regex("[ \\t\\f\\u000B]+"), " ").trim()
        }
        val out = StringBuilder()
        var blank = 0
        for (l in lines) {
            if (l.isEmpty()) {
                blank++
                if (blank > 1 || out.isEmpty()) continue
                out.append('\n')
            } else {
                blank = 0
                if (out.isNotEmpty() && !out.endsWith("\n")) out.append('\n')
                out.append(l).append('\n')
            }
        }
        return out.toString().trim()
    }
}
