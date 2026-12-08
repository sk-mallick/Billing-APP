package com.codemastersk.workledger.data.dao

import androidx.room.*
import com.codemastersk.workledger.data.entity.*

@Dao
interface FinanceDao {
    // --- Categories ---
    @Query("SELECT * FROM finance_categories WHERE type = :type AND isActive = 1 ORDER BY sortOrder ASC, name COLLATE NOCASE ASC")
    suspend fun getActiveCategoriesByType(type: String): List<FinanceCategoryEntity>

    @Query("SELECT * FROM finance_categories WHERE type = :type ORDER BY isActive DESC, sortOrder ASC, name COLLATE NOCASE ASC")
    suspend fun getAllCategoriesByType(type: String): List<FinanceCategoryEntity>

    @Query("SELECT * FROM finance_categories ORDER BY type ASC, sortOrder ASC, name COLLATE NOCASE ASC")
    suspend fun getAllCategories(): List<FinanceCategoryEntity>

    @Query("SELECT * FROM finance_categories WHERE id = :id LIMIT 1")
    suspend fun getCategoryById(id: Long): FinanceCategoryEntity?

    @Query("SELECT * FROM finance_categories WHERE type = :type AND LOWER(name) = LOWER(:name) LIMIT 1")
    suspend fun findCategory(type: String, name: String): FinanceCategoryEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertCategory(category: FinanceCategoryEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertCategories(categories: List<FinanceCategoryEntity>)

    @Update
    suspend fun updateCategory(category: FinanceCategoryEntity)

    @Delete
    suspend fun deleteCategory(category: FinanceCategoryEntity)

    @Query("UPDATE finance_categories SET sortOrder = :sortOrder WHERE id = :id")
    suspend fun updateCategorySortOrder(id: Long, sortOrder: Int)

    @Query("SELECT COUNT(*) FROM finance_transactions WHERE categoryId = :categoryId")
    suspend fun countTransactionsUsingCategory(categoryId: Long): Int

    @Query("SELECT COUNT(*) FROM recurring_expense_templates WHERE categoryId = :categoryId")
    suspend fun countRecurringUsingCategory(categoryId: Long): Int

    @Query("DELETE FROM finance_categories")
    suspend fun deleteAllCategories()

    // --- Transactions ---
    @Query("SELECT * FROM finance_transactions WHERE reportingYear = :year AND reportingMonth = :month ORDER BY transactionDateMillis DESC, id DESC")
    suspend fun getTransactionsForPeriod(year: Int, month: Int): List<FinanceTransactionEntity>

    @Query("SELECT * FROM finance_transactions WHERE reportingYear = :year ORDER BY transactionDateMillis DESC, id DESC")
    suspend fun getTransactionsForYear(year: Int): List<FinanceTransactionEntity>

    @Query("SELECT * FROM finance_transactions WHERE transactionDateMillis BETWEEN :startMillis AND :endMillis ORDER BY transactionDateMillis DESC, id DESC")
    suspend fun getTransactionsInDateRange(startMillis: Long, endMillis: Long): List<FinanceTransactionEntity>

    @Query("SELECT * FROM finance_transactions WHERE linkedSavingsPlanId = :planId ORDER BY transactionDateMillis DESC, id DESC")
    suspend fun getTransactionsForSavingsPlan(planId: Long): List<FinanceTransactionEntity>

    @Query("SELECT * FROM finance_transactions WHERE linkedClientExpenseId = :clientExpenseId LIMIT 1")
    suspend fun findByLinkedClientExpenseId(clientExpenseId: Long): FinanceTransactionEntity?

    @Query("SELECT * FROM finance_transactions WHERE sourceRef = :sourceRef AND sourceRef != '' LIMIT 1")
    suspend fun findBySourceRef(sourceRef: String): FinanceTransactionEntity?

    @Query("SELECT * FROM finance_transactions WHERE id = :id LIMIT 1")
    suspend fun getTransactionById(id: Long): FinanceTransactionEntity?

    @Query("SELECT * FROM finance_transactions ORDER BY transactionDateMillis DESC, id DESC")
    suspend fun getAllTransactions(): List<FinanceTransactionEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTransaction(tx: FinanceTransactionEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTransactions(txs: List<FinanceTransactionEntity>)

    @Update
    suspend fun updateTransaction(tx: FinanceTransactionEntity)

    @Delete
    suspend fun deleteTransaction(tx: FinanceTransactionEntity)

    @Query("DELETE FROM finance_transactions")
    suspend fun deleteAllTransactions()

    // --- Savings Plans ---
    @Query("SELECT * FROM savings_plans ORDER BY CASE status WHEN 'ACTIVE' THEN 0 WHEN 'COMPLETED' THEN 1 ELSE 2 END, createdAt ASC")
    suspend fun getAllSavingsPlans(): List<SavingsPlanEntity>

    @Query("SELECT * FROM savings_plans WHERE status = 'ACTIVE' ORDER BY createdAt ASC")
    suspend fun getActiveSavingsPlans(): List<SavingsPlanEntity>

    @Query("SELECT * FROM savings_plans WHERE id = :id LIMIT 1")
    suspend fun getSavingsPlanById(id: Long): SavingsPlanEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSavingsPlan(plan: SavingsPlanEntity): Long

    @Update
    suspend fun updateSavingsPlan(plan: SavingsPlanEntity)

    @Delete
    suspend fun deleteSavingsPlan(plan: SavingsPlanEntity)

    @Query("DELETE FROM savings_plans")
    suspend fun deleteAllSavingsPlans()

    // --- Recurring Expense Templates ---
    @Query("SELECT * FROM recurring_expense_templates ORDER BY isActive DESC, dueDayOfMonth ASC, name COLLATE NOCASE ASC")
    suspend fun getAllRecurringTemplates(): List<RecurringExpenseTemplateEntity>

    @Query("SELECT * FROM recurring_expense_templates WHERE isActive = 1 ORDER BY dueDayOfMonth ASC, name COLLATE NOCASE ASC")
    suspend fun getActiveRecurringTemplates(): List<RecurringExpenseTemplateEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRecurringTemplate(tpl: RecurringExpenseTemplateEntity): Long

    @Update
    suspend fun updateRecurringTemplate(tpl: RecurringExpenseTemplateEntity)

    @Delete
    suspend fun deleteRecurringTemplate(tpl: RecurringExpenseTemplateEntity)

    @Query("DELETE FROM recurring_expense_templates")
    suspend fun deleteAllRecurringTemplates()

    // --- Budgets ---
    @Query("SELECT * FROM finance_budgets WHERE reportingYear = :year AND reportingMonth = :month LIMIT 1")
    suspend fun getBudgetForPeriod(year: Int, month: Int): FinanceBudgetEntity?

    @Query("SELECT * FROM finance_budgets WHERE reportingYear = 0 AND reportingMonth = 0 LIMIT 1")
    suspend fun getDefaultBudget(): FinanceBudgetEntity?

    @Query("SELECT * FROM finance_budgets ORDER BY reportingYear ASC, reportingMonth ASC")
    suspend fun getAllBudgets(): List<FinanceBudgetEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveBudget(budget: FinanceBudgetEntity): Long

    @Query("DELETE FROM finance_budgets")
    suspend fun deleteAllBudgets()
}
