package il.studyflow.app.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View

/**
 * גרף עמודות מקומי וקל משקל ב-Canvas (ללא ספריות גרפים כבדות).
 * מציג דקות למידה ב-7 הימים האחרונים בעיצוב פסטלי וברור למסכים קטנים.
 */
class BarChartView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    data class BarPoint(val label: String, val value: Int)

    private var points: List<BarPoint> = emptyList()

    private val density = resources.displayMetrics.density
    private val sp = resources.displayMetrics.scaledDensity

    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#7B5EA7")
        style = Paint.Style.FILL
    }
    private val barEmptyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#EFE8F9")
        style = Paint.Style.FILL
    }
    private val axisPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#E8E0F0")
        strokeWidth = 1.5f * density
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#6B6078")
        textSize = 11f * sp
        textAlign = Paint.Align.CENTER
    }
    private val valuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#5E4487")
        textSize = 10f * sp
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }
    private val rect = RectF()

    fun setData(data: List<BarPoint>) {
        points = data
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (points.isEmpty()) return

        val padTop = 22f * density
        val padBottom = 26f * density
        val padHorizontal = 8f * density
        val chartW = (width - padHorizontal * 2).coerceAtLeast(1f)
        val chartH = (height - padTop - padBottom).coerceAtLeast(1f)
        val baseY = height - padBottom

        canvas.drawLine(padHorizontal, baseY, width - padHorizontal, baseY, axisPaint)

        val maxVal = (points.maxOfOrNull { it.value } ?: 0).coerceAtLeast(30)
        val slotW = chartW / points.size
        val barW = (slotW * 0.56f).coerceAtMost(30f * density)
        val radius = 8f * density

        points.forEachIndexed { idx, pt ->
            val cx = padHorizontal + slotW * idx + slotW / 2f
            val left = cx - barW / 2f
            val right = cx + barW / 2f

            // רקע עדין לעמודה
            rect.set(left, padTop, right, baseY)
            canvas.drawRoundRect(rect, radius, radius, barEmptyPaint)

            if (pt.value > 0) {
                val h = (pt.value.toFloat() / maxVal.toFloat()) * chartH
                val top = (baseY - h).coerceAtLeast(padTop)
                rect.set(left, top, right, baseY)
                barPaint.color = if (idx == points.lastIndex) {
                    Color.parseColor("#4FA889") // היום - מנטה
                } else {
                    Color.parseColor("#7B5EA7")
                }
                canvas.drawRoundRect(rect, radius, radius, barPaint)
                canvas.drawText(pt.value.toString(), cx, top - 5f * density, valuePaint)
            }

            canvas.drawText(pt.label, cx, height - 7f * density, labelPaint)
        }
    }
}
