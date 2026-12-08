package com.codemastersk.workledger.data.dao

import androidx.lifecycle.LiveData
import androidx.room.*
import com.codemastersk.workledger.data.entity.*

@Dao
interface ClientDao {
    @Query("SELECT * FROM clients WHERE isArchived = 0 ORDER BY name COLLATE NOCASE ASC")
    fun observeActiveClients(): LiveData<List<ClientEntity>>

    @Query("SELECT * FROM clients ORDER BY isArchived ASC, name COLLATE NOCASE ASC")
    fun observeAllClients(): LiveData<List<ClientEntity>>

    @Query("SELECT * FROM clients WHERE isArchived = 0 ORDER BY name COLLATE NOCASE ASC")
    suspend fun getActiveClients(): List<ClientEntity>

    @Query("SELECT * FROM clients ORDER BY isArchived ASC, name COLLATE NOCASE ASC")
    suspend fun getAllClients(): List<ClientEntity>

    @Query("SELECT * FROM clients WHERE id = :id")
    suspend fun getById(id: Long): ClientEntity?

    @Query("SELECT COUNT(*) FROM clients")
    suspend fun count(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(client: ClientEntity): Long

    @Update
    suspend fun update(client: ClientEntity)

    @Query("UPDATE clients SET isArchived = :archived, updatedAt = :updatedAt WHERE id = :id")
    suspend fun setArchived(id: Long, archived: Boolean, updatedAt: Long = System.currentTimeMillis())

    @Query("DELETE FROM clients")
    suspend fun deleteAll()
}

@Dao
interface ServiceDao {
    @Query("SELECT * FROM service_categories ORDER BY sortOrder ASC, name ASC")
    suspend fun getAllCategories(): List<ServiceCategoryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCategories(categories: List<ServiceCategoryEntity>)

    @Query("DELETE FROM service_categories")
    suspend fun deleteAllCategories()

    @Query("SELECT * FROM client_services WHERE clientId = :clientId ORDER BY sortOrder ASC, name COLLATE NOCASE ASC")
    fun observeServicesForClient(clientId: Long): LiveData<List<ClientServiceEntity>>

    @Query("SELECT * FROM client_services WHERE clientId = :clientId ORDER BY sortOrder ASC, name COLLATE NOCASE ASC")
    suspend fun getServicesForClient(clientId: Long): List<ClientServiceEntity>

    @Query("SELECT * FROM client_services WHERE clientId = :clientId AND isActive = 1 ORDER BY sortOrder ASC, name COLLATE NOCASE ASC")
    suspend fun getActiveServicesForClient(clientId: Long): List<ClientServiceEntity>

    @Query("SELECT * FROM client_services ORDER BY clientId ASC, sortOrder ASC")
    suspend fun getAllServices(): List<ClientServiceEntity>

    @Query("SELECT * FROM client_services WHERE id = :id")
    suspend fun getServiceById(id: Long): ClientServiceEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertService(service: ClientServiceEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertServices(services: List<ClientServiceEntity>)

    @Update
    suspend fun updateService(service: ClientServiceEntity)

    @Delete
    suspend fun deleteService(service: ClientServiceEntity)

    @Query("DELETE FROM client_services")
    suspend fun deleteAllServices()
}

@Dao
interface BillDao {
    @Query("SELECT * FROM monthly_bills ORDER BY billingYear DESC, billingMonth DESC, createdAt DESC")
    fun observeAllBills(): LiveData<List<MonthlyBillEntity>>

    @Query("SELECT * FROM monthly_bills ORDER BY billingYear DESC, billingMonth DESC, createdAt DESC")
    suspend fun getAllBills(): List<MonthlyBillEntity>

    @Query("SELECT * FROM monthly_bills WHERE billingYear = :year AND billingMonth = :month ORDER BY createdAt DESC")
    suspend fun getBillsForPeriod(year: Int, month: Int): List<MonthlyBillEntity>

    @Query("SELECT * FROM monthly_bills WHERE billingYear = :year AND status != 'CANCELLED' ORDER BY billingMonth ASC")
    suspend fun getBillsForYear(year: Int): List<MonthlyBillEntity>

