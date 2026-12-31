package com.afkhw.study.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

class EposClientTest {
    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun baseUrl() = server.url("/").toString().trimEnd('/')

    private fun client(cookie: String = "auth_token=tok123; profile_id=555; user_id=999") = EposClient(baseUrl(), cookie)

    private fun json(body: String, code: Int = 200): MockResponse =
        MockResponse().setResponseCode(code).setHeader("Content-Type", "application/json").setBody(body)

    private fun enqueueDiscover() {
        server.enqueue(json("""[{"id":14,"name":"2026 - 2027","is_current":true}]"""))
        server.enqueue(json("""{"id":555,"class_unit_id":453757,"groups":[{"id":21,"subject_id":1},{"id":22,"subject_name":"Алгебра"}]}"""))
    }

    // ---------- cookies ----------

    @Test
    fun `cookie header is parsed and session detected`() {
        val map = EposCookies.parse("auth_token=abc; profile_id=555; x=a=b; empty=")
        assertEquals("abc", map["auth_token"])
        assertEquals("555", map["profile_id"])
        assertEquals("a=b", map["x"])
        assertEquals("", map["empty"])

        assertTrue(EposCookies.hasSession("auth_token=abc; profile_id=555"))
        assertFalse(EposCookies.hasSession("auth_token=abc"))
        assertFalse(EposCookies.hasSession("profile_id=555"))
        assertFalse(EposCookies.hasSession(null))

        val info = EposCookies.parseAuth("user_id=7; auth_token=abc")
        assertEquals(7L, info.profileId)
        assertEquals(7L, info.userId)
        assertTrue(info.isValid)
        assertFalse(EposCookies.parseAuth("auth_token=abc").isValid)

        val rebuilt = EposCookies.parse(EposCookies.build(map))
        assertEquals(map, rebuilt)
    }

    // ---------- basic request ----------

    @Test
    fun `client sends cookie and auth headers and returns json`() {
        server.enqueue(json("""[{"id":1}]"""))
        val c = client()
        val result = c.request("/core/api/academic_years", listOf("pid" to 555))

        val req = server.takeRequest()
        assertEquals("tok123", req.getHeader("auth-token"))
        assertEquals("555", req.getHeader("profile-id"))
        assertEquals("pid=555", req.requestUrl?.encodedQuery)
        assertEquals("/core/api/academic_years", req.requestUrl?.encodedPath)
        assertTrue(req.getHeader("Cookie")!!.contains("profile_id=555"))
        assertTrue(req.getHeader("Accept")!!.contains("application/json"))
        assertNotNull(req.getHeader("Referer"))
        assertEquals(1, (result as JsonArray).size)
    }

    @Test
    fun `401 becomes auth error`() {
        server.enqueue(json("{}", 401))
        val ex = assertThrows(EposException::class.java) { client().request("/core/api/marks") }
        assertTrue(ex.isAuth)
        assertEquals(401, ex.status)
    }

    @Test
    fun `400 validation error keeps the server message`() {
        server.enqueue(
            json("""{"code":9,"message":"Параметры поиска не были переданы","type":"validation_error"}""", 400)
        )
        val ex = assertThrows(EposException::class.java) { client().request("/jersey/api/schedule_items") }
        assertFalse(ex.isAuth)
        assertEquals(400, ex.status)
        assertEquals("validation_error", ex.kind)
        assertTrue(ex.message!!.contains("Параметры поиска не были переданы"))
        assertTrue(ex.message!!.contains("400"))
    }

    // ---------- discover ----------

    @Test
    fun `discover finds academic year, class unit and group ids`() {
        enqueueDiscover()
        val ids = client().discover()
        assertEquals(555L, ids.profileId)
        assertEquals(999L, ids.userId)
        assertEquals(14L, ids.academicYearId)
        assertEquals(453757L, ids.classUnitId)
        assertEquals(listOf(21L, 22L), ids.groupIds)

        val first = server.takeRequest()
        assertEquals("/core/api/academic_years", first.requestUrl?.encodedPath)
        assertEquals("555", first.requestUrl?.queryParameter("pid"))
        val second = server.takeRequest()
        assertEquals("/core/api/student_profiles/555", second.requestUrl?.encodedPath)
        assertEquals("true", second.requestUrl?.queryParameter("with_groups"))
    }

