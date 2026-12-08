package com.codemastersk.workledger.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.codemastersk.workledger.data.dao.*
import com.codemastersk.workledger.data.entity.*

@Database(
    entities = [
        ClientEntity::class,
        ServiceCategoryEntity::class,
        ClientServiceEntity::class,
        MonthlyBillEntity::class,
        BillItemEntity::class,
        ExpenseItemEntity::class,
        PaymentEntity::class,
        PaymentAllocationEntity::class,
        AttachmentEntity::class,
        AppSettingsEntity::class,
        BackupHistoryEntity::class,
        MasterDropdownOptionEntity::class,
        PortalInstallationRecordEntity::class,
        MonthlyPackageEntity::class,
        MonthlyPackageProgressEntity::class,
        DocumentPreferenceEntity::class,
        FinanceCategoryEntity::class,
        SavingsPlanEntity::class,
        RecurringExpenseTemplateEntity::class,
        FinanceTransactionEntity::class,
        FinanceBudgetEntity::class
    ],
    version = 5,
    exportSchema = true
)
abstract class WorkLedgerDatabase : RoomDatabase() {

    abstract fun clientDao(): ClientDao
    abstract fun serviceDao(): ServiceDao
    abstract fun billDao(): BillDao
    abstract fun paymentDao(): PaymentDao
    abstract fun attachmentDao(): AttachmentDao
    abstract fun settingsDao(): SettingsDao
    abstract fun structuredConfigDao(): StructuredConfigDao
    abstract fun financeDao(): FinanceDao

