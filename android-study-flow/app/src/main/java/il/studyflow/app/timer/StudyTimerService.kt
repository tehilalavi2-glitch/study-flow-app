package il.studyflow.app.timer

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import il.studyflow.app.R
import il.studyflow.app.StudyFlowApp
import il.studyflow.app.data.PreferenceEntity
import il.studyflow.app.data.StudyFlowDatabase
import il.studyflow.app.data.StudySessionEntity
import il.studyflow.app.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * שירות רקע (Foreground Service) לטיימר למידה אמין ב-Android 9 (API 28+).
 * כל חישוב הזמן הנותר מבוסס על חותמת זמן אמיתית (System.currentTimeMillis) השמורה ב-Room,
 * ולכן הטיימר מדויק גם במעבר בין מסכים, מזעור או הפעלה מחדש של המכשיר.
 */
class StudyTimerService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var tickJob: Job? = null
    private lateinit var db: StudyFlowDatabase

    override fun onCreate() {
        super.onCreate()
        db = StudyFlowDatabase.getInstance(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                val minutes = intent.getIntExtra(EXTRA_MINUTES, 25).coerceIn(1, 600)
                val subject = intent.getStringExtra(EXTRA_SUBJECT).orEmpty().trim()
                startTimer(minutes * 60_000L, minutes, subject, isFreshStart = true)
            }
            ACTION_PAUSE -> pauseTimer()
            ACTION_RESUME -> resumeTimer()
            ACTION_STOP -> stopTimer()
            ACTION_COMPLETE -> completeTimer()
            ACTION_RESTORE -> restoreRunningTimer()
        }
        return START_STICKY
    }

    private fun startTimer(durationMs: Long, totalMinutes: Int, subject: String, isFreshStart: Boolean) {
        val now = System.currentTimeMillis()
        val endMs = now + durationMs

        startForeground(NOTIF_ID_RUNNING, buildRunningNotification(durationMs, subject, isRunning = true))

        scope.launch {
            db.preferenceDao().put(PreferenceEntity(StudyFlowDatabase.PREF_ACTIVE_TIMER_RUNNING, "true"))
            db.preferenceDao().put(PreferenceEntity(StudyFlowDatabase.PREF_ACTIVE_TIMER_END_MS, endMs.toString()))
            db.preferenceDao().put(PreferenceEntity(StudyFlowDatabase.PREF_ACTIVE_TIMER_REMAINING_MS, durationMs.toString()))
            if (isFreshStart) {
                db.preferenceDao().put(PreferenceEntity(StudyFlowDatabase.PREF_ACTIVE_TIMER_TOTAL_MIN, totalMinutes.toString()))
                db.preferenceDao().put(PreferenceEntity(StudyFlowDatabase.PREF_ACTIVE_TIMER_SUBJECT, subject))
            }
            scheduleExactAlarm(endMs)
            startTickLoop(endMs, subject)
        }
    }

    private fun restoreRunningTimer() {
        startForeground(NOTIF_ID_RUNNING, buildRunningNotification(0L, "", isRunning = true))
        scope.launch {
            val endMs = db.preferenceDao().get(StudyFlowDatabase.PREF_ACTIVE_TIMER_END_MS)?.toLongOrNull() ?: 0L
            val subject = db.preferenceDao().get(StudyFlowDatabase.PREF_ACTIVE_TIMER_SUBJECT).orEmpty()
            val remaining = endMs - System.currentTimeMillis()
            if (remaining <= 0L) {
                completeTimer()
            } else {
                scheduleExactAlarm(endMs)
                startTickLoop(endMs, subject)
            }
        }
    }

    private fun pauseTimer() {
        tickJob?.cancel()
        cancelAlarm()
        scope.launch {
            val endMs = db.preferenceDao().get(StudyFlowDatabase.PREF_ACTIVE_TIMER_END_MS)?.toLongOrNull() ?: 0L
            val subject = db.preferenceDao().get(StudyFlowDatabase.PREF_ACTIVE_TIMER_SUBJECT).orEmpty()
            val remaining = (endMs - System.currentTimeMillis()).coerceAtLeast(1000L)
            db.preferenceDao().put(PreferenceEntity(StudyFlowDatabase.PREF_ACTIVE_TIMER_RUNNING, "false"))
            db.preferenceDao().put(PreferenceEntity(StudyFlowDatabase.PREF_ACTIVE_TIMER_END_MS, "0"))
            db.preferenceDao().put(PreferenceEntity(StudyFlowDatabase.PREF_ACTIVE_TIMER_REMAINING_MS, remaining.toString()))

            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            nm?.notify(NOTIF_ID_RUNNING, buildRunningNotification(remaining, subject, isRunning = false))
            stopForegroundCompat(removeNotification = false)
            stopSelf()
        }
    }

    private fun resumeTimer() {
        scope.launch {
            val remaining = db.preferenceDao().get(StudyFlowDatabase.PREF_ACTIVE_TIMER_REMAINING_MS)?.toLongOrNull() ?: 0L
            val totalMin = db.preferenceDao().get(StudyFlowDatabase.PREF_ACTIVE_TIMER_TOTAL_MIN)?.toIntOrNull() ?: 25
            val subject = db.preferenceDao().get(StudyFlowDatabase.PREF_ACTIVE_TIMER_SUBJECT).orEmpty()
            if (remaining > 1000L) {
                startTimer(remaining, totalMin, subject, isFreshStart = false)
            } else {
                completeTimer()
            }
        }
    }

    private fun stopTimer() {
        tickJob?.cancel()
        cancelAlarm()
        scope.launch {
            clearTimerState()
            stopForegroundCompat(removeNotification = true)
            stopSelf()
        }
    }

    private fun completeTimer() {
        tickJob?.cancel()
        cancelAlarm()
        startForeground(NOTIF_ID_RUNNING, buildRunningNotification(0L, "", isRunning = false))

        scope.launch {
            val running = db.preferenceDao().get(StudyFlowDatabase.PREF_ACTIVE_TIMER_RUNNING) == "true"
            val totalMin = db.preferenceDao().get(StudyFlowDatabase.PREF_ACTIVE_TIMER_TOTAL_MIN)?.toIntOrNull() ?: 0
            val subject = db.preferenceDao().get(StudyFlowDatabase.PREF_ACTIVE_TIMER_SUBJECT).orEmpty()
            val sound = db.preferenceDao().get(StudyFlowDatabase.PREF_TIMER_SOUND) ?: "chime"
            val volume = db.preferenceDao().get(StudyFlowDatabase.PREF_TIMER_VOLUME)?.toIntOrNull() ?: 80

            if (running && totalMin > 0) {
                val now = System.currentTimeMillis()
                db.studySessionDao().insert(
                    StudySessionEntity(
                        subject = subject.ifBlank { "למידה כללית" },
                        startTimeMillis = now - totalMin * 60_000L,
                        durationMinutes = totalMin,
                        completed = true,
                        notes = "הושלם בטיימר"
                    )
                )
                TimerSoundPlayer.play(applicationContext, sound, volume)
                postCompletionNotification(totalMin, subject)
            }

            clearTimerState()
            stopForegroundCompat(removeNotification = true)
            stopSelf()
        }
    }

    private fun stopForegroundCompat(removeNotification: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(if (removeNotification) STOP_FOREGROUND_REMOVE else STOP_FOREGROUND_DETACH)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(removeNotification)
        }
    }

    private fun startTickLoop(endMs: Long, subject: String) {
        tickJob?.cancel()
        tickJob = scope.launch {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            while (isActive) {
                val remaining = endMs - System.currentTimeMillis()
                if (remaining <= 0L) {
                    completeTimer()
                    break
                }
                nm?.notify(NOTIF_ID_RUNNING, buildRunningNotification(remaining, subject, isRunning = true))
                delay(1000L)
            }
        }
    }

    private suspend fun clearTimerState() {
        db.preferenceDao().put(PreferenceEntity(StudyFlowDatabase.PREF_ACTIVE_TIMER_RUNNING, "false"))
        db.preferenceDao().put(PreferenceEntity(StudyFlowDatabase.PREF_ACTIVE_TIMER_END_MS, "0"))
        db.preferenceDao().put(PreferenceEntity(StudyFlowDatabase.PREF_ACTIVE_TIMER_REMAINING_MS, "0"))
    }

    private fun scheduleExactAlarm(triggerAtMs: Long) {
        val am = getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val pi = alarmPendingIntent()
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !am.canScheduleExactAlarms()) {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, pi)
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, pi)
            } else {
                am.setExact(AlarmManager.RTC_WAKEUP, triggerAtMs, pi)
            }
        }
    }

    private fun cancelAlarm() {
        val am = getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        am.cancel(alarmPendingIntent())
    }

    private fun pendingIntentFlags(): Int {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }
    }

    private fun alarmPendingIntent(): PendingIntent {
        val intent = Intent(this, TimerAlarmReceiver::class.java)
        return PendingIntent.getBroadcast(
            this,
            REQ_ALARM,
            intent,
            pendingIntentFlags()
        )
    }

    private fun buildRunningNotification(remainingMs: Long, subject: String, isRunning: Boolean): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val contentPi = PendingIntent.getActivity(
            this,
            REQ_OPEN,
            openIntent,
            pendingIntentFlags()
        )

        val toggleIntent = Intent(this, StudyTimerService::class.java).apply {
            action = if (isRunning) ACTION_PAUSE else ACTION_RESUME
        }
        val togglePi = PendingIntent.getService(
            this,
            REQ_TOGGLE,
            toggleIntent,
            pendingIntentFlags()
        )

        val stopIntent = Intent(this, StudyTimerService::class.java).apply { action = ACTION_STOP }
        val stopPi = PendingIntent.getService(
            this,
            REQ_STOP,
            stopIntent,
            pendingIntentFlags()
        )

        val title = if (subject.isNotBlank()) "למידה: $subject" else "טיימר למידה"
        val statusText = if (isRunning) formatMs(remainingMs) else "מושהה · ${formatMs(remainingMs)}"

        return NotificationCompat.Builder(this, StudyFlowApp.CHANNEL_TIMER)
            .setSmallIcon(R.drawable.ic_timer)
            .setContentTitle(title)
            .setContentText(statusText)
            .setContentIntent(contentPi)
            .setOngoing(isRunning)
            .setOnlyAlertOnce(true)
            .addAction(0, if (isRunning) "השהה" else "המשך", togglePi)
            .addAction(0, "עצור", stopPi)
            .build()
    }

    private fun postCompletionNotification(minutes: Int, subject: String) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val label = if (subject.isNotBlank()) " ($subject)" else ""
        val notif = NotificationCompat.Builder(this, StudyFlowApp.CHANNEL_TIMER_DONE)
            .setSmallIcon(R.drawable.ic_timer)
            .setContentTitle("כל הכבוד! זמן הלמידה הסתיים")
            .setContentText("נשמרו $minutes דקות למידה$label להיסטוריה.")
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()
        nm.notify(NOTIF_ID_DONE, notif)
    }

    override fun onDestroy() {
        tickJob?.cancel()
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_START = "il.studyflow.app.timer.START"
        const val ACTION_PAUSE = "il.studyflow.app.timer.PAUSE"
        const val ACTION_RESUME = "il.studyflow.app.timer.RESUME"
        const val ACTION_STOP = "il.studyflow.app.timer.STOP"
        const val ACTION_COMPLETE = "il.studyflow.app.timer.COMPLETE"
        const val ACTION_RESTORE = "il.studyflow.app.timer.RESTORE"

        const val EXTRA_MINUTES = "extra_minutes"
        const val EXTRA_SUBJECT = "extra_subject"

        private const val NOTIF_ID_RUNNING = 1001
        private const val NOTIF_ID_DONE = 1002
        private const val REQ_ALARM = 2001
        private const val REQ_OPEN = 2002
        private const val REQ_TOGGLE = 2003
        private const val REQ_STOP = 2004

        fun formatMs(ms: Long): String {
            val totalSeconds = (ms.coerceAtLeast(0L) + 999L) / 1000L
            val h = totalSeconds / 3600
            val m = (totalSeconds % 3600) / 60
            val s = totalSeconds % 60
            return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
        }
    }
}
