package il.studyflow.app.util

import il.studyflow.app.data.CalendarEventEntity
import il.studyflow.app.data.EventCategory
import il.studyflow.app.data.ExamEntity
import il.studyflow.app.data.MasteryStatus
import il.studyflow.app.data.TaskEntity
import il.studyflow.app.data.TaskPriority
import il.studyflow.app.data.TopicEntity
import java.time.LocalDate

/**
 * מנוע תכנון למידה מקומי 100% אופליין.
 * מתחשב בתאריכי מבחנים, מצב שליטה בנושאים, חוגים/אירועים קבועים, משימות והעדפות זמן אישיות.
 */
object StudyPlannerEngine {

    data class PlannerPreferences(
        val studyStartMinutes: Int = 15 * 60,
        val studyEndMinutes: Int = 20 * 60,
        val dailyGoalMinutes: Int = 90,
        val breakMinutes: Int = 10,
        val maxSessionMinutes: Int = 45
    )

    data class PlannedBlock(
        val id: Int,
        var title: String,
        var startMinutes: Int,
        var endMinutes: Int,
        val colorHex: String,
        val description: String,
        val category: EventCategory = EventCategory.STUDY,
        var enabled: Boolean = true
    )

    private data class WorkCandidate(
        val title: String,
        val durationMinutes: Int,
        val urgencyScore: Int,
        val colorHex: String,
        val description: String,
        val category: EventCategory
    )

    private data class Interval(val start: Int, val end: Int)

    fun generatePlan(
        targetDate: LocalDate,
        exams: List<ExamEntity>,
        topics: List<TopicEntity>,
        tasks: List<TaskEntity>,
        existingEvents: List<CalendarEventEntity>,
        prefs: PlannerPreferences
    ): List<PlannedBlock> {
        val windowStart = prefs.studyStartMinutes.coerceIn(0, 23 * 60)
        val windowEnd = prefs.studyEndMinutes.coerceIn(windowStart + 30, 24 * 60)
        val targetEpoch = targetDate.toEpochDay()

        // 1. איתור חלונות פנויים לאחר קיזוז חוגים/אירועים קיימים באותו יום
        val busy = EventRecurrenceHelper.eventsForDate(existingEvents, targetDate)
            .map { Interval(it.startMinutes.coerceAtLeast(windowStart), it.endMinutes.coerceAtMost(windowEnd)) }
            .filter { it.end > it.start }
            .sortedBy { it.start }

        val mergedBusy = mutableListOf<Interval>()
        for (iv in busy) {
            if (mergedBusy.isEmpty() || iv.start > mergedBusy.last().end) {
                mergedBusy.add(iv)
            } else {
                val last = mergedBusy.removeAt(mergedBusy.lastIndex)
                mergedBusy.add(Interval(last.start, maxOf(last.end, iv.end)))
            }
        }

        val freeSlots = mutableListOf<Interval>()
        var cursor = windowStart
        for (b in mergedBusy) {
            if (b.start > cursor) {
                freeSlots.add(Interval(cursor, b.start))
            }
            cursor = maxOf(cursor, b.end)
        }
        if (windowEnd > cursor) {
            freeSlots.add(Interval(cursor, windowEnd))
        }
        if (freeSlots.isEmpty()) return emptyList()

        // 2. איסוף ודירוג נושאים ממבחנים קרובים ומשימות
        val candidates = mutableListOf<WorkCandidate>()
        val examMap = exams.filter { !it.isCompleted && it.examDateEpochDay >= targetEpoch }.associateBy { it.id }

        topics.forEach { topic ->
            val exam = examMap[topic.examId] ?: return@forEach
            val status = runCatching { MasteryStatus.valueOf(topic.masteryStatus) }.getOrDefault(MasteryStatus.NOT_STARTED)
            if (status == MasteryStatus.COMPLETED || status == MasteryStatus.MASTERED) return@forEach

            val daysLeft = (exam.examDateEpochDay - targetEpoch).coerceAtLeast(0).toInt()
            val statusBonus = when (status) {
                MasteryStatus.NEEDS_PRACTICE -> 35
                MasteryStatus.NOT_STARTED -> 25
                MasteryStatus.LEARNING -> 15
                else -> 0
            }
            val urgency = (100 - daysLeft.coerceAtMost(60)) + statusBonus
            val blockMin = topic.estimatedMinutes.coerceIn(15, prefs.maxSessionMinutes)
            candidates.add(
                WorkCandidate(
                    title = "${exam.subject}: ${topic.title}",
                    durationMinutes = blockMin,
                    urgencyScore = urgency,
                    colorHex = exam.colorHex,
                    description = "הכנה למבחן '${exam.title}' (${status.labelHe}, בעוד $daysLeft ימים)",
                    category = EventCategory.STUDY
                )
            )
        }

        tasks.filter { !it.isCompleted && (it.dueDateEpochDay == null || it.dueDateEpochDay <= targetEpoch + 2) }
            .forEach { task ->
                val priority = runCatching { TaskPriority.valueOf(task.priority) }.getOrDefault(TaskPriority.MEDIUM)
                val pScore = when (priority) {
                    TaskPriority.HIGH -> 95
                    TaskPriority.MEDIUM -> 65
                    TaskPriority.LOW -> 40
                }
                val overdueBonus = if (task.dueDateEpochDay != null && task.dueDateEpochDay <= targetEpoch) 25 else 0
                candidates.add(
                    WorkCandidate(
                        title = "משימה: ${task.title}",
                        durationMinutes = 30.coerceAtMost(prefs.maxSessionMinutes),
                        urgencyScore = pScore + overdueBonus,
                        colorHex = "#4FA889",
                        description = "עדיפות ${priority.labelHe}${if (task.notes.isNotBlank()) " · ${task.notes}" else ""}",
                        category = EventCategory.TASK
                    )
                )
            }

        if (candidates.isEmpty()) return emptyList()
        val sortedCandidates = candidates.sortedByDescending { it.urgencyScore }

        // 3. שיבוץ בתוך החלונות הפנויים עד ליעד היומי
        val result = mutableListOf<PlannedBlock>()
        var remainingGoal = prefs.dailyGoalMinutes.coerceAtLeast(15)
        var candidateIdx = 0
        var nextId = 1

        for (slot in freeSlots) {
            var pos = slot.start
            while (pos + 15 <= slot.end && remainingGoal > 0 && candidateIdx < sortedCandidates.size) {
                val cand = sortedCandidates[candidateIdx]
                val available = slot.end - pos
                val duration = minOf(cand.durationMinutes, available, remainingGoal)
                if (duration < 15) break

                result.add(
                    PlannedBlock(
                        id = nextId++,
                        title = cand.title,
                        startMinutes = pos,
                        endMinutes = pos + duration,
                        colorHex = cand.colorHex,
                        description = cand.description,
                        category = cand.category,
                        enabled = true
                    )
                )
                remainingGoal -= duration
                pos += duration + prefs.breakMinutes.coerceIn(0, 30)
                candidateIdx++
            }
            if (remainingGoal <= 0 || candidateIdx >= sortedCandidates.size) break
        }

        return result
    }
}
