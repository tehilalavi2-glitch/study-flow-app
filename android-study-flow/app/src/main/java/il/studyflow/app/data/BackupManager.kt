package il.studyflow.app.data

import androidx.room.withTransaction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * גיבוי ושחזור מקומיים בפורמט JSON באמצעות org.json המובנה באנדרואיד (ללא ספריות רשת/צד שלישי).
 */
object BackupManager {

    private const val FORMAT_VERSION = 1

    suspend fun exportToJson(db: StudyFlowDatabase): String = withContext(Dispatchers.IO) {
        val root = JSONObject()
        root.put("formatVersion", FORMAT_VERSION)
        root.put("exportedAtMillis", System.currentTimeMillis())

        val eventsArr = JSONArray()
        for (e in db.calendarEventDao().getAll()) {
            eventsArr.put(
                JSONObject()
                    .put("id", e.id)
                    .put("title", e.title)
                    .put("dateEpochDay", e.dateEpochDay)
                    .put("startMinutes", e.startMinutes)
                    .put("endMinutes", e.endMinutes)
                    .put("category", e.category)
                    .put("colorHex", e.colorHex)
                    .put("description", e.description)
                    .put("repeatRule", e.repeatRule)
                    .put("repeatDaysCsv", e.repeatDaysCsv)
                    .put("repeatEndEpochDay", e.repeatEndEpochDay ?: JSONObject.NULL)
            )
        }
        root.put("events", eventsArr)

        val examsArr = JSONArray()
        for (x in db.examDao().getAll()) {
            examsArr.put(
                JSONObject()
                    .put("id", x.id)
                    .put("subject", x.subject)
                    .put("title", x.title)
                    .put("examDateEpochDay", x.examDateEpochDay)
                    .put("colorHex", x.colorHex)
                    .put("notes", x.notes)
                    .put("isCompleted", x.isCompleted)
            )
        }
        root.put("exams", examsArr)

        val topicsArr = JSONArray()
        for (t in db.topicDao().getAll()) {
            topicsArr.put(
                JSONObject()
                    .put("id", t.id)
                    .put("examId", t.examId)
                    .put("title", t.title)
                    .put("masteryStatus", t.masteryStatus)
                    .put("estimatedMinutes", t.estimatedMinutes)
            )
        }
        root.put("topics", topicsArr)

        val tasksArr = JSONArray()
        for (k in db.taskDao().getAll()) {
            tasksArr.put(
                JSONObject()
                    .put("id", k.id)
                    .put("title", k.title)
                    .put("dueDateEpochDay", k.dueDateEpochDay ?: JSONObject.NULL)
                    .put("priority", k.priority)
                    .put("isCompleted", k.isCompleted)
                    .put("linkedExamId", k.linkedExamId ?: JSONObject.NULL)
                    .put("notes", k.notes)
                    .put("createdAtMillis", k.createdAtMillis)
            )
        }
        root.put("tasks", tasksArr)

        val sessionsArr = JSONArray()
        for (s in db.studySessionDao().getAll()) {
            sessionsArr.put(
                JSONObject()
                    .put("id", s.id)
                    .put("subject", s.subject)
                    .put("topicId", s.topicId ?: JSONObject.NULL)
                    .put("startTimeMillis", s.startTimeMillis)
                    .put("durationMinutes", s.durationMinutes)
                    .put("completed", s.completed)
                    .put("notes", s.notes)
            )
        }
        root.put("sessions", sessionsArr)

        val prefsArr = JSONArray()
        for (p in db.preferenceDao().getAll()) {
            prefsArr.put(
                JSONObject()
                    .put("key", p.key)
                    .put("value", p.value)
            )
        }
        root.put("preferences", prefsArr)

        root.toString(2)
    }

