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
        DocumentPreferenceEntity::class
    ],
    version = 3,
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

        fun getInstance(context: Context): WorkLedgerDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    WorkLedgerDatabase::class.java,
                    "sk_workledger.db"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
