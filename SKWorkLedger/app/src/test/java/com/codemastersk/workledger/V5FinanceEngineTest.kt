package com.codemastersk.workledger

import com.codemastersk.workledger.data.entity.*
import com.codemastersk.workledger.domain.FinanceEngine
import com.codemastersk.workledger.domain.MonthlyTargetStatus
import com.codemastersk.workledger.pdf.FinanceReportGenerator
import org.junit.Assert.*
import org.junit.Test
import java.util.Calendar

/**
 * Verifies all 10 mandatory Personal Finance calculation test cases (Section 36)
 * using isolated integer-paise test fixtures.
 */
class V5FinanceEngineTest {

    private fun dateMs(year: Int, month: Int, day: Int): Long =
        Calendar.getInstance().apply { set(year, month - 1, day, 12, 0, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis

    private val foodCat = FinanceCategoryEntity(id = 1, name = "Food & Dining", type = FinanceCategoryType.PERSONAL_EXPENSE, iconKey = "food")
    private val fuelCat = FinanceCategoryEntity(id = 2, name = "Petrol & Fuel", type = FinanceCategoryType.PERSONAL_EXPENSE, iconKey = "fuel")
    private val catsMap = mapOf(1L to foodCat, 2L to fuelCat)

    @Test
    fun test01_monthlyFinancialSummary() {
        val dec5 = dateMs(2026, 12, 5)
        val payment = PaymentEntity(id = 1, clientId = 1, paymentDateMillis = dec5, amountPaise = 1500000L, method = PaymentMethod.UPI)
        val receipts = FinanceEngine.extractClientReceiptsForPeriod(
            2026, 12, listOf(payment), emptyMap(), emptyMap(), emptyMap(), mapOf(1L to "Client A")
        )
        val txs = listOf(
            FinanceTransactionEntity(id = 1, transactionType = FinanceTxType.PERSONAL_EXPENSE, categoryId = 1L, amountPaise = 450000L, transactionDateMillis = dec5, reportingYear = 2026, reportingMonth = 12),
            FinanceTransactionEntity(id = 2, transactionType = FinanceTxType.SAVINGS_CONTRIBUTION, amountPaise = 300000L, transactionDateMillis = dec5, reportingYear = 2026, reportingMonth = 12, linkedSavingsPlanId = 10L)
        )
        val summary = FinanceEngine.calculateMonthlySummary(2026, 12, receipts, txs, catsMap)
        assertEquals(1500000L, summary.totalEarnedIncomePaise)
        assertEquals(450000L, summary.totalExpensesPaise)
        assertEquals(300000L, summary.netSavingsAllocationPaise)
        assertEquals(750000L, summary.availableSurplusPaise)
        assertEquals(20.0, summary.savingsRatePercent!!, 0.01)
    }

    @Test
    fun test02_crossMonthClientPaymentUsesActualReceivedDate() {
        val dec8 = dateMs(2026, 12, 8)
        val novBill = MonthlyBillEntity(id = 10, clientId = 1, billingYear = 2026, billingMonth = 11, invoiceNumber = "SK-202611-001", status = BillStatus.PAID, serviceSubtotalPaise = 500000L, totalAmountPaise = 500000L)
        val payment = PaymentEntity(id = 100, clientId = 1, paymentDateMillis = dec8, amountPaise = 500000L, method = PaymentMethod.UPI)
        val alloc = PaymentAllocationEntity(id = 1, paymentId = 100, billId = 10, allocatedPaise = 500000L)

        val novReceipts = FinanceEngine.extractClientReceiptsForPeriod(2026, 11, listOf(payment), mapOf(100L to listOf(alloc)), mapOf(10L to novBill), mapOf(10L to 500000L), mapOf(1L to "BioPoint"))
        val decReceipts = FinanceEngine.extractClientReceiptsForPeriod(2026, 12, listOf(payment), mapOf(100L to listOf(alloc)), mapOf(10L to novBill), mapOf(10L to 500000L), mapOf(1L to "BioPoint"))

        assertTrue("November must not receive December cash payment", novReceipts.isEmpty())
        assertEquals(1, decReceipts.size)
        assertEquals(500000L, decReceipts.first().earnedIncomePaise)
    }

    @Test
    fun test03_partialRdContributionTracksRemainingAccurately() {
        val rd = SavingsPlanEntity(id = 1, name = "Monthly RD", savingsType = SavingsType.RD, monthlyTargetPaise = 300000L, startDateMillis = dateMs(2026, 12, 1), startYear = 2026, startMonth = 12)
        val deposit = FinanceTransactionEntity(id = 1, transactionType = FinanceTxType.SAVINGS_CONTRIBUTION, amountPaise = 150000L, transactionDateMillis = dateMs(2026, 12, 10), reportingYear = 2026, reportingMonth = 12, linkedSavingsPlanId = 1L)
        val prog = FinanceEngine.evaluateSavingsPlanProgress(rd, listOf(deposit), 2026, 12)

        assertEquals(150000L, prog.currentMonthDepositedPaise)
        assertEquals(150000L, prog.currentMonthRemainingPaise)
        assertEquals(MonthlyTargetStatus.PARTIAL, prog.currentMonthStatus)
    }

    @Test
    fun test04_unconfirmedRecurringContributionDoesNotDeductSurplus() {
        val rd = SavingsPlanEntity(id = 1, name = "Monthly RD", savingsType = SavingsType.RD, monthlyTargetPaise = 300000L, startDateMillis = dateMs(2026, 12, 1), startYear = 2026, startMonth = 12)
        val prog = FinanceEngine.evaluateSavingsPlanProgress(rd, emptyList(), 2026, 12)
        assertEquals(0L, prog.currentMonthDepositedPaise)
        assertEquals(300000L, prog.currentMonthRemainingPaise)
        assertEquals(MonthlyTargetStatus.NOT_RECORDED, prog.currentMonthStatus)

        val payment = PaymentEntity(id = 1, clientId = 1, paymentDateMillis = dateMs(2026, 12, 5), amountPaise = 1000000L)
        val receipts = FinanceEngine.extractClientReceiptsForPeriod(2026, 12, listOf(payment), emptyMap(), emptyMap(), emptyMap(), mapOf(1L to "Client"))
        val summary = FinanceEngine.calculateMonthlySummary(2026, 12, receipts, emptyList(), catsMap)
        assertEquals(0L, summary.netSavingsAllocationPaise)
        assertEquals(1000000L, summary.availableSurplusPaise)
    }

    @Test
    fun test05_monthlyExpenseReconciliationSetsExactTotal() {
        val rec = FinanceEngine.computeMonthlyCategoryReconciliation(
            existingCategoryTotalPaise = 50000L,
            enteredAmountPaise = 200000L
        )
        assertEquals(150000L, rec.setTotalDeltaPaise)
        assertEquals(200000L, rec.setTotalResultPaise)
        assertEquals(250000L, rec.addAdditionalResultPaise)
    }

    @Test
    fun test06_fdPrincipalDeductedOnlyInDepositMonth() {
        val dec1 = dateMs(2026, 12, 1)
        val fdTx = FinanceTransactionEntity(id = 1, transactionType = FinanceTxType.SAVINGS_CONTRIBUTION, amountPaise = 1000000L, transactionDateMillis = dec1, reportingYear = 2026, reportingMonth = 12, linkedSavingsPlanId = 5L)

        val decSummary = FinanceEngine.calculateMonthlySummary(2026, 12, emptyList(), listOf(fdTx), catsMap)
        val janSummary = FinanceEngine.calculateMonthlySummary(2027, 1, emptyList(), emptyList(), catsMap)

        assertEquals(1000000L, decSummary.netSavingsAllocationPaise)
        assertEquals(0L, janSummary.netSavingsAllocationPaise)
    }

    @Test
    fun test07_negativeSurplusNeverClampedAndHidesPositiveSegment() {
        val dec5 = dateMs(2026, 12, 5)
        val payment = PaymentEntity(id = 1, clientId = 1, paymentDateMillis = dec5, amountPaise = 500000L)
        val receipts = FinanceEngine.extractClientReceiptsForPeriod(2026, 12, listOf(payment), emptyMap(), emptyMap(), emptyMap(), mapOf(1L to "Client"))
        val txs = listOf(
            FinanceTransactionEntity(id = 1, transactionType = FinanceTxType.PERSONAL_EXPENSE, categoryId = 1L, amountPaise = 400000L, transactionDateMillis = dec5, reportingYear = 2026, reportingMonth = 12),
            FinanceTransactionEntity(id = 2, transactionType = FinanceTxType.SAVINGS_CONTRIBUTION, amountPaise = 300000L, transactionDateMillis = dec5, reportingYear = 2026, reportingMonth = 12, linkedSavingsPlanId = 1L)
        )
        val summary = FinanceEngine.calculateMonthlySummary(2026, 12, receipts, txs, catsMap)
        assertEquals(-200000L, summary.availableSurplusPaise)
        assertEquals("−₹2,000", FinanceEngine.formatSignedCurrency(summary.availableSurplusPaise, "₹"))

        val segs = FinanceEngine.computeDistributionSegments(summary)
        assertTrue(segs.isDeficit)
        assertEquals(0f, segs.surplusRatio, 0.0001f)
    }

    @Test
    fun test08_clientReimbursementHasZeroArtificialEarnedProfit() {
        val dec8 = dateMs(2026, 12, 8)
        // ₹600 pendrive purchased for BioPoint and reimbursed in full
        val bill = MonthlyBillEntity(id = 20, clientId = 1, billingYear = 2026, billingMonth = 12, invoiceNumber = "SK-202612-001", status = BillStatus.PAID, serviceSubtotalPaise = 0L, reimbursableExpenseSubtotalPaise = 60000L, totalAmountPaise = 60000L)
        val payment = PaymentEntity(id = 200, clientId = 1, paymentDateMillis = dec8, amountPaise = 60000L)
        val alloc = PaymentAllocationEntity(id = 1, paymentId = 200, billId = 20, allocatedPaise = 60000L)
        val purchase = FinanceTransactionEntity(id = 1, transactionType = FinanceTxType.CLIENT_PURCHASE, amountPaise = 60000L, transactionDateMillis = dec8, reportingYear = 2026, reportingMonth = 12, linkedClientExpenseId = 99L)

        val receipts = FinanceEngine.extractClientReceiptsForPeriod(2026, 12, listOf(payment), mapOf(200L to listOf(alloc)), mapOf(20L to bill), mapOf(20L to 60000L), mapOf(1L to "BioPoint"))
        val summary = FinanceEngine.calculateMonthlySummary(2026, 12, receipts, listOf(purchase), catsMap)

        assertEquals(60000L, summary.grossClientReceiptsPaise)
        assertEquals(60000L, summary.confirmedReimbursementRecoveredPaise)
        assertEquals(0L, summary.earnedClientIncomePaise)
        assertEquals(0L, summary.personalExpensesPaise)
        assertEquals(60000L, summary.clientPurchasesPaise)
        assertEquals(0L, summary.availableSurplusPaise)
    }

    @Test
    fun test09_savingsWithdrawalSeparatesPrincipalFromInterest() {
        val dec15 = dateMs(2026, 12, 15)
        val txs = listOf(
            FinanceTransactionEntity(id = 1, transactionType = FinanceTxType.SAVINGS_WITHDRAWAL, amountPaise = 500000L, transactionDateMillis = dec15, reportingYear = 2026, reportingMonth = 12, linkedSavingsPlanId = 5L),
            FinanceTransactionEntity(id = 2, transactionType = FinanceTxType.SAVINGS_INTEREST, amountPaise = 20000L, transactionDateMillis = dec15, reportingYear = 2026, reportingMonth = 12, linkedSavingsPlanId = 5L)
        )
        val summary = FinanceEngine.calculateMonthlySummary(2026, 12, emptyList(), txs, catsMap)
        assertEquals(20000L, summary.savingsInterestIncomePaise)
        assertEquals(20000L, summary.totalEarnedIncomePaise) // Principal ₹5,000 is NOT earned income!
        assertEquals(500000L, summary.savingsPrincipalWithdrawnPaise)
        assertEquals(-500000L, summary.netSavingsAllocationPaise)
    }

    @Test
    fun test10_paymentCorrectionAndMultiInvoiceSingleCounting() {
        val dec10 = dateMs(2026, 12, 10)
        // One ₹10,000 payment split across TWO invoices must still count strictly ONCE!
        val payment = PaymentEntity(id = 50, clientId = 1, paymentDateMillis = dec10, amountPaise = 1000000L)
        val allocs = listOf(
            PaymentAllocationEntity(1, 50, 1, 600000L),
            PaymentAllocationEntity(2, 50, 2, 400000L)
        )
        val r1 = FinanceEngine.extractClientReceiptsForPeriod(2026, 12, listOf(payment), mapOf(50L to allocs), emptyMap(), emptyMap(), mapOf(1L to "Client"))
        assertEquals(1, r1.size)
        assertEquals(1000000L, r1.first().grossAmountPaise)

        // Edited payment updates immediately
        val edited = payment.copy(amountPaise = 850000L)
        val rEdited = FinanceEngine.extractClientReceiptsForPeriod(2026, 12, listOf(edited), mapOf(50L to allocs), emptyMap(), emptyMap(), mapOf(1L to "Client"))
        assertEquals(850000L, rEdited.first().grossAmountPaise)

        // Reversed payment disappears immediately
        val reversed = payment.copy(isReversed = true)
        val rRev = FinanceEngine.extractClientReceiptsForPeriod(2026, 12, listOf(reversed), mapOf(50L to allocs), emptyMap(), emptyMap(), mapOf(1L to "Client"))
        assertTrue(rRev.isEmpty())

        // Report filename check
        assertEquals("SK_WorkLedger_Finance_December_2026.pdf", FinanceReportGenerator.buildMonthlyReportFilename(12, 2026, "pdf"))
    }

    @Test
    fun test11_v51OwnerScenario9675Income2000Expenses3000Rd() {
        val dec6 = dateMs(2026, 12, 6)
        val payment = PaymentEntity(id = 77, clientId = 1, paymentDateMillis = dec6, amountPaise = 967500L)
        val receipts = FinanceEngine.extractClientReceiptsForPeriod(2026, 12, listOf(payment), emptyMap(), emptyMap(), emptyMap(), mapOf(1L to "Client"))
        val foodExp = FinanceTransactionEntity(
            id = 1, transactionType = FinanceTxType.PERSONAL_EXPENSE, categoryId = 1L,
            amountPaise = 200000L, transactionDateMillis = dec6, reportingYear = 2026, reportingMonth = 12
        )

        // Before confirming RD deposit: unconfirmed ₹3,000 RD must NOT reduce surplus!
        val beforeRd = FinanceEngine.calculateMonthlySummary(2026, 12, receipts, listOf(foodExp), catsMap)
        assertEquals(967500L, beforeRd.totalEarnedIncomePaise)
        assertEquals(200000L, beforeRd.totalExpensesPaise)
        assertEquals(0L, beforeRd.netSavingsAllocationPaise)
        assertEquals(767500L, beforeRd.availableSurplusPaise)

        // After confirming ₹3,000 RD deposit: expected surplus = ₹9,675 - ₹2,000 - ₹3,000 = ₹4,675
        val rdDeposit = FinanceTransactionEntity(
            id = 2, transactionType = FinanceTxType.SAVINGS_CONTRIBUTION,
            amountPaise = 300000L, transactionDateMillis = dec6, reportingYear = 2026, reportingMonth = 12, linkedSavingsPlanId = 1L
        )
        val afterRd = FinanceEngine.calculateMonthlySummary(2026, 12, receipts, listOf(foodExp, rdDeposit), catsMap)
        assertEquals(967500L, afterRd.totalEarnedIncomePaise)
        assertEquals(200000L, afterRd.totalExpensesPaise)
        assertEquals(300000L, afterRd.netSavingsAllocationPaise)
        assertEquals(467500L, afterRd.availableSurplusPaise)
    }
}
