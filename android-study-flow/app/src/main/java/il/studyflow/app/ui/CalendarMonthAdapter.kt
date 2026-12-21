package il.studyflow.app.ui

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import il.studyflow.app.R
import il.studyflow.app.databinding.ItemCalendarDayCellBinding
import il.studyflow.app.util.HebrewCalendar
import java.time.LocalDate

data class CalendarDayCell(
    val date: LocalDate?,
    val isToday: Boolean = false,
    val isSelected: Boolean = false,
    val dotColors: List<String> = emptyList()
)

class CalendarMonthAdapter(
    private val onDayClick: (LocalDate) -> Unit
) : RecyclerView.Adapter<CalendarMonthAdapter.DayViewHolder>() {

    private var cells: List<CalendarDayCell> = emptyList()

    fun submitList(newCells: List<CalendarDayCell>) {
        cells = newCells
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): DayViewHolder {
        val binding = ItemCalendarDayCellBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return DayViewHolder(binding)
    }

    override fun onBindViewHolder(holder: DayViewHolder, position: Int) {
        holder.bind(cells[position])
    }

    override fun getItemCount(): Int = cells.size

    inner class DayViewHolder(
        private val binding: ItemCalendarDayCellBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(cell: CalendarDayCell) {
            val date = cell.date
            if (date == null) {
                binding.tvDayGreg.text = ""
                binding.tvDayHeb.text = ""
                binding.dotsContainer.removeAllViews()
                binding.cellRoot.background = null
                binding.cellRoot.setOnClickListener(null)
                binding.cellRoot.isClickable = false
                return
            }

            binding.tvDayGreg.text = date.dayOfMonth.toString()
            val heb = HebrewCalendar.fromLocalDate(date)
            binding.tvDayHeb.text = HebrewCalendar.formatGematria(heb.day)

            val ctx = binding.root.context
            binding.cellRoot.background = when {
                cell.isSelected -> ContextCompat.getDrawable(ctx, R.drawable.bg_day_selected)
                cell.isToday -> ContextCompat.getDrawable(ctx, R.drawable.bg_day_today)
                else -> null
            }

            binding.dotsContainer.removeAllViews()
            val dotSizePx = (5 * ctx.resources.displayMetrics.density).toInt()
            val dotMarginPx = (1.5f * ctx.resources.displayMetrics.density).toInt()
            cell.dotColors.take(3).forEach { hex ->
                val dot = View(ctx)
                val drawable = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(runCatching { Color.parseColor(hex) }.getOrDefault(Color.parseColor("#7B5EA7")))
                }
                dot.background = drawable
                val lp = LinearLayout.LayoutParams(dotSizePx, dotSizePx).apply {
                    setMargins(dotMarginPx, 0, dotMarginPx, 0)
                }
                binding.dotsContainer.addView(dot, lp)
            }

            binding.cellRoot.isClickable = true
            binding.cellRoot.setOnClickListener { onDayClick(date) }
        }
    }
}
