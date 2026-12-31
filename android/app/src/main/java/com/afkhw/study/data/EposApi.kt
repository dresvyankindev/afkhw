package com.afkhw.study.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.util.concurrent.TimeUnit

class EposException(
    message: String,
    val status: Int = 0,
    val kind: String = KIND_ERROR,
    val body: String? = null,
) : Exception(message) {
    val isAuth: Boolean get() = kind == KIND_AUTH

    companion object {
        const val KIND_AUTH = "auth"
        const val KIND_ERROR = "error"
        const val KIND_NETWORK = "network"
    }
}

data class EposIds(
    val profileId: Long,
    val userId: Long?,
    val academicYearId: Long?,
    val classUnitId: Long?,
    val groupIds: List<Long>,
)

data class EposAuthInfo(val profileId: Long?, val userId: Long?) {
    val isValid: Boolean get() = profileId != null
}

object EposCookies {
    /** "a=1; b=2=3" -> {a: "1", b: "2=3"} (порт parseCookieHeader из scripts/epos/lib/cookies.mjs). */
    fun parse(header: String?): Map<String, String> {
        if (header.isNullOrBlank()) return emptyMap()
        val map = LinkedHashMap<String, String>()
        for (part in header.split(';')) {
            val p = part.trim()
            val i = p.indexOf('=')
            if (i <= 0) continue
            val name = p.substring(0, i).trim()
            val value = p.substring(i + 1).trim()
            if (name.isNotEmpty()) map[name] = value
        }
        return map
    }

    fun build(map: Map<String, String>): String = map.entries.joinToString("; ") { "${it.key}=${it.value}" }

    fun parseAuth(header: String?): EposAuthInfo {
        val c = parse(header)
        return EposAuthInfo(
            profileId = c["profile_id"]?.toLongOrNull() ?: c["user_id"]?.toLongOrNull(),
            userId = c["user_id"]?.toLongOrNull(),
        )
    }

    /** Есть ли в cookie заголовке сессия edu-epos (auth_token + profile_id). */
    fun hasSession(header: String?): Boolean {
        val c = parse(header)
        return !c["auth_token"].isNullOrBlank() && !c["profile_id"].isNullOrBlank()
    }
}

object EposDefaults {
    const val BASE_URL = "https://edu-epos.permkrai.ru"
    const val LOGIN_START_URL = "https://epos.permkrai.ru/"
    const val USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/159.0.0.0 Safari/537.36 Edg/159.0.0.0"

    fun httpClient(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(40, TimeUnit.SECONDS)
        .callTimeout(60, TimeUnit.SECONDS)
        .build()
}

/** Выбор текущего учебного года из /core/api/academic_years (порт pickAcademicYear). */
object AcademicYears {
    // Для архива нельзя брать is_current или последний год вместо запрошенного.
    fun forMonth(years: JsonArray, month: YearMonth, today: LocalDate = LocalDate.now()): Long? {
        val entries = years.filterIsInstance<JsonObject>()
        val dated = entries.firstOrNull { y ->
            val start = parseAnyDate(y["begin_date"] ?: y["date_begin"] ?: y["start_date"] ?: y["date_from"])
            val end = parseAnyDate(y["end_date"] ?: y["date_end"] ?: y["date_to"])
            start != null && end != null && start <= month.atEndOfMonth() && end >= month.atDay(1)
        }
        if (dated != null) return dated.long("id")
        val year = month.minusMonths(8).year // сентябрь — август
        val named = entries.firstOrNull { y ->
            val name = y.str("name").orEmpty()
            name.contains(year.toString()) && name.contains((year + 1).toString())
        }
        if (named != null) return named.long("id")
        if (today.minusMonths(8).year != year) return null
        return entries.firstOrNull { it.bool("is_current") || it.bool("current") }?.long("id")
    }

    fun pick(years: JsonArray, now: LocalDate = LocalDate.now()): JsonObject? {
        if (years.isEmpty()) return null
        val objects = years.filterIsInstance<JsonObject>()
        if (objects.isEmpty()) return null

        objects.firstOrNull { it.bool("is_current") || it.bool("current") }?.let { return it }

        val y1 = if (now.monthValue >= 8) now.year else now.year - 1
        objects.firstOrNull { y ->
            val name = y.str("name") ?: return@firstOrNull false
            name.contains(y1.toString()) && name.contains((y1 + 1).toString())
        }?.let { return it }

        objects.firstOrNull { y ->
            val b = parseAnyDate(y["begin_date"] ?: y["date_begin"] ?: y["start_date"] ?: y["date_from"])
            val e = parseAnyDate(y["end_date"] ?: y["date_end"] ?: y["date_to"])
            b != null && e != null && !now.isBefore(b) && !now.isAfter(e)
        }?.let { return it }

        return objects.last()
    }

