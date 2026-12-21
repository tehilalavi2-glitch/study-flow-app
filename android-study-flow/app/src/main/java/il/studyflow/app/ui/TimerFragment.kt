package il.studyflow.app.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.SeekBar
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import il.studyflow.app.StudyFlowApp
import il.studyflow.app.data.PreferenceEntity
import il.studyflow.app.data.StudyFlowDatabase
import il.studyflow.app.databinding.FragmentTimerBinding
import il.studyflow.app.databinding.ItemStudySessionBinding
import il.studyflow.app.timer.StudyTimerService
import il.studyflow.app.timer.TimerSoundPlayer
import il.studyflow.app.util.HebrewCalendar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * מסך טיימר למידה מדויק ואופליין — מסונכרן מול חותמות זמן ב-Room והשירות StudyTimerService.
 */
class TimerFragment : Fragment() {

    private var _binding: FragmentTimerBinding? = null
    private val binding get() = _binding!!

    private val dateTimeFmt = DateTimeFormatter.ofPattern("d.M.yyyy · HH:mm", Locale("he", "IL"))
    private var selectedSoundKey = "chime"
    private var selectedVolume = 80

    private val notifPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* גם ללא אישור על API 33+, הטיימר והשמירה ממשיכים לעבוד כרגיל */ }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentTimerBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        requestNotificationPermissionIfNeeded()

        val db = (requireActivity().application as StudyFlowApp).database

        setupPresets()
        setupSoundControls(db)
        setupActionButtons(db)
        observeHistory(db)
        startUiSyncLoop(db)
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                requireContext(),
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    private fun setupPresets() {
        binding.btnPreset15.setOnClickListener { binding.etTimerMinutes.setText("15") }
        binding.btnPreset25.setOnClickListener { binding.etTimerMinutes.setText("25") }
        binding.btnPreset45.setOnClickListener { binding.etTimerMinutes.setText("45") }
        binding.btnPreset60.setOnClickListener { binding.etTimerMinutes.setText("60") }
    }

    private fun setupSoundControls(db: StudyFlowDatabase) {
        val options = TimerSoundPlayer.soundOptions
        binding.spinnerTimerSound.adapter = ArrayAdapter(
            requireContext(),
            android.R.layout.simple_spinner_dropdown_item,
            options.map { it.second }
        )

        viewLifecycleOwner.lifecycleScope.launch {
            val savedSound = withContext(Dispatchers.IO) { db.preferenceDao().get(StudyFlowDatabase.PREF_TIMER_SOUND) } ?: "chime"
            val savedVol = withContext(Dispatchers.IO) { db.preferenceDao().get(StudyFlowDatabase.PREF_TIMER_VOLUME)?.toIntOrNull() } ?: 80
            selectedSoundKey = savedSound
            selectedVolume = savedVol.coerceIn(0, 100)

            val idx = options.indexOfFirst { it.first == selectedSoundKey }.coerceAtLeast(0)
            binding.spinnerTimerSound.setSelection(idx)
            binding.seekVolume.progress = selectedVolume
            binding.tvVolumeLabel.text = "עוצמה: $selectedVolume%"
        }

        binding.spinnerTimerSound.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                val chosen = options[position].first
                selectedSoundKey = chosen
                viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) {
                    db.preferenceDao().put(PreferenceEntity(StudyFlowDatabase.PREF_TIMER_SOUND, chosen))
                }
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

        binding.seekVolume.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                selectedVolume = progress
                binding.tvVolumeLabel.text = "עוצמה: $progress%"
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {
                val v = selectedVolume
                viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) {
                    db.preferenceDao().put(PreferenceEntity(StudyFlowDatabase.PREF_TIMER_VOLUME, v.toString()))
                }
            }
        })

        binding.btnPreviewSound.setOnClickListener {
            TimerSoundPlayer.play(requireContext(), selectedSoundKey, selectedVolume)
        }
    }

    private fun setupActionButtons(db: StudyFlowDatabase) {
        binding.btnTimerPrimary.setOnClickListener {
            viewLifecycleOwner.lifecycleScope.launch {
                val running = withContext(Dispatchers.IO) {
                    db.preferenceDao().get(StudyFlowDatabase.PREF_ACTIVE_TIMER_RUNNING) == "true"
                }
                val pausedRemaining = withContext(Dispatchers.IO) {
                    db.preferenceDao().get(StudyFlowDatabase.PREF_ACTIVE_TIMER_REMAINING_MS)?.toLongOrNull() ?: 0L
                }

                when {
                    running -> sendServiceAction(StudyTimerService.ACTION_PAUSE)
                    pausedRemaining > 1000L -> sendServiceAction(StudyTimerService.ACTION_RESUME)
                    else -> {
                        val minutes = binding.etTimerMinutes.text?.toString()?.toIntOrNull() ?: 0
                        if (minutes <= 0 || minutes > 600) {
                            Toast.makeText(requireContext(), "הזן מספר דקות בין 1 ל-600", Toast.LENGTH_SHORT).show()
                            return@launch
                        }
                        val subject = binding.etTimerSubject.text?.toString()?.trim().orEmpty()
                        val intent = Intent(requireContext(), StudyTimerService::class.java).apply {
                            action = StudyTimerService.ACTION_START
                            putExtra(StudyTimerService.EXTRA_MINUTES, minutes)
                            putExtra(StudyTimerService.EXTRA_SUBJECT, subject)
                        }
                        ContextCompat.startForegroundService(requireContext(), intent)
                    }
                }
            }
        }

        binding.btnTimerStop.setOnClickListener {
            AlertDialog.Builder(requireContext())
                .setTitle("עצירת הטיימר")
                .setMessage("לעצור ולאפס את הספירה הנוכחית?")
                .setNegativeButton("המשך", null)
                .setPositiveButton("עצור") { _, _ -> sendServiceAction(StudyTimerService.ACTION_STOP) }
                .show()
        }
    }

    private fun sendServiceAction(action: String) {
        val intent = Intent(requireContext(), StudyTimerService::class.java).apply {
            this.action = action
        }
        ContextCompat.startForegroundService(requireContext(), intent)
    }

    private fun startUiSyncLoop(db: StudyFlowDatabase) {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (isActive) {
                    val state = withContext(Dispatchers.IO) {
                        val running = db.preferenceDao().get(StudyFlowDatabase.PREF_ACTIVE_TIMER_RUNNING) == "true"
                        val endMs = db.preferenceDao().get(StudyFlowDatabase.PREF_ACTIVE_TIMER_END_MS)?.toLongOrNull() ?: 0L
                        val remainingMs = db.preferenceDao().get(StudyFlowDatabase.PREF_ACTIVE_TIMER_REMAINING_MS)?.toLongOrNull() ?: 0L
                        val totalMin = db.preferenceDao().get(StudyFlowDatabase.PREF_ACTIVE_TIMER_TOTAL_MIN)?.toIntOrNull() ?: 25
                        val subject = db.preferenceDao().get(StudyFlowDatabase.PREF_ACTIVE_TIMER_SUBJECT).orEmpty()
                        TimerUiState(running, endMs, remainingMs, totalMin, subject)
                    }
                    renderTimerState(state)
                    delay(250L)
                }
            }
        }
    }

    private fun renderTimerState(state: TimerUiState) {
        val b = _binding ?: return
        val totalMs = (state.totalMin.coerceAtLeast(1) * 60_000L).toFloat()

        when {
            state.running -> {
                val leftMs = (state.endMs - System.currentTimeMillis()).coerceAtLeast(0L)
                b.tvTimerDisplay.text = StudyTimerService.formatMs(leftMs)
                b.tvTimerState.text = if (state.subject.isNotBlank()) "רץ · ${state.subject}" else "סופר ברקע במדויק"
                b.progressTimerRing.progress = ((leftMs / totalMs) * 1000f).toInt().coerceIn(0, 1000)
                b.btnTimerPrimary.text = "השהה"
                b.btnTimerStop.visibility = View.VISIBLE
                b.containerSetupInputs.visibility = View.GONE
            }
            state.pausedRemainingMs > 1000L -> {
                b.tvTimerDisplay.text = StudyTimerService.formatMs(state.pausedRemainingMs)
                b.tvTimerState.text = "מושהה"
                b.progressTimerRing.progress = ((state.pausedRemainingMs / totalMs) * 1000f).toInt().coerceIn(0, 1000)
                b.btnTimerPrimary.text = "המשך"
                b.btnTimerStop.visibility = View.VISIBLE
                b.containerSetupInputs.visibility = View.GONE
            }
            else -> {
                val typedMin = b.etTimerMinutes.text?.toString()?.toIntOrNull()?.coerceIn(1, 600) ?: 25
                b.tvTimerDisplay.text = StudyTimerService.formatMs(typedMin * 60_000L)
                b.tvTimerState.text = "מוכן להתחלה"
                b.progressTimerRing.progress = 1000
                b.btnTimerPrimary.text = "התחל"
                b.btnTimerStop.visibility = View.GONE
                b.containerSetupInputs.visibility = View.VISIBLE
            }
        }
    }

    private fun observeHistory(db: StudyFlowDatabase) {
        val zone = ZoneId.systemDefault()
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                db.studySessionDao().observeAll().collect { sessions ->
                    val b = _binding ?: return@collect
                    b.containerSessionHistory.removeAllViews()
                    b.tvHistoryEmpty.visibility = if (sessions.isEmpty()) View.VISIBLE else View.GONE

                    val inflater = LayoutInflater.from(requireContext())
                    sessions.take(25).forEach { session ->
                        val card = ItemStudySessionBinding.inflate(inflater, b.containerSessionHistory, false)
                        val zdt = Instant.ofEpochMilli(session.startTimeMillis).atZone(zone)
                        val heb = HebrewCalendar.fromLocalDate(zdt.toLocalDate()).formatHebrew(includeYear = false)
                        card.tvSessionSubject.text = session.subject.ifBlank { "למידה כללית" }
                        card.tvSessionDate.text = "${zdt.format(dateTimeFmt)} · $heb"
                        card.tvSessionDuration.text = "${session.durationMinutes} דק׳"

                        card.root.setOnLongClickListener {
                            AlertDialog.Builder(requireContext())
                                .setTitle("מחיקת סשן")
                                .setMessage("למחוק את הסשן מההיסטוריה?")
                                .setNegativeButton("ביטול", null)
                                .setPositiveButton("מחק") { _, _ ->
                                    viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) {
                                        db.studySessionDao().delete(session)
                                    }
                                }
                                .show()
                            true
                        }
                        b.containerSessionHistory.addView(card.root)
                    }
                }
            }
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    private data class TimerUiState(
        val running: Boolean,
        val endMs: Long,
        val pausedRemainingMs: Long,
        val totalMin: Int,
        val subject: String
    )
}
