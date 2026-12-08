package com.codemastersk.workledger.data.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

object FinanceCategoryType {
    const val PERSONAL_EXPENSE = "PERSONAL_EXPENSE"
    const val BUSINESS_EXPENSE = "BUSINESS_EXPENSE"
    const val OTHER_INCOME = "OTHER_INCOME"

    fun displayLabel(type: String): String = when (type) {
        BUSINESS_EXPENSE -> "Business"
        OTHER_INCOME -> "Other Income"
        else -> "Personal"
    }
}

object FinanceTxType {
    const val PERSONAL_EXPENSE = "PERSONAL_EXPENSE"
    const val BUSINESS_EXPENSE = "BUSINESS_EXPENSE"
    const val CLIENT_PURCHASE = "CLIENT_PURCHASE"
    const val OTHER_INCOME = "OTHER_INCOME"
    const val EXPENSE_REFUND = "EXPENSE_REFUND"
    const val SAVINGS_CONTRIBUTION = "SAVINGS_CONTRIBUTION"
    const val SAVINGS_WITHDRAWAL = "SAVINGS_WITHDRAWAL"
    const val SAVINGS_INTEREST = "SAVINGS_INTEREST"
    const val SAVINGS_PENALTY = "SAVINGS_PENALTY"
    const val INTERNAL_TRANSFER = "INTERNAL_TRANSFER"

    fun isExpenseOutflow(type: String): Boolean =
        type == PERSONAL_EXPENSE || type == BUSINESS_EXPENSE || type == CLIENT_PURCHASE || type == SAVINGS_PENALTY

    fun displayLabel(type: String): String = when (type) {
        PERSONAL_EXPENSE -> "Personal Expense"
        BUSINESS_EXPENSE -> "Business Expense"
        CLIENT_PURCHASE -> "Client Purchase"
        OTHER_INCOME -> "Other Income"
        EXPENSE_REFUND -> "Expense Refund"
        SAVINGS_CONTRIBUTION -> "Savings Deposit"
        SAVINGS_WITHDRAWAL -> "Savings Withdrawal"
        SAVINGS_INTEREST -> "Interest Received"
        SAVINGS_PENALTY -> "Withdrawal Charge"
        INTERNAL_TRANSFER -> "Internal Transfer"
        else -> type
    }
}

object FinanceSourceType {
    const val INDIVIDUAL = "INDIVIDUAL"
    const val MONTHLY_CONSOLIDATED = "MONTHLY_CONSOLIDATED"
    const val MONTHLY_ADJUSTMENT = "MONTHLY_ADJUSTMENT"
    const val RECURRING = "RECURRING"
    const val SAVINGS_DEPOSIT = "SAVINGS_DEPOSIT"
    const val SAVINGS_MATURITY = "SAVINGS_MATURITY"
    const val CLIENT_LINKED = "CLIENT_LINKED"
}

object SavingsType {
    const val RD = "RD"
    const val FD = "FD"
    const val EMERGENCY_FUND = "EMERGENCY_FUND"
    const val GENERAL_SAVINGS = "GENERAL_SAVINGS"
    const val OTHER_INVESTMENT = "OTHER_INVESTMENT"

    val ALL = listOf(RD, FD, EMERGENCY_FUND, GENERAL_SAVINGS, OTHER_INVESTMENT)

    fun displayLabel(type: String): String = when (type) {
        RD -> "Recurring Deposit (RD)"
        FD -> "Fixed Deposit (FD)"
        EMERGENCY_FUND -> "Emergency Fund"
        GENERAL_SAVINGS -> "General Savings"
        OTHER_INVESTMENT -> "Other Investments"
        else -> type
    }

    fun shortLabel(type: String): String = when (type) {
        RD -> "RD"
        FD -> "FD"
        EMERGENCY_FUND -> "Emergency"
        GENERAL_SAVINGS -> "Savings"
        OTHER_INVESTMENT -> "Investment"
        else -> type
    }
}

