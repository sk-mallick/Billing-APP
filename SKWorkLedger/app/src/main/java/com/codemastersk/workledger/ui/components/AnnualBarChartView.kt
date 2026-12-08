package com.codemastersk.workledger.ui.components

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import androidx.core.content.ContextCompat
import com.codemastersk.workledger.R
import com.codemastersk.workledger.data.model.MonthSummaryRow
import com.codemastersk.workledger.domain.BillingEngine

/**
 * Lightweight offline native Canvas monthly bar chart comparing Billed vs Received amounts.
 */
class AnnualBarChartView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private var monthMap: Map<Int, MonthSummaryRow> = emptyMap()

    private val billedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.accent_primary)
        style = Paint.Style.FILL
    }
    private val receivedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.accent_success)
        style = Paint.Style.FILL
    }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.divider_subtle)
        strokeWidth = 1f * resources.displayMetrics.density
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.text_muted)
        textSize = 10f * resources.displayMetrics.scaledDensity
        textAlign = Paint.Align.CENTER
    }
    private val emptyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.text_muted)
        textSize = 13f * resources.displayMetrics.scaledDensity
        textAlign = Paint.Align.CENTER
    }

    private val barRect = RectF()

    fun setData(rows: List<MonthSummaryRow>) {
        monthMap = rows.associateBy { it.month }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val density = resources.displayMetrics.density
        val padTop = 10f * density
        val padBottom = 22f * density
        val chartHeight = h - padTop - padBottom

        val maxVal = monthMap.values.maxOfOrNull { maxOf(it.totalBilledPaise, it.paymentsReceivedPaise) } ?: 0L
        if (maxVal <= 0L) {
            canvas.drawText("No issued bills for this year", w / 2f, h / 2f, emptyPaint)
            return
        }

        // Subtle baseline & midpoint line
        val baseY = padTop + chartHeight
        canvas.drawLine(0f, baseY, w, baseY, gridPaint)
        canvas.drawLine(0f, padTop + chartHeight * 0.5f, w, padTop + chartHeight * 0.5f, gridPaint)

        val slotW = w / 12f
        val barW = (slotW * 0.30f).coerceAtLeast(3f * density)
        val gap = 2f * density
        val radius = 3f * density

        for (m in 1..12) {
            val cx = (m - 0.5f) * slotW
            val row = monthMap[m]
            if (row != null) {
                val billedH = (row.totalBilledPaise.toFloat() / maxVal.toFloat()) * chartHeight
                val recvH = (row.paymentsReceivedPaise.toFloat() / maxVal.toFloat()) * chartHeight

                if (billedH > 0f) {
                    barRect.set(cx - gap / 2f - barW, baseY - billedH.coerceAtLeast(2f * density), cx - gap / 2f, baseY)
                    canvas.drawRoundRect(barRect, radius, radius, billedPaint)
                }
                if (recvH > 0f) {
                    barRect.set(cx + gap / 2f, baseY - recvH.coerceAtLeast(2f * density), cx + gap / 2f + barW, baseY)
                    canvas.drawRoundRect(barRect, radius, radius, receivedPaint)
                }
            }
            val label = BillingEngine.monthShort(m).take(1)
            canvas.drawText(label, cx, h - 5f * density, labelPaint)
        }
    }
}
