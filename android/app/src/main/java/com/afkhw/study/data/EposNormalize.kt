package com.afkhw.study.data

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Нормализация «сырых» ответов API ЭПОС в компактный снимок EposSnapshot
 * (порт scripts/epos/lib/normalize.mjs).
 */
object EposNormalize {

    private fun pad2(n: Int): String = if (n < 10) "0$n" else "$n"

    /** [2026, 12, 30] -> "2026-12-30" */
    fun ymdFromArray(el: JsonElement?): String? {
        val arr = el as? JsonArray ?: return null
        if (arr.size < 3) return null
        val y = arr[0].asIntOrNull() ?: return null
        val m = arr[1].asIntOrNull() ?: return null
        val d = arr[2].asIntOrNull() ?: return null
        return "%04d-%02d-%02d".format(y, m, d)
    }

    /** "30.12.2026" -> "2026-12-30" */
    fun ymdFromDmy(s: String?): String? = Dates.dmyToYmd(s)

    /** [13, 30, 0] -> "13:30" */
    fun fmtTime(el: JsonElement?): String? {
        val arr = el as? JsonArray ?: return null
        if (arr.size < 2) return null
        val h = arr[0].asIntOrNull() ?: return null
        val m = arr[1].asIntOrNull() ?: return null
        return "${pad2(h)}:${pad2(m)}"
    }

    /** [13, 30, 0] + 40 мин -> "14:10" */
    fun addMinutes(el: JsonElement?, minutes: Int): String? {
        val arr = el as? JsonArray ?: return null
        if (arr.size < 2) return null
        val h = arr[0].asIntOrNull() ?: return null
        val m = arr[1].asIntOrNull() ?: return null
        val total = h * 60 + m + minutes
        return "${pad2(Math.floorDiv(total, 60) % 24)}:${pad2(Math.floorMod(total, 60))}"
    }

    fun cleanHomeworkText(description: String?): String {
        val text = (description ?: "").replace(Regex("\\s+"), " ").trim()
        if (text.isEmpty() || text.equals("не задано", ignoreCase = true)) return ""
        return text
    }

    /**
     * Разбор вложений из ответа ЭПОС. Структура полей у разных типов вложений отличается,
     * поэтому читаем по списку возможных имён (id/name/url/size), а строки считаем ссылками или именами.
     */
    fun parseAttachments(elements: List<JsonElement>): List<HomeworkAttachment> {
        val out = ArrayList<HomeworkAttachment>()
        val seen = HashSet<String>()
        for (el in elements) {
            val att: HomeworkAttachment = when (el) {
                is JsonObject -> {
                    val id = el.long("id") ?: el.long("file_id") ?: el.long("attachment_id") ?: el.long("homework_attachment_id")
                    val url = firstString(el, "url", "link", "href", "download_url", "downloadUrl", "file_url", "file", "src", "path", "remote_url")
                    val name = firstString(el, "name", "file_name", "fileName", "filename", "original_name", "originalName", "orig_name", "title", "display_name", "caption")
                    val size = el.long("size") ?: el.long("file_size") ?: el.long("fileSize") ?: el.long("filesize")
                    val absolute = url != null && (url.startsWith("http://", ignoreCase = true) || url.startsWith("https://", ignoreCase = true))
                    val remote = el.bool("is_remote") || el.bool("remote") || el.bool("is_external") ||
                        (absolute && !url!!.contains("edu-epos", ignoreCase = true) && id == null && el.obj("file") == null)
                    if (id == null && url.isNullOrBlank() && name.isNullOrBlank()) null
                    else HomeworkAttachment(id = id, name = (name ?: "").trim(), url = url?.trim()?.takeIf { it.isNotEmpty() }, size = size?.takeIf { it > 0 }, remote = remote)
                }
                is JsonPrimitive -> {
                    val s = el.asStr()?.trim()?.takeIf { it.isNotEmpty() }
                    if (s == null || !el.isString) null
                    else if (s.startsWith("/")) {
                        HomeworkAttachment(url = s, remote = false)
                    } else if (s.startsWith("http://") || s.startsWith("https://")) {
                        HomeworkAttachment(url = s, remote = !s.contains("edu-epos", ignoreCase = true))
                    } else {
                        HomeworkAttachment(name = s)
                    }
                }
                else -> null
            } ?: continue
            val finalAtt = if (att.name.isBlank() && att.url != null) {
                att.copy(name = att.url.substringBefore('?').substringAfterLast('/').ifBlank { "Файл" })
            } else if (att.name.isBlank()) att.copy(name = "Файл") else att
            val key = "${finalAtt.id}|${finalAtt.url}|${finalAtt.name}"
            if (seen.add(key)) out.add(finalAtt)
        }
        return out
    }

    private fun firstString(o: JsonObject, vararg keys: String): String? {
        for (k in keys) {
            val v = o[k]
            if (v is JsonPrimitive && v.asStr()?.isNotBlank() == true) return v.asStr()
        }
        return null
    }

