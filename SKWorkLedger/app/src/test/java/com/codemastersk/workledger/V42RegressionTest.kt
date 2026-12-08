package com.codemastersk.workledger

import com.codemastersk.workledger.data.entity.*
import com.codemastersk.workledger.data.model.*
import com.codemastersk.workledger.domain.BillingEngine
import com.codemastersk.workledger.domain.InvoiceDisplayHelper
import com.codemastersk.workledger.domain.StructuredBillingEngine
import com.google.gson.Gson
import org.junit.Assert.*
import org.junit.Test

class V42RegressionTest {

    private val gson = Gson()

    @Test
    fun exactHourlyDurationFormattingAndPaiseCalculation() {
        assertEquals("0 min", BillingEngine.formatMinutesDuration(0))
        assertEquals("25 min", BillingEngine.formatMinutesDuration(25))
        assertEquals("1 hr", BillingEngine.formatMinutesDuration(60))
        assertEquals("1 hr 30 min", BillingEngine.formatMinutesDuration(90))
        assertEquals("30 hr 25 min", BillingEngine.formatMinutesDuration(1825))

        val rawDecimal = 30.0 + (25.0 / 60.0) // 30.416666666666668
        assertEquals(1825, BillingEngine.decimalHoursToMinutes(rawDecimal))
        assertEquals("30 hr 25 min", BillingEngine.formatDurationHours(rawDecimal))

        // Exact paise math: 1825 min * ₹60/hr = ₹1,825.00 = 182500 paise (zero float drift)
        assertEquals(182500L, BillingEngine.calculateHourlyAmountPaise(1825, 6000L))
        assertEquals(182500L, BillingEngine.calculateItemAmountPaise(BillingType.HOURLY, rawDecimal, 6000L))

        val hourlyItem = BillItemEntity(
            billId = 1,
            section = ItemSection.SERVICE,
            itemName = "Working Hours",
            billingType = BillingType.HOURLY,
            unitLabel = "hour",
            quantity = rawDecimal,
            ratePaise = 6000L,
            amountPaise = 182500L
        )
        val (basis, rate) = InvoiceDisplayHelper.resolveTableBasisAndRate(hourlyItem, gson, "₹")
        assertEquals("30 hr 25 min", basis)
        assertEquals("₹60/hr", rate)
        assertFalse("Must never show raw repeating decimal", basis.contains("30.416"))
    }

