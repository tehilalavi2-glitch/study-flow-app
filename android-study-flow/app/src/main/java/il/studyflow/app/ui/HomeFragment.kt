package il.studyflow.app.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import il.studyflow.app.StudyFlowApp
import il.studyflow.app.data.StudyFlowDatabase
import il.studyflow.app.databinding.FragmentHomeBinding
import il.studyflow.app.util.EventRecurrenceHelper
import il.studyflow.app.util.HebrewCalendar
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * מסך הבית הראשי (שלב 2).
 * מחובר 100% אופליין לממיר התאריך העברי ולמסד הנתונים Room.
 */
class HomeFragment : Fragment() {

    private var _binding: FragmentHomeBinding? = null
    private val binding get() = _binding!!

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentHomeBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val today = LocalDate.now()
        val hebrewLocale = Locale("he", "IL")
        val formatter = DateTimeFormatter.ofPattern("EEEE, d בMMMM yyyy", hebrewLocale)
        binding.tvGregorianDate.text = today.format(formatter)

        val hebrewDate = HebrewCalendar.fromLocalDate(today)
        binding.tvHebrewDate.text = hebrewDate.formatHebrew(includeYear = true)

        binding.btnQuickTimer.setOnClickListener {
            (activity as? MainActivity)?.navigateToTimer()
        }

        binding.btnOpenPlanner.setOnClickListener {
            val db = (requireActivity().application as StudyFlowApp).database
            SmartPlannerDialog.show(
                context = requireContext(),
                db = db,
                scope = viewLifecycleOwner.lifecycleScope,
                initialDate = today
            )
        }

        observeDashboardData(today)
    }

    private fun observeDashboardData(today: LocalDate) {
        val db = (requireActivity().application as StudyFlowApp).database
        val zone = ZoneId.systemDefault()
        val dayStartMs = today.atStartOfDay(zone).toInstant().toEpochMilli()
        val dayEndMs = today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val todayEpoch = today.toEpochDay()

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    combine(
                        db.studySessionDao().observeRange(dayStartMs, dayEndMs),
                        db.taskDao().observeForDay(todayEpoch),
                        db.preferenceDao().observe(StudyFlowDatabase.PREF_DAILY_GOAL_MINUTES)
                    ) { sessions, todayTasks, goalStr ->
                        val minutes = sessions.sumOf { it.durationMinutes }
                        val goal = (goalStr?.toIntOrNull() ?: 90).coerceAtLeast(15)
                        val done = todayTasks.count { it.isCompleted }
                        Triple(minutes, goal, done to todayTasks.size)
                    }.collect { (minutes, goal, taskCounts) ->
                        val percent = ((minutes * 100f) / goal).toInt().coerceIn(0, 100)
                        binding.progressDaily.progress = percent
                        binding.tvDailyProgressDetail.text =
                            "$minutes מתוך $goal דקות למידה היום · ${taskCounts.first}/${taskCounts.second} משימות הושלמו"
                    }
                }

                launch {
                    db.examDao().observeUpcoming(todayEpoch).collect { exams ->
                        if (exams.isEmpty()) {
                            binding.tvUpcomingExamsBody.text = "אין מבחנים קרובים כרגע."
                        } else {
                            binding.tvUpcomingExamsBody.text = exams.take(3).joinToString("\n") { exam ->
                                val daysLeft = (exam.examDateEpochDay - todayEpoch).coerceAtLeast(0)
                                val whenText = when (daysLeft) {
                                    0L -> "היום"
                                    1L -> "מחר"
                                    else -> "בעוד $daysLeft ימים"
                                }
                                "• ${exam.subject}: ${exam.title} ($whenText)"
                            }
                        }
                    }
                }

                launch {
                    db.calendarEventDao().observeAll().collect { events ->
                        val todayEvents = EventRecurrenceHelper.eventsForDate(events, today)
                        if (todayEvents.isEmpty()) {
                            binding.tvTodayScheduleBody.text = "אין עדיין שיעורים, חוגים או סשנים להיום."
                        } else {
                            binding.tvTodayScheduleBody.text = todayEvents.take(4).joinToString("\n") { ev ->
                                val start = EventRecurrenceHelper.formatMinutes(ev.startMinutes)
                                val end = EventRecurrenceHelper.formatMinutes(ev.endMinutes)
                                "• $start–$end · ${ev.title}"
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
