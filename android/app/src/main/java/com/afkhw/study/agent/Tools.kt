package com.afkhw.study.agent

import com.afkhw.study.data.Dates
import com.afkhw.study.data.EposSnapshot
import com.afkhw.study.data.Mark
import com.afkhw.study.data.TaskItem
import com.afkhw.study.data.asIntOrNull
import com.afkhw.study.data.asStr
import com.afkhw.study.data.str
import com.afkhw.study.docs.SlideSpec
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.util.Locale
import kotlin.math.roundToInt

interface ToolHost {
    fun defs(): List<ToolDef>
    suspend fun call(name: String, arguments: String): String

    /** Как call, но может вернуть и изображения (например, скан страницы учебника для vision-модели). */
    suspend fun callRich(name: String, arguments: String): ToolResult = ToolResult(call(name, arguments))
}

/**
 * Локальные инструменты агента. Агент НЕ имеет доступа к cookie/HTTP ЭПОС —
 * только к этим типизированным операциям поверх локального снимка данных.
 */
class LocalToolHost(
    private val snapshot: () -> EposSnapshot?,
    private val tasks: () -> List<TaskItem>,
    private val addTask: (title: String, date: String?, subject: String?) -> TaskItem,
    private val setTaskDone: (id: String, done: Boolean) -> Boolean,
    private val web: WebHost? = null,
    private val homeworkFiles: HomeworkFileHost? = null,
    private val docs: DocHost? = null,
    private val books: BooksHost? = null,
    /** Видит ли выбранная модель изображения (для сканов страниц учебника). */
    private val vision: Boolean = false,
) : ToolHost {

    override fun defs(): List<ToolDef> = listOf(
        ToolDef(
            name = "get_schedule",
            description = "Расписание уроков и внеурочки из ЭПОС на дату (или несколько дней подряд).",
            parameters = buildJsonObject {
                put("type", "object")
                putJsonObject("properties") {
                    putJsonObject("date") {
                        put("type", "string")
                        put("description", "Дата в формате YYYY-MM-DD. Если не указана — сегодня.")
                    }
                    putJsonObject("days") {
                        put("type", "integer")
                        put("description", "Сколько дней подряд вернуть, от 1 до 7. По умолчанию 1.")
                    }
                }
            },
        ),
        ToolDef(
            name = "get_homework",
            description = "Домашние задания из ЭПОС за период дат (что задано к какому дню).",
            parameters = buildJsonObject {
                put("type", "object")
                putJsonObject("properties") {
                    putJsonObject("from") {
                        put("type", "string")
                        put("description", "Начало периода, YYYY-MM-DD. По умолчанию сегодня.")
                    }
                    putJsonObject("to") {
                        put("type", "string")
                        put("description", "Конец периода, YYYY-MM-DD. По умолчанию через 7 дней.")
                    }
                }
            },
        ),
        ToolDef(
            name = "get_grades",
            description = "Оценки из ЭПОС и средний балл по предметам за последние два месяца. Можно фильтровать по предмету.",
            parameters = buildJsonObject {
                put("type", "object")
                putJsonObject("properties") {
                    putJsonObject("subject") {
                        put("type", "string")
                        put("description", "Часть названия предмета, например «алгебра». Необязательно.")
                    }
                    putJsonObject("from") {
                        put("type", "string")
                        put("description", "Учитывать оценки не раньше этой даты, YYYY-MM-DD. Необязательно.")
                    }
                }
            },
        ),
        ToolDef(
            name = "get_tasks",
            description = "Список личных задач ученика (добавленных вручную или через add_task).",
            parameters = buildJsonObject {
                put("type", "object")
                putJsonObject("properties") {}
            },
        ),
        ToolDef(
            name = "add_task",
            description = "Добавить личную задачу ученика (например, «сделать проект по биологии к пятнице»).",
            parameters = buildJsonObject {
                put("type", "object")
                putJsonObject("properties") {
                    putJsonObject("title") {
                        put("type", "string")
                        put("description", "Текст задачи.")
                    }
                    putJsonObject("date") {
                        put("type", "string")
                        put("description", "Дата, к которой нужно сделать, YYYY-MM-DD. Необязательно.")
                    }
                    putJsonObject("subject") {
                        put("type", "string")
                        put("description", "Предмет. Необязательно.")
                    }
                }
                putJsonArray("required") { add(JsonPrimitive("title")) }
            },
        ),
        ToolDef(
            name = "complete_task",
            description = "Отметить личную задачу выполненной или снова активной.",
            parameters = buildJsonObject {
                put("type", "object")
                putJsonObject("properties") {
                    putJsonObject("id") {
                        put("type", "string")
                        put("description", "id задачи из get_tasks.")
                    }
                    putJsonObject("done") {
                        put("type", "boolean")
                        put("description", "true — выполнена (по умолчанию), false — вернуть в работу.")
                    }
                }
                putJsonArray("required") { add(JsonPrimitive("id")) }
            },
        ),
    ) + conditionalTools()

    private fun conditionalTools(): List<ToolDef> = buildList {
        if (web != null) {
            add(
                ToolDef(
                    name = "web_search",
                    description = "Найти информацию в интернете (поисковая выдача: заголовки, ссылки, краткие описания). Используй для свежих фактов, поиска решебников, справочных материалов. Чтобы прочитать страницу целиком — вызови read_url.",
                    parameters = buildJsonObject {
                        put("type", "object")
                        putJsonObject("properties") {
                            putJsonObject("query") {
                                put("type", "string")
                                put("description", "Поисковый запрос.")
                            }
                            putJsonObject("max_results") {
                                put("type", "integer")
                                put("description", "Сколько результатов вернуть, от 1 до 10. По умолчанию 6.")
                            }
                        }
                        putJsonArray("required") { add(JsonPrimitive("query")) }
                    },
                )
            )
            add(
                ToolDef(
                    name = "read_url",
                    description = "Открыть ссылку и прочитать её содержимое: веб-страницу, PDF, DOCX, PPTX, XLSX или текстовый файл. Возвращает заголовок и текст (до ~12000 символов).",
                    parameters = buildJsonObject {
                        put("type", "object")
                        putJsonObject("properties") {
                            putJsonObject("url") {
                                put("type", "string")
                                put("description", "Адрес http:// или https:// (можно без схемы).")
                            }
                        }
                        putJsonArray("required") { add(JsonPrimitive("url")) }
                    },
                )
            )
        }
        if (homeworkFiles != null) {
            add(
                ToolDef(
                    name = "read_homework_file",
                    description = "Прочитать вложение из домашнего задания ЭПОС (файл или внешнюю ссылку). Параметры id/url берутся из результата get_homework (поле files). Возвращает извлечённый текст.",
                    parameters = buildJsonObject {
                        put("type", "object")
                        putJsonObject("properties") {
                            putJsonObject("id") {
                                put("type", "integer")
                                put("description", "id вложения из get_homework (если есть).")
                            }
                            putJsonObject("url") {
                                put("type", "string")
                                put("description", "Ссылка вложения из get_homework (если есть).")
                            }
                            putJsonObject("name") {
                                put("type", "string")
                                put("description", "Имя файла (для определения формата). Необязательно.")
                            }
                        }
                    },
                )
            )
        }
        if (docs != null) {
            add(
                ToolDef(
                    name = "create_document",
                    description = "Создать документ и сохранить его на устройство (копия — в «Загрузки/AFKHW»). Форматы: docx (Word), pdf, md, txt, html, csv. Содержимое content — в Markdown (заголовки #, списки -, **жирный**, ссылки).",
                    parameters = buildJsonObject {
                        put("type", "object")
                        putJsonObject("properties") {
                            putJsonObject("title") {
                                put("type", "string")
                                put("description", "Название документа (без расширения).")
                            }
                            putJsonObject("format") {
                                put("type", "string")
                                put("enum", buildJsonArray { listOf("docx", "pdf", "md", "txt", "html", "csv").forEach { add(JsonPrimitive(it)) } })
                                put("description", "Формат файла: docx, pdf, md, txt, html или csv.")
                            }
                            putJsonObject("content") {
                                put("type", "string")
                                put("description", "Полное содержимое документа в Markdown (для csv — строки через перевод строки, разделитель «;»).")
                            }
                        }
                        putJsonArray("required") {
                            add(JsonPrimitive("title")); add(JsonPrimitive("format")); add(JsonPrimitive("content"))
                        }
                    },
                )
            )
            add(
                ToolDef(
                    name = "create_presentation",
                    description = "Создать презентацию PowerPoint (.pptx) и сохранить на устройство. Каждый слайд: title (заголовок) и bullets (список тезисов). Делай 5–12 слайдов, тезисы короткие.",
                    parameters = buildJsonObject {
                        put("type", "object")
                        putJsonObject("properties") {
                            putJsonObject("title") {
                                put("type", "string")
                                put("description", "Название презентации.")
                            }
                            putJsonObject("slides") {
                                put("type", "array")
                                put("description", "Слайды по порядку.")
                                putJsonObject("items") {
                                    put("type", "object")
                                    putJsonObject("properties") {
                                        putJsonObject("title") {
                                            put("type", "string")
                                            put("description", "Заголовок слайда.")
                                        }
                                        putJsonObject("bullets") {
                                            put("type", "array")
                                            putJsonObject("items") { put("type", "string") }
                                            put("description", "Тезисы слайда (3–6 коротких пунктов).")
                                        }
                                    }
                                    putJsonArray("required") { add(JsonPrimitive("title")); add(JsonPrimitive("bullets")) }
                                }
                            }
                        }
                        putJsonArray("required") { add(JsonPrimitive("title")); add(JsonPrimitive("slides")) }
                    },
                )
            )
            add(
                ToolDef(
                    name = "create_spreadsheet",
                    description = "Создать таблицу Excel (.xlsx) или CSV и сохранить на устройство. rows — список строк, каждая строка — список ячеек (первая строка обычно заголовки).",
                    parameters = buildJsonObject {
                        put("type", "object")
                        putJsonObject("properties") {
                            putJsonObject("title") {
                                put("type", "string")
                                put("description", "Название таблицы (оно же имя листа).")
                            }
                            putJsonObject("format") {
                                put("type", "string")
                                put("enum", buildJsonArray { listOf("xlsx", "csv").forEach { add(JsonPrimitive(it)) } })
                                put("description", "Формат: xlsx (по умолчанию) или csv.")
                            }
                            putJsonObject("rows") {
                                put("type", "array")
                                put("description", "Строки таблицы; каждая строка — массив значений ячеек.")
                                putJsonObject("items") {
                                    put("type", "array")
                                    putJsonObject("items") { put("type", "string") }
                                }
                            }
                        }
                        putJsonArray("required") { add(JsonPrimitive("title")); add(JsonPrimitive("rows")) }
                    },
                )
            )
        }
        if (books != null) {
            add(
                ToolDef(
                    name = "list_textbooks",
                    description = "Список учебников (PDF), загруженных пользователем в библиотеку приложения: id, название, предмет, число страниц, диапазон печатных страниц, смещение. Вызови, прежде чем читать учебник, если не знаешь его id.",
                    parameters = buildJsonObject {
                        put("type", "object")
                        putJsonObject("properties") {}
                    },
                )
            )
            add(
                ToolDef(
                    name = "read_textbook",
                    description = "Прочитать страницы учебника из библиотеки (до 5 страниц подряд). page — номер страницы в книге (печатный, как в оглавлении); приложение само пересчитает его в страницу PDF. Возвращает текст страниц и ссылку вида afkhw-book://id/pdf_page, которой можно сослаться на учебник в ответе. Если страница — скан без текста, вернётся изображение страницы (его видят только vision-модели).",
                    parameters = buildJsonObject {
                        put("type", "object")
                        putJsonObject("properties") {
                            putJsonObject("book") {
                                put("type", "string")
                                put("description", "id учебника из list_textbooks или его название (можно часть названия).")
                            }
                            putJsonObject("page") {
                                put("type", "integer")
                                put("description", "Печатная страница (номер в книге), с которой начать чтение.")
                            }
                            putJsonObject("count") {
                                put("type", "integer")
                                put("description", "Сколько страниц подряд прочитать, от 1 до 5. По умолчанию 1.")
                            }
                        }
                        putJsonArray("required") { add(JsonPrimitive("book")); add(JsonPrimitive("page")) }
                    },
                )
            )
            add(
                ToolDef(
                    name = "search_textbook",
                    description = "Найти фразу или слова по всему учебнику (по извлечённому тексту). Возвращает страницы с небольшими фрагментами вокруг совпадения. Для сканов без текстового слоя поиск не работает — используй read_textbook.",
                    parameters = buildJsonObject {
                        put("type", "object")
                        putJsonObject("properties") {
                            putJsonObject("book") {
                                put("type", "string")
                                put("description", "id учебника из list_textbooks или его название.")
                            }
                            putJsonObject("query") {
                                put("type", "string")
                                put("description", "Что искать: слово или фраза.")
                            }
                            putJsonObject("max_hits") {
                                put("type", "integer")
                                put("description", "Сколько страниц вернуть, от 1 до 15. По умолчанию 6.")
                            }
                        }
                        putJsonArray("required") { add(JsonPrimitive("book")); add(JsonPrimitive("query")) }
                    },
                )
            )
        }
    }

    override suspend fun callRich(name: String, arguments: String): ToolResult {
        if (name != "read_textbook" || books == null) return ToolResult(call(name, arguments))
        val args: JsonObject = runCatching { Json.parseToJsonElement(arguments.trim().ifEmpty { "{}" }) as? JsonObject }.getOrNull()
            ?: return ToolResult(errorJson("Некорректные аргументы инструмента $name: ожидается JSON-объект"))
        return try {
            readTextbookTool(args)
        } catch (e: Exception) {
            ToolResult(errorJson("Ошибка инструмента $name: ${e.message ?: e.javaClass.simpleName}"))
        }
    }

    override suspend fun call(name: String, arguments: String): String {
        val args: JsonObject = runCatching { Json.parseToJsonElement(arguments.trim().ifEmpty { "{}" }) as? JsonObject }.getOrNull()
            ?: return errorJson("Некорректные аргументы инструмента $name: ожидается JSON-объект")
        return try {
            when (name) {
                "get_schedule" -> getSchedule(args)
                "get_homework" -> getHomework(args)
                "get_grades" -> getGrades(args)
                "get_tasks" -> getTasks()
                "add_task" -> addTaskTool(args)
                "complete_task" -> completeTaskTool(args)
                "web_search" -> webSearchTool(args)
                "read_url" -> readUrlTool(args)
                "read_homework_file" -> readHomeworkFileTool(args)
                "create_document" -> createDocumentTool(args)
                "create_presentation" -> createPresentationTool(args)
                "create_spreadsheet" -> createSpreadsheetTool(args)
                "list_textbooks" -> books?.listTextbooks() ?: errorJson("Библиотека учебников недоступна")
                "read_textbook" -> readTextbookTool(args).content
                "search_textbook" -> searchTextbookTool(args)
                else -> errorJson("Неизвестный инструмент: $name")
            }
        } catch (e: Exception) {
            errorJson("Ошибка инструмента $name: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    private fun getSchedule(args: JsonObject): String {
        val snap = snapshot() ?: return errorJson("Данные ЭПОС ещё не загружены. Попроси пользователя открыть вкладку «Завтра» и нажать «Обновить».")
        val dateArg = args.str("date")
        val start = if (dateArg.isNullOrBlank()) Dates.now() else (Dates.parseYmd(dateArg) ?: return errorJson("Неверная дата «$dateArg». Нужен формат YYYY-MM-DD."))
        val days = (args["days"].asIntOrNull() ?: 1).coerceIn(1, 7)
        val out = buildJsonObject {
            put("from", Dates.toYmd(start))
            putJsonArray("days") {
                for (i in 0 until days) {
                    val d = start.plusDays(i.toLong())
                    val key = Dates.toYmd(d)
                    val day = snap.days[key]
                    add(
                        buildJsonObject {
                            put("date", key)
                            put("weekday", Dates.weekdayFull(d))
                            putJsonArray("lessons") {
                                day?.lessons?.forEach { l ->
                                    add(
                                        buildJsonObject {
                                            l.number?.let { put("number", it) }
                                            l.start?.let { put("start", it) }
                                            l.end?.let { put("end", it) }
                                            put("subject", l.subject)
                                            if (l.room.isNotBlank()) put("room", l.room)
                                            if (l.topic.isNotBlank()) put("topic", l.topic)
                                            if (l.cancelled) put("cancelled", true)
                                            if (l.replaced) put("replaced", true)
                                            if (l.transferred) put("transferred", true)
                                            if (!l.comment.isNullOrBlank()) put("comment", l.comment)
                                        }
                                    )
                                }
                            }
                            putJsonArray("extracurricular") {
                                day?.ec?.forEach { e ->
                                    add(
                                        buildJsonObject {
                                            e.start?.let { put("start", it) }
                                            e.end?.let { put("end", it) }
                                            put("title", e.title)
                                        }
                                    )
                                }
                            }
                            if (day == null || (day.lessons.isEmpty() && day.ec.isEmpty())) {
                                put("note", "На эту дату расписание в ЭПОС не опубликовано")
                            }
                        }
                    )
                }
            }
        }
        return out.toString()
    }

    private fun getHomework(args: JsonObject): String {
        val snap = snapshot() ?: return errorJson("Данные ЭПОС ещё не загружены. Попроси пользователя обновить данные на вкладке «Завтра».")
        val today = Dates.now()
        val from = args.str("from")?.takeIf { it.isNotBlank() }?.let { Dates.parseYmd(it) ?: return errorJson("Неверная дата from «$it». Нужен формат YYYY-MM-DD.") }
            ?: today
        val toRaw = args.str("to")?.takeIf { it.isNotBlank() }?.let { Dates.parseYmd(it) ?: return errorJson("Неверная дата to «$it». Нужен формат YYYY-MM-DD.") }
            ?: from.plusDays(7)
        val (a, b) = if (toRaw.isBefore(from)) toRaw to from else from to toRaw
        val limit = a.plusDays(60)
        val end = if (b.isAfter(limit)) limit else b

        val out = buildJsonObject {
            put("from", Dates.toYmd(a))
            put("to", Dates.toYmd(end))
            putJsonArray("days") {
                var d = a
                while (!d.isAfter(end)) {
                    val key = Dates.toYmd(d)
                    val items = snap.days[key]?.homeworks?.filter { it.text.isNotBlank() }.orEmpty()
                    if (items.isNotEmpty()) {
                        add(
                            buildJsonObject {
                                put("date", key)
                                put("weekday", Dates.weekdayFull(d))
                                putJsonArray("items") {
                                    items.forEach { h ->
                                        add(
                                            buildJsonObject {
                                                put("subject", h.subject)
                                                put("text", h.text)
                                                if (h.attachments > 0) put("attachments", h.attachments)
                                                if (h.classWork) put("classwork", true)
                                                if (h.files.isNotEmpty()) {
                                                    putJsonArray("files") {
                                                        h.files.forEach { f ->
                                                            add(
                                                                buildJsonObject {
                                                                    f.id?.let { put("id", it) }
                                                                    put("name", f.name)
                                                                    f.url?.let { put("url", it) }
                                                                    if (f.remote) put("remote", true)
                                                                    if (f.url != null && f.id == null) put("hint", "Внешняя ссылка: прочитай через read_url или read_homework_file(url=…)")
                                                                }
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        )
                                    }
                                }
                            }
                        )
                    }
                    d = d.plusDays(1)
                }
            }
            val snapshotFrom = Dates.parseYmd(snap.from)
            val snapshotTo = Dates.parseYmd(snap.to)
            if (snapshotTo != null && end.isAfter(snapshotTo)) {
                put("note", "Данные ЭПОС загружены только по ${Dates.toYmd(snapshotTo)}")
            }
        }
        return out.toString()
    }

    private fun getGrades(args: JsonObject): String {
        val snap = snapshot() ?: return errorJson("Данные ЭПОС ещё не загружены.")
        val subjectFilter = args.str("subject")?.trim()?.lowercase(Locale.ROOT).orEmpty()
        val fromKey = args.str("from")?.takeIf { it.isNotBlank() }?.let { Dates.parseYmd(it)?.let(Dates::toYmd) ?: return errorJson("Неверная дата from «$it». Нужен формат YYYY-MM-DD.") }

        val all = ArrayList<Mark>()
        for ((key, day) in snap.days) {
            if (fromKey != null && key < fromKey) continue
            all.addAll(day.marks)
        }
        val filtered = all.filter { m ->
            subjectFilter.isEmpty() || m.subject.lowercase(Locale.ROOT).contains(subjectFilter)
        }
        val grouped = filtered.groupBy { it.subject.ifBlank { "Без предмета" } }.toSortedMap()

        val out = buildJsonObject {
            put("period_from", fromKey ?: "все загруженные данные")
            putJsonArray("subjects") {
                for ((subject, list) in grouped) {
                    val nums = list.mapNotNull { it.value.trim().toDoubleOrNull() }
                    add(
                        buildJsonObject {
                            put("subject", subject)
                            if (nums.isNotEmpty()) {
                                put("average", (nums.average() * 100).roundToInt() / 100.0)
                            }
                            put("count", list.size)
                            putJsonArray("marks") {
                                list.sortedByDescending { it.date ?: "" }.forEach { m ->
                                    add(
                                        buildJsonObject {
                                            put("value", m.value)
                                            m.date?.let { d -> put("date", Dates.dmyToYmd(d) ?: d) }
                                            m.weight?.let { put("weight", it) }
                                            if (!m.controlForm.isNullOrBlank()) put("controlForm", m.controlForm)
                                            if (m.exam) put("exam", true)
                                        }
                                    )
                                }
                            }
                        }
                    )
                }
            }
        }
        return out.toString()
    }

    private fun getTasks(): String = taskListJson(tasks())

    private fun addTaskTool(args: JsonObject): String {
        val title = args.str("title")?.trim().orEmpty()
        if (title.isBlank()) return errorJson("Не указан текст задачи (title)")
        val dateRaw = args.str("date")?.trim()?.takeIf { it.isNotBlank() }
        val date = dateRaw?.let { Dates.parseYmd(it)?.let(Dates::toYmd) ?: return errorJson("Неверная дата «$it». Нужен формат YYYY-MM-DD.") }
        val subject = args.str("subject")?.trim()?.takeIf { it.isNotBlank() }
        val task = addTask(title, date, subject)
        return buildJsonObject {
            put("ok", true)
            put("task", taskJson(task))
        }.toString()
    }

    private fun completeTaskTool(args: JsonObject): String {
        val id = args.str("id")?.trim().orEmpty()
        if (id.isBlank()) return errorJson("Не указан id задачи")
        val done = args["done"]?.asStr()?.toBooleanStrictOrNull() ?: true
        val ok = setTaskDone(id, done)
        if (!ok) return errorJson("Задача с id «$id» не найдена")
        return buildJsonObject {
            put("ok", true)
            put("id", id)
            put("done", done)
        }.toString()
    }

    private fun taskJson(t: TaskItem): JsonObject = buildJsonObject {
        put("id", t.id)
        put("title", t.title)
        t.date?.let { put("date", it) }
        t.subject?.let { put("subject", it) }
        put("done", t.done)
    }

    // ---------- Интернет ----------

    private suspend fun webSearchTool(args: JsonObject): String {
        val host = web ?: return errorJson("Поиск в интернете недоступен")
        val query = args.str("query")?.trim().orEmpty()
        if (query.isBlank()) return errorJson("Не указан поисковый запрос (query)")
        val max = (args["max_results"].asIntOrNull() ?: 6).coerceIn(1, 10)
        return host.search(query, max)
    }

    private suspend fun readUrlTool(args: JsonObject): String {
        val host = web ?: return errorJson("Чтение ссылок недоступно")
        val url = args.str("url")?.trim().orEmpty()
        if (url.isBlank()) return errorJson("Не указана ссылка (url)")
        return host.readUrl(url)
    }

    private suspend fun readHomeworkFileTool(args: JsonObject): String {
        val host = homeworkFiles ?: return errorJson("Чтение вложений ЭПОС недоступно")
        val rawId = args["id"]?.asStr()?.trim().orEmpty()
        val id = rawId.toLongOrNull()
        if (rawId.isNotEmpty() && id == null) return errorJson("Некорректный id вложения «$rawId»")
        val url = args.str("url")?.trim()?.takeIf { it.isNotEmpty() }
        val name = args.str("name")?.trim()?.takeIf { it.isNotEmpty() }
        if (id == null && url == null) return errorJson("Укажи id или url вложения из get_homework")
        return host.readAttachment(id, url, name)
    }

    // ---------- Создание документов ----------

    private fun createDocumentTool(args: JsonObject): String {
        val host = docs ?: return errorJson("Создание документов недоступно")
        val title = args.str("title")?.trim().orEmpty()
        val format = args.str("format")?.trim().orEmpty()
        val content = args.str("content")?.trim().orEmpty()
        if (title.isBlank()) return errorJson("Не указано название документа (title)")
        if (format.isBlank()) return errorJson("Не указан формат (format): docx, pdf, md, txt, html или csv")
        if (content.isBlank()) return errorJson("Не указано содержимое (content)")
        return host.createDocument(title, format, content)
    }

    private fun createPresentationTool(args: JsonObject): String {
        val host = docs ?: return errorJson("Создание презентаций недоступно")
        val title = args.str("title")?.trim().orEmpty()
        val slidesArr = args["slides"] as? kotlinx.serialization.json.JsonArray
            ?: return errorJson("Не указан список слайдов (slides)")
        val slides = slidesArr.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val bullets = (o["bullets"] as? kotlinx.serialization.json.JsonArray)?.mapNotNull { b ->
                when (b) {
                    is JsonPrimitive -> b.asStr()?.trim()?.takeIf { it.isNotEmpty() }
                    is JsonObject -> (b.str("text") ?: b.str("title"))?.trim()?.takeIf { it.isNotEmpty() }
                    else -> null
                }
            }.orEmpty()
            SlideSpec(title = o.str("title")?.trim().orEmpty(), bullets = bullets)
        }
        if (slides.isEmpty()) return errorJson("Слайды пустые: нужен массив объектов {title, bullets}")
        return host.createPresentation(title, slides)
    }

    private fun createSpreadsheetTool(args: JsonObject): String {
        val host = docs ?: return errorJson("Создание таблиц недоступно")
        val title = args.str("title")?.trim().orEmpty()
        val format = args.str("format")?.trim()?.lowercase().orEmpty().ifEmpty { "xlsx" }
        val rowsArr = args["rows"] as? kotlinx.serialization.json.JsonArray
            ?: return errorJson("Не указаны строки таблицы (rows)")
        val rows = rowsArr.map { r ->
            when (r) {
                is kotlinx.serialization.json.JsonArray -> r.map { cell -> cellText(cell) }
                is JsonPrimitive -> listOf(cellText(r))
                else -> emptyList()
            }
        }.filter { it.isNotEmpty() }
        if (rows.isEmpty()) return errorJson("Таблица пустая: rows — массив строк, каждая строка — массив ячеек")
        return host.createSpreadsheet(title, format, rows)
    }

    private fun cellText(el: kotlinx.serialization.json.JsonElement): String = when (el) {
        is JsonPrimitive -> el.asStr() ?: ""
        is JsonObject -> el.str("text") ?: el.toString()
        else -> ""
    }

    // ---------- Учебники ----------

    private suspend fun readTextbookTool(args: JsonObject): ToolResult {
        val host = books ?: return ToolResult(errorJson("Библиотека учебников недоступна"))
        val book = args.str("book")?.trim().orEmpty()
        if (book.isEmpty()) return ToolResult(errorJson("Не указан учебник (book): id из list_textbooks или название"))
        val page = args["page"].asIntOrNull() ?: return ToolResult(errorJson("Не указана страница (page) — целое число, номер страницы в книге"))
        val count = (args["count"].asIntOrNull() ?: 1).coerceIn(1, 5)
        return host.readTextbook(book, page, count, vision)
    }

    private suspend fun searchTextbookTool(args: JsonObject): String {
        val host = books ?: return errorJson("Библиотека учебников недоступна")
        val book = args.str("book")?.trim().orEmpty()
        if (book.isEmpty()) return errorJson("Не указан учебник (book): id из list_textbooks или название")
        val query = args.str("query")?.trim().orEmpty()
        if (query.isEmpty()) return errorJson("Не указан поисковый запрос (query)")
        val max = (args["max_hits"].asIntOrNull() ?: 6).coerceIn(1, 15)
        return host.searchTextbook(book, query, max)
    }

    private fun taskListJson(list: List<TaskItem>): String = buildJsonObject {
        putJsonArray("tasks") { list.sortedBy { it.date ?: "9999-99-99" }.forEach { add(taskJson(it)) } }
    }.toString()

    private fun errorJson(message: String): String = buildJsonObject { put("error", message) }.toString()

    companion object {
        /** Короткое человекочитаемое описание вызова для интерфейса. */
        fun describeCall(name: String, arguments: String): String {
            val args = runCatching { Json.parseToJsonElement(arguments) as? JsonObject }.getOrNull()
            val date = args?.str("date")
            return when (name) {
                "get_schedule" -> "Смотрит расписание" + (if (!date.isNullOrBlank()) " на $date" else "")
                "get_homework" -> "Смотрит домашние задания"
                "get_grades" -> "Смотрит оценки"
                "get_tasks" -> "Смотрит задачи"
                "add_task" -> "Добавляет задачу"
                "complete_task" -> "Отмечает задачу"
                "web_search" -> "Ищет в интернете" + (args?.str("query")?.takeIf { it.isNotBlank() }?.let { " «${it.take(40)}»" } ?: "")
                "read_url" -> "Читает ссылку" + (args?.str("url")?.takeIf { it.isNotBlank() }?.let { " ${it.take(60)}" } ?: "")
                "read_homework_file" -> "Читает вложение из ДЗ" + (args?.str("name")?.takeIf { it.isNotBlank() }?.let { " «${it.take(40)}»" } ?: "")
                "create_document" -> "Создаёт документ" + (args?.str("format")?.let { " .$it" } ?: "")
                "create_presentation" -> "Создаёт презентацию"
                "create_spreadsheet" -> "Создаёт таблицу"
                "list_textbooks" -> "Смотрит список учебников"
                "read_textbook" -> "Читает учебник" + (args?.str("page")?.let { " (стр. $it)" } ?: "")
                "search_textbook" -> "Ищет в учебнике" + (args?.str("query")?.takeIf { it.isNotBlank() }?.let { " «${it.take(40)}»" } ?: "")
                else -> "Инструмент $name"
            }
        }
    }
}
