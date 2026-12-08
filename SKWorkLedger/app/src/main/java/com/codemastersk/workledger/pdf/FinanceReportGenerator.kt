package com.codemastersk.workledger.pdf

import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import androidx.core.content.FileProvider
import com.codemastersk.workledger.data.FinanceReportData
import com.codemastersk.workledger.data.entity.*
import com.codemastersk.workledger.domain.BillingEngine
import com.codemastersk.workledger.domain.FinanceEngine
import com.codemastersk.workledger.domain.YearlyFinanceSummary
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Private Personal Finance Report PDF & CSV exporter.
 * Completely isolated from client-facing InvoicePdfGenerator (never touches client invoices).
 */
class FinanceReportGenerator(private val context: Context) {

    companion object {
        private const val PAGE_WIDTH = 595
        private const val PAGE_HEIGHT = 842
        private const val MARGIN_X = 44f
        private const val MARGIN_TOP = 38f
        private const val MARGIN_BOTTOM = 44f
        private const val RIGHT_X = PAGE_WIDTH - MARGIN_X

        fun buildMonthlyReportFilename(month: Int, year: Int, ext: String = "pdf"): String =
            "SK_WorkLedger_Finance_${BillingEngine.monthName(month)}_${year}.$ext"

        fun buildYearlyReportFilename(year: Int, ext: String = "pdf"): String =
            "SK_WorkLedger_Finance_Annual_${year}.$ext"
    }

    private val dateFmt = SimpleDateFormat("dd MMM yyyy", Locale.US)

    fun generateMonthlyOrRangePdf(
        report: FinanceReportData,
        settings: AppSettingsEntity,
        fileName: String,
        includeTransactionBreakdown: Boolean = true
    ): File {
        val dryDoc = PdfDocument()
        val totalPages = renderReport(dryDoc, report, settings, includeTransactionBreakdown, totalPages = 0)
        dryDoc.close()

        val doc = PdfDocument()
        renderReport(doc, report, settings, includeTransactionBreakdown, totalPages = totalPages)

        val outDir = File(context.filesDir, "finance_reports").apply { mkdirs() }
        val file = File(outDir, fileName)
        FileOutputStream(file).use { doc.writeTo(it) }
        doc.close()
        return file
    }

