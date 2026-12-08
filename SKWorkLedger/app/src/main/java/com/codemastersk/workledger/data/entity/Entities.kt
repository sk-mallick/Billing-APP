package com.codemastersk.workledger.data.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "clients")
data class ClientEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val businessCategory: String = "",
    val contactPerson: String = "",
    val phone: String = "",
    val email: String = "",
    val address: String = "",
    val initials: String = "",
    val notes: String = "",
    val isArchived: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "service_categories")
data class ServiceCategoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val sortOrder: Int = 0
)

@Entity(
    tableName = "client_services",
    foreignKeys = [
        ForeignKey(
            entity = ClientEntity::class,
            parentColumns = ["id"],
            childColumns = ["clientId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("clientId")]
)
data class ClientServiceEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val clientId: Long,
    val name: String,
    val categoryName: String = "General",
    val billingType: String = BillingType.HOURLY,
    val defaultUnit: String = "hr",
    val defaultRatePaise: Long = 0L,
    val description: String = "",
    val isActive: Boolean = true,
    val sortOrder: Int = 0,
    val templateType: String = BillingTemplate.STANDARD,
    val defaultEntryFormat: String = "",
    val linkedComponentsJson: String = "",
    val isRecurring: Boolean = false
)

@Entity(
    tableName = "monthly_bills",
    foreignKeys = [
        ForeignKey(
            entity = ClientEntity::class,
            parentColumns = ["id"],
            childColumns = ["clientId"],
            onDelete = ForeignKey.RESTRICT
        )
    ],
    indices = [
        Index("clientId"),
        Index(value = ["invoiceNumber"], unique = true),
        Index(value = ["clientId", "billingYear", "billingMonth"])
    ]
)
data class MonthlyBillEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val clientId: Long,
    val billingMonth: Int, // 1..12
    val billingYear: Int,
    val invoiceNumber: String,
    val isSupplementary: Boolean = false,
    val status: String = BillStatus.DRAFT,
    val serviceSubtotalPaise: Long = 0L,
    val projectSubtotalPaise: Long = 0L,
    val reimbursableExpenseSubtotalPaise: Long = 0L,
    val discountPaise: Long = 0L,
    val adjustmentPaise: Long = 0L,
    val taxPaise: Long = 0L,
    val totalAmountPaise: Long = 0L,
    val notes: String = "",
    val internalNotes: String = "",
    val issueDateMillis: Long? = null,
    val dueDateMillis: Long? = null,
    val finalizedAt: Long? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "bill_items",
    foreignKeys = [
        ForeignKey(
            entity = MonthlyBillEntity::class,
            parentColumns = ["id"],
            childColumns = ["billId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("billId")]
)
data class BillItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val billId: Long,
    val section: String = ItemSection.SERVICE, // SERVICE or PROJECT
    val sourceServiceId: Long? = null,
    val itemName: String,
    val description: String = "",
    val billingType: String = BillingType.HOURLY,
    val unitLabel: String = "hr",
    val quantity: Double = 0.0,
    val ratePaise: Long = 0L,
    val agreedBudgetPaise: Long? = null,
    val amountPaise: Long = 0L,
    val completionDateMillis: Long? = null,
    val reference: String = "",
    val notes: String = "",
    val sortOrder: Int = 0,
    val templateType: String = BillingTemplate.STANDARD,
    val structuredDataJson: String = ""
)

@Entity(
    tableName = "expense_items",
    foreignKeys = [
        ForeignKey(
            entity = MonthlyBillEntity::class,
            parentColumns = ["id"],
            childColumns = ["billId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("billId")]
)
data class ExpenseItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val billId: Long,
    val itemName: String,
    val category: String = "General",
    val purchaseDateMillis: Long? = null,
    val quantity: Double = 1.0,
    val unitPricePaise: Long = 0L,
    val totalPaise: Long = 0L,
    val isReimbursable: Boolean = true,
    val receiptAttachmentId: Long? = null,
    val reference: String = "",
    val description: String = "",
    val sortOrder: Int = 0
)

@Entity(
    tableName = "payments",
    foreignKeys = [
        ForeignKey(
            entity = ClientEntity::class,
            parentColumns = ["id"],
            childColumns = ["clientId"],
            onDelete = ForeignKey.RESTRICT
        )
    ],
    indices = [Index("clientId")]
)
data class PaymentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val clientId: Long,
    val paymentDateMillis: Long = System.currentTimeMillis(),
    val amountPaise: Long,
    val method: String = PaymentMethod.UPI,
    val isAdvance: Boolean = false,
    val transactionRef: String = "",
    val notes: String = "",
    val isReversed: Boolean = false,
    val reversedAtMillis: Long? = null,
    val reversalReason: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "payment_allocations",
    foreignKeys = [
        ForeignKey(
            entity = PaymentEntity::class,
            parentColumns = ["id"],
            childColumns = ["paymentId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = MonthlyBillEntity::class,
            parentColumns = ["id"],
            childColumns = ["billId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("paymentId"), Index("billId")]
)
data class PaymentAllocationEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val paymentId: Long,
    val billId: Long,
    val allocatedPaise: Long
)

@Entity(tableName = "attachments")
data class AttachmentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val fileName: String,
    val mimeType: String,
    val relativePath: String,
    val sizeBytes: Long = 0L,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "app_settings")
data class AppSettingsEntity(
    @PrimaryKey val id: Int = 1,
    val businessName: String = "Code Master SK",
    val businessTagline: String = "Technical, Academic & Creative Digital Services",
    val businessPhone: String = "",
    val businessEmail: String = "",
    val businessAddress: String = "",
    val invoicePrefix: String = "SK",
    val currencySymbol: String = "₹",
    val invoiceTemplate: String = InvoiceTemplate.DETAILED,
    val paymentInstructions: String = "Please pay via UPI or Bank Transfer. Mention Invoice Number in remarks.",
    val themeMode: String = ThemeMode.DARK,
    val appPinHash: String = "",
    val lanServerPort: Int = 8090,
    val lanPin: String = "246810",
    val autoBackupEnabled: Boolean = true,
    val lastBackupAt: Long? = null,
    val includePaymentDetailsOnPdf: Boolean = false
)

@Entity(tableName = "backup_history")
data class BackupHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val fileName: String,
    val filePath: String,
    val sizeBytes: Long,
    val backupType: String, // AUTO, MANUAL, SAFETY
    val checksumSha256: String,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "master_dropdown_options",
    indices = [Index(value = ["groupKey", "parentValue", "label"], unique = true)]
)
data class MasterDropdownOptionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val groupKey: String,
    val parentValue: String = "",
    val label: String,
    val isArchived: Boolean = false,
    val sortOrder: Int = 0,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "portal_installation_records",
    indices = [Index("clientId"), Index("billId"), Index(value = ["clientId", "topicName", "levelName", "portalType", "workBatchId"])]
)
data class PortalInstallationRecordEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val clientId: Long,
    val billId: Long,
    val topicName: String,
    val levelName: String = "",
    val portalType: String, // TEACHER or STUDENT
    val workBatchId: String = "default",
    val installedAtMillis: Long? = null,
    val ratePaise: Long = 0L,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "monthly_packages",
    indices = [Index("clientId")]
)
data class MonthlyPackageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val clientId: Long,
    val name: String,
    val monthlyPricePaise: Long = 0L,
    val effectiveYear: Int,
    val effectiveMonth: Int,
    val endYear: Int? = null,
    val endMonth: Int? = null,
    val deliverablesJson: String = "[]", // JSON array of PackageDeliverableTarget
    val notes: String = "",
    val isActive: Boolean = true,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "monthly_package_progress",
    indices = [Index(value = ["packageId", "billingYear", "billingMonth"], unique = true)]
)
data class MonthlyPackageProgressEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val packageId: Long,
    val clientId: Long,
    val billingYear: Int,
    val billingMonth: Int,
    val billId: Long? = null,
    val deliverablesProgressJson: String = "[]", // JSON array of PackageDeliverableProgress
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "document_preferences",
    indices = [Index(value = ["clientId", "docType"], unique = true)]
)
data class DocumentPreferenceEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val clientId: Long,
    val docType: String,
    val prefsJson: String = "{}",
    val updatedAt: Long = System.currentTimeMillis()
)
