package com.afkhw.study.feature.homework

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.EventAvailable
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Login
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.afkhw.study.core.markdown.InlineMarkdownText
import com.afkhw.study.core.ui.EmptyHint
import com.afkhw.study.core.ui.EmptyState
import com.afkhw.study.core.ui.ErrorC
import com.afkhw.study.core.ui.ErrorContainerC
import com.afkhw.study.core.ui.OnErrorContainerC
import com.afkhw.study.core.ui.PrimaryC
import com.afkhw.study.core.ui.PrimaryContainerC
import com.afkhw.study.core.ui.RoundIconButton
import com.afkhw.study.core.ui.SecondaryC
import com.afkhw.study.core.ui.SectionTitle
import com.afkhw.study.core.ui.Surface2
import com.afkhw.study.core.ui.SurfaceCard
import com.afkhw.study.core.ui.Tag
import com.afkhw.study.core.ui.TertiaryC
import com.afkhw.study.core.ui.lastSyncLine
import com.afkhw.study.data.Dates
import com.afkhw.study.data.EcLesson
import com.afkhw.study.data.EposSnapshot
import com.afkhw.study.data.Homework
import com.afkhw.study.data.HomeworkAttachment
import com.afkhw.study.data.Lesson
import com.afkhw.study.data.TaskItem
import com.afkhw.study.files.FileOpener
import com.afkhw.study.files.FileTextExtractor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TomorrowScreen(vm: HomeworkViewModel, onOpenSettings: (String?) -> Unit) {
    val snapshot by vm.snapshot.collectAsStateWithLifecycle()
    val tasks by vm.tasks.collectAsStateWithLifecycle()
    val syncing by vm.syncing.collectAsStateWithLifecycle()
    val hasSession by vm.hasSession.collectAsStateWithLifecycle()
    val lastSyncAt by vm.lastSyncAt.collectAsStateWithLifecycle()
    val syncError by vm.syncError.collectAsStateWithLifecycle()
    val syncInfo by vm.syncInfo.collectAsStateWithLifecycle()
    val attachmentBusy by vm.attachmentBusy.collectAsStateWithLifecycle()
    val context = LocalContext.current

    fun openAttachment(att: HomeworkAttachment) {
        vm.downloadEposAttachment(att) { ok, message, file ->
            Toast.makeText(context, message, Toast.LENGTH_LONG).show()
            if (ok && file != null) {
                if (!FileOpener.open(context, file)) {
                    Toast.makeText(context, "Файл сохранён, но открыть его нечем — установи приложение для просмотра", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    val today = remember { LocalDate.now() }
    val todayYmd = remember(today) { Dates.toYmd(today) }
    val tomorrowYmd = remember(today) { Dates.toYmd(today.plusDays(1)) }
    var selectedYmd by rememberSaveable { mutableStateOf(todayYmd) }
    val selected = Dates.parseYmd(selectedYmd) ?: today
    var calendar by rememberSaveable { mutableStateOf(false) }
    val month = YearMonth.from(selected)
    val months = remember(hasSession, snapshot?.fetchedAt) { mutableStateMapOf<YearMonth, EposSnapshot>() }
    val loadedMonth = months[month]
    var request by remember(calendar, month, months) { mutableIntStateOf(0) }
    var monthError by remember(calendar, month, months) { mutableStateOf<String?>(null) }
    var monthBusy by remember(calendar, month, months, request) {
        mutableStateOf(calendar && hasSession && (loadedMonth == null || request > 0))
    }
    LaunchedEffect(calendar, month, months, request) {
        if (!monthBusy) return@LaunchedEffect
        monthError = null
        try {
            if (request == 0) delay(250) // Пропускаем промежуточные месяцы при быстром перелистывании.
            months[month] = vm.homeworkMonth(month)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            monthError = e.message ?: "Не удалось загрузить задания за месяц"
        } finally {
            monthBusy = false
        }
    }
    var showAdd by remember { mutableStateOf(false) }

    LaunchedEffect(hasSession) {
        if (hasSession && snapshot == null && !syncing) vm.sync()
    }

    val source = if (calendar) loadedMonth ?: snapshot else snapshot
    val day = source?.days?.get(selectedYmd)
    val lessons = if (calendar) emptyList() else day?.lessons.orEmpty()
    val ec = if (calendar) emptyList() else day?.ec.orEmpty()
    val homework = remember(day) { day?.homeworks?.filter { it.hasContent() }.orEmpty() }
    val match = remember(lessons, homework) { matchHomework(lessons, homework) }
    val dayTasks = remember(tasks, selectedYmd, todayYmd) {
        tasks.filter { it.date == selectedYmd || (it.date == null && selectedYmd == todayYmd) }
    }

    val title = when (selectedYmd) {
        todayYmd -> "Сегодня"
        tomorrowYmd -> "Завтра"
        else -> Dates.weekdayFull(selected)
    }
    val subtitle = if (selectedYmd == todayYmd || selectedYmd == tomorrowYmd) {
        Dates.longDate(selected)
    } else {
        "${selected.dayOfMonth} ${Dates.monthGen(selected)}"
    }

    Box(Modifier.fillMaxSize()) {
        PullToRefreshBox(
            isRefreshing = if (calendar) monthBusy else syncing,
            onRefresh = {
                if (!hasSession) return@PullToRefreshBox
                if (calendar) request++ else vm.sync()
            },
            modifier = Modifier.fillMaxSize(),
        ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 104.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                HeaderBlock(
                    title = if (calendar) "Календарь" else title,
                    subtitle = if (calendar) "ДЗ и личные задачи" else subtitle,
                    syncing = if (calendar) monthBusy else syncing,
                    hasSession = hasSession,
                    statusLine = when {
                        !hasSession -> null
                        !calendar -> lastSyncLine(lastSyncAt)
                        monthBusy -> "Загружаю задания…"
                        else -> loadedMonth?.let { lastSyncLine(Instant.parse(it.fetchedAt).toEpochMilli()) }
                    },
                    onRefresh = { if (calendar) request++ else vm.sync() },
                    calendar = calendar,
                    onToggleCalendar = {
                        if (calendar && (selected < today || selected > today.plusDays(7))) selectedYmd = todayYmd
                        calendar = !calendar
                    },
                    onOpenSettings = { onOpenSettings(null) },
                )
            }
            item {
                if (calendar) HomeworkCalendar(today, selected, source, tasks) { selectedYmd = Dates.toYmd(it) }
                else DayStrip(
                    today = today,
                    selectedYmd = selectedYmd,
                    snapshot = snapshot,
                    tasks = tasks,
                    onSelect = { selectedYmd = it },
                )
            }

            if (!hasSession) {
                item {
                    EmptyState(
                        icon = Icons.Rounded.Login,
                        title = "Подключите ЭПОС",
                        text = "Войдите через ЕСИА — приложение загрузит расписание, домашние задания и оценки. Данные останутся только на этом устройстве.",
                        actionLabel = "Открыть настройки",
                        onAction = { onOpenSettings("EPOS") },
                    )
                }
            } else {
                val error = if (calendar) monthError else syncError
                if (error != null) {
                    item {
                        Surface(color = ErrorContainerC, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 4.dp)) {
                                Text(error, style = MaterialTheme.typography.bodyMedium, color = OnErrorContainerC)
                                if (source != null) {
                                    Spacer(Modifier.height(2.dp))
                                    Text("Показаны сохранённые данные", style = MaterialTheme.typography.bodySmall, color = OnErrorContainerC)
                                }
                                Row {
                                    TextButton(onClick = { if (calendar) request++ else vm.sync() }) { Text("Повторить", color = ErrorC) }
                                    TextButton(onClick = { onOpenSettings("EPOS") }) { Text("Настройки", color = ErrorC) }
                                }
                            }
                        }
                    }
                } else if (!calendar && syncInfo != null && !syncing) {
                    item {
                        Text(syncInfo!!, style = MaterialTheme.typography.bodySmall, color = SecondaryC, modifier = Modifier.padding(horizontal = 4.dp))
                    }
                }

                if (lessons.isNotEmpty()) {
                    item { SectionTitle(text = "Уроки", trailing = "${lessons.size}") }
                    itemsIndexed(lessons, key = { i, l -> "lesson_${l.id ?: i}" }) { idx, lesson ->
                        LessonCard(
                            lesson = lesson,
                            homework = match.first[idx].orEmpty(),
                            busyKeys = attachmentBusy,
                            keyOf = { vm.attachmentKey(it) },
                            onOpenAttachment = ::openAttachment,
                        )
                    }
                }
                if (ec.isNotEmpty()) {
                    item { SectionTitle(text = "Внеурочка") }
                    itemsIndexed(ec, key = { i, e -> "ec_${e.id ?: i}" }) { _, e -> EcCard(e) }
                }
                if (calendar || match.second.isNotEmpty()) {
                    item { SectionTitle(text = if (calendar) Dates.longDate(selected) else "Домашние задания") }
                    if (calendar && loadedMonth != null && homework.isEmpty()) {
                        item { Text("На эту дату в ЭПОС нет домашних заданий", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                    itemsIndexed(match.second, key = { i, hw -> "hw_${selectedYmd}_${hw.id}_$i" }) { _, hw ->
                        HomeworkOnlyCard(
                            hw = hw,
                            busyKeys = attachmentBusy,
                            keyOf = { vm.attachmentKey(it) },
                            onOpenAttachment = ::openAttachment,
                        )
                    }
                }
                if (!calendar && lessons.isEmpty() && ec.isEmpty() && homework.isEmpty() && dayTasks.isEmpty()) {
                    item {
                        if (snapshot != null) {
                            EmptyState(
                                icon = Icons.Rounded.EventAvailable,
                                title = "На этот день пока ничего нет",
                                text = "Уроков, домашки и задач на эту дату нет. Расписание на будущие даты ЭПОС публикует позже.",
                            )
                        } else {
                            EmptyState(
                                icon = Icons.Rounded.Refresh,
                                title = "Данных пока нет",
                                text = "Загрузи расписание и домашку из ЭПОС — они появятся здесь.",
                                actionLabel = "Обновить",
                                onAction = { vm.sync() },
                            )
                        }
                    }
                }
            }

            item { SectionTitle(text = "Мои задачи", trailing = if (dayTasks.isNotEmpty()) "${dayTasks.count { !it.done }}/${dayTasks.size}" else null) }
            if (dayTasks.isEmpty()) {
                item {
                    EmptyHint(Icons.Rounded.Checklist, "На этот день задач нет. Нажмите «Задача», чтобы добавить свою.")
                }
            } else {
                items(dayTasks, key = { it.id }) { t ->
                    TaskRow(task = t, onToggle = { vm.toggleTask(t.id) }, onDelete = { vm.deleteTask(t.id) })
                }
            }
        }
        }

        ExtendedFloatingActionButton(
            onClick = { showAdd = true },
            icon = { Icon(Icons.Rounded.Add, contentDescription = null) },
            text = { Text("Задача") },
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
        )
    }

    if (showAdd) {
        AddTaskDialog(
            date = selectedYmd,
            onDismiss = { showAdd = false },
            onAdd = { title, subject ->
                vm.addTask(title, selectedYmd, subject)
                showAdd = false
            },
        )
    }
}

private fun normSubject(s: String): String = s.lowercase().replace('ё', 'е').trim()

/** Сопоставляет домашние задания с уроками по названию предмета. */
private fun matchHomework(lessons: List<Lesson>, homeworks: List<Homework>): Pair<Map<Int, List<Homework>>, List<Homework>> {
    val used = BooleanArray(homeworks.size)
    val byLesson = HashMap<Int, MutableList<Homework>>()
    lessons.forEachIndexed { idx, lesson ->
        val key = normSubject(lesson.subject)
        if (key.isEmpty()) return@forEachIndexed
        homeworks.forEachIndexed { i, hw ->
            if (!used[i] && normSubject(hw.subject) == key) {
                used[i] = true
                byLesson.getOrPut(idx) { mutableListOf() }.add(hw)
            }
        }
    }
    val unmatched = homeworks.filterIndexed { i, _ -> !used[i] }
    return byLesson to unmatched
}

@Composable
private fun HeaderBlock(
    title: String,
    subtitle: String,
    syncing: Boolean,
    hasSession: Boolean,
    statusLine: String?,
    onRefresh: () -> Unit,
    calendar: Boolean,
    onToggleCalendar: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.headlineMedium)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (statusLine != null) {
                Text(statusLine, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        TextButton(onClick = onToggleCalendar) { Text(if (calendar) "Неделя" else "Месяц") }
        if (hasSession) {
            Box(contentAlignment = Alignment.Center) {
                if (syncing) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.primary)
                } else {
                    RoundIconButton(
                        icon = Icons.Rounded.Refresh,
                        contentDescription = "Обновить",
                        onClick = onRefresh,
                        container = MaterialTheme.colorScheme.surface,
                        tint = MaterialTheme.colorScheme.primary,
                        outlined = true,
                    )
                }
            }
        }
        RoundIconButton(
            icon = Icons.Rounded.Settings,
            contentDescription = "Настройки",
            onClick = onOpenSettings,
            container = MaterialTheme.colorScheme.surface,
            outlined = true,
        )
    }
}

@Composable
private fun DayStrip(
    today: LocalDate,
    selectedYmd: String,
    snapshot: EposSnapshot?,
    tasks: List<TaskItem>,
    onSelect: (String) -> Unit,
) {
    val days = remember(today) { (0..7).map { today.plusDays(it.toLong()) } }
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(days) { d ->
            val ymd = Dates.toYmd(d)
            val selected = ymd == selectedYmd
            val day = snapshot?.days?.get(ymd)
            val hasData = day != null && (day.lessons.isNotEmpty() || day.ec.isNotEmpty() || day.homeworks.any { it.hasContent() })
            val hasTasks = tasks.any { it.date == ymd }
            val shape = RoundedCornerShape(16.dp)
            Surface(
                shape = shape,
                color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.width(54.dp).clip(shape).clickable { onSelect(ymd) },
            ) {
                Column(Modifier.padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        Dates.weekdayShort(d),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        "${d.dayOfMonth}",
                        style = MaterialTheme.typography.titleMedium,
                        color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(Modifier.height(4.dp))
                    Box(
                        Modifier
                            .size(5.dp)
                            .background(
                                color = when {
                                    hasTasks -> SecondaryC
                                    hasData -> PrimaryC
                                    else -> Color.Transparent
                                },
                                shape = CircleShape,
                            )
                    )
                }
            }
        }
    }
}

@Composable
private fun LessonCard(
    lesson: Lesson,
    homework: List<Homework>,
    busyKeys: Set<String>,
    keyOf: (HomeworkAttachment) -> String,
    onOpenAttachment: (HomeworkAttachment) -> Unit,
) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.fillMaxWidth().padding(14.dp)) {
            Column(Modifier.width(52.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    lesson.start ?: "—",
                    style = MaterialTheme.typography.titleMedium,
                    color = if (lesson.cancelled) muted else MaterialTheme.colorScheme.onSurface,
                )
                if (lesson.end != null) Text(lesson.end, style = MaterialTheme.typography.labelSmall, color = muted)
                Spacer(Modifier.height(6.dp))
                Surface(shape = RoundedCornerShape(8.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
                    Text(
                        lesson.number?.let { "№$it" } ?: "·",
                        style = MaterialTheme.typography.labelSmall,
                        color = muted,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    lesson.subject.ifBlank { "Урок" },
                    style = MaterialTheme.typography.titleMedium,
                    textDecoration = if (lesson.cancelled) TextDecoration.LineThrough else null,
                    color = if (lesson.cancelled) muted else MaterialTheme.colorScheme.onSurface,
                )
                val meta = listOfNotNull(
                    lesson.room.takeIf { it.isNotBlank() }?.let { "каб. $it" },
                    lesson.group.takeIf { it.isNotBlank() && it != lesson.subject },
                ).joinToString(" · ")
                if (meta.isNotBlank()) Text(meta, style = MaterialTheme.typography.bodySmall, color = muted)
                if (lesson.topic.isNotBlank()) {
                    Text(lesson.topic, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.secondary)
                }
                val tags = buildList {
                    if (lesson.cancelled) add(Triple("Отменён", ErrorC, ErrorContainerC))
                    if (lesson.replaced) add(Triple("Замена", TertiaryC, Color(0xFF3B2C17)))
                    if (lesson.transferred) add(Triple("Перенос", PrimaryC, PrimaryContainerC))
                }
                if (tags.isNotEmpty()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        tags.forEach { (t, c, bg) -> Tag(t, c, bg) }
                    }
                }
                if (!lesson.comment.isNullOrBlank()) {
                    Text(lesson.comment, style = MaterialTheme.typography.bodySmall, color = muted)
                }
                homework.forEach { hw -> HomeworkBlock(hw, busyKeys, keyOf, onOpenAttachment) }
            }
        }
    }
}

