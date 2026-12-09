package com.codemastersk.workledger.domain

import com.codemastersk.workledger.data.entity.*
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Calendar

/**
 * Pure Kotlin personal finance calculation engine.
 * All monetary amounts are in exact integer paise (₹1 = 100 paise).
 * Zero Android dependencies so every financial invariant is 100% JVM unit-testable.
 */
data class ClientReceiptEntry(
    val payment: PaymentEntity,
    val clientName: String,
    val grossAmountPaise: Long,
    val confirmedReimbursementPaise: Long,
    val earnedIncomePaise: Long,
    val reimbursementAmbiguous: Boolean
)

data class CategoryExpenseBreakdown(
    val categoryId: Long,
    val categoryName: String,
    val categoryType: String,
    val iconKey: String,
    val totalPaise: Long,
    val transactionCount: Int,
    val sharePercent: Double
)

enum class MonthlyTargetStatus { NOT_RECORDED, PARTIAL, COMPLETED, NOT_APPLICABLE }

data class SavingsPlanProgress(
    val plan: SavingsPlanEntity,
    val totalConfirmedDepositsPaise: Long,
    val totalPendingDepositsPaise: Long = 0L,
    val totalWithdrawnPrincipalPaise: Long,
    val totalInterestReceivedPaise: Long,
    val netSavedBalancePaise: Long,
    val currentMonthDepositedPaise: Long,
    val currentMonthTargetPaise: Long,
    val currentMonthRemainingPaise: Long,
    val currentMonthStatus: MonthlyTargetStatus,
    val overallProgressPercent: Double
)

/**
 * Overall all-time accumulated confirmed savings, completely independent of selected month.
 */
data class CumulativeSavingsSummary(
    val totalConfirmedSavingsPaise: Long,
    val rdTotalPaise: Long,
    val fdTotalPaise: Long,
    val otherSavingsTotalPaise: Long,
    val pendingDepositsCount: Int,
    val pendingDepositsPaise: Long
)

data class DepositImpactPreview(
    val addedToConfirmedSavingsPaise: Long,
    val monthlyDeductionPaise: Long,
    val availableAfterDepositPaise: Long
)

data class SavingsDistribution(
    val rdRatio: Float,
    val fdRatio: Float,
    val generalRatio: Float,
    val rdPercent: Double,
    val fdPercent: Double,
    val generalPercent: Double
)

data class RdMonthSlotStatus(
    val year: Int,
    val month: Int,
    val targetPaise: Long,
    val confirmedPaise: Long,
    val remainingPaise: Long,
    val isCompleted: Boolean,
    val isPartial: Boolean,
    val pendingPaise: Long = 0L,
    val hasPending: Boolean = false
)

data class DistributionSegments(
    val expenseRatio: Float,
    val savingsRatio: Float,
    val surplusRatio: Float,
    val isDeficit: Boolean
)

data class MonthlyFinanceSummary(
    val year: Int,
    val month: Int,
    val grossClientReceiptsPaise: Long,
    val confirmedReimbursementRecoveredPaise: Long,
    val earnedClientIncomePaise: Long,
    val otherIncomePaise: Long,
    val savingsInterestIncomePaise: Long,
    val totalEarnedIncomePaise: Long,
    val totalCashInflowsPaise: Long,
    val personalExpensesPaise: Long,
    val businessExpensesPaise: Long,
    val clientPurchasesPaise: Long,
    val withdrawalPenaltiesPaise: Long,
    val expenseRefundsPaise: Long,
    val totalExpensesPaise: Long, // personal + business + penalties - refunds (excl. reimbursed client purchases)
    val totalCashOutflowsForExpensesPaise: Long, // includes actual client purchases paid out of pocket
    val savingsContributionsPaise: Long,
    val savingsPrincipalWithdrawnPaise: Long,
    val netSavingsAllocationPaise: Long, // contributions - principal withdrawn
    val availableSurplusPaise: Long, // cash inflows - cash expense outflows - net savings allocation (may be negative!)
    val savingsRatePercent: Double?, // null when earned income <= 0
    val budgetAmountPaise: Long?, // null when budget disabled
    val budgetRemainingPaise: Long?,
    val hasRecordedExpenses: Boolean,
    val hasAmbiguousReimbursement: Boolean,
    val categoryBreakdown: List<CategoryExpenseBreakdown>,
    val confirmedSavedThisMonthPaise: Long = 0L // all confirmed savings contributions in this month (excl. pending)
)

