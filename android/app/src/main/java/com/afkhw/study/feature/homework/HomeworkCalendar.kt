package com.afkhw.study.feature.homework

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.afkhw.study.core.ui.PrimaryC
import com.afkhw.study.core.ui.SurfaceCard
import com.afkhw.study.data.Dates
import com.afkhw.study.data.EposSnapshot
import com.afkhw.study.data.Homework
import com.afkhw.study.data.TaskItem
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.TextStyle
import java.util.Locale

internal fun Homework.hasContent() = text.isNotBlank() || files.isNotEmpty() || attachments > 0

internal fun calendarWeeks(month: YearMonth): List<List<LocalDate?>> {
    val offset = month.atDay(1).dayOfWeek.value - 1
    val weeks = (offset + month.lengthOfMonth() + 6) / 7
    return List(weeks * 7) { index ->
        val day = index - offset + 1
        if (month.isValidDay(day)) month.atDay(day) else null
    }.chunked(7)
}

@Composable
internal fun HomeworkCalendar(
    today: LocalDate,
    selected: LocalDate,
    snapshot: EposSnapshot?,
    tasks: List<TaskItem>,
    onSelect: (LocalDate) -> Unit,
) {
    val month = YearMonth.from(selected)
    val weeks = remember(month) { calendarWeeks(month) }
    val taskDates = remember(tasks, today) { tasks.mapTo(mutableSetOf()) { it.date ?: today.toString() } }
    val colors = MaterialTheme.colorScheme
    val label = MaterialTheme.typography.labelSmall
    SurfaceCard {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { onSelect(selected.minusMonths(1)) }) {
                Icon(Icons.Rounded.ChevronLeft, "Предыдущий месяц")
            }
            val name = month.month.getDisplayName(TextStyle.FULL_STANDALONE, Locale.forLanguageTag("ru"))
            Text("${name.replaceFirstChar { it.titlecase() }} ${month.year}", Modifier.weight(1f),
                textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium)
            IconButton(onClick = { onSelect(selected.plusMonths(1)) }) {
                Icon(Icons.Rounded.ChevronRight, "Следующий месяц")
            }
        }
        Row(Modifier.fillMaxWidth()) {
            listOf("Пн", "Вт", "Ср", "Чт", "Пт", "Сб", "Вс").forEach {
                Text(it, Modifier.weight(1f), style = label, textAlign = TextAlign.Center, color = colors.onSurfaceVariant)
            }
        }
        Spacer(Modifier.height(4.dp))
        weeks.forEach { week ->
            Row(Modifier.fillMaxWidth()) {
                for (date in week) {
                    if (date == null) {
                        Spacer(Modifier.weight(1f))
                        continue
                    }
                    val key = date.toString()
                    val hasHomework = snapshot?.days?.get(key)?.homeworks?.any { it.hasContent() } == true
                    val hasTasks = key in taskDates
                    val active = date == selected
                    Surface(
                        selected = active,
                        onClick = { onSelect(date) },
                        modifier = Modifier.weight(1f).height(46.dp).semantics {
                            contentDescription = Dates.longDate(date) + (if (hasHomework) ", есть ДЗ" else "") +
                                (if (hasTasks) ", есть задачи" else "")
                        },
                        shape = RoundedCornerShape(12.dp),
                        border = if (date == today) BorderStroke(1.dp, colors.primary) else null,
                        color = if (active) colors.primaryContainer else Color.Transparent,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                            Text("${date.dayOfMonth}", style = MaterialTheme.typography.titleSmall,
                                color = if (active) colors.onPrimaryContainer else colors.onSurface)
                            Row(Modifier.height(9.dp), horizontalArrangement = Arrangement.spacedBy(3.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                if (hasHomework) Box(Modifier.size(5.dp).background(colors.primary, CircleShape))
                                if (hasTasks) Box(Modifier.size(5.dp).background(colors.secondary, CircleShape))
                            }
                        }
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(Modifier.size(6.dp).background(colors.primary, CircleShape))
            Text("ДЗ", style = label)
            Box(Modifier.size(6.dp).background(colors.secondary, CircleShape))
            Text("Задачи", style = label)
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { onSelect(today) }) { Text("Сегодня") }
        }
    }
}
