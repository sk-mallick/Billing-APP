package com.codemastersk.workledger.data

import android.content.Context
import androidx.room.withTransaction
import com.codemastersk.workledger.data.entity.*
import com.codemastersk.workledger.domain.*

data class RecurringDueItem(
    val template: RecurringExpenseTemplateEntity,
    val categoryName: String,
    val iconKey: String,
    val isPaidForPeriod: Boolean,
    val paidTransaction: FinanceTransactionEntity?
)

data class ClientExpenseLinkCandidate(
    val expense: ExpenseItemEntity,
    val clientName: String,
    val periodLabel: String,
    val alreadyLinked: Boolean
)

data class FinanceMonthData(
    val summary: MonthlyFinanceSummary,
    val cumulativeSavings: CumulativeSavingsSummary,
    val clientReceipts: List<ClientReceiptEntry>,
    val transactions: List<FinanceTransactionEntity>,
    val categoriesById: Map<Long, FinanceCategoryEntity>,
    val savingsProgress: List<SavingsPlanProgress>,
    val recurringDue: List<RecurringDueItem>
)

data class FinanceReportData(
    val title: String,
    val periodSubtitle: String,
    val summary: MonthlyFinanceSummary,
    val clientReceipts: List<ClientReceiptEntry>,
    val transactions: List<FinanceTransactionEntity>,
    val categoriesById: Map<Long, FinanceCategoryEntity>,
    val savingsProgress: List<SavingsPlanProgress>
)