    private fun renderReport(
        doc: PdfDocument,
        report: FinanceReportData,
        settings: AppSettingsEntity,
        includeTransactions: Boolean,
        totalPages: Int
    ): Int {
        val sym = settings.currencySymbol.ifBlank { "₹" }
        val s = report.summary

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A"); textSize = 16.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val tagPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1E3A8A"); textSize = 13f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textAlign = Paint.Align.RIGHT
        }
        val sectionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1E3A8A"); textSize = 9f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val headerCellPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#475569"); textSize = 7.8f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#0F172A"); textSize = 9f }
        val boldPaint = Paint(bodyPaint).apply { typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD) }
        val mutedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#64748B"); textSize = 8f }
        val rightBody = Paint(bodyPaint).apply { textAlign = Paint.Align.RIGHT }
        val rightBold = Paint(boldPaint).apply { textAlign = Paint.Align.RIGHT }
        val rightHeader = Paint(headerCellPaint).apply { textAlign = Paint.Align.RIGHT }
        val linePaint = Paint().apply { color = Color.parseColor("#E2E8F0"); strokeWidth = 0.65f }
        val darkLinePaint = Paint().apply { color = Color.parseColor("#CBD5E1"); strokeWidth = 0.95f }
        val headerBg = Paint().apply { color = Color.parseColor("#F8FAFC"); style = Paint.Style.FILL }
        val bandBg = Paint().apply { color = Color.parseColor("#F1F5F9"); style = Paint.Style.FILL }

        var pageNum = 1
        var page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNum).create())
        var canvas = page.canvas
        var y = MARGIN_TOP

        fun startNewPage() {
            drawFooter(canvas, pageNum, totalPages, settings.businessName, mutedPaint, linePaint)
            doc.finishPage(page)
            pageNum++
            page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNum).create())
            canvas = page.canvas
            y = MARGIN_TOP
        }

        fun ensureSpace(needed: Float) {
            if (y + needed > PAGE_HEIGHT - MARGIN_BOTTOM) startNewPage()
        }

        // Top navy bar
        canvas.drawRect(0f, 0f, PAGE_WIDTH.toFloat(), 3.5f, Paint().apply { color = Color.parseColor("#1E3A8A") })

        // Header
        canvas.drawText(report.title, MARGIN_X, y, titlePaint)
        canvas.drawText("PRIVATE REPORT", RIGHT_X, y, tagPaint)
        y += 13f
        canvas.drawText(
            "${settings.businessName.ifBlank { "Code Master SK" }}  •  ${report.periodSubtitle}",
            MARGIN_X, y, mutedPaint
        )
        canvas.drawText("Generated: ${dateFmt.format(Date())}", RIGHT_X, y, Paint(mutedPaint).apply { textAlign = Paint.Align.RIGHT })
        y += 10f
        canvas.drawLine(MARGIN_X, y, RIGHT_X, y, darkLinePaint)
        y += 14f

        // 1. Executive Financial Summary Strip
        val surplusColor = if (s.availableSurplusPaise < 0L) Color.parseColor("#B91C1C") else Color.parseColor("#15803D")
        val surplusBgColor = if (s.availableSurplusPaise < 0L) Color.parseColor("#FEF2F2") else Color.parseColor("#F0FDF4")
        canvas.drawRoundRect(RectF(MARGIN_X, y, RIGHT_X, y + 48f), 5f, 5f, Paint().apply { color = surplusBgColor })
        canvas.drawText("AVAILABLE SURPLUS (RECORDED CASH FLOW)", MARGIN_X + 10f, y + 14f, headerCellPaint)
        canvas.drawText(
            FinanceEngine.formatSignedCurrency(s.availableSurplusPaise, sym),
            MARGIN_X + 10f, y + 34f,
            Paint(boldPaint).apply { textSize = 15.5f; color = surplusColor }
        )
        val col2X = MARGIN_X + 230f
        val col3X = MARGIN_X + 335f
        val col4X = RIGHT_X - 10f
        canvas.drawText("EARNED INCOME", col2X, y + 14f, headerCellPaint)
        canvas.drawText(BillingEngine.formatCurrency(s.totalEarnedIncomePaise, sym), col2X, y + 32f, Paint(boldPaint).apply { textSize = 11f; color = Color.parseColor("#15803D") })
        canvas.drawText("EXPENSES", col3X, y + 14f, headerCellPaint)
        canvas.drawText(BillingEngine.formatCurrency(s.totalExpensesPaise, sym), col3X, y + 32f, Paint(boldPaint).apply { textSize = 11f; color = Color.parseColor("#B45309") })
        canvas.drawText("NET SAVINGS", col4X, y + 14f, rightHeader)
        canvas.drawText(FinanceEngine.formatSignedCurrency(s.netSavingsAllocationPaise, sym), col4X, y + 32f, Paint(rightBold).apply { textSize = 11f; color = Color.parseColor("#1E3A8A") })
        y += 60f

        fun drawSimpleTableRow(left: String, mid: String, right: String, bold: Boolean = false, rightColor: Int? = null) {
            ensureSpace(17.5f)
            val lp = if (bold) boldPaint else bodyPaint
            val rp = Paint(if (bold) rightBold else rightBody).apply { if (rightColor != null) color = rightColor }
            canvas.drawText(truncate(left, 38), MARGIN_X + 5f, y + 12f, lp)
            if (mid.isNotBlank()) canvas.drawText(truncate(mid, 38), MARGIN_X + 240f, y + 12f, mutedPaint)
            canvas.drawText(right, RIGHT_X - 5f, y + 12f, rp)
            y += 17f
            canvas.drawLine(MARGIN_X, y, RIGHT_X, y, linePaint)
        }

        // 2. Income Summary
        ensureSpace(56f)
        canvas.drawText("1. INCOME SUMMARY", MARGIN_X, y, sectionPaint)
        y += 7f
        canvas.drawRect(MARGIN_X, y, RIGHT_X, y + 18f, headerBg)
        canvas.drawLine(MARGIN_X, y, RIGHT_X, y, linePaint)
        canvas.drawText("SOURCE", MARGIN_X + 5f, y + 12f, headerCellPaint)
        canvas.drawText("DETAILS", MARGIN_X + 240f, y + 12f, headerCellPaint)
        canvas.drawText("AMOUNT", RIGHT_X - 5f, y + 12f, rightHeader)
        y += 18f
        canvas.drawLine(MARGIN_X, y, RIGHT_X, y, linePaint)

        drawSimpleTableRow("Client Receipts (Earned)", "${report.clientReceipts.size} payment(s)", BillingEngine.formatCurrency(s.earnedClientIncomePaise, sym))
        if (s.confirmedReimbursementRecoveredPaise > 0L) {
            drawSimpleTableRow("Client Reimbursement Recovered", "Excluded from earned profit", BillingEngine.formatCurrency(s.confirmedReimbursementRecoveredPaise, sym))
        }
        if (s.otherIncomePaise > 0L) {
            drawSimpleTableRow("Other Recorded Income", "Manual entries", BillingEngine.formatCurrency(s.otherIncomePaise, sym))
        }
        if (s.savingsInterestIncomePaise > 0L) {
            drawSimpleTableRow("Savings Interest Received", "Confirmed interest", BillingEngine.formatCurrency(s.savingsInterestIncomePaise, sym))
        }
        canvas.drawRect(MARGIN_X, y, RIGHT_X, y + 18.5f, bandBg)
        drawSimpleTableRow("Total Earned Income", "", BillingEngine.formatCurrency(s.totalEarnedIncomePaise, sym), bold = true, rightColor = Color.parseColor("#15803D"))
        y += 12f

        // 3. Expenditure Breakdown (Personal + Business)
        ensureSpace(56f)
        canvas.drawText("2. EXPENDITURE BREAKDOWN", MARGIN_X, y, sectionPaint)
        y += 7f
        canvas.drawRect(MARGIN_X, y, RIGHT_X, y + 18f, headerBg)
        canvas.drawLine(MARGIN_X, y, RIGHT_X, y, linePaint)
        canvas.drawText("CATEGORY", MARGIN_X + 5f, y + 12f, headerCellPaint)
        canvas.drawText("SCOPE / SHARE", MARGIN_X + 240f, y + 12f, headerCellPaint)
        canvas.drawText("AMOUNT", RIGHT_X - 5f, y + 12f, rightHeader)
        y += 18f
        canvas.drawLine(MARGIN_X, y, RIGHT_X, y, linePaint)

        if (s.categoryBreakdown.isEmpty()) {
            drawSimpleTableRow("No categorized expenses recorded", "", BillingEngine.formatCurrency(0L, sym))
        } else {
            for (cat in s.categoryBreakdown) {
                val scopeLbl = FinanceCategoryType.displayLabel(cat.categoryType)
                drawSimpleTableRow(
                    cat.categoryName,
                    "$scopeLbl · ${String.format(Locale.US, "%.1f", cat.sharePercent)}%",
                    BillingEngine.formatCurrency(cat.totalPaise, sym)
                )
            }
        }
        if (s.clientPurchasesPaise > 0L) {
            drawSimpleTableRow("Client-Linked Reimbursable Purchases", "Tracked separately from personal", BillingEngine.formatCurrency(s.clientPurchasesPaise, sym))
        }
        if (s.expenseRefundsPaise > 0L) {
            drawSimpleTableRow("Expense Refunds", "Deduction", "−${BillingEngine.formatCurrency(s.expenseRefundsPaise, sym)}")
        }
        canvas.drawRect(MARGIN_X, y, RIGHT_X, y + 18.5f, bandBg)
        val expSplit = "Personal ${BillingEngine.formatCurrency(s.personalExpensesPaise, sym)} · Business ${BillingEngine.formatCurrency(s.businessExpensesPaise, sym)}"
        drawSimpleTableRow("Total Expenses", expSplit, BillingEngine.formatCurrency(s.totalExpensesPaise, sym), bold = true, rightColor = Color.parseColor("#B45309"))
        y += 12f

        // 4. Savings Contributions & Plan Progress
        val savingsTxs = report.transactions.filter {
            it.transactionType == FinanceTxType.SAVINGS_CONTRIBUTION ||
                it.transactionType == FinanceTxType.SAVINGS_WITHDRAWAL ||
                it.transactionType == FinanceTxType.SAVINGS_INTEREST
        }
        if (report.savingsProgress.isNotEmpty() || savingsTxs.isNotEmpty()) {
            ensureSpace(56f)
            canvas.drawText("3. SAVINGS PLANS & CONTRIBUTIONS", MARGIN_X, y, sectionPaint)
            y += 7f
            canvas.drawRect(MARGIN_X, y, RIGHT_X, y + 18f, headerBg)
            canvas.drawLine(MARGIN_X, y, RIGHT_X, y, linePaint)
            canvas.drawText("PLAN", MARGIN_X + 5f, y + 12f, headerCellPaint)
            canvas.drawText("PERIOD DEPOSIT / STATUS", MARGIN_X + 255f, y + 12f, headerCellPaint)
            canvas.drawText("CONFIRMED BALANCE", RIGHT_X - 5f, y + 12f, rightHeader)
            y += 18f
            canvas.drawLine(MARGIN_X, y, RIGHT_X, y, linePaint)

            for (prog in report.savingsProgress) {
                val p = prog.plan
                val detail = when {
                    prog.currentMonthTargetPaise > 0L ->
                        "${BillingEngine.formatCurrency(prog.currentMonthDepositedPaise, sym)} / ${BillingEngine.formatCurrency(prog.currentMonthTargetPaise, sym)}"
                    prog.currentMonthDepositedPaise > 0L ->
                        "Deposited ${BillingEngine.formatCurrency(prog.currentMonthDepositedPaise, sym)}"
                    else -> SavingsType.shortLabel(p.savingsType)
                }
                ensureSpace(17.5f)
                canvas.drawText(truncate("${p.name} (${SavingsType.shortLabel(p.savingsType)})", 36), MARGIN_X + 5f, y + 12f, bodyPaint)
                canvas.drawText(truncate(detail, 28), MARGIN_X + 255f, y + 12f, mutedPaint)
                canvas.drawText(BillingEngine.formatCurrency(prog.netSavedBalancePaise, sym), RIGHT_X - 5f, y + 12f, rightBold)
                y += 17f
                canvas.drawLine(MARGIN_X, y, RIGHT_X, y, linePaint)
            }
            canvas.drawRect(MARGIN_X, y, RIGHT_X, y + 18.5f, bandBg)
            drawSimpleTableRow(
                "Net Period Savings Allocation",
                s.savingsRatePercent?.let { "Savings rate: ${String.format(Locale.US, "%.1f", it)}%" } ?: "",
                FinanceEngine.formatSignedCurrency(s.netSavingsAllocationPaise, sym),
                bold = true,
                rightColor = Color.parseColor("#1E3A8A")
            )
            y += 12f
        }

        // 5. Optional Transaction Breakdown
        if (includeTransactions && (report.clientReceipts.isNotEmpty() || report.transactions.isNotEmpty())) {
            ensureSpace(56f)
            canvas.drawText("4. TRANSACTION LOG", MARGIN_X, y, sectionPaint)
            y += 7f
            fun drawTxHeader() {
                canvas.drawRect(MARGIN_X, y, RIGHT_X, y + 17.5f, headerBg)
                canvas.drawLine(MARGIN_X, y, RIGHT_X, y, linePaint)
                canvas.drawText("DATE", MARGIN_X + 5f, y + 11.5f, headerCellPaint)
                canvas.drawText("DESCRIPTION", MARGIN_X + 78f, y + 11.5f, headerCellPaint)
                canvas.drawText("TYPE", MARGIN_X + 320f, y + 11.5f, headerCellPaint)
                canvas.drawText("AMOUNT", RIGHT_X - 5f, y + 11.5f, rightHeader)
                y += 17.5f
                canvas.drawLine(MARGIN_X, y, RIGHT_X, y, linePaint)
            }
            drawTxHeader()

            data class TxRow(val dateMs: Long, val desc: String, val typeLbl: String, val amtStr: String, val colorInt: Int)
            val rows = mutableListOf<TxRow>()
            report.clientReceipts.forEach { r ->
                rows.add(TxRow(r.payment.paymentDateMillis, r.clientName, "Client Receipt", "+${BillingEngine.formatCurrency(r.grossAmountPaise, sym)}", Color.parseColor("#15803D")))
            }
            report.transactions.forEach { tx ->
                val cat = tx.categoryId?.let { report.categoriesById[it]?.name }
                val isPos = tx.transactionType == FinanceTxType.OTHER_INCOME || tx.transactionType == FinanceTxType.SAVINGS_INTEREST || tx.transactionType == FinanceTxType.EXPENSE_REFUND
                val sign = if (isPos) "+" else if (tx.transactionType == FinanceTxType.SAVINGS_WITHDRAWAL) "" else "−"
                val c = when {
                    isPos -> Color.parseColor("#15803D")
                    tx.transactionType == FinanceTxType.SAVINGS_CONTRIBUTION || tx.transactionType == FinanceTxType.SAVINGS_WITHDRAWAL -> Color.parseColor("#1E3A8A")
                    else -> Color.parseColor("#0F172A")
                }
                rows.add(
                    TxRow(
                        tx.transactionDateMillis,
                        tx.title.ifBlank { cat ?: FinanceTxType.displayLabel(tx.transactionType) },
                        cat ?: FinanceTxType.displayLabel(tx.transactionType),
                        "$sign${BillingEngine.formatCurrency(kotlin.math.abs(tx.amountPaise), sym)}",
                        c
                    )
                )
            }
            rows.sortedByDescending { it.dateMs }.forEach { r ->
                if (y + 16.5f > PAGE_HEIGHT - MARGIN_BOTTOM) {
                    startNewPage()
                    drawTxHeader()
                }
                canvas.drawText(dateFmt.format(Date(r.dateMs)), MARGIN_X + 5f, y + 11.5f, mutedPaint)
                canvas.drawText(truncate(r.desc, 36), MARGIN_X + 78f, y + 11.5f, bodyPaint)
                canvas.drawText(truncate(r.typeLbl, 20), MARGIN_X + 320f, y + 11.5f, mutedPaint)
                canvas.drawText(r.amtStr, RIGHT_X - 5f, y + 11.5f, Paint(rightBold).apply { color = r.colorInt })
                y += 16.5f
                canvas.drawLine(MARGIN_X, y, RIGHT_X, y, linePaint)
            }
        }

        drawFooter(canvas, pageNum, totalPages, settings.businessName, mutedPaint, linePaint)
        doc.finishPage(page)
        return pageNum
    }

    fun generateYearlySummaryPdf(
        yearly: YearlyFinanceSummary,
        settings: AppSettingsEntity
    ): File {
        val sym = settings.currencySymbol.ifBlank { "₹" }
        val doc = PdfDocument()
        val page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, 1).create())
        val canvas = page.canvas
        var y = MARGIN_TOP

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#0F172A"); textSize = 16.5f; typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD) }
        val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#0F172A"); textSize = 9.2f }
        val boldPaint = Paint(bodyPaint).apply { typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD) }
        val mutedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#64748B"); textSize = 8.2f }
        val headerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#475569"); textSize = 8f; typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD) }
        val rightBody = Paint(bodyPaint).apply { textAlign = Paint.Align.RIGHT }
        val rightBold = Paint(boldPaint).apply { textAlign = Paint.Align.RIGHT }
        val rightHeader = Paint(headerPaint).apply { textAlign = Paint.Align.RIGHT }
        val linePaint = Paint().apply { color = Color.parseColor("#E2E8F0"); strokeWidth = 0.7f }
        val headerBg = Paint().apply { color = Color.parseColor("#F8FAFC"); style = Paint.Style.FILL }

        canvas.drawRect(0f, 0f, PAGE_WIDTH.toFloat(), 3.5f, Paint().apply { color = Color.parseColor("#1E3A8A") })
        canvas.drawText("Annual Personal Finance Report — ${yearly.year}", MARGIN_X, y, titlePaint)
        y += 14f
        canvas.drawText("${settings.businessName.ifBlank { "Code Master SK" }}  •  Private Summary (Not for Clients)", MARGIN_X, y, mutedPaint)
        y += 16f

        canvas.drawRect(MARGIN_X, y, RIGHT_X, y + 19f, headerBg)
        canvas.drawText("MONTH", MARGIN_X + 6f, y + 12.5f, headerPaint)
        canvas.drawText("INCOME", MARGIN_X + 210f, y + 12.5f, rightHeader)
        canvas.drawText("EXPENSES", MARGIN_X + 310f, y + 12.5f, rightHeader)
        canvas.drawText("SAVINGS", MARGIN_X + 405f, y + 12.5f, rightHeader)
        canvas.drawText("SURPLUS", RIGHT_X - 6f, y + 12.5f, rightHeader)
        y += 19f
        canvas.drawLine(MARGIN_X, y, RIGHT_X, y, linePaint)

        for (m in yearly.months) {
            canvas.drawText(BillingEngine.monthName(m.month), MARGIN_X + 6f, y + 13f, bodyPaint)
            canvas.drawText(BillingEngine.formatCurrency(m.earnedIncomePaise, sym), MARGIN_X + 210f, y + 13f, rightBody)
            canvas.drawText(BillingEngine.formatCurrency(m.totalExpensesPaise, sym), MARGIN_X + 310f, y + 13f, rightBody)
            canvas.drawText(FinanceEngine.formatSignedCurrency(m.netSavingsPaise, sym), MARGIN_X + 405f, y + 13f, rightBody)
            val sc = if (m.surplusPaise < 0L) Color.parseColor("#B91C1C") else Color.parseColor("#15803D")
            canvas.drawText(FinanceEngine.formatSignedCurrency(m.surplusPaise, sym), RIGHT_X - 6f, y + 13f, Paint(rightBold).apply { color = sc })
            y += 19f
            canvas.drawLine(MARGIN_X, y, RIGHT_X, y, linePaint)
        }

        canvas.drawRect(MARGIN_X, y, RIGHT_X, y + 21f, Paint().apply { color = Color.parseColor("#F1F5F9") })
        canvas.drawText("Annual Total", MARGIN_X + 6f, y + 14f, boldPaint)
        canvas.drawText(BillingEngine.formatCurrency(yearly.totalEarnedIncomePaise, sym), MARGIN_X + 210f, y + 14f, rightBold)
        canvas.drawText(BillingEngine.formatCurrency(yearly.totalExpensesPaise, sym), MARGIN_X + 310f, y + 14f, rightBold)
        canvas.drawText(FinanceEngine.formatSignedCurrency(yearly.totalNetSavingsPaise, sym), MARGIN_X + 405f, y + 14f, rightBold)
        canvas.drawText(FinanceEngine.formatSignedCurrency(yearly.totalSurplusPaise, sym), RIGHT_X - 6f, y + 14f, rightBold)

        drawFooter(canvas, 1, 1, settings.businessName, mutedPaint, linePaint)
        doc.finishPage(page)

        val outDir = File(context.filesDir, "finance_reports").apply { mkdirs() }
        val file = File(outDir, buildYearlyReportFilename(yearly.year, "pdf"))
        FileOutputStream(file).use { doc.writeTo(it) }
        doc.close()
        return file
    }

    fun exportFinanceCsv(report: FinanceReportData, fileName: String): File {
        val outDir = File(context.filesDir, "finance_reports").apply { mkdirs() }
        val file = File(outDir, fileName)
        fun esc(s: String) = "\"${s.replace("\"", "\"\"")}\""
        val sb = StringBuilder()
        sb.appendLine("Date,Type,Category,Title,PaymentMethod,AmountINR,Notes")
        report.clientReceipts.forEach { r ->
            sb.appendLine(
                listOf(
                    dateFmt.format(Date(r.payment.paymentDateMillis)),
                    "CLIENT_RECEIPT",
                    "Client Payment",
                    r.clientName,
                    PaymentMethod.displayLabel(r.payment.method),
                    String.format(Locale.US, "%.2f", r.grossAmountPaise / 100.0),
                    r.payment.notes
                ).joinToString(",") { esc(it) }
            )
        }
        report.transactions.forEach { tx ->
            val cat = tx.categoryId?.let { report.categoriesById[it]?.name } ?: ""
            sb.appendLine(
                listOf(
                    dateFmt.format(Date(tx.transactionDateMillis)),
                    tx.transactionType,
                    cat,
                    tx.title,
                    PaymentMethod.displayLabel(tx.paymentMethod),
                    String.format(Locale.US, "%.2f", tx.amountPaise / 100.0),
                    tx.notes
                ).joinToString(",") { esc(it) }
            )
        }
        file.writeText(sb.toString(), Charsets.UTF_8)
        return file
    }

    fun shareFile(file: File, mimeType: String, title: String) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, title)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(Intent.createChooser(intent, "Share Report").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun drawFooter(canvas: Canvas, pageNum: Int, totalPages: Int, businessName: String, paint: Paint, linePaint: Paint) {
        val y = PAGE_HEIGHT - 24f
        canvas.drawLine(MARGIN_X, y - 9f, RIGHT_X, y - 9f, linePaint)
        canvas.drawText("$businessName • Private Personal Finance Report", MARGIN_X, y, paint)
        val pg = if (totalPages > 0) "Page $pageNum / $totalPages" else "Page $pageNum"
        canvas.drawText(pg, RIGHT_X, y, Paint(paint).apply { textAlign = Paint.Align.RIGHT })
    }

    private fun truncate(s: String, max: Int): String {
        val c = s.replace("\n", " ").trim()
        return if (c.length <= max) c else c.take(max - 1) + "…"
    }
}