data class YearlyFinanceMonthRow(
    val month: Int,
    val earnedIncomePaise: Long,
    val totalExpensesPaise: Long,
    val netSavingsPaise: Long,
    val surplusPaise: Long
)

data class YearlyFinanceSummary(
    val year: Int,
    val totalEarnedIncomePaise: Long,
    val totalExpensesPaise: Long,
    val totalPersonalExpensesPaise: Long,
    val totalBusinessExpensesPaise: Long,
    val totalNetSavingsPaise: Long,
    val totalSurplusPaise: Long,
    val months: List<YearlyFinanceMonthRow>
)

data class MonthlyCategoryReconciliation(
    val existingTotalPaise: Long,
    val enteredAmountPaise: Long,
    val setTotalDeltaPaise: Long,
    val setTotalResultPaise: Long,
    val addAdditionalResultPaise: Long
)

object FinanceEngine {

    fun periodOfMillis(millis: Long): Pair<Int, Int> {
        val cal = Calendar.getInstance().apply { timeInMillis = millis }
        return cal.get(Calendar.YEAR) to (cal.get(Calendar.MONTH) + 1)
    }

    /**
     * Derives actual client cash receipts for a target (year, month) directly from
     * existing PaymentEntity records using the ACTUAL payment received date (paymentDateMillis).
     * Reversed payments are excluded; multi-invoice payments are counted strictly ONCE.
     */
    fun extractClientReceiptsForPeriod(
        year: Int,
        month: Int,
        payments: List<PaymentEntity>,
        allocationsByPaymentId: Map<Long, List<PaymentAllocationEntity>>,
        billsById: Map<Long, MonthlyBillEntity>,
        totalAllocatedByBillId: Map<Long, Long>,
        clientNamesById: Map<Long, String>
    ): List<ClientReceiptEntry> {
        return payments
            .asSequence()
            .filter { !it.isReversed && it.amountPaise > 0L }
            .filter {
                val (py, pm) = periodOfMillis(it.paymentDateMillis)
                py == year && pm == month
            }
            .sortedByDescending { it.paymentDateMillis }
            .map { p ->
                val allocs = allocationsByPaymentId[p.id].orEmpty()
                var confirmedReimb = 0L
                var ambiguous = false

                for (alloc in allocs) {
                    val bill = billsById[alloc.billId] ?: continue
                    val billReimb = bill.reimbursableExpenseSubtotalPaise
                    if (billReimb <= 0L) continue
                    val servicePart = bill.serviceSubtotalPaise + bill.projectSubtotalPaise
                    val totalBillPaid = totalAllocatedByBillId[bill.id] ?: alloc.allocatedPaise
                    when {
                        // Bill consists solely of reimbursable expenses -> allocation is unambiguously reimbursement
                        servicePart <= 0L -> confirmedReimb += minOf(alloc.allocatedPaise, billReimb)
                        // Full payment settles the entire bill in this single payment -> unambiguous reimbursement split
                        alloc.allocatedPaise >= bill.totalAmountPaise && bill.totalAmountPaise > 0L ->
                            confirmedReimb += minOf(billReimb, alloc.allocatedPaise)
                        // Bill is fully paid across multiple payments; only attribute on final/full settlement if no ambiguity
                        totalBillPaid >= bill.totalAmountPaise && allocs.size == 1 && p.amountPaise >= billReimb && servicePart > 0L ->
                            ambiguous = true
                        else -> ambiguous = true
                    }
                }
                confirmedReimb = confirmedReimb.coerceIn(0L, p.amountPaise)
                ClientReceiptEntry(
                    payment = p,
                    clientName = clientNamesById[p.clientId] ?: "Client",
                    grossAmountPaise = p.amountPaise,
                    confirmedReimbursementPaise = confirmedReimb,
                    earnedIncomePaise = p.amountPaise - confirmedReimb,
                    reimbursementAmbiguous = ambiguous
                )
            }
            .toList()
    }

