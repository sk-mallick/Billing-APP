package com.codemastersk.workledger.backup

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import com.codemastersk.workledger.data.WorkLedgerDatabase
import com.codemastersk.workledger.data.entity.*
import com.codemastersk.workledger.util.SecurityUtils
import com.google.gson.GsonBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

data class BackupPayload(
    val schemaVersion: Int = 5,
    val exportedAt: Long = System.currentTimeMillis(),
    val appName: String = "SK WorkLedger",
    val clients: List<ClientEntity> = emptyList(),
    val serviceCategories: List<ServiceCategoryEntity> = emptyList(),
    val clientServices: List<ClientServiceEntity> = emptyList(),
    val monthlyBills: List<MonthlyBillEntity> = emptyList(),
    val billItems: List<BillItemEntity> = emptyList(),
    val expenseItems: List<ExpenseItemEntity> = emptyList(),
    val payments: List<PaymentEntity> = emptyList(),
    val paymentAllocations: List<PaymentAllocationEntity> = emptyList(),
    val attachments: List<AttachmentEntity> = emptyList(),
    val settings: AppSettingsEntity? = null,
    val masterDropdownOptions: List<MasterDropdownOptionEntity>? = null,
    val portalInstallationRecords: List<PortalInstallationRecordEntity>? = null,
    val monthlyPackages: List<MonthlyPackageEntity>? = null,
    val monthlyPackageProgress: List<MonthlyPackageProgressEntity>? = null,
    val documentPreferences: List<DocumentPreferenceEntity>? = null,
    val financeCategories: List<FinanceCategoryEntity>? = null,
    val savingsPlans: List<SavingsPlanEntity>? = null,
    val recurringExpenseTemplates: List<RecurringExpenseTemplateEntity>? = null,
    val financeTransactions: List<FinanceTransactionEntity>? = null,
    val financeBudgets: List<FinanceBudgetEntity>? = null
)

data class BackupManifest(
    val schemaVersion: Int = 1,
    val createdAt: Long = System.currentTimeMillis(),
    val payloadSha256: String
)

