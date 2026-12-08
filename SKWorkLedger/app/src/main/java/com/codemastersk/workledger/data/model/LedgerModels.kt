package com.codemastersk.workledger.data.model

import com.codemastersk.workledger.data.entity.*

data class AllocatedPaymentEntry(
    val payment: PaymentEntity,
    val allocatedPaise: Long
)

data class BillWithDetails(
    val bill: MonthlyBillEntity,
    val client: ClientEntity,
    val items: List<BillItemEntity>,
    val expenses: List<ExpenseItemEntity>,
    val allocations: List<PaymentAllocationEntity>,
    val allocatedPaymentsPaise: Long,
    val remainingBalancePaise: Long,
    val previousOutstandingPaise: Long,
    val allocatedPayments: List<PaymentEntity> = emptyList()
) {
    val totalPayableWithPreviousPaise: Long
        get() = bill.totalAmountPaise + previousOutstandingPaise

    /**
     * Chronological list of non-reversed payments allocated to this specific invoice,
     * paired with the exact amount allocated to THIS invoice (never over-counting split payments).
     */
    val allocatedPaymentEntries: List<AllocatedPaymentEntry>
        get() {
            val byPaymentId = allocatedPayments.filter { !it.isReversed }.associateBy { it.id }
            return allocations
                .groupBy { it.paymentId }
                .mapNotNull { (pid, allocList) ->
                    val pay = byPaymentId[pid] ?: return@mapNotNull null
                    val sum = allocList.sumOf { it.allocatedPaise }
                    if (sum > 0L) AllocatedPaymentEntry(pay, sum) else null
                }
                .sortedWith(compareBy<AllocatedPaymentEntry> { it.payment.paymentDateMillis }.thenBy { it.payment.id })
        }
}

data class ClientMonthOverview(
    val client: ClientEntity,
    val billId: Long?,
    val invoiceNumber: String?,
    val billAmountPaise: Long,
    val receivedPaise: Long,
    val outstandingPaise: Long,
    val previousOutstandingPaise: Long,
    val status: String
)

data class DashboardSummary(
    val month: Int,
    val year: Int,
    val totalMonthlyBillingPaise: Long,
    val totalServiceIncomePaise: Long,
    val totalProjectIncomePaise: Long,
    val totalReimbursableExpensesPaise: Long,
    val totalPaymentsReceivedPaise: Long, // Allocated against selected month's issued bills
    val cashReceivedInMonthPaise: Long = 0L, // Actual cash received during selected calendar month
    val currentMonthDuePaise: Long = 0L, // Unpaid balance of selected month's issued bills
    val previousDuesPaise: Long = 0L, // Unpaid balances from earlier billing periods
    val totalOutstandingBalancePaise: Long, // Combined unpaid balance (currentMonthDue + previousDues)
    val clientOverviews: List<ClientMonthOverview>
)

data class PaymentWithDetails(
    val payment: PaymentEntity,
    val clientName: String,
    val allocatedBillNumbers: List<String>,
    val allocatedPaise: Long
)

data class MonthSummaryRow(
    val month: Int,
    val year: Int,
    val billCount: Int,
    val serviceIncomePaise: Long,
    val projectIncomePaise: Long,
    val reimbursableExpensePaise: Long,
    val totalBilledPaise: Long,
    val paymentsReceivedPaise: Long,
    val outstandingPaise: Long
)

data class ClientYearRow(
    val clientId: Long,
    val clientName: String,
    val billCount: Int,
    val serviceIncomePaise: Long,
    val reimbursableExpensePaise: Long,
    val totalBilledPaise: Long,
    val paymentsReceivedPaise: Long,
    val outstandingPaise: Long
)

data class AnnualSummary(
    val year: Int,
    val totalBilledPaise: Long,
    val totalServiceIncomePaise: Long,
    val totalProjectIncomePaise: Long,
    val totalReimbursableExpensesPaise: Long,
    val totalPaymentsReceivedPaise: Long,
    val totalOutstandingPaise: Long,
    val months: List<MonthSummaryRow>,
    val clients: List<ClientYearRow>
)
