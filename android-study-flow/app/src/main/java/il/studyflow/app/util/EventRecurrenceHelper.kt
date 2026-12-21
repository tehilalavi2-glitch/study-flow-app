package il.studyflow.app.util

import il.studyflow.app.data.CalendarEventEntity
import il.studyflow.app.data.RepeatRule
import java.time.LocalDate

/**
 * עזר מקומי לחישוב האם אירוע חוזר או חוג שבועי קבוע חל בתאריך מסוים.
 */
object EventRecurrenceHelper {

    fun occursOnDate(event: CalendarEventEntity, date: LocalDate): Boolean {
        val targetEpoch = date.toEpochDay()
        if (targetEpoch < event.dateEpochDay) return false
        val endEpoch = event.repeatEndEpochDay
        if (endEpoch != null && targetEpoch > endEpoch) return false

        val rule = runCatching { RepeatRule.valueOf(event.repeatRule) }.getOrDefault(RepeatRule.NONE)
        return when (rule) {
            RepeatRule.NONE -> targetEpoch == event.dateEpochDay
            RepeatRule.DAILY -> true
            RepeatRule.WEEKLY -> {
                val allowedDays = parseWeekDays(event.repeatDaysCsv)
                if (allowedDays.isNotEmpty()) {
                    date.dayOfWeek.value in allowedDays
                } else {
                    val startDate = LocalDate.ofEpochDay(event.dateEpochDay)
                    date.dayOfWeek == startDate.dayOfWeek
                }
            }
            RepeatRule.MONTHLY -> {
                val startDate = LocalDate.ofEpochDay(event.dateEpochDay)
                date.dayOfMonth == startDate.dayOfMonth
            }
        }
    }

    fun eventsForDate(allEvents: List<CalendarEventEntity>, date: LocalDate): List<CalendarEventEntity> {
        return allEvents
            .filter { occursOnDate(it, date) }
            .sortedBy { it.startMinutes }
    }

    fun parseWeekDays(csv: String): Set<Int> {
        if (csv.isBlank()) return emptySet()
        return csv.split(",")
            .mapNotNull { it.trim().toIntOrNull() }
            .filter { it in 1..7 }
            .toSet()
    }

    fun formatMinutes(totalMinutes: Int): String {
        val clamped = totalMinutes.coerceIn(0, 1440)
        val h = clamped / 60
        val m = clamped % 60
        return "%02d:%02d".format(h, m)
    }
}