object SavingsPlanStatus {
    const val ACTIVE = "ACTIVE"
    const val COMPLETED = "COMPLETED"
    const val ARCHIVED = "ARCHIVED"

    fun displayLabel(status: String): String = when (status) {
        COMPLETED -> "Completed"
        ARCHIVED -> "Archived"
        else -> "Active"
    }
}

object RecurringFrequency {
    const val MONTHLY = "MONTHLY"
    const val QUARTERLY = "QUARTERLY"
    const val YEARLY = "YEARLY"

    val ALL = listOf(MONTHLY, QUARTERLY, YEARLY)

    fun displayLabel(freq: String): String = when (freq) {
        QUARTERLY -> "Quarterly"
        YEARLY -> "Yearly"
        else -> "Monthly"
    }
}

@Entity(
    tableName = "finance_categories",
    indices = [Index(value = ["type", "name"], unique = true)]
)
data class FinanceCategoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val type: String, // FinanceCategoryType
    val iconKey: String = "other",
    val isActive: Boolean = true,
    val sortOrder: Int = 0,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "savings_plans",
    indices = [Index("status"), Index("savingsType")]
)
data class SavingsPlanEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val savingsType: String, // SavingsType
    val monthlyTargetPaise: Long = 0L,
    val principalAmountPaise: Long = 0L,
    val startDateMillis: Long,
    val startYear: Int,
    val startMonth: Int,
    val dueDayOfMonth: Int? = null,
    val durationMonths: Int? = null,
    val maturityDateMillis: Long? = null,
    val expectedMaturityPaise: Long? = null,
    val targetAmountPaise: Long? = null,
    val interestRateBps: Int? = null, // e.g. 725 = 7.25%, null if unknown
    val institution: String = "",
    val status: String = SavingsPlanStatus.ACTIVE,
    val notes: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "recurring_expense_templates",
    indices = [Index("categoryId"), Index("isActive")]
)
data class RecurringExpenseTemplateEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val expenseScope: String = FinanceCategoryType.PERSONAL_EXPENSE,
    val categoryId: Long,
    val expectedAmountPaise: Long,
    val frequency: String = RecurringFrequency.MONTHLY,
    val dueDayOfMonth: Int? = null,
    val startYear: Int,
    val startMonth: Int,
    val isActive: Boolean = true,
    val notes: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "finance_transactions",
    indices = [
        Index(value = ["reportingYear", "reportingMonth"]),
        Index("categoryId"),
        Index("linkedSavingsPlanId"),
        Index("linkedClientExpenseId"),
        Index("sourceRef")
    ]
)
data class FinanceTransactionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val transactionType: String, // FinanceTxType
    val categoryId: Long? = null,
    val amountPaise: Long,
    val transactionDateMillis: Long,
    val reportingYear: Int,
    val reportingMonth: Int, // 1..12
    val title: String = "",
    val description: String = "",
    val merchant: String = "",
    val paymentMethod: String = PaymentMethod.UPI,
    val linkedClientExpenseId: Long? = null,
    val linkedSavingsPlanId: Long? = null,
    val linkedRecurringTemplateId: Long? = null,
    val attachmentId: Long? = null,
    val sourceType: String = FinanceSourceType.INDIVIDUAL,
    val sourceRef: String = "",
    val notes: String = "",
    val isCompleted: Boolean = true,
    val deductFromMonthlyBalance: Boolean = true,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "finance_budgets",
    indices = [Index(value = ["reportingYear", "reportingMonth"], unique = true)]
)
data class FinanceBudgetEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val reportingYear: Int = 0, // 0 = global default monthly budget
    val reportingMonth: Int = 0, // 0 = global default
    val budgetAmountPaise: Long = 0L,
    val isEnabled: Boolean = true,
    val updatedAt: Long = System.currentTimeMillis()
)
