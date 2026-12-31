package com.afkhw.study.data

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/** Работа с датами в форматах ЭПОС: YYYY-MM-DD (ключи дней) и DD.MM.YYYY (запросы). */
object Dates {
    private val RU: Locale = Locale.forLanguageTag("ru")

    fun now(): LocalDate = LocalDate.now()

    fun todayYmd(): String = toYmd(now())

    fun toYmd(d: LocalDate): String =
        "%04d-%02d-%02d".format(Locale.US, d.year, d.monthValue, d.dayOfMonth)

    fun parseYmd(s: String?): LocalDate? {
        if (s == null) return null
        val m = Regex("^(\\d{4})-(\\d{2})-(\\d{2})").find(s.trim()) ?: return null
        return runCatching { LocalDate.of(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt()) }.getOrNull()
    }

    /** LocalDate -> "DD.MM.YYYY" (формат запросов ЭПОС). */
    fun formatDmy(d: LocalDate): String =
        "%02d.%02d.%04d".format(Locale.US, d.dayOfMonth, d.monthValue, d.year)

    /** "YYYY-MM-DD" -> "DD.MM.YYYY". */
    fun ymdToDmy(ymd: String?): String {
        val d = parseYmd(ymd) ?: return ""
        return formatDmy(d)
    }

    /** "DD.MM.YYYY" (или ISO) -> "YYYY-MM-DD". */
    fun dmyToYmd(s: String?): String? {
        if (s.isNullOrBlank()) return null
        Regex("^(\\d{2})\\.(\\d{2})\\.(\\d{4})").find(s.trim())?.let {
            return "${it.groupValues[3]}-${it.groupValues[2]}-${it.groupValues[1]}"
        }
        return parseYmd(s)?.let { toYmd(it) }
    }

    private val WEEKDAYS_FULL = arrayOf("", "Понедельник", "Вторник", "Среда", "Четверг", "Пятница", "Суббота", "Воскресенье")
    private val WEEKDAYS_SHORT = arrayOf("", "Пн", "Вт", "Ср", "Чт", "Пт", "Сб", "Вс")
    private val MONTHS_GEN = arrayOf(
        "", "января", "февраля", "марта", "апреля", "мая", "июня",
        "июля", "августа", "сентября", "октября", "ноября", "декабря",
    )

    fun weekdayFull(d: LocalDate): String = WEEKDAYS_FULL[d.dayOfWeek.value]
    fun weekdayShort(d: LocalDate): String = WEEKDAYS_SHORT[d.dayOfWeek.value]
    fun monthGen(d: LocalDate): String = MONTHS_GEN[d.monthValue]

    /** "Среда, 31 декабря" */
    fun longDate(d: LocalDate): String = "${weekdayFull(d)}, ${d.dayOfMonth} ${monthGen(d)}"

    /** "31 дек" — для компактных подписей. */
    fun shortDate(d: LocalDate): String {
        val m = d.month.getDisplayName(TextStyle.SHORT, RU).trimEnd('.')
        return "${d.dayOfMonth} $m"
    }

    fun dayOfWeek(d: LocalDate): DayOfWeek = d.dayOfWeek
}