    suspend fun importFromJson(db: StudyFlowDatabase, jsonText: String): Boolean =
        withContext(Dispatchers.IO) {
            runCatching {
                val root = JSONObject(jsonText)
                val version = root.optInt("formatVersion", -1)
                require(version in 1..FORMAT_VERSION) { "גרסת גיבוי לא נתמכת" }

                db.withTransaction {
                    db.topicDao().clearAll()
                    db.examDao().clearAll()
                    db.calendarEventDao().clearAll()
                    db.taskDao().clearAll()
                    db.studySessionDao().clearAll()
                    db.preferenceDao().clearAll()

                    val examsArr = root.optJSONArray("exams") ?: JSONArray()
                    for (i in 0 until examsArr.length()) {
                        val o = examsArr.getJSONObject(i)
                        db.examDao().upsert(
                            ExamEntity(
                                id = o.getLong("id"),
                                subject = o.getString("subject"),
                                title = o.getString("title"),
                                examDateEpochDay = o.getLong("examDateEpochDay"),
                                colorHex = o.optString("colorHex", "#C97896"),
                                notes = o.optString("notes", ""),
                                isCompleted = o.optBoolean("isCompleted", false)
                            )
                        )
                    }

                    val topicsArr = root.optJSONArray("topics") ?: JSONArray()
                    for (i in 0 until topicsArr.length()) {
                        val o = topicsArr.getJSONObject(i)
                        db.topicDao().upsert(
                            TopicEntity(
                                id = o.getLong("id"),
                                examId = o.getLong("examId"),
                                title = o.getString("title"),
                                masteryStatus = o.optString("masteryStatus", MasteryStatus.NOT_STARTED.name),
                                estimatedMinutes = o.optInt("estimatedMinutes", 45)
                            )
                        )
                    }

                    val eventsArr = root.optJSONArray("events") ?: JSONArray()
                    for (i in 0 until eventsArr.length()) {
                        val o = eventsArr.getJSONObject(i)
                        db.calendarEventDao().upsert(
                            CalendarEventEntity(
                                id = o.getLong("id"),
                                title = o.getString("title"),
                                dateEpochDay = o.getLong("dateEpochDay"),
                                startMinutes = o.getInt("startMinutes"),
                                endMinutes = o.getInt("endMinutes"),
                                category = o.optString("category", EventCategory.EVENT.name),
                                colorHex = o.optString("colorHex", "#7B5EA7"),
                                description = o.optString("description", ""),
                                repeatRule = o.optString("repeatRule", RepeatRule.NONE.name),
                                repeatDaysCsv = o.optString("repeatDaysCsv", ""),
                                repeatEndEpochDay = if (o.isNull("repeatEndEpochDay")) null else o.getLong("repeatEndEpochDay")
                            )
                        )
                    }

                    val tasksArr = root.optJSONArray("tasks") ?: JSONArray()
                    for (i in 0 until tasksArr.length()) {
                        val o = tasksArr.getJSONObject(i)
                        db.taskDao().upsert(
                            TaskEntity(
                                id = o.getLong("id"),
                                title = o.getString("title"),
                                dueDateEpochDay = if (o.isNull("dueDateEpochDay")) null else o.getLong("dueDateEpochDay"),
                                priority = o.optString("priority", TaskPriority.MEDIUM.name),
                                isCompleted = o.optBoolean("isCompleted", false),
                                linkedExamId = if (o.isNull("linkedExamId")) null else o.getLong("linkedExamId"),
                                notes = o.optString("notes", ""),
                                createdAtMillis = o.optLong("createdAtMillis", System.currentTimeMillis())
                            )
                        )
                    }

                    val sessionsArr = root.optJSONArray("sessions") ?: JSONArray()
                    for (i in 0 until sessionsArr.length()) {
                        val o = sessionsArr.getJSONObject(i)
                        db.studySessionDao().insert(
                            StudySessionEntity(
                                id = o.getLong("id"),
                                subject = o.optString("subject", ""),
                                topicId = if (o.isNull("topicId")) null else o.getLong("topicId"),
                                startTimeMillis = o.getLong("startTimeMillis"),
                                durationMinutes = o.getInt("durationMinutes"),
                                completed = o.optBoolean("completed", true),
                                notes = o.optString("notes", "")
                            )
                        )
                    }

                    val prefsArr = root.optJSONArray("preferences") ?: JSONArray()
                    for (i in 0 until prefsArr.length()) {
                        val o = prefsArr.getJSONObject(i)
                        db.preferenceDao().put(
                            PreferenceEntity(
                                key = o.getString("key"),
                                value = o.getString("value")
                            )
                        )
                    }
                }
                db.ensureSeeded()
            }.isSuccess
        }
}
