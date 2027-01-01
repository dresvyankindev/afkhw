package com.afkhw.study.feature.grades

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.afkhw.study.core.ui.EmptyState
import com.afkhw.study.core.ui.RoundIconButton
import com.afkhw.study.core.ui.SurfaceCard
import com.afkhw.study.core.ui.gradeColor
import com.afkhw.study.data.Dates
import com.afkhw.study.data.Mark
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun GradesScreen(vm: GradesViewModel, onOpenSettings: (String?) -> Unit) {
    val snapshot by vm.snapshot.collectAsStateWithLifecycle()
    val hasSession by vm.hasSession.collectAsStateWithLifecycle()
    val syncing by vm.syncing.collectAsStateWithLifecycle()
    val marks = remember(snapshot) { snapshot?.days?.values?.flatMap { it.marks }.orEmpty() }
    val groups = remember(marks) {
        marks.groupBy { it.subject.ifBlank { "Без предмета" } }.toList().sortedBy { it.first.lowercase() }
    }
    val allNums = remember(marks) { marks.mapNotNull { it.value.trim().toDoubleOrNull() } }
    val ru = remember { Locale.forLanguageTag("ru") }

    PullToRefreshBox(
        isRefreshing = syncing,
        onRefresh = { if (hasSession) vm.sync() },
        modifier = Modifier.fillMaxSize(),
    ) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Оценки", style = MaterialTheme.typography.headlineMedium)
                    Text(
                        "Из ЭПОС · примерно за последние два месяца",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                RoundIconButton(
                    icon = Icons.Rounded.Settings,
                    contentDescription = "Настройки",
                    onClick = { onOpenSettings(null) },
                    container = MaterialTheme.colorScheme.surface,
                    outlined = true,
                )
            }
        }
        if (marks.isEmpty()) {
            item {
                if (hasSession) {
                    EmptyState(
                        icon = Icons.Rounded.School,
                        title = "Оценок пока нет",
                        text = "Они появятся здесь после синхронизации с ЭПОС.",
                        actionLabel = "Обновить",
                        onAction = { vm.sync() },
                    )
                } else {
                    EmptyState(
                        icon = Icons.Rounded.School,
                        title = "Оценок пока нет",
                        text = "Подключите ЭПОС в настройках — оценки подтянутся автоматически.",
                        actionLabel = "Открыть настройки",
                        onAction = { onOpenSettings("EPOS") },
                    )
                }
            }
        } else {
            item {
                SurfaceCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                "Средний балл",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                if (allNums.isEmpty()) "—" else "%.2f".format(ru, allNums.average()),
                                style = MaterialTheme.typography.headlineMedium,
                                color = gradeColor(allNums.takeIf { it.isNotEmpty() }?.average()),
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                "Оценок",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text("${marks.size}", style = MaterialTheme.typography.titleLarge)
                        }
                    }
                }
            }
            items(groups, key = { it.first }) { (subject, list) -> SubjectCard(subject, list) }
        }
    }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SubjectCard(subject: String, list: List<Mark>) {
    val ru = remember { Locale.forLanguageTag("ru") }
    val nums = list.mapNotNull { it.value.trim().toDoubleOrNull() }
    val avg = nums.takeIf { it.isNotEmpty() }?.average()
    SurfaceCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(subject, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            if (avg != null) {
                val c = gradeColor(avg)
                Surface(color = c.copy(alpha = 0.16f), shape = RoundedCornerShape(10.dp)) {
                    Text(
                        "%.2f".format(ru, avg),
                        style = MaterialTheme.typography.titleMedium,
                        color = c,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            list.sortedByDescending { Dates.dmyToYmd(it.date) ?: "" }.forEach { m ->
                val c = gradeColor(m.value.trim().toDoubleOrNull())
                Surface(
                    color = c.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, c.copy(alpha = 0.35f)),
                ) {
                    Column(
                        Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(m.value, style = MaterialTheme.typography.titleMedium, color = c)
                        val ymd = Dates.dmyToYmd(m.date)
                        if (ymd != null) {
                            val suffix = if (m.exam) " · экз" else ""
                            Text(
                                ymd.substring(5).replace('-', '.') + suffix,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}
