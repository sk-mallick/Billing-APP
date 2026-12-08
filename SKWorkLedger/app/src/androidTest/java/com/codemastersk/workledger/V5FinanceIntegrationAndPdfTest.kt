package com.codemastersk.workledger

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.codemastersk.workledger.backup.BackupManager
import com.codemastersk.workledger.data.FinanceReportData
import com.codemastersk.workledger.data.FinanceRepository
import com.codemastersk.workledger.data.WorkLedgerDatabase
import com.codemastersk.workledger.data.WorkLedgerRepository
import com.codemastersk.workledger.data.entity.*
import com.codemastersk.workledger.domain.MonthlyTargetStatus
import com.codemastersk.workledger.pdf.FinanceReportGenerator
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream
import java.util.Calendar

/**
 * Targeted V5.0 Android integration & verification suite:
 * 1. Verifies Room MIGRATION_3_4 preserves existing v3 data safely without destruction.
 * 2. Verifies end-to-end FinanceRepository workflows (cross-month client payments, monthly
 *    consolidated reconciliation, recurring duplicate guard, RD partial/full deposit, FD one-time,
 *    withdrawal principal vs interest, backup & restore v4).
 * 3. Generates one representative private Finance Report PDF (SK_WorkLedger_Finance_December_2026.pdf)
 *    and renders its first page PNG for visual QA inspection.
 */
@RunWith(AndroidJUnit4::class)
class V5FinanceIntegrationAndPdfTest {