    /**
     * Computes complete, consistent monthly finance summary using integer paise arithmetic.
     * Negative surplus is NEVER clamped to zero.
     */
    fun calculateMonthlySummary(
        year: Int,
        month: Int,
        clientReceipts: List<ClientReceiptEntry>,
        monthTransactions: List<FinanceTransactionEntity>,
        categoriesById: Map<Long, FinanceCategoryEntity>,
        activeBudgetPaise: Long? = null
    ): MonthlyFinanceSummary {
        val grossClient = clientReceipts.sumOf { it.grossAmountPaise }
        val confirmedReimb = clientReceipts.sumOf { it.confirmedReimbursementPaise }
        val earnedClient = clientReceipts.sumOf { it.earnedIncomePaise }
        val hasAmbiguousReimb = clientReceipts.any { it.reimbursementAmbiguous }

        var otherIncome = 0L
        var interestIncome = 0L
        var personalExp = 0L
        var businessExp = 0L
        var clientPurchases = 0L
        var penalties = 0L
        var refunds = 0L
        var savingsIn = 0L
        var confirmedSavedThisMonth = 0L
        var savingsOutPrincipal = 0L

        val categoryTotals = mutableMapOf<Long, Long>()
        val categoryCounts = mutableMapOf<Long, Int>()
        var hasExpenseTx = false

        for (tx in monthTransactions) {
            when (tx.transactionType) {
                FinanceTxType.OTHER_INCOME -> otherIncome += tx.amountPaise
                FinanceTxType.SAVINGS_INTEREST -> interestIncome += tx.amountPaise
                FinanceTxType.PERSONAL_EXPENSE -> {
                    personalExp += tx.amountPaise
                    hasExpenseTx = true
                    tx.categoryId?.let { cid ->
                        categoryTotals[cid] = (categoryTotals[cid] ?: 0L) + tx.amountPaise
                        categoryCounts[cid] = (categoryCounts[cid] ?: 0) + 1
                    }
                }
                FinanceTxType.BUSINESS_EXPENSE -> {
                    businessExp += tx.amountPaise
                    hasExpenseTx = true
                    tx.categoryId?.let { cid ->
                        categoryTotals[cid] = (categoryTotals[cid] ?: 0L) + tx.amountPaise
                        categoryCounts[cid] = (categoryCounts[cid] ?: 0) + 1
                    }
                }
                FinanceTxType.CLIENT_PURCHASE -> {
                    // Tracked as actual cash outflow, separate from ordinary personal expenses
                    clientPurchases += tx.amountPaise
                }
                FinanceTxType.SAVINGS_PENALTY -> {
                    penalties += tx.amountPaise
                }
                FinanceTxType.EXPENSE_REFUND -> {
                    refunds += tx.amountPaise
                    tx.categoryId?.let { cid ->
                        categoryTotals[cid] = (categoryTotals[cid] ?: 0L) - tx.amountPaise
                    }
                }
                FinanceTxType.SAVINGS_CONTRIBUTION -> {
                    // Track all confirmed savings contributions for this month (excl. pending)
                    if (tx.isCompleted) {
                        confirmedSavedThisMonth += tx.amountPaise
                        // Only CONFIRMED deposits with deductFromMonthlyBalance enabled reduce this month's available surplus
                        if (tx.deductFromMonthlyBalance) {
                            savingsIn += tx.amountPaise
                        }
                    }
                }
                FinanceTxType.SAVINGS_WITHDRAWAL -> {
                    if (tx.isCompleted && tx.deductFromMonthlyBalance) {
                        savingsOutPrincipal += tx.amountPaise
                    }
                }
                FinanceTxType.INTERNAL_TRANSFER -> {
                    // Neutral transfer between savings plans: neither income nor new savings
                }
            }
        }

        val totalEarnedIncome = earnedClient + otherIncome + interestIncome
        val totalCashInflows = grossClient + otherIncome + interestIncome

        // Ordinary expenditure (personal + business + withdrawal penalties - refunds); never double-counts client purchases as personal
        val totalExpenses = personalExp + businessExp + penalties - refunds
        val totalCashOutflowsForExpenses = totalExpenses + clientPurchases

        val netSavings = savingsIn - savingsOutPrincipal
        val availableSurplus = totalCashInflows - totalCashOutflowsForExpenses - netSavings

        val savingsRate: Double? = if (totalEarnedIncome > 0L) {
            BigDecimal(netSavings)
                .multiply(BigDecimal(100))
                .divide(BigDecimal(totalEarnedIncome), 1, RoundingMode.HALF_UP)
                .toDouble()
        } else {
            null
        }

        val positiveBreakdownDenom = categoryTotals.values.filter { it > 0L }.sum().coerceAtLeast(1L)
        val breakdown = categoryTotals
            .filter { it.value > 0L }
            .map { (cid, amt) ->
                val cat = categoriesById[cid]
                val pct = BigDecimal(amt)
                    .multiply(BigDecimal(100))
                    .divide(BigDecimal(positiveBreakdownDenom), 1, RoundingMode.HALF_UP)
                    .toDouble()
                CategoryExpenseBreakdown(
                    categoryId = cid,
                    categoryName = cat?.name ?: "Other",
                    categoryType = cat?.type ?: FinanceCategoryType.PERSONAL_EXPENSE,
                    iconKey = cat?.iconKey ?: "other",
                    totalPaise = amt,
                    transactionCount = categoryCounts[cid] ?: 1,
                    sharePercent = pct
                )
            }
            .sortedByDescending { it.totalPaise }

        val budgetVal = activeBudgetPaise?.takeIf { it > 0L }
        val budgetRem = budgetVal?.let { it - totalExpenses }

        return MonthlyFinanceSummary(
            year = year,
            month = month,
            grossClientReceiptsPaise = grossClient,
            confirmedReimbursementRecoveredPaise = confirmedReimb,
            earnedClientIncomePaise = earnedClient,
            otherIncomePaise = otherIncome,
            savingsInterestIncomePaise = interestIncome,
            totalEarnedIncomePaise = totalEarnedIncome,
            totalCashInflowsPaise = totalCashInflows,
            personalExpensesPaise = personalExp,
            businessExpensesPaise = businessExp,
            clientPurchasesPaise = clientPurchases,
            withdrawalPenaltiesPaise = penalties,
            expenseRefundsPaise = refunds,
            totalExpensesPaise = totalExpenses,
            totalCashOutflowsForExpensesPaise = totalCashOutflowsForExpenses,
            savingsContributionsPaise = savingsIn,
            savingsPrincipalWithdrawnPaise = savingsOutPrincipal,
            netSavingsAllocationPaise = netSavings,
            availableSurplusPaise = availableSurplus,
            savingsRatePercent = savingsRate,
            budgetAmountPaise = budgetVal,
            budgetRemainingPaise = budgetRem,
            hasRecordedExpenses = hasExpenseTx,
            hasAmbiguousReimbursement = hasAmbiguousReimb,
            categoryBreakdown = breakdown,
            confirmedSavedThisMonthPaise = confirmedSavedThisMonth
        )
    }

