package com.afkhw.study.feature.homework

import com.afkhw.study.data.Homework
import com.afkhw.study.data.HomeworkAttachment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.YearMonth

class HomeworkCalendarTest {
    @Test
    fun `calendar weeks start on Monday and include every date once`() {
        for (i in 0L..59L) {
            val month = YearMonth.of(2024, 1).plusMonths(i)
            val weeks = calendarWeeks(month)
            assertTrue(weeks.size in 4..6)
            assertEquals((1..month.lengthOfMonth()).map(month::atDay), weeks.flatten().filterNotNull())
            for (week in weeks) {
                assertEquals(7, week.size)
                week.forEachIndexed { column, date -> if (date != null) assertEquals(column + 1, date.dayOfWeek.value) }
            }
        }
    }

    @Test
    fun `attachment only assignments count but placeholders do not`() {
        assertTrue(Homework(files = listOf(HomeworkAttachment(name = "hw.pdf"))).hasContent())
        assertFalse(Homework(text = " ").hasContent())
    }
}