    @Test
    fun englishJibiNovember2026ReconcilesExactlyTo7540() {
        val (vocab, vocabSum) = StructuredBillingEngine.evaluateQuestionWork(
            QuestionWorkStructuredData(
                entryFormat = BillingTemplate.LEVEL_BASED, topic = "Vocabulary",
                levels = listOf(
                    LevelWorkRow("Primary", 15, 300, 0, 32, true),
                    LevelWorkRow("Middle", 8, 160, 0, 18, true),
                    LevelWorkRow("High", 4, 80, 0, 8, true)
                ),
                studentPortalInstalled = true, pdfChargeEnabled = true
            )
        )
        val (ant, antSum) = StructuredBillingEngine.evaluateQuestionWork(
            QuestionWorkStructuredData(
                entryFormat = BillingTemplate.LEVEL_BASED, topic = "Antonyms",
                levels = listOf(
                    LevelWorkRow("Primary", 17, 340, 0, 34, true),
                    LevelWorkRow("Middle", 9, 225, 0, 18, true),
                    LevelWorkRow("High", 27, 523, 0, 54, true)
                ),
                studentPortalInstalled = true, pdfChargeEnabled = true
            )
        )
        val (syn, synSum) = StructuredBillingEngine.evaluateQuestionWork(
            QuestionWorkStructuredData(
                entryFormat = BillingTemplate.LEVEL_BASED, topic = "Synonyms",
                levels = listOf(
                    LevelWorkRow("Primary", 24, 360, 0, 48, true),
                    LevelWorkRow("Middle", 46, 911, 0, 92, true),
                    LevelWorkRow("High", 13, 251, 0, 26, true)
                ),
                studentPortalInstalled = true, pdfChargeEnabled = true
            )
        )

        val hoursQty = 30.0 + (25.0 / 60.0)
        val hoursAmt = BillingEngine.calculateItemAmountPaise(BillingType.HOURLY, hoursQty, 6000L)
        assertEquals(182500L, hoursAmt)

        val items = listOf(
            BillItemEntity(billId = 1, section = ItemSection.SERVICE, itemName = "Antonyms", billingType = BillingType.FIXED_AMOUNT, unitLabel = "topic", quantity = 1.0, ratePaise = antSum.totalAmountPaise, amountPaise = antSum.totalAmountPaise, templateType = BillingTemplate.LEVEL_BASED, structuredDataJson = gson.toJson(ant)),
            BillItemEntity(billId = 1, section = ItemSection.SERVICE, itemName = "Synonyms", billingType = BillingType.FIXED_AMOUNT, unitLabel = "topic", quantity = 1.0, ratePaise = synSum.totalAmountPaise, amountPaise = synSum.totalAmountPaise, templateType = BillingTemplate.LEVEL_BASED, structuredDataJson = gson.toJson(syn)),
            BillItemEntity(billId = 1, section = ItemSection.SERVICE, itemName = "Vocabulary", billingType = BillingType.FIXED_AMOUNT, unitLabel = "topic", quantity = 1.0, ratePaise = vocabSum.totalAmountPaise, amountPaise = vocabSum.totalAmountPaise, templateType = BillingTemplate.LEVEL_BASED, structuredDataJson = gson.toJson(vocab)),
            BillItemEntity(billId = 1, section = ItemSection.SERVICE, itemName = "Working Hours", billingType = BillingType.HOURLY, unitLabel = "hour", quantity = hoursQty, ratePaise = 6000L, amountPaise = hoursAmt)
        )

        val totals = BillingEngine.calculateBillTotals(items, emptyList())
        assertEquals(754000L, totals.currentMonthTotalPaise)

        // 3 payments: ₹1,825 + ₹3,000 + ₹2,715 = ₹7,540
        val paid = 182500L + 300000L + 271500L
        assertEquals(0L, BillingEngine.computeRemainingBalancePaise(totals.currentMonthTotalPaise, paid))
    }

    @Test
    fun buildNextMonthDraftItemsNeverCopiesHistoricalTopicsOrFixedEntries() {
        val prevItems = listOf(
            BillItemEntity(billId = 1, section = ItemSection.SERVICE, itemName = "Antonyms", billingType = BillingType.FIXED_AMOUNT, quantity = 1.0, ratePaise = 195400L, amountPaise = 195400L, templateType = BillingTemplate.LEVEL_BASED, structuredDataJson = "{\"topic\":\"Antonyms\"}"),
            BillItemEntity(billId = 1, section = ItemSection.SERVICE, itemName = "Synonyms", billingType = BillingType.FIXED_AMOUNT, quantity = 1.0, ratePaise = 272500L, amountPaise = 272500L, templateType = BillingTemplate.LEVEL_BASED, structuredDataJson = "{\"topic\":\"Synonyms\"}"),
            BillItemEntity(billId = 1, section = ItemSection.SERVICE, itemName = "Question Paper", billingType = BillingType.FIXED_AMOUNT, quantity = 1.0, ratePaise = 53500L, amountPaise = 53500L, templateType = BillingTemplate.MULTI_COMPONENT, structuredDataJson = "{\"pages\":23}"),
            BillItemEntity(billId = 1, section = ItemSection.PROJECT, itemName = "Initial Development", billingType = BillingType.FIXED_AMOUNT, quantity = 1.0, ratePaise = 200000L, amountPaise = 200000L),
            BillItemEntity(billId = 1, section = ItemSection.SERVICE, itemName = "Working Hours", billingType = BillingType.HOURLY, unitLabel = "hour", quantity = 30.0, ratePaise = 6000L, amountPaise = 180000L)
        )
        val copied = BillingEngine.buildNextMonthDraftItems(prevItems, targetBillId = 2)
        assertEquals(1, copied.size)
        assertEquals("Working Hours", copied.first().itemName)
        assertEquals(0.0, copied.first().quantity, 0.0001)
        assertEquals(0L, copied.first().amountPaise)
        assertEquals("", copied.first().structuredDataJson)
    }