    /**
     * Computes segmented distribution ratios for the overview bar.
     * When expenditure + savings exceed inflows (deficit / negative surplus),
     * surplusRatio is strictly 0f so no misleading green positive segment is ever drawn!
     */
    fun computeDistributionSegments(summary: MonthlyFinanceSummary): DistributionSegments {
        val exp = summary.totalCashOutflowsForExpensesPaise.coerceAtLeast(0L)
        val sav = summary.netSavingsAllocationPaise.coerceAtLeast(0L)
        val surp = summary.availableSurplusPaise
        val isDeficit = surp < 0L
        val positiveSurp = if (surp > 0L) surp else 0L
        val denom = (exp + sav + positiveSurp).toFloat()
        if (denom <= 0f) {
            return DistributionSegments(0f, 0f, 0f, isDeficit)
        }
        return DistributionSegments(
            expenseRatio = exp / denom,
            savingsRatio = sav / denom,
            surplusRatio = if (isDeficit) 0f else (positiveSurp / denom),
            isDeficit = isDeficit
        )
    }

    /**
     * Evaluates a savings plan's cumulative confirmed deposits, withdrawals, interest,
     * and selected-month progress (handles RD partial/multiple deposits and FD one-time deposits).
     */
    fun evaluateSavingsPlanProgress(
        plan: SavingsPlanEntity,
        planTransactions: List<FinanceTransactionEntity>,
        selectedYear: Int,
        selectedMonth: Int
    ): SavingsPlanProgress {
        var totalDeposits = 0L
        var totalPending = 0L
        var totalWithdrawn = 0L
        var totalInterest = 0L
        var monthDeposits = 0L

        for (tx in planTransactions) {
            when (tx.transactionType) {
                FinanceTxType.SAVINGS_CONTRIBUTION -> {
                    if (tx.isCompleted) {
                        totalDeposits += tx.amountPaise
                        if (tx.reportingYear == selectedYear && tx.reportingMonth == selectedMonth) {
                            monthDeposits += tx.amountPaise
                        }
                    } else {
                        totalPending += tx.amountPaise
                    }
                }
                FinanceTxType.SAVINGS_WITHDRAWAL -> if (tx.isCompleted) totalWithdrawn += tx.amountPaise
                FinanceTxType.SAVINGS_INTEREST -> if (tx.isCompleted) totalInterest += tx.amountPaise
            }
        }

        val netBalance = (totalDeposits - totalWithdrawn).coerceAtLeast(0L)
        val isStartedInOrBeforePeriod =
            plan.startYear < selectedYear || (plan.startYear == selectedYear && plan.startMonth <= selectedMonth)
        val hasMonthlyTarget = plan.savingsType != SavingsType.FD && plan.monthlyTargetPaise > 0L &&
            plan.status == SavingsPlanStatus.ACTIVE && isStartedInOrBeforePeriod

        val monthTarget = if (hasMonthlyTarget) plan.monthlyTargetPaise else 0L
        val monthRemaining = if (hasMonthlyTarget) maxOf(0L, monthTarget - monthDeposits) else 0L
        val monthStatus = when {
            !hasMonthlyTarget -> MonthlyTargetStatus.NOT_APPLICABLE
            monthDeposits <= 0L -> MonthlyTargetStatus.NOT_RECORDED
            monthDeposits < monthTarget -> MonthlyTargetStatus.PARTIAL
            else -> MonthlyTargetStatus.COMPLETED
        }

        val overallTarget = when {
            plan.targetAmountPaise != null && plan.targetAmountPaise > 0L -> plan.targetAmountPaise
            plan.savingsType == SavingsType.RD && plan.durationMonths != null && plan.durationMonths > 0 && plan.monthlyTargetPaise > 0L ->
                plan.monthlyTargetPaise * plan.durationMonths.toLong()
            plan.savingsType == SavingsType.FD && plan.principalAmountPaise > 0L -> plan.principalAmountPaise
            else -> 0L
        }
        val overallPct = if (overallTarget > 0L) {
            ((totalDeposits.toDouble() / overallTarget.toDouble()) * 100.0).coerceIn(0.0, 100.0)
        } else if (hasMonthlyTarget && monthTarget > 0L) {
            ((monthDeposits.toDouble() / monthTarget.toDouble()) * 100.0).coerceIn(0.0, 100.0)
        } else {
            if (totalDeposits > 0L) 100.0 else 0.0
        }

        return SavingsPlanProgress(
            plan = plan,
            totalConfirmedDepositsPaise = totalDeposits,
            totalPendingDepositsPaise = totalPending,
            totalWithdrawnPrincipalPaise = totalWithdrawn,
            totalInterestReceivedPaise = totalInterest,
            netSavedBalancePaise = netBalance,
            currentMonthDepositedPaise = monthDeposits,
            currentMonthTargetPaise = monthTarget,
            currentMonthRemainingPaise = monthRemaining,
            currentMonthStatus = monthStatus,
            overallProgressPercent = overallPct
        )
    }

