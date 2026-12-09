package com.codemastersk.workledger

import com.codemastersk.workledger.data.entity.*
import com.codemastersk.workledger.domain.FinanceEngine
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Calendar

/**
 * Verifies all 10 mandatory V5.2.0 Finance & Savings test cases (Section 30: Tests A through J)
 * plus live deposit preview accuracy.
 */
class V52SavingsAndFinanceTest {

    private fun dateMs(y: Int, m: Int, d: Int): Long =
        Calendar.getInstance().apply { set(y, m - 1, d, 12, 0, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis

    private val rdPlan = SavingsPlanEntity(
        id = 1, name = "Monthly RD", savingsType = SavingsType.RD,
        monthlyTargetPaise = 300000L, startDateMillis = dateMs(2026, 8, 1), startYear = 2026, startMonth = 8
    )
    private val fdPlan = SavingsPlanEntity(
        id = 2, name = "SBI FD", savingsType = SavingsType.FD,
        principalAmountPaise = 600000L, startDateMillis = dateMs(2026, 9, 1), startYear = 2026, startMonth = 9
    )
    private val foodCat = FinanceCategoryEntity(id = 1, name = "Food & Dining", type = FinanceCategoryType.PERSONAL_EXPENSE, iconKey = "food")
    private val catsMap = mapOf(1L to foodCat)

    private fun receipt9675(year: Int, month: Int) = FinanceEngine.extractClientReceiptsForPeriod(
        year, month,
        listOf(PaymentEntity(id = 1, clientId = 1, paymentDateMillis = dateMs(year, month, 6), amountPaise = 967500L)),
        emptyMap(), emptyMap(), emptyMap(), mapOf(1L to "Client")
    )

    @Test
    fun testA_confirmedDepositWithDeduction() {
        val dep = FinanceTransactionEntity(
            id = 1, transactionType = FinanceTxType.SAVINGS_CONTRIBUTION, amountPaise = 300000L,
            transactionDateMillis = dateMs(2026, 12, 10), reportingYear = 2026, reportingMonth = 12,
            linkedSavingsPlanId = rdPlan.id, isCompleted = true, deductFromMonthlyBalance = true
        )
        val summary = FinanceEngine.calculateMonthlySummary(2026, 12, receipt9675(2026, 12), listOf(dep), catsMap)
        val cum = FinanceEngine.calculateCumulativeSavings(listOf(rdPlan), listOf(dep))
        assertEquals(667500L, summary.availableSurplusPaise)
        assertEquals(300000L, summary.netSavingsAllocationPaise)
        assertEquals(300000L, cum.totalConfirmedSavingsPaise)

        val preview = FinanceEngine.previewDepositImpact(967500L, 300000L, isCompleted = true, deductFromMonthlyBalance = true)
        assertEquals(300000L, preview.addedToConfirmedSavingsPaise)
        assertEquals(300000L, preview.monthlyDeductionPaise)
        assertEquals(667500L, preview.availableAfterDepositPaise)
    }

    @Test
    fun testB_confirmedDepositWithoutDeduction() {
        val dep = FinanceTransactionEntity(
            id = 1, transactionType = FinanceTxType.SAVINGS_CONTRIBUTION, amountPaise = 300000L,
            transactionDateMillis = dateMs(2026, 12, 10), reportingYear = 2026, reportingMonth = 12,
            linkedSavingsPlanId = rdPlan.id, isCompleted = true, deductFromMonthlyBalance = false
        )
        val summary = FinanceEngine.calculateMonthlySummary(2026, 12, receipt9675(2026, 12), listOf(dep), catsMap)
        val cum = FinanceEngine.calculateCumulativeSavings(listOf(rdPlan), listOf(dep))
        assertEquals(967500L, summary.availableSurplusPaise)
        assertEquals(0L, summary.netSavingsAllocationPaise)
        assertEquals(300000L, cum.totalConfirmedSavingsPaise)

        val preview = FinanceEngine.previewDepositImpact(967500L, 300000L, isCompleted = true, deductFromMonthlyBalance = false)
        assertEquals(300000L, preview.addedToConfirmedSavingsPaise)
        assertEquals(0L, preview.monthlyDeductionPaise)
        assertEquals(967500L, preview.availableAfterDepositPaise)
    }

    @Test
    fun testC_pendingDepositAddsZeroToSavingsAndZeroDeduction() {
        val pending = FinanceTransactionEntity(
            id = 1, transactionType = FinanceTxType.SAVINGS_CONTRIBUTION, amountPaise = 300000L,
            transactionDateMillis = dateMs(2026, 12, 10), reportingYear = 2026, reportingMonth = 12,
            linkedSavingsPlanId = rdPlan.id, isCompleted = false, deductFromMonthlyBalance = true
        )
        val summary = FinanceEngine.calculateMonthlySummary(2026, 12, receipt9675(2026, 12), listOf(pending), catsMap)
        val cum = FinanceEngine.calculateCumulativeSavings(listOf(rdPlan), listOf(pending))
        assertEquals(967500L, summary.availableSurplusPaise)
        assertEquals(0L, summary.netSavingsAllocationPaise)
        assertEquals(0L, cum.totalConfirmedSavingsPaise)
        assertEquals(1, cum.pendingDepositsCount)
        assertEquals(300000L, cum.pendingDepositsPaise)

        val preview = FinanceEngine.previewDepositImpact(967500L, 300000L, isCompleted = false, deductFromMonthlyBalance = true)
        assertEquals(0L, preview.addedToConfirmedSavingsPaise)
        assertEquals(0L, preview.monthlyDeductionPaise)
        assertEquals(967500L, preview.availableAfterDepositPaise)
    }

    @Test
    fun testD_combinedExpenditureAndDeductibleSavings() {
        val exp = FinanceTransactionEntity(
            id = 1, transactionType = FinanceTxType.PERSONAL_EXPENSE, categoryId = 1L,
            amountPaise = 200000L, transactionDateMillis = dateMs(2026, 12, 5), reportingYear = 2026, reportingMonth = 12
        )
        val dep = FinanceTransactionEntity(
            id = 2, transactionType = FinanceTxType.SAVINGS_CONTRIBUTION, amountPaise = 300000L,
            transactionDateMillis = dateMs(2026, 12, 10), reportingYear = 2026, reportingMonth = 12,
            linkedSavingsPlanId = rdPlan.id, isCompleted = true, deductFromMonthlyBalance = true
        )
        val summary = FinanceEngine.calculateMonthlySummary(2026, 12, receipt9675(2026, 12), listOf(exp, dep), catsMap)
        assertEquals(467500L, summary.availableSurplusPaise)
    }

    @Test
    fun testE_monthSwitchingKeepsCumulativeSavingsConstantAt18000() {
        val allSavTxs = listOf(
            FinanceTransactionEntity(id = 1, transactionType = FinanceTxType.SAVINGS_CONTRIBUTION, amountPaise = 300000L, transactionDateMillis = dateMs(2026, 8, 10), reportingYear = 2026, reportingMonth = 8, linkedSavingsPlanId = rdPlan.id, isCompleted = true, deductFromMonthlyBalance = true),
            FinanceTransactionEntity(id = 2, transactionType = FinanceTxType.SAVINGS_CONTRIBUTION, amountPaise = 300000L, transactionDateMillis = dateMs(2026, 9, 10), reportingYear = 2026, reportingMonth = 9, linkedSavingsPlanId = rdPlan.id, isCompleted = true, deductFromMonthlyBalance = true),
            FinanceTransactionEntity(id = 3, transactionType = FinanceTxType.SAVINGS_CONTRIBUTION, amountPaise = 300000L, transactionDateMillis = dateMs(2026, 10, 10), reportingYear = 2026, reportingMonth = 10, linkedSavingsPlanId = rdPlan.id, isCompleted = true, deductFromMonthlyBalance = true),
            FinanceTransactionEntity(id = 4, transactionType = FinanceTxType.SAVINGS_CONTRIBUTION, amountPaise = 300000L, transactionDateMillis = dateMs(2026, 11, 10), reportingYear = 2026, reportingMonth = 11, linkedSavingsPlanId = rdPlan.id, isCompleted = true, deductFromMonthlyBalance = true),
            FinanceTransactionEntity(id = 5, transactionType = FinanceTxType.SAVINGS_CONTRIBUTION, amountPaise = 600000L, transactionDateMillis = dateMs(2026, 9, 15), reportingYear = 2026, reportingMonth = 9, linkedSavingsPlanId = fdPlan.id, isCompleted = true, deductFromMonthlyBalance = false)
        )
        // Overall confirmed savings = ₹12,000 RD + ₹6,000 FD = ₹18,000 independent of viewing Nov or Dec
        val cum = FinanceEngine.calculateCumulativeSavings(listOf(rdPlan, fdPlan), allSavTxs)
        assertEquals(1200000L, cum.rdTotalPaise)
        assertEquals(600000L, cum.fdTotalPaise)
        assertEquals(1800000L, cum.totalConfirmedSavingsPaise)

        val novSummary = FinanceEngine.calculateMonthlySummary(2026, 11, receipt9675(2026, 11), allSavTxs.filter { it.reportingMonth == 11 }, catsMap)
        val decSummary = FinanceEngine.calculateMonthlySummary(2026, 12, receipt9675(2026, 12), allSavTxs.filter { it.reportingMonth == 12 }, catsMap)
        assertEquals(300000L, novSummary.netSavingsAllocationPaise)
        assertEquals(667500L, novSummary.availableSurplusPaise)
        assertEquals(0L, decSummary.netSavingsAllocationPaise)
        assertEquals(967500L, decSummary.availableSurplusPaise)
    }

    @Test
    fun testF_retrospectiveDepositAppliesToActualDepositMonth() {
        val nov15 = dateMs(2026, 11, 15)
        val (ry, rm) = FinanceEngine.periodOfMillis(nov15)
        assertEquals(2026, ry)
        assertEquals(11, rm)
        val dep = FinanceTransactionEntity(
            id = 1, transactionType = FinanceTxType.SAVINGS_CONTRIBUTION, amountPaise = 300000L,
            transactionDateMillis = nov15, reportingYear = ry, reportingMonth = rm,
            linkedSavingsPlanId = rdPlan.id, isCompleted = true, deductFromMonthlyBalance = true
        )
        val novSummary = FinanceEngine.calculateMonthlySummary(2026, 11, receipt9675(2026, 11), listOf(dep), catsMap)
        val decSummary = FinanceEngine.calculateMonthlySummary(2026, 12, receipt9675(2026, 12), emptyList(), catsMap)
        assertEquals(300000L, novSummary.netSavingsAllocationPaise)
        assertEquals(0L, decSummary.netSavingsAllocationPaise)
    }

    @Test
    fun testG_editDeductionFlagUpdatesMonthlySurplusWithoutChangingCumulativeSavings() {
        val original = FinanceTransactionEntity(
            id = 1, transactionType = FinanceTxType.SAVINGS_CONTRIBUTION, amountPaise = 300000L,
            transactionDateMillis = dateMs(2026, 12, 10), reportingYear = 2026, reportingMonth = 12,
            linkedSavingsPlanId = rdPlan.id, isCompleted = true, deductFromMonthlyBalance = true
        )
        val edited = original.copy(deductFromMonthlyBalance = false)

        val before = FinanceEngine.calculateMonthlySummary(2026, 12, receipt9675(2026, 12), listOf(original), catsMap)
        val after = FinanceEngine.calculateMonthlySummary(2026, 12, receipt9675(2026, 12), listOf(edited), catsMap)
        assertEquals(667500L, before.availableSurplusPaise)
        assertEquals(967500L, after.availableSurplusPaise)
        assertEquals(300000L, FinanceEngine.calculateCumulativeSavings(listOf(rdPlan), listOf(edited)).totalConfirmedSavingsPaise)
    }

    @Test
    fun testH_pendingToCompletedUpdatesSavingsAndDeductionExactlyOnce() {
        val pending = FinanceTransactionEntity(
            id = 1, transactionType = FinanceTxType.SAVINGS_CONTRIBUTION, amountPaise = 300000L,
            transactionDateMillis = dateMs(2026, 12, 1), reportingYear = 2026, reportingMonth = 12,
            linkedSavingsPlanId = rdPlan.id, isCompleted = false, deductFromMonthlyBalance = true
        )
        val confirmed = pending.copy(isCompleted = true, transactionDateMillis = dateMs(2026, 12, 9))

        assertEquals(0L, FinanceEngine.calculateCumulativeSavings(listOf(rdPlan), listOf(pending)).totalConfirmedSavingsPaise)
        assertEquals(300000L, FinanceEngine.calculateCumulativeSavings(listOf(rdPlan), listOf(confirmed)).totalConfirmedSavingsPaise)
        assertEquals(667500L, FinanceEngine.calculateMonthlySummary(2026, 12, receipt9675(2026, 12), listOf(confirmed), catsMap).availableSurplusPaise)
    }

    @Test
    fun testI_deleteConfirmedDepositReversesSavingsAndMonthlyDeduction() {
        val dep = FinanceTransactionEntity(
            id = 1, transactionType = FinanceTxType.SAVINGS_CONTRIBUTION, amountPaise = 300000L,
            transactionDateMillis = dateMs(2026, 12, 10), reportingYear = 2026, reportingMonth = 12,
            linkedSavingsPlanId = rdPlan.id, isCompleted = true, deductFromMonthlyBalance = true
        )
        assertEquals(300000L, FinanceEngine.calculateCumulativeSavings(listOf(rdPlan), listOf(dep)).totalConfirmedSavingsPaise)
        assertEquals(667500L, FinanceEngine.calculateMonthlySummary(2026, 12, receipt9675(2026, 12), listOf(dep), catsMap).availableSurplusPaise)

        // After deletion (empty list)
        assertEquals(0L, FinanceEngine.calculateCumulativeSavings(listOf(rdPlan), emptyList()).totalConfirmedSavingsPaise)
        assertEquals(967500L, FinanceEngine.calculateMonthlySummary(2026, 12, receipt9675(2026, 12), emptyList(), catsMap).availableSurplusPaise)
    }

    @Test
    fun testJ_monthlyExpenseReconciliationSetsExact2000Not2500() {
        val rec = FinanceEngine.computeMonthlyCategoryReconciliation(
            existingCategoryTotalPaise = 50000L,
            enteredAmountPaise = 200000L
        )
        assertEquals(150000L, rec.setTotalDeltaPaise)
        assertEquals(200000L, rec.setTotalResultPaise)
        assertEquals(250000L, rec.addAdditionalResultPaise)
    }

    @Test
    fun testK_savingsDistributionPercentagesExcludePendingAndHandleEmpty() {
        // Empty confirmed savings -> all zeros cleanly
        val emptyCum = FinanceEngine.calculateCumulativeSavings(listOf(rdPlan, fdPlan), emptyList())
        val emptyDist = FinanceEngine.calculateSavingsDistribution(emptyCum)
        assertEquals(0f, emptyDist.rdRatio, 0.0001f)
        assertEquals(0f, emptyDist.fdRatio, 0.0001f)
        assertEquals(0f, emptyDist.generalRatio, 0.0001f)

        // RD ₹12,000 + FD ₹6,000 + Pending RD ₹3,000 (excluded!) -> 66.7% RD, 33.3% FD, 0% General
        val txs = listOf(
            FinanceTransactionEntity(id = 1, transactionType = FinanceTxType.SAVINGS_CONTRIBUTION, amountPaise = 1200000L, transactionDateMillis = dateMs(2026, 10, 1), reportingYear = 2026, reportingMonth = 10, linkedSavingsPlanId = rdPlan.id, isCompleted = true, deductFromMonthlyBalance = false),
            FinanceTransactionEntity(id = 2, transactionType = FinanceTxType.SAVINGS_CONTRIBUTION, amountPaise = 600000L, transactionDateMillis = dateMs(2026, 10, 1), reportingYear = 2026, reportingMonth = 10, linkedSavingsPlanId = fdPlan.id, isCompleted = true, deductFromMonthlyBalance = false),
            FinanceTransactionEntity(id = 3, transactionType = FinanceTxType.SAVINGS_CONTRIBUTION, amountPaise = 300000L, transactionDateMillis = dateMs(2026, 11, 1), reportingYear = 2026, reportingMonth = 11, linkedSavingsPlanId = rdPlan.id, isCompleted = false, deductFromMonthlyBalance = false)
        )
        val cum = FinanceEngine.calculateCumulativeSavings(listOf(rdPlan, fdPlan), txs)
        assertEquals(1800000L, cum.totalConfirmedSavingsPaise)
        val dist = FinanceEngine.calculateSavingsDistribution(cum)
        assertEquals(66.7, dist.rdPercent, 0.01)
        assertEquals(33.3, dist.fdPercent, 0.01)
        assertEquals(0.0, dist.generalPercent, 0.01)
        assertEquals(0f, dist.generalRatio, 0.0001f)
    }

    @Test
    fun testL_rdYearMonthSlotsDetectCompletedAndPartialMonths() {
        val txs = listOf(
            // Aug: full ₹3,000 completed -> must be locked against duplicates
            FinanceTransactionEntity(id = 1, transactionType = FinanceTxType.SAVINGS_CONTRIBUTION, amountPaise = 300000L, transactionDateMillis = dateMs(2026, 8, 10), reportingYear = 2026, reportingMonth = 8, linkedSavingsPlanId = rdPlan.id, isCompleted = true, deductFromMonthlyBalance = false),
            // Sep: partial ₹1,500 completed -> must remain selectable with ₹1,500 remaining
            FinanceTransactionEntity(id = 2, transactionType = FinanceTxType.SAVINGS_CONTRIBUTION, amountPaise = 150000L, transactionDateMillis = dateMs(2026, 9, 10), reportingYear = 2026, reportingMonth = 9, linkedSavingsPlanId = rdPlan.id, isCompleted = true, deductFromMonthlyBalance = false),
            // Oct: pending ₹3,000 -> NOT completed, full ₹3,000 remaining
            FinanceTransactionEntity(id = 3, transactionType = FinanceTxType.SAVINGS_CONTRIBUTION, amountPaise = 300000L, transactionDateMillis = dateMs(2026, 10, 10), reportingYear = 2026, reportingMonth = 10, linkedSavingsPlanId = rdPlan.id, isCompleted = false, deductFromMonthlyBalance = false)
        )
        val slots = FinanceEngine.evaluateRdYearMonthSlots(rdPlan, txs, 2026).associateBy { it.month }
        assertEquals(true, slots[8]!!.isCompleted)
        assertEquals(0L, slots[8]!!.remainingPaise)
        assertEquals(false, slots[9]!!.isCompleted)
        assertEquals(true, slots[9]!!.isPartial)
        assertEquals(150000L, slots[9]!!.remainingPaise)
        assertEquals(false, slots[10]!!.isCompleted)
        assertEquals(300000L, slots[10]!!.remainingPaise)
        assertEquals(false, slots[11]!!.isCompleted)
        assertEquals(300000L, slots[11]!!.remainingPaise)
    }

    @Test
    fun testM_distributionPercentFormattingMaxOneDecimal() {
        assertEquals("66.7%", FinanceEngine.formatDistributionPercent(66.666))
        assertEquals("33.3%", FinanceEngine.formatDistributionPercent(33.333))
        assertEquals("50%", FinanceEngine.formatDistributionPercent(50.0))
        assertEquals("100%", FinanceEngine.formatDistributionPercent(100.0))
        assertEquals("0%", FinanceEngine.formatDistributionPercent(0.0))
    }

    @Test
    fun testN_confirmedSavedThisMonthIncludesNonDeductedAndExcludesPending() {
        val txs = listOf(
            // Confirmed & deducted: ₹3,000
            FinanceTransactionEntity(id = 1, transactionType = FinanceTxType.SAVINGS_CONTRIBUTION, amountPaise = 300000L, transactionDateMillis = dateMs(2026, 12, 5), reportingYear = 2026, reportingMonth = 12, linkedSavingsPlanId = rdPlan.id, isCompleted = true, deductFromMonthlyBalance = true),
            // Confirmed & NOT deducted (from existing savings): ₹5,000
            FinanceTransactionEntity(id = 2, transactionType = FinanceTxType.SAVINGS_CONTRIBUTION, amountPaise = 500000L, transactionDateMillis = dateMs(2026, 12, 6), reportingYear = 2026, reportingMonth = 12, linkedSavingsPlanId = fdPlan.id, isCompleted = true, deductFromMonthlyBalance = false),
            // Pending deposit: ₹2,000 (must NOT count in confirmedSavedThisMonth or availableSurplus)
            FinanceTransactionEntity(id = 3, transactionType = FinanceTxType.SAVINGS_CONTRIBUTION, amountPaise = 200000L, transactionDateMillis = dateMs(2026, 12, 7), reportingYear = 2026, reportingMonth = 12, linkedSavingsPlanId = rdPlan.id, isCompleted = false, deductFromMonthlyBalance = true)
        )
        val summary = FinanceEngine.calculateMonthlySummary(
            year = 2026, month = 12,
            clientReceipts = receipt9675(2026, 12), // ₹9,675 received
            monthTransactions = txs,
            categoriesById = emptyMap()
        )
        // Saved this month = ₹3,000 + ₹5,000 = ₹8,000 (excludes ₹2,000 pending)
        assertEquals(800000L, summary.confirmedSavedThisMonthPaise)
        // Monthly deduction = ₹3,000 only -> Estimated Available = ₹9,675 - ₹3,000 = ₹6,675
        assertEquals(300000L, summary.netSavingsAllocationPaise)
        assertEquals(667500L, summary.availableSurplusPaise)
    }

    @Test
    fun testO_rdYearMonthSlotsExposePendingFlagSeparatelyFromCompleted() {
        val txs = listOf(
            FinanceTransactionEntity(id = 1, transactionType = FinanceTxType.SAVINGS_CONTRIBUTION, amountPaise = 300000L, transactionDateMillis = dateMs(2026, 10, 10), reportingYear = 2026, reportingMonth = 10, linkedSavingsPlanId = rdPlan.id, isCompleted = false, deductFromMonthlyBalance = false)
        )
        val slots = FinanceEngine.evaluateRdYearMonthSlots(rdPlan, txs, 2026).associateBy { it.month }
        assertEquals(false, slots[10]!!.isCompleted)
        assertEquals(true, slots[10]!!.hasPending)
        assertEquals(300000L, slots[10]!!.pendingPaise)
        assertEquals(false, slots[11]!!.hasPending)
    }
}
