package com.codemastersk.workledger.domain

import com.codemastersk.workledger.data.entity.BillItemEntity
import com.codemastersk.workledger.data.entity.BillingTemplate
import com.codemastersk.workledger.data.entity.BillingType
import com.codemastersk.workledger.data.entity.ItemSection
import com.codemastersk.workledger.data.model.BioPointPaperStructuredData
import com.codemastersk.workledger.data.model.MonthlyPackageStructuredData
import com.codemastersk.workledger.data.model.QuestionWorkStructuredData
import com.google.gson.Gson

data class PricingComponentLine(
    val label: String,
    val quantityText: String,
    val rateText: String,
    val amountPaise: Long
)

/**
 * Shared client-facing display helper used by BOTH the in-app Invoice Details UI
 * and the offline A4 PDF Generator so displayed titles, calculation bases, and
 * component breakdowns are 100% consistent without mutating historical DB rows.
 */
object InvoiceDisplayHelper {

    private val GENERIC_META_TOKENS = setOf("mixed", "all", "various", "multiple", "general")

    fun isGenericInstituteOrClass(value: String): Boolean {
        val clean = value.trim().lowercase()
        return clean.isEmpty() || clean in GENERIC_META_TOKENS
    }

    fun isAggregatedBioPointRecord(bp: BioPointPaperStructuredData): Boolean {
        return isGenericInstituteOrClass(bp.institute) || isGenericInstituteOrClass(bp.className)
    }

    fun parseBioPoint(item: BillItemEntity, gson: Gson): BioPointPaperStructuredData? {
        if (item.templateType != BillingTemplate.MULTI_COMPONENT || item.structuredDataJson.isBlank()) return null
        return runCatching { gson.fromJson(item.structuredDataJson, BioPointPaperStructuredData::class.java) }.getOrNull()
    }

    fun parseQuestionWork(item: BillItemEntity, gson: Gson): QuestionWorkStructuredData? {
        if ((item.templateType != BillingTemplate.LEVEL_BASED && item.templateType != BillingTemplate.TOPIC_BASED) || item.structuredDataJson.isBlank()) return null
        return runCatching { gson.fromJson(item.structuredDataJson, QuestionWorkStructuredData::class.java) }.getOrNull()
    }

    fun parseMonthlyPackage(item: BillItemEntity, gson: Gson): MonthlyPackageStructuredData? {
        if (item.templateType != BillingTemplate.MONTHLY_PACKAGE || item.structuredDataJson.isBlank()) return null
        return runCatching { gson.fromJson(item.structuredDataJson, MonthlyPackageStructuredData::class.java) }.getOrNull()
    }

    /**
     * Resolves a clean client-facing service title.
     * Replaces internal metadata names like "Mixed · All" or "BioPoint · Class 12"
     * with "Question Paper Typing" while retaining institute/class as secondary metadata.
     */
    fun resolveServiceTitle(item: BillItemEntity, gson: Gson): String {
        val bp = parseBioPoint(item, gson)
        if (bp != null) {
            val raw = item.itemName.trim()
            val expectedMetaName = if (bp.className.isNotBlank()) "${bp.institute} · ${bp.className}" else bp.institute
            val looksLikeInternalMeta = raw.isBlank() ||
                raw.equals(expectedMetaName, ignoreCase = true) ||
                raw.equals(bp.institute, ignoreCase = true) ||
                raw.split("·", "-", "/").all { isGenericInstituteOrClass(it) }
            return if (looksLikeInternalMeta) "Question Paper Typing" else raw
        }
        return item.itemName.trim().ifBlank { "Service" }
    }

    /**
     * Secondary context line for a BioPoint multi-component item (e.g. "BioPoint · Class 12"
     * or "Multiple institutes & classes" when internal metadata was "Mixed · All").
     */
    fun resolveBioPointContextLabel(bp: BioPointPaperStructuredData): String {
        val genericInst = isGenericInstituteOrClass(bp.institute)
        val genericCls = isGenericInstituteOrClass(bp.className)
        return when {
            genericInst && genericCls -> "Multiple institutes & classes"
            genericInst -> "Multiple institutes · ${bp.className.trim()}"
            genericCls -> "${bp.institute.trim()} · Multiple classes"
            else -> "${bp.institute.trim()} · ${bp.className.trim()}"
        }
    }

    /**
     * Returns structured component lines for a BioPoint item (reconciling exactly to parent total).
     */
    fun resolveBioPointComponents(bp: BioPointPaperStructuredData, sym: String): List<PricingComponentLine> {
        val (calc, _) = StructuredBillingEngine.evaluateBioPointPaper(bp)
        val list = mutableListOf<PricingComponentLine>()
        if (calc.pages > 0 && calc.pageChargePaise > 0L) {
            list.add(
                PricingComponentLine(
                    label = "Page typing",
                    quantityText = "${calc.pages} ${if (calc.pages == 1) "page" else "pages"}",
                    rateText = BillingEngine.formatCurrency(calc.pageRatePaise, sym),
                    amountPaise = calc.pageChargePaise
                )
            )
        }
        if (calc.images > 0 && calc.imageChargePaise > 0L) {
            list.add(
                PricingComponentLine(
                    label = "Additional images",
                    quantityText = "${calc.images} ${if (calc.images == 1) "image" else "images"}",
                    rateText = BillingEngine.formatCurrency(calc.imageRatePaise, sym),
                    amountPaise = calc.imageChargePaise
                )
            )
        }
        return list
    }