    /**
     * Aggregates all-time confirmed savings across all plans (independent of selected month).
     */
    fun calculateCumulativeSavings(
        plans: List<SavingsPlanEntity>,
        allSavingsTransactions: List<FinanceTransactionEntity>
    ): CumulativeSavingsSummary {
        val txByPlan = allSavingsTransactions.filter { it.linkedSavingsPlanId != null }.groupBy { it.linkedSavingsPlanId!! }
        var rd = 0L
        var fd = 0L
        var other = 0L
        for (plan in plans) {
            val txs = txByPlan[plan.id].orEmpty()
            var confirmedIn = 0L
            var confirmedOut = 0L
            for (tx in txs) {
                if (!tx.isCompleted) continue
                when (tx.transactionType) {
                    FinanceTxType.SAVINGS_CONTRIBUTION -> confirmedIn += tx.amountPaise
                    FinanceTxType.SAVINGS_WITHDRAWAL -> confirmedOut += tx.amountPaise
                }
            }
            val net = (confirmedIn - confirmedOut).coerceAtLeast(0L)
            when (plan.savingsType) {
                SavingsType.RD -> rd += net
                SavingsType.FD -> fd += net
                else -> other += net
            }
        }
        val pendingTxs = allSavingsTransactions.filter {
            it.transactionType == FinanceTxType.SAVINGS_CONTRIBUTION && !it.isCompleted
        }
        return CumulativeSavingsSummary(
            totalConfirmedSavingsPaise = rd + fd + other,
            rdTotalPaise = rd,
            fdTotalPaise = fd,
            otherSavingsTotalPaise = other,
            pendingDepositsCount = pendingTxs.size,
            pendingDepositsPaise = pendingTxs.sumOf { it.amountPaise }
        )
    }