    companion object {
        @Volatile
        private var INSTANCE: WorkLedgerDatabase? = null

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE monthly_bills ADD COLUMN issueDateMillis INTEGER")
                db.execSQL("ALTER TABLE bill_items ADD COLUMN completionDateMillis INTEGER")
                db.execSQL("ALTER TABLE bill_items ADD COLUMN reference TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE expense_items ADD COLUMN reference TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE payments ADD COLUMN isReversed INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE payments ADD COLUMN reversedAtMillis INTEGER")
                db.execSQL("ALTER TABLE payments ADD COLUMN reversalReason TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE payments ADD COLUMN updatedAt INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE app_settings ADD COLUMN includePaymentDetailsOnPdf INTEGER NOT NULL DEFAULT 0")
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE client_services ADD COLUMN templateType TEXT NOT NULL DEFAULT 'STANDARD'")
                db.execSQL("ALTER TABLE client_services ADD COLUMN defaultEntryFormat TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE client_services ADD COLUMN linkedComponentsJson TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE client_services ADD COLUMN isRecurring INTEGER NOT NULL DEFAULT 0")

                db.execSQL("ALTER TABLE bill_items ADD COLUMN templateType TEXT NOT NULL DEFAULT 'STANDARD'")
                db.execSQL("ALTER TABLE bill_items ADD COLUMN structuredDataJson TEXT NOT NULL DEFAULT ''")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS master_dropdown_options (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        groupKey TEXT NOT NULL,
                        parentValue TEXT NOT NULL,
                        label TEXT NOT NULL,
                        isArchived INTEGER NOT NULL,
                        sortOrder INTEGER NOT NULL,
                        createdAt INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_master_dropdown_options_groupKey_parentValue_label ON master_dropdown_options (groupKey, parentValue, label)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS portal_installation_records (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        clientId INTEGER NOT NULL,
                        billId INTEGER NOT NULL,
                        topicName TEXT NOT NULL,
                        levelName TEXT NOT NULL,
                        portalType TEXT NOT NULL,
                        workBatchId TEXT NOT NULL,
                        installedAtMillis INTEGER,
                        ratePaise INTEGER NOT NULL,
                        createdAt INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_portal_installation_records_clientId ON portal_installation_records (clientId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_portal_installation_records_billId ON portal_installation_records (billId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_portal_installation_records_clientId_topicName_levelName_portalType_workBatchId ON portal_installation_records (clientId, topicName, levelName, portalType, workBatchId)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS monthly_packages (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        clientId INTEGER NOT NULL,
                        name TEXT NOT NULL,
                        monthlyPricePaise INTEGER NOT NULL,
                        effectiveYear INTEGER NOT NULL,
                        effectiveMonth INTEGER NOT NULL,
                        endYear INTEGER,
                        endMonth INTEGER,
                        deliverablesJson TEXT NOT NULL,
                        notes TEXT NOT NULL,
                        isActive INTEGER NOT NULL,
                        createdAt INTEGER NOT NULL,
                        updatedAt INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_monthly_packages_clientId ON monthly_packages (clientId)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS monthly_package_progress (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        packageId INTEGER NOT NULL,
                        clientId INTEGER NOT NULL,
                        billingYear INTEGER NOT NULL,
                        billingMonth INTEGER NOT NULL,
                        billId INTEGER,
                        deliverablesProgressJson TEXT NOT NULL,
                        updatedAt INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_monthly_package_progress_packageId_billingYear_billingMonth ON monthly_package_progress (packageId, billingYear, billingMonth)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS document_preferences (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        clientId INTEGER NOT NULL,
                        docType TEXT NOT NULL,
                        prefsJson TEXT NOT NULL,
                        updatedAt INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_document_preferences_clientId_docType ON document_preferences (clientId, docType)")
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS finance_categories (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        name TEXT NOT NULL,
                        type TEXT NOT NULL,
                        iconKey TEXT NOT NULL,
                        isActive INTEGER NOT NULL,
                        sortOrder INTEGER NOT NULL,
                        createdAt INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_finance_categories_type_name ON finance_categories (type, name)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS savings_plans (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        name TEXT NOT NULL,
                        savingsType TEXT NOT NULL,
                        monthlyTargetPaise INTEGER NOT NULL,
                        principalAmountPaise INTEGER NOT NULL,
                        startDateMillis INTEGER NOT NULL,
                        startYear INTEGER NOT NULL,
                        startMonth INTEGER NOT NULL,
                        dueDayOfMonth INTEGER,
                        durationMonths INTEGER,
                        maturityDateMillis INTEGER,
                        expectedMaturityPaise INTEGER,
                        targetAmountPaise INTEGER,
                        interestRateBps INTEGER,
                        institution TEXT NOT NULL,
                        status TEXT NOT NULL,
                        notes TEXT NOT NULL,
                        createdAt INTEGER NOT NULL,
                        updatedAt INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_savings_plans_status ON savings_plans (status)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_savings_plans_savingsType ON savings_plans (savingsType)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS recurring_expense_templates (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        name TEXT NOT NULL,
                        expenseScope TEXT NOT NULL,
                        categoryId INTEGER NOT NULL,
                        expectedAmountPaise INTEGER NOT NULL,
                        frequency TEXT NOT NULL,
                        dueDayOfMonth INTEGER,
                        startYear INTEGER NOT NULL,
                        startMonth INTEGER NOT NULL,
                        isActive INTEGER NOT NULL,
                        notes TEXT NOT NULL,
                        createdAt INTEGER NOT NULL,
                        updatedAt INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_recurring_expense_templates_categoryId ON recurring_expense_templates (categoryId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_recurring_expense_templates_isActive ON recurring_expense_templates (isActive)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS finance_transactions (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        transactionType TEXT NOT NULL,
                        categoryId INTEGER,
                        amountPaise INTEGER NOT NULL,
                        transactionDateMillis INTEGER NOT NULL,
                        reportingYear INTEGER NOT NULL,
                        reportingMonth INTEGER NOT NULL,
                        title TEXT NOT NULL,
                        description TEXT NOT NULL,
                        merchant TEXT NOT NULL,
                        paymentMethod TEXT NOT NULL,
                        linkedClientExpenseId INTEGER,
                        linkedSavingsPlanId INTEGER,
                        linkedRecurringTemplateId INTEGER,
                        attachmentId INTEGER,
                        sourceType TEXT NOT NULL,
                        sourceRef TEXT NOT NULL,
                        notes TEXT NOT NULL,
                        createdAt INTEGER NOT NULL,
                        updatedAt INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_finance_transactions_reportingYear_reportingMonth ON finance_transactions (reportingYear, reportingMonth)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_finance_transactions_categoryId ON finance_transactions (categoryId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_finance_transactions_linkedSavingsPlanId ON finance_transactions (linkedSavingsPlanId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_finance_transactions_linkedClientExpenseId ON finance_transactions (linkedClientExpenseId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_finance_transactions_sourceRef ON finance_transactions (sourceRef)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS finance_budgets (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        reportingYear INTEGER NOT NULL,
                        reportingMonth INTEGER NOT NULL,
                        budgetAmountPaise INTEGER NOT NULL,
                        isEnabled INTEGER NOT NULL,
                        updatedAt INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_finance_budgets_reportingYear_reportingMonth ON finance_budgets (reportingYear, reportingMonth)")
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE finance_transactions ADD COLUMN isCompleted INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE finance_transactions ADD COLUMN deductFromMonthlyBalance INTEGER NOT NULL DEFAULT 1")
            }
        }

        fun getInstance(context: Context): WorkLedgerDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    WorkLedgerDatabase::class.java,
                    "sk_workledger.db"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