class FinanceRepository(
    private val context: Context,
    private val db: WorkLedgerDatabase
) {
    private val financeDao = db.financeDao()
    private val paymentDao = db.paymentDao()
    private val billDao = db.billDao()
    private val clientDao = db.clientDao()
    private val prefs = context.getSharedPreferences("sk_workledger_finance_prefs", Context.MODE_PRIVATE)

    fun getDefaultExpenseScope(): String =
        prefs.getString("default_expense_scope", FinanceCategoryType.PERSONAL_EXPENSE)
            ?: FinanceCategoryType.PERSONAL_EXPENSE

    fun setDefaultExpenseScope(scope: String) {
        prefs.edit().putString("default_expense_scope", scope).apply()
    }

    fun getLastExpenseEntryMode(): String =
        prefs.getString("last_expense_entry_mode", "MONTHLY_TOTAL") ?: "MONTHLY_TOTAL"

    fun setLastExpenseEntryMode(mode: String) {
        prefs.edit().putString("last_expense_entry_mode", mode).apply()
    }

    fun isShowAvailableBalanceEnabled(): Boolean =
        prefs.getBoolean("show_available_balance", false)

    fun setShowAvailableBalanceEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("show_available_balance", enabled).apply()
    }

    fun getLastExpenseCategoryId(): Long =
        prefs.getLong("last_expense_category_id", -1L)

    fun setLastExpenseCategoryId(id: Long) {
        prefs.edit().putLong("last_expense_category_id", id).apply()
    }

    suspend fun getAllExpenseCategories(includeArchived: Boolean = false): List<FinanceCategoryEntity> {
        ensureDefaultCategories()
        val personal = if (includeArchived) financeDao.getAllCategoriesByType(FinanceCategoryType.PERSONAL_EXPENSE)
        else financeDao.getActiveCategoriesByType(FinanceCategoryType.PERSONAL_EXPENSE)
        val business = if (includeArchived) financeDao.getAllCategoriesByType(FinanceCategoryType.BUSINESS_EXPENSE)
        else financeDao.getActiveCategoriesByType(FinanceCategoryType.BUSINESS_EXPENSE)
        return personal + business
    }

    suspend fun updateCategoryType(cat: FinanceCategoryEntity, newType: String): Result<FinanceCategoryEntity> {
        if (cat.type == newType) return Result.success(cat)
        val dup = financeDao.findCategory(newType, cat.name)
        if (dup != null && dup.id != cat.id) {
            return Result.failure(IllegalArgumentException("\"${cat.name}\" already exists under ${FinanceCategoryType.displayLabel(newType)}"))
        }
        val updated = cat.copy(type = newType)
        financeDao.updateCategory(updated)
        return Result.success(updated)
    }

    /**
     * Safely ensures default categories exist on first run or upgrade from v3 -> v4.
     * Uses INSERT IGNORE on unique(type, name) so user edits are NEVER overwritten,
     * and inserts ZERO demo/sample transactions.
     */
    suspend fun ensureDefaultCategories() {
        val defaults = listOf(
            // Personal Expense categories
            FinanceCategoryEntity(name = "Food & Dining", type = FinanceCategoryType.PERSONAL_EXPENSE, iconKey = "food", sortOrder = 10),
            FinanceCategoryEntity(name = "Petrol & Fuel", type = FinanceCategoryType.PERSONAL_EXPENSE, iconKey = "fuel", sortOrder = 20),
            FinanceCategoryEntity(name = "Travel & Transport", type = FinanceCategoryType.PERSONAL_EXPENSE, iconKey = "travel", sortOrder = 30),
            FinanceCategoryEntity(name = "Shopping", type = FinanceCategoryType.PERSONAL_EXPENSE, iconKey = "shopping", sortOrder = 40),
            FinanceCategoryEntity(name = "Mobile Recharge", type = FinanceCategoryType.PERSONAL_EXPENSE, iconKey = "recharge", sortOrder = 50),
            FinanceCategoryEntity(name = "Health", type = FinanceCategoryType.PERSONAL_EXPENSE, iconKey = "health", sortOrder = 60),
            FinanceCategoryEntity(name = "Education", type = FinanceCategoryType.PERSONAL_EXPENSE, iconKey = "education", sortOrder = 70),
            FinanceCategoryEntity(name = "Entertainment", type = FinanceCategoryType.PERSONAL_EXPENSE, iconKey = "entertainment", sortOrder = 80),
            FinanceCategoryEntity(name = "Family & Household", type = FinanceCategoryType.PERSONAL_EXPENSE, iconKey = "family", sortOrder = 90),
            FinanceCategoryEntity(name = "Other", type = FinanceCategoryType.PERSONAL_EXPENSE, iconKey = "other", sortOrder = 100),

            // Business Expense categories
            FinanceCategoryEntity(name = "Domain Purchases", type = FinanceCategoryType.BUSINESS_EXPENSE, iconKey = "domain", sortOrder = 10),
            FinanceCategoryEntity(name = "Hosting", type = FinanceCategoryType.BUSINESS_EXPENSE, iconKey = "hosting", sortOrder = 20),
            FinanceCategoryEntity(name = "Software Subscriptions", type = FinanceCategoryType.BUSINESS_EXPENSE, iconKey = "software", sortOrder = 30),
            FinanceCategoryEntity(name = "AI Tools", type = FinanceCategoryType.BUSINESS_EXPENSE, iconKey = "ai", sortOrder = 40),
            FinanceCategoryEntity(name = "Equipment", type = FinanceCategoryType.BUSINESS_EXPENSE, iconKey = "equipment", sortOrder = 50),
            FinanceCategoryEntity(name = "Printing", type = FinanceCategoryType.BUSINESS_EXPENSE, iconKey = "printing", sortOrder = 60),
            FinanceCategoryEntity(name = "Internet", type = FinanceCategoryType.BUSINESS_EXPENSE, iconKey = "internet", sortOrder = 70),
            FinanceCategoryEntity(name = "Marketing", type = FinanceCategoryType.BUSINESS_EXPENSE, iconKey = "marketing", sortOrder = 80),
            FinanceCategoryEntity(name = "Other Business Expenses", type = FinanceCategoryType.BUSINESS_EXPENSE, iconKey = "other", sortOrder = 90),

            // Other Income categories
            FinanceCategoryEntity(name = "Salary / Stipend", type = FinanceCategoryType.OTHER_INCOME, iconKey = "salary", sortOrder = 10),
            FinanceCategoryEntity(name = "Additional Freelance", type = FinanceCategoryType.OTHER_INCOME, iconKey = "freelance", sortOrder = 20),
            FinanceCategoryEntity(name = "Interest Received", type = FinanceCategoryType.OTHER_INCOME, iconKey = "interest", sortOrder = 30),
            FinanceCategoryEntity(name = "Other Income", type = FinanceCategoryType.OTHER_INCOME, iconKey = "other", sortOrder = 40)
        )
        financeDao.insertCategories(defaults)
    }

    // --- Categories ---
    suspend fun getCategories(type: String, includeArchived: Boolean = false): List<FinanceCategoryEntity> {
        ensureDefaultCategories()
        return if (includeArchived) financeDao.getAllCategoriesByType(type)
        else financeDao.getActiveCategoriesByType(type)
    }

    suspend fun getAllCategoriesMap(): Map<Long, FinanceCategoryEntity> {
        ensureDefaultCategories()
        return financeDao.getAllCategories().associateBy { it.id }
    }

    suspend fun addCategory(type: String, name: String, iconKey: String = guessIconKey(name, type)): Result<FinanceCategoryEntity> {
        val clean = name.trim()
        if (clean.isEmpty()) return Result.failure(IllegalArgumentException("Category name is required"))
        val existing = financeDao.findCategory(type, clean)
        if (existing != null) {
            if (!existing.isActive) {
                val restored = existing.copy(isActive = true)
                financeDao.updateCategory(restored)
                return Result.success(restored)
            }
            return Result.failure(IllegalArgumentException("\"$clean\" already exists"))
        }
        val current = financeDao.getAllCategoriesByType(type)
        val nextSort = (current.maxOfOrNull { it.sortOrder } ?: 0) + 10
        val entity = FinanceCategoryEntity(name = clean, type = type, iconKey = iconKey, sortOrder = nextSort)
        val id = financeDao.insertCategory(entity)
        return Result.success(entity.copy(id = id))
    }

    suspend fun renameCategory(cat: FinanceCategoryEntity, newName: String): Result<FinanceCategoryEntity> {
        val clean = newName.trim()
        if (clean.isEmpty()) return Result.failure(IllegalArgumentException("Name cannot be empty"))
        val dup = financeDao.findCategory(cat.type, clean)
        if (dup != null && dup.id != cat.id) {
            return Result.failure(IllegalArgumentException("\"$clean\" already exists"))
        }
        val updated = cat.copy(name = clean)
        financeDao.updateCategory(updated)
        return Result.success(updated)
    }

    suspend fun setCategoryActive(cat: FinanceCategoryEntity, active: Boolean) {
        financeDao.updateCategory(cat.copy(isActive = active))
    }

    suspend fun deleteCategoryIfUnused(cat: FinanceCategoryEntity): Result<Unit> {
        val usedTx = financeDao.countTransactionsUsingCategory(cat.id)
        val usedRec = financeDao.countRecurringUsingCategory(cat.id)
        if (usedTx > 0 || usedRec > 0) {
            return Result.failure(IllegalStateException("Category has $usedTx transaction(s). Archive it instead to preserve history."))
        }
        financeDao.deleteCategory(cat)
        return Result.success(Unit)
    }

    suspend fun reorderCategories(ordered: List<FinanceCategoryEntity>) {
        ordered.forEachIndexed { idx, cat ->
            financeDao.updateCategorySortOrder(cat.id, (idx + 1) * 10)
        }
    }

    // --- Live Monthly Overview & Automatic Client Income ---
    suspend fun getMonthData(year: Int, month: Int): FinanceMonthData {
        ensureDefaultCategories()
        val categoriesById = financeDao.getAllCategories().associateBy { it.id }

        // Read directly from existing Payment/Allocation/Bill/Client tables (single source of truth!)
        val allPayments = paymentDao.getAllPayments()
        val allAllocs = paymentDao.getAllAllocations()
        val allocsByPayment = allAllocs.groupBy { it.paymentId }
        val totalAllocByBill = allAllocs.groupBy { it.billId }.mapValues { (_, list) -> list.sumOf { it.allocatedPaise } }
        val billsById = billDao.getAllBills().associateBy { it.id }
        val clientNames = clientDao.getAllClients().associate { it.id to it.name }

        val clientReceipts = FinanceEngine.extractClientReceiptsForPeriod(
            year, month, allPayments, allocsByPayment, billsById, totalAllocByBill, clientNames
        )
        val monthTxs = financeDao.getTransactionsForPeriod(year, month)

        val activeBudget = getEffectiveBudgetPaise(year, month)
        val summary = FinanceEngine.calculateMonthlySummary(
            year = year,
            month = month,
            clientReceipts = clientReceipts,
            monthTransactions = monthTxs,
            categoriesById = categoriesById,
            activeBudgetPaise = activeBudget
        )

        val allPlans = financeDao.getAllSavingsPlans()
        val allSavTxs = financeDao.getAllTransactions().filter { it.linkedSavingsPlanId != null }
        val allTxForPlans = allSavTxs.groupBy { it.linkedSavingsPlanId!! }
        val savingsProgress = allPlans.map { plan ->
            FinanceEngine.evaluateSavingsPlanProgress(plan, allTxForPlans[plan.id].orEmpty(), year, month)
        }
        val cumulativeSavings = FinanceEngine.calculateCumulativeSavings(allPlans, allSavTxs)

        val activeTemplates = financeDao.getActiveRecurringTemplates()
        val recurringDue = activeTemplates
            .filter { FinanceEngine.isRecurringDueInPeriod(it, year, month) }
            .map { tpl ->
                val ref = FinanceEngine.recurringSourceRef(tpl.id, year, month)
                val paidTx = monthTxs.find { it.sourceRef == ref }
                val cat = categoriesById[tpl.categoryId]
                RecurringDueItem(
                    template = tpl,
                    categoryName = cat?.name ?: "Expense",
                    iconKey = cat?.iconKey ?: "other",
                    isPaidForPeriod = paidTx != null,
                    paidTransaction = paidTx
                )
            }

        return FinanceMonthData(
            summary = summary,
            cumulativeSavings = cumulativeSavings,
            clientReceipts = clientReceipts,
            transactions = monthTxs,
            categoriesById = categoriesById,
            savingsProgress = savingsProgress,
            recurringDue = recurringDue
        )
    }

    suspend fun getYearlySummary(year: Int): YearlyFinanceSummary {
        ensureDefaultCategories()
        val categoriesById = financeDao.getAllCategories().associateBy { it.id }
        val allPayments = paymentDao.getAllPayments()
        val allAllocs = paymentDao.getAllAllocations()
        val allocsByPayment = allAllocs.groupBy { it.paymentId }
        val totalAllocByBill = allAllocs.groupBy { it.billId }.mapValues { (_, list) -> list.sumOf { it.allocatedPaise } }
        val billsById = billDao.getAllBills().associateBy { it.id }
        val clientNames = clientDao.getAllClients().associate { it.id to it.name }
        val yearTxs = financeDao.getTransactionsForYear(year)
        return FinanceEngine.calculateYearlySummary(
            year, allPayments, allocsByPayment, billsById, totalAllocByBill, clientNames, yearTxs, categoriesById
        )
    }

    suspend fun getDateRangeReportData(startMillis: Long, endMillis: Long, title: String, subtitle: String): FinanceReportData {
        ensureDefaultCategories()
        val categoriesById = financeDao.getAllCategories().associateBy { it.id }
        val allPayments = paymentDao.getAllPayments()
            .filter { !it.isReversed && it.amountPaise > 0L && it.paymentDateMillis in startMillis..endMillis }
        val allAllocs = paymentDao.getAllAllocations()
        val allocsByPayment = allAllocs.groupBy { it.paymentId }
        val totalAllocByBill = allAllocs.groupBy { it.billId }.mapValues { (_, list) -> list.sumOf { it.allocatedPaise } }
        val billsById = billDao.getAllBills().associateBy { it.id }
        val clientNames = clientDao.getAllClients().associate { it.id to it.name }

        // Group client receipts within range using same unambiguous reimbursement split logic
        val receipts = allPayments.sortedByDescending { it.paymentDateMillis }.map { p ->
            val (py, pm) = FinanceEngine.periodOfMillis(p.paymentDateMillis)
            FinanceEngine.extractClientReceiptsForPeriod(
                py, pm, listOf(p), allocsByPayment, billsById, totalAllocByBill, clientNames
            ).first()
        }
        val txs = financeDao.getTransactionsInDateRange(startMillis, endMillis)
        val (endY, endM) = FinanceEngine.periodOfMillis(endMillis)
        val summary = FinanceEngine.calculateMonthlySummary(endY, endM, receipts, txs, categoriesById, null)
        val allPlans = financeDao.getAllSavingsPlans()
        val txByPlan = txs.filter { it.linkedSavingsPlanId != null }.groupBy { it.linkedSavingsPlanId!! }
        val planProg = allPlans.map { plan ->
            FinanceEngine.evaluateSavingsPlanProgress(plan, txByPlan[plan.id].orEmpty(), endY, endM)
        }
        return FinanceReportData(title, subtitle, summary, receipts, txs, categoriesById, planProg)
    }

    // --- Transactions CRUD & Duplicate Prevention ---
    suspend fun saveTransaction(tx: FinanceTransactionEntity): Result<Long> {
        if (tx.linkedClientExpenseId != null) {
            val dup = financeDao.findByLinkedClientExpenseId(tx.linkedClientExpenseId)
            if (dup != null && dup.id != tx.id) {
                return Result.failure(IllegalStateException("This client expense purchase is already recorded."))
            }
        }
        if (tx.sourceRef.isNotBlank()) {
            val dupRef = financeDao.findBySourceRef(tx.sourceRef)
            if (dupRef != null && dupRef.id != tx.id) {
                return Result.failure(IllegalStateException("This recurring entry is already recorded for this month."))
            }
        }
        val now = System.currentTimeMillis()
        val id = if (tx.id == 0L) {
            financeDao.insertTransaction(tx.copy(createdAt = now, updatedAt = now))
        } else {
            financeDao.updateTransaction(tx.copy(updatedAt = now))
            tx.id
        }
        return Result.success(id)
    }

    suspend fun deleteTransaction(tx: FinanceTransactionEntity) {
        financeDao.deleteTransaction(tx)
    }

    /**
     * Records a monthly consolidated category amount cleanly:
     * - If setMonthlyTotal == true and existing records exist, records ONLY the delta adjustment
     *   (never silently deletes individual transactions!).
     * - If setMonthlyTotal == false, appends the entered amount as additional consolidated expenditure.
     */
    suspend fun recordMonthlyCategoryExpense(
        year: Int,
        month: Int,
        category: FinanceCategoryEntity,
        enteredAmountPaise: Long,
        setMonthlyTotal: Boolean,
        paymentMethod: String = PaymentMethod.UPI,
        notes: String = ""
    ): Result<Long?> = db.withTransaction {
        require(enteredAmountPaise > 0L) { "Amount must be greater than zero" }
        val existingTxs = financeDao.getTransactionsForPeriod(year, month)
            .filter { it.categoryId == category.id && (it.transactionType == FinanceTxType.PERSONAL_EXPENSE || it.transactionType == FinanceTxType.BUSINESS_EXPENSE || it.transactionType == FinanceTxType.EXPENSE_REFUND) }
        val existingNet = existingTxs.sumOf {
            if (it.transactionType == FinanceTxType.EXPENSE_REFUND) -it.amountPaise else it.amountPaise
        }

        val amountToRecord: Long
        val sourceType: String
        val title: String
        if (setMonthlyTotal && existingNet != 0L) {
            val delta = enteredAmountPaise - existingNet
            if (delta == 0L) return@withTransaction Result.success(null)
            amountToRecord = delta
            sourceType = FinanceSourceType.MONTHLY_ADJUSTMENT
            title = "${category.name} (Month-end adjustment)"
        } else {
            amountToRecord = enteredAmountPaise
            sourceType = FinanceSourceType.MONTHLY_CONSOLIDATED
            title = "${category.name} (Monthly total)"
        }

        val cal = java.util.Calendar.getInstance().apply {
            set(year, month - 1, 1, 12, 0, 0)
            set(java.util.Calendar.DAY_OF_MONTH, getActualMaximum(java.util.Calendar.DAY_OF_MONTH))
        }
        val txType = if (category.type == FinanceCategoryType.BUSINESS_EXPENSE) {
            FinanceTxType.BUSINESS_EXPENSE
        } else {
            FinanceTxType.PERSONAL_EXPENSE
        }
        val id = financeDao.insertTransaction(
            FinanceTransactionEntity(
                transactionType = txType,
                categoryId = category.id,
                amountPaise = amountToRecord,
                transactionDateMillis = cal.timeInMillis,
                reportingYear = year,
                reportingMonth = month,
                title = title,
                description = if (setMonthlyTotal && existingNet != 0L) {
                    "Reconciled monthly total to ${BillingEngine.formatCurrency(enteredAmountPaise)} (prior: ${BillingEngine.formatCurrency(existingNet)})"
                } else {
                    "Monthly consolidated expense"
                },
                paymentMethod = paymentMethod,
                sourceType = sourceType,
                notes = notes.trim()
            )
        )
        Result.success(id)
    }

    suspend fun getExistingCategoryTotalForPeriod(year: Int, month: Int, categoryId: Long): Long {
        return financeDao.getTransactionsForPeriod(year, month)
            .filter { it.categoryId == categoryId && (it.transactionType == FinanceTxType.PERSONAL_EXPENSE || it.transactionType == FinanceTxType.BUSINESS_EXPENSE || it.transactionType == FinanceTxType.EXPENSE_REFUND) }
            .sumOf { if (it.transactionType == FinanceTxType.EXPENSE_REFUND) -it.amountPaise else it.amountPaise }
    }

    // --- Client Expense Linking ---
    suspend fun getClientExpenseLinkCandidates(): List<ClientExpenseLinkCandidate> {
        val billsById = billDao.getAllBills().associateBy { it.id }
        val clientsById = clientDao.getAllClients().associateBy { it.id }
        val linkedIds = financeDao.getAllTransactions().mapNotNull { it.linkedClientExpenseId }.toSet()
        return billDao.getAllExpenseItems()
            .filter { it.totalPaise > 0L }
            .mapNotNull { exp ->
                val bill = billsById[exp.billId] ?: return@mapNotNull null
                val client = clientsById[bill.clientId] ?: return@mapNotNull null
                ClientExpenseLinkCandidate(
                    expense = exp,
                    clientName = client.name,
                    periodLabel = BillingEngine.periodLabel(bill.billingMonth, bill.billingYear),
                    alreadyLinked = linkedIds.contains(exp.id)
                )
            }
            .sortedBy { it.alreadyLinked }
    }

    // --- Savings Plans & Confirmed Deposits / Withdrawals ---
    suspend fun getAllSavingsPlans(): List<SavingsPlanEntity> = financeDao.getAllSavingsPlans()

    suspend fun getTransactionsForSavingsPlan(planId: Long): List<FinanceTransactionEntity> =
        financeDao.getTransactionsForSavingsPlan(planId)

    suspend fun findDuplicateActiveSavingsPlan(name: String, savingsType: String, excludeId: Long = 0L): SavingsPlanEntity? {
        val clean = name.trim()
        return financeDao.getAllSavingsPlans().find {
            it.id != excludeId &&
                it.status == SavingsPlanStatus.ACTIVE &&
                it.savingsType == savingsType &&
                it.name.trim().equals(clean, ignoreCase = true)
        }
    }

    /**
     * Saves a savings plan. For new Fixed Deposits (FD), optionally records the one-time
     * principal transfer atomically in the deposit's actual month (never repeated monthly!).
     */
    suspend fun saveSavingsPlan(
        plan: SavingsPlanEntity,
        recordInitialFdDeposit: Boolean = false,
        initialFdCompleted: Boolean = true,
        initialFdDeductFromMonth: Boolean = true
    ): Long = db.withTransaction {
        val now = System.currentTimeMillis()
        val planId = if (plan.id == 0L) {
            financeDao.insertSavingsPlan(plan.copy(createdAt = now, updatedAt = now))
        } else {
            financeDao.updateSavingsPlan(plan.copy(updatedAt = now))
            plan.id
        }
        if (plan.id == 0L && recordInitialFdDeposit && plan.savingsType == SavingsType.FD && plan.principalAmountPaise > 0L) {
            val (y, m) = FinanceEngine.periodOfMillis(plan.startDateMillis)
            financeDao.insertTransaction(
                FinanceTransactionEntity(
                    transactionType = FinanceTxType.SAVINGS_CONTRIBUTION,
                    amountPaise = plan.principalAmountPaise,
                    transactionDateMillis = plan.startDateMillis,
                    reportingYear = y,
                    reportingMonth = m,
                    title = plan.name,
                    description = plan.institution.ifBlank { "Fixed Deposit principal" },
                    linkedSavingsPlanId = planId,
                    sourceType = FinanceSourceType.SAVINGS_DEPOSIT,
                    sourceRef = "fd_init_$planId",
                    isCompleted = initialFdCompleted,
                    deductFromMonthlyBalance = initialFdCompleted && initialFdDeductFromMonth
                )
            )
        }
        planId
    }

    suspend fun deleteSavingsPlanIfEmpty(plan: SavingsPlanEntity): Result<Unit> {
        val txs = financeDao.getTransactionsForSavingsPlan(plan.id)
        if (txs.isNotEmpty()) {
            return Result.failure(IllegalStateException("Plan has ${txs.size} transaction(s). Archive it instead to preserve history."))
        }
        financeDao.deleteSavingsPlan(plan)
        return Result.success(Unit)
    }

    suspend fun recordSavingsDeposit(
        plan: SavingsPlanEntity,
        amountPaise: Long,
        depositDateMillis: Long,
        paymentMethod: String = PaymentMethod.BANK_TRANSFER,
        notes: String = "",
        isCompleted: Boolean = true,
        deductFromMonthlyBalance: Boolean = true,
        existingTx: FinanceTransactionEntity? = null
    ): Long {
        require(amountPaise > 0L) { "Deposit amount must be positive" }
        val (y, m) = FinanceEngine.periodOfMillis(depositDateMillis)
        val now = System.currentTimeMillis()
        val entity = (existingTx ?: FinanceTransactionEntity(
            transactionType = FinanceTxType.SAVINGS_CONTRIBUTION,
            amountPaise = amountPaise,
            transactionDateMillis = depositDateMillis,
            reportingYear = y,
            reportingMonth = m,
            createdAt = now
        )).copy(
            transactionType = FinanceTxType.SAVINGS_CONTRIBUTION,
            amountPaise = amountPaise,
            transactionDateMillis = depositDateMillis,
            reportingYear = y,
            reportingMonth = m,
            title = plan.name,
            description = "${SavingsType.shortLabel(plan.savingsType)} deposit",
            paymentMethod = paymentMethod,
            linkedSavingsPlanId = plan.id,
            sourceType = FinanceSourceType.SAVINGS_DEPOSIT,
            notes = notes.trim(),
            isCompleted = isCompleted,
            deductFromMonthlyBalance = deductFromMonthlyBalance,
            updatedAt = now
        )
        return if (entity.id == 0L) {
            financeDao.insertTransaction(entity)
        } else {
            financeDao.updateTransaction(entity)
            entity.id
        }
    }

    suspend fun markPendingDepositCompleted(
        tx: FinanceTransactionEntity,
        actualDepositDateMillis: Long,
        deductFromMonthlyBalance: Boolean
    ) {
        val (y, m) = FinanceEngine.periodOfMillis(actualDepositDateMillis)
        financeDao.updateTransaction(
            tx.copy(
                transactionDateMillis = actualDepositDateMillis,
                reportingYear = y,
                reportingMonth = m,
                isCompleted = true,
                deductFromMonthlyBalance = deductFromMonthlyBalance,
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    /**
     * Records multiple retrospective/selected RD monthly contributions atomically.
     * - Creates a separate FinanceTransactionEntity for each selected month.
     * - Skips any month already completed (>= target) to prevent duplicates.
     * - For partially paid months, records only the remaining amount (or requested amount).
     * - Assigns each deposit's reportingYear/reportingMonth to its respective selected month
     *   so monthly deduction (when enabled) applies strictly to each respective month.
     * - Never fabricates a specific day-of-month label when no actual date is supplied
     *   (marks sourceType = "SAVINGS_BULK_MONTH" so UI displays month/year cleanly).
     */
    suspend fun recordBulkRdDeposits(
        plan: SavingsPlanEntity,
        year: Int,
        selectedMonths: List<Int>,
        monthlyAmountPaise: Long,
        isCompleted: Boolean,
        deductFromMonthlyBalance: Boolean,
        knownPaymentDateMillis: Long? = null,
        notes: String = ""
    ): Int = db.withTransaction {
        require(monthlyAmountPaise > 0L) { "Monthly contribution must be positive" }
        val existingTxs = financeDao.getTransactionsForSavingsPlan(plan.id)
        val slotsByMonth = FinanceEngine.evaluateRdYearMonthSlots(plan, existingTxs, year, monthlyAmountPaise)
            .associateBy { it.month }
        val now = System.currentTimeMillis()
        var insertedCount = 0

        for (month in selectedMonths.distinct().sorted()) {
            if (month !in 1..12) continue
            val slot = slotsByMonth[month] ?: continue
            if (slot.isCompleted) continue // Strict duplicate prevention!
            val amountForMonth = if (slot.isPartial) slot.remainingPaise else monthlyAmountPaise
            if (amountForMonth <= 0L) continue

            // If user provided a known date, store it; otherwise store month anchor with month-only sourceType
            val txDateMillis = knownPaymentDateMillis ?: java.util.Calendar.getInstance().apply {
                set(year, month - 1, 1, 12, 0, 0)
                set(java.util.Calendar.MILLISECOND, 0)
            }.timeInMillis

            financeDao.insertTransaction(
                FinanceTransactionEntity(
                    transactionType = FinanceTxType.SAVINGS_CONTRIBUTION,
                    amountPaise = amountForMonth,
                    transactionDateMillis = txDateMillis,
                    reportingYear = year,
                    reportingMonth = month,
                    title = plan.name,
                    description = if (slot.isPartial) "RD completion deposit" else "RD deposit",
                    paymentMethod = PaymentMethod.BANK_TRANSFER,
                    linkedSavingsPlanId = plan.id,
                    sourceType = if (knownPaymentDateMillis != null) FinanceSourceType.SAVINGS_DEPOSIT else "SAVINGS_BULK_MONTH",
                    notes = notes.trim(),
                    isCompleted = isCompleted,
                    deductFromMonthlyBalance = deductFromMonthlyBalance,
                    createdAt = now,
                    updatedAt = now
                )
            )
            insertedCount++
        }
        insertedCount
    }

    /**
     * Records a savings withdrawal or FD/RD maturity atomically:
     * - Principal returned -> SAVINGS_WITHDRAWAL (NOT counted as earned income!)
     * - Actual interest received -> SAVINGS_INTEREST (counted as earned income!)
     * - Optional penalty/charge -> SAVINGS_PENALTY
     */
    suspend fun recordSavingsWithdrawalOrMaturity(
        plan: SavingsPlanEntity,
        principalReturnedPaise: Long,
        interestReceivedPaise: Long,
        penaltyPaise: Long,
        dateMillis: Long,
        markPlanCompleted: Boolean = false,
        notes: String = ""
    ) = db.withTransaction {
        val (y, m) = FinanceEngine.periodOfMillis(dateMillis)
        if (principalReturnedPaise > 0L) {
            financeDao.insertTransaction(
                FinanceTransactionEntity(
                    transactionType = FinanceTxType.SAVINGS_WITHDRAWAL,
                    amountPaise = principalReturnedPaise,
                    transactionDateMillis = dateMillis,
                    reportingYear = y,
                    reportingMonth = m,
                    title = "${plan.name} (Principal Returned)",
                    description = "Returned principal — not earned income",
                    linkedSavingsPlanId = plan.id,
                    sourceType = FinanceSourceType.SAVINGS_MATURITY,
                    notes = notes.trim()
                )
            )
        }
        if (interestReceivedPaise > 0L) {
            financeDao.insertTransaction(
                FinanceTransactionEntity(
                    transactionType = FinanceTxType.SAVINGS_INTEREST,
                    amountPaise = interestReceivedPaise,
                    transactionDateMillis = dateMillis,
                    reportingYear = y,
                    reportingMonth = m,
                    title = "${plan.name} (Interest Received)",
                    description = "Actual interest earned",
                    linkedSavingsPlanId = plan.id,
                    sourceType = FinanceSourceType.SAVINGS_MATURITY,
                    notes = notes.trim()
                )
            )
        }
        if (penaltyPaise > 0L) {
            financeDao.insertTransaction(
                FinanceTransactionEntity(
                    transactionType = FinanceTxType.SAVINGS_PENALTY,
                    amountPaise = penaltyPaise,
                    transactionDateMillis = dateMillis,
                    reportingYear = y,
                    reportingMonth = m,
                    title = "${plan.name} (Withdrawal Charge)",
                    description = "Early withdrawal charge / penalty",
                    linkedSavingsPlanId = plan.id,
                    sourceType = FinanceSourceType.SAVINGS_MATURITY,
                    notes = notes.trim()
                )
            )
        }
        if (markPlanCompleted) {
            financeDao.updateSavingsPlan(
                plan.copy(status = SavingsPlanStatus.COMPLETED, updatedAt = System.currentTimeMillis())
            )
        }
    }

    // --- Recurring Expense Templates ---
    suspend fun getAllRecurringTemplates(): List<RecurringExpenseTemplateEntity> =
        financeDao.getAllRecurringTemplates()

    suspend fun saveRecurringTemplate(tpl: RecurringExpenseTemplateEntity): Long {
        val now = System.currentTimeMillis()
        return if (tpl.id == 0L) {
            financeDao.insertRecurringTemplate(tpl.copy(createdAt = now, updatedAt = now))
        } else {
            financeDao.updateRecurringTemplate(tpl.copy(updatedAt = now))
            tpl.id
        }
    }

    suspend fun deleteRecurringTemplate(tpl: RecurringExpenseTemplateEntity) {
        financeDao.deleteRecurringTemplate(tpl)
    }

    suspend fun confirmRecurringExpense(
        tpl: RecurringExpenseTemplateEntity,
        year: Int,
        month: Int,
        actualAmountPaise: Long,
        paidDateMillis: Long,
        paymentMethod: String = PaymentMethod.UPI,
        notes: String = ""
    ): Result<Long> {
        val ref = FinanceEngine.recurringSourceRef(tpl.id, year, month)
        if (financeDao.findBySourceRef(ref) != null) {
            return Result.failure(IllegalStateException("\"${tpl.name}\" is already marked paid for ${BillingEngine.periodLabel(month, year)}."))
        }
        val txType = if (tpl.expenseScope == FinanceCategoryType.BUSINESS_EXPENSE) {
            FinanceTxType.BUSINESS_EXPENSE
        } else {
            FinanceTxType.PERSONAL_EXPENSE
        }
        return saveTransaction(
            FinanceTransactionEntity(
                transactionType = txType,
                categoryId = tpl.categoryId,
                amountPaise = actualAmountPaise,
                transactionDateMillis = paidDateMillis,
                reportingYear = year,
                reportingMonth = month,
                title = tpl.name,
                description = "Recurring (${RecurringFrequency.displayLabel(tpl.frequency)})",
                paymentMethod = paymentMethod,
                linkedRecurringTemplateId = tpl.id,
                sourceType = FinanceSourceType.RECURRING,
                sourceRef = ref,
                notes = notes.trim()
            )
        )
    }

    // --- Optional Overall Monthly Expense Budget ---
    suspend fun getDefaultBudget(): FinanceBudgetEntity? = financeDao.getDefaultBudget()

    suspend fun getEffectiveBudgetPaise(year: Int, month: Int): Long? {
        val specific = financeDao.getBudgetForPeriod(year, month)
        if (specific != null) return if (specific.isEnabled && specific.budgetAmountPaise > 0L) specific.budgetAmountPaise else null
        val def = financeDao.getDefaultBudget()
        return if (def != null && def.isEnabled && def.budgetAmountPaise > 0L) def.budgetAmountPaise else null
    }

    suspend fun saveDefaultMonthlyBudget(amountPaise: Long, enabled: Boolean) {
        val existing = financeDao.getDefaultBudget()
        financeDao.saveBudget(
            FinanceBudgetEntity(
                id = existing?.id ?: 0L,
                reportingYear = 0,
                reportingMonth = 0,
                budgetAmountPaise = maxOf(0L, amountPaise),
                isEnabled = enabled,
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    companion object {
        fun guessIconKey(name: String, type: String): String {
            val n = name.lowercase()
            return when {
                n.contains("food") || n.contains("dining") || n.contains("grocer") -> "food"
                n.contains("petrol") || n.contains("fuel") || n.contains("diesel") -> "fuel"
                n.contains("travel") || n.contains("transport") || n.contains("bus") || n.contains("train") -> "travel"
                n.contains("shop") || n.contains("cloth") -> "shopping"
                n.contains("recharge") || n.contains("mobile") || n.contains("phone") -> "recharge"
                n.contains("health") || n.contains("medic") || n.contains("doctor") -> "health"
                n.contains("educat") || n.contains("book") || n.contains("course") -> "education"
                n.contains("entertain") || n.contains("movie") -> "entertainment"
                n.contains("family") || n.contains("home") || n.contains("house") || n.contains("rent") -> "family"
                n.contains("domain") -> "domain"
                n.contains("host") || n.contains("server") || n.contains("cloud") -> "hosting"
                n.contains("software") || n.contains("app") || n.contains("subscrip") -> "software"
                n.contains("ai") || n.contains("gpt") || n.contains("claude") || n.contains("gemini") -> "ai"
                n.contains("equip") || n.contains("laptop") || n.contains("hardware") -> "equipment"
                n.contains("print") || n.contains("stationery") -> "printing"
                n.contains("internet") || n.contains("wifi") || n.contains("broadband") -> "internet"
                n.contains("market") || n.contains("ad") -> "marketing"
                n.contains("salary") || n.contains("stipend") -> "salary"
                n.contains("interest") || n.contains("dividend") -> "interest"
                type == FinanceCategoryType.OTHER_INCOME -> "freelance"
                else -> "other"
            }
        }
    }
}
