package il.studyflow.app

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import il.studyflow.app.data.StudyFlowDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * מחלקת האפליקציה הראשית.
 * מאתחלת את ערוצי ההתראות המקומיים (ב-Android 8+) ומסד הנתונים Room (אופליין מלא, Android 6.0+).
 */
class StudyFlowApp : Application() {

    val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val database: StudyFlowDatabase by lazy {
        StudyFlowDatabase.getInstance(this)
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannels()
        applicationScope.launch {
            database.ensureSeeded()
        }
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(android.content.Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val timerChannel = NotificationChannel(
            CHANNEL_TIMER,
            getString(R.string.notif_channel_timer_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.notif_channel_timer_desc)
            setShowBadge(false)
        }
        val doneChannel = NotificationChannel(
            CHANNEL_TIMER_DONE,
            "סיום טיימר למידה",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "התראה כאשר סשן למידה מסתיים"
            enableVibration(true)
        }
        manager.createNotificationChannel(timerChannel)
        manager.createNotificationChannel(doneChannel)
    }

    companion object {
        const val CHANNEL_TIMER = "study_flow_timer_channel"
        const val CHANNEL_TIMER_DONE = "study_flow_timer_done_channel"
    }
}
