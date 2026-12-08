package com.codemastersk.workledger

import com.codemastersk.workledger.data.entity.BillItemEntity
import com.codemastersk.workledger.data.entity.BillStatus
import com.codemastersk.workledger.data.entity.BillingTemplate
import com.codemastersk.workledger.data.entity.BillingType
import com.codemastersk.workledger.data.entity.ExpenseItemEntity
import com.codemastersk.workledger.data.entity.ItemSection
import com.codemastersk.workledger.data.model.BioPointPaperStructuredData
import com.codemastersk.workledger.data.model.LevelWorkRow
import com.codemastersk.workledger.data.model.QuestionWorkStructuredData
import com.codemastersk.workledger.domain.BillingEngine
import com.codemastersk.workledger.domain.StructuredBillingEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Version 4.0 Comprehensive Calculation, Monetary Validation & Boundary Test Suite.
 * Verifies every mandatory Section 20 test case independently in integer paise.
 */
class V4FinancialAndValidationTest {

    @Test
    fun section20MandatoryUnitCalculations() {
        // 1. 100 questions × ₹1.50 = ₹150
        assertEquals(15000L, BillingEngine.calculateItemAmountPaise(BillingType.PER_QUESTION, 100.0, 150L))

        // 2. 10 Word pages × ₹13 = ₹130
        assertEquals(13000L, BillingEngine.calculateItemAmountPaise(BillingType.PER_PAGE, 10.0, 1300L))

        // 3. 2.5 hours × ₹60 = ₹150
        assertEquals(15000L, BillingEngine.calculateItemAmountPaise(BillingType.HOURLY, 2.5, 6000L))

        // 4. 3 Teacher Portal levels × ₹20 = ₹60
        // 5. 1 Student Portal topic × ₹50 = ₹50
        // 6. 58 PDF pages × ₹2 = ₹116
        val qWork = QuestionWorkStructuredData(
            entryFormat = BillingTemplate.LEVEL_BASED,
            subject = "English",
            topic = "Grammar",
            questionRatePaise = 150L,
            teacherPortalRatePaise = 2000L,
            studentPortalRatePaise = 5000L,
            pdfPageRatePaise = 200L,
            levels = listOf(
                LevelWorkRow("Primary", sets = 5, questions = 100, pdfPages = 20, teacherPortalInstalled = true),
                LevelWorkRow("Middle", sets = 5, questions = 0, pdfPages = 20, teacherPortalInstalled = true),
                LevelWorkRow("High", sets = 5, questions = 0, pdfPages = 18, teacherPortalInstalled = true)
            ),
            studentPortalInstalled = true,
            pdfChargeEnabled = true
        )
        val (_, qSum) = StructuredBillingEngine.evaluateQuestionWork(qWork)
        assertEquals(15000L, qSum.questionTypingAmountPaise)
        assertEquals(6000L, qSum.teacherPortalAmountPaise)
        assertEquals(5000L, qSum.studentPortalAmountPaise)
        assertEquals(11600L, qSum.pdfPrepAmountPaise)
        assertEquals(37600L, qSum.totalAmountPaise)

        // 7. 4 BioPoint pages × ₹20 + 5 images × ₹5 = ₹105
        val (_, bpSum) = StructuredBillingEngine.evaluateBioPointPaper(
            BioPointPaperStructuredData("BioPoint", "Class 12", pages = 4, pageRatePaise = 2000L, images = 5, imageRatePaise = 500L)
        )
        assertEquals(8000L, bpSum.pageChargePaise)
        assertEquals(2500L, bpSum.imageChargePaise)
        assertEquals(10500L, bpSum.totalAmountPaise)

        // 8. Custom fixed charge of ₹1,500 = ₹1,500
        assertEquals(150000L, BillingEngine.calculateItemAmountPaise(BillingType.FIXED_AMOUNT, 1.0, 150000L))

        // 9. 3 units × ₹125.50 = ₹376.50
        assertEquals(37650L, BillingEngine.calculateItemAmountPaise(BillingType.CUSTOM_UNIT, 3.0, 12550L))

        // 10. ₹2,500 invoice − ₹1,000 allocated payment = ₹1,500 outstanding (PARTIALLY_PAID)
        val invoiceTotal = 250000L
        val allocated = 100000L
        assertEquals(150000L, BillingEngine.computeRemainingBalancePaise(invoiceTotal, allocated))
        assertEquals(BillStatus.PARTIALLY_PAID, BillingEngine.computeFinalizedBillStatus(invoiceTotal, allocated))
    }

