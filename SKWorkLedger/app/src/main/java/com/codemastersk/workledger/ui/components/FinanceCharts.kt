package com.codemastersk.workledger.ui.components

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import androidx.core.content.ContextCompat
import com.codemastersk.workledger.R
import com.codemastersk.workledger.domain.BillingEngine
import com.codemastersk.workledger.domain.DistributionSegments
import com.codemastersk.workledger.domain.SavingsDistribution
import com.codemastersk.workledger.domain.YearlyFinanceMonthRow

/**
 * Refined Savings palette constants (charcoal-harmonious, flat, zero neon/gradients).
 */
object SavingsPalette {
    val RD_BLUE = android.graphics.Color.parseColor("#60A5FA")
    val FD_AMBER = android.graphics.Color.parseColor("#FBBF24")
    val GENERAL_EMERALD = android.graphics.Color.parseColor("#34D399")
}

/**
 * Thin horizontal segmented distribution bar for All-Time Confirmed Savings:
 *   RD (#60A5FA) | FD (#FBBF24) | General Savings (#34D399).
 * Zero-value segments are strictly hidden; empty state renders a clean charcoal track.
 */
class SavingsDistributionBarView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private var dist = SavingsDistribution(0f, 0f, 0f, 0.0, 0.0, 0.0)

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.progress_track)
        style = Paint.Style.FILL
    }
    private val rdPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = SavingsPalette.RD_BLUE; style = Paint.Style.FILL }
    private val fdPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = SavingsPalette.FD_AMBER; style = Paint.Style.FILL }
    private val genPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = SavingsPalette.GENERAL_EMERALD; style = Paint.Style.FILL }
    private val rect = RectF()
    private val clipPath = Path()

    fun setDistribution(distribution: SavingsDistribution) {
        dist = distribution
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val r = h / 2f

        rect.set(0f, 0f, w, h)
        canvas.drawRoundRect(rect, r, r, trackPaint)

        val parts = listOf(
            dist.rdRatio to rdPaint,
            dist.fdRatio to fdPaint,
            dist.generalRatio to genPaint
        ).filter { it.first > 0f }
        if (parts.isEmpty()) return

        clipPath.reset()
        clipPath.addRoundRect(rect, r, r, Path.Direction.CW)
        val saveCount = canvas.save()
        canvas.clipPath(clipPath)

        val gap = if (parts.size > 1) 2f * resources.displayMetrics.density else 0f
        val availW = (w - gap * (parts.size - 1)).coerceAtLeast(1f)
        val minSegW = 4f * resources.displayMetrics.density
        var x = 0f
        parts.forEachIndexed { idx, (ratio, paint) ->
            val segW = if (idx == parts.lastIndex) (w - x).coerceAtLeast(0f) else (availW * ratio).coerceAtLeast(minSegW)
            val right = minOf(w, x + segW)
            if (right > x) {
                rect.set(x, 0f, right, h)
                canvas.drawRect(rect, paint)
            }
            x = right + gap
        }
        canvas.restoreToCount(saveCount)
    }
}

/**
 * Compact segmented financial distribution bar:
 * Expenses (amber/red) | Savings (blue) | Remaining Surplus (green).
 * Never draws a misleading positive surplus segment when surplus is negative.
 */
class FinanceDistributionBarView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private var segments = DistributionSegments(0f, 0f, 0f, false)

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.progress_track)
        style = Paint.Style.FILL
    }
    private val expPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.accent_warning)
        style = Paint.Style.FILL
    }
    private val deficitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.accent_error)
        style = Paint.Style.FILL
    }
    private val savPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.accent_primary)
        style = Paint.Style.FILL
    }
    private val surpPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.accent_success)
        style = Paint.Style.FILL
    }
    private val rect = RectF()

    fun setSegments(seg: DistributionSegments) {
        segments = seg
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val r = h / 2f

        rect.set(0f, 0f, w, h)
        canvas.drawRoundRect(rect, r, r, trackPaint)

        val totalRatio = segments.expenseRatio + segments.savingsRatio + segments.surplusRatio
        if (totalRatio <= 0f) return

        val gap = 2f * resources.displayMetrics.density
        var x = 0f

        if (segments.expenseRatio > 0f) {
            val segW = (w * segments.expenseRatio).coerceAtLeast(h)
            rect.set(x, 0f, minOf(w, x + segW), h)
            canvas.drawRoundRect(rect, r, r, if (segments.isDeficit) deficitPaint else expPaint)
            x = minOf(w, x + segW + gap)
        }
        if (segments.savingsRatio > 0f && x < w) {
            val segW = (w * segments.savingsRatio).coerceAtLeast(h * 0.8f)
            val right = if (segments.surplusRatio <= 0f) w else minOf(w, x + segW)
            rect.set(x, 0f, right, h)
            canvas.drawRoundRect(rect, r, r, savPaint)
            x = minOf(w, right + gap)
        }
        if (!segments.isDeficit && segments.surplusRatio > 0f && x < w) {
            rect.set(x, 0f, w, h)
            canvas.drawRoundRect(rect, r, r, surpPaint)
        }
    }
}

