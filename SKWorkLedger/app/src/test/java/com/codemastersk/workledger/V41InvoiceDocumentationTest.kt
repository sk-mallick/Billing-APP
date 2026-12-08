package com.codemastersk.workledger

import com.codemastersk.workledger.data.entity.*
import com.codemastersk.workledger.data.model.BillWithDetails
import com.codemastersk.workledger.data.model.BioPointPaperStructuredData
import com.codemastersk.workledger.domain.BillingEngine
import com.codemastersk.workledger.domain.InvoiceDisplayHelper
import com.codemastersk.workledger.domain.StructuredBillingEngine
import com.google.gson.Gson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

/**
 * Version 4.1.0 Regression Tests for BioPoint ₹5,635 Invoice, Smart Service Titles,
 * Multi-Component Reconciliation, and Allocated Cross-Month Payment History.
 */
class V41InvoiceDocumentationTest {

    private val gson = Gson()

    @Test
    fun bioPointNovember2026FixtureReconcilesExactlyTo5635AndZeroBalance() {
        val (bpData, bpRes) = StructuredBillingEngine.evaluateBioPointPaper(
            BioPointPaperStructuredData(
                institute = "Mixed",
                className = "All",
                pages = 23,
                pageRatePaise = 2000L,
                images = 15,
                imageRatePaise = 500L
            )
        )
        assertEquals(46000L, bpRes.pageChargePaise)  // 23 × ₹20 = ₹460
        assertEquals(7500L, bpRes.imageChargePaise)  // 15 × ₹5 = ₹75
        assertEquals(53500L, bpRes.totalAmountPaise) // ₹535

        val typingItem = BillItemEntity(
            billId = 1L,
            section = ItemSection.SERVICE,
            itemName = "Mixed · All", // Legacy internal label stored in existing DB
            billingType = BillingType.FIXED_AMOUNT,
            unitLabel = "paper",
            quantity = 1.0,
            ratePaise = 53500L,
            amountPaise = 53500L,
            templateType = BillingTemplate.MULTI_COMPONENT,
            structuredDataJson = gson.toJson(bpData)
        )

        // Smart display helper replaces "Mixed · All" with "Question Paper Typing" without mutating DB
        assertEquals("Question Paper Typing", InvoiceDisplayHelper.resolveServiceTitle(typingItem, gson))
        assertEquals("Multiple institutes & classes", InvoiceDisplayHelper.resolveBioPointContextLabel(bpData))
        assertTrue(InvoiceDisplayHelper.isAggregatedBioPointRecord(bpData))

        val components = InvoiceDisplayHelper.resolveBioPointComponents(bpData, "₹")
        assertEquals(2, components.size)
        assertEquals(53500L, components.sumOf { it.amountPaise })

        val items = listOf(
            BillItemEntity(billId = 1L, section = ItemSection.SERVICE, itemName = "Website Maintenance", billingType = BillingType.MONTHLY_PACKAGE, unitLabel = "month", quantity = 1.0, ratePaise = 250000L, amountPaise = 250000L),
            BillItemEntity(billId = 1L, section = ItemSection.PROJECT, itemName = "Initial Development", billingType = BillingType.FIXED_AMOUNT, unitLabel = "project", quantity = 1.0, ratePaise = 200000L, amountPaise = 200000L),
            typingItem
        )
        val expenses = listOf(
            ExpenseItemEntity(billId = 1L, itemName = "Pendrive 32 GB", quantity = 1.0, unitPricePaise = 60000L, totalPaise = 60000L, isReimbursable = true)
        )

        val totals = BillingEngine.calculateBillTotals(items, expenses)
        assertEquals(503500L, totals.serviceSubtotalPaise + totals.projectSubtotalPaise) // ₹5,035
        assertEquals(60000L, totals.reimbursableExpenseSubtotalPaise)                  // ₹600
        assertEquals(563500L, totals.currentMonthTotalPaise)                           // ₹5,635

        // Cross-month payments: 22 Nov 2026 (₹4,000) + 08 Dec 2026 (₹1,635) + a reversed payment (must be ignored!)
        val nov22 = Calendar.getInstance().apply { set(2026, Calendar.NOVEMBER, 22, 12, 0, 0) }.timeInMillis
        val dec08 = Calendar.getInstance().apply { set(2026, Calendar.DECEMBER, 8, 12, 0, 0) }.timeInMillis

        val p1 = PaymentEntity(id = 10L, clientId = 1L, paymentDateMillis = nov22, amountPaise = 400000L, method = PaymentMethod.UPI)
        val p2 = PaymentEntity(id = 11L, clientId = 1L, paymentDateMillis = dec08, amountPaise = 200000L, method = PaymentMethod.UPI) // Split payment! Only ₹1,635 allocated here!
        val pRev = PaymentEntity(id = 12L, clientId = 1L, paymentDateMillis = dec08, amountPaise = 50000L, method = PaymentMethod.CASH, isReversed = true)

        val allocs = listOf(
            PaymentAllocationEntity(id = 1L, paymentId = 10L, billId = 1L, allocatedPaise = 400000L),
            PaymentAllocationEntity(id = 2L, paymentId = 11L, billId = 1L, allocatedPaise = 163500L),
            PaymentAllocationEntity(id = 3L, paymentId = 12L, billId = 1L, allocatedPaise = 50000L)
        )

        val details = BillWithDetails(
            bill = MonthlyBillEntity(
                id = 1L, clientId = 1L, billingYear = 2026, billingMonth = 11,
                invoiceNumber = "SK-202611-001", status = BillStatus.PAID,
                serviceSubtotalPaise = totals.serviceSubtotalPaise,
                projectSubtotalPaise = totals.projectSubtotalPaise,
                reimbursableExpenseSubtotalPaise = totals.reimbursableExpenseSubtotalPaise,
                totalAmountPaise = totals.currentMonthTotalPaise
            ),
            client = ClientEntity(id = 1L, name = "BioPoint"),
            items = items,
            expenses = expenses,
            allocations = allocs,
            allocatedPaymentsPaise = 563500L,
            remainingBalancePaise = 0L,
            previousOutstandingPaise = 0L,
            allocatedPayments = listOf(p2, pRev, p1) // Intentionally unsorted to verify chronological sorting
        )

        val entries = details.allocatedPaymentEntries
        assertEquals(2, entries.size) // Reversed payment excluded!
        assertEquals(10L, entries[0].payment.id)
        assertEquals(400000L, entries[0].allocatedPaise) // ₹4,000
        assertEquals(11L, entries[1].payment.id)
        assertEquals(163500L, entries[1].allocatedPaise) // ₹1,635 allocated (NOT full ₹2,000!)
        assertEquals(563500L, entries.sumOf { it.allocatedPaise })
        assertEquals(BillStatus.PAID, BillingEngine.computeFinalizedBillStatus(totals.currentMonthTotalPaise, entries.sumOf { it.allocatedPaise }))
    }
}
