package il.studyflow.app.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

enum class RepeatRule { NONE, DAILY, WEEKLY, MONTHLY }

enum class MasteryStatus(val labelHe: String) {
    NOT_STARTED("טרם התחיל"),
    LEARNING("בתהליך למידה"),
    NEEDS_PRACTICE("דרוש תרגול"),
    COMPLETED("הושלם"),
    MASTERED("שליטה מלאה")
}

enum class TaskPriority(val labelHe: String) {
    LOW("נמוכה"),
    MEDIUM("בינונית"),
    HIGH("גבוהה")
}

enum class EventCategory(val labelHe: String) {
    EXAM("מבחן"),
    STUDY("סשן למידה"),
    TASK("משימה"),
    CLASS("שיעור / חוג"),
    EVENT("אירוע")
}

@Entity(
    tableName = "calendar_events",
    indices = [Index("dateEpochDay"), Index("category")]
)
data class CalendarEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val dateEpochDay: Long,
    val startMinutes: Int,     // 0..1439
    val endMinutes: Int,       // 0..1440
    val category: String = EventCategory.EVENT.name,
    val colorHex: String = "#7B5EA7",
    val description: String = "",
    val repeatRule: String = RepeatRule.NONE.name,
    /**
     * לימים קבועים בשבוע (לדוגמה "1,3,5" כאשר 1=שני ... 7=ראשון לפי DayOfWeek.value).
     * משמש לחוגים ופעילויות שבועיות קבועות.
     */
    val repeatDaysCsv: String = "",
    val repeatEndEpochDay: Long? = null
)

@Entity(
    tableName = "exams",
    indices = [Index("examDateEpochDay")]
)
data class ExamEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val subject: String,
    val title: String,
    val examDateEpochDay: Long,
    val colorHex: String = "#C97896",
    val notes: String = "",
    val isCompleted: Boolean = false
)

@Entity(
    tableName = "topics",
    foreignKeys = [
        ForeignKey(
            entity = ExamEntity::class,
            parentColumns = ["id"],
            childColumns = ["examId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("examId")]
)
data class TopicEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val examId: Long,
    val title: String,
    val masteryStatus: String = MasteryStatus.NOT_STARTED.name,
    val estimatedMinutes: Int = 45
)

@Entity(
    tableName = "tasks",
    indices = [Index("dueDateEpochDay"), Index("isCompleted")]
)
data class TaskEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val dueDateEpochDay: Long? = null,
    val priority: String = TaskPriority.MEDIUM.name,
    val isCompleted: Boolean = false,
    val linkedExamId: Long? = null,
    val notes: String = "",
    val createdAtMillis: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "study_sessions",
    indices = [Index("startTimeMillis")]
)
data class StudySessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val subject: String = "",
    val topicId: Long? = null,
    val startTimeMillis: Long,
    val durationMinutes: Int,
    val completed: Boolean = true,
    val notes: String = ""
)

@Entity(tableName = "preferences")
data class PreferenceEntity(
    @PrimaryKey val key: String,
    val value: String
)

@Entity(tableName = "knowledge_entries")
data class KnowledgeEntryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val category: String,
    val title: String,
    val keywords: String,
    val body: String,
    val exercisePrompt: String = ""
)