    @Query("SELECT * FROM monthly_bills WHERE clientId = :clientId ORDER BY billingYear DESC, billingMonth DESC, createdAt DESC")
    suspend fun getBillsForClient(clientId: Long): List<MonthlyBillEntity>

    @Query("SELECT * FROM monthly_bills WHERE clientId = :clientId AND billingYear = :year AND billingMonth = :month AND isSupplementary = 0 AND status != 'CANCELLED' LIMIT 1")
    suspend fun getActivePrimaryBillForPeriod(clientId: Long, year: Int, month: Int): MonthlyBillEntity?

    @Query("SELECT * FROM monthly_bills WHERE clientId = :clientId AND (billingYear < :year OR (billingYear = :year AND billingMonth < :month)) AND status != 'CANCELLED' ORDER BY billingYear DESC, billingMonth DESC LIMIT 1")
    suspend fun getMostRecentBillBefore(clientId: Long, year: Int, month: Int): MonthlyBillEntity?

    @Query("SELECT * FROM monthly_bills WHERE clientId = :clientId AND (billingYear < :year OR (billingYear = :year AND billingMonth < :month)) AND status IN ('UNPAID', 'PARTIALLY_PAID')")
    suspend fun getPriorUnpaidBills(clientId: Long, year: Int, month: Int): List<MonthlyBillEntity>

    @Query("SELECT * FROM monthly_bills WHERE id = :id")
    suspend fun getById(id: Long): MonthlyBillEntity?

    @Query("SELECT COUNT(*) FROM monthly_bills WHERE billingYear = :year AND billingMonth = :month")
    suspend fun countForPeriod(year: Int, month: Int): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBill(bill: MonthlyBillEntity): Long

    @Update
    suspend fun updateBill(bill: MonthlyBillEntity)

    @Delete
    suspend fun deleteBill(bill: MonthlyBillEntity)

    @Query("DELETE FROM monthly_bills")
    suspend fun deleteAllBills()

    // Bill items
    @Query("SELECT * FROM bill_items WHERE billId = :billId ORDER BY sortOrder ASC, id ASC")
    suspend fun getBillItems(billId: Long): List<BillItemEntity>

    @Query("SELECT * FROM bill_items ORDER BY billId ASC, sortOrder ASC")
    suspend fun getAllBillItems(): List<BillItemEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBillItems(items: List<BillItemEntity>)

    @Query("DELETE FROM bill_items WHERE billId = :billId")
    suspend fun deleteBillItemsForBill(billId: Long)

    @Query("DELETE FROM bill_items")
    suspend fun deleteAllBillItems()

    // Expense items
    @Query("SELECT * FROM expense_items WHERE billId = :billId ORDER BY sortOrder ASC, id ASC")
    suspend fun getExpenseItems(billId: Long): List<ExpenseItemEntity>

    @Query("SELECT * FROM expense_items ORDER BY billId ASC, sortOrder ASC")
    suspend fun getAllExpenseItems(): List<ExpenseItemEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertExpenseItems(items: List<ExpenseItemEntity>)

    @Query("DELETE FROM expense_items WHERE billId = :billId")
    suspend fun deleteExpenseItemsForBill(billId: Long)

    @Query("DELETE FROM expense_items")
    suspend fun deleteAllExpenseItems()
}

@Dao
interface PaymentDao {
    @Query("SELECT * FROM payments ORDER BY paymentDateMillis DESC, id DESC")
    fun observeAllPayments(): LiveData<List<PaymentEntity>>

    @Query("SELECT * FROM payments ORDER BY paymentDateMillis DESC, id DESC")
    suspend fun getAllPayments(): List<PaymentEntity>

    @Query("SELECT * FROM payments WHERE clientId = :clientId ORDER BY paymentDateMillis DESC, id DESC")
    suspend fun getPaymentsForClient(clientId: Long): List<PaymentEntity>

    @Query("SELECT * FROM payments WHERE id = :id")
    suspend fun getById(id: Long): PaymentEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPayment(payment: PaymentEntity): Long