@Composable
private fun HomeworkBlock(
    hw: Homework,
    busyKeys: Set<String>,
    keyOf: (HomeworkAttachment) -> String,
    onOpenAttachment: (HomeworkAttachment) -> Unit,
) {
    Surface(
        color = Surface2,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "ДОМАШНЕЕ ЗАДАНИЕ",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    letterSpacing = 0.6.sp,
                )
                val count = maxOf(hw.attachments, hw.files.size)
                if (count > 0) {
                    Text(
                        "  ·  вложений: $count",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            InlineMarkdownText(hw.text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
            if (hw.files.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                hw.files.forEach { att ->
                    AttachmentRow(att, busy = keyOf(att) in busyKeys, onClick = { onOpenAttachment(att) })
                }
            }
        }
    }
}

@Composable
private fun HomeworkOnlyCard(
    hw: Homework,
    busyKeys: Set<String>,
    keyOf: (HomeworkAttachment) -> String,
    onOpenAttachment: (HomeworkAttachment) -> Unit,
) {
    SurfaceCard {
        Text(hw.subject.ifBlank { "Домашнее задание" }, style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(4.dp))
        InlineMarkdownText(hw.text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
        if (hw.files.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            hw.files.forEach { att ->
                AttachmentRow(att, busy = keyOf(att) in busyKeys, onClick = { onOpenAttachment(att) })
            }
        }
        if (hw.files.isEmpty() && hw.attachments > 0) {
            Spacer(Modifier.height(4.dp))
            Text("Вложений: ${hw.attachments}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Строка вложения к ДЗ: нажатие — скачать в «Загрузки/AFKHW» и открыть. */
@Composable
private fun AttachmentRow(att: HomeworkAttachment, busy: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    Surface(
        shape = shape,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp).clip(shape).clickable(enabled = !busy) { onClick() },
    ) {
        Row(Modifier.padding(start = 8.dp, end = 8.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(
                if (att.remote) Icons.Rounded.Link else Icons.Rounded.AttachFile,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    att.name,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                val meta = listOfNotNull(
                    if (att.remote) "ссылка" else null,
                    att.size?.let { FileTextExtractor.humanSize(it) }?.takeIf { it.isNotEmpty() },
                    if (!att.remote) "скачать" else "открыть",
                ).joinToString(" · ")
                Text(meta, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.width(8.dp))
            if (busy) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.primary)
            } else {
                Icon(
                    Icons.Rounded.Download,
                    contentDescription = "Скачать",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@Composable
private fun EcCard(e: EcLesson) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.width(52.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(e.start ?: "—", style = MaterialTheme.typography.titleMedium)
                if (e.end != null) Text(e.end, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(e.title.ifBlank { "Внеурочка" }, style = MaterialTheme.typography.titleMedium)
                Text("Внеурочка", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
            }
        }
    }
}

@Composable
private fun TaskRow(task: TaskItem, onToggle: () -> Unit, onDelete: () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(checked = task.done, onCheckedChange = { onToggle() })
            Column(Modifier.weight(1f)) {
                Text(
                    task.title,
                    style = MaterialTheme.typography.bodyLarge,
                    textDecoration = if (task.done) TextDecoration.LineThrough else null,
                    color = if (task.done) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                )
                if (!task.subject.isNullOrBlank()) {
                    Text(task.subject, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.secondary)
                }
            }
            IconButton(onClick = onDelete) {
                Icon(Icons.Rounded.Delete, contentDescription = "Удалить", tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun AddTaskDialog(date: String, onDismiss: () -> Unit, onAdd: (title: String, subject: String?) -> Unit) {
    var title by remember { mutableStateOf("") }
    var subject by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Surface2,
        title = { Text("Новая задача") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Что сделать") },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = subject,
                    onValueChange = { subject = it },
                    label = { Text("Предмет (необязательно)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    "Дата: ${Dates.ymdToDmy(date)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onAdd(title.trim(), subject.trim().ifEmpty { null }) },
                enabled = title.isNotBlank(),
            ) { Text("Добавить") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } },
    )
}
