package com.codemastersk.workledger.data

import android.content.Context
import android.net.Uri
import androidx.lifecycle.LiveData
import androidx.room.withTransaction
import com.codemastersk.workledger.data.entity.*
import com.codemastersk.workledger.data.model.*
import com.codemastersk.workledger.domain.BillingEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

class WorkLedgerRepository(
    private val context: Context,
    val db: WorkLedgerDatabase
) {
    private val clientDao = db.clientDao()
    private val serviceDao = db.serviceDao()
    private val billDao = db.billDao()
    private val paymentDao = db.paymentDao()
    private val attachmentDao = db.attachmentDao()
    private val settingsDao = db.settingsDao()
    private val structuredDao = db.structuredConfigDao()
    private val gson = com.google.gson.Gson()

    // Observable streams for reactive Android UI
    fun observeActiveClients(): LiveData<List<ClientEntity>> = clientDao.observeActiveClients()
    fun observeAllClients(): LiveData<List<ClientEntity>> = clientDao.observeAllClients()
    fun observeServicesForClient(clientId: Long): LiveData<List<ClientServiceEntity>> = serviceDao.observeServicesForClient(clientId)
    fun observeAllBills(): LiveData<List<MonthlyBillEntity>> = billDao.observeAllBills()
    fun observeAllPayments(): LiveData<List<PaymentEntity>> = paymentDao.observeAllPayments()
    fun observeSettings(): LiveData<AppSettingsEntity?> = settingsDao.observeSettings()
    fun observeBackupHistory(): LiveData<List<BackupHistoryEntity>> = settingsDao.observeBackupHistory()

    // --- Settings ---
    suspend fun getSettings(): AppSettingsEntity {
        return settingsDao.getSettings() ?: AppSettingsEntity().also { settingsDao.saveSettings(it) }
    }

    suspend fun saveSettings(settings: AppSettingsEntity) {
        settingsDao.saveSettings(settings.copy(id = 1))
    }

    // --- Clients & Services ---
    suspend fun getAllClients(includeArchived: Boolean = true): List<ClientEntity> =
        if (includeArchived) clientDao.getAllClients() else clientDao.getActiveClients()

    suspend fun getClientById(id: Long): ClientEntity? = clientDao.getById(id)

    suspend fun saveClient(client: ClientEntity): Long {
        val now = System.currentTimeMillis()
        val initials = client.initials.trim().ifEmpty {
            client.name.trim().split(Regex("\\s+"))
                .take(2)
                .mapNotNull { it.firstOrNull()?.uppercaseChar() }
                .joinToString("")
                .ifEmpty { "CL" }
        }
        return if (client.id == 0L) {
            clientDao.insert(client.copy(initials = initials, createdAt = now, updatedAt = now))
        } else {
            val updated = client.copy(initials = initials, updatedAt = now)
            clientDao.update(updated)
            updated.id
        }
    }

    suspend fun setClientArchived(clientId: Long, archived: Boolean) {
        clientDao.setArchived(clientId, archived)
    }

    suspend fun getServicesForClient(clientId: Long, activeOnly: Boolean = false): List<ClientServiceEntity> =
        if (activeOnly) serviceDao.getActiveServicesForClient(clientId) else serviceDao.getServicesForClient(clientId)

    suspend fun saveClientService(service: ClientServiceEntity): Long {
        return if (service.id == 0L) {
            serviceDao.insertService(service)
        } else {
            serviceDao.updateService(service)
            service.id
        }
    }

    suspend fun deleteClientService(service: ClientServiceEntity) {
        serviceDao.deleteService(service)
    }

    suspend fun getServiceCategories(): List<ServiceCategoryEntity> = serviceDao.getAllCategories()

    // --- Monthly Bills ---
    suspend fun createOrOpenBillForPeriod(
        clientId: Long,
        month: Int,
        year: Int,
        supplementary: Boolean = false,
        copyPreviousMonth: Boolean = false
    ): Long = db.withTransaction {
        if (!supplementary) {
            val existing = billDao.getActivePrimaryBillForPeriod(clientId, year, month)
            if (existing != null) return@withTransaction existing.id
        }

        val settings = getSettings()
        val seq = billDao.countForPeriod(year, month) + 1
        var invoiceNum = BillingEngine.generateInvoiceNumber(settings.invoicePrefix, year, month, seq)
        // Ensure uniqueness even if bills were deleted
        var attempt = seq
        while (billDao.getAllBills().any { it.invoiceNumber == invoiceNum }) {
            attempt++
            invoiceNum = BillingEngine.generateInvoiceNumber(settings.invoicePrefix, year, month, attempt)
        }

        val now = System.currentTimeMillis()
        val billId = billDao.insertBill(
            MonthlyBillEntity(
                clientId = clientId,
                billingMonth = month,
                billingYear = year,
                invoiceNumber = invoiceNum,
                isSupplementary = supplementary,
                status = BillStatus.DRAFT,
                createdAt = now,
                updatedAt = now
            )
        )

        if (copyPreviousMonth) {
            val prevBill = billDao.getMostRecentBillBefore(clientId, year, month)
            if (prevBill != null) {
                val prevItems = billDao.getBillItems(prevBill.id)
                val copied = BillingEngine.buildNextMonthDraftItems(prevItems, billId)
                if (copied.isNotEmpty()) {
                    billDao.insertBillItems(copied)
                    recalculateAndPersistBillTotals(billId)
                }
            }
        }
        // New monthly bills ALWAYS start with a clean transactional workspace (no previous topics,
        // quantities, expenses, or unconfirmed recurring charges auto-inserted).

        billId
    }

    suspend fun copyPreviousMonthIntoBill(billId: Long): Int = db.withTransaction {
        val bill = billDao.getById(billId) ?: return@withTransaction 0
        if (bill.status != BillStatus.DRAFT) return@withTransaction 0
        val prevBill = billDao.getMostRecentBillBefore(bill.clientId, bill.billingYear, bill.billingMonth)
            ?: return@withTransaction 0
        val prevItems = billDao.getBillItems(prevBill.id)
        val copied = BillingEngine.buildNextMonthDraftItems(prevItems, billId)
        if (copied.isNotEmpty()) {
            // Keep any existing project items; replace service items with previous structure
            val existingProjects = billDao.getBillItems(billId).filter { it.section == ItemSection.PROJECT }
            billDao.deleteBillItemsForBill(billId)
            billDao.insertBillItems(copied + existingProjects)
            recalculateAndPersistBillTotals(billId)
        }
        copied.size
    }

    suspend fun saveBillDraft(
        billId: Long,
        items: List<BillItemEntity>,
        expenses: List<ExpenseItemEntity>,
        discountPaise: Long,
        adjustmentPaise: Long,
        taxPaise: Long,
        notes: String,
        internalNotes: String,
        dueDateMillis: Long?,
        issueDateMillis: Long? = null
    ): MonthlyBillEntity = db.withTransaction {
        val current = billDao.getById(billId) ?: error("Bill not found: $billId")
        val normalizedItems = items.mapIndexed { idx, item ->
            val amt = BillingEngine.calculateItemAmountPaise(item.billingType, item.quantity, item.ratePaise)
            item.copy(id = 0, billId = billId, amountPaise = amt, sortOrder = idx + 1)
        }
        val normalizedExpenses = expenses.mapIndexed { idx, exp ->
            val amt = BillingEngine.calculateExpenseAmountPaise(exp.quantity, exp.unitPricePaise)
            exp.copy(id = 0, billId = billId, totalPaise = amt, sortOrder = idx + 1)
        }

        billDao.deleteBillItemsForBill(billId)
        billDao.deleteExpenseItemsForBill(billId)
        if (normalizedItems.isNotEmpty()) billDao.insertBillItems(normalizedItems)
        if (normalizedExpenses.isNotEmpty()) billDao.insertExpenseItems(normalizedExpenses)
        syncPortalInstallationsForBill(billId, current.clientId, normalizedItems)

        val totals = BillingEngine.calculateBillTotals(
            items = normalizedItems,
            expenses = normalizedExpenses,
            discountPaise = discountPaise,
            adjustmentPaise = adjustmentPaise,
            taxPaise = taxPaise
        )

        val allocated = paymentDao.getTotalAllocatedForBill(billId)
        val nextStatus = when (current.status) {
            BillStatus.DRAFT -> BillStatus.DRAFT
            BillStatus.CANCELLED -> BillStatus.CANCELLED
            else -> BillingEngine.computeFinalizedBillStatus(totals.currentMonthTotalPaise, allocated)
        }

        val updated = current.copy(
            serviceSubtotalPaise = totals.serviceSubtotalPaise,
            projectSubtotalPaise = totals.projectSubtotalPaise,
            reimbursableExpenseSubtotalPaise = totals.reimbursableExpenseSubtotalPaise,
            discountPaise = totals.discountPaise,
            adjustmentPaise = totals.adjustmentPaise,
            taxPaise = totals.taxPaise,
            totalAmountPaise = totals.currentMonthTotalPaise,
            status = nextStatus,
            notes = notes,
            internalNotes = internalNotes,
            issueDateMillis = issueDateMillis ?: current.issueDateMillis,
            dueDateMillis = dueDateMillis,
            updatedAt = System.currentTimeMillis()
        )
        billDao.updateBill(updated)
        updated
    }

    suspend fun finalizeBill(billId: Long): MonthlyBillEntity = db.withTransaction {
        val current = billDao.getById(billId) ?: error("Bill not found: $billId")
        val allocated = paymentDao.getTotalAllocatedForBill(billId)
        val status = BillingEngine.computeFinalizedBillStatus(current.totalAmountPaise, allocated)
        val now = System.currentTimeMillis()
        val updated = current.copy(
            status = status,
            issueDateMillis = current.issueDateMillis ?: now,
            finalizedAt = current.finalizedAt ?: now,
            updatedAt = now
        )
        billDao.updateBill(updated)
        updated
    }

    suspend fun reopenBillForRevision(billId: Long): MonthlyBillEntity = db.withTransaction {
        val current = billDao.getById(billId) ?: error("Bill not found: $billId")
        val updated = current.copy(status = BillStatus.DRAFT, updatedAt = System.currentTimeMillis())
        billDao.updateBill(updated)
        updated
    }

    suspend fun cancelBill(billId: Long): MonthlyBillEntity = db.withTransaction {
        val current = billDao.getById(billId) ?: error("Bill not found: $billId")
        val updated = current.copy(status = BillStatus.CANCELLED, updatedAt = System.currentTimeMillis())
        billDao.updateBill(updated)
        updated
    }

    suspend fun deleteDraftBill(billId: Long): Boolean = db.withTransaction {
        val current = billDao.getById(billId) ?: return@withTransaction false
        if (current.status != BillStatus.DRAFT) return@withTransaction false
        billDao.deleteBill(current)
        true
    }

    private suspend fun recalculateAndPersistBillTotals(billId: Long) {
        val current = billDao.getById(billId) ?: return
        val items = billDao.getBillItems(billId)
        val expenses = billDao.getExpenseItems(billId)
        val totals = BillingEngine.calculateBillTotals(
            items, expenses, current.discountPaise, current.adjustmentPaise, current.taxPaise
        )
        billDao.updateBill(
            current.copy(
                serviceSubtotalPaise = totals.serviceSubtotalPaise,
                projectSubtotalPaise = totals.projectSubtotalPaise,
                reimbursableExpenseSubtotalPaise = totals.reimbursableExpenseSubtotalPaise,
                totalAmountPaise = totals.currentMonthTotalPaise,
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun hasPreviousBillBefore(clientId: Long, year: Int, month: Int): Boolean {
        return billDao.getMostRecentBillBefore(clientId, year, month) != null
    }

    suspend fun getPreviousOutstandingForClientBefore(clientId: Long, year: Int, month: Int): Long {
        val priorUnpaid = billDao.getPriorUnpaidBills(clientId, year, month)
        var sum = 0L
        for (b in priorUnpaid) {
            val allocated = paymentDao.getTotalAllocatedForBill(b.id)
            sum += BillingEngine.computeRemainingBalancePaise(b.totalAmountPaise, allocated)
        }
        return sum
    }

    suspend fun getBillWithDetails(billId: Long): BillWithDetails? {
        val bill = billDao.getById(billId) ?: return null
        val client = clientDao.getById(bill.clientId) ?: return null
        val items = billDao.getBillItems(billId)
        val expenses = billDao.getExpenseItems(billId)
        val allocations = paymentDao.getAllocationsForBill(billId)
        val allocatedPayments = allocations.mapNotNull { paymentDao.getById(it.paymentId) }
            .filter { !it.isReversed }
            .distinctBy { it.id }
            .sortedBy { it.paymentDateMillis }
        val allocatedSum = allocations.sumOf { it.allocatedPaise }
        val remaining = BillingEngine.computeRemainingBalancePaise(bill.totalAmountPaise, allocatedSum)
        val prevOutstanding = getPreviousOutstandingForClientBefore(client.id, bill.billingYear, bill.billingMonth)
        return BillWithDetails(
            bill = bill,
            client = client,
            items = items,
            expenses = expenses,
            allocations = allocations,
            allocatedPaymentsPaise = allocatedSum,
            remainingBalancePaise = remaining,
            previousOutstandingPaise = prevOutstanding,
            allocatedPayments = allocatedPayments
        )
    }

    suspend fun getBillsWithDetails(
        clientId: Long? = null,
        year: Int? = null,
        month: Int? = null,
        status: String? = null,
        query: String? = null
    ): List<BillWithDetails> {
        val clientsById = clientDao.getAllClients().associateBy { it.id }
        val allBills = billDao.getAllBills().filter { b ->
            (clientId == null || b.clientId == clientId) &&
                (year == null || b.billingYear == year) &&
                (month == null || b.billingMonth == month) &&
                (status.isNullOrBlank() || status == "ALL" || b.status == status)
        }
        val q = query?.trim()?.lowercase().orEmpty()
        val result = mutableListOf<BillWithDetails>()
        for (b in allBills) {
            val c = clientsById[b.clientId] ?: continue
            if (q.isNotEmpty()) {
                val hay = "${c.name} ${b.invoiceNumber} ${BillingEngine.periodLabel(b.billingMonth, b.billingYear)} ${b.notes}".lowercase()
                if (!hay.contains(q)) continue
            }
            val allocations = paymentDao.getAllocationsForBill(b.id)
            val allocatedSum = allocations.sumOf { it.allocatedPaise }
            val remaining = if (b.status == BillStatus.CANCELLED) 0L
            else BillingEngine.computeRemainingBalancePaise(b.totalAmountPaise, allocatedSum)
            result.add(
                BillWithDetails(
                    bill = b,
                    client = c,
                    items = emptyList(),
                    expenses = emptyList(),
                    allocations = allocations,
                    allocatedPaymentsPaise = allocatedSum,
                    remainingBalancePaise = remaining,
                    previousOutstandingPaise = 0L
                )
            )
        }
        return result
    }

    // --- Payments ---
    suspend fun recordPayment(
        clientId: Long,
        amountPaise: Long,
        method: String,
        paymentDateMillis: Long,
        transactionRef: String,
        notes: String,
        isAdvance: Boolean = false,
        targetBillId: Long? = null
    ): Long = db.withTransaction {
        require(amountPaise > 0L) { "Payment amount must be greater than zero" }
        val paymentId = paymentDao.insertPayment(
            PaymentEntity(
                clientId = clientId,
                paymentDateMillis = paymentDateMillis,
                amountPaise = amountPaise,
                method = method,
                isAdvance = isAdvance,
                transactionRef = transactionRef.trim(),
                notes = notes.trim()
            )
        )

        var unallocated = amountPaise
        val candidateBills = mutableListOf<MonthlyBillEntity>()
        if (targetBillId != null) {
            billDao.getById(targetBillId)?.let { candidateBills.add(it) }
        }
        // Also allocate any remainder to oldest unpaid finalized bills of this client
        if (!isAdvance) {
            val clientUnpaid = billDao.getBillsForClient(clientId)
                .filter { it.status == BillStatus.UNPAID || it.status == BillStatus.PARTIALLY_PAID }
                .sortedWith(compareBy<MonthlyBillEntity> { it.billingYear }.thenBy { it.billingMonth }.thenBy { it.id })
            for (b in clientUnpaid) {
                if (candidateBills.none { it.id == b.id }) candidateBills.add(b)
            }
        }

        for (bill in candidateBills) {
            if (unallocated <= 0L) break
            if (bill.status == BillStatus.CANCELLED) continue
            val alreadyPaid = paymentDao.getTotalAllocatedForBill(bill.id)
            val remaining = BillingEngine.computeRemainingBalancePaise(bill.totalAmountPaise, alreadyPaid)
            if (remaining <= 0L) continue

            val alloc = minOf(unallocated, remaining)
            paymentDao.insertAllocation(
                PaymentAllocationEntity(
                    paymentId = paymentId,
                    billId = bill.id,
                    allocatedPaise = alloc
                )
            )
            unallocated -= alloc

            val newPaid = alreadyPaid + alloc
            val newStatus = if (bill.status == BillStatus.DRAFT) {
                BillStatus.DRAFT
            } else {
                BillingEngine.computeFinalizedBillStatus(bill.totalAmountPaise, newPaid)
            }
            billDao.updateBill(bill.copy(status = newStatus, updatedAt = System.currentTimeMillis()))
        }

        paymentId
    }

    suspend fun updatePaymentMetadata(
        paymentId: Long,
        paymentDateMillis: Long,
        method: String,
        transactionRef: String,
        notes: String
    ) = db.withTransaction {
        val current = paymentDao.getById(paymentId) ?: return@withTransaction
        if (current.isReversed) return@withTransaction
        paymentDao.updatePayment(
            current.copy(
                paymentDateMillis = paymentDateMillis,
                method = method,
                transactionRef = transactionRef.trim(),
                notes = notes.trim(),
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    /**
     * Controlled payment reversal: marks payment as reversed (preserving audit trail),
     * removes its bill allocations, and recalculates affected bill statuses.
     */
    suspend fun reversePayment(paymentId: Long, reason: String = "") = db.withTransaction {
        val payment = paymentDao.getById(paymentId) ?: return@withTransaction
        if (payment.isReversed) return@withTransaction
        val allocs = paymentDao.getAllocationsForPayment(paymentId)
        val affectedBillIds = allocs.map { it.billId }.distinct()
        paymentDao.deleteAllocationsForPayment(paymentId)
        val now = System.currentTimeMillis()
        paymentDao.updatePayment(
            payment.copy(
                isReversed = true,
                reversedAtMillis = now,
                reversalReason = reason.trim(),
                updatedAt = now
            )
        )
        for (billId in affectedBillIds) {
            val bill = billDao.getById(billId) ?: continue
            if (bill.status != BillStatus.DRAFT && bill.status != BillStatus.CANCELLED) {
                val paid = paymentDao.getTotalAllocatedForBill(billId)
                val status = BillingEngine.computeFinalizedBillStatus(bill.totalAmountPaise, paid)
                billDao.updateBill(bill.copy(status = status, updatedAt = now))
            }
        }
    }

    suspend fun deletePayment(paymentId: Long) = reversePayment(paymentId, "Reversed by user")

    suspend fun getPaymentsWithDetails(clientId: Long? = null): List<PaymentWithDetails> {
        val clientsById = clientDao.getAllClients().associateBy { it.id }
        val billsById = billDao.getAllBills().associateBy { it.id }
        val payments = if (clientId != null) paymentDao.getPaymentsForClient(clientId) else paymentDao.getAllPayments()
        return payments.map { p ->
            val allocs = paymentDao.getAllocationsForPayment(p.id)
            val invNums = allocs.mapNotNull { billsById[it.billId]?.invoiceNumber }
            PaymentWithDetails(
                payment = p,
                clientName = clientsById[p.clientId]?.name ?: "Client #${p.clientId}",
                allocatedBillNumbers = invNums,
                allocatedPaise = allocs.sumOf { it.allocatedPaise }
            )
        }
    }

    // --- Dashboard & Annual Summary ---
    suspend fun getDashboardSummary(month: Int, year: Int): DashboardSummary {
        val activeClients = clientDao.getActiveClients()
        val periodBills = billDao.getBillsForPeriod(year, month).filter { it.status != BillStatus.CANCELLED }
        val billsByClient = periodBills.groupBy { it.clientId }

        var totalBilled = 0L
        var totalService = 0L
        var totalProject = 0L
        var totalReimb = 0L
        var totalReceived = 0L
        var currentMonthDue = 0L
        var previousDuesTotal = 0L

        val cal = java.util.Calendar.getInstance()
        val cashInMonth = paymentDao.getAllPayments()
            .filter { p ->
                if (p.isReversed) return@filter false
                cal.timeInMillis = p.paymentDateMillis
                cal.get(java.util.Calendar.YEAR) == year && (cal.get(java.util.Calendar.MONTH) + 1) == month
            }
            .sumOf { it.amountPaise }

        val overviews = mutableListOf<ClientMonthOverview>()
        for (client in activeClients) {
            val cBills = billsByClient[client.id].orEmpty()
            val primaryBill = cBills.firstOrNull { !it.isSupplementary } ?: cBills.firstOrNull()
            val prevDue = getPreviousOutstandingForClientBefore(client.id, year, month)
            previousDuesTotal += prevDue

            if (cBills.isEmpty()) {
                overviews.add(
                    ClientMonthOverview(
                        client = client,
                        billId = null,
                        invoiceNumber = null,
                        billAmountPaise = 0L,
                        receivedPaise = 0L,
                        outstandingPaise = prevDue,
                        previousOutstandingPaise = prevDue,
                        status = BillStatus.NOT_CREATED
                    )
                )
            } else {
                var cBilled = 0L
                var cReceived = 0L
                var cIssuedBilled = 0L
                var cIssuedReceived = 0L
                for (b in cBills) {
                    val paid = paymentDao.getTotalAllocatedForBill(b.id)
                    cBilled += b.totalAmountPaise
                    cReceived += paid
                    // Only issued bills (non-DRAFT) count toward issued monthly billing & progress bar
                    if (b.status != BillStatus.DRAFT) {
                        cIssuedBilled += b.totalAmountPaise
                        cIssuedReceived += paid
                        totalBilled += b.totalAmountPaise
                        totalService += b.serviceSubtotalPaise
                        totalProject += b.projectSubtotalPaise
                        totalReimb += b.reimbursableExpenseSubtotalPaise
                        totalReceived += paid
                    }
                }
                val clientCurrentDue = maxOf(0L, cIssuedBilled - cIssuedReceived)
                currentMonthDue += clientCurrentDue
                val combinedOutstanding = clientCurrentDue + prevDue

                overviews.add(
                    ClientMonthOverview(
                        client = client,
                        billId = primaryBill?.id,
                        invoiceNumber = primaryBill?.invoiceNumber,
                        billAmountPaise = cBilled,
                        receivedPaise = cReceived,
                        outstandingPaise = combinedOutstanding,
                        previousOutstandingPaise = prevDue,
                        status = primaryBill?.status ?: BillStatus.DRAFT
                    )
                )
            }
        }

        return DashboardSummary(
            month = month,
            year = year,
            totalMonthlyBillingPaise = totalBilled,
            totalServiceIncomePaise = totalService,
            totalProjectIncomePaise = totalProject,
            totalReimbursableExpensesPaise = totalReimb,
            totalPaymentsReceivedPaise = totalReceived,
            cashReceivedInMonthPaise = cashInMonth,
            currentMonthDuePaise = currentMonthDue,
            previousDuesPaise = previousDuesTotal,
            totalOutstandingBalancePaise = currentMonthDue + previousDuesTotal,
            clientOverviews = overviews
        )
    }

    suspend fun getAnnualSummary(year: Int): AnnualSummary {
        // Only issued bills (exclude DRAFT and CANCELLED) count toward annual financial summary
        val bills = billDao.getBillsForYear(year).filter { it.status != BillStatus.DRAFT }
        val clientsById = clientDao.getAllClients().associateBy { it.id }

        val billPaidMap = mutableMapOf<Long, Long>()
        for (b in bills) {
            billPaidMap[b.id] = paymentDao.getTotalAllocatedForBill(b.id)
        }

        val monthRows = (1..12).mapNotNull { m ->
            val mBills = bills.filter { it.billingMonth == m }
            if (mBills.isEmpty()) return@mapNotNull null
            val svc = mBills.sumOf { it.serviceSubtotalPaise }
            val proj = mBills.sumOf { it.projectSubtotalPaise }
            val reimb = mBills.sumOf { it.reimbursableExpenseSubtotalPaise }
            val total = mBills.sumOf { it.totalAmountPaise }
            val paid = mBills.sumOf { billPaidMap[it.id] ?: 0L }
            MonthSummaryRow(
                month = m,
                year = year,
                billCount = mBills.size,
                serviceIncomePaise = svc,
                projectIncomePaise = proj,
                reimbursableExpensePaise = reimb,
                totalBilledPaise = total,
                paymentsReceivedPaise = paid,
                outstandingPaise = maxOf(0L, total - paid)
            )
        }

        val clientRows = bills.groupBy { it.clientId }.map { (cId, cBills) ->
            val svc = cBills.sumOf { it.serviceSubtotalPaise + it.projectSubtotalPaise }
            val reimb = cBills.sumOf { it.reimbursableExpenseSubtotalPaise }
            val total = cBills.sumOf { it.totalAmountPaise }
            val paid = cBills.sumOf { billPaidMap[it.id] ?: 0L }
            ClientYearRow(
                clientId = cId,
                clientName = clientsById[cId]?.name ?: "Client #$cId",
                billCount = cBills.size,
                serviceIncomePaise = svc,
                reimbursableExpensePaise = reimb,
                totalBilledPaise = total,
                paymentsReceivedPaise = paid,
                outstandingPaise = maxOf(0L, total - paid)
            )
        }.sortedByDescending { it.totalBilledPaise }

        val totalBilled = bills.sumOf { it.totalAmountPaise }
        val totalSvc = bills.sumOf { it.serviceSubtotalPaise }
        val totalProj = bills.sumOf { it.projectSubtotalPaise }
        val totalReimb = bills.sumOf { it.reimbursableExpenseSubtotalPaise }
        val totalPaid = bills.sumOf { billPaidMap[it.id] ?: 0L }

        return AnnualSummary(
            year = year,
            totalBilledPaise = totalBilled,
            totalServiceIncomePaise = totalSvc,
            totalProjectIncomePaise = totalProj,
            totalReimbursableExpensesPaise = totalReimb,
            totalPaymentsReceivedPaise = totalPaid,
            totalOutstandingPaise = maxOf(0L, totalBilled - totalPaid),
            months = monthRows,
            clients = clientRows
        )
    }

    // --- Local Receipt Attachments ---
    suspend fun saveAttachmentFromUri(uri: Uri, originalName: String, mimeType: String): AttachmentEntity =
        withContext(Dispatchers.IO) {
            val dir = File(context.filesDir, "attachments").apply { mkdirs() }
            val ext = originalName.substringAfterLast('.', "bin").take(8)
            val safeName = "rcpt_${UUID.randomUUID().toString().take(8)}.$ext"
            val outFile = File(dir, safeName)
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(outFile).use { output -> input.copyTo(output) }
            }
            val entity = AttachmentEntity(
                fileName = originalName,
                mimeType = mimeType,
                relativePath = "attachments/$safeName",
                sizeBytes = outFile.length()
            )
            val id = attachmentDao.insert(entity)
            entity.copy(id = id)
        }

    suspend fun getAttachmentById(id: Long): AttachmentEntity? = attachmentDao.getById(id)

    fun resolveAttachmentFile(attachment: AttachmentEntity): File =
        File(context.filesDir, attachment.relativePath)

    // --- Smart Dropdown Master Options ---
    suspend fun getDropdownOptions(groupKey: String, parentValue: String? = null): List<MasterDropdownOptionEntity> {
        return if (parentValue != null) {
            structuredDao.getActiveOptionsByParent(groupKey, parentValue)
        } else {
            structuredDao.getActiveOptions(groupKey)
        }
    }

    suspend fun addDropdownOption(groupKey: String, label: String, parentValue: String = ""): Result<MasterDropdownOptionEntity> {
        val clean = label.trim()
        if (clean.isEmpty()) return Result.failure(IllegalArgumentException("Value cannot be empty"))
        val existing = structuredDao.findOption(groupKey, parentValue, clean)
        if (existing != null) {
            if (existing.isArchived) {
                val restored = existing.copy(isArchived = false)
                structuredDao.updateOption(restored)
                return Result.success(restored)
            }
            return Result.failure(IllegalArgumentException("\"$clean\" already exists"))
        }
        val entity = MasterDropdownOptionEntity(
            groupKey = groupKey,
            parentValue = parentValue,
            label = clean,
            sortOrder = 100
        )
        val id = structuredDao.insertOption(entity)
        return Result.success(entity.copy(id = id))
    }

    // --- Service-Scoped Subject & Topic Management (client + service isolated) ---
    suspend fun getServiceScopedOptions(
        groupKey: String,
        serviceId: Long,
        includeArchived: Boolean = false
    ): List<MasterDropdownOptionEntity> {
        val scope = ServiceWorkConfig.serviceScopeKey(serviceId)
        return if (includeArchived) {
            structuredDao.getAllOptionsByParent(groupKey, scope)
        } else {
            structuredDao.getActiveOptionsByParent(groupKey, scope)
        }
    }

    suspend fun addServiceScopedOption(
        groupKey: String,
        serviceId: Long,
        label: String
    ): Result<MasterDropdownOptionEntity> {
        val scope = ServiceWorkConfig.serviceScopeKey(serviceId)
        val existing = structuredDao.getAllOptionsByParent(groupKey, scope)
        val nextSort = (existing.maxOfOrNull { it.sortOrder } ?: 0) + 10
        val clean = label.trim()
        if (clean.isEmpty()) return Result.failure(IllegalArgumentException("Name cannot be empty"))
        val dup = structuredDao.findOption(groupKey, scope, clean)
        if (dup != null) {
            if (dup.isArchived) {
                val restored = dup.copy(isArchived = false)
                structuredDao.updateOption(restored)
                return Result.success(restored)
            }
            return Result.failure(IllegalArgumentException("\"$clean\" already exists"))
        }
        val entity = MasterDropdownOptionEntity(
            groupKey = groupKey,
            parentValue = scope,
            label = clean,
            sortOrder = nextSort
        )
        val id = structuredDao.insertOption(entity)
        return Result.success(entity.copy(id = id))
    }

    suspend fun renameDropdownOption(option: MasterDropdownOptionEntity, newLabel: String): Result<MasterDropdownOptionEntity> {
        val clean = newLabel.trim()
        if (clean.isEmpty()) return Result.failure(IllegalArgumentException("Name cannot be empty"))
        val dup = structuredDao.findOption(option.groupKey, option.parentValue, clean)
        if (dup != null && dup.id != option.id) {
            return Result.failure(IllegalArgumentException("\"$clean\" already exists"))
        }
        val updated = option.copy(label = clean)
        structuredDao.updateOption(updated)
        return Result.success(updated)
    }

    suspend fun setDropdownOptionArchived(option: MasterDropdownOptionEntity, archived: Boolean) {
        structuredDao.updateOption(option.copy(isArchived = archived))
    }

    suspend fun deleteDropdownOption(option: MasterDropdownOptionEntity) {
        structuredDao.deleteOption(option)
    }

    suspend fun reorderDropdownOptions(ordered: List<MasterDropdownOptionEntity>) {
        ordered.forEachIndexed { idx, opt ->
            structuredDao.updateOptionSortOrder(opt.id, (idx + 1) * 10)
        }
    }

    // --- Portal Installation Records ---
    suspend fun getInstallationsForTopic(clientId: Long, topicName: String): List<PortalInstallationRecordEntity> =
        structuredDao.getInstallationsForTopic(clientId, topicName)

    suspend fun syncPortalInstallationsForBill(billId: Long, clientId: Long, items: List<BillItemEntity>) {
        structuredDao.deleteInstallationsForBill(billId)
        val records = mutableListOf<PortalInstallationRecordEntity>()
        for (item in items) {
            if (item.structuredDataJson.isBlank()) continue
            if (item.templateType == BillingTemplate.TOPIC_BASED || item.templateType == BillingTemplate.LEVEL_BASED) {
                val qData = runCatching { gson.fromJson(item.structuredDataJson, QuestionWorkStructuredData::class.java) }.getOrNull() ?: continue
                if (qData.isDraft || qData.topic.isBlank()) continue
                if (qData.entryFormat == BillingTemplate.LEVEL_BASED) {
                    qData.levels.filter { it.teacherPortalInstalled }.forEach { lv ->
                        records.add(
                            PortalInstallationRecordEntity(
                                clientId = clientId, billId = billId, topicName = qData.topic,
                                levelName = lv.levelName, portalType = PortalType.TEACHER,
                                workBatchId = qData.workBatchId, installedAtMillis = lv.teacherPortalDateMillis,
                                ratePaise = qData.teacherPortalRatePaise
                            )
                        )
                    }
                } else if (qData.teacherPortalQty > 0) {
                    records.add(
                        PortalInstallationRecordEntity(
                            clientId = clientId, billId = billId, topicName = qData.topic,
                            levelName = "Topic (${qData.teacherPortalQty})", portalType = PortalType.TEACHER,
                            workBatchId = qData.workBatchId, installedAtMillis = qData.teacherPortalDateMillis,
                            ratePaise = qData.teacherPortalRatePaise
                        )
                    )
                }
                if (qData.studentPortalInstalled) {
                    records.add(
                        PortalInstallationRecordEntity(
                            clientId = clientId, billId = billId, topicName = qData.topic,
                            levelName = "", portalType = PortalType.STUDENT,
                            workBatchId = qData.workBatchId, installedAtMillis = qData.studentPortalDateMillis,
                            ratePaise = qData.studentPortalRatePaise
                        )
                    )
                }
            }
        }
        if (records.isNotEmpty()) structuredDao.insertInstallations(records)
    }

    // --- Monthly Packages & Independent Per-Month Deliverable Progress ---
    suspend fun getPackagesForClient(clientId: Long): List<MonthlyPackageEntity> =
        structuredDao.getPackagesForClient(clientId)

    suspend fun getActivePackageForPeriod(clientId: Long, year: Int, month: Int): MonthlyPackageEntity? =
        structuredDao.getActivePackageForPeriod(clientId, year, month)

    suspend fun saveMonthlyPackage(pkg: MonthlyPackageEntity): Long {
        val now = System.currentTimeMillis()
        return if (pkg.id == 0L) {
            structuredDao.insertPackage(pkg.copy(createdAt = now, updatedAt = now))
        } else {
            structuredDao.updatePackage(pkg.copy(updatedAt = now))
            pkg.id
        }
    }

    suspend fun deleteMonthlyPackage(pkg: MonthlyPackageEntity) = structuredDao.deletePackage(pkg)

    suspend fun getOrCreatePackageProgress(
        pkg: MonthlyPackageEntity,
        year: Int,
        month: Int,
        billId: Long? = null
    ): MonthlyPackageProgressEntity {
        val existing = structuredDao.getPackageProgress(pkg.id, year, month)
        if (existing != null) return existing
        val targetsType = object : com.google.gson.reflect.TypeToken<List<PackageDeliverableTarget>>() {}.type
        val targets: List<PackageDeliverableTarget> = runCatching {
            gson.fromJson<List<PackageDeliverableTarget>>(pkg.deliverablesJson, targetsType)
        }.getOrDefault(emptyList())
        val initial = targets.map { PackageDeliverableProgress(it.name, it.targetQty, 0) }
        val fresh = MonthlyPackageProgressEntity(
            packageId = pkg.id,
            clientId = pkg.clientId,
            billingYear = year,
            billingMonth = month,
            billId = billId,
            deliverablesProgressJson = gson.toJson(initial)
        )
        val id = structuredDao.savePackageProgress(fresh)
        return fresh.copy(id = id)
    }

    suspend fun savePackageProgress(progress: MonthlyPackageProgressEntity) {
        structuredDao.savePackageProgress(progress.copy(updatedAt = System.currentTimeMillis()))
    }

    // --- Document Preferences (per client + document type) ---
    suspend fun getDocumentOptions(clientId: Long, docType: String): DocumentOptions {
        val saved = structuredDao.getDocumentPreference(clientId, docType) ?: return DocumentOptions()
        return runCatching { gson.fromJson(saved.prefsJson, DocumentOptions::class.java) }.getOrDefault(DocumentOptions())
    }

    suspend fun saveDocumentOptions(clientId: Long, docType: String, opts: DocumentOptions) {
        val existing = structuredDao.getDocumentPreference(clientId, docType)
        structuredDao.saveDocumentPreference(
            DocumentPreferenceEntity(
                id = existing?.id ?: 0L,
                clientId = clientId,
                docType = docType,
                prefsJson = gson.toJson(opts),
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    // --- Custom Date-Range Statement (Read-Only, never creates duplicate charges) ---
    suspend fun getItemsForDateRange(
        clientId: Long,
        startMillis: Long,
        endMillis: Long,
        useCompletionDate: Boolean
    ): List<Pair<MonthlyBillEntity, BillItemEntity>> {
        val bills = billDao.getBillsForClient(clientId).filter { it.status != BillStatus.CANCELLED }
        val results = mutableListOf<Pair<MonthlyBillEntity, BillItemEntity>>()
        val cal = java.util.Calendar.getInstance()
        for (bill in bills) {
            val items = billDao.getBillItems(bill.id)
            for (item in items) {
                val match = if (useCompletionDate) {
                    val d = item.completionDateMillis
                    d != null && d in startMillis..endMillis
                } else {
                    cal.set(bill.billingYear, bill.billingMonth - 1, 15, 12, 0, 0)
                    val periodMid = cal.timeInMillis
                    periodMid in startMillis..endMillis
                }
                if (match) results.add(bill to item)
            }
        }
        return results.sortedBy { it.second.completionDateMillis ?: it.first.createdAt }
    }
}
