package com.codemastersk.workledger

import com.codemastersk.workledger.data.entity.BillItemEntity
import com.codemastersk.workledger.data.entity.BillStatus
import com.codemastersk.workledger.data.entity.BillingType
import com.codemastersk.workledger.data.entity.ExpenseItemEntity
import com.codemastersk.workledger.data.entity.ItemSection
import com.codemastersk.workledger.domain.BillingEngine
import org.junit.Assert.assertEquals
import org.junit.Test

class BillingEngineTest {

    @Test
    fun hourlyBillingCalculatesExactPaise() {
        // 25 hours * ₹60 = ₹1,500 (150000 paise)
        val amt = BillingEngine.calculateItemAmountPaise(BillingType.HOURLY, 25.0, 6000L)
        assertEquals(150000L, amt)

        // 2 hours 30 minutes * ₹60 = ₹150 (15000 paise)
        val decHours = BillingEngine.hoursMinutesToDecimal(2, 30)
        assertEquals(15000L, BillingEngine.calculateItemAmountPaise(BillingType.HOURLY, decHours, 6000L))
    }

    @Test
    fun questionTypingBillingCalculatesExactPaise() {
        // 800 questions * ₹1.50 = ₹1,200 (120000 paise)
        val amt = BillingEngine.calculateItemAmountPaise(BillingType.PER_QUESTION, 800.0, 150L)
        assertEquals(120000L, amt)
    }

    @Test
    fun monthlyPackageIsNeverChargedTwice() {
        // Even if quantity is accidentally entered as 2, monthly package charges only once
        val amtOnce = BillingEngine.calculateItemAmountPaise(BillingType.MONTHLY_PACKAGE, 1.0, 500000L)
        val amtGuard = BillingEngine.calculateItemAmountPaise(BillingType.MONTHLY_PACKAGE, 2.0, 500000L)
        val amtSkipped = BillingEngine.calculateItemAmountPaise(BillingType.MONTHLY_PACKAGE, 0.0, 500000L)
        assertEquals(500000L, amtOnce)
        assertEquals(500000L, amtGuard)
        assertEquals(0L, amtSkipped)
    }

    @Test
    fun nonReimbursableExpensesAreExcludedFromClientBill() {
        val items = listOf(
            BillItemEntity(billId = 1, section = ItemSection.SERVICE, itemName = "Website maintenance", billingType = BillingType.HOURLY, unitLabel = "hr", quantity = 25.0, ratePaise = 6000L),
            BillItemEntity(billId = 1, section = ItemSection.SERVICE, itemName = "Question typing", billingType = BillingType.PER_QUESTION, unitLabel = "question", quantity = 800.0, ratePaise = 150L),
            BillItemEntity(billId = 1, section = ItemSection.PROJECT, itemName = "New Quiz Module", billingType = BillingType.FIXED_AMOUNT, unitLabel = "project", quantity = 1.0, ratePaise = 300000L)
        )
        val expenses = listOf(
            ExpenseItemEntity(billId = 1, itemName = "Pen Drive 64GB", quantity = 1.0, unitPricePaise = 55000L, isReimbursable = true),
            ExpenseItemEntity(billId = 1, itemName = "Personal Coffee", quantity = 1.0, unitPricePaise = 20000L, isReimbursable = false)
        )

        val totals = BillingEngine.calculateBillTotals(items, expenses, discountPaise = 25000L)
        assertEquals(270000L, totals.serviceSubtotalPaise) // ₹1,500 + ₹1,200 = ₹2,700
        assertEquals(300000L, totals.projectSubtotalPaise) // ₹3,000
        assertEquals(55000L, totals.reimbursableExpenseSubtotalPaise) // ₹550
        assertEquals(20000L, totals.nonReimbursableExpenseSubtotalPaise) // ₹200 tracked separately
        // 2700 + 3000 + 550 - 250 = ₹6,000 (600000 paise); ₹200 non-reimbursable excluded!
        assertEquals(600000L, totals.currentMonthTotalPaise)
    }

    @Test
    fun partialAndFullPaymentStatusesCalculateCorrectly() {
        assertEquals(BillStatus.UNPAID, BillingEngine.computeFinalizedBillStatus(600000L, 0L))
        assertEquals(BillStatus.PARTIALLY_PAID, BillingEngine.computeFinalizedBillStatus(600000L, 250000L))
        assertEquals(350000L, BillingEngine.computeRemainingBalancePaise(600000L, 250000L))
        assertEquals(BillStatus.PAID, BillingEngine.computeFinalizedBillStatus(600000L, 600000L))
        assertEquals(0L, BillingEngine.computeRemainingBalancePaise(600000L, 600000L))
    }

    @Test
    fun copyPreviousMonthRetainsServicesResetsVariableQtyKeepsPackagesDropsProjects() {
        val prevItems = listOf(
            BillItemEntity(id = 1, billId = 10, section = ItemSection.SERVICE, itemName = "Website maintenance", billingType = BillingType.HOURLY, unitLabel = "hr", quantity = 25.0, ratePaise = 6000L, amountPaise = 150000L, sortOrder = 1),
            BillItemEntity(id = 2, billId = 10, section = ItemSection.SERVICE, itemName = "Monthly social media package", billingType = BillingType.MONTHLY_PACKAGE, unitLabel = "month", quantity = 1.0, ratePaise = 400000L, amountPaise = 400000L, sortOrder = 2),
            BillItemEntity(id = 3, billId = 10, section = ItemSection.PROJECT, itemName = "One-time Website Redesign", billingType = BillingType.FIXED_AMOUNT, unitLabel = "project", quantity = 1.0, ratePaise = 1000000L, amountPaise = 1000000L, sortOrder = 3)
        )

        val copied = BillingEngine.buildNextMonthDraftItems(prevItems, targetBillId = 11)
        assertEquals(2, copied.size) // Project dropped!
        // Hourly service: qty reset to 0, rate preserved
        assertEquals("Website maintenance", copied[0].itemName)
        assertEquals(0.0, copied[0].quantity, 0.0001)
        assertEquals(6000L, copied[0].ratePaise)
        assertEquals(0L, copied[0].amountPaise)
        // Monthly package: qty retained as 1, rate & amount preserved
        assertEquals("Monthly social media package", copied[1].itemName)
        assertEquals(1.0, copied[1].quantity, 0.0001)
        assertEquals(400000L, copied[1].amountPaise)
    }

    @Test
    fun indianCurrencyFormattingWorksProperly() {
        assertEquals("₹0", BillingEngine.formatCurrency(0L))
        assertEquals("₹1,500", BillingEngine.formatCurrency(150000L))
        assertEquals("₹1,25,450.50", BillingEngine.formatCurrency(12545050L))
        assertEquals("₹10,00,000", BillingEngine.formatCurrency(100000000L))
        assertEquals("SK-202612-001", BillingEngine.generateInvoiceNumber("SK", 2026, 12, 1))
    }
}