    @Update
    suspend fun updatePayment(payment: PaymentEntity)

    @Delete
    suspend fun deletePayment(payment: PaymentEntity)

    @Query("DELETE FROM payments")
    suspend fun deleteAllPayments()

    @Query("SELECT * FROM payment_allocations ORDER BY id ASC")
    suspend fun getAllAllocations(): List<PaymentAllocationEntity>

    @Query("SELECT * FROM payment_allocations WHERE billId = :billId")
    suspend fun getAllocationsForBill(billId: Long): List<PaymentAllocationEntity>

    @Query("SELECT * FROM payment_allocations WHERE paymentId = :paymentId")
    suspend fun getAllocationsForPayment(paymentId: Long): List<PaymentAllocationEntity>

    @Query("SELECT COALESCE(SUM(allocatedPaise), 0) FROM payment_allocations WHERE billId = :billId")
    suspend fun getTotalAllocatedForBill(billId: Long): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAllocation(allocation: PaymentAllocationEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAllocations(allocations: List<PaymentAllocationEntity>)

    @Query("DELETE FROM payment_allocations WHERE paymentId = :paymentId")
    suspend fun deleteAllocationsForPayment(paymentId: Long)

    @Query("DELETE FROM payment_allocations")
    suspend fun deleteAllAllocations()
}

@Dao
interface AttachmentDao {
    @Query("SELECT * FROM attachments ORDER BY createdAt DESC")
    suspend fun getAll(): List<AttachmentEntity>

    @Query("SELECT * FROM attachments WHERE id = :id")
    suspend fun getById(id: Long): AttachmentEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(attachment: AttachmentEntity): Long

    @Delete
    suspend fun delete(attachment: AttachmentEntity)

    @Query("DELETE FROM attachments")
    suspend fun deleteAll()
}

@Dao
interface SettingsDao {
    @Query("SELECT * FROM app_settings WHERE id = 1")
    fun observeSettings(): LiveData<AppSettingsEntity?>

    @Query("SELECT * FROM app_settings WHERE id = 1")
    suspend fun getSettings(): AppSettingsEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveSettings(settings: AppSettingsEntity)

    @Query("SELECT * FROM backup_history ORDER BY createdAt DESC")
    fun observeBackupHistory(): LiveData<List<BackupHistoryEntity>>

    @Query("SELECT * FROM backup_history ORDER BY createdAt DESC")
    suspend fun getBackupHistory(): List<BackupHistoryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBackupHistory(record: BackupHistoryEntity): Long

    @Query("DELETE FROM backup_history")
    suspend fun deleteAllBackupHistory()
}

@Dao
interface StructuredConfigDao {
    // Master Dropdown Options
    @Query("SELECT * FROM master_dropdown_options WHERE groupKey = :groupKey AND isArchived = 0 ORDER BY sortOrder ASC, label COLLATE NOCASE ASC")
    suspend fun getActiveOptions(groupKey: String): List<MasterDropdownOptionEntity>

    @Query("SELECT * FROM master_dropdown_options WHERE groupKey = :groupKey AND parentValue = :parentValue AND isArchived = 0 ORDER BY sortOrder ASC, label COLLATE NOCASE ASC")
    suspend fun getActiveOptionsByParent(groupKey: String, parentValue: String): List<MasterDropdownOptionEntity>

    @Query("SELECT * FROM master_dropdown_options WHERE groupKey = :groupKey AND parentValue = :parentValue ORDER BY isArchived ASC, sortOrder ASC, label COLLATE NOCASE ASC")
    suspend fun getAllOptionsByParent(groupKey: String, parentValue: String): List<MasterDropdownOptionEntity>

    @Query("SELECT * FROM master_dropdown_options ORDER BY groupKey ASC, sortOrder ASC, label COLLATE NOCASE ASC")
    suspend fun getAllOptions(): List<MasterDropdownOptionEntity>