    private fun parseAnyDate(el: JsonElement?): LocalDate? {
        if (el == null || el is JsonNull) return null
        if (el is JsonPrimitive) {
            val raw = el.asStr() ?: return null
            raw.trim().toDoubleOrNull()?.let { v ->
                val ms = if (v > 1e12) v.toLong() else (v * 1000).toLong()
                return Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate()
            }
            Dates.dmyToYmd(raw)?.let { Dates.parseYmd(it)?.let { d -> return d } }
        }
        return null
    }
}

/**
 * HTTP-клиент API ЭПОС. Авторизация = cookie сессии edu-epos + заголовки auth-token и profile-id.
 * Порт scripts/epos/lib/client.mjs.
 */
class EposClient(
    private val baseUrl: String = EposDefaults.BASE_URL,
    private val cookieHeader: String,
    private val http: OkHttpClient = EposDefaults.httpClient(),
    private val userAgent: String = EposDefaults.USER_AGENT,
) {
    private val base = baseUrl.trimEnd('/')
    private val cookies = EposCookies.parse(cookieHeader)
    val profileId: Long? = cookies["profile_id"]?.toLongOrNull() ?: cookies["user_id"]?.toLongOrNull()
    val userId: Long? = cookies["user_id"]?.toLongOrNull()
    val authToken: String? = cookies["auth_token"]?.takeIf { it.isNotBlank() }

    @Volatile
    private var cachedIds: EposIds? = null

    fun request(path: String, query: List<Pair<String, Any?>> = emptyList()): JsonElement {
        val urlBuilder = (base + path).toHttpUrlOrNull()?.newBuilder()
            ?: throw EposException("Некорректный адрес ЭПОС: $base")
        for ((k, v) in query) {
            if (v != null) urlBuilder.addQueryParameter(k, v.toString())
        }
        val reqBuilder = Request.Builder()
            .url(urlBuilder.build())
            .header("Accept", "application/json, text/plain, */*")
            .header("User-Agent", userAgent)
            .header("Referer", "$base/desktop")
            .header("Cookie", cookieHeader)
        authToken?.let { reqBuilder.header("auth-token", it) }
        profileId?.let { reqBuilder.header("profile-id", it.toString()) }

        val code: Int
        val text: String
        try {
            http.newCall(reqBuilder.get().build()).execute().use { resp ->
                code = resp.code
                text = resp.body?.string() ?: ""
            }
        } catch (e: IOException) {
            throw EposException("Нет связи с ЭПОС: ${e.message ?: e.javaClass.simpleName}", 0, EposException.KIND_NETWORK)
        }

        val json: JsonElement? = if (text.isNotBlank()) runCatching { Json.parseToJsonElement(text) }.getOrNull() else null

        if (code == 401) {
            throw EposException(
                "Сессия ЭПОС истекла — войдите через ЕСИА заново",
                401,
                EposException.KIND_AUTH,
                text.take(500),
            )
        }
        if (code !in 200..299) {
            val obj = json as? JsonObject
            val msg = obj?.str("message") ?: text.take(200)
            val kind = obj?.str("type") ?: "http"
            throw EposException("ЭПОС вернул $code: $msg", code, kind, text.take(500))
        }
        return json ?: JsonNull
    }

    /** Определяет ids: профиль, учебный год, класс, предметные группы. */
    fun discover(): EposIds {
        cachedIds?.let { return it }
        val pid = profileId ?: throw EposException("В cookie нет profile_id — войдите заново", 0, EposException.KIND_AUTH)

        val years = request("/core/api/academic_years", listOf("pid" to pid)).arrOrEmpty()
        val year = AcademicYears.pick(years)
        val academicYearId = year?.long("id")

        var profile: JsonElement? = null
        try {
            profile = request(
                "/core/api/student_profiles/$pid",
                listOf(
                    "academic_year_id" to academicYearId,
                    "with_groups" to "true",
                    "with_archived_groups" to "true",
                    "pid" to pid,
                ),
            )
        } catch (e: EposException) {
            if (e.isAuth) throw e
        }

        val groupIds = LinkedHashSet<Long>()
        groupIds.addAll(collectGroupIds(profile))
        var classUnitId = findNumber(profile, listOf("class_unit_id"))

        if (groupIds.isEmpty()) {
            try {
                val list = request(
                    "/core/api/student_profiles",
                    listOf(
                        "user_profile_id" to pid,
                        "academic_year_id" to academicYearId,
                        "with_groups" to "true",
                        "with_archived_groups" to "true",
                        "by_user" to "true",
                        "with_ae_group_periods" to "true",
                        "pid" to pid,
                    ),
                )
                val items = when (list) {
                    is JsonArray -> list.toList()
                    is JsonObject -> listOf(list)
                    else -> emptyList()
                }
                for (p in items) {
                    groupIds.addAll(collectGroupIds(p))
                    if (classUnitId == null) classUnitId = findNumber(p, listOf("class_unit_id"))
                }
            } catch (e: EposException) {
                if (e.isAuth) throw e
            }
        }

        val ids = EposIds(
            profileId = pid,
            userId = userId,
            academicYearId = academicYearId,
            classUnitId = classUnitId,
            groupIds = groupIds.toList(),
        )
        cachedIds = ids
        return ids
    }

    fun schedule(from: LocalDate, to: LocalDate, cancelled: Boolean = false): JsonElement {
        val ids = discover()
        val query = mutableListOf<Pair<String, Any?>>(
            "from" to Dates.toYmd(from),
            "to" to Dates.toYmd(to),
            "academic_year_id" to ids.academicYearId,
            "student_profile_id" to ids.profileId,
            "with_group_class_subject_info" to "true",
            "with_rooms_info" to "true",
            "with_course_calendar_info" to "true",
            "with_lesson_info" to "true",
            "with_column" to "true",
            "cancelled" to cancelled.toString(),
            "pid" to ids.profileId,
        )
        if (ids.groupIds.isNotEmpty()) query.add("group_id" to ids.groupIds.joinToString(","))
        return request("/jersey/api/schedule_items", query)
    }

    fun homeworks(from: LocalDate, to: LocalDate): JsonElement {
        val ids = discover()
        return homeworks(from, to, ids.profileId, ids.academicYearId)
    }

    private fun homeworks(from: LocalDate, to: LocalDate, pid: Long, yearId: Long?): JsonElement {
        return request(
            "/core/api/student_homeworks",
            listOf(
                "subject_id" to "",
                "begin_date" to Dates.formatDmy(from),
                "end_date" to Dates.formatDmy(to),
                "page" to 1,
                "per_page" to 1000,
                "academic_year_id" to yearId,
                "student_profile_id" to pid,
                "pid" to pid,
            ),
        )
    }

    fun homeworkMonth(month: YearMonth): EposSnapshot {
        val pid = profileId ?: throw EposException("Войдите в ЭПОС заново", kind = EposException.KIND_AUTH)
        val years = request("/core/api/academic_years", listOf("pid" to pid)).arrOrEmpty()
        val yearId = AcademicYears.forMonth(years, month)
            ?: throw EposException("ЭПОС не предоставил учебный год для этого месяца")
        val start = month.atDay(1)
        val end = month.atEndOfMonth()
        // Запрашиваем короткие непересекающиеся интервалы, как при обычной синхронизации.
        fun part(from: LocalDate, to: LocalDate) = homeworks(from, to, pid, yearId) as? JsonArray
            ?: throw EposException("Неожиданный формат домашних заданий ЭПОС")
        val homework = part(start, month.atDay(15)) + part(month.atDay(16), end)
        val subjects = try {
            if (homework.isEmpty()) null else subjects(pid)
        } catch (e: EposException) {
            if (e.isAuth) throw e
            null
        }
        return EposNormalize.buildSnapshot(
            schedule = null, homeworks = JsonArray(homework), marks = null, subjects = subjects,
            ecSchedule = null, from = Dates.toYmd(start), to = Dates.toYmd(end), fetchedAt = Instant.now().toString(),
        )
    }

    fun marks(from: LocalDate, to: LocalDate): JsonElement {
        val ids = discover()
        return request(
            "/core/api/marks",
            listOf(
                "student_profile_id" to ids.profileId,
                "created_at_from" to Dates.formatDmy(from),
                "created_at_to" to Dates.formatDmy(to),
                "page" to 1,
                "per_page" to 200,
                "pid" to ids.profileId,
            ),
        )
    }

    fun subjects(): JsonElement = subjects(discover().profileId)

    private fun subjects(pid: Long): JsonElement =
        request("/core/api/subjects", listOf("student_profile_id" to pid, "pid" to pid))

    fun ecGroups(): JsonElement {
        val ids = discover()
        val classUnitId = ids.classUnitId ?: return JsonArray(emptyList())
        return request(
            "/ec/api/ec_groups",
            listOf(
                "student_ids" to ids.profileId,
                "class_unit_ids" to classUnitId,
                "pid" to ids.profileId,
            ),
        )
    }

    fun ecSchedule(from: LocalDate, to: LocalDate, ecGroupIds: List<Long>): JsonElement {
        val ids = discover()
        val classUnitId = ids.classUnitId ?: return JsonArray(emptyList())
        if (ecGroupIds.isEmpty()) return JsonArray(emptyList())
        return request(
            "/ec/api/ec_schedule_items",
            listOf(
                "academic_year_id" to ids.academicYearId,
                "begin_date" to Dates.toYmd(from),
                "end_date" to Dates.toYmd(to),
                "class_unit_ids" to classUnitId,
                "ec_group_ids" to ecGroupIds.joinToString(","),
                "student_ids" to ids.profileId,
                "pid" to ids.profileId,
            ),
        )
    }

    // ---------- Вложения к домашним заданиям ----------

    /**
     * Скачивает вложение ДЗ. Пробует прямую ссылку из API, а если её нет — типовые адреса
     * по id вложения. Cookie и токены отправляются только на сам ЭПОС, не на внешние сайты.
     */
    fun downloadAttachment(att: HomeworkAttachment): EposDownload {
        val candidates = ArrayList<String>()
        att.url?.let { candidates.add(resolveEposUrl(it)) }
        att.id?.let { id ->
            val paths = listOf(
                "/core/api/attachments/$id",
                "/core/api/attachments/$id/download",
                "/core/api/homework_attachments/$id",
                "/core/api/homework_attachments/$id/download",
                "/core/api/homeworks/attachments/$id",
                "/core/api/homeworks/attachments/$id/download",
                "/core/api/files/$id",
                "/core/api/files/$id/download",
            )
            for (p in paths) candidates.add(base + p)
        }
        if (candidates.isEmpty()) throw EposException("У вложения нет ссылки для скачивания")

        var lastStatus = 0
        for (url in candidates) {
            val httpUrl = url.toHttpUrlOrNull() ?: continue
            val baseUrl = base.toHttpUrlOrNull()
            // Cookie и токены уходят только на тот же origin (схема + хост + порт) ЭПОС, не на внешние сайты
            val sameHost = baseUrl != null && httpUrl.host.equals(baseUrl.host, ignoreCase = true) &&
                httpUrl.port == baseUrl.port && httpUrl.scheme.equals(baseUrl.scheme, ignoreCase = true)
            val builder = Request.Builder()
                .url(httpUrl)
                .header("User-Agent", userAgent)
                .header("Accept", "*/*")
            if (sameHost) {
                builder.header("Referer", "$base/desktop")
                builder.header("Cookie", cookieHeader)
                authToken?.let { builder.header("auth-token", it) }
                profileId?.let { builder.header("profile-id", it.toString()) }
            }
            val code: Int
            val bytes: ByteArray
            val contentType: String?
            val disposition: String?
            try {
                http.newCall(builder.get().build()).execute().use { resp ->
                    code = resp.code
                    contentType = resp.header("Content-Type")
                    disposition = resp.header("Content-Disposition")
                    bytes = resp.body?.bytes() ?: ByteArray(0)
                }
            } catch (e: IOException) {
                throw EposException("Нет связи с ЭПОС: ${e.message ?: e.javaClass.simpleName}", 0, EposException.KIND_NETWORK)
            }
            lastStatus = code
            if (code == 401) throw EposException("Сессия ЭПОС истекла — войдите через ЕСИА заново", 401, EposException.KIND_AUTH)
            if (code !in 200..299 || bytes.isEmpty()) continue
            if (looksLikeJsonError(bytes, contentType)) continue
            val fromHeader = fileNameFromDisposition(disposition)
            return EposDownload(bytes = bytes, fileName = fromHeader ?: att.name.takeIf { it.isNotBlank() }, contentType = contentType?.substringBefore(';')?.trim())
        }
        throw EposException("Не удалось скачать вложение «${att.name}» (последний ответ: $lastStatus)")
    }

    private fun resolveEposUrl(u: String): String = when {
        u.startsWith("http://", ignoreCase = true) || u.startsWith("https://", ignoreCase = true) -> u
        u.startsWith("//") -> "https:$u"
        u.startsWith("/") -> base + u
        else -> "$base/$u"
    }

    private fun looksLikeJsonError(bytes: ByteArray, contentType: String?): Boolean {
        val ct = contentType?.lowercase().orEmpty()
        if (!ct.contains("json")) return false
        val head = String(bytes, 0, minOf(bytes.size, 64)).trimStart()
        return head.startsWith("{") || head.startsWith("[")
    }

    private fun fileNameFromDisposition(d: String?): String? {
        if (d.isNullOrBlank()) return null
        val star = Regex("filename\\*\\s*=\\s*(?:UTF-8|utf-8)''([^;]+)").find(d)?.groupValues?.get(1)
        if (star != null) {
            return runCatching { java.net.URLDecoder.decode(star.trim().trim('"'), "UTF-8") }.getOrNull()
        }
        val plain = Regex("filename\\s*=\\s*\"?([^\";]+)\"?").find(d)?.groupValues?.get(1)?.trim()
        return plain?.takeIf { it.isNotEmpty() }
    }
}

/** Скачанное вложение. */
class EposDownload(val bytes: ByteArray, val fileName: String?, val contentType: String?)
