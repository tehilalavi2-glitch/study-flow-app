package il.studyflow.app.ui

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import il.studyflow.app.R
import il.studyflow.app.StudyFlowApp
import il.studyflow.app.data.BackupManager
import il.studyflow.app.data.ExamEntity
import il.studyflow.app.data.KnowledgeEntryEntity
import il.studyflow.app.data.MasteryStatus
import il.studyflow.app.data.StudySessionEntity
import il.studyflow.app.data.TaskEntity
import il.studyflow.app.data.TopicEntity
import il.studyflow.app.databinding.DialogKnowledgeEditorBinding
import il.studyflow.app.databinding.FragmentProgressAssistantBinding
import il.studyflow.app.databinding.ItemAchievementBinding
import il.studyflow.app.databinding.ItemKnowledgeEntryBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * מסך שלבים 7+8:
 * - סטטיסטיקות, גרף עמודות שבועי ב-Canvas, התקדמות למבחנים והישגים אישיים.
 * - עוזר למידה אופליין (מאגר ידע מקומי וניתן לחיפוש — ללא יומרה למודל AI).
 * - גיבוי ושחזור מקומיים ב-JSON דרך Storage Access Framework (ללא הרשאות אחסון מיותרות).
 */
class ProgressAssistantFragment : Fragment() {

    private var _binding: FragmentProgressAssistantBinding? = null
    private val binding get() = _binding!!

    private var showStats = true
    private var currentKnowledgeQuery = ""