    @Test
    fun strictCurrencyParserHandlesValidPastedAndInvalidInputs() {
        // Valid whole, decimals, pasted commas/₹, leading zeros
        assertEquals(BillingEngine.CurrencyParseResult.Valid(150000L), BillingEngine.parseStrictCurrencyPaise("1500"))
        assertEquals(BillingEngine.CurrencyParseResult.Valid(150050L), BillingEngine.parseStrictCurrencyPaise("₹ 1,500.50"))
        assertEquals(BillingEngine.CurrencyParseResult.Valid(75L), BillingEngine.parseStrictCurrencyPaise("0.75"))
        assertEquals(BillingEngine.CurrencyParseResult.Valid(50L), BillingEngine.parseStrictCurrencyPaise(".50"))
        assertEquals(BillingEngine.CurrencyParseResult.Valid(0L), BillingEngine.parseStrictCurrencyPaise("0"))
        assertEquals(BillingEngine.CurrencyParseResult.Valid(1200L), BillingEngine.parseStrictCurrencyPaise("0012"))

        // Empty
        assertEquals(BillingEngine.CurrencyParseResult.Empty, BillingEngine.parseStrictCurrencyPaise(""))
        assertEquals(BillingEngine.CurrencyParseResult.Empty, BillingEngine.parseStrictCurrencyPaise("   "))
        assertEquals(BillingEngine.CurrencyParseResult.Empty, BillingEngine.parseStrictCurrencyPaise(null))

        // Invalid: >2 decimals, non-numeric, bare dot, negative, multiple dots
        assertTrue(BillingEngine.parseStrictCurrencyPaise("12.345") is BillingEngine.CurrencyParseResult.Invalid)
        assertTrue(BillingEngine.parseStrictCurrencyPaise("abc") is BillingEngine.CurrencyParseResult.Invalid)
        assertTrue(BillingEngine.parseStrictCurrencyPaise(".") is BillingEngine.CurrencyParseResult.Invalid)
        assertTrue(BillingEngine.parseStrictCurrencyPaise("-500") is BillingEngine.CurrencyParseResult.Invalid)
        assertTrue(BillingEngine.parseStrictCurrencyPaise("10.2.3") is BillingEngine.CurrencyParseResult.Invalid)

        // Live preview helper remains safe on intermediate states
        assertEquals(0L, BillingEngine.rupeesToPaise("."))
        assertEquals(0L, BillingEngine.rupeesToPaise(""))
        assertEquals(150000L, BillingEngine.rupeesToPaise("1,500"))
    }

    @Test
    fun billTotalsCombineServicesCustomChargesReimbursableExpensesAndDiscountsAccurately() {
        val items = listOf(
            BillItemEntity(billId = 1, section = ItemSection.SERVICE, itemName = "Working Hours", billingType = BillingType.HOURLY, quantity = 2.5, ratePaise = 6000L),
            BillItemEntity(billId = 1, section = ItemSection.PROJECT, itemName = "Custom Module", billingType = BillingType.FIXED_AMOUNT, quantity = 1.0, ratePaise = 150000L),
            BillItemEntity(billId = 1, section = ItemSection.SERVICE, itemName = "Custom Units", billingType = BillingType.CUSTOM_UNIT, quantity = 3.0, ratePaise = 12550L)
        )
        val expenses = listOf(
            ExpenseItemEntity(billId = 1, itemName = "64GB Pen Drive", quantity = 1.0, unitPricePaise = 55000L, isReimbursable = true),
            ExpenseItemEntity(billId = 1, itemName = "Internal Coffee", quantity = 1.0, unitPricePaise = 20000L, isReimbursable = false)
        )
        val totals = BillingEngine.calculateBillTotals(items, expenses, discountPaise = 2650L, adjustmentPaise = 0L, taxPaise = 0L)
        assertEquals(52650L, totals.serviceSubtotalPaise)   // ₹150 + ₹376.50 = ₹526.50
        assertEquals(150000L, totals.projectSubtotalPaise)  // ₹1,500
        assertEquals(55000L, totals.reimbursableExpenseSubtotalPaise) // ₹550
        assertEquals(20000L, totals.nonReimbursableExpenseSubtotalPaise) // excluded from total
        // ₹526.50 + ₹1,500 + ₹550 - ₹26.50 = ₹2,550.00
        assertEquals(255000L, totals.currentMonthTotalPaise)
    }

    @Test
    fun indianCurrencyFormattingAndPaiseRoundTrip() {
        assertEquals("₹1,500", BillingEngine.formatCurrency(150000L))
        assertEquals("₹376.50", BillingEngine.formatCurrency(37650L))
        assertEquals("₹1,25,450.75", BillingEngine.formatCurrency(12545075L))
        assertEquals("1500", BillingEngine.paiseToRupeesString(150000L))
        assertEquals("376.50", BillingEngine.paiseToRupeesString(37650L))
    }
}
