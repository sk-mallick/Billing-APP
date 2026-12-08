package com.codemastersk.workledger

import com.codemastersk.workledger.data.entity.BillingTemplate
import com.codemastersk.workledger.data.model.BioPointPaperStructuredData
import com.codemastersk.workledger.data.model.LevelWorkRow
import com.codemastersk.workledger.data.model.PackageDeliverableProgress
import com.codemastersk.workledger.data.model.QuestionWorkStructuredData
import com.codemastersk.workledger.domain.StructuredBillingEngine
import org.junit.Assert.assertEquals
import org.junit.Test

class StructuredBillingEngineTest {

    @Test
    fun englishJibiReferenceDatasetCalculatesExact5715() {
        val vocab = QuestionWorkStructuredData(
            entryFormat = BillingTemplate.LEVEL_BASED,
            subject = "English",
            topic = "Vocabulary",
            questionRatePaise = 150L,
            teacherPortalRatePaise = 2000L,
            studentPortalRatePaise = 5000L,
            pdfPageRatePaise = 200L,
            levels = listOf(
                LevelWorkRow("Primary", sets = 15, questions = 300, pdfPages = 32, teacherPortalInstalled = true),
                LevelWorkRow("Middle", sets = 8, questions = 160, pdfPages = 18, teacherPortalInstalled = true),
                LevelWorkRow("High", sets = 4, questions = 80, pdfPages = 8, teacherPortalInstalled = true)
            ),
            studentPortalInstalled = true,
            pdfChargeEnabled = true
        )
        val antonyms = QuestionWorkStructuredData(
            entryFormat = BillingTemplate.LEVEL_BASED,
            subject = "English",
            topic = "Antonyms",
            questionRatePaise = 150L,
            teacherPortalRatePaise = 2000L,
            studentPortalRatePaise = 5000L,
            pdfPageRatePaise = 200L,
            levels = listOf(
                LevelWorkRow("Primary", sets = 17, questions = 340, pdfPages = 34, teacherPortalInstalled = true),
                LevelWorkRow("Middle", sets = 9, questions = 225, pdfPages = 18, teacherPortalInstalled = true),
                LevelWorkRow("High", sets = 27, questions = 523, pdfPages = 54, teacherPortalInstalled = true)
            ),
            studentPortalInstalled = true,
            pdfChargeEnabled = true
        )
        val synonyms = QuestionWorkStructuredData(
            entryFormat = BillingTemplate.LEVEL_BASED,
            subject = "English",
            topic = "Synonyms",
            questionRatePaise = 150L,
            teacherPortalRatePaise = 2000L,
            studentPortalRatePaise = 5000L,
            pdfPageRatePaise = 200L,
            levels = listOf(
                LevelWorkRow("Primary", sets = 24, questions = 360, pdfPages = 48, teacherPortalInstalled = true),
                LevelWorkRow("Middle", sets = 46, questions = 911, pdfPages = 92, teacherPortalInstalled = true),
                LevelWorkRow("High", sets = 13, questions = 251, pdfPages = 26, teacherPortalInstalled = true)
            ),
            studentPortalInstalled = true,
            pdfChargeEnabled = true
        )

        val (_, vSum) = StructuredBillingEngine.evaluateQuestionWork(vocab)
        val (_, aSum) = StructuredBillingEngine.evaluateQuestionWork(antonyms)
        val (_, sSum) = StructuredBillingEngine.evaluateQuestionWork(synonyms)

        // Individual topic totals
        assertEquals(103600L, vSum.totalAmountPaise) // Vocabulary: ₹1,036
        assertEquals(195400L, aSum.totalAmountPaise) // Antonyms: ₹1,954
        assertEquals(272500L, sSum.totalAmountPaise) // Synonyms: ₹2,725

        // Grand reference totals
        val all = listOf(vSum, aSum, sSum)
        assertEquals(163, all.sumOf { it.totalSets })
        assertEquals(3150, all.sumOf { it.totalQuestions })
        assertEquals(330, all.sumOf { it.totalPdfPages })
        assertEquals(9, all.sumOf { it.teacherPortalInstalledCount })
        assertEquals(3, all.sumOf { it.studentPortalInstalledCount })

        assertEquals(472500L, all.sumOf { it.questionTypingAmountPaise }) // ₹4,725
        assertEquals(18000L, all.sumOf { it.teacherPortalAmountPaise })   // ₹180
        assertEquals(15000L, all.sumOf { it.studentPortalAmountPaise })   // ₹150
        assertEquals(66000L, all.sumOf { it.pdfPrepAmountPaise })         // ₹660
        assertEquals(571500L, all.sumOf { it.totalAmountPaise })          // ₹5,715
    }

