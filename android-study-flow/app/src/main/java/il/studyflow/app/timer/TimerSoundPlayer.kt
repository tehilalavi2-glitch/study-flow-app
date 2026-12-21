package il.studyflow.app.timer

import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * מנגן צלילי סיום אופליין ללא קבצי MP3 חיצוניים או רשת, באמצעות ToneGenerator המובנה באנדרואיד.
 */
object TimerSoundPlayer {

    val soundOptions: List<Pair<String, String>> = listOf(
        "chime" to "פעמון רך",
        "triple" to "צליל משולש",
        "gentle" to "רענון עדין",
        "vibrate" to "רטט בלבד"
    )

    fun play(context: Context, soundKey: String, volumePercent: Int) {
        val vol = volumePercent.coerceIn(0, 100)
        vibrateOnce(context)
        if (soundKey == "vibrate" || vol == 0) return

        CoroutineScope(Dispatchers.Default).launch {
            runCatching {
                val toneGen = ToneGenerator(AudioManager.STREAM_ALARM, vol)
                try {
                    when (soundKey) {
                        "triple" -> {
                            repeat(3) {
                                toneGen.startTone(ToneGenerator.TONE_PROP_BEEP2, 220)
                                delay(320)
                            }
                        }
                        "gentle" -> {
                            toneGen.startTone(ToneGenerator.TONE_SUP_PIP, 350)
                            delay(420)
                            toneGen.startTone(ToneGenerator.TONE_PROP_ACK, 300)
                            delay(350)
                        }
                        else -> { // chime
                            toneGen.startTone(ToneGenerator.TONE_PROP_ACK, 400)
                            delay(500)
                            toneGen.startTone(ToneGenerator.TONE_PROP_ACK, 400)
                            delay(450)
                        }
                    }
                } finally {
                    toneGen.release()
                }
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun vibrateOnce(context: Context) {
        runCatching {
            val vibrator = context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator ?: return
            if (!vibrator.hasVibrator()) return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator.vibrate(VibrationEffect.createOneShot(450, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                vibrator.vibrate(450)
            }
        }
    }
}
