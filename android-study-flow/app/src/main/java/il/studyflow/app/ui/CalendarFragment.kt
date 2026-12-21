package il.studyflow.app.ui

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.graphics.Color
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.GridLayoutManager
import il.studyflow.app.R
import il.studyflow.app.StudyFlowApp
import il.studyflow.app.data.CalendarEventEntity
import il.studyflow.app.data.EventCategory
import il.studyflow.app.data.ExamEntity
import il.studyflow.app.data.RepeatRule
import il.studyflow.app.data.TaskEntity
import il.studyflow.app.databinding.DialogEventEditorBinding
import il.studyflow.app.databinding.FragmentCalendarBinding
import il.studyflow.app.databinding.ItemCalendarEntryBinding
import il.studyflow.app.databinding.ItemWeekDayGroupBinding
import il.studyflow.app.util.EventRecurrenceHelper
import il.studyflow.app.util.HebrewCalendar
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * לוח שנה חכם 100% אופליין:
 * - תצוגה יומית, שבועית וחודשית
 * - תאריך עברי לצד לועזי ללא אינטרנט
 * - יצירה, עריכה, מחיקה וחזרה (כולל חוגים שבועיים קבועים בימים לבחירה)
 * - מציג גם מבחנים ומשימות עם תאריך יעד
 */
class CalendarFragment : Fragment() {

    private enum class ViewMode { DAY, WEEK, MONTH }

    private var _binding: FragmentCalendarBinding? = null
    private val binding get() = _binding!!

    private val hebrewLocale = Locale("he", "IL")
    private val dayTitleFmt = DateTimeFormatter.ofPattern("EEEE, d בMMMM yyyy", hebrewLocale)
    private val shortDayFmt = DateTimeFormatter.ofPattern("EEEE, d.M", hebrewLocale)
    private val monthTitleFmt = DateTimeFormatter.ofPattern("MMMM yyyy", hebrewLocale)

    private var mode: ViewMode = ViewMode.MONTH
    private var selectedDate: LocalDate = LocalDate.now()
    private var visibleMonth: YearMonth = YearMonth.from(selectedDate)

    private var allEvents: List<CalendarEventEntity> = emptyList()
    private var allExams: List<ExamEntity> = emptyList()
    private var allTasks: List<TaskEntity> = emptyList()

    private lateinit var monthAdapter: CalendarMonthAdapter

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentCalendarBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        monthAdapter = CalendarMonthAdapter { clicked ->
            selectedDate = clicked
            visibleMonth = YearMonth.from(clicked)
            render()
        }
        binding.rvMonthGrid.layoutManager = GridLayoutManager(requireContext(), 7)
        binding.rvMonthGrid.adapter = monthAdapter

