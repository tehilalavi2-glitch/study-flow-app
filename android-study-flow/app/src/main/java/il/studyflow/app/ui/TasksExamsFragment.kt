package il.studyflow.app.ui

import android.app.DatePickerDialog
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.LinearLayout
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import il.studyflow.app.R
import il.studyflow.app.StudyFlowApp
import il.studyflow.app.data.ExamEntity
import il.studyflow.app.data.MasteryStatus
import il.studyflow.app.data.TaskEntity
import il.studyflow.app.data.TaskPriority
import il.studyflow.app.data.TopicEntity
import il.studyflow.app.databinding.DialogExamEditorBinding
import il.studyflow.app.databinding.DialogTaskEditorBinding
import il.studyflow.app.databinding.DialogTopicEditorBinding
import il.studyflow.app.databinding.FragmentTasksExamsBinding
import il.studyflow.app.databinding.ItemExamCardBinding
import il.studyflow.app.databinding.ItemTaskRowBinding
import il.studyflow.app.databinding.ItemTopicRowBinding
import il.studyflow.app.util.HebrewCalendar
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * מודול מבחנים, מקצועות, נושאים, מפת שליטה ויזואלית ומשימות — 100% אופליין ב-Room.
 */
class TasksExamsFragment : Fragment() {

    private var _binding: FragmentTasksExamsBinding? = null
    private val binding get() = _binding!!

    private val shortDateFmt = DateTimeFormatter.ofPattern("d.M.yyyy", Locale("he", "IL"))

