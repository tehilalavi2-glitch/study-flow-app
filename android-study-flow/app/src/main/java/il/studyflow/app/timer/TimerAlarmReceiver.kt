package il.studyflow.app.timer

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat

/**
 * מופעל על ידי AlarmManager בסיום הספירה (גם אם המסך כבוי או האפליקציה ברקע).
 */
class TimerAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val serviceIntent = Intent(context, StudyTimerService::class.java).apply {
            action = StudyTimerService.ACTION_COMPLETE
        }
        ContextCompat.startForegroundService(context, serviceIntent)
    }
}