    @Query("SELECT * FROM master_dropdown_options WHERE groupKey = :groupKey AND parentValue = :parentValue AND LOWER(label) = LOWER(:label) LIMIT 1")
    suspend fun findOption(groupKey: String, parentValue: String, label: String): MasterDropdownOptionEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertOption(option: MasterDropdownOptionEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertOptions(options: List<MasterDropdownOptionEntity>)

    @Update
    suspend fun updateOption(option: MasterDropdownOptionEntity)

    @Delete
    suspend fun deleteOption(option: MasterDropdownOptionEntity)

    @Query("UPDATE master_dropdown_options SET sortOrder = :sortOrder WHERE id = :id")
    suspend fun updateOptionSortOrder(id: Long, sortOrder: Int)

    @Query("DELETE FROM master_dropdown_options")
    suspend fun deleteAllOptions()

    // Portal Installation Records
    @Query("SELECT * FROM portal_installation_records WHERE clientId = :clientId AND LOWER(topicName) = LOWER(:topicName) ORDER BY createdAt DESC")
    suspend fun getInstallationsForTopic(clientId: Long, topicName: String): List<PortalInstallationRecordEntity>

    @Query("SELECT * FROM portal_installation_records WHERE billId = :billId")
    suspend fun getInstallationsForBill(billId: Long): List<PortalInstallationRecordEntity>

    @Query("SELECT * FROM portal_installation_records ORDER BY id ASC")
    suspend fun getAllInstallations(): List<PortalInstallationRecordEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertInstallations(records: List<PortalInstallationRecordEntity>)

    @Query("DELETE FROM portal_installation_records WHERE billId = :billId")
    suspend fun deleteInstallationsForBill(billId: Long)

    @Query("DELETE FROM portal_installation_records")
    suspend fun deleteAllInstallations()

    // Monthly Packages & Per-Month Progress
    @Query("SELECT * FROM monthly_packages WHERE clientId = :clientId ORDER BY isActive DESC, effectiveYear DESC, effectiveMonth DESC")
    suspend fun getPackagesForClient(clientId: Long): List<MonthlyPackageEntity>

    @Query("SELECT * FROM monthly_packages WHERE clientId = :clientId AND isActive = 1 AND (effectiveYear < :year OR (effectiveYear = :year AND effectiveMonth <= :month)) AND (endYear IS NULL OR endYear > :year OR (endYear = :year AND endMonth >= :month)) ORDER BY effectiveYear DESC, effectiveMonth DESC LIMIT 1")
    suspend fun getActivePackageForPeriod(clientId: Long, year: Int, month: Int): MonthlyPackageEntity?

    @Query("SELECT * FROM monthly_packages ORDER BY id ASC")
    suspend fun getAllPackages(): List<MonthlyPackageEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPackage(pkg: MonthlyPackageEntity): Long

    @Update
    suspend fun updatePackage(pkg: MonthlyPackageEntity)

    @Delete
    suspend fun deletePackage(pkg: MonthlyPackageEntity)

    @Query("DELETE FROM monthly_packages")
    suspend fun deleteAllPackages()

    @Query("SELECT * FROM monthly_package_progress WHERE packageId = :packageId AND billingYear = :year AND billingMonth = :month LIMIT 1")
    suspend fun getPackageProgress(packageId: Long, year: Int, month: Int): MonthlyPackageProgressEntity?

    @Query("SELECT * FROM monthly_package_progress ORDER BY id ASC")
    suspend fun getAllPackageProgress(): List<MonthlyPackageProgressEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun savePackageProgress(progress: MonthlyPackageProgressEntity): Long

    @Query("DELETE FROM monthly_package_progress")
    suspend fun deleteAllPackageProgress()

    // Document Preferences
    @Query("SELECT * FROM document_preferences WHERE clientId = :clientId AND docType = :docType LIMIT 1")
    suspend fun getDocumentPreference(clientId: Long, docType: String): DocumentPreferenceEntity?

    @Query("SELECT * FROM document_preferences ORDER BY id ASC")
    suspend fun getAllDocumentPreferences(): List<DocumentPreferenceEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveDocumentPreference(pref: DocumentPreferenceEntity): Long

    @Query("DELETE FROM document_preferences")
    suspend fun deleteAllDocumentPreferences()
}