    @Test
    fun partialTeacherPortalAndSingleStudentPortalChargeRules() {
        // 3 levels typed, ONLY Primary installed on Teacher Portal -> ₹20 (NOT ₹60!)
        // Student Portal enabled for topic with 3 levels -> ₹50 (NOT 3 × ₹50!)
        // PDF charge disabled -> ₹0 PDF charge while 58 pages preserved!
        val data = QuestionWorkStructuredData(
            entryFormat = BillingTemplate.LEVEL_BASED,
            topic = "Tenses",
            questionRatePaise = 150L,
            teacherPortalRatePaise = 2000L,
            studentPortalRatePaise = 5000L,
            pdfPageRatePaise = 200L,
            levels = listOf(
                LevelWorkRow("Primary", sets = 5, questions = 100, pdfPages = 20, teacherPortalInstalled = true),
                LevelWorkRow("Middle", sets = 5, questions = 100, pdfPages = 20, teacherPortalInstalled = false),
                LevelWorkRow("High", sets = 5, questions = 100, pdfPages = 18, teacherPortalInstalled = false)
            ),
            studentPortalInstalled = true,
            pdfChargeEnabled = false
        )
        val (_, sum) = StructuredBillingEngine.evaluateQuestionWork(data)
        assertEquals(58, sum.totalPdfPages) // Preserved!
        assertEquals(0L, sum.pdfPrepAmountPaise)
        assertEquals(2000L, sum.teacherPortalAmountPaise) // ₹20
        assertEquals(5000L, sum.studentPortalAmountPaise) // ₹50
        assertEquals(45000L, sum.questionTypingAmountPaise) // 300 × ₹1.50 = ₹450
        assertEquals(52000L, sum.totalAmountPaise) // ₹450 + ₹20 + ₹50 = ₹520
    }

    @Test
    fun bioPointReferenceDatasetCalculatesExact535() {
        val papers = listOf(
            BioPointPaperStructuredData("BioPoint", "Class 12", pages = 3, images = 1),                // ₹65
            BioPointPaperStructuredData("VABA Classes", "Class 11", pages = 2, images = 0),            // ₹40
            BioPointPaperStructuredData("Talent Explore Academy", "Class 10", pages = 3, images = 2),  // ₹70
            BioPointPaperStructuredData("Talent Explore Academy", "Class 9", pages = 2, images = 1),   // ₹45
            BioPointPaperStructuredData("Talent Explore Academy", "Class 8", pages = 2, images = 0),   // ₹40
            BioPointPaperStructuredData("BioPoint", "Class 12", pages = 4, images = 5),                // ₹105
            BioPointPaperStructuredData("Talent Explore Academy", "Class 10", pages = 4, images = 6),  // ₹110
            BioPointPaperStructuredData("Talent Explore Academy", "Class 8", pages = 1, images = 0),   // ₹20
            BioPointPaperStructuredData("Talent Explore Academy", "Class 8", pages = 2, images = 0)    // ₹40
        )

        val results = papers.map { StructuredBillingEngine.evaluateBioPointPaper(it).second }
        assertEquals(9, results.size)
        assertEquals(6500L, results[0].totalAmountPaise)
        assertEquals(4000L, results[1].totalAmountPaise)
        assertEquals(0L, results[1].imageChargePaise)
        assertEquals(10500L, results[5].totalAmountPaise) // 4 pages + 5 images = ₹105

        assertEquals(23, papers.sumOf { it.pages })
        assertEquals(15, papers.sumOf { it.images })
        assertEquals(46000L, results.sumOf { it.pageChargePaise })  // ₹460
        assertEquals(7500L, results.sumOf { it.imageChargePaise })  // ₹75
        assertEquals(53500L, results.sumOf { it.totalAmountPaise }) // ₹535
    }

    @Test
    fun rndcMonthlyPackageProgressCalculatesExactPercentage() {
        val deliverables = listOf(
            PackageDeliverableProgress("Posters", targetQty = 4, completedQty = 3),
            PackageDeliverableProgress("Animated Videos", targetQty = 4, completedQty = 2),
            PackageDeliverableProgress("AI Videos", targetQty = 2, completedQty = 1),
            PackageDeliverableProgress("Normal Videos", targetQty = 2, completedQty = 2)
        )
        val prog = StructuredBillingEngine.evaluatePackageProgress(deliverables)
        assertEquals(8, prog.totalCompleted)
        assertEquals(12, prog.totalTarget)
        assertEquals(67, prog.completionPercent)
    }

    @Test
    fun wordFileTypingAndWorkingHoursCalculateExactAmounts() {
        val wordAmount = com.codemastersk.workledger.domain.BillingEngine.calculateItemAmountPaise(
            com.codemastersk.workledger.data.entity.BillingType.PER_PAGE,
            quantity = 10.0,
            ratePaise = 1300L // ₹13/page
        )
        assertEquals(13000L, wordAmount) // 10 × ₹13 = ₹130

        val hoursAmount = com.codemastersk.workledger.domain.BillingEngine.calculateItemAmountPaise(
            com.codemastersk.workledger.data.entity.BillingType.HOURLY,
            quantity = 2.5, // 2h 30m
            ratePaise = 6000L // ₹60/hr
        )
        assertEquals(15000L, hoursAmount) // 2.5 × ₹60 = ₹150
    }

    @Test
    fun customChargeModesCalculateExactAmounts() {
        val fixed = com.codemastersk.workledger.domain.BillingEngine.calculateItemAmountPaise(
            com.codemastersk.workledger.data.entity.BillingType.FIXED_AMOUNT,
            quantity = 1.0,
            ratePaise = 250000L // ₹2,500
        )
        assertEquals(250000L, fixed)

        val qtyBased = com.codemastersk.workledger.domain.BillingEngine.calculateItemAmountPaise(
            com.codemastersk.workledger.data.entity.BillingType.CUSTOM_UNIT,
            quantity = 6.0,
            ratePaise = 15000L // 6 × ₹150 = ₹900
        )
        assertEquals(90000L, qtyBased)

        val hourly = com.codemastersk.workledger.domain.BillingEngine.calculateItemAmountPaise(
            com.codemastersk.workledger.data.entity.BillingType.HOURLY,
            quantity = 1.5, // 1h 30m
            ratePaise = 20000L // ₹200/hr = ₹300
        )
        assertEquals(30000L, hourly)
    }
}