    /**
     * Intelligent Qty/Basis and Rate column texts for the main invoice table.
     * Avoids meaningless "— | Fixed" placeholders by displaying the real billing basis.
     */
    fun resolveTableBasisAndRate(item: BillItemEntity, gson: Gson, sym: String): Pair<String, String> {
        val bp = parseBioPoint(item, gson)
        if (bp != null) {
            val qtyStr = if (bp.images > 0) "${bp.pages} pg + ${bp.images} img" else "${bp.pages} pages"
            val rateStr = if (bp.images > 0) {
                "${BillingEngine.formatCurrency(bp.pageRatePaise, sym)} / ${BillingEngine.formatCurrency(bp.imageRatePaise, sym)}"
            } else {
                "${BillingEngine.formatCurrency(bp.pageRatePaise, sym)}/pg"
            }
            return qtyStr to rateStr
        }

        val q = parseQuestionWork(item, gson)
        if (q != null) {
            val (_, sum) = StructuredBillingEngine.evaluateQuestionWork(q)
            val qtyStr = if (sum.totalQuestions > 0) "${sum.totalQuestions} qns" else "${sum.teacherPortalInstalledCount + sum.studentPortalInstalledCount} portal"
            val rateStr = if (sum.totalQuestions > 0) "${BillingEngine.formatCurrency(q.questionRatePaise, sym)}/qn" else "Itemized"
            return qtyStr to rateStr
        }

        return when (item.billingType) {
            BillingType.MONTHLY_PACKAGE -> "Monthly package" to "Package"
            BillingType.FIXED_AMOUNT -> {
                val basis = if (item.section == ItemSection.PROJECT) "Fixed project" else "Fixed fee"
                basis to "Agreed"
            }
            BillingType.HOURLY -> {
                val qty = BillingEngine.formatDurationHours(item.quantity)
                val rate = "${BillingEngine.formatCurrency(item.ratePaise, sym)}/hr"
                qty to rate
            }
            else -> {
                val unit = item.unitLabel.ifBlank { BillingType.defaultUnitFor(item.billingType) }
                val qty = "${BillingEngine.formatQuantity(item.quantity)} $unit"
                val rate = BillingEngine.formatCurrency(item.ratePaise, sym)
                qty to rate
            }
        }
    }

    /**
     * Concise secondary subtitle for in-app list rows in BillEditorActivity.
     */
    fun resolveUiRowSubtitle(item: BillItemEntity, gson: Gson, sym: String): String {
        val bp = parseBioPoint(item, gson)
        if (bp != null) {
            val qtyPart = if (bp.images > 0) "${bp.pages} pages · ${bp.images} images" else "${bp.pages} pages"
            val ctxPart = resolveBioPointContextLabel(bp)
            return "$qtyPart · $ctxPart"
        }
        val q = parseQuestionWork(item, gson)
        if (q != null) {
            if (q.isDraft) {
                return "Draft (incomplete) · Tap to resume"
            }
            val (_, sum) = StructuredBillingEngine.evaluateQuestionWork(q)
            val parts = mutableListOf<String>()
            if (sum.totalQuestions > 0) parts.add("${sum.totalQuestions} questions")
            if (sum.totalSets > 0) parts.add("${sum.totalSets} sets")
            if (sum.totalPdfPages > 0) parts.add("${sum.totalPdfPages} pages")
            if (sum.teacherPortalInstalledCount > 0) parts.add("TP: ${sum.teacherPortalInstalledCount}")
            if (sum.studentPortalInstalledCount > 0) parts.add("SP")
            if (parts.isNotEmpty()) return parts.joinToString(" · ")
        }
        if (item.templateType == BillingTemplate.MONTHLY_PACKAGE && item.description.isNotBlank()) {
            return item.description
        }
        return when (item.billingType) {
            BillingType.MONTHLY_PACKAGE -> "Monthly package"
            BillingType.FIXED_AMOUNT -> if (item.section == ItemSection.PROJECT) "Fixed project charge" else "Fixed charge"
            BillingType.HOURLY -> "${BillingEngine.formatDurationHours(item.quantity)} × ${BillingEngine.formatCurrency(item.ratePaise, sym)}/hr"
            else -> "${BillingEngine.formatQuantity(item.quantity)} ${item.unitLabel} × ${BillingEngine.formatCurrency(item.ratePaise, sym)}"
        }
    }

    fun slugifyFilename(input: String): String =
        input.trim().replace(Regex("[^A-Za-z0-9]+"), "_").trim('_').ifBlank { "Client" }

    /**
     * Client-friendly PDF filename:
     * {ClientName}_{BillingMonth}_{BillingYear}_{DocumentType}.pdf
     * e.g. EnglishJibi_Classes_November_2026_Invoice.pdf
     */
    fun buildDocumentFilename(
        clientName: String,
        billingMonth: Int,
        billingYear: Int,
        docType: String,
        suffix: String = ""
    ): String {
        val safeClient = slugifyFilename(clientName)
        val monthName = BillingEngine.monthName(billingMonth)
        val typeLabel = when (docType) {
            com.codemastersk.workledger.data.entity.DocumentType.PAYMENT_STATEMENT -> "Payment_Statement"
            com.codemastersk.workledger.data.entity.DocumentType.DETAILED_WORK_REPORT -> "Work_Report"
            else -> "Invoice"
        }
        val cleanSuffix = suffix.trim().takeIf { it.isNotEmpty() }?.let { "_${slugifyFilename(it)}" }.orEmpty()
        return "${safeClient}_${monthName}_${billingYear}_${typeLabel}${cleanSuffix}.pdf"
    }

    fun buildReceiptFilename(
        clientName: String,
        paymentDateLabel: String,
        paymentId: Long
    ): String {
        val safeClient = slugifyFilename(clientName)
        val safeDate = slugifyFilename(paymentDateLabel)
        return "${safeClient}_${safeDate}_Receipt_RCPT-${paymentId}.pdf"
    }
}
