package il.studyflow.app.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface CalendarEventDao {
    @Query("SELECT * FROM calendar_events ORDER BY dateEpochDay ASC, startMinutes ASC")
    fun observeAll(): Flow<List<CalendarEventEntity>>

    @Query("SELECT * FROM calendar_events ORDER BY dateEpochDay ASC, startMinutes ASC")
    suspend fun getAll(): List<CalendarEventEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(event: CalendarEventEntity): Long

    @Delete
    suspend fun delete(event: CalendarEventEntity)

    @Query("DELETE FROM calendar_events")
    suspend fun clearAll()
}

@Dao
interface ExamDao {
    @Query("SELECT * FROM exams ORDER BY isCompleted ASC, examDateEpochDay ASC")
    fun observeAll(): Flow<List<ExamEntity>>

    @Query("SELECT * FROM exams ORDER BY examDateEpochDay ASC")
    suspend fun getAll(): List<ExamEntity>

    @Query("SELECT * FROM exams WHERE isCompleted = 0 AND examDateEpochDay >= :fromEpochDay ORDER BY examDateEpochDay ASC")
    fun observeUpcoming(fromEpochDay: Long): Flow<List<ExamEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(exam: ExamEntity): Long

    @Update
    suspend fun update(exam: ExamEntity)

    @Delete
    suspend fun delete(exam: ExamEntity)

    @Query("DELETE FROM exams")
    suspend fun clearAll()
}

@Dao
interface TopicDao {
    @Query("SELECT * FROM topics WHERE examId = :examId ORDER BY id ASC")
    fun observeByExam(examId: Long): Flow<List<TopicEntity>>

    @Query("SELECT * FROM topics ORDER BY id ASC")
    fun observeAll(): Flow<List<TopicEntity>>

    @Query("SELECT * FROM topics ORDER BY id ASC")
    suspend fun getAll(): List<TopicEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(topic: TopicEntity): Long

    @Update
    suspend fun update(topic: TopicEntity)

    @Delete
    suspend fun delete(topic: TopicEntity)

    @Query("DELETE FROM topics")
    suspend fun clearAll()
}

@Dao
interface TaskDao {
    @Query("SELECT * FROM tasks ORDER BY isCompleted ASC, COALESCE(dueDateEpochDay, 9999999) ASC, id DESC")
    fun observeAll(): Flow<List<TaskEntity>>

    @Query("SELECT * FROM tasks ORDER BY id ASC")
    suspend fun getAll(): List<TaskEntity>

    @Query("SELECT * FROM tasks WHERE dueDateEpochDay = :epochDay ORDER BY isCompleted ASC, id DESC")
    fun observeForDay(epochDay: Long): Flow<List<TaskEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(task: TaskEntity): Long

    @Update
    suspend fun update(task: TaskEntity)

    @Delete
    suspend fun delete(task: TaskEntity)

    @Query("DELETE FROM tasks")
    suspend fun clearAll()
}

@Dao
interface StudySessionDao {
    @Query("SELECT * FROM study_sessions ORDER BY startTimeMillis DESC")
    fun observeAll(): Flow<List<StudySessionEntity>>

    @Query("SELECT * FROM study_sessions ORDER BY startTimeMillis ASC")
    suspend fun getAll(): List<StudySessionEntity>

    @Query("SELECT * FROM study_sessions WHERE startTimeMillis >= :fromMillis AND startTimeMillis < :toMillis ORDER BY startTimeMillis DESC")
    fun observeRange(fromMillis: Long, toMillis: Long): Flow<List<StudySessionEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(session: StudySessionEntity): Long

    @Delete
    suspend fun delete(session: StudySessionEntity)

    @Query("DELETE FROM study_sessions")
    suspend fun clearAll()
}

@Dao
interface PreferenceDao {
    @Query("SELECT value FROM preferences WHERE `key` = :key LIMIT 1")
    suspend fun get(key: String): String?

    @Query("SELECT value FROM preferences WHERE `key` = :key LIMIT 1")
    fun observe(key: String): Flow<String?>

    @Query("SELECT * FROM preferences")
    suspend fun getAll(): List<PreferenceEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(pref: PreferenceEntity)

    @Query("DELETE FROM preferences WHERE `key` = :key")
    suspend fun remove(key: String)

    @Query("DELETE FROM preferences")
    suspend fun clearAll()
}

@Dao
interface KnowledgeDao {
    @Query("SELECT COUNT(*) FROM knowledge_entries")
    suspend fun count(): Int

    @Query(
        "SELECT * FROM knowledge_entries " +
            "WHERE title LIKE '%' || :query || '%' " +
            "OR keywords LIKE '%' || :query || '%' " +
            "OR body LIKE '%' || :query || '%' " +
            "OR category LIKE '%' || :query || '%' " +
            "ORDER BY id ASC"
    )
    suspend fun search(query: String): List<KnowledgeEntryEntity>

    @Query("SELECT * FROM knowledge_entries ORDER BY category ASC, id ASC")
    fun observeAll(): Flow<List<KnowledgeEntryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(entries: List<KnowledgeEntryEntity>)
}