    fun buildSnapshot(
        schedule: JsonElement?,
        homeworks: JsonElement?,
        marks: JsonElement?,
        subjects: JsonElement?,
        ecSchedule: JsonElement?,
        from: String?,
        to: String?,
        fetchedAt: String,
    ): EposSnapshot {
        val subjectById = HashMap<Long, String>()
        for (s in subjects.arrOrEmpty()) {
            val o = s as? JsonObject ?: continue
            val id = o.long("id") ?: continue
            subjectById[id] = o.str("name") ?: ""
        }

        val days = LinkedHashMap<String, DayBuilder>()
        fun day(key: String): DayBuilder = days.getOrPut(key) { DayBuilder(key) }

        for (el in schedule.arrOrEmpty()) {
            val s = el as? JsonObject ?: continue
            val key = ymdFromArray(s["date"]) ?: continue
            val duration = s.int("duration") ?: 0
            val timeEl = s["time"]
            day(key).lessons.add(
                Lesson(
                    id = s.long("id"),
                    number = s.int("study_ordinal"),
                    start = fmtTime(timeEl),
                    end = addMinutes(timeEl, duration),
                    duration = duration.takeIf { it > 0 },
                    subject = s.str("subject_name") ?: "",
                    group = s.str("group_name") ?: "",
                    room = s.str("room_name") ?: "",
                    teacherId = s.long("teacher_id"),
                    topic = s.str("lesson_name") ?: s.str("topic_name") ?: "",
                    cancelled = s.bool("cancelled"),
                    replaced = s.bool("replaced"),
                    transferred = s.bool("is_transferred") || s["transferred_to_date"].asStr() != null || s["transferred_from_date"].asStr() != null,
                    comment = s.str("comment"),
                )
            )
        }

        for (el in homeworks.arrOrEmpty()) {
            val h = el as? JsonObject ?: continue
            val entry = h.obj("homework_entry") ?: continue
            val hw = entry.obj("homework") ?: continue
            val key = ymdFromDmy(hw.str("date_prepared_for")) ?: continue
            val subjectId = hw.long("subject_id")
            val subjectName = hw.obj("subject")?.str("name") ?: subjectById[subjectId] ?: ""
            val rawAttachments = entry.arr("attachments") + h.arr("attachments") + entry.arr("remote_attachments") + h.arr("remote_attachments")
            val files = parseAttachments(rawAttachments)
            val attachments =
                entry.arr("attachments").size + h.arr("attachments").size
            day(key).homeworks.add(
                Homework(
                    id = h.long("id"),
                    subjectId = subjectId,
                    subject = subjectName,
                    text = cleanHomeworkText(entry.str("description")),
                    assignedOn = hw.str("date_assigned_on"),
                    required = hw.bool("is_required"),
                    ready = h.bool("is_ready"),
                    classWork = hw.bool("is_class_room_job"),
                    attachments = attachments,
                    files = files,
                )
            )
        }

        for (el in marks.arrOrEmpty()) {
            val m = el as? JsonObject ?: continue
            val key = ymdFromDmy(m.str("date")) ?: continue
            val subjectId = m.long("subject_id")
            day(key).marks.add(
                Mark(
                    id = m.long("id"),
                    subjectId = subjectId,
                    subject = subjectById[subjectId] ?: "",
                    value = m.str("name") ?: "",
                    weight = m.dbl("weight"),
                    controlForm = m.str("control_form_name"),
                    exam = m.bool("is_exam"),
                    date = m.str("date"),
                )
            )
        }

        for (el in ecSchedule.arrOrEmpty()) {
            val e = el as? JsonObject ?: continue
            val dateEl = e["date"]
            val key = when {
                dateEl is JsonPrimitive -> dateEl.asStr()?.take(10)
                else -> ymdFromArray(dateEl)
            } ?: continue
            day(key).ec.add(
                EcLesson(
                    id = e.long("id"),
                    title = e.str("ec_course_calendar_lesson_name") ?: "",
                    start = e.str("begin_time"),
                    end = e.str("end_time"),
                    ordinal = e.int("ordinal"),
                    roomId = e.long("room_id"),
                )
            )
        }

        val resultDays = LinkedHashMap<String, DayData>()
        for ((key, b) in days.entries.sortedBy { it.key }) {
            val lessons = b.lessons.sortedWith(
                compareBy<Lesson> { it.start ?: "" }.thenBy { it.number ?: 0 }
            )
            val hw = b.homeworks.sortedWith(compareBy<Homework> { it.subject.lowercase() })
            val mk = b.marks.sortedBy { it.date ?: "" }
            val ec = b.ec.sortedBy { it.start ?: "" }
            resultDays[key] = DayData(date = key, lessons = lessons, homeworks = hw, marks = mk, ec = ec)
        }

        return EposSnapshot(
            fetchedAt = fetchedAt,
            from = from,
            to = to,
            days = resultDays,
        )
    }

    private class DayBuilder(val date: String) {
        val lessons = ArrayList<Lesson>()
        val homeworks = ArrayList<Homework>()
        val marks = ArrayList<Mark>()
        val ec = ArrayList<EcLesson>()
    }
}
