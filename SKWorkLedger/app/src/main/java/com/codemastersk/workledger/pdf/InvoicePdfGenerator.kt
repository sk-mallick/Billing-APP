package com.codemastersk.workledger.pdf

import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import androidx.core.content.FileProvider
import com.codemastersk.workledger.data.entity.*
import com.codemastersk.workledger.data.model.AnnualSummary
import com.codemastersk.workledger.data.model.BillWithDetails
import com.codemastersk.workledger.domain.BillingEngine
import com.codemastersk.workledger.domain.InvoiceDisplayHelper
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class InvoicePdfGenerator(private val context: Context) {

    companion object {
        // A4 in PostScript points (72 dpi): 595 x 842; clean 15.5mm horizontal margins = 44pt
        private const val PAGE_WIDTH = 595
        private const val PAGE_HEIGHT = 842
        private const val MARGIN_X = 44f
        private const val MARGIN_TOP = 38f
        private const val MARGIN_BOTTOM = 44f
        private const val RIGHT_X = PAGE_WIDTH - MARGIN_X
    }

    private val dateFmt = SimpleDateFormat("dd MMM yyyy", Locale.US)

    fun generateInvoicePdf(
        details: BillWithDetails,
        settings: AppSettingsEntity,
        templateOverride: String? = null,
        docType: String = DocumentType.MONTHLY_INVOICE,
        options: com.codemastersk.workledger.data.model.DocumentOptions = com.codemastersk.workledger.data.model.DocumentOptions()
    ): File {
        val compact = (templateOverride ?: settings.invoiceTemplate) == InvoiceTemplate.COMPACT
        // Pass 1: dry-run to determine exact total page count for "Page X / Y" footers
        val dryDoc = PdfDocument()
        val totalPages = renderInvoiceDocument(dryDoc, details, settings, compact, docType, options, totalPages = 0)
        dryDoc.close()

        // Pass 2: final render with accurate Page X / Y numbering
        val doc = PdfDocument()
        renderInvoiceDocument(doc, details, settings, compact, docType, options, totalPages = totalPages)

        val outDir = File(context.filesDir, "invoices").apply { mkdirs() }
        val fileName = InvoiceDisplayHelper.buildDocumentFilename(
            clientName = details.client.name,
            billingMonth = details.bill.billingMonth,
            billingYear = details.bill.billingYear,
            docType = docType
        )
        val file = File(outDir, fileName)
        FileOutputStream(file).use { doc.writeTo(it) }
        doc.close()
        return file
    }

    private fun renderInvoiceDocument(
        doc: PdfDocument,
        details: BillWithDetails,
        settings: AppSettingsEntity,
        compact: Boolean,
        docType: String,
        options: com.codemastersk.workledger.data.model.DocumentOptions,
        totalPages: Int
    ): Int {
        val sym = settings.currencySymbol.ifBlank { "₹" }
        val gson = com.google.gson.Gson()

        val brandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A")
            textSize = if (compact) 15f else 16.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val invoiceTitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1E3A8A")
            textSize = if (compact) 14f else 15.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textAlign = Paint.Align.RIGHT
        }
        val sectionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1E3A8A")
            textSize = 9f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val headerCellPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#475569")
            textSize = 7.8f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A")
            textSize = if (compact) 8.6f else 9.1f
        }
        val bodyBoldPaint = Paint(bodyPaint).apply {
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val mutedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#64748B")
            textSize = 8f
        }
        val linePaint = Paint().apply {
            color = Color.parseColor("#E2E8F0")
            strokeWidth = 0.65f
        }
        val darkLinePaint = Paint().apply {
            color = Color.parseColor("#CBD5E1")
            strokeWidth = 0.95f
        }
        val headerBgPaint = Paint().apply {
            color = Color.parseColor("#F8FAFC")
            style = Paint.Style.FILL
        }
        val topicBandPaint = Paint().apply {
            color = Color.parseColor("#F1F5F9")
            style = Paint.Style.FILL
        }

        var pageNum = 1
        var page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNum).create())
        var canvas = page.canvas
        var y = MARGIN_TOP

        fun startNewPage(repeatTableHeader: Boolean = false) {
            drawFooter(canvas, pageNum, totalPages, settings.businessName, mutedPaint, linePaint)
            doc.finishPage(page)
            pageNum++
            page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNum).create())
            canvas = page.canvas
            y = MARGIN_TOP
            if (repeatTableHeader) {
                y = drawBillingTableHeader(canvas, y, headerBgPaint, headerCellPaint, linePaint)
            }
        }

        fun ensureSpace(needed: Float, repeatTableHeader: Boolean = false) {
            if (y + needed > PAGE_HEIGHT - MARGIN_BOTTOM) {
                startNewPage(repeatTableHeader)
            }
        }

        val isPaymentStatement = docType == DocumentType.PAYMENT_STATEMENT
        val isWorkReportOnly = docType == DocumentType.DETAILED_WORK_REPORT
        val docHeading = when (docType) {
            DocumentType.PAYMENT_STATEMENT -> "PAYMENT STATEMENT"
            DocumentType.DETAILED_WORK_REPORT -> "WORK REPORT"
            else -> "INVOICE"
        }

        // Top crisp navy accent strip
        canvas.drawRect(0f, 0f, PAGE_WIDTH.toFloat(), 3.5f, Paint().apply { color = Color.parseColor("#1E3A8A") })

        // Compact 2-Column Executive Header
        drawGeometricLogo(canvas, MARGIN_X, y - 13f, 22f)
        val textLeftX = MARGIN_X + 29f
        canvas.drawText(settings.businessName.ifBlank { "Code Master SK" }, textLeftX, y, brandPaint)
        canvas.drawText(docHeading, RIGHT_X, y, invoiceTitlePaint)
        y += 12.5f

        val rightMeta = Paint(mutedPaint).apply { textAlign = Paint.Align.RIGHT }
        val rightMetaBold = Paint(bodyBoldPaint).apply { textAlign = Paint.Align.RIGHT; textSize = 8.8f }

        if (options.includeBusinessContact) {
            val contactParts = listOfNotNull(
                settings.businessPhone.takeIf { it.isNotBlank() },
                settings.businessEmail.takeIf { it.isNotBlank() },
                settings.businessAddress.takeIf { it.isNotBlank() }?.let { truncate(it, 36) }
            ).joinToString("  •  ")
            if (contactParts.isNotBlank()) {
                canvas.drawText(truncate(contactParts, 72), textLeftX, y, mutedPaint)
            }
        }
        canvas.drawText(details.bill.invoiceNumber, RIGHT_X, y, rightMetaBold)
        y += 10f
        canvas.drawLine(MARGIN_X, y, RIGHT_X, y, darkLinePaint)
        y += 13f

        // Metadata Strip: Left = BILL TO + Client | Right = Issue Date, Billing Period, Status Pill
        val nowMillis = System.currentTimeMillis()
        val isOverdue = details.bill.dueDateMillis != null &&
            details.bill.dueDateMillis < nowMillis &&
            details.remainingBalancePaise > 0L &&
            details.bill.status != BillStatus.DRAFT &&
            details.bill.status != BillStatus.CANCELLED
        val issueMillis = details.bill.issueDateMillis ?: details.bill.finalizedAt ?: details.bill.updatedAt

        val metaTopY = y
        canvas.drawText("BILL TO", MARGIN_X, y, headerCellPaint)
        val periodAndIssue = buildString {
            append("Issue Date: ${dateFmt.format(Date(issueMillis))}")
            append("   •   Period: ${BillingEngine.periodLabel(details.bill.billingMonth, details.bill.billingYear)}")
        }
        canvas.drawText(periodAndIssue, RIGHT_X, y, rightMeta)
        y += 14f

        canvas.drawText(details.client.name, MARGIN_X, y, Paint(bodyBoldPaint).apply { textSize = 11.2f })

        val displayStatus = if (isOverdue) "OVERDUE" else BillStatus.displayLabel(details.bill.status).uppercase(Locale.US)
        val (badgeTextColor, badgeBgColor) = when {
            isOverdue -> Color.parseColor("#B91C1C") to Color.parseColor("#FEE2E2")
            details.bill.status == BillStatus.PAID -> Color.parseColor("#15803D") to Color.parseColor("#DCFCE7")
            details.bill.status == BillStatus.PARTIALLY_PAID -> Color.parseColor("#B45309") to Color.parseColor("#FEF3C7")
            details.bill.status == BillStatus.UNPAID -> Color.parseColor("#B91C1C") to Color.parseColor("#FEE2E2")
            else -> Color.parseColor("#475569") to Color.parseColor("#F1F5F9")
        }
        val badgeTextPaint = Paint(bodyBoldPaint).apply {
            textSize = 8f
            color = badgeTextColor
            textAlign = Paint.Align.RIGHT
        }
        val badgeW = badgeTextPaint.measureText(displayStatus) + 14f
        canvas.drawRoundRect(
            RectF(RIGHT_X - badgeW, y - 9.5f, RIGHT_X, y + 3.5f),
            4f, 4f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply { color = badgeBgColor }
        )
        canvas.drawText(displayStatus, RIGHT_X - 7f, y - 0.5f, badgeTextPaint)
        if (details.bill.dueDateMillis != null && details.remainingBalancePaise > 0L) {
            canvas.drawText("Due: ${dateFmt.format(Date(details.bill.dueDateMillis))}", RIGHT_X - badgeW - 10f, y - 0.5f, rightMeta)
        } else if (isPaymentStatement) {
            canvas.drawText("Statement: ${dateFmt.format(Date(nowMillis))}", RIGHT_X - badgeW - 10f, y - 0.5f, rightMeta)
        }
        y += 11f

        val clientContact = listOfNotNull(
            details.client.contactPerson.takeIf { it.isNotBlank() },
            details.client.phone.takeIf { it.isNotBlank() },
            details.client.email.takeIf { it.isNotBlank() }
        ).joinToString("  •  ")
        if (clientContact.isNotBlank()) {
            canvas.drawText(clientContact, MARGIN_X, y + 1f, mutedPaint)
            y += 11f
        }
        if (details.client.address.isNotBlank()) {
            canvas.drawText(truncate(details.client.address, 78), MARGIN_X, y + 1f, mutedPaint)
            y += 11f
        }
        y = maxOf(y + 8f, metaTopY + 34f)

        // Strictly exclude unconfirmed draft items from every invoice & report
        val confirmedItems = details.items.filter { !BillingEngine.isUnconfirmedDraftItem(it) }
        val billedItems = confirmedItems.filter { it.amountPaise > 0L }
        val reimbExpenses = details.expenses.filter { it.isReimbursable && it.totalPaise > 0L }

        val qPairs = confirmedItems.mapNotNull { item ->
            InvoiceDisplayHelper.parseQuestionWork(item, gson)?.let { q ->
                val (calc, sum) = com.codemastersk.workledger.domain.StructuredBillingEngine.evaluateQuestionWork(q)
                Triple(item, calc, sum)
            }
        }
        val otherBilledItems = billedItems.filter { InvoiceDisplayHelper.parseQuestionWork(it, gson) == null }

        val rightBodyP = Paint(bodyPaint).apply { textAlign = Paint.Align.RIGHT }
        val rightBoldP = Paint(bodyBoldPaint).apply { textAlign = Paint.Align.RIGHT }
        val rightMutedP = Paint(mutedPaint).apply { textAlign = Paint.Align.RIGHT }
        val rightHeaderP = Paint(headerCellPaint).apply { textAlign = Paint.Align.RIGHT }

        // Determine if the dynamic Consolidated Service Charge Matrix fits cleanly (1..4 topics, names fit within column width)
        val usableW = RIGHT_X - MARGIN_X
        val labelColW = 200f
        val amountColW = 78f
        val matrixAreaW = usableW - labelColW - amountColW
        val useConsolidatedMatrix = !isWorkReportOnly &&
            qPairs.size in 1..4 &&
            qPairs.all { (_, q, _) ->
                val topicColW = matrixAreaW / qPairs.size
                headerCellPaint.measureText(q.topic.ifBlank { "Topic" }.uppercase(Locale.US)) <= topicColW - 6f
            }

        var summaryAlreadyIncludedInMatrix = false

        // 1. Service Charges Section (Consolidated Matrix for 1..4 structured topics OR standard clean 4-column table)
        if (billedItems.isNotEmpty() && !isWorkReportOnly) {
            if (useConsolidatedMatrix) {
                ensureSpace(64f)
                canvas.drawText("SERVICE CHARGES SUMMARY", MARGIN_X, y, sectionPaint)
                y += 7f

                val topicColW = matrixAreaW / qPairs.size
                fun topicRightX(idx: Int): Float = MARGIN_X + labelColW + topicColW * (idx + 1) - 4f

                // Header bar
                canvas.drawRect(MARGIN_X, y, RIGHT_X, y + 19f, headerBgPaint)
                canvas.drawLine(MARGIN_X, y, RIGHT_X, y, linePaint)
                canvas.drawText("SERVICE / RATE", MARGIN_X + 5f, y + 12.5f, headerCellPaint)
                qPairs.forEachIndexed { idx, (_, q, _) ->
                    val colTitle = q.topic.ifBlank { "Topic ${idx + 1}" }.uppercase(Locale.US)
                    canvas.drawText(colTitle, topicRightX(idx), y + 12.5f, rightHeaderP)
                }
                canvas.drawText("AMOUNT", RIGHT_X - 5f, y + 12.5f, rightHeaderP)
                y += 19f
                canvas.drawLine(MARGIN_X, y, RIGHT_X, y, linePaint)

                fun drawMatrixRow(
                    title: String,
                    rateHint: String,
                    perTopicAmounts: List<Long?>,
                    rowTotalPaise: Long
                ) {
                    val rowH = 19f
                    ensureSpace(rowH)
                    canvas.drawText(title, MARGIN_X + 5f, y + 12.5f, bodyBoldPaint)
                    if (rateHint.isNotBlank()) {
                        val titleW = bodyBoldPaint.measureText(title)
                        canvas.drawText("  $rateHint", MARGIN_X + 5f + titleW, y + 12.5f, mutedPaint)
                    }
                    perTopicAmounts.forEachIndexed { idx, amt ->
                        val txt = if (amt != null && amt > 0L) BillingEngine.formatCurrency(amt, sym) else "—"
                        val p = if (amt != null && amt > 0L) rightBodyP else rightMutedP
                        canvas.drawText(txt, topicRightX(idx), y + 12.5f, p)
                    }
                    canvas.drawText(BillingEngine.formatCurrency(rowTotalPaise, sym), RIGHT_X - 5f, y + 12.5f, rightBoldP)
                    y += rowH
                    canvas.drawLine(MARGIN_X, y, RIGHT_X, y, linePaint)
                }

                // Dynamic component rows (strictly omitted when zero across all topics)
                val totQTyping = qPairs.sumOf { it.third.questionTypingAmountPaise }
                if (totQTyping > 0L) {
                    val distinctRates = qPairs.map { it.second.questionRatePaise }.distinct()
                    val rateHint = if (distinctRates.size == 1) "${BillingEngine.formatCurrency(distinctRates.first(), sym)}/qn" else "Per question"
                    drawMatrixRow("Question typing", rateHint, qPairs.map { it.third.questionTypingAmountPaise }, totQTyping)
                }

                val totTeacher = qPairs.sumOf { it.third.teacherPortalAmountPaise }
                if (options.includeTeacherPortal && totTeacher > 0L) {
                    val distinctRates = qPairs.map { it.second.teacherPortalRatePaise }.distinct()
                    val rateHint = if (distinctRates.size == 1) "${BillingEngine.formatCurrency(distinctRates.first(), sym)}/level" else "Per level"
                    drawMatrixRow("Teacher Portal", rateHint, qPairs.map { it.third.teacherPortalAmountPaise }, totTeacher)
                }

                val totStudent = qPairs.sumOf { it.third.studentPortalAmountPaise }
                if (options.includeStudentPortal && totStudent > 0L) {
                    val distinctRates = qPairs.map { it.second.studentPortalRatePaise }.distinct()
                    val rateHint = if (distinctRates.size == 1) "${BillingEngine.formatCurrency(distinctRates.first(), sym)}/topic" else "Per topic"
                    drawMatrixRow("Student Portal", rateHint, qPairs.map { it.third.studentPortalAmountPaise }, totStudent)
                }

                val totPdf = qPairs.sumOf { it.third.pdfPrepAmountPaise }
                if (options.includePdfPages && totPdf > 0L) {
                    val distinctRates = qPairs.map { it.second.pdfPageRatePaise }.distinct()
                    val rateHint = if (distinctRates.size == 1) "${BillingEngine.formatCurrency(distinctRates.first(), sym)}/page" else "Per page"
                    drawMatrixRow("PDF preparation", rateHint, qPairs.map { it.third.pdfPrepAmountPaise }, totPdf)
                }

                val totPrint = qPairs.sumOf { it.third.printingAmountPaise }
                if (totPrint > 0L) {
                    val distinctRates = qPairs.map { it.second.printingRatePaise }.distinct()
                    val rateHint = if (distinctRates.size == 1) "${BillingEngine.formatCurrency(distinctRates.first(), sym)}/page" else "Per page"
                    drawMatrixRow("Printing", rateHint, qPairs.map { it.third.printingAmountPaise }, totPrint)
                }

                // Append other non-question services (e.g. Working hours 30 hr 25 min × ₹60/hr) directly in the matrix
                for (other in otherBilledItems) {
                    val title = InvoiceDisplayHelper.resolveServiceTitle(other, gson)
                    val (basisStr, rateStr) = InvoiceDisplayHelper.resolveTableBasisAndRate(other, gson, sym)
                    val hint = when (other.billingType) {
                        BillingType.HOURLY -> "$basisStr × $rateStr"
                        BillingType.FIXED_AMOUNT -> if (other.section == ItemSection.PROJECT) "Fixed project" else "Fixed"
                        BillingType.MONTHLY_PACKAGE -> "Monthly package"
                        else -> "$basisStr × $rateStr"
                    }
                    val rowH = if (bodyBoldPaint.measureText(title) + mutedPaint.measureText("  $hint") > labelColW - 8f) 26f else 19f
                    ensureSpace(rowH)
                    if (rowH > 20f) {
                        canvas.drawText(truncate(title, 34), MARGIN_X + 5f, y + 11f, bodyBoldPaint)
                        canvas.drawText(truncate(hint, 38), MARGIN_X + 5f, y + 21.5f, mutedPaint)
                    } else {
                        canvas.drawText(title, MARGIN_X + 5f, y + 12.5f, bodyBoldPaint)
                        canvas.drawText("  $hint", MARGIN_X + 5f + bodyBoldPaint.measureText(title), y + 12.5f, mutedPaint)
                    }
                    val dashY = if (rowH > 20f) y + 14.5f else y + 12.5f
                    qPairs.indices.forEach { idx -> canvas.drawText("—", topicRightX(idx), dashY, rightMutedP) }
                    canvas.drawText(BillingEngine.formatCurrency(other.amountPaise, sym), RIGHT_X - 5f, dashY, rightBoldP)
                    y += rowH
                    canvas.drawLine(MARGIN_X, y, RIGHT_X, y, linePaint)
                }

                // Matrix Footer Total Row
                val simpleSingleSummary = reimbExpenses.isEmpty() &&
                    details.bill.discountPaise == 0L &&
                    details.bill.adjustmentPaise == 0L &&
                    details.bill.taxPaise == 0L &&
                    (!options.showPreviousOutstanding || details.previousOutstandingPaise == 0L)
                val totalLabel = if (simpleSingleSummary) "Invoice Total" else "Services Subtotal"
                val totalAmount = if (simpleSingleSummary) details.bill.totalAmountPaise else (details.bill.serviceSubtotalPaise + details.bill.projectSubtotalPaise)
                ensureSpace(22f)
                canvas.drawRect(MARGIN_X, y, RIGHT_X, y + 21f, topicBandPaint)
                canvas.drawText(totalLabel, MARGIN_X + 5f, y + 14f, Paint(bodyBoldPaint).apply { textSize = 9.8f })
                qPairs.forEachIndexed { idx, (_, _, sum) ->
                    canvas.drawText(BillingEngine.formatCurrency(sum.totalAmountPaise, sym), topicRightX(idx), y + 14f, rightBoldP)
                }
                canvas.drawText(
                    BillingEngine.formatCurrency(totalAmount, sym),
                    RIGHT_X - 5f, y + 14f,
                    Paint(bodyBoldPaint).apply { textSize = 10.2f; color = Color.parseColor("#1E3A8A"); textAlign = Paint.Align.RIGHT }
                )
                y += 21f
                canvas.drawLine(MARGIN_X, y, RIGHT_X, y, darkLinePaint)
                y += 14f
                if (simpleSingleSummary) summaryAlreadyIncludedInMatrix = true
            } else {
                // Standard 4-column table (BioPoint, RNDC, or >4 question topics)
                ensureSpace(54f)
                canvas.drawText("PROFESSIONAL SERVICES", MARGIN_X, y, sectionPaint)
                y += 7f
                y = drawBillingTableHeader(canvas, y, headerBgPaint, headerCellPaint, linePaint)

                for (item in billedItems) {
                    val resolvedTitle = InvoiceDisplayHelper.resolveServiceTitle(item, gson)
                    val bp = InvoiceDisplayHelper.parseBioPoint(item, gson)
                    val lines = wrapText(resolvedTitle, bodyBoldPaint, 245f)

                    val secondaryLines = mutableListOf<String>()
                    if (bp != null && options.includeInstituteAndClass) {
                        secondaryLines.add(InvoiceDisplayHelper.resolveBioPointContextLabel(bp))
                    }
                    if (!compact && options.includeWorkDescriptions && item.description.isNotBlank()) {
                        secondaryLines.addAll(wrapText(item.description, mutedPaint, 245f))
                    }
                    val bpComponents = if (bp != null && !compact && options.includePricingComponents) {
                        InvoiceDisplayHelper.resolveBioPointComponents(bp, sym)
                    } else emptyList()

                    val compBlockH = if (bpComponents.isNotEmpty()) bpComponents.size * 11.5f + 2f else 0f
                    val rowH = maxOf(22f, lines.size * 12.5f + secondaryLines.size * 10.5f + compBlockH + 8f)
                    ensureSpace(rowH, repeatTableHeader = true)

                    var ly = y + 12.5f
                    lines.forEach { ln -> canvas.drawText(ln, MARGIN_X + 4f, ly, bodyBoldPaint); ly += 12.5f }
                    secondaryLines.forEach { ln -> canvas.drawText(ln, MARGIN_X + 4f, ly, mutedPaint); ly += 10.5f }

                    val (basisStr, rateStr) = InvoiceDisplayHelper.resolveTableBasisAndRate(item, gson, sym)
                    canvas.drawText(basisStr, MARGIN_X + 340f, y + 12.5f, rightBodyP)
                    canvas.drawText(rateStr, MARGIN_X + 418f, y + 12.5f, rightMutedP)
                    canvas.drawText(BillingEngine.formatCurrency(item.amountPaise, sym), RIGHT_X - 4f, y + 12.5f, rightBoldP)

                    if (bpComponents.isNotEmpty()) {
                        ly += 2f
                        bpComponents.forEach { comp ->
                            canvas.drawText("  • ${comp.label}", MARGIN_X + 8f, ly, mutedPaint)
                            canvas.drawText(comp.quantityText, MARGIN_X + 340f, ly, rightMutedP)
                            canvas.drawText(comp.rateText, MARGIN_X + 418f, ly, rightMutedP)
                            canvas.drawText(BillingEngine.formatCurrency(comp.amountPaise, sym), RIGHT_X - 4f, ly, rightMutedP)
                            ly += 11.5f
                        }
                    }

                    y += rowH
                    canvas.drawLine(MARGIN_X, y, RIGHT_X, y, linePaint)
                }
                y += 14f
            }
        }

        // 2. Reimbursable Expenses Table (strictly excludes non-reimbursable expenses)
        if (options.includeExpenses && reimbExpenses.isNotEmpty() && !isWorkReportOnly) {
            ensureSpace(52f)
            canvas.drawText("REIMBURSABLE EXPENSES", MARGIN_X, y, sectionPaint)
            y += 7f
            y = drawBillingTableHeader(canvas, y, headerBgPaint, headerCellPaint, linePaint)

            for (exp in reimbExpenses) {
                val lines = wrapText(exp.itemName, bodyPaint, 245f)
                val dateSub = if (!compact && options.includePurchaseDates && exp.purchaseDateMillis != null) {
                    "Purchased ${dateFmt.format(Date(exp.purchaseDateMillis))}"
                } else ""
                val rowH = maxOf(20f, lines.size * 12f + (if (dateSub.isNotBlank()) 10.5f else 0f) + 8f)
                ensureSpace(rowH, repeatTableHeader = true)

                var ly = y + 12.5f
                lines.forEach { ln -> canvas.drawText(ln, MARGIN_X + 4f, ly, bodyPaint); ly += 12f }
                if (dateSub.isNotBlank()) {
                    canvas.drawText(dateSub, MARGIN_X + 4f, ly, mutedPaint)
                }

                val qtyUnit = "${BillingEngine.formatQuantity(exp.quantity)} ${if (exp.quantity == 1.0) "unit" else "units"}"
                canvas.drawText(qtyUnit, MARGIN_X + 340f, y + 12.5f, rightBodyP)
                canvas.drawText(BillingEngine.formatCurrency(exp.unitPricePaise, sym), MARGIN_X + 418f, y + 12.5f, rightMutedP)
                canvas.drawText(BillingEngine.formatCurrency(exp.totalPaise, sym), RIGHT_X - 4f, y + 12.5f, rightBoldP)

                y += rowH
                canvas.drawLine(MARGIN_X, y, RIGHT_X, y, linePaint)
            }
            y += 14f
        }

        // 3. Consolidated Work Breakdown (Question Bank Delivery Table / BioPoint / RNDC)
        val showWorkBreakdown = options.includeWorkBreakdown && !compact &&
            (docType == DocumentType.MONTHLY_INVOICE || docType == DocumentType.DETAILED_WORK_REPORT || docType == DocumentType.COMBINED_INVOICE_REPORT || docType == DocumentType.PAYMENT_STATEMENT)
        if (showWorkBreakdown) {
            // 3A. Consolidated Question Bank Delivery Table (single compact table across all topics & levels)
            if (qPairs.isNotEmpty()) {
                data class DeliveryRow(
                    val topicLabel: String,
                    val isFirstInTopic: Boolean,
                    val levelLabel: String,
                    val sets: Int,
                    val questions: Int,
                    val pdfPages: Int,
                    val teacherPortal: Boolean
                )
                val deliveryRows = mutableListOf<DeliveryRow>()
                var grandSets = 0
                var grandQns = 0
                var grandPages = 0
                var anyTeacherPortal = false
                var allTeacherPortal = true
                val installedLevelNames = linkedSetOf<String>()

                for ((_, calc, sum) in qPairs) {
                    val tLabel = if (options.includeSubjectAndTopic && calc.subject.isNotBlank() && !calc.topic.contains(calc.subject, ignoreCase = true)) {
                        "${calc.topic} (${calc.subject})"
                    } else {
                        calc.topic.ifBlank { "Topic" }
                    }
                    if (calc.entryFormat == BillingTemplate.LEVEL_BASED && options.includeLevelDetails) {
                        val activeLevels = calc.levels.filter { it.questions > 0 || it.sets > 0 || it.pdfPages > 0 || it.teacherPortalInstalled }
                        activeLevels.forEachIndexed { idx, lv ->
                            deliveryRows.add(
                                DeliveryRow(
                                    topicLabel = tLabel,
                                    isFirstInTopic = idx == 0,
                                    levelLabel = lv.levelName,
                                    sets = lv.sets,
                                    questions = lv.questions,
                                    pdfPages = lv.pdfPages,
                                    teacherPortal = lv.teacherPortalInstalled
                                )
                            )
                            grandSets += lv.sets
                            grandQns += lv.questions
                            grandPages += lv.pdfPages
                            if (lv.teacherPortalInstalled) {
                                anyTeacherPortal = true
                                installedLevelNames.add(lv.levelName)
                            } else {
                                allTeacherPortal = false
                            }
                        }
                    } else {
                        deliveryRows.add(
                            DeliveryRow(
                                topicLabel = tLabel,
                                isFirstInTopic = true,
                                levelLabel = "All",
                                sets = sum.totalSets,
                                questions = sum.totalQuestions,
                                pdfPages = sum.totalPdfPages,
                                teacherPortal = calc.teacherPortalQty > 0
                            )
                        )
                        grandSets += sum.totalSets
                        grandQns += sum.totalQuestions
                        grandPages += sum.totalPdfPages
                        if (calc.teacherPortalQty > 0) anyTeacherPortal = true else allTeacherPortal = false
                    }
                }

                if (deliveryRows.isNotEmpty()) {
                    // Show dedicated TP column ONLY if Teacher Portal status varies across rows
                    val showTpColumn = options.includeTeacherPortal && anyTeacherPortal && !allTeacherPortal
                    val tpColX = RIGHT_X - 5f
                    val pagesColX = if (showTpColumn) RIGHT_X - 48f else RIGHT_X - 5f
                    val qnsColX = pagesColX - 78f
                    val setsColX = qnsColX - 76f
                    val levelColX = MARGIN_X + 148f

                    fun drawDeliveryHeader() {
                        canvas.drawRect(MARGIN_X, y, RIGHT_X, y + 18f, headerBgPaint)
                        canvas.drawLine(MARGIN_X, y, RIGHT_X, y, linePaint)
                        canvas.drawText("TOPIC", MARGIN_X + 5f, y + 12f, headerCellPaint)
                        canvas.drawText("LEVEL", levelColX, y + 12f, headerCellPaint)
                        if (options.includeSets) canvas.drawText("SETS", setsColX, y + 12f, rightHeaderP)
                        if (options.includeQuestions) canvas.drawText("QUESTIONS", qnsColX, y + 12f, rightHeaderP)
                        if (options.includePdfPages) canvas.drawText("PDF PAGES", pagesColX, y + 12f, rightHeaderP)
                        if (showTpColumn) canvas.drawText("TP", tpColX, y + 12f, rightHeaderP)
                        y += 18f
                        canvas.drawLine(MARGIN_X, y, RIGHT_X, y, linePaint)
                    }

                    ensureSpace(56f)
                    canvas.drawText("QUESTION BANK DELIVERY BREAKDOWN", MARGIN_X, y, sectionPaint)
                    y += 7f
                    drawDeliveryHeader()

                    deliveryRows.forEachIndexed { idx, row ->
                        if (y + 16.5f > PAGE_HEIGHT - MARGIN_BOTTOM) {
                            startNewPage(repeatTableHeader = false)
                            drawDeliveryHeader()
                        }
                        if (row.isFirstInTopic && idx > 0) {
                            canvas.drawLine(MARGIN_X, y, RIGHT_X, y, darkLinePaint)
                        }
                        if (row.isFirstInTopic) {
                            canvas.drawText(truncate(row.topicLabel, 24), MARGIN_X + 5f, y + 11.5f, bodyBoldPaint)
                        }
                        canvas.drawText(row.levelLabel, levelColX, y + 11.5f, bodyPaint)
                        if (options.includeSets) canvas.drawText(formatInt(row.sets), setsColX, y + 11.5f, rightBodyP)
                        if (options.includeQuestions) canvas.drawText(formatInt(row.questions), qnsColX, y + 11.5f, rightBodyP)
                        if (options.includePdfPages) canvas.drawText(formatInt(row.pdfPages), pagesColX, y + 11.5f, rightBodyP)
                        if (showTpColumn) canvas.drawText(if (row.teacherPortal) "Yes" else "—", tpColX, y + 11.5f, if (row.teacherPortal) rightBodyP else rightMutedP)
                        y += 16.5f
                        canvas.drawLine(MARGIN_X, y, RIGHT_X, y, linePaint)
                    }

                    // Bold Total Row
                    ensureSpace(28f)
                    canvas.drawRect(MARGIN_X, y, RIGHT_X, y + 18.5f, topicBandPaint)
                    canvas.drawText("Total (${qPairs.size} ${if (qPairs.size == 1) "topic" else "topics"})", MARGIN_X + 5f, y + 12.5f, bodyBoldPaint)
                    if (options.includeSets) canvas.drawText(formatInt(grandSets), setsColX, y + 12.5f, rightBoldP)
                    if (options.includeQuestions) canvas.drawText(formatInt(grandQns), qnsColX, y + 12.5f, rightBoldP)
                    if (options.includePdfPages) canvas.drawText(formatInt(grandPages), pagesColX, y + 12.5f, rightBoldP)
                    y += 18.5f
                    canvas.drawLine(MARGIN_X, y, RIGHT_X, y, darkLinePaint)

                    // Single clean portal note when uniform across all displayed rows (eliminates per-row repetition)
                    val noteParts = mutableListOf<String>()
                    if (options.includeTeacherPortal && anyTeacherPortal && allTeacherPortal) {
                        val lvNames = installedLevelNames.toList()
                        val lvList = if (lvNames.size >= 2) {
                            lvNames.dropLast(1).joinToString(", ") + " and " + lvNames.last()
                        } else lvNames.joinToString(", ")
                        noteParts.add("Teacher Portal installed: ${lvList.ifBlank { "All levels" }}")
                    }
                    if (options.includeStudentPortal && qPairs.all { it.second.studentPortalInstalled }) {
                        noteParts.add("Student Portal installed for all topics")
                    } else if (options.includeStudentPortal && qPairs.any { it.second.studentPortalInstalled }) {
                        val spTopics = qPairs.filter { it.second.studentPortalInstalled }.map { it.second.topic }
                        noteParts.add("Student Portal installed: ${spTopics.joinToString(", ")}")
                    }
                    if (noteParts.isNotEmpty()) {
                        y += 11.5f
                        canvas.drawText(noteParts.joinToString("  •  ") + ".", MARGIN_X + 4f, y, mutedPaint)
                        y += 4f
                    }
                    y += 12f
                }
            }

            // 3B. BioPoint — Structured Question Paper Table (DATE | INSTITUTE | CLASS | PAGES | IMAGES | AMOUNT)
            val bpItems = confirmedItems.mapNotNull { item ->
                if (item.templateType == BillingTemplate.MULTI_COMPONENT && item.structuredDataJson.isNotBlank()) {
                    runCatching { gson.fromJson(item.structuredDataJson, com.codemastersk.workledger.data.model.BioPointPaperStructuredData::class.java) }.getOrNull()?.let { item to it }
                } else null
            }
            if (bpItems.isNotEmpty()) {
                val allAggregated = bpItems.all { InvoiceDisplayHelper.isAggregatedBioPointRecord(it.second) }
                if (allAggregated) {
                    if (isWorkReportOnly || !options.includePricingComponents) {
                        val totPages = bpItems.sumOf { it.second.pages }
                        val totImgs = bpItems.sumOf { it.second.images }
                        val pageRate = bpItems.first().second.pageRatePaise
                        val imgRate = bpItems.first().second.imageRatePaise
                        val totPagePaise = bpItems.sumOf { it.second.pageChargePaise }
                        val totImgPaise = bpItems.sumOf { it.second.imageChargePaise }

                        ensureSpace(84f)
                        canvas.drawText("QUESTION PAPER TYPING BREAKDOWN", MARGIN_X, y, sectionPaint)
                        y += 8f
                        canvas.drawRect(MARGIN_X, y, RIGHT_X, y + 18f, headerBgPaint)
                        canvas.drawLine(MARGIN_X, y, RIGHT_X, y, linePaint)
                        canvas.drawText("COMPONENT", MARGIN_X + 5f, y + 12f, headerCellPaint)
                        canvas.drawText("QUANTITY", MARGIN_X + 335f, y + 12f, rightHeaderP)
                        canvas.drawText("RATE", MARGIN_X + 415f, y + 12f, rightHeaderP)
                        canvas.drawText("AMOUNT", RIGHT_X - 5f, y + 12f, rightHeaderP)
                        y += 18f
                        canvas.drawLine(MARGIN_X, y, RIGHT_X, y, linePaint)

                        if (totPages > 0) {
                            canvas.drawText("Page typing", MARGIN_X + 5f, y + 12f, bodyPaint)
                            canvas.drawText("$totPages pages", MARGIN_X + 335f, y + 12f, rightBodyP)
                            canvas.drawText(BillingEngine.formatCurrency(pageRate, sym), MARGIN_X + 415f, y + 12f, rightMutedP)
                            canvas.drawText(BillingEngine.formatCurrency(totPagePaise, sym), RIGHT_X - 5f, y + 12f, rightBoldP)
                            y += 18f
                            canvas.drawLine(MARGIN_X, y, RIGHT_X, y, linePaint)
                        }
                        if (totImgs > 0) {
                            canvas.drawText("Additional images", MARGIN_X + 5f, y + 12f, bodyPaint)
                            canvas.drawText("$totImgs images", MARGIN_X + 335f, y + 12f, rightBodyP)
                            canvas.drawText(BillingEngine.formatCurrency(imgRate, sym), MARGIN_X + 415f, y + 12f, rightMutedP)
                            canvas.drawText(BillingEngine.formatCurrency(totImgPaise, sym), RIGHT_X - 5f, y + 12f, rightBoldP)
                            y += 18f
                            canvas.drawLine(MARGIN_X, y, RIGHT_X, y, linePaint)
                        }
                        canvas.drawRect(MARGIN_X, y, RIGHT_X, y + 19f, topicBandPaint)
                        canvas.drawText("Total", MARGIN_X + 5f, y + 13f, bodyBoldPaint)
                        canvas.drawText(BillingEngine.formatCurrency(totPagePaise + totImgPaise, sym), RIGHT_X - 5f, y + 13f, rightBoldP)
                        y += 19f
                        canvas.drawLine(MARGIN_X, y, RIGHT_X, y, darkLinePaint)
                        y += 12f
                    }
                } else {
                    ensureSpace(68f)
                    canvas.drawText("QUESTION PAPER WORK BREAKDOWN", MARGIN_X, y, sectionPaint)
                    y += 8f

                    val showDate = options.includeCompletionDates && bpItems.any { it.first.completionDateMillis != null }
                    val instColX = if (showDate) MARGIN_X + 74f else MARGIN_X + 4f
                    val classColX = MARGIN_X + 250f
                    val pagesColX = MARGIN_X + 350f
                    val imgColX = MARGIN_X + 418f

                    fun drawBioPointHeader() {
                        canvas.drawRect(MARGIN_X, y, RIGHT_X, y + 18f, headerBgPaint)
                        canvas.drawLine(MARGIN_X, y, RIGHT_X, y, linePaint)
                        if (showDate) canvas.drawText("DATE", MARGIN_X + 4f, y + 12f, headerCellPaint)
                        canvas.drawText(if (options.includeInstituteAndClass) "INSTITUTE" else "PAPER", instColX, y + 12f, headerCellPaint)
                        if (options.includeInstituteAndClass) canvas.drawText("CLASS", classColX, y + 12f, headerCellPaint)
                        canvas.drawText("PAGES", pagesColX, y + 12f, rightHeaderP)
                        canvas.drawText("IMAGES", imgColX, y + 12f, rightHeaderP)
                        canvas.drawText("AMOUNT", RIGHT_X - 4f, y + 12f, rightHeaderP)
                        y += 18f
                        canvas.drawLine(MARGIN_X, y, RIGHT_X, y, linePaint)
                    }

                    drawBioPointHeader()
                    for ((item, bp) in bpItems) {
                        if (y + 18f > PAGE_HEIGHT - MARGIN_BOTTOM) {
                            startNewPage(repeatTableHeader = false)
                            drawBioPointHeader()
                        }
                        if (showDate) {
                            val dStr = item.completionDateMillis?.let { dateFmt.format(Date(it)) } ?: "—"
                            canvas.drawText(dStr, MARGIN_X + 4f, y + 12f, mutedPaint)
                        }
                        val instText = if (options.includeInstituteAndClass) bp.institute.ifBlank { InvoiceDisplayHelper.resolveServiceTitle(item, gson) } else InvoiceDisplayHelper.resolveServiceTitle(item, gson)
                        canvas.drawText(truncate(instText, if (showDate) 26 else 36), instColX, y + 12f, bodyPaint)
                        if (options.includeInstituteAndClass) {
                            canvas.drawText(truncate(bp.className.ifBlank { "—" }, 14), classColX, y + 12f, mutedPaint)
                        }
                        canvas.drawText(bp.pages.toString(), pagesColX, y + 12f, rightBodyP)
                        canvas.drawText(if (bp.images > 0) bp.images.toString() else "—", imgColX, y + 12f, rightBodyP)
                        canvas.drawText(BillingEngine.formatCurrency(bp.pageChargePaise + bp.imageChargePaise, sym), RIGHT_X - 4f, y + 12f, rightBoldP)
                        y += 18f
                        canvas.drawLine(MARGIN_X, y, RIGHT_X, y, linePaint)
                    }

                    val totPages = bpItems.sumOf { it.second.pages }
                    val totImgs = bpItems.sumOf { it.second.images }
                    val totPagePaise = bpItems.sumOf { it.second.pageChargePaise }
                    val totImgPaise = bpItems.sumOf { it.second.imageChargePaise }
                    ensureSpace(32f)
                    canvas.drawRect(MARGIN_X, y, RIGHT_X, y + 19f, topicBandPaint)
                    canvas.drawText("Total (${bpItems.size} ${if (bpItems.size == 1) "paper" else "papers"})", MARGIN_X + 4f, y + 13f, bodyBoldPaint)
                    canvas.drawText(totPages.toString(), pagesColX, y + 13f, rightBoldP)
                    canvas.drawText(if (totImgs > 0) totImgs.toString() else "—", imgColX, y + 13f, rightBoldP)
                    canvas.drawText(BillingEngine.formatCurrency(totPagePaise + totImgPaise, sym), RIGHT_X - 4f, y + 13f, rightBoldP)
                    y += 19f
                    canvas.drawLine(MARGIN_X, y, RIGHT_X, y, darkLinePaint)
                    if (totImgPaise > 0L) {
                        canvas.drawText(
                            "Page Charges: ${BillingEngine.formatCurrency(totPagePaise, sym)}   •   Additional Images: ${BillingEngine.formatCurrency(totImgPaise, sym)}",
                            MARGIN_X + 4f, y + 11.5f, mutedPaint
                        )
                        y += 15f
                    }
                    y += 10f
                }
            }

            // 3C. RNDC / Monthly Package Deliverables Table
            val pkgItems = confirmedItems.mapNotNull { item ->
                if (item.templateType == BillingTemplate.MONTHLY_PACKAGE && item.structuredDataJson.isNotBlank()) {
                    runCatching { gson.fromJson(item.structuredDataJson, com.codemastersk.workledger.data.model.MonthlyPackageStructuredData::class.java) }.getOrNull()
                } else null
            }
            if (options.includePackageProgress && pkgItems.isNotEmpty()) {
                ensureSpace(60f)
                canvas.drawText("MONTHLY PACKAGE DELIVERABLES", MARGIN_X, y, sectionPaint)
                y += 8f

                canvas.drawRect(MARGIN_X, y, RIGHT_X, y + 18f, headerBgPaint)
                canvas.drawLine(MARGIN_X, y, RIGHT_X, y, linePaint)
                canvas.drawText("DELIVERABLE", MARGIN_X + 5f, y + 12f, headerCellPaint)
                canvas.drawText("TARGET", MARGIN_X + 335f, y + 12f, rightHeaderP)
                canvas.drawText("DELIVERED", MARGIN_X + 415f, y + 12f, rightHeaderP)
                canvas.drawText("REMAINING", RIGHT_X - 5f, y + 12f, rightHeaderP)
                y += 18f
                canvas.drawLine(MARGIN_X, y, RIGHT_X, y, linePaint)

                for (pkg in pkgItems) {
                    for (d in pkg.deliverables) {
                        ensureSpace(18f)
                        val rem = maxOf(0, d.targetQty - d.completedQty)
                        canvas.drawText(truncate(d.name, 42), MARGIN_X + 5f, y + 12f, bodyPaint)
                        canvas.drawText(d.targetQty.toString(), MARGIN_X + 335f, y + 12f, rightBodyP)
                        canvas.drawText(d.completedQty.toString(), MARGIN_X + 415f, y + 12f, rightBoldP)
                        canvas.drawText(rem.toString(), RIGHT_X - 5f, y + 12f, rightMutedP)
                        y += 18f
                        canvas.drawLine(MARGIN_X, y, RIGHT_X, y, linePaint)
                    }
                }
                y += 12f
            }
        }

        val effectivePrev = if (options.showPreviousOutstanding) details.previousOutstandingPaise else 0L
        val finalPayable = details.remainingBalancePaise + effectivePrev
        val paymentEntries = details.allocatedPaymentEntries
        val showPaymentHistory = paymentEntries.isNotEmpty() &&
            !isWorkReportOnly &&
            (options.includePaymentHistory || isPaymentStatement || settings.includePaymentDetailsOnPdf)

        // 4. Financial Summary (compact, skip redundant summary when matrix already displayed Invoice Total and payments cover settlement)
        val skipRedundantSummary = summaryAlreadyIncludedInMatrix && showPaymentHistory && finalPayable == 0L
        if (!skipRedundantSummary && !isWorkReportOnly) {
            ensureSpace(120f)
            val sumLeftX = MARGIN_X + 245f
            val sumRightX = RIGHT_X - 4f

            fun drawSummaryRow(label: String, value: String, bold: Boolean = false, colorInt: Int? = null, size: Float = 9.2f) {
                val lp = Paint(if (bold) bodyBoldPaint else bodyPaint).apply { textSize = size }
                val vp = Paint(if (bold) bodyBoldPaint else bodyPaint).apply { textSize = size; textAlign = Paint.Align.RIGHT }
                if (colorInt != null) { lp.color = colorInt; vp.color = colorInt }
                canvas.drawText(label, sumLeftX, y, lp)
                canvas.drawText(value, sumRightX, y, vp)
                y += 15f
            }

            if (!summaryAlreadyIncludedInMatrix) {
                val svcTotal = details.bill.serviceSubtotalPaise + details.bill.projectSubtotalPaise
                if (svcTotal > 0L) drawSummaryRow("Professional Services", BillingEngine.formatCurrency(svcTotal, sym))
                if (details.bill.reimbursableExpenseSubtotalPaise > 0L) {
                    drawSummaryRow("Reimbursable Expenses", BillingEngine.formatCurrency(details.bill.reimbursableExpenseSubtotalPaise, sym))
                }
                if (details.bill.discountPaise > 0L) {
                    drawSummaryRow("Discount", "− ${BillingEngine.formatCurrency(details.bill.discountPaise, sym)}")
                }
                if (details.bill.adjustmentPaise != 0L) {
                    val sign = if (details.bill.adjustmentPaise > 0L) "+ " else ""
                    drawSummaryRow("Adjustment", "$sign${BillingEngine.formatCurrency(details.bill.adjustmentPaise, sym)}")
                }
                if (details.bill.taxPaise > 0L) {
                    drawSummaryRow("Tax", BillingEngine.formatCurrency(details.bill.taxPaise, sym))
                }
                canvas.drawLine(sumLeftX, y - 8f, RIGHT_X, y - 8f, darkLinePaint)
                y += 3f
                drawSummaryRow("Invoice Total", BillingEngine.formatCurrency(details.bill.totalAmountPaise, sym), bold = true, size = 10f)
            }

            if (options.showPreviousOutstanding && details.previousOutstandingPaise > 0L) {
                drawSummaryRow("Previous Outstanding", BillingEngine.formatCurrency(details.previousOutstandingPaise, sym), colorInt = Color.parseColor("#B45309"))
            }
            if (details.allocatedPaymentsPaise > 0L) {
                drawSummaryRow("Total Received", "− ${BillingEngine.formatCurrency(details.allocatedPaymentsPaise, sym)}", colorInt = Color.parseColor("#15803D"))
            }

            val balanceBg = Paint().apply {
                color = if (finalPayable == 0L && details.bill.status == BillStatus.PAID) Color.parseColor("#F0FDF4") else Color.parseColor("#F8FAFC")
                style = Paint.Style.FILL
            }
            canvas.drawRect(sumLeftX - 8f, y - 11f, RIGHT_X, y + 7f, balanceBg)
            drawSummaryRow(
                "Balance Payable",
                BillingEngine.formatCurrency(finalPayable, sym),
                bold = true,
                colorInt = if (finalPayable > 0L) Color.parseColor("#1E3A8A") else Color.parseColor("#15803D"),
                size = 10.8f
            )
            y += 6f
        }

        // 5. Allocated Payment History Table (derived strictly from PaymentAllocationEntity)
        if (showPaymentHistory) {
            val neededPaymentH = 26f + paymentEntries.size * 16.5f + 38f
            ensureSpace(minOf(neededPaymentH, 120f))
            canvas.drawText("PAYMENT HISTORY", MARGIN_X, y, sectionPaint)
            y += 7f

            val hasAnyRef = options.showTransactionRefs && paymentEntries.any { it.payment.transactionRef.isNotBlank() }
            val rightGreenBold = Paint(bodyBoldPaint).apply { textAlign = Paint.Align.RIGHT; color = Color.parseColor("#15803D") }

            canvas.drawRect(MARGIN_X, y, RIGHT_X, y + 17.5f, headerBgPaint)
            canvas.drawLine(MARGIN_X, y, RIGHT_X, y, linePaint)
            if (options.showPaymentDates) canvas.drawText("DATE RECEIVED", MARGIN_X + 5f, y + 11.5f, headerCellPaint)
            if (options.showPaymentMethods) canvas.drawText("METHOD", MARGIN_X + 148f, y + 11.5f, headerCellPaint)
            if (hasAnyRef) canvas.drawText("REFERENCE", MARGIN_X + 260f, y + 11.5f, headerCellPaint)
            canvas.drawText("AMOUNT", RIGHT_X - 5f, y + 11.5f, rightHeaderP)
            y += 17.5f
            canvas.drawLine(MARGIN_X, y, RIGHT_X, y, linePaint)

            for (entry in paymentEntries) {
                ensureSpace(17f)
                val p = entry.payment
                if (options.showPaymentDates) {
                    canvas.drawText(dateFmt.format(Date(p.paymentDateMillis)), MARGIN_X + 5f, y + 11.5f, bodyPaint)
                }
                if (options.showPaymentMethods) {
                    canvas.drawText(PaymentMethod.displayLabel(p.method), MARGIN_X + 148f, y + 11.5f, bodyPaint)
                }
                if (hasAnyRef) {
                    canvas.drawText(truncate(p.transactionRef.ifBlank { "—" }, 28), MARGIN_X + 260f, y + 11.5f, mutedPaint)
                }
                canvas.drawText(BillingEngine.formatCurrency(entry.allocatedPaise, sym), RIGHT_X - 5f, y + 11.5f, rightGreenBold)
                y += 16.5f
                canvas.drawLine(MARGIN_X, y, RIGHT_X, y, linePaint)
            }

            ensureSpace(22f)
            canvas.drawRect(MARGIN_X, y, RIGHT_X, y + 19f, topicBandPaint)
            canvas.drawText("Total Received", MARGIN_X + 5f, y + 13f, bodyBoldPaint)
            canvas.drawText(BillingEngine.formatCurrency(details.allocatedPaymentsPaise, sym), RIGHT_X - 5f, y + 13f, rightGreenBold)
            y += 19f
            canvas.drawLine(MARGIN_X, y, RIGHT_X, y, darkLinePaint)

            if (details.remainingBalancePaise == 0L && details.bill.status == BillStatus.PAID) {
                val settledDate = paymentEntries.lastOrNull()?.payment?.paymentDateMillis
                val settledMsg = if (settledDate != null && options.showPaymentDates) {
                    "Paid in full on ${dateFmt.format(Date(settledDate))}."
                } else {
                    "Paid in full. Thank you!"
                }
                y += 8f
                canvas.drawRoundRect(
                    RectF(MARGIN_X, y, RIGHT_X, y + 20f),
                    4f, 4f,
                    Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#F0FDF4") }
                )
                canvas.drawText(settledMsg, MARGIN_X + 8f, y + 13f, Paint(bodyBoldPaint).apply { color = Color.parseColor("#15803D"); textSize = 8.8f })
                canvas.drawText(
                    "Balance Payable: ${BillingEngine.formatCurrency(0L, sym)}",
                    RIGHT_X - 8f, y + 13f,
                    Paint(bodyBoldPaint).apply { color = Color.parseColor("#15803D"); textSize = 8.8f; textAlign = Paint.Align.RIGHT }
                )
                y += 24f
            }
        }

        // 6. Public Notes & Payment Instructions (hide payment instructions when fully settled)
        if (options.includeNotes && details.bill.notes.isNotBlank()) {
            ensureSpace(32f)
            y += 6f
            canvas.drawText("Notes", MARGIN_X, y, bodyBoldPaint)
            y += 11f
            wrapText(details.bill.notes, mutedPaint, RIGHT_X - MARGIN_X).forEach { ln ->
                ensureSpace(12f)
                canvas.drawText(ln, MARGIN_X, y, mutedPaint)
                y += 11f
            }
        }

        if (finalPayable > 0L && settings.paymentInstructions.isNotBlank()) {
            ensureSpace(32f)
            y += 6f
            canvas.drawText("Payment Instructions", MARGIN_X, y, bodyBoldPaint)
            y += 11f
            wrapText(settings.paymentInstructions, mutedPaint, RIGHT_X - MARGIN_X).forEach { ln ->
                ensureSpace(12f)
                canvas.drawText(ln, MARGIN_X, y, mutedPaint)
                y += 11f
            }
        }

        drawFooter(canvas, pageNum, totalPages, settings.businessName, mutedPaint, linePaint)
        doc.finishPage(page)
        return pageNum
    }

    private fun formatInt(n: Int): String = String.format(Locale.US, "%,d", n)

    private fun drawGeometricLogo(canvas: Canvas, x: Float, y: Float, size: Float) {
        val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#10131A") }
        canvas.drawRoundRect(RectF(x, y, x + size, y + size), 5f, 5f, bg)
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.STROKE
            strokeWidth = 1.9f
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val path = Path().apply {
            moveTo(x + size * 0.22f, y + size * 0.28f)
            lineTo(x + size * 0.34f, y + size * 0.66f)
            lineTo(x + size * 0.50f, y + size * 0.38f)
            lineTo(x + size * 0.66f, y + size * 0.66f)
            lineTo(x + size * 0.78f, y + size * 0.28f)
        }
        canvas.drawPath(path, stroke)
        val bar = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#2563EB") }
        canvas.drawRoundRect(
            RectF(x + size * 0.28f, y + size * 0.75f, x + size * 0.72f, y + size * 0.83f),
            1.5f, 1.5f, bar
        )
    }

    private fun drawBillingTableHeader(
        canvas: Canvas,
        startY: Float,
        bgPaint: Paint,
        textPaint: Paint,
        linePaint: Paint
    ): Float {
        canvas.drawRect(MARGIN_X, startY, RIGHT_X, startY + 19f, bgPaint)
        canvas.drawText("SERVICE & DETAILS", MARGIN_X + 4f, startY + 12.5f, textPaint)
        canvas.drawText("BASIS / QTY", MARGIN_X + 340f, startY + 12.5f, Paint(textPaint).apply { textAlign = Paint.Align.RIGHT })
        canvas.drawText("RATE", MARGIN_X + 418f, startY + 12.5f, Paint(textPaint).apply { textAlign = Paint.Align.RIGHT })
        canvas.drawText("AMOUNT", RIGHT_X - 4f, startY + 12.5f, Paint(textPaint).apply { textAlign = Paint.Align.RIGHT })
        canvas.drawLine(MARGIN_X, startY + 19f, RIGHT_X, startY + 19f, linePaint)
        return startY + 20f
    }

    private fun wrapText(text: String, paint: Paint, maxWidth: Float): List<String> {
        val clean = text.replace("\n", " ").trim()
        if (clean.isEmpty()) return emptyList()
        val words = clean.split(Regex("\\s+"))
        val lines = mutableListOf<String>()
        var current = ""
        for (w in words) {
            val candidate = if (current.isEmpty()) w else "$current $w"
            if (paint.measureText(candidate) <= maxWidth) {
                current = candidate
            } else {
                if (current.isNotEmpty()) lines.add(current)
                current = w
            }
        }
        if (current.isNotEmpty()) lines.add(current)
        return lines
    }

    fun generateAnnualSummaryPdf(summary: AnnualSummary, settings: AppSettingsEntity): File {
        val sym = settings.currencySymbol.ifBlank { "₹" }
        val doc = PdfDocument()
        val page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, 1).create())
        val canvas = page.canvas
        var y = MARGIN_TOP

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A")
            textSize = 17f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#0F172A"); textSize = 9.5f }
        val boldPaint = Paint(bodyPaint).apply { typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD) }
        val mutedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#64748B"); textSize = 8.5f }
        val linePaint = Paint().apply { color = Color.parseColor("#E2E8F0"); strokeWidth = 0.8f }

        canvas.drawText("${settings.businessName} — Annual Summary ${summary.year}", MARGIN_X, y, titlePaint)
        y += 22f
        canvas.drawText("Billed: ${BillingEngine.formatCurrency(summary.totalBilledPaise, sym)}", MARGIN_X, y, boldPaint)
        canvas.drawText("Allocated Received: ${BillingEngine.formatCurrency(summary.totalPaymentsReceivedPaise, sym)}", MARGIN_X + 165f, y, boldPaint)
        canvas.drawText("Pending: ${BillingEngine.formatCurrency(summary.totalOutstandingPaise, sym)}", MARGIN_X + 355f, y, boldPaint)
        y += 16f
        canvas.drawLine(MARGIN_X, y, RIGHT_X, y, linePaint)
        y += 18f

        canvas.drawText("CLIENT-WISE SUMMARY", MARGIN_X, y, boldPaint)
        y += 14f
        for (c in summary.clients) {
            if (y > PAGE_HEIGHT - 160f) break
            canvas.drawText(truncate(c.clientName, 28), MARGIN_X, y, bodyPaint)
            canvas.drawText(BillingEngine.formatCurrency(c.totalBilledPaise, sym), MARGIN_X + 260f, y, Paint(bodyPaint).apply { textAlign = Paint.Align.RIGHT })
            canvas.drawText(BillingEngine.formatCurrency(c.paymentsReceivedPaise, sym), MARGIN_X + 370f, y, Paint(bodyPaint).apply { textAlign = Paint.Align.RIGHT })
            canvas.drawText(BillingEngine.formatCurrency(c.outstandingPaise, sym), RIGHT_X, y, Paint(boldPaint).apply { textAlign = Paint.Align.RIGHT })
            y += 15f
        }

        y += 14f
        canvas.drawLine(MARGIN_X, y, RIGHT_X, y, linePaint)
        y += 18f
        canvas.drawText("MONTH-WISE SUMMARY", MARGIN_X, y, boldPaint)
        y += 14f
        for (m in summary.months) {
            if (y > PAGE_HEIGHT - 60f) break
            canvas.drawText(BillingEngine.monthName(m.month), MARGIN_X, y, bodyPaint)
            canvas.drawText(BillingEngine.formatCurrency(m.totalBilledPaise, sym), MARGIN_X + 260f, y, Paint(bodyPaint).apply { textAlign = Paint.Align.RIGHT })
            canvas.drawText(BillingEngine.formatCurrency(m.paymentsReceivedPaise, sym), MARGIN_X + 370f, y, Paint(bodyPaint).apply { textAlign = Paint.Align.RIGHT })
            canvas.drawText(BillingEngine.formatCurrency(m.outstandingPaise, sym), RIGHT_X, y, Paint(boldPaint).apply { textAlign = Paint.Align.RIGHT })
            y += 15f
        }

        drawFooter(canvas, 1, 1, settings.businessName, mutedPaint, linePaint)
        doc.finishPage(page)

        val outDir = File(context.filesDir, "exports").apply { mkdirs() }
        val file = File(outDir, "Annual_Summary_${summary.year}.pdf")
        FileOutputStream(file).use { doc.writeTo(it) }
        doc.close()
        return file
    }

    /**
     * Generates a clean offline A4 Payment Receipt using actual payment received date (when enabled).
     */
    fun generatePaymentReceiptPdf(
        payment: PaymentEntity,
        clientName: String,
        allocatedBillNumbers: List<String>,
        remainingClientBalancePaise: Long,
        settings: AppSettingsEntity,
        showPaymentDate: Boolean = true,
        showMethod: Boolean = true,
        showRef: Boolean = true,
        billingPeriodLabel: String = "",
        allocatedAmountPaise: Long = payment.amountPaise
    ): File {
        val sym = settings.currencySymbol.ifBlank { "₹" }
        val doc = PdfDocument()
        val page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, 1).create())
        val canvas = page.canvas
        var y = MARGIN_TOP

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#0F172A"); textSize = 18f; typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD) }
        val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#15803D"); textSize = 15f; typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD); textAlign = Paint.Align.RIGHT }
        val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#0F172A"); textSize = 10f }
        val boldPaint = Paint(bodyPaint).apply { typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD) }
        val mutedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#64748B"); textSize = 9f }
        val linePaint = Paint().apply { color = Color.parseColor("#E2E8F0"); strokeWidth = 0.8f }

        canvas.drawRect(0f, 0f, PAGE_WIDTH.toFloat(), 4f, Paint().apply { color = Color.parseColor("#16A34A") })
        drawGeometricLogo(canvas, MARGIN_X, y - 15f, 26f)
        canvas.drawText(settings.businessName.ifBlank { "Code Master SK" }, MARGIN_X + 34f, y, titlePaint)
        canvas.drawText("PAYMENT RECEIPT", RIGHT_X, y, badgePaint)
        y += 16f
        val contact = listOfNotNull(
            settings.businessPhone.takeIf { it.isNotBlank() },
            settings.businessEmail.takeIf { it.isNotBlank() }
        ).joinToString("  •  ")
        if (contact.isNotBlank()) canvas.drawText(contact, MARGIN_X + 34f, y, mutedPaint)
        canvas.drawText("Receipt #: RCPT-${payment.id}", RIGHT_X, y, Paint(mutedPaint).apply { textAlign = Paint.Align.RIGHT })
        y += 18f
        canvas.drawLine(MARGIN_X, y, RIGHT_X, y, linePaint)
        y += 24f

        fun drawRow(label: String, value: String, highlight: Boolean = false, green: Boolean = false) {
            if (value.isBlank()) return
            canvas.drawText(label, MARGIN_X, y, mutedPaint)
            val vp = Paint(if (highlight || green) boldPaint else bodyPaint).apply {
                textAlign = Paint.Align.RIGHT
                if (highlight) { textSize = 13.5f; color = Color.parseColor("#15803D") }
                else if (green) { color = Color.parseColor("#15803D") }
            }
            canvas.drawText(value, RIGHT_X, y, vp)
            y += 22f
            canvas.drawLine(MARGIN_X, y - 9f, RIGHT_X, y - 9f, linePaint)
        }

        drawRow("Received From", clientName)
        drawRow("Amount Received", BillingEngine.formatCurrency(payment.amountPaise, sym), highlight = true)
        if (allocatedAmountPaise != payment.amountPaise && allocatedAmountPaise > 0L) {
            drawRow("Allocated to This Invoice", BillingEngine.formatCurrency(allocatedAmountPaise, sym))
        }
        if (showPaymentDate) drawRow("Payment Received Date", dateFmt.format(Date(payment.paymentDateMillis)))
        if (showMethod) drawRow("Payment Method", PaymentMethod.displayLabel(payment.method))
        if (showRef && payment.transactionRef.isNotBlank()) drawRow("Transaction Reference", payment.transactionRef)
        if (allocatedBillNumbers.isNotEmpty()) drawRow("Against Invoice(s)", allocatedBillNumbers.joinToString(", "))
        if (billingPeriodLabel.isNotBlank()) drawRow("Billing Period", billingPeriodLabel)
        if (remainingClientBalancePaise > 0L) {
            drawRow("Remaining Balance", BillingEngine.formatCurrency(remainingClientBalancePaise, sym))
        } else {
            drawRow("Balance Status", "Settled in Full (₹0)", green = true)
        }

        drawFooter(canvas, 1, 1, settings.businessName, mutedPaint, linePaint)
        doc.finishPage(page)

        val outDir = File(context.filesDir, "invoices").apply { mkdirs() }
        val fileName = InvoiceDisplayHelper.buildReceiptFilename(
            clientName = clientName,
            paymentDateLabel = dateFmt.format(Date(payment.paymentDateMillis)),
            paymentId = payment.id
        )
        val file = File(outDir, fileName)
        FileOutputStream(file).use { doc.writeTo(it) }
        doc.close()
        return file
    }

    /**
     * Generates a clean read-only Custom Date-Range Work Statement PDF (never duplicates invoices).
     */
    fun generateDateRangeStatementPdf(
        client: ClientEntity,
        entries: List<Pair<MonthlyBillEntity, BillItemEntity>>,
        startMillis: Long,
        endMillis: Long,
        useCompletionDate: Boolean,
        settings: AppSettingsEntity
    ): File {
        val sym = settings.currencySymbol.ifBlank { "₹" }
        val doc = PdfDocument()
        var pageNum = 1
        var page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNum).create())
        var canvas = page.canvas
        var y = MARGIN_TOP

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#0F172A"); textSize = 16.5f; typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD) }
        val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#0F172A"); textSize = 9.5f }
        val boldPaint = Paint(bodyPaint).apply { typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD) }
        val mutedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#64748B"); textSize = 8.5f }
        val linePaint = Paint().apply { color = Color.parseColor("#E2E8F0"); strokeWidth = 0.8f }

        canvas.drawRect(0f, 0f, PAGE_WIDTH.toFloat(), 4f, Paint().apply { color = Color.parseColor("#2563EB") })
        drawGeometricLogo(canvas, MARGIN_X, y - 14f, 24f)
        canvas.drawText("${client.name} — Work Statement", MARGIN_X + 32f, y, titlePaint)
        y += 16f
        val basis = if (useCompletionDate) "Work Completion Date" else "Billing Period"
        canvas.drawText("Range: ${dateFmt.format(Date(startMillis))} to ${dateFmt.format(Date(endMillis))}  •  Basis: $basis", MARGIN_X + 32f, y, mutedPaint)
        y += 18f
        canvas.drawLine(MARGIN_X, y, RIGHT_X, y, linePaint)
        y += 16f

        if (entries.isEmpty()) {
            canvas.drawText("No work items found in this date range.", MARGIN_X, y, mutedPaint)
        } else {
            var grandTotal = 0L
            for ((bill, item) in entries) {
                if (y > PAGE_HEIGHT - 70f) {
                    drawFooter(canvas, pageNum, 0, settings.businessName, mutedPaint, linePaint)
                    doc.finishPage(page)
                    pageNum++
                    page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNum).create())
                    canvas = page.canvas
                    y = MARGIN_TOP
                }
                val dateLabel = item.completionDateMillis?.let { dateFmt.format(Date(it)) }
                    ?: BillingEngine.periodLabel(bill.billingMonth, bill.billingYear)
                canvas.drawText(dateLabel, MARGIN_X, y, mutedPaint)
                canvas.drawText(truncate(item.itemName, 44), MARGIN_X + 90f, y, bodyPaint)
                canvas.drawText(BillingEngine.formatCurrency(item.amountPaise, sym), RIGHT_X, y, Paint(boldPaint).apply { textAlign = Paint.Align.RIGHT })
                grandTotal += item.amountPaise
                y += 16f
                canvas.drawLine(MARGIN_X, y - 5f, RIGHT_X, y - 5f, linePaint)
            }
            y += 8f
            canvas.drawText("Statement Total (${entries.size} items)", MARGIN_X, y, boldPaint)
            canvas.drawText(BillingEngine.formatCurrency(grandTotal, sym), RIGHT_X, y, Paint(boldPaint).apply { textAlign = Paint.Align.RIGHT; textSize = 11f })
        }

        drawFooter(canvas, pageNum, pageNum, settings.businessName, mutedPaint, linePaint)
        doc.finishPage(page)

        val outDir = File(context.filesDir, "exports").apply { mkdirs() }
        val safeClient = InvoiceDisplayHelper.slugifyFilename(client.name)
        val file = File(outDir, "${safeClient}_Work_Statement_${System.currentTimeMillis()}.pdf")
        FileOutputStream(file).use { doc.writeTo(it) }
        doc.close()
        return file
    }

    private fun drawFooter(
        canvas: Canvas,
        pageNum: Int,
        totalPages: Int,
        businessName: String,
        paint: Paint,
        linePaint: Paint
    ) {
        val y = PAGE_HEIGHT - 24f
        canvas.drawLine(MARGIN_X, y - 9f, RIGHT_X, y - 9f, linePaint)
        canvas.drawText("$businessName • SK WorkLedger", MARGIN_X, y, paint)
        val pageLabel = if (totalPages > 0) "Page $pageNum / $totalPages" else "Page $pageNum"
        canvas.drawText(pageLabel, RIGHT_X, y, Paint(paint).apply { textAlign = Paint.Align.RIGHT })
    }

    private fun truncate(text: String, maxChars: Int): String {
        val clean = text.replace("\n", " ").trim()
        return if (clean.length <= maxChars) clean else clean.take(maxChars - 1) + "…"
    }

    fun sharePdf(file: File, title: String) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, title)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(Intent.createChooser(intent, "Share PDF").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun printPdf(activityContext: Context, file: File, jobName: String) {
        val printManager = activityContext.getSystemService(Context.PRINT_SERVICE) as PrintManager
        val adapter = object : PrintDocumentAdapter() {
            override fun onLayout(
                oldAttributes: PrintAttributes?,
                newAttributes: PrintAttributes?,
                cancellationSignal: CancellationSignal?,
                callback: LayoutResultCallback?,
                extras: Bundle?
            ) {
                if (cancellationSignal?.isCanceled == true) {
                    callback?.onLayoutCancelled()
                    return
                }
                val info = PrintDocumentInfo.Builder(file.name)
                    .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
                    .build()
                callback?.onLayoutFinished(info, true)
            }

            override fun onWrite(
                pages: Array<out PageRange>?,
                destination: ParcelFileDescriptor?,
                cancellationSignal: CancellationSignal?,
                callback: WriteResultCallback?
            ) {
                try {
                    FileInputStream(file).use { input ->
                        FileOutputStream(destination!!.fileDescriptor).use { output ->
                            input.copyTo(output)
                        }
                    }
                    callback?.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
                } catch (e: Exception) {
                    callback?.onWriteFailed(e.message)
                }
            }
        }
        printManager.print(jobName, adapter, PrintAttributes.Builder().setMediaSize(PrintAttributes.MediaSize.ISO_A4).build())
    }
}