    @Test
    fun `discover requires profile id in cookies`() {
        val ex = assertThrows(EposException::class.java) { EposClient(baseUrl(), "auth_token=abc").discover() }
        assertTrue(ex.isAuth)
    }

    // ---------- schedule ----------

    @Test
    fun `schedule sends the full SPA query`() {
        enqueueDiscover()
        server.enqueue(json("[]"))
        client().schedule(LocalDate.of(2026, 12, 28), LocalDate.of(2027, 1, 3))

        server.takeRequest()
        server.takeRequest()
        val req = server.takeRequest()
        assertEquals("/jersey/api/schedule_items", req.requestUrl?.encodedPath)
        val q = req.requestUrl!!
        assertEquals("2026-12-28", q.queryParameter("from"))
        assertEquals("2027-01-03", q.queryParameter("to"))
        assertEquals("14", q.queryParameter("academic_year_id"))
        assertEquals("555", q.queryParameter("student_profile_id"))
        assertEquals("555", q.queryParameter("pid"))
        assertEquals("true", q.queryParameter("with_group_class_subject_info"))
        assertEquals("true", q.queryParameter("with_rooms_info"))
        assertEquals("true", q.queryParameter("with_course_calendar_info"))
        assertEquals("true", q.queryParameter("with_lesson_info"))
        assertEquals("true", q.queryParameter("with_column"))
        assertEquals("false", q.queryParameter("cancelled"))
        assertEquals("21,22", q.queryParameter("group_id"))
    }

    @Test
    fun `homeworks and marks use DD dot MM dot YYYY dates`() {
        enqueueDiscover()
        server.enqueue(json("[]"))
        server.enqueue(json("[]"))
        val c = client()
        c.homeworks(LocalDate.of(2026, 12, 29), LocalDate.of(2027, 1, 5))
        c.marks(LocalDate.of(2026, 10, 30), LocalDate.of(2026, 12, 29))

        server.takeRequest(); server.takeRequest()
        val hw = server.takeRequest().requestUrl!!
        assertEquals("/core/api/student_homeworks", hw.encodedPath)
        assertEquals("29.12.2026", hw.queryParameter("begin_date"))
        assertEquals("05.01.2027", hw.queryParameter("end_date"))
        assertEquals("1000", hw.queryParameter("per_page"))
        val mk = server.takeRequest().requestUrl!!
        assertEquals("/core/api/marks", mk.encodedPath)
        assertEquals("30.10.2026", mk.queryParameter("created_at_from"))
        assertEquals("29.12.2026", mk.queryParameter("created_at_to"))
        assertEquals("200", mk.queryParameter("per_page"))
    }

    // ---------- academic year ----------

    @Test
    fun `archive selects requested year and includes the leap day`() {
        server.enqueue(json("""[{"id":99,"is_current":true},{"id":7,"name":"2023/2024"}]"""))
        server.enqueue(json("[]"))
        server.enqueue(json("""[{"id":54,"homework_entry":{"description":"№ 15","homework":{"date_prepared_for":"29.02.2024","subject_id":1}}}]"""))
        server.enqueue(json("""[{"id":1,"name":"Алгебра"}]"""))
        val month = client().homeworkMonth(YearMonth.of(2024, 2))
        assertEquals("Алгебра", month.days.getValue("2024-02-29").homeworks.single().subject)
        server.takeRequest()
        for ((start, end) in listOf("01" to "15", "16" to "29")) {
            val url = server.takeRequest().requestUrl!!
            assertEquals("/core/api/student_homeworks", url.encodedPath)
            assertEquals("7", url.queryParameter("academic_year_id"))
            assertEquals("$start.02.2024", url.queryParameter("begin_date"))
            assertEquals("$end.02.2024", url.queryParameter("end_date"))
        }
    }