    /**
     * Live deposit impact preview shown in Add/Edit Deposit bottom sheet before confirmation.
     */
    fun previewDepositImpact(
        currentMonthSurplusPaise: Long,
        depositAmountPaise: Long,
        isCompleted: Boolean,
        deductFromMonthlyBalance: Boolean,
        priorMonthlyDeductionSameMonthPaise: Long = 0L
    ): DepositImpactPreview {
        val amt = depositAmountPaise.coerceAtLeast(0L)
        val addedToSavings = if (isCompleted) amt else 0L
        val monthlyDeduction = if (isCompleted && deductFromMonthlyBalance) amt else 0L
        val baseSurplus = currentMonthSurplusPaise + priorMonthlyDeductionSameMonthPaise
        val after = baseSurplus - monthlyDeduction
        return DepositImpactPreview(
            addedToConfirmedSavingsPaise = addedToSavings,
            monthlyDeductionPaise = monthlyDeduction,
            availableAfterDepositPaise = after
        )
    }

    /**
     * Computes exact confirmed savings proportions for RD, FD, and General Savings.
     * Pending deposits are strictly excluded; zero totals return all zeros cleanly.
     */
    fun calculateSavingsDistribution(cum: CumulativeSavingsSummary): SavingsDistribution {
        val rd = cum.rdTotalPaise.coerceAtLeast(0L)
        val fd = cum.fdTotalPaise.coerceAtLeast(0L)
        val gen = cum.otherSavingsTotalPaise.coerceAtLeast(0L)
        val total = rd + fd + gen
        if (total <= 0L) {
            return SavingsDistribution(0f, 0f, 0f, 0.0, 0.0, 0.0)
        }
        fun pct(v: Long): Double = BigDecimal(v)
            .multiply(BigDecimal(100))
            .divide(BigDecimal(total), 1, RoundingMode.HALF_UP)
            .toDouble()
        return SavingsDistribution(
            rdRatio = rd.toFloat() / total.toFloat(),
            fdRatio = fd.toFloat() / total.toFloat(),
            generalRatio = gen.toFloat() / total.toFloat(),
            rdPercent = pct(rd),
            fdPercent = pct(fd),
            generalPercent = pct(gen)
        )
    }