/**
 * Clean offline grouped 12-month bar chart for Income (green), Expenses (amber), and Savings (blue).
 */
class FinanceYearlyBarChartView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private var rows: List<YearlyFinanceMonthRow> = emptyList()

    private val incomePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.accent_success)
        style = Paint.Style.FILL
    }
    private val expensePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.accent_warning)
        style = Paint.Style.FILL
    }
    private val savingsPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.accent_primary)
        style = Paint.Style.FILL
    }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.divider_subtle)
        strokeWidth = 1f * resources.displayMetrics.density
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.text_muted)
        textSize = 9.5f * resources.displayMetrics.scaledDensity
        textAlign = Paint.Align.CENTER
    }
    private val emptyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.text_muted)
        textSize = 13f * resources.displayMetrics.scaledDensity
        textAlign = Paint.Align.CENTER
    }
    private val barRect = RectF()

    fun setData(data: List<YearlyFinanceMonthRow>) {
        rows = data
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val d = resources.displayMetrics.density
        val padTop = 8f * d
        val padBottom = 20f * d
        val chartH = h - padTop - padBottom

        val maxVal = rows.maxOfOrNull {
            maxOf(it.earnedIncomePaise.coerceAtLeast(0L), it.totalExpensesPaise.coerceAtLeast(0L), it.netSavingsPaise.coerceAtLeast(0L))
        } ?: 0L

        if (maxVal <= 0L) {
            canvas.drawText("No financial activity recorded for this year", w / 2f, h / 2f, emptyPaint)
            return
        }

        val baseY = padTop + chartH
        canvas.drawLine(0f, baseY, w, baseY, gridPaint)
        canvas.drawLine(0f, padTop + chartH * 0.5f, w, padTop + chartH * 0.5f, gridPaint)

        val map = rows.associateBy { it.month }
        val slotW = w / 12f
        val barW = (slotW * 0.23f).coerceAtLeast(2.5f * d)
        val gap = 1.5f * d
        val radius = 2.5f * d

        for (m in 1..12) {
            val cx = (m - 0.5f) * slotW
            val r = map[m]
            if (r != null) {
                val incH = (r.earnedIncomePaise.coerceAtLeast(0L).toFloat() / maxVal) * chartH
                val expH = (r.totalExpensesPaise.coerceAtLeast(0L).toFloat() / maxVal) * chartH
                val savH = (r.netSavingsPaise.coerceAtLeast(0L).toFloat() / maxVal) * chartH

                val x1 = cx - barW * 1.5f - gap
                val x2 = cx - barW * 0.5f
                val x3 = cx + barW * 0.5f + gap

                if (incH > 0f) {
                    barRect.set(x1, baseY - incH.coerceAtLeast(2f * d), x1 + barW, baseY)
                    canvas.drawRoundRect(barRect, radius, radius, incomePaint)
                }
                if (expH > 0f) {
                    barRect.set(x2, baseY - expH.coerceAtLeast(2f * d), x2 + barW, baseY)
                    canvas.drawRoundRect(barRect, radius, radius, expensePaint)
                }
                if (savH > 0f) {
                    barRect.set(x3, baseY - savH.coerceAtLeast(2f * d), x3 + barW, baseY)
                    canvas.drawRoundRect(barRect, radius, radius, savingsPaint)
                }
            }
            canvas.drawText(BillingEngine.monthShort(m).take(1), cx, h - 4f * d, labelPaint)
        }
    }
}