    @Test
    fun unconfirmedDraftItemsAreExcludedFromTotals() {
        val confirmed = BillItemEntity(
            billId = 1, section = ItemSection.SERVICE, itemName = "Confirmed Work",
            billingType = BillingType.FIXED_AMOUNT, quantity = 1.0, ratePaise = 100000L, amountPaise = 100000L
        )
        val draftJson = gson.toJson(QuestionWorkStructuredData(topic = "Idioms", isDraft = true))
        val unconfirmedDraft = BillItemEntity(
            billId = 1, section = ItemSection.SERVICE, itemName = "Idioms",
            billingType = BillingType.FIXED_AMOUNT, quantity = 1.0, ratePaise = 50000L, amountPaise = 50000L,
            templateType = BillingTemplate.LEVEL_BASED, structuredDataJson = draftJson
        )
        assertTrue(BillingEngine.isUnconfirmedDraftItem(unconfirmedDraft))
        assertFalse(BillingEngine.isUnconfirmedDraftItem(confirmed))

        val totals = BillingEngine.calculateBillTotals(listOf(confirmed, unconfirmedDraft), emptyList())
        assertEquals(100000L, totals.currentMonthTotalPaise)
        assertTrue(InvoiceDisplayHelper.resolveUiRowSubtitle(unconfirmedDraft, gson, "₹").contains("Draft"))
    }

    @Test
    fun serviceWorkConfigRoundTripAndLegacyCompatibility() {
        val legacyEmpty = ServiceWorkConfig.parse("")
        assertEquals("", legacyEmpty.entryFormat)
        assertEquals(SubjectInputMode.OPTIONAL_TEXT, legacyEmpty.subjectMode)
        assertEquals(TopicInputMode.SUGGESTIONS, legacyEmpty.topicMode)

        val legacyLevel = ServiceWorkConfig.parse(BillingTemplate.LEVEL_BASED)
        assertEquals(BillingTemplate.LEVEL_BASED, legacyLevel.entryFormat)

        val custom = ServiceWorkConfig(
            entryFormat = BillingTemplate.LEVEL_BASED,
            subjectMode = SubjectInputMode.HIDDEN,
            topicMode = TopicInputMode.SUGGESTIONS
        )
        val parsed = ServiceWorkConfig.parse(custom.encode())
        assertEquals(custom, parsed)
    }

    @Test
    fun clientFriendlyPdfFilenames() {
        assertEquals(
            "EnglishJibi_Classes_November_2026_Invoice.pdf",
            InvoiceDisplayHelper.buildDocumentFilename("EnglishJibi Classes", 11, 2026, DocumentType.MONTHLY_INVOICE)
        )
        assertEquals(
            "EnglishJibi_Classes_November_2026_Work_Report.pdf",
            InvoiceDisplayHelper.buildDocumentFilename("EnglishJibi Classes", 11, 2026, DocumentType.DETAILED_WORK_REPORT)
        )
        assertEquals(
            "BioPoint_November_2026_Payment_Statement.pdf",
            InvoiceDisplayHelper.buildDocumentFilename("BioPoint", 11, 2026, DocumentType.PAYMENT_STATEMENT)
        )
        assertEquals(
            "RN_Design_Construction_November_2026_Invoice.pdf",
            InvoiceDisplayHelper.buildDocumentFilename("RN Design & Construction", 11, 2026, DocumentType.MONTHLY_INVOICE)
        )
        assertEquals(
            "EnglishJibi_Classes_06_Dec_2026_Receipt_RCPT-42.pdf",
            InvoiceDisplayHelper.buildReceiptFilename("EnglishJibi Classes", "06 Dec 2026", 42L)
        )
    }
}