    /**
     * Evaluates all 12 months of [year] for an RD plan to support quick multi-month selection:
     * identifies already-completed months (blocked from duplicates) and partial months (completable).
     */
    fun evaluateRdYearMonthSlots(
        plan: SavingsPlanEntity,
        planTransactions: List<FinanceTransactionEntity>,
        year: Int,
        overrideMonthlyTargetPaise: Long? = null
    ): List<RdMonthSlotStatus> {
        val target = (overrideMonthlyTargetPaise ?: plan.monthlyTargetPaise).coerceAtLeast(0L)
        val confirmedByMonth = planTransactions
            .filter { it.transactionType == FinanceTxType.SAVINGS_CONTRIBUTION && it.isCompleted && it.reportingYear == year }
            .groupBy { it.reportingMonth }
            .mapValues { (_, list) -> list.sumOf { it.amountPaise } }
        val pendingByMonth = planTransactions
            .filter { it.transactionType == FinanceTxType.SAVINGS_CONTRIBUTION && !it.isCompleted && it.reportingYear == year }
            .groupBy { it.reportingMonth }
            .mapValues { (_, list) -> list.sumOf { it.amountPaise } }

        return (1..12).map { m ->
            val confirmed = confirmedByMonth[m] ?: 0L
            val pending = pendingByMonth[m] ?: 0L
            val completed = target > 0L && confirmed >= target
            val partial = confirmed > 0L && !completed
            val remaining = if (target > 0L) maxOf(0L, target - confirmed) else 0L
            RdMonthSlotStatus(
                year = year,
                month = m,
                targetPaise = target,
                confirmedPaise = confirmed,
                remainingPaise = remaining,
                isCompleted = completed,
                isPartial = partial,
                pendingPaise = pending,
                hasPending = !completed && pending > 0L
            )
        }
    }

    /**
     * Prevents duplicate monthly consolidated expenses when individual transactions already exist.
     * Offers Set Monthly Total (delta adjustment) vs Add Additional Expenditure with transparent totals.
     */
    fun computeMonthlyCategoryReconciliation(
        existingCategoryTotalPaise: Long,
        enteredAmountPaise: Long
    ): MonthlyCategoryReconciliation {
        val delta = enteredAmountPaise - existingCategoryTotalPaise
        return MonthlyCategoryReconciliation(
            existingTotalPaise = existingCategoryTotalPaise,
            enteredAmountPaise = enteredAmountPaise,
            setTotalDeltaPaise = delta,
            setTotalResultPaise = enteredAmountPaise,
            addAdditionalResultPaise = existingCategoryTotalPaise + enteredAmountPaise
        )
    }

