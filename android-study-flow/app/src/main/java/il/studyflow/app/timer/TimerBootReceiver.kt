package il.studyflow.app.timer

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import il.studyflow.app.data.StudyFlowDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * משחזר טיימר פעיל לאחר הפעלה מחדש של הנגן.
 */
class TimerBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return

        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val db = StudyFlowDatabase.getInstance(context)
                val running = db.preferenceDao().get(StudyFlowDatabase.PREF_ACTIVE_TIMER_RUNNING) == "true"
                val endMs = db.preferenceDao().get(StudyFlowDatabase.PREF_ACTIVE_TIMER_END_MS)?.toLongOrNull() ?: 0L
                if (running && endMs > 0L) {
                    val now = System.currentTimeMillis()
                    val svcIntent = Intent(context, StudyTimerService::class.java).apply {
                        action = if (now >= endMs) {
                            StudyTimerService.ACTION_COMPLETE
                        } else {
                            StudyTimerService.ACTION_RESTORE
                        }
                    }
                    ContextCompat.startForegroundService(context, svcIntent)
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
