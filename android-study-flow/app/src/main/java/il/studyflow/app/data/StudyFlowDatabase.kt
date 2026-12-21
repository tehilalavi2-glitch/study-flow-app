package il.studyflow.app.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Database(
    entities = [
        CalendarEventEntity::class,
        ExamEntity::class,
        TopicEntity::class,
        TaskEntity::class,
        StudySessionEntity::class,
        PreferenceEntity::class,
        KnowledgeEntryEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class StudyFlowDatabase : RoomDatabase() {
    abstract fun calendarEventDao(): CalendarEventDao
    abstract fun examDao(): ExamDao
    abstract fun topicDao(): TopicDao
    abstract fun taskDao(): TaskDao
    abstract fun studySessionDao(): StudySessionDao
    abstract fun preferenceDao(): PreferenceDao
    abstract fun knowledgeDao(): KnowledgeDao

    suspend fun ensureSeeded() = withContext(Dispatchers.IO) {
        if (knowledgeDao().count() == 0) {
            knowledgeDao().insertAll(KnowledgeSeed.initialEntries())
        }
        if (preferenceDao().get(PREF_DAILY_GOAL_MINUTES) == null) {
            preferenceDao().put(PreferenceEntity(PREF_DAILY_GOAL_MINUTES, "90"))
        }
        if (preferenceDao().get(PREF_STUDY_START_MINUTE) == null) {
            preferenceDao().put(PreferenceEntity(PREF_STUDY_START_MINUTE, (15 * 60).toString())) // 15:00
        }
        if (preferenceDao().get(PREF_STUDY_END_MINUTE) == null) {
            preferenceDao().put(PreferenceEntity(PREF_STUDY_END_MINUTE, (20 * 60).toString())) // 20:00
        }
        if (preferenceDao().get(PREF_TIMER_VOLUME) == null) {
            preferenceDao().put(PreferenceEntity(PREF_TIMER_VOLUME, "80"))
        }
        if (preferenceDao().get(PREF_TIMER_SOUND) == null) {
            preferenceDao().put(PreferenceEntity(PREF_TIMER_SOUND, "chime"))
        }
    }

    companion object {
        const val PREF_DAILY_GOAL_MINUTES = "daily_goal_minutes"
        const val PREF_STUDY_START_MINUTE = "study_start_minute"
        const val PREF_STUDY_END_MINUTE = "study_end_minute"
        const val PREF_TIMER_VOLUME = "timer_volume"
        const val PREF_TIMER_SOUND = "timer_sound"
        const val PREF_ACTIVE_TIMER_END_MS = "active_timer_end_ms"
        const val PREF_ACTIVE_TIMER_REMAINING_MS = "active_timer_remaining_ms"
        const val PREF_ACTIVE_TIMER_RUNNING = "active_timer_running"
        const val PREF_ACTIVE_TIMER_TOTAL_MIN = "active_timer_total_min"
        const val PREF_ACTIVE_TIMER_SUBJECT = "active_timer_subject"

        @Volatile
        private var INSTANCE: StudyFlowDatabase? = null

        fun getInstance(context: Context): StudyFlowDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    StudyFlowDatabase::class.java,
                    "study_flow_offline.db"
                )
                    .fallbackToDestructiveMigration()
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
