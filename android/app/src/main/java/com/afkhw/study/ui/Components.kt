package com.afkhw.study.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Заголовок секции: маленький, разреженный, акцентным цветом. */
@Composable
fun SectionTitle(text: String, trailing: String? = null, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.fillMaxWidth().padding(top = 10.dp, bottom = 2.dp, start = 4.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text.uppercase(),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
            letterSpacing = 1.sp,
            modifier = Modifier.weight(1f),
        )
        if (trailing != null) {
            Text(trailing, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Карточка-секция в стиле приложения. */
@Composable
fun SurfaceCard(
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.surface,
    borderColor: Color = MaterialTheme.colorScheme.outlineVariant,
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = color),
        border = BorderStroke(1.dp, borderColor),
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp), content = content)
    }
}

/** Маленькая цветная плашка (Отменён / Замена / Перенос). */
@Composable
fun Tag(text: String, color: Color, container: Color) {
    Surface(color = container, shape = RoundedCornerShape(8.dp)) {
        Text(
            text,
            style = MaterialTheme.typography.labelSmall,
            color = color,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}

/** Цвет оценки по числовому значению. */
fun gradeColor(value: Double?): Color = when {
    value == null -> TextMutedC
    value >= 4.5 -> Grade5
    value >= 3.5 -> Grade4
    value >= 2.5 -> Grade3
    else -> Grade2
}

/** "обновлено сегодня в 17:42" */
fun lastSyncLine(ms: Long): String {
    if (ms <= 0L) return "ещё не синхронизировано"
    val zdt = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault())
    val d = zdt.toLocalDate()
    val today = LocalDate.now()
    val hm = zdt.format(DateTimeFormatter.ofPattern("HH:mm"))
    return when (d) {
        today -> "обновлено сегодня в $hm"
        today.minusDays(1) -> "обновлено вчера в $hm"
        else -> "обновлено ${"%02d.%02d".format(d.dayOfMonth, d.monthValue)} в $hm"
    }
}

/** Центрированный текст-заглушка. */
@Composable
fun HintText(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = modifier,
    )
}
