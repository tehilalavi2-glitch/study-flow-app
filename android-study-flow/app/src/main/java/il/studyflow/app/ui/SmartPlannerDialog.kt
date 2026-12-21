package il.studyflow.app.ui

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Context
import android.view.LayoutInflater
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.LifecycleCoroutineScope
import il.studyflow.app.data.CalendarEventEntity
import il.studyflow.app.data.PreferenceEntity
import il.studyflow.app.data.StudyFlowDatabase
import il.studyflow.app.databinding.DialogSmartPlannerBinding
import il.studyflow.app.databinding.ItemPlannedBlockBinding
import il.studyflow.app.util.EventRecurrenceHelper
import il.studyflow.app.util.HebrewCalendar
import il.studyflow.app.util.StudyPlannerEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * דיאלוג מתכנן למידה חכם מקומי:
 * מאפשר לשנות תאריך, חלון שעות, יעד והפסקה, לייצר לו״ז, לערוך כל סשן ידנית ולשמור ללוח השנה.
 */
object SmartPlannerDialog {

    fun show(
        context: Context,
        db: StudyFlowDatabase,
        scope: LifecycleCoroutineScope,
        initialDate: LocalDate = LocalDate.now()
    ) {
        val inflater = LayoutInflater.from(context)
        val b = DialogSmartPlannerBinding.inflate(inflater)
        val shortDateFmt = DateTimeFormatter.ofPattern("d.M.yyyy", Locale("he", "IL"))

        var targetDate = initialDate
        var startMinutes = 15 * 60
        var endMinutes = 20 * 60
        var plannedBlocks: MutableList<StudyPlannerEngine.PlannedBlock> = mutableListOf()

        fun refreshButtons() {
            val heb = HebrewCalendar.fromLocalDate(targetDate).formatHebrew(includeYear = false)
            b.btnPlanDate.text = "${targetDate.format(shortDateFmt)} · $heb"
            b.btnPlanStartTime.text = "מ-${EventRecurrenceHelper.formatMinutes(startMinutes)}"
            b.btnPlanEndTime.text = "עד ${EventRecurrenceHelper.formatMinutes(endMinutes)}"
        }

        fun renderBlocks() {
            b.containerPlanBlocks.removeAllViews()
            if (plannedBlocks.isEmpty()) return
            plannedBlocks.forEach { block ->
                val row = ItemPlannedBlockBinding.inflate(inflater, b.containerPlanBlocks, false)
                row.tvBlockTitle.text = block.title
                row.tvBlockTime.text = "${EventRecurrenceHelper.formatMinutes(block.startMinutes)}–${EventRecurrenceHelper.formatMinutes(block.endMinutes)}"
                row.tvBlockDesc.text = block.description
                row.cbBlockEnabled.isChecked = block.enabled
                row.cbBlockEnabled.setOnCheckedChangeListener { _, checked -> block.enabled = checked }

                // עריכה ידנית של שם או שעות לכל סשן מוצע
                row.blockInfoArea.setOnClickListener {
                    showBlockQuickEdit(context, block) { renderBlocks() }
                }
                b.containerPlanBlocks.addView(row.root)
            }
        }

        scope.launch {
            val prefGoal = withContext(Dispatchers.IO) { db.preferenceDao().get(StudyFlowDatabase.PREF_DAILY_GOAL_MINUTES) }
            val prefStart = withContext(Dispatchers.IO) { db.preferenceDao().get(StudyFlowDatabase.PREF_STUDY_START_MINUTE) }
            val prefEnd = withContext(Dispatchers.IO) { db.preferenceDao().get(StudyFlowDatabase.PREF_STUDY_END_MINUTE) }
            prefGoal?.let { b.etPlanGoal.setText(it) }
            prefStart?.toIntOrNull()?.let { startMinutes = it }
            prefEnd?.toIntOrNull()?.let { endMinutes = it }
            refreshButtons()
        }

        refreshButtons()

        b.btnPlanDate.setOnClickListener {
            DatePickerDialog(
                context,
                { _, y, m, d ->
                    targetDate = LocalDate.of(y, m + 1, d)
                    refreshButtons()
                },
                targetDate.year,
                targetDate.monthValue - 1,
                targetDate.dayOfMonth
            ).show()
        }

        b.btnPlanStartTime.setOnClickListener {
            TimePickerDialog(
                context,
                { _, h, m ->
                    startMinutes = h * 60 + m
                    refreshButtons()
                },
                startMinutes / 60,
                startMinutes % 60,
                true
            ).show()
        }

        b.btnPlanEndTime.setOnClickListener {
            TimePickerDialog(
                context,
                { _, h, m ->
                    endMinutes = h * 60 + m
                    refreshButtons()
                },
                endMinutes / 60,
                endMinutes % 60,
                true
            ).show()
        }

        b.btnGeneratePlan.setOnClickListener {
            val goal = (b.etPlanGoal.text?.toString()?.toIntOrNull() ?: 90).coerceIn(15, 480)
            val brk = (b.etPlanBreak.text?.toString()?.toIntOrNull() ?: 10).coerceIn(0, 30)
            if (endMinutes <= startMinutes + 29) {
                Toast.makeText(context, "יש לבחור חלון שעות של חצי שעה לפחות", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            scope.launch {
                val (exams, topics, tasks, events) = withContext(Dispatchers.IO) {
                    db.preferenceDao().put(PreferenceEntity(StudyFlowDatabase.PREF_DAILY_GOAL_MINUTES, goal.toString()))
                    db.preferenceDao().put(PreferenceEntity(StudyFlowDatabase.PREF_STUDY_START_MINUTE, startMinutes.toString()))
                    db.preferenceDao().put(PreferenceEntity(StudyFlowDatabase.PREF_STUDY_END_MINUTE, endMinutes.toString()))
                    Quad(
                        db.examDao().getAll(),
                        db.topicDao().getAll(),
                        db.taskDao().getAll(),
                        db.calendarEventDao().getAll()
                    )
                }

                plannedBlocks = StudyPlannerEngine.generatePlan(
                    targetDate = targetDate,
                    exams = exams,
                    topics = topics,
                    tasks = tasks,
                    existingEvents = events,
                    prefs = StudyPlannerEngine.PlannerPreferences(
                        studyStartMinutes = startMinutes,
                        studyEndMinutes = endMinutes,
                        dailyGoalMinutes = goal,
                        breakMinutes = brk
                    )
                ).toMutableList()

                if (plannedBlocks.isEmpty()) {
                    b.tvPlanStatus.text = "לא נמצאו נושאים פתוחים, משימות דחופות או זמן פנוי בחלון שנבחר."
                } else {
                    val totalMin = plannedBlocks.sumOf { it.endMinutes - it.startMinutes }
                    b.tvPlanStatus.text = "הוצעו ${plannedBlocks.size} סשנים (סה״כ $totalMin דק׳). לחץ על סשן כדי לערוך."
                }
                renderBlocks()
            }
        }

        val dialog = AlertDialog.Builder(context)
            .setTitle("מתכנן למידה חכם")
            .setView(b.root)
            .setNegativeButton("סגירה", null)
            .setPositiveButton("שמור ללוח השנה", null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val chosen = plannedBlocks.filter { it.enabled && it.endMinutes > it.startMinutes }
                if (chosen.isEmpty()) {
                    Toast.makeText(context, "צור הצעה ובחר לפחות סשן אחד לשמירה", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                scope.launch {
                    withContext(Dispatchers.IO) {
                        chosen.forEach { block ->
                            db.calendarEventDao().upsert(
                                CalendarEventEntity(
                                    title = block.title,
                                    dateEpochDay = targetDate.toEpochDay(),
                                    startMinutes = block.startMinutes,
                                    endMinutes = block.endMinutes,
                                    category = block.category.name,
                                    colorHex = block.colorHex,
                                    description = block.description
                                )
                            )
                        }
                    }
                    Toast.makeText(context, "נשמרו ${chosen.size} סשנים ללוח השנה!", Toast.LENGTH_SHORT).show()
                    dialog.dismiss()
                }
            }
        }
        dialog.show()
    }

    private fun showBlockQuickEdit(
        context: Context,
        block: StudyPlannerEngine.PlannedBlock,
        onUpdated: () -> Unit
    ) {
        val layout = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 8)
        }
        val etTitle = EditText(context).apply {
            setText(block.title)
            hint = "כותרת הסשן"
        }
        val btnTime = com.google.android.material.button.MaterialButton(context).apply {
            text = "שנה שעה: ${EventRecurrenceHelper.formatMinutes(block.startMinutes)}–${EventRecurrenceHelper.formatMinutes(block.endMinutes)}"
            setOnClickListener {
                val dur = (block.endMinutes - block.startMinutes).coerceAtLeast(15)
                TimePickerDialog(
                    context,
                    { _, h, m ->
                        val newStart = h * 60 + m
                        block.startMinutes = newStart
                        block.endMinutes = (newStart + dur).coerceAtMost(23 * 60 + 59)
                        text = "שנה שעה: ${EventRecurrenceHelper.formatMinutes(block.startMinutes)}–${EventRecurrenceHelper.formatMinutes(block.endMinutes)}"
                    },
                    block.startMinutes / 60,
                    block.startMinutes % 60,
                    true
                ).show()
            }
        }
        layout.addView(etTitle)
        layout.addView(btnTime)

        AlertDialog.Builder(context)
            .setTitle("עריכת סשן מוצע")
            .setView(layout)
            .setNegativeButton("ביטול", null)
            .setPositiveButton("עדכון") { _, _ ->
                val newTitle = etTitle.text.toString().trim()
                if (newTitle.isNotEmpty()) block.title = newTitle
                onUpdated()
            }
            .show()
    }

    private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)
}
