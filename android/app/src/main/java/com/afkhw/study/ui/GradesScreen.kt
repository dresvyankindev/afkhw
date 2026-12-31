package com.afkhw.study.ui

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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.afkhw.study.AppViewModel
import com.afkhw.study.data.Dates
import com.afkhw.study.data.Mark
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GradesScreen(vm: AppViewModel) {
    val snapshot by vm.snapshot.collectAsStateWithLifecycle()
    val marks = remember(snapshot) { snapshot?.days?.values?.flatMap { it.marks }.orEmpty() }
    val groups = remember(marks) {
        marks.groupBy { it.subject.ifBlank { "Без предмета" } }.toList().sortedBy { it.first.lowercase() }
    }
    val allNums = remember(marks) { marks.mapNotNull { it.value.trim().toDoubleOrNull() } }
    val ru = remember { Locale.forLanguageTag("ru") }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Text("Оценки", style = MaterialTheme.typography.headlineMedium)
            Text(
                "Из ЭПОС · примерно за последние два месяца",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (marks.isEmpty()) {
            item {
                SurfaceCard {
                    Text("Оценок пока нет", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Они появятся здесь после синхронизации с ЭПОС.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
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