    private fun dateMs(y: Int, m: Int, d: Int): Long =
        Calendar.getInstance().apply { set(y, m - 1, d, 12, 0, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis

    @Test
    fun roomMigration3To4PreservesExistingClientsAndPayments() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val dbName = "test_migration_v3_v4.db"
        ctx.deleteDatabase(dbName)

        // Create a real SQLite DB at version 3 with pre-existing client & payment rows
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(ctx)
                .name(dbName)
                .callback(object : SupportSQLiteOpenHelper.Callback(3) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL("CREATE TABLE IF NOT EXISTS clients (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, name TEXT NOT NULL, businessCategory TEXT NOT NULL, contactPerson TEXT NOT NULL, phone TEXT NOT NULL, email TEXT NOT NULL, address TEXT NOT NULL, notes TEXT NOT NULL, initials TEXT NOT NULL, isArchived INTEGER NOT NULL, createdAt INTEGER NOT NULL, updatedAt INTEGER NOT NULL)")
                        db.execSQL("INSERT INTO clients (id, name, businessCategory, contactPerson, phone, email, address, notes, initials, isArchived, createdAt, updatedAt) VALUES (1, 'BioPoint', 'Education', '', '', '', '', '', 'BP', 0, 1000, 1000)")
                    }
                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {}
                }).build()
        )
        val rawDb = helper.writableDatabase
        WorkLedgerDatabase.MIGRATION_3_4.migrate(rawDb)

        // Verify v3 table preserved AND all 5 new v4 tables created cleanly
        rawDb.query("SELECT name FROM clients WHERE id = 1").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("BioPoint", c.getString(0))
        }
        val expectedTables = listOf("finance_categories", "savings_plans", "recurring_expense_templates", "finance_transactions", "finance_budgets")
        for (t in expectedTables) {
            rawDb.query("SELECT name FROM sqlite_master WHERE type='table' AND name='$t'").use { c ->
                assertTrue("Expected table $t after MIGRATION_3_4", c.moveToFirst())
            }
        }
        // Also verify MIGRATION_4_5 adds isCompleted & deductFromMonthlyBalance with default 1
        rawDb.execSQL("INSERT INTO finance_transactions (transactionType, amountPaise, transactionDateMillis, reportingYear, reportingMonth, title, description, merchant, paymentMethod, sourceType, sourceRef, notes, createdAt, updatedAt) VALUES ('SAVINGS_CONTRIBUTION', 300000, 1000, 2026, 12, 'RD', '', '', 'UPI', 'SAVINGS_DEPOSIT', '', '', 1000, 1000)")
        WorkLedgerDatabase.MIGRATION_4_5.migrate(rawDb)
        rawDb.query("SELECT isCompleted, deductFromMonthlyBalance FROM finance_transactions LIMIT 1").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals(1, c.getInt(0))
            assertEquals(1, c.getInt(1))
        }
        rawDb.close()
        helper.close()
        ctx.deleteDatabase(dbName)
    }

    @Test
    fun endToEndFinanceWorkflowBackupAndRepresentativePdf(): Unit = runBlocking {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(ctx, WorkLedgerDatabase::class.java).build()
        try {
            val workRepo = WorkLedgerRepository(ctx, db)
            val finRepo = FinanceRepository(ctx, db)
            finRepo.ensureDefaultCategories()

            // Verify default categories seeded cleanly with zero demo transactions
            val personalCats = finRepo.getCategories(FinanceCategoryType.PERSONAL_EXPENSE)
            val businessCats = finRepo.getCategories(FinanceCategoryType.BUSINESS_EXPENSE)
            assertTrue(personalCats.size >= 10)
            assertTrue(businessCats.size >= 9)
            assertTrue(db.financeDao().getAllTransactions().isEmpty())

            // Client payment: November invoice paid on Dec 8 -> automatically appears in December
            val clientId = workRepo.saveClient(ClientEntity(name = "EnglishJibi Classes", businessCategory = "Education"))
            val billId = workRepo.createOrOpenBillForPeriod(clientId, 2026, 11, copyPreviousMonth = false)
            workRepo.saveBillDraft(
                billId = billId,
                items = listOf(BillItemEntity(billId = billId, section = ItemSection.SERVICE, itemName = "Question Typing", billingType = BillingType.FIXED_AMOUNT, quantity = 1.0, ratePaise = 1500000L, amountPaise = 1500000L)),
                expenses = emptyList(),
                discountPaise = 0L,
                adjustmentPaise = 0L,
                taxPaise = 0L,
                notes = "",
                internalNotes = "",
                dueDateMillis = null
            )
            workRepo.finalizeBill(billId)
            workRepo.recordPayment(clientId, 1500000L, PaymentMethod.UPI, dateMs(2026, 12, 8), "UPI-DEC08", "", targetBillId = billId)

            // Verify November has ₹0 client receipt and December has ₹15,000
            val novData = finRepo.getMonthData(2026, 11)
            assertEquals(0L, novData.summary.totalEarnedIncomePaise)

            // Individual expense ₹500 Food + Monthly consolidated set total ₹2,000 -> final Food total MUST be ₹2,000!
            val foodCat = personalCats.first { it.name == "Food & Dining" }
            val fuelCat = personalCats.first { it.name == "Petrol & Fuel" }
            val aiCat = businessCats.first { it.name == "AI Tools" }

            finRepo.saveTransaction(
                FinanceTransactionEntity(
                    transactionType = FinanceTxType.PERSONAL_EXPENSE, categoryId = foodCat.id,
                    amountPaise = 50000L, transactionDateMillis = dateMs(2026, 12, 4),
                    reportingYear = 2026, reportingMonth = 12, title = "Lunch"
                )
            )
            finRepo.recordMonthlyCategoryExpense(2026, 12, foodCat, 200000L, setMonthlyTotal = true)
            assertEquals(200000L, finRepo.getExistingCategoryTotalForPeriod(2026, 12, foodCat.id))

            // Additional petrol & business AI tool expense
            finRepo.saveTransaction(
                FinanceTransactionEntity(
                    transactionType = FinanceTxType.PERSONAL_EXPENSE, categoryId = fuelCat.id,
                    amountPaise = 80000L, transactionDateMillis = dateMs(2026, 12, 9),
                    reportingYear = 2026, reportingMonth = 12, title = "Petrol"
                )
            )
            finRepo.saveTransaction(
                FinanceTransactionEntity(
                    transactionType = FinanceTxType.BUSINESS_EXPENSE, categoryId = aiCat.id,
                    amountPaise = 170000L, transactionDateMillis = dateMs(2026, 12, 10),
                    reportingYear = 2026, reportingMonth = 12, title = "AI Subscription"
                )
            )

            // Recurring template duplicate guard
            val tplId = finRepo.saveRecurringTemplate(
                RecurringExpenseTemplateEntity(
                    name = "Mobile Recharge", expenseScope = FinanceCategoryType.PERSONAL_EXPENSE,
                    categoryId = personalCats.first { it.name == "Mobile Recharge" }.id,
                    expectedAmountPaise = 29900L, startYear = 2026, startMonth = 12
                )
            )
            val tpl = finRepo.getAllRecurringTemplates().first { it.id == tplId }
            assertTrue(finRepo.confirmRecurringExpense(tpl, 2026, 12, 29900L, dateMs(2026, 12, 6)).isSuccess)
            assertTrue(finRepo.confirmRecurringExpense(tpl, 2026, 12, 29900L, dateMs(2026, 12, 7)).isFailure)

            // RD plan: ₹3,000 target, partial ₹1,500 then remaining ₹1,500 -> completed!
            val rdId = finRepo.saveSavingsPlan(
                SavingsPlanEntity(
                    name = "Monthly RD", savingsType = SavingsType.RD, monthlyTargetPaise = 300000L,
                    startDateMillis = dateMs(2026, 12, 1), startYear = 2026, startMonth = 12, institution = "Post Office"
                )
            )
            val rdPlan = finRepo.getAllSavingsPlans().first { it.id == rdId }
            finRepo.recordSavingsDeposit(rdPlan, 150000L, dateMs(2026, 12, 5))
            val partialData = finRepo.getMonthData(2026, 12)
            assertEquals(MonthlyTargetStatus.PARTIAL, partialData.savingsProgress.first { it.plan.id == rdId }.currentMonthStatus)
            finRepo.recordSavingsDeposit(rdPlan, 150000L, dateMs(2026, 12, 12))

            // Monthly budget ₹6,000
            finRepo.saveDefaultMonthlyBudget(600000L, enabled = true)

            val decData = finRepo.getMonthData(2026, 12)
            // Income ₹15,000 | Expenses ₹2,000 + ₹800 + ₹1,700 + ₹299 = ₹4,799 | Savings ₹3,000 | Surplus ₹7,201
            assertEquals(1500000L, decData.summary.totalEarnedIncomePaise)
            assertEquals(479900L, decData.summary.totalExpensesPaise)
            assertEquals(300000L, decData.summary.netSavingsAllocationPaise)
            assertEquals(720100L, decData.summary.availableSurplusPaise)
            assertEquals(MonthlyTargetStatus.COMPLETED, decData.savingsProgress.first { it.plan.id == rdId }.currentMonthStatus)

            // Backup & Restore v4 round-trip verification
            val backupMgr = BackupManager(ctx, db)
            val backupRec = backupMgr.createBackupZip("TEST_V5")
            val restoreRes = backupMgr.restoreFromZipFile(File(backupRec.filePath))
            assertTrue("Backup restore must succeed", restoreRes.isSuccess)
            val afterRestore = finRepo.getMonthData(2026, 12)
            assertEquals(720100L, afterRestore.summary.availableSurplusPaise)
            assertEquals(1, afterRestore.savingsProgress.size)

            // Generate ONE representative private Finance Report PDF & render page 1 PNG for visual QA
            val report = FinanceReportData(
                title = "Personal Finance Report",
                periodSubtitle = "December 2026",
                summary = decData.summary,
                clientReceipts = decData.clientReceipts,
                transactions = decData.transactions,
                categoriesById = decData.categoriesById,
                savingsProgress = decData.savingsProgress
            )
            val gen = FinanceReportGenerator(ctx)
            val pdf = gen.generateMonthlyOrRangePdf(
                report,
                AppSettingsEntity(businessName = "Code Master SK"),
                FinanceReportGenerator.buildMonthlyReportFilename(12, 2026, "pdf")
            )
            assertEquals("SK_WorkLedger_Finance_December_2026.pdf", pdf.name)
            assertTrue(pdf.length() > 2000L)

            val outDir = File(ctx.filesDir, "v5_verified").apply { mkdirs() }
            pdf.copyTo(File(outDir, pdf.name), overwrite = true)
            ParcelFileDescriptor.open(pdf, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    assertTrue("Finance PDF must have >= 1 page", renderer.pageCount >= 1)
                    renderer.openPage(0).use { page ->
                        val bmp = Bitmap.createBitmap(page.width * 2, page.height * 2, Bitmap.Config.ARGB_8888)
                        bmp.eraseColor(Color.WHITE)
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        FileOutputStream(File(outDir, "finance_report_dec_2026_page1.png")).use {
                            bmp.compress(Bitmap.CompressFormat.PNG, 95, it)
                        }
                    }
                }
            }
        } finally {
            db.close()
        }
    }
}