    private val exportLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri == null) return@registerForActivityResult
        val db = (requireActivity().application as StudyFlowApp).database
        viewLifecycleOwner.lifecycleScope.launch {
            val ok = runCatching {
                val json = BackupManager.exportToJson(db)
                withContext(Dispatchers.IO) {
                    requireContext().contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(json.toByteArray(Charsets.UTF_8))
                    } ?: error("לא ניתן לפתוח קובץ לכתיבה")
                }
            }.isSuccess
            Toast.makeText(
                requireContext(),
                if (ok) "הגיבוי נשמר בהצלחה!" else "שגיאה בשמירת הגיבוי.",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private val importLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@registerForActivityResult
        AlertDialog.Builder(requireContext())
            .setTitle("שחזור מגיבוי")
            .setMessage("השחזור יחליף את הנתונים הקיימים בנתונים מתוך הקובץ. להמשיך?")
            .setNegativeButton("ביטול", null)
            .setPositiveButton("שחזר") { _, _ ->
                val db = (requireActivity().application as StudyFlowApp).database
                viewLifecycleOwner.lifecycleScope.launch {
                    val text = runCatching {
                        withContext(Dispatchers.IO) {
                            requireContext().contentResolver.openInputStream(uri)?.use { inp ->
                                inp.bufferedReader(Charsets.UTF_8).readText()
                            }
                        }
                    }.getOrNull()
                    val ok = if (text != null) BackupManager.importFromJson(db, text) else false
                    Toast.makeText(
                        requireContext(),
                        if (ok) "הנתונים שוחזרו בהצלחה!" else "קובץ הגיבוי אינו תקין.",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
            .show()
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentProgressAssistantBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        binding.toggleProgressTab.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            showStats = checkedId == R.id.btn_tab_stats
            binding.containerStatsSection.visibility = if (showStats) View.VISIBLE else View.GONE
            binding.containerAssistantSection.visibility = if (showStats) View.GONE else View.VISIBLE
        }

        val db = (requireActivity().application as StudyFlowApp).database

        binding.etKnowledgeSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                currentKnowledgeQuery = s?.toString()?.trim().orEmpty()
                refreshKnowledge(db)
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        binding.btnAddKnowledge.setOnClickListener { showAddKnowledgeDialog(db) }
        binding.btnExportBackup.setOnClickListener {
            runCatching {
                exportLauncher.launch("study-flow-backup-${LocalDate.now()}.json")
            }.onFailure {
                Toast.makeText(requireContext(), "אין במכשיר בוחר קבצים לייצוא גיבוי.", Toast.LENGTH_LONG).show()
            }
        }
        binding.btnImportBackup.setOnClickListener {
            runCatching {
                importLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
            }.onFailure {
                Toast.makeText(requireContext(), "אין במכשיר בוחר קבצים לשחזור גיבוי.", Toast.LENGTH_LONG).show()
            }
        }

        observeStats(db)
        observeKnowledge(db)
    }

    private fun observeStats(db: il.studyflow.app.data.StudyFlowDatabase) {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                combine(
                    db.studySessionDao().observeAll(),
                    db.taskDao().observeAll(),
                    db.examDao().observeAll(),
                    db.topicDao().observeAll()
                ) { sessions, tasks, exams, topics ->
                    StatsSnapshot(sessions, tasks, exams, topics)
                }.collect { snap ->
                    renderStats(snap)
                }
            }
        }
    }

    private fun renderStats(snap: StatsSnapshot) {
        val b = _binding ?: return
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now()

        val totalMin = snap.sessions.sumOf { it.durationMinutes }
        b.tvStatTotalTime.text = formatDuration(totalMin)

        val tasksDone = snap.tasks.count { it.isCompleted }
        b.tvStatTasks.text = "$tasksDone/${snap.tasks.size}"

        val topicsDone = snap.topics.count {
            it.masteryStatus == MasteryStatus.COMPLETED.name || it.masteryStatus == MasteryStatus.MASTERED.name
        }
        b.tvStatTopics.text = "$topicsDone/${snap.topics.size}"

        val monthCutoff = today.minusDays(29)
        val monthSessions = snap.sessions.filter {
            !Instant.ofEpochMilli(it.startTimeMillis).atZone(zone).toLocalDate().isBefore(monthCutoff)
        }
        val monthMin = monthSessions.sumOf { it.durationMinutes }
        val activeMonthDays = monthSessions.map {
            Instant.ofEpochMilli(it.startTimeMillis).atZone(zone).toLocalDate()
        }.toSet().size
        b.tvStatMonth.text = formatDuration(monthMin)
        b.tvStatMonthSub.text = "ב-30 ימים ($activeMonthDays ימי למידה)"

        // גרף שבועי (7 ימים אחרונים)
        val dayLabels = mapOf(
            1 to "ב׳", 2 to "ג׳", 3 to "ד׳", 4 to "ה׳", 5 to "ו׳", 6 to "ש׳", 7 to "א׳"
        )
        val minutesByDay = snap.sessions.groupBy {
            Instant.ofEpochMilli(it.startTimeMillis).atZone(zone).toLocalDate()
        }.mapValues { (_, list) -> list.sumOf { it.durationMinutes } }

        val bars = (6 downTo 0).map { offset ->
            val d = today.minusDays(offset.toLong())
            BarChartView.BarPoint(
                label = if (offset == 0) "היום" else dayLabels[d.dayOfWeek.value].orEmpty(),
                value = minutesByDay[d] ?: 0
            )
        }
        b.chartWeeklyMinutes.setData(bars)

        // התקדמות הכנה למבחנים
        b.containerExamProgress.removeAllViews()
        val activeExams = snap.exams.filter { !it.isCompleted }
        if (activeExams.isEmpty()) {
            b.containerExamProgress.addView(TextView(requireContext()).apply {
                text = "אין מבחנים פעילים כרגע."
                textSize = 13f
                setTextColor(Color.parseColor("#6B6078"))
            })
        } else {
            val topicsByExam = snap.topics.groupBy { it.examId }
            activeExams.forEach { exam ->
                val list = topicsByExam[exam.id].orEmpty()
                val score: Int = list.sumOf { topic ->
                    val weight: Int = when (topic.masteryStatus) {
                        MasteryStatus.MASTERED.name -> 4
                        MasteryStatus.COMPLETED.name -> 3
                        MasteryStatus.NEEDS_PRACTICE.name -> 2
                        MasteryStatus.LEARNING.name -> 1
                        else -> 0
                    }
                    weight
                }
                val pct = if (list.isEmpty()) 0 else ((score * 100f) / (list.size * 4f)).toInt()
                val wrap = LinearLayout(requireContext()).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(0, 0, 0, 14)
                }
                wrap.addView(TextView(requireContext()).apply {
                    text = "${exam.subject}: ${exam.title} · $pct%"
                    textSize = 13.5f
                    setTextColor(Color.parseColor("#2B2336"))
                })
                wrap.addView(ProgressBar(requireContext(), null, android.R.attr.progressBarStyleHorizontal).apply {
                    max = 100
                    progress = pct
                    setPadding(0, 6, 0, 0)
                })
                b.containerExamProgress.addView(wrap)
            }
        }

        // הישגים אישיים
        val weekCutoff = today.minusDays(6)
        val activeWeekDays = snap.sessions.map {
            Instant.ofEpochMilli(it.startTimeMillis).atZone(zone).toLocalDate()
        }.filter { !it.isBefore(weekCutoff) }.toSet().size
        val masteredCount = snap.topics.count { it.masteryStatus == MasteryStatus.MASTERED.name }

        val achievements = listOf(
            Triple("צעד ראשון", "השלמת סשן למידה ראשון בטיימר", snap.sessions.isNotEmpty()),
            Triple("שעה של ריכוז", "הגעת ל-60 דקות למידה במצטבר", totalMin >= 60),
            Triple("מאסטר משימות", "השלמת 5 משימות או יותר", tasksDone >= 5),
            Triple("שליטה מלאה", "סימנת נושא ראשון בסטטוס 'שליטה מלאה'", masteredCount >= 1),
            Triple("התמדה שבועית", "למדת ב-3 ימים לפחות השבוע", activeWeekDays >= 3),
            Triple("מרתון שקט", "צברת 300 דקות למידה במצטבר", totalMin >= 300)
        )

        b.containerAchievements.removeAllViews()
        val inflater = LayoutInflater.from(requireContext())
        achievements.forEach { (title, desc, unlocked) ->
            val row = ItemAchievementBinding.inflate(inflater, b.containerAchievements, false)
            row.tvAchTitle.text = title
            row.tvAchDesc.text = desc
            row.tvAchState.text = if (unlocked) "הושג!" else "נעול"
            row.tvAchState.setTextColor(Color.parseColor(if (unlocked) "#4FA889" else "#9E95AB"))
            row.tvAchBadge.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor(if (unlocked) "#7B5EA7" else "#DDD5E8"))
            }
            row.achRoot.alpha = if (unlocked) 1f else 0.72f
            b.containerAchievements.addView(row.root)
        }
    }

    private fun observeKnowledge(db: il.studyflow.app.data.StudyFlowDatabase) {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                db.knowledgeDao().observeAll().collect {
                    refreshKnowledge(db)
                }
            }
        }
    }

    private fun refreshKnowledge(db: il.studyflow.app.data.StudyFlowDatabase) {
        viewLifecycleOwner.lifecycleScope.launch {
            val entries = withContext(Dispatchers.IO) {
                if (currentKnowledgeQuery.isBlank()) {
                    db.knowledgeDao().search("")
                } else {
                    db.knowledgeDao().search(currentKnowledgeQuery)
                }
            }
            val b = _binding ?: return@launch
            b.containerKnowledgeResults.removeAllViews()
            if (entries.isEmpty()) {
                b.containerKnowledgeResults.addView(TextView(requireContext()).apply {
                    text = "לא נמצאו תוצאות עבור \"$currentKnowledgeQuery\". ניתן להוסיף הערה חדשה דרך '+ הוסף'."
                    textSize = 13f
                    setTextColor(Color.parseColor("#6B6078"))
                    setPadding(8, 16, 8, 16)
                })
                return@launch
            }
            val inflater = LayoutInflater.from(requireContext())
            entries.forEach { item ->
                val card = ItemKnowledgeEntryBinding.inflate(inflater, b.containerKnowledgeResults, false)
                card.tvKnowCategory.text = item.category
                card.tvKnowTitle.text = item.title
                card.tvKnowBody.text = item.body
                if (item.exercisePrompt.isNotBlank()) {
                    card.tvKnowExercise.text = "תרגיל קצר: ${item.exercisePrompt}"
                    card.tvKnowExercise.visibility = View.VISIBLE
                }
                b.containerKnowledgeResults.addView(card.root)
            }
        }
    }

    private fun showAddKnowledgeDialog(db: il.studyflow.app.data.StudyFlowDatabase) {
        val kBinding = DialogKnowledgeEditorBinding.inflate(layoutInflater)
        val dialog = AlertDialog.Builder(requireContext())
            .setTitle("הוספה למאגר הידע המקומי")
            .setView(kBinding.root)
            .setNegativeButton("ביטול", null)
            .setPositiveButton("שמירה", null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val title = kBinding.etKTitle.text?.toString()?.trim().orEmpty()
                val body = kBinding.etKBody.text?.toString()?.trim().orEmpty()
                if (title.isEmpty() || body.isEmpty()) {
                    Toast.makeText(requireContext(), "נא להזין כותרת והסבר", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                val entry = KnowledgeEntryEntity(
                    category = kBinding.etKCategory.text?.toString()?.trim().orEmpty().ifEmpty { "הערה אישית" },
                    title = title,
                    keywords = kBinding.etKKeywords.text?.toString()?.trim().orEmpty(),
                    body = body,
                    exercisePrompt = kBinding.etKExercise.text?.toString()?.trim().orEmpty()
                )
                viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) {
                    db.knowledgeDao().insertAll(listOf(entry))
                }
                dialog.dismiss()
            }
        }
        dialog.show()
    }

    private fun formatDuration(totalMinutes: Int): String {
        val h = totalMinutes / 60
        val m = totalMinutes % 60
        return when {
            h == 0 -> "$m דק׳"
            m == 0 -> "$h שע׳"
            else -> "$h שע׳ $m ד׳"
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    private data class StatsSnapshot(
        val sessions: List<StudySessionEntity>,
        val tasks: List<TaskEntity>,
        val exams: List<ExamEntity>,
        val topics: List<TopicEntity>
    )
}