class BackupManager(
    private val context: Context,
    private val db: WorkLedgerDatabase
) {
    private val gson = GsonBuilder().setPrettyPrinting().create()

    suspend fun createBackupZip(backupType: String = "MANUAL"): BackupHistoryEntity =
        withContext(Dispatchers.IO) {
            val payload = BackupPayload(
                clients = db.clientDao().getAllClients(),
                serviceCategories = db.serviceDao().getAllCategories(),
                clientServices = db.serviceDao().getAllServices(),
                monthlyBills = db.billDao().getAllBills(),
                billItems = db.billDao().getAllBillItems(),
                expenseItems = db.billDao().getAllExpenseItems(),
                payments = db.paymentDao().getAllPayments(),
                paymentAllocations = db.paymentDao().getAllAllocations(),
                attachments = db.attachmentDao().getAll(),
                settings = db.settingsDao().getSettings(),
                masterDropdownOptions = db.structuredConfigDao().getAllOptions(),
                portalInstallationRecords = db.structuredConfigDao().getAllInstallations(),
                monthlyPackages = db.structuredConfigDao().getAllPackages(),
                monthlyPackageProgress = db.structuredConfigDao().getAllPackageProgress(),
                documentPreferences = db.structuredConfigDao().getAllDocumentPreferences(),
                financeCategories = db.financeDao().getAllCategories(),
                savingsPlans = db.financeDao().getAllSavingsPlans(),
                recurringExpenseTemplates = db.financeDao().getAllRecurringTemplates(),
                financeTransactions = db.financeDao().getAllTransactions(),
                financeBudgets = db.financeDao().getAllBudgets()
            )
            val payloadJson = gson.toJson(payload)
            val payloadBytes = payloadJson.toByteArray(Charsets.UTF_8)
            val checksum = SecurityUtils.sha256Hex(payloadBytes)
            val manifestJson = gson.toJson(BackupManifest(payloadSha256 = checksum))

            val backupDir = File(context.filesDir, "backups").apply { mkdirs() }
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val fileName = "SKWorkLedger_${backupType.lowercase(Locale.US)}_$stamp.zip"
            val zipFile = File(backupDir, fileName)

            ZipOutputStream(FileOutputStream(zipFile)).use { zos ->
                zos.putNextEntry(ZipEntry("manifest.json"))
                zos.write(manifestJson.toByteArray(Charsets.UTF_8))
                zos.closeEntry()

                zos.putNextEntry(ZipEntry("data.json"))
                zos.write(payloadBytes)
                zos.closeEntry()

                for (att in payload.attachments) {
                    val f = File(context.filesDir, att.relativePath)
                    if (f.exists() && f.isFile) {
                        zos.putNextEntry(ZipEntry("files/${att.relativePath}"))
                        FileInputStream(f).use { it.copyTo(zos) }
                        zos.closeEntry()
                    }
                }
            }

            val record = BackupHistoryEntity(
                fileName = fileName,
                filePath = zipFile.absolutePath,
                sizeBytes = zipFile.length(),
                backupType = backupType,
                checksumSha256 = checksum,
                createdAt = System.currentTimeMillis()
            )
            val id = db.settingsDao().insertBackupHistory(record)
            val currentSettings = db.settingsDao().getSettings() ?: AppSettingsEntity()
            db.settingsDao().saveSettings(currentSettings.copy(lastBackupAt = record.createdAt))
            record.copy(id = id)
        }

    suspend fun exportBackupToUri(destUri: Uri): BackupHistoryEntity = withContext(Dispatchers.IO) {
        val record = createBackupZip("MANUAL")
        val src = File(record.filePath)
        context.contentResolver.openOutputStream(destUri)?.use { out ->
            FileInputStream(src).use { it.copyTo(out) }
        }
        record
    }

    suspend fun restoreFromZipFile(zipFile: File): Result<Int> = withContext(Dispatchers.IO) {
        try {
            var manifestJson: String? = null
            var payloadBytes: ByteArray? = null
            val extractedFiles = mutableMapOf<String, ByteArray>()

            ZipInputStream(FileInputStream(zipFile)).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    val baos = ByteArrayOutputStream()
                    zis.copyTo(baos)
                    when {
                        entry.name == "manifest.json" -> manifestJson = baos.toString("UTF-8")
                        entry.name == "data.json" -> payloadBytes = baos.toByteArray()
                        entry.name.startsWith("files/") -> {
                            val rel = entry.name.removePrefix("files/")
                            if (!rel.contains("..")) extractedFiles[rel] = baos.toByteArray()
                        }
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }

            val data = payloadBytes ?: return@withContext Result.failure(IllegalArgumentException("Backup is missing data.json"))
            val manifest = manifestJson?.let { gson.fromJson(it, BackupManifest::class.java) }
                ?: return@withContext Result.failure(IllegalArgumentException("Backup is missing manifest.json"))

            val actualHash = SecurityUtils.sha256Hex(data)
            if (!actualHash.equals(manifest.payloadSha256, ignoreCase = true)) {
                return@withContext Result.failure(IllegalStateException("Backup integrity check failed (SHA-256 mismatch)"))
            }

            val payload = gson.fromJson(String(data, Charsets.UTF_8), BackupPayload::class.java)
                ?: return@withContext Result.failure(IllegalArgumentException("Invalid backup payload"))

            // Always create a safety backup before overwriting live records
            createBackupZip("SAFETY")

            // Restore attachments on disk
            for ((rel, bytes) in extractedFiles) {
                val outFile = File(context.filesDir, rel)
                outFile.parentFile?.mkdirs()
                FileOutputStream(outFile).use { it.write(bytes) }
            }

            // Atomically replace database tables respecting FK order
            db.withTransaction {
                db.paymentDao().deleteAllAllocations()
                db.paymentDao().deleteAllPayments()
                db.billDao().deleteAllExpenseItems()
                db.billDao().deleteAllBillItems()
                db.billDao().deleteAllBills()
                db.serviceDao().deleteAllServices()
                db.serviceDao().deleteAllCategories()
                db.clientDao().deleteAll()
                db.attachmentDao().deleteAll()
                db.structuredConfigDao().deleteAllDocumentPreferences()
                db.structuredConfigDao().deleteAllPackageProgress()
                db.structuredConfigDao().deleteAllPackages()
                db.structuredConfigDao().deleteAllInstallations()
                db.structuredConfigDao().deleteAllOptions()
                db.financeDao().deleteAllTransactions()
                db.financeDao().deleteAllRecurringTemplates()
                db.financeDao().deleteAllSavingsPlans()
                db.financeDao().deleteAllBudgets()
                db.financeDao().deleteAllCategories()

                payload.clients.forEach { db.clientDao().insert(it) }
                if (payload.serviceCategories.isNotEmpty()) db.serviceDao().insertCategories(payload.serviceCategories)
                if (payload.clientServices.isNotEmpty()) db.serviceDao().insertServices(payload.clientServices)
                payload.monthlyBills.forEach { db.billDao().insertBill(it) }
                if (payload.billItems.isNotEmpty()) db.billDao().insertBillItems(payload.billItems)
                if (payload.expenseItems.isNotEmpty()) db.billDao().insertExpenseItems(payload.expenseItems)
                payload.payments.forEach { db.paymentDao().insertPayment(it) }
                if (payload.paymentAllocations.isNotEmpty()) db.paymentDao().insertAllocations(payload.paymentAllocations)
                payload.attachments.forEach { db.attachmentDao().insert(it) }
                payload.settings?.let { db.settingsDao().saveSettings(it.copy(id = 1)) }
                payload.masterDropdownOptions?.let { if (it.isNotEmpty()) db.structuredConfigDao().insertOptions(it) }
                payload.portalInstallationRecords?.let { if (it.isNotEmpty()) db.structuredConfigDao().insertInstallations(it) }
                payload.monthlyPackages?.forEach { db.structuredConfigDao().insertPackage(it) }
                payload.monthlyPackageProgress?.forEach { db.structuredConfigDao().savePackageProgress(it) }
                payload.documentPreferences?.forEach { db.structuredConfigDao().saveDocumentPreference(it) }
                payload.financeCategories?.let { if (it.isNotEmpty()) db.financeDao().insertCategories(it) }
                payload.savingsPlans?.forEach { db.financeDao().insertSavingsPlan(it) }
                payload.recurringExpenseTemplates?.forEach { db.financeDao().insertRecurringTemplate(it) }
                payload.financeTransactions?.let { list ->
                    if (list.isNotEmpty()) {
                        val normalized = if (payload.schemaVersion < 5) {
                            list.map { it.copy(isCompleted = true, deductFromMonthlyBalance = true) }
                        } else list
                        db.financeDao().insertTransactions(normalized)
                    }
                }
                payload.financeBudgets?.forEach { db.financeDao().saveBudget(it) }
            }
            // Safely initialize default finance categories when restoring older v1-v3 backups
            if (payload.financeCategories.isNullOrEmpty()) {
                com.codemastersk.workledger.data.FinanceRepository(context, db).ensureDefaultCategories()
            }

            Result.success(payload.monthlyBills.size)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun restoreFromUri(srcUri: Uri): Result<Int> = withContext(Dispatchers.IO) {
        val temp = File(context.cacheDir, "restore_import_${System.currentTimeMillis()}.zip")
        try {
            context.contentResolver.openInputStream(srcUri)?.use { input ->
                FileOutputStream(temp).use { output -> input.copyTo(output) }
            } ?: return@withContext Result.failure(IllegalArgumentException("Unable to read backup file"))
            restoreFromZipFile(temp)
        } finally {
            temp.delete()
        }
    }
}