    private var showExamsTab = true
    private var exams: List<ExamEntity> = emptyList()
    private var topics: List<TopicEntity> = emptyList()
    private var tasks: List<TaskEntity> = emptyList()

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentTasksExamsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        binding.toggleSection.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            showExamsTab = checkedId == R.id.btn_tab_exams
            updateSectionVisibility()
        }

        binding.fabAddItem.setOnClickListener {
            if (showExamsTab) {
                showExamEditor(existing = null)
            } else {
                showTaskEditor(existing = null)
            }
        }

        binding.btnTasksPlanner.setOnClickListener {
            val db = (requireActivity().application as StudyFlowApp).database
            SmartPlannerDialog.show(
                context = requireContext(),
                db = db,
                scope = viewLifecycleOwner.lifecycleScope
            )
        }

        updateSectionVisibility()
        observeData()
    }

    private fun updateSectionVisibility() {
        binding.containerExamsSection.visibility = if (showExamsTab) View.VISIBLE else View.GONE
        binding.containerTasksSection.visibility = if (showExamsTab) View.GONE else View.VISIBLE
        binding.fabAddItem.text = if (showExamsTab) "מבחן חדש" else "משימה חדשה"
    }

    private fun observeData() {
        val db = (requireActivity().application as StudyFlowApp).database
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                combine(
                    db.examDao().observeAll(),
                    db.topicDao().observeAll(),
                    db.taskDao().observeAll()
                ) { ex, tp, tk -> Triple(ex, tp, tk) }
                    .collect { (ex, tp, tk) ->
                        exams = ex
                        topics = tp
                        tasks = tk
                        renderExams()
                        renderTasks()
                    }
            }
        }
    }

    private fun renderExams() {
        val _b = _binding ?: return
        renderOverallMasteryMap()

        _b.containerExamsList.removeAllViews()
        _b.tvExamsEmpty.visibility = if (exams.isEmpty()) View.VISIBLE else View.GONE

        val inflater = LayoutInflater.from(requireContext())
        val todayEpoch = LocalDate.now().toEpochDay()
        val topicsByExam = topics.groupBy { it.examId }

        exams.forEach { exam ->
            val card = ItemExamCardBinding.inflate(inflater, _b.containerExamsList, false)
            card.viewExamAccent.setBackgroundColor(safeColor(exam.colorHex, "#C97896"))
            card.tvExamTitle.text = "${exam.subject} — ${exam.title}"

            val examDate = LocalDate.ofEpochDay(exam.examDateEpochDay)
            val heb = HebrewCalendar.fromLocalDate(examDate).formatHebrew(true)
            card.tvExamDates.text = "${examDate.format(shortDateFmt)} · $heb"

            val daysDiff = exam.examDateEpochDay - todayEpoch
            card.tvExamCountdown.text = when {
                exam.isCompleted -> "הושלם"
                daysDiff < 0 -> "עבר"
                daysDiff == 0L -> "היום!"
                daysDiff == 1L -> "מחר"
                else -> "בעוד $daysDiff ימים"
            }

            val examTopics = topicsByExam[exam.id].orEmpty()
            val totalScore = examTopics.sumOf { masteryWeight(it.masteryStatus) }
            val progressPct = if (examTopics.isEmpty()) 0 else ((totalScore * 100f) / (examTopics.size * 4f)).toInt()
            card.progressExamMastery.progress = progressPct
            val masteredOrDone = examTopics.count {
                it.masteryStatus == MasteryStatus.COMPLETED.name || it.masteryStatus == MasteryStatus.MASTERED.name
            }
            card.tvExamProgressLabel.text = if (examTopics.isEmpty()) {
                "טרם נוספו נושאי לימוד למבחן"
            } else {
                "$progressPct% מוכנות · $masteredOrDone/${examTopics.size} נושאים הושלמו"
            }

            card.containerTopics.removeAllViews()
            examTopics.forEach { topic ->
                val row = ItemTopicRowBinding.inflate(inflater, card.containerTopics, false)
                val status = runCatching { MasteryStatus.valueOf(topic.masteryStatus) }.getOrDefault(MasteryStatus.NOT_STARTED)
                val (fgHex, bgHex) = masteryColors(status)

                row.tvTopicTitle.text = topic.title
                row.tvTopicMinutes.text = "${topic.estimatedMinutes} דקות משוערות"
                row.tvTopicStatus.text = status.labelHe
                row.tvTopicStatus.setTextColor(Color.parseColor(fgHex))
                row.tvTopicStatus.background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = 12f * resources.displayMetrics.density
                    setColor(Color.parseColor(bgHex))
                }
                row.dotMastery.background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.parseColor(fgHex))
                }

                row.tvTopicStatus.setOnClickListener { showQuickMasteryPicker(topic) }
                row.root.setOnClickListener { showTopicEditor(exam.id, existing = topic) }
                card.containerTopics.addView(row.root)
            }

            card.btnAddTopic.setOnClickListener { showTopicEditor(exam.id, existing = null) }
            card.btnEditExam.setOnClickListener { showExamEditor(existing = exam) }

            _b.containerExamsList.addView(card.root)
        }
    }

    private fun renderOverallMasteryMap() {
        val bar = binding.barMasteryMap
        bar.removeAllViews()

        if (topics.isEmpty()) {
            binding.tvMasteryLegend.text = "הוסף נושאים למבחנים כדי לראות את התפלגות השליטה שלך כאן."
            return
        }

        val counts = MasteryStatus.values().associateWith { status ->
            topics.count { it.masteryStatus == status.name }
        }
        val order = listOf(
            MasteryStatus.MASTERED,
            MasteryStatus.COMPLETED,
            MasteryStatus.LEARNING,
            MasteryStatus.NEEDS_PRACTICE,
            MasteryStatus.NOT_STARTED
        )
        order.forEach { status ->
            val count = counts[status] ?: 0
            if (count > 0) {
                val (fgHex, _) = masteryColors(status)
                val seg = View(requireContext()).apply {
                    setBackgroundColor(Color.parseColor(fgHex))
                }
                val lp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, count.toFloat())
                bar.addView(seg, lp)
            }
        }

        binding.tvMasteryLegend.text = order.joinToString("  ·  ") { status ->
            "${status.labelHe}: ${counts[status] ?: 0}"
        }
    }

    private fun renderTasks() {
        val _b = _binding ?: return
        _b.containerTasksList.removeAllViews()
        _b.tvTasksEmpty.visibility = if (tasks.isEmpty()) View.VISIBLE else View.GONE

        val doneCount = tasks.count { it.isCompleted }
        _b.tvTasksSummary.text = if (tasks.isEmpty()) "" else "הושלמו $doneCount מתוך ${tasks.size} משימות"

        val examTitles = exams.associate { it.id to it.subject }
        val inflater = LayoutInflater.from(requireContext())

        tasks.forEach { task ->
            val row = ItemTaskRowBinding.inflate(inflater, _b.containerTasksList, false)
            row.tvTaskTitle.text = task.title
            row.tvTaskTitle.paintFlags = if (task.isCompleted) {
                row.tvTaskTitle.paintFlags or Paint.STRIKE_THRU_TEXT_FLAG
            } else {
                row.tvTaskTitle.paintFlags and Paint.STRIKE_THRU_TEXT_FLAG.inv()
            }
            row.tvTaskTitle.alpha = if (task.isCompleted) 0.55f else 1f

            val metaParts = mutableListOf<String>()
            task.dueDateEpochDay?.let { epoch ->
                val d = LocalDate.ofEpochDay(epoch)
                metaParts.add("${d.format(shortDateFmt)} (${HebrewCalendar.fromLocalDate(d).formatHebrew(false)})")
            }
            task.linkedExamId?.let { exId ->
                examTitles[exId]?.let { metaParts.add("מבחן: $it") }
            }
            if (task.notes.isNotBlank()) metaParts.add(task.notes)
            row.tvTaskMeta.text = metaParts.joinToString(" · ").ifEmpty { "ללא תאריך יעד" }

            val priority = runCatching { TaskPriority.valueOf(task.priority) }.getOrDefault(TaskPriority.MEDIUM)
            val (pFg, pBg) = when (priority) {
                TaskPriority.HIGH -> "#A9486D" to "#FBEEF3"
                TaskPriority.MEDIUM -> "#5E4487" to "#EFE8F9"
                TaskPriority.LOW -> "#3C846B" to "#E6F5EF"
            }
            row.tvTaskPriority.text = priority.labelHe
            row.tvTaskPriority.setTextColor(Color.parseColor(pFg))
            row.tvTaskPriority.background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 10f * resources.displayMetrics.density
                setColor(Color.parseColor(pBg))
            }

            row.cbTaskDone.setOnCheckedChangeListener(null)
            row.cbTaskDone.isChecked = task.isCompleted
            row.cbTaskDone.setOnCheckedChangeListener { _, checked ->
                val db = (requireActivity().application as StudyFlowApp).database
                viewLifecycleOwner.lifecycleScope.launch {
                    db.taskDao().update(task.copy(isCompleted = checked))
                }
            }

            row.taskTextArea.setOnClickListener { showTaskEditor(existing = task) }
            _b.containerTasksList.addView(row.root)
        }
    }

    private fun showQuickMasteryPicker(topic: TopicEntity) {
        val statuses = MasteryStatus.values()
        val currentIdx = statuses.indexOfFirst { it.name == topic.masteryStatus }.coerceAtLeast(0)
        AlertDialog.Builder(requireContext())
            .setTitle("עדכון שליטה: ${topic.title}")
            .setSingleChoiceItems(statuses.map { it.labelHe }.toTypedArray(), currentIdx) { dlg, which ->
                val db = (requireActivity().application as StudyFlowApp).database
                viewLifecycleOwner.lifecycleScope.launch {
                    db.topicDao().update(topic.copy(masteryStatus = statuses[which].name))
                }
                dlg.dismiss()
            }
            .setNegativeButton("ביטול", null)
            .show()
    }

    private fun showExamEditor(existing: ExamEntity?) {
        val dbBinding = DialogExamEditorBinding.inflate(layoutInflater)
        var pickedDate = existing?.let { LocalDate.ofEpochDay(it.examDateEpochDay) } ?: LocalDate.now().plusDays(7)

        dbBinding.etExamSubject.setText(existing?.subject.orEmpty())
        dbBinding.etExamTitle.setText(existing?.title.orEmpty())
        dbBinding.etExamNotes.setText(existing?.notes.orEmpty())
        dbBinding.cbExamCompleted.isChecked = existing?.isCompleted ?: false

        when (existing?.colorHex) {
            "#7B5EA7" -> dbBinding.rbExPurple.isChecked = true
            "#5C91C9" -> dbBinding.rbExBlue.isChecked = true
            "#4FA889" -> dbBinding.rbExMint.isChecked = true
            else -> dbBinding.rbExPink.isChecked = true
        }

        fun updateDateBtn() {
            val heb = HebrewCalendar.fromLocalDate(pickedDate).formatHebrew(true)
            dbBinding.btnExamDate.text = "${pickedDate.format(shortDateFmt)} · $heb"
        }
        updateDateBtn()

        dbBinding.btnExamDate.setOnClickListener {
            DatePickerDialog(
                requireContext(),
                { _, y, m, d ->
                    pickedDate = LocalDate.of(y, m + 1, d)
                    updateDateBtn()
                },
                pickedDate.year,
                pickedDate.monthValue - 1,
                pickedDate.dayOfMonth
            ).show()
        }

        val builder = AlertDialog.Builder(requireContext())
            .setTitle(if (existing == null) "מבחן חדש" else "עריכת מבחן")
            .setView(dbBinding.root)
            .setNegativeButton("ביטול", null)
            .setPositiveButton("שמירה", null)

        if (existing != null) {
            builder.setNeutralButton("מחיקה") { _, _ ->
                AlertDialog.Builder(requireContext())
                    .setTitle("מחיקת מבחן")
                    .setMessage("למחוק את \"${existing.subject} — ${existing.title}\" וכל הנושאים שלו?")
                    .setNegativeButton("ביטול", null)
                    .setPositiveButton("מחק") { _, _ ->
                        val db = (requireActivity().application as StudyFlowApp).database
                        viewLifecycleOwner.lifecycleScope.launch { db.examDao().delete(existing) }
                    }
                    .show()
            }
        }

        val dialog = builder.create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val subject = dbBinding.etExamSubject.text?.toString()?.trim().orEmpty()
                val title = dbBinding.etExamTitle.text?.toString()?.trim().orEmpty()
                if (subject.isEmpty() || title.isEmpty()) {
                    Toast.makeText(requireContext(), "נא להזין מקצוע ושם מבחן", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                val color = when (dbBinding.rgExamColor.checkedRadioButtonId) {
                    R.id.rb_ex_purple -> "#7B5EA7"
                    R.id.rb_ex_blue -> "#5C91C9"
                    R.id.rb_ex_mint -> "#4FA889"
                    else -> "#C97896"
                }
                val entity = ExamEntity(
                    id = existing?.id ?: 0,
                    subject = subject,
                    title = title,
                    examDateEpochDay = pickedDate.toEpochDay(),
                    colorHex = color,
                    notes = dbBinding.etExamNotes.text?.toString()?.trim().orEmpty(),
                    isCompleted = dbBinding.cbExamCompleted.isChecked
                )
                val db = (requireActivity().application as StudyFlowApp).database
                viewLifecycleOwner.lifecycleScope.launch { db.examDao().upsert(entity) }
                dialog.dismiss()
            }
        }
        dialog.show()
    }

    private fun showTopicEditor(examId: Long, existing: TopicEntity?) {
        val tBinding = DialogTopicEditorBinding.inflate(layoutInflater)
        tBinding.etTopicTitle.setText(existing?.title.orEmpty())
        tBinding.etTopicMinutes.setText((existing?.estimatedMinutes ?: 45).toString())

        val statuses = MasteryStatus.values()
        tBinding.spinnerMastery.adapter = ArrayAdapter(
            requireContext(),
            android.R.layout.simple_spinner_dropdown_item,
            statuses.map { it.labelHe }
        )
        val curIdx = existing?.let { ex -> statuses.indexOfFirst { it.name == ex.masteryStatus }.takeIf { it >= 0 } } ?: 0
        tBinding.spinnerMastery.setSelection(curIdx)

        val builder = AlertDialog.Builder(requireContext())
            .setTitle(if (existing == null) "הוספת נושא לימוד" else "עריכת נושא")
            .setView(tBinding.root)
            .setNegativeButton("ביטול", null)
            .setPositiveButton("שמירה", null)

        if (existing != null) {
            builder.setNeutralButton("מחיקה") { _, _ ->
                val db = (requireActivity().application as StudyFlowApp).database
                viewLifecycleOwner.lifecycleScope.launch { db.topicDao().delete(existing) }
            }
        }

        val dialog = builder.create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val title = tBinding.etTopicTitle.text?.toString()?.trim().orEmpty()
                if (title.isEmpty()) {
                    Toast.makeText(requireContext(), "נא להזין שם נושא", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                val mins = (tBinding.etTopicMinutes.text?.toString()?.toIntOrNull() ?: 45).coerceIn(5, 600)
                val status = statuses[tBinding.spinnerMastery.selectedItemPosition]
                val entity = TopicEntity(
                    id = existing?.id ?: 0,
                    examId = examId,
                    title = title,
                    masteryStatus = status.name,
                    estimatedMinutes = mins
                )
                val db = (requireActivity().application as StudyFlowApp).database
                viewLifecycleOwner.lifecycleScope.launch { db.topicDao().upsert(entity) }
                dialog.dismiss()
            }
        }
        dialog.show()
    }

    private fun showTaskEditor(existing: TaskEntity?) {
        val kBinding = DialogTaskEditorBinding.inflate(layoutInflater)
        var pickedDueDate: LocalDate? = existing?.dueDateEpochDay?.let { LocalDate.ofEpochDay(it) }

        kBinding.etTaskTitle.setText(existing?.title.orEmpty())
        kBinding.etTaskNotes.setText(existing?.notes.orEmpty())
        kBinding.cbTaskCompleted.isChecked = existing?.isCompleted ?: false

        fun updateDueBtn() {
            val d = pickedDueDate
            kBinding.btnTaskDueDate.text = if (d == null) {
                "ללא תאריך יעד"
            } else {
                "${d.format(shortDateFmt)} · ${HebrewCalendar.fromLocalDate(d).formatHebrew(false)}"
            }
        }
        updateDueBtn()

        kBinding.btnTaskDueDate.setOnClickListener {
            val base = pickedDueDate ?: LocalDate.now()
            DatePickerDialog(
                requireContext(),
                { _, y, m, d ->
                    pickedDueDate = LocalDate.of(y, m + 1, d)
                    updateDueBtn()
                },
                base.year,
                base.monthValue - 1,
                base.dayOfMonth
            ).show()
        }
        kBinding.btnClearDueDate.setOnClickListener {
            pickedDueDate = null
            updateDueBtn()
        }

        val priorities = TaskPriority.values()
        kBinding.spinnerPriority.adapter = ArrayAdapter(
            requireContext(),
            android.R.layout.simple_spinner_dropdown_item,
            priorities.map { it.labelHe }
        )
        val pIdx = existing?.let { ex -> priorities.indexOfFirst { it.name == ex.priority }.takeIf { it >= 0 } } ?: 1
        kBinding.spinnerPriority.setSelection(pIdx)

        val examOptions = listOf<ExamEntity?>(null) + exams
        kBinding.spinnerLinkedExam.adapter = ArrayAdapter(
            requireContext(),
            android.R.layout.simple_spinner_dropdown_item,
            examOptions.map { if (it == null) "ללא קישור" else "${it.subject} — ${it.title}" }
        )
        val exIdx = existing?.linkedExamId?.let { id ->
            examOptions.indexOfFirst { it?.id == id }.takeIf { it >= 0 }
        } ?: 0
        kBinding.spinnerLinkedExam.setSelection(exIdx)

        val builder = AlertDialog.Builder(requireContext())
            .setTitle(if (existing == null) "משימה חדשה" else "עריכת משימה")
            .setView(kBinding.root)
            .setNegativeButton("ביטול", null)
            .setPositiveButton("שמירה", null)

        if (existing != null) {
            builder.setNeutralButton("מחיקה") { _, _ ->
                val db = (requireActivity().application as StudyFlowApp).database
                viewLifecycleOwner.lifecycleScope.launch { db.taskDao().delete(existing) }
            }
        }

        val dialog = builder.create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val title = kBinding.etTaskTitle.text?.toString()?.trim().orEmpty()
                if (title.isEmpty()) {
                    Toast.makeText(requireContext(), "נא להזין שם משימה", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                val chosenPriority = priorities[kBinding.spinnerPriority.selectedItemPosition]
                val chosenExam = examOptions[kBinding.spinnerLinkedExam.selectedItemPosition]
                val entity = TaskEntity(
                    id = existing?.id ?: 0,
                    title = title,
                    dueDateEpochDay = pickedDueDate?.toEpochDay(),
                    priority = chosenPriority.name,
                    isCompleted = kBinding.cbTaskCompleted.isChecked,
                    linkedExamId = chosenExam?.id,
                    notes = kBinding.etTaskNotes.text?.toString()?.trim().orEmpty(),
                    createdAtMillis = existing?.createdAtMillis ?: System.currentTimeMillis()
                )
                val db = (requireActivity().application as StudyFlowApp).database
                viewLifecycleOwner.lifecycleScope.launch { db.taskDao().upsert(entity) }
                dialog.dismiss()
            }
        }
        dialog.show()
    }

    private fun masteryWeight(statusName: String): Int = when (statusName) {
        MasteryStatus.MASTERED.name -> 4
        MasteryStatus.COMPLETED.name -> 3
        MasteryStatus.NEEDS_PRACTICE.name -> 2
        MasteryStatus.LEARNING.name -> 1
        else -> 0
    }

    private fun masteryColors(status: MasteryStatus): Pair<String, String> = when (status) {
        MasteryStatus.MASTERED -> "#3C8F73" to "#E6F5EF"
        MasteryStatus.COMPLETED -> "#6B4E96" to "#EFE8F9"
        MasteryStatus.LEARNING -> "#4A7DB3" to "#EAF3FC"
        MasteryStatus.NEEDS_PRACTICE -> "#B35E7E" to "#FBEEF3"
        MasteryStatus.NOT_STARTED -> "#6B6078" to "#ECE8F2"
    }

    private fun safeColor(hex: String, fallback: String): Int =
        runCatching { Color.parseColor(hex) }.getOrDefault(Color.parseColor(fallback))

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