    @Test
    fun `month outside available years is not silently treated as empty`() {
        server.enqueue(json("""[{"id":99,"is_current":true}]"""))
        assertThrows(EposException::class.java) { client().homeworkMonth(YearMonth.of(2001, 1)) }
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `partial month is not returned on error`() {
        server.enqueue(json("""[{"id":7,"begin_date":"01.09.2023","end_date":"31.08.2024"}]"""))
        server.enqueue(json("[]"))
        server.enqueue(json("{}", 401))
        val error = assertThrows(EposException::class.java) { client().homeworkMonth(YearMonth.of(2024, 2)) }
        assertTrue(error.isAuth)
    }

    @Test
    fun `pickAcademicYear prefers current flag, then name, then date range`() {
        val byName = Json.parseToJsonElement("""[{"id":13,"name":"2025 - 2026"},{"id":14,"name":"2026 - 2027"}]""") as JsonArray
        assertEquals(14L, AcademicYears.pick(byName, LocalDate.of(2026, 12, 29))?.get("id")?.asLongOrNull())
        assertEquals(14L, AcademicYears.pick(byName, LocalDate.of(2027, 1, 10))?.get("id")?.asLongOrNull())
        assertEquals(14L, AcademicYears.pick(byName, LocalDate.of(2026, 9, 1))?.get("id")?.asLongOrNull())

        val flagged = Json.parseToJsonElement("""[{"id":13,"name":"2026 - 2027"},{"id":15,"name":"X","is_current":true}]""") as JsonArray
        assertEquals(15L, AcademicYears.pick(flagged, LocalDate.of(2026, 12, 29))?.get("id")?.asLongOrNull())

        val byRange = Json.parseToJsonElement(
            """[{"id":20,"name":"A","begin_date":"01.09.2025","end_date":"31.08.2026"},{"id":21,"name":"B","begin_date":"01.09.2026","end_date":"31.08.2027"}]"""
        ) as JsonArray
        assertEquals(21L, AcademicYears.pick(byRange, LocalDate.of(2026, 12, 29))?.get("id")?.asLongOrNull())

        assertNull(AcademicYears.pick(JsonArray(emptyList()), LocalDate.of(2026, 12, 29)))
    }

    // ---------- normalize ----------

    @Test
    fun `buildSnapshot normalizes lessons homework marks and ec`() {
        val schedule = Json.parseToJsonElement(
            """[
              {"id":1,"date":[2026,12,30],"time":[8,30,0],"duration":45,"study_ordinal":1,
               "subject_name":"Алгебра","group_name":"10а","room_name":"204","teacher_id":77,
               "topic_name":"Квадратные уравнения","cancelled":false,"replaced":false},
              {"id":2,"date":[2026,12,30],"time":[9,25,0],"duration":45,"study_ordinal":2,
               "subject_name":"Химия","cancelled":true,"replaced":true}
            ]"""
        )
        val homeworks = Json.parseToJsonElement(
            """[
              {"id":10,"is_ready":false,"homework_entry":{"description":"  параграф 5,\n № 12 ","attachments":[{"id":1}],
                "homework":{"subject_id":3,"is_required":true,"date_prepared_for":"30.12.2026","subject":{"id":3,"name":"Алгебра"}}}},
              {"id":11,"is_ready":true,"homework_entry":{"description":"не задано ","attachments":[],
                "homework":{"subject_id":4,"date_prepared_for":"30.12.2026"}}}
            ]"""
        )
        val marks = Json.parseToJsonElement(
            """[{"id":20,"name":"5","weight":1,"date":"30.12.2026","subject_id":3,"is_exam":false}]"""
        )
        val subjects = Json.parseToJsonElement("""[{"id":3,"name":"Алгебра"},{"id":4,"name":"Химия"}]""")
        val ec = Json.parseToJsonElement(
            """[{"id":30,"ec_course_calendar_lesson_name":"Разговоры о важном","date":"2026-12-30T00:00:00","begin_time":"15:00","end_time":"15:40"}]"""
        )

        val snap = EposNormalize.buildSnapshot(schedule, homeworks, marks, subjects, ec, "2026-12-22", "2027-01-12", "2026-12-29T10:00:00Z")
        val day = snap.days["2026-12-30"]
        assertNotNull(day)
        day!!

        assertEquals(2, day.lessons.size)
        val l0 = day.lessons[0]
        assertEquals("08:30", l0.start)
        assertEquals("09:15", l0.end)
        assertEquals(45, l0.duration)
        assertEquals(1, l0.number)
        assertEquals("Алгебра", l0.subject)
        assertEquals("204", l0.room)
        assertEquals("Квадратные уравнения", l0.topic)
        assertEquals(77L, l0.teacherId)
        val l1 = day.lessons[1]
        assertTrue(l1.cancelled)
        assertTrue(l1.replaced)
        assertFalse(l1.transferred)
        assertEquals(2, day.lessons.indexOf(l1) + 1)

        assertEquals(2, day.homeworks.size)
        // домашки отсортированы по предмету: «Химия» (пустой текст) раньше «Алгебры»
        val hw10 = day.homeworks.first { it.id == 10L }
        val hw11 = day.homeworks.first { it.id == 11L }
        assertEquals("параграф 5, № 12", hw10.text)
        assertEquals("Алгебра", hw10.subject)
        assertTrue(hw10.required)
        assertEquals(1, hw10.attachments)
        assertEquals("", hw11.text) // «не задано» превращается в пустую строку
        assertEquals("Химия", hw11.subject) // из справочника subjects по subject_id

        assertEquals(1, day.marks.size)
        assertEquals("5", day.marks[0].value)
        assertEquals("Алгебра", day.marks[0].subject)

        assertEquals(1, day.ec.size)
        assertEquals("Разговоры о важном", day.ec[0].title)
        assertEquals("15:00", day.ec[0].start)

        assertEquals("2026-12-22", snap.from)
        assertEquals("2027-01-12", snap.to)
        assertEquals("2026-12-29T10:00:00Z", snap.fetchedAt)
        // дни отсортированы по дате
        val keys = snap.days.keys.toList()
        assertEquals(keys.sorted(), keys)
    }

    @Test
    fun `addMinutes wraps around midnight`() {
        val t = Json.parseToJsonElement("[23, 50, 0]")
        assertEquals("00:35", EposNormalize.addMinutes(t, 45))
        assertEquals("23:50", EposNormalize.fmtTime(t))
        assertNull(EposNormalize.fmtTime(null))
    }

    // ---------- даты ----------

    @Test
    fun `date helpers convert between formats`() {
        assertEquals("2026-12-30", Dates.toYmd(LocalDate.of(2026, 12, 30)))
        assertEquals("30.12.2026", Dates.formatDmy(LocalDate.of(2026, 12, 30)))
        assertEquals("2026-12-30", Dates.dmyToYmd("30.12.2026"))
        assertEquals("2026-12-30", Dates.dmyToYmd("2026-12-30"))
        assertNull(Dates.dmyToYmd("abc"))
        assertEquals("30.12.2026", Dates.ymdToDmy("2026-12-30"))
        assertEquals(LocalDate.of(2026, 12, 30), Dates.parseYmd("2026-12-30"))
        assertEquals("Среда", Dates.weekdayFull(LocalDate.of(2026, 12, 30)))
        assertEquals("Ср", Dates.weekdayShort(LocalDate.of(2026, 12, 30)))
        assertEquals("Среда, 30 декабря", Dates.longDate(LocalDate.of(2026, 12, 30)))
        assertNotEquals("", Dates.shortDate(LocalDate.of(2026, 12, 30)))
    }

    @Test
    fun `findNumber searches nested objects`() {
        val obj = Json.parseToJsonElement("""{"a":{"b":[{"class_unit_id":42}]},"list":[1,2]}""") as JsonObject
        assertEquals(42L, findNumber(obj, listOf("class_unit_id")))
        assertNull(findNumber(obj, listOf("missing_key")))
        assertNull(findNumber(JsonPrimitive(""), listOf("class_unit_id")))
        assertNull(findNumber(null, listOf("class_unit_id")))
    }
}
