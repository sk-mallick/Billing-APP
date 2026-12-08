package com.codemastersk.workledger.domain

import com.codemastersk.workledger.data.entity.BillingTemplate
import com.codemastersk.workledger.data.model.BioPointPaperStructuredData
import com.codemastersk.workledger.data.model.LevelWorkRow
import com.codemastersk.workledger.data.model.PackageDeliverableProgress
import com.codemastersk.workledger.data.model.QuestionWorkStructuredData

data class QuestionWorkSummary(
    val totalSets: Int,
    val totalQuestions: Int,
    val totalPdfDocs: Int,
    val totalPdfPages: Int,
    val teacherPortalInstalledCount: Int,
    val studentPortalInstalledCount: Int,
    val questionTypingAmountPaise: Long,
    val teacherPortalAmountPaise: Long,
    val studentPortalAmountPaise: Long,
    val pdfPrepAmountPaise: Long,
    val printingAmountPaise: Long,
    val totalAmountPaise: Long
)

data class BioPointPaperResult(
    val pageChargePaise: Long,
    val imageChargePaise: Long,
    val totalAmountPaise: Long
)

data class PackageProgressSummary(
    val totalCompleted: Int,
    val totalTarget: Int,
    val completionPercent: Int
)

/**
 * Pure Kotlin, integer-paise calculation engine for all structured billing templates:
 * - EnglishJibi Topic-Based & Level-Based Question Typing + Teacher/Student Portal Installations + PDF Prep
 * - BioPoint Multi-Component Question Typing (Pages + Optional Additional Images)
 * - RNDC Monthly Package Deliverable Completion
 */
object StructuredBillingEngine {

    fun evaluateQuestionWork(data: QuestionWorkStructuredData): Pair<QuestionWorkStructuredData, QuestionWorkSummary> {
        val isLevelBased = data.entryFormat == BillingTemplate.LEVEL_BASED

        val totalSets: Int
        val totalQuestions: Int
        val totalPdfDocs: Int
        val totalPdfPages: Int
        val teacherInstalledCount: Int

        if (isLevelBased) {
            val activeLevels = data.levels
            totalSets = activeLevels.sumOf { maxOf(0, it.sets) }
            totalQuestions = activeLevels.sumOf { maxOf(0, it.questions) }
            totalPdfDocs = activeLevels.sumOf { maxOf(0, it.pdfDocs) }
            totalPdfPages = activeLevels.sumOf { maxOf(0, it.pdfPages) }
            // STRICT RULE: Only count levels explicitly marked as Teacher Portal installed!
            teacherInstalledCount = activeLevels.count { it.teacherPortalInstalled }
        } else {
            totalSets = maxOf(0, data.sets)
            totalQuestions = maxOf(0, data.questions)
            totalPdfDocs = maxOf(0, data.pdfDocs)
            totalPdfPages = maxOf(0, data.pdfPages)
            teacherInstalledCount = maxOf(0, data.teacherPortalQty)
        }

        // STRICT RULE: Student Portal is charged ONCE per topic (NEVER multiplied by levels!)
        val studentInstalledCount = if (data.studentPortalInstalled) 1 else 0

        val qAmt = totalQuestions.toLong() * maxOf(0L, data.questionRatePaise)
        val tPortalAmt = teacherInstalledCount.toLong() * maxOf(0L, data.teacherPortalRatePaise)
        val sPortalAmt = studentInstalledCount.toLong() * maxOf(0L, data.studentPortalRatePaise)
        // Page counts are preserved even when pdfChargeEnabled == false!
        val pdfAmt = if (data.pdfChargeEnabled) totalPdfPages.toLong() * maxOf(0L, data.pdfPageRatePaise) else 0L
        val printAmt = if (data.printingChargeEnabled) maxOf(0, data.printedPages).toLong() * maxOf(0L, data.printingRatePaise) else 0L

        val total = qAmt + tPortalAmt + sPortalAmt + pdfAmt + printAmt

        val updated = data.copy(
            questionTypingAmountPaise = qAmt,
            teacherPortalAmountPaise = tPortalAmt,
            studentPortalAmountPaise = sPortalAmt,
            pdfPrepAmountPaise = pdfAmt,
            printingAmountPaise = printAmt
        )
        val summary = QuestionWorkSummary(
            totalSets = totalSets,
            totalQuestions = totalQuestions,
            totalPdfDocs = totalPdfDocs,
            totalPdfPages = totalPdfPages,
            teacherPortalInstalledCount = teacherInstalledCount,
            studentPortalInstalledCount = studentInstalledCount,
            questionTypingAmountPaise = qAmt,
            teacherPortalAmountPaise = tPortalAmt,
            studentPortalAmountPaise = sPortalAmt,
            pdfPrepAmountPaise = pdfAmt,
            printingAmountPaise = printAmt,
            totalAmountPaise = total
        )
        return updated to summary
    }

    fun evaluateBioPointPaper(data: BioPointPaperStructuredData): Pair<BioPointPaperStructuredData, BioPointPaperResult> {
        val safePages = maxOf(0, data.pages)
        val safeImages = maxOf(0, data.images)
        val pageCharge = safePages.toLong() * maxOf(0L, data.pageRatePaise)
        // STRICT RULE: Zero images -> zero image charge
        val imageCharge = if (safeImages > 0) safeImages.toLong() * maxOf(0L, data.imageRatePaise) else 0L
        val total = pageCharge + imageCharge

        val updated = data.copy(
            pages = safePages,
            images = safeImages,
            pageChargePaise = pageCharge,
            imageChargePaise = imageCharge
        )
        return updated to BioPointPaperResult(pageCharge, imageCharge, total)
    }

    fun evaluatePackageProgress(deliverables: List<PackageDeliverableProgress>): PackageProgressSummary {
        val target = deliverables.sumOf { maxOf(0, it.targetQty) }
        val completed = deliverables.sumOf { maxOf(0, it.completedQty) }
        val pct = if (target > 0) {
            kotlin.math.round((completed.toDouble() / target.toDouble()) * 100.0).toInt().coerceIn(0, 100)
        } else 0
        return PackageProgressSummary(completed, target, pct)
    }
}