    /**
     * Determines whether a recurring expense template is due in (year, month).
     */
    fun isRecurringDueInPeriod(tpl: RecurringExpenseTemplateEntity, year: Int, month: Int): Boolean {
        if (!tpl.isActive) return false
        val startIndex = tpl.startYear * 12 + (tpl.startMonth - 1)
        val targetIndex = year * 12 + (month - 1)
        if (targetIndex < startIndex) return false
        val diff = targetIndex - startIndex
        return when (tpl.frequency) {
            RecurringFrequency.QUARTERLY -> diff % 3 == 0
            RecurringFrequency.YEARLY -> diff % 12 == 0
            else -> true
        }
    }

    fun recurringSourceRef(templateId: Long, year: Int, month: Int): String =
        "rec_${templateId}_${year}_${month}"

    fun clientExpenseSourceRef(clientExpenseId: Long): String =
        "client_exp_${clientExpenseId}"

    /**
     * Builds yearly summary across all 12 months.
     */
    fun calculateYearlySummary(
        year: Int,
        allPayments: List<PaymentEntity>,
        allocationsByPaymentId: Map<Long, List<PaymentAllocationEntity>>,
        billsById: Map<Long, MonthlyBillEntity>,
        totalAllocatedByBillId: Map<Long, Long>,
        clientNamesById: Map<Long, String>,
        yearTransactions: List<FinanceTransactionEntity>,
        categoriesById: Map<Long, FinanceCategoryEntity>
    ): YearlyFinanceSummary {
        val txByMonth = yearTransactions.groupBy { it.reportingMonth }
        val rows = mutableListOf<YearlyFinanceMonthRow>()
        var totIncome = 0L
        var totExp = 0L
        var totPersonal = 0L
        var totBusiness = 0L
        var totSavings = 0L
        var totSurplus = 0L

        for (m in 1..12) {
            val receipts = extractClientReceiptsForPeriod(
                year, m, allPayments, allocationsByPaymentId, billsById, totalAllocatedByBillId, clientNamesById
            )
            val summary = calculateMonthlySummary(
                year, m, receipts, txByMonth[m].orEmpty(), categoriesById
            )
            rows.add(
                YearlyFinanceMonthRow(
                    month = m,
                    earnedIncomePaise = summary.totalEarnedIncomePaise,
                    totalExpensesPaise = summary.totalExpensesPaise,
                    netSavingsPaise = summary.netSavingsAllocationPaise,
                    surplusPaise = summary.availableSurplusPaise
                )
            )
            totIncome += summary.totalEarnedIncomePaise
            totExp += summary.totalExpensesPaise
            totPersonal += summary.personalExpensesPaise
            totBusiness += summary.businessExpensesPaise
            totSavings += summary.netSavingsAllocationPaise
            totSurplus += summary.availableSurplusPaise
        }

        return YearlyFinanceSummary(
            year = year,
            totalEarnedIncomePaise = totIncome,
            totalExpensesPaise = totExp,
            totalPersonalExpensesPaise = totPersonal,
            totalBusinessExpensesPaise = totBusiness,
            totalNetSavingsPaise = totSavings,
            totalSurplusPaise = totSurplus,
            months = rows
        )
    }

    fun formatSignedCurrency(paise: Long, symbol: String = "₹"): String {
        return if (paise < 0L) {
            "−${BillingEngine.formatCurrency(-paise, symbol)}"
        } else {
            BillingEngine.formatCurrency(paise, symbol)
        }
    }

    /**
     * Formats a percentage with at most 1 decimal place (omitting ".0" for whole values),
     * e.g. 66.666 -> "66.7%", 50.0 -> "50%", 0.0 -> "0%".
     */
    fun formatDistributionPercent(pct: Double): String {
        val rounded = BigDecimal.valueOf(pct.coerceIn(0.0, 100.0))
            .setScale(1, RoundingMode.HALF_UP)
        val stripped = rounded.stripTrailingZeros()
        return if (stripped.scale() <= 0) {
            "${rounded.toInt()}%"
        } else {
            "${rounded.toPlainString()}%"
        }
    }
}