        binding.toggleViewMode.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            mode = when (checkedId) {
                R.id.btn_mode_day -> ViewMode.DAY
                R.id.btn_mode_week -> ViewMode.WEEK
                else -> ViewMode.MONTH
            }
            render()
        }

        binding.btnPrev.setOnClickListener { shiftPeriod(-1) }
        binding.btnNext.setOnClickListener { shiftPeriod(+1) }
        binding.btnToday.setOnClickListener {
            selectedDate = LocalDate.now()
            visibleMonth = YearMonth.from(selectedDate)
            render()
        }
        binding.fabAddEvent.setOnClickListener { showEventEditor(existing = null) }

        observeCalendarData()
        render()
    }

    private fun observeCalendarData() {
        val db = (requireActivity().application as StudyFlowApp).database
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                combine(
                    db.calendarEventDao().observeAll(),
                    db.examDao().observeAll(),
                    db.taskDao().observeAll()
                ) { events, exams, tasks ->
                    Triple(events, exams, tasks)
                }.collect { (events, exams, tasks) ->
                    allEvents = events
                    allExams = exams
                    allTasks = tasks
                    render()
                }
            }
        }
    }

    private fun shiftPeriod(delta: Long) {
        when (mode) {
            ViewMode.DAY -> {
                selectedDate = selectedDate.plusDays(delta)
                visibleMonth = YearMonth.from(selectedDate)
            }
            ViewMode.WEEK -> {
                selectedDate = selectedDate.plusWeeks(delta)
                visibleMonth = YearMonth.from(selectedDate)
            }
            ViewMode.MONTH -> {
                visibleMonth = visibleMonth.plusMonths(delta)
                val targetDay = selectedDate.dayOfMonth.coerceAtMost(visibleMonth.lengthOfMonth())
                selectedDate = visibleMonth.atDay(targetDay)
            }
        }
        render()
    }

    private fun startOfIsraeliWeek(date: LocalDate): LocalDate {
        val offsetFromSunday = date.dayOfWeek.value % 7 // Sunday=0 .. Saturday=6
        return date.minusDays(offsetFromSunday.toLong())
    }

    private fun render() {
        val _b = _binding ?: return
        when (mode) {
            ViewMode.DAY -> {
                _b.containerMonth.visibility = View.GONE
                _b.containerWeekList.visibility = View.GONE
                _b.tvAgendaHeader.visibility = View.GONE
                _b.containerAgendaList.visibility = View.VISIBLE

                _b.tvCalTitleGreg.text = selectedDate.format(dayTitleFmt)
                _b.tvCalTitleHeb.text = HebrewCalendar.fromLocalDate(selectedDate).formatHebrew(true)
                renderAgendaForDate(selectedDate)
            }
            ViewMode.WEEK -> {
                _b.containerMonth.visibility = View.GONE
                _b.tvAgendaHeader.visibility = View.GONE
                _b.tvAgendaEmpty.visibility = View.GONE
                _b.containerAgendaList.visibility = View.GONE
                _b.containerWeekList.visibility = View.VISIBLE

                val weekStart = startOfIsraeliWeek(selectedDate)
                val weekEnd = weekStart.plusDays(6)
                val rangeGreg = "${weekStart.dayOfMonth}.${weekStart.monthValue} – ${weekEnd.dayOfMonth}.${weekEnd.monthValue}.${weekEnd.year}"
                val hebStart = HebrewCalendar.fromLocalDate(weekStart)
                val hebEnd = HebrewCalendar.fromLocalDate(weekEnd)
                _b.tvCalTitleGreg.text = "שבוע $rangeGreg"
                _b.tvCalTitleHeb.text = if (hebStart.month == hebEnd.month) {
                    "${hebStart.monthName} ${HebrewCalendar.formatGematria(hebStart.year % 1000)}"
                } else {
                    "${hebStart.monthName} – ${hebEnd.monthName} ${HebrewCalendar.formatGematria(hebEnd.year % 1000)}"
                }
                renderWeek(weekStart)
            }
            ViewMode.MONTH -> {
                _b.containerMonth.visibility = View.VISIBLE
                _b.containerWeekList.visibility = View.GONE
                _b.tvAgendaHeader.visibility = View.VISIBLE
                _b.containerAgendaList.visibility = View.VISIBLE

                val firstDay = visibleMonth.atDay(1)
                val lastDay = visibleMonth.atEndOfMonth()
                _b.tvCalTitleGreg.text = firstDay.format(monthTitleFmt)
                val hStart = HebrewCalendar.fromLocalDate(firstDay)
                val hEnd = HebrewCalendar.fromLocalDate(lastDay)
                _b.tvCalTitleHeb.text = if (hStart.month == hEnd.month) {
                    "${hStart.monthName} ${HebrewCalendar.formatGematria(hStart.year % 1000)}"
                } else {
                    "${hStart.monthName} – ${hEnd.monthName} ${HebrewCalendar.formatGematria(hEnd.year % 1000)}"
                }

                renderMonthGrid()
                val hebSelected = HebrewCalendar.fromLocalDate(selectedDate).formatHebrew(true)
                _b.tvAgendaHeader.text = "${selectedDate.format(dayTitleFmt)} · $hebSelected"
                renderAgendaForDate(selectedDate)
            }
        }
    }

    private fun renderMonthGrid() {
        val today = LocalDate.now()
        val firstDay = visibleMonth.atDay(1)
        val leadingEmpty = firstDay.dayOfWeek.value % 7 // Sunday = 0
        val daysInMonth = visibleMonth.lengthOfMonth()

        val cells = ArrayList<CalendarDayCell>(42)
        repeat(leadingEmpty) {
            cells.add(CalendarDayCell(date = null))
        }
        for (d in 1..daysInMonth) {
            val date = visibleMonth.atDay(d)
            val dots = collectDotColors(date)
            cells.add(
                CalendarDayCell(
                    date = date,
                    isToday = date == today,
                    isSelected = date == selectedDate,
                    dotColors = dots
                )
            )
        }
        while (cells.size % 7 != 0) {
            cells.add(CalendarDayCell(date = null))
        }
        monthAdapter.submitList(cells)
    }

    private fun collectDotColors(date: LocalDate): List<String> {
        val epoch = date.toEpochDay()
        val colors = mutableListOf<String>()
        allExams.filter { it.examDateEpochDay == epoch }.forEach { colors.add(it.colorHex) }
        EventRecurrenceHelper.eventsForDate(allEvents, date).forEach { colors.add(it.colorHex) }
        if (allTasks.any { it.dueDateEpochDay == epoch && !it.isCompleted }) {
            colors.add("#4FA889")
        }
        return colors.distinct().take(3)
    }

    private fun renderAgendaForDate(date: LocalDate) {
        val container = binding.containerAgendaList
        container.removeAllViews()
        val inflater = LayoutInflater.from(requireContext())
        val epoch = date.toEpochDay()

        val dayEvents = EventRecurrenceHelper.eventsForDate(allEvents, date)
        val dayExams = allExams.filter { it.examDateEpochDay == epoch }
        val dayTasks = allTasks.filter { it.dueDateEpochDay == epoch }

        val total = dayEvents.size + dayExams.size + dayTasks.size
        binding.tvAgendaEmpty.visibility = if (total == 0) View.VISIBLE else View.GONE

        dayExams.forEach { exam ->
            val card = ItemCalendarEntryBinding.inflate(inflater, container, false)
            card.viewAccentBar.setBackgroundColor(safeColor(exam.colorHex, "#C97896"))
            card.tvEntryTitle.text = "מבחן: ${exam.subject} — ${exam.title}"
            card.tvEntryTime.text = "כל היום"
            card.tvEntryMeta.text = if (exam.isCompleted) "מבחן (הושלם)" else "מבחן קרוב"
            if (exam.notes.isNotBlank()) {
                card.tvEntryDesc.text = exam.notes
                card.tvEntryDesc.visibility = View.VISIBLE
            }
            container.addView(card.root)
        }

        dayEvents.forEach { ev ->
            val card = ItemCalendarEntryBinding.inflate(inflater, container, false)
            val categoryLabel = runCatching { EventCategory.valueOf(ev.category).labelHe }.getOrDefault("אירוע")
            val repeatLabel = when (runCatching { RepeatRule.valueOf(ev.repeatRule) }.getOrDefault(RepeatRule.NONE)) {
                RepeatRule.NONE -> ""
                RepeatRule.DAILY -> " · חוזר יומי"
                RepeatRule.WEEKLY -> " · חוזר שבועי"
                RepeatRule.MONTHLY -> " · חוזר חודשי"
            }
            card.viewAccentBar.setBackgroundColor(safeColor(ev.colorHex, "#7B5EA7"))
            card.tvEntryTitle.text = ev.title
            card.tvEntryTime.text = "${EventRecurrenceHelper.formatMinutes(ev.startMinutes)}–${EventRecurrenceHelper.formatMinutes(ev.endMinutes)}"
            card.tvEntryMeta.text = "$categoryLabel$repeatLabel"
            if (ev.description.isNotBlank()) {
                card.tvEntryDesc.text = ev.description
                card.tvEntryDesc.visibility = View.VISIBLE
            }
            card.root.setOnClickListener { showEventEditor(existing = ev) }
            container.addView(card.root)
        }

        dayTasks.forEach { task ->
            val card = ItemCalendarEntryBinding.inflate(inflater, container, false)
            card.viewAccentBar.setBackgroundColor(Color.parseColor("#4FA889"))
            card.tvEntryTitle.text = if (task.isCompleted) "✓ ${task.title}" else task.title
            card.tvEntryTime.text = "משימה"
            card.tvEntryMeta.text = if (task.isCompleted) "משימה שהושלמה" else "יעד להשלמה היום"
            if (task.notes.isNotBlank()) {
                card.tvEntryDesc.text = task.notes
                card.tvEntryDesc.visibility = View.VISIBLE
            }
            container.addView(card.root)
        }
    }

    private fun renderWeek(weekStart: LocalDate) {
        val container = binding.containerWeekList
        container.removeAllViews()
        val inflater = LayoutInflater.from(requireContext())

        for (i in 0..6) {
            val day = weekStart.plusDays(i.toLong())
            val epoch = day.toEpochDay()
            val group = ItemWeekDayGroupBinding.inflate(inflater, container, false)
            group.tvWeekDayTitle.text = day.format(shortDayFmt)
            group.tvWeekDayHeb.text = HebrewCalendar.fromLocalDate(day).formatHebrew(includeYear = false)

            val dayEvents = EventRecurrenceHelper.eventsForDate(allEvents, day)
            val dayExams = allExams.filter { it.examDateEpochDay == epoch }
            val dayTasks = allTasks.filter { it.dueDateEpochDay == epoch }

            if (dayEvents.isEmpty() && dayExams.isEmpty() && dayTasks.isEmpty()) {
                val empty = android.widget.TextView(requireContext()).apply {
                    text = "יום פנוי"
                    textSize = 13f
                    setTextColor(Color.parseColor("#6B6078"))
                }
                group.containerWeekItems.addView(empty)
            } else {
                dayExams.forEach { ex ->
                    val tv = android.widget.TextView(requireContext()).apply {
                        text = "• מבחן: ${ex.subject} — ${ex.title}"
                        textSize = 13.5f
                        setTextColor(safeColor(ex.colorHex, "#C97896"))
                    }
                    group.containerWeekItems.addView(tv)
                }
                dayEvents.forEach { ev ->
                    val tv = android.widget.TextView(requireContext()).apply {
                        text = "• ${EventRecurrenceHelper.formatMinutes(ev.startMinutes)} ${ev.title}"
                        textSize = 13.5f
                        setTextColor(Color.parseColor("#2B2336"))
                        setPadding(0, 6, 0, 6)
                        setOnClickListener { showEventEditor(existing = ev) }
                    }
                    group.containerWeekItems.addView(tv)
                }
                dayTasks.forEach { task ->
                    val prefix = if (task.isCompleted) "✓" else "○"
                    val tv = android.widget.TextView(requireContext()).apply {
                        text = "$prefix משימה: ${task.title}"
                        textSize = 13f
                        setTextColor(Color.parseColor("#4FA889"))
                    }
                    group.containerWeekItems.addView(tv)
                }
            }

            group.root.setOnClickListener {
                selectedDate = day
                visibleMonth = YearMonth.from(day)
                binding.toggleViewMode.check(R.id.btn_mode_day)
            }
            container.addView(group.root)
        }
    }

    private fun showEventEditor(existing: CalendarEventEntity?) {
        val dialogBinding = DialogEventEditorBinding.inflate(layoutInflater)
        var pickedDate = existing?.let { LocalDate.ofEpochDay(it.dateEpochDay) } ?: selectedDate
        var startMinutes = existing?.startMinutes ?: (16 * 60)
        var endMinutes = existing?.endMinutes ?: (17 * 60)

        dialogBinding.etEventTitle.setText(existing?.title.orEmpty())
        dialogBinding.etEventDesc.setText(existing?.description.orEmpty())

        fun refreshPickers() {
            val heb = HebrewCalendar.fromLocalDate(pickedDate).formatHebrew(includeYear = false)
            dialogBinding.btnPickDate.text = "${pickedDate.format(shortDayFmt)} · $heb"
            dialogBinding.btnPickStart.text = "התחלה: ${EventRecurrenceHelper.formatMinutes(startMinutes)}"
            dialogBinding.btnPickEnd.text = "סיום: ${EventRecurrenceHelper.formatMinutes(endMinutes)}"
        }
        refreshPickers()

        dialogBinding.btnPickDate.setOnClickListener {
            DatePickerDialog(
                requireContext(),
                { _, y, m, d ->
                    pickedDate = LocalDate.of(y, m + 1, d)
                    refreshPickers()
                },
                pickedDate.year,
                pickedDate.monthValue - 1,
                pickedDate.dayOfMonth
            ).show()
        }

        dialogBinding.btnPickStart.setOnClickListener {
            TimePickerDialog(
                requireContext(),
                { _, h, min ->
                    startMinutes = h * 60 + min
                    if (endMinutes <= startMinutes) {
                        endMinutes = (startMinutes + 60).coerceAtMost(23 * 60 + 59)
                    }
                    refreshPickers()
                },
                startMinutes / 60,
                startMinutes % 60,
                true
            ).show()
        }

        dialogBinding.btnPickEnd.setOnClickListener {
            TimePickerDialog(
                requireContext(),
                { _, h, min ->
                    endMinutes = h * 60 + min
                    refreshPickers()
                },
                endMinutes / 60,
                endMinutes % 60,
                true
            ).show()
        }

        val categories = EventCategory.values()
        dialogBinding.spinnerCategory.adapter = ArrayAdapter(
            requireContext(),
            android.R.layout.simple_spinner_dropdown_item,
            categories.map { it.labelHe }
        )
        val initialCatIndex = existing?.let { ex ->
            categories.indexOfFirst { it.name == ex.category }.takeIf { it >= 0 }
        } ?: 0
        dialogBinding.spinnerCategory.setSelection(initialCatIndex)

        when (existing?.colorHex) {
            "#C97896" -> dialogBinding.rbPink.isChecked = true
            "#5C91C9" -> dialogBinding.rbBlue.isChecked = true
            "#4FA889" -> dialogBinding.rbMint.isChecked = true
            else -> dialogBinding.rbPurple.isChecked = true
        }

        val repeatOptions = listOf(
            RepeatRule.NONE to "ללא חזרה",
            RepeatRule.DAILY to "יומי",
            RepeatRule.WEEKLY to "שבועי (קבוע)",
            RepeatRule.MONTHLY to "חודשי"
        )
        dialogBinding.spinnerRepeat.adapter = ArrayAdapter(
            requireContext(),
            android.R.layout.simple_spinner_dropdown_item,
            repeatOptions.map { it.second }
        )
        val initialRepeatIndex = existing?.let { ex ->
            repeatOptions.indexOfFirst { it.first.name == ex.repeatRule }.takeIf { it >= 0 }
        } ?: 0
        dialogBinding.spinnerRepeat.setSelection(initialRepeatIndex)

        val selectedDays = EventRecurrenceHelper.parseWeekDays(existing?.repeatDaysCsv.orEmpty())
        val dayCheckboxes = listOf(
            7 to dialogBinding.cbSun,
            1 to dialogBinding.cbMon,
            2 to dialogBinding.cbTue,
            3 to dialogBinding.cbWed,
            4 to dialogBinding.cbThu,
            5 to dialogBinding.cbFri,
            6 to dialogBinding.cbSat
        )
        dayCheckboxes.forEach { (dow, cb) ->
            cb.isChecked = if (selectedDays.isNotEmpty()) dow in selectedDays else dow == pickedDate.dayOfWeek.value
        }

        dialogBinding.spinnerRepeat.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                val rule = repeatOptions[position].first
                dialogBinding.containerWeeklyDays.visibility =
                    if (rule == RepeatRule.WEEKLY) View.VISIBLE else View.GONE
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

        val builder = AlertDialog.Builder(requireContext())
            .setTitle(if (existing == null) "אירוע / חוג חדש" else "עריכת אירוע")
            .setView(dialogBinding.root)
            .setNegativeButton("ביטול", null)
            .setPositiveButton("שמירה", null)

        if (existing != null) {
            builder.setNeutralButton("מחיקה") { _, _ ->
                confirmDeleteEvent(existing)
            }
        }

        val dialog = builder.create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val title = dialogBinding.etEventTitle.text?.toString()?.trim().orEmpty()
                if (title.isEmpty()) {
                    Toast.makeText(requireContext(), "נא להזין כותרת לאירוע", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                if (endMinutes <= startMinutes) {
                    Toast.makeText(requireContext(), "שעת הסיום צריכה להיות אחרי שעת ההתחלה", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }

                val chosenCategory = categories[dialogBinding.spinnerCategory.selectedItemPosition]
                val chosenColor = when (dialogBinding.rgEventColor.checkedRadioButtonId) {
                    R.id.rb_pink -> "#C97896"
                    R.id.rb_blue -> "#5C91C9"
                    R.id.rb_mint -> "#4FA889"
                    else -> "#7B5EA7"
                }
                val chosenRule = repeatOptions[dialogBinding.spinnerRepeat.selectedItemPosition].first
                val daysCsv = if (chosenRule == RepeatRule.WEEKLY) {
                    dayCheckboxes.filter { it.second.isChecked }.joinToString(",") { it.first.toString() }
                        .ifEmpty { pickedDate.dayOfWeek.value.toString() }
                } else {
                    ""
                }

                val entity = CalendarEventEntity(
                    id = existing?.id ?: 0,
                    title = title,
                    dateEpochDay = pickedDate.toEpochDay(),
                    startMinutes = startMinutes,
                    endMinutes = endMinutes,
                    category = chosenCategory.name,
                    colorHex = chosenColor,
                    description = dialogBinding.etEventDesc.text?.toString()?.trim().orEmpty(),
                    repeatRule = chosenRule.name,
                    repeatDaysCsv = daysCsv,
                    repeatEndEpochDay = existing?.repeatEndEpochDay
                )

                val db = (requireActivity().application as StudyFlowApp).database
                viewLifecycleOwner.lifecycleScope.launch {
                    db.calendarEventDao().upsert(entity)
                }
                dialog.dismiss()
            }
        }
        dialog.show()
    }

    private fun confirmDeleteEvent(event: CalendarEventEntity) {
        AlertDialog.Builder(requireContext())
            .setTitle("מחיקת אירוע")
            .setMessage("למחוק את \"${event.title}\"?")
            .setNegativeButton("ביטול", null)
            .setPositiveButton("מחק") { _, _ ->
                val db = (requireActivity().application as StudyFlowApp).database
                viewLifecycleOwner.lifecycleScope.launch {
                    db.calendarEventDao().delete(event)
                }
            }
            .show()
    }

    private fun safeColor(hex: String, fallback: String): Int =
        runCatching { Color.parseColor(hex) }.getOrDefault(Color.parseColor(fallback))

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
