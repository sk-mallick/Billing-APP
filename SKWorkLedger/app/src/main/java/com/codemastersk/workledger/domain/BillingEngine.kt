package com.codemastersk.workledger.domain

import com.codemastersk.workledger.data.entity.BillItemEntity
import com.codemastersk.workledger.data.entity.BillStatus
import com.codemastersk.workledger.data.entity.BillingType
import com.codemastersk.workledger.data.entity.ExpenseItemEntity
import com.codemastersk.workledger.data.entity.ItemSection
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Locale
import kotlin.math.abs

data class BillTotals(
    val serviceSubtotalPaise: Long,
    val projectSubtotalPaise: Long,
    val reimbursableExpenseSubtotalPaise: Long,
    val nonReimbursableExpenseSubtotalPaise: Long,
    val discountPaise: Long,
    val adjustmentPaise: Long,
    val taxPaise: Long,
    val currentMonthTotalPaise: Long
)

object BillingEngine {

    private val MONTH_NAMES = arrayOf(
        "January", "February", "March", "April", "May", "June",
        "July", "August", "September", "October", "November", "December"
    )

    private val MONTH_SHORT = arrayOf(
        "Jan", "Feb", "Mar", "Apr", "May", "Jun",
        "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"
    )

    fun monthName(month: Int): String = MONTH_NAMES.getOrElse(month - 1) { "Month $month" }
    fun monthShort(month: Int): String = MONTH_SHORT.getOrElse(month - 1) { "M$month" }
    fun periodLabel(month: Int, year: Int): String = "${monthName(month)} $year"

    sealed class CurrencyParseResult {
        object Empty : CurrencyParseResult()
        data class Valid(val paise: Long) : CurrencyParseResult()
        data class Invalid(val message: String) : CurrencyParseResult()
    }

    /**
     * Strict monetary parser for form validation:
     * - Allows commas, whitespace, and leading/trailing currency symbols on paste.
     * - Rejects negative amounts (unless allowNegative = true), non-numeric characters,
     *   multiple decimals, and >2 decimal places.
     * - Uses exact BigDecimal arithmetic (never Double).
     */
    fun parseStrictCurrencyPaise(input: String?, allowNegative: Boolean = false): CurrencyParseResult {
        if (input.isNullOrBlank()) return CurrencyParseResult.Empty
        val cleaned = input.replace(",", "").replace("₹", "").replace("Rs.", "", ignoreCase = true).trim()
        if (cleaned.isEmpty()) return CurrencyParseResult.Empty
        val regex = if (allowNegative) Regex("^-?(\\d+(\\.\\d{0,2})?|\\.\\d{1,2})$")
        else Regex("^(\\d+(\\.\\d{0,2})?|\\.\\d{1,2})$")
        if (!regex.matches(cleaned) || cleaned == "." || cleaned == "-.") {
            return CurrencyParseResult.Invalid("Enter a valid amount (max 2 decimals)")
        }
        return try {
            val bd = BigDecimal(cleaned)
            if (!allowNegative && bd < BigDecimal.ZERO) {
                return CurrencyParseResult.Invalid("Amount cannot be negative")
            }
            val paise = bd.multiply(BigDecimal(100)).setScale(0, RoundingMode.HALF_UP).longValueExact()
            CurrencyParseResult.Valid(paise)
        } catch (_: Exception) {
            CurrencyParseResult.Invalid("Enter a valid amount")
        }
    }

    /**
     * Converts a decimal rupees string or Double to exact integer paise (HALF_UP).
     * Safe for live preview during intermediate typing states (e.g. "", ".").
     */
    fun rupeesToPaise(rupeesStr: String?): Long {
        if (rupeesStr.isNullOrBlank()) return 0L
        val cleaned = rupeesStr.replace(",", "").replace("₹", "").trim()
        if (cleaned.isEmpty() || cleaned == "." || cleaned == "-" || cleaned == "-.") return 0L
        return try {
            BigDecimal(cleaned)
                .multiply(BigDecimal(100))
                .setScale(0, RoundingMode.HALF_UP)
                .longValueExact()
        } catch (_: Exception) {
            0L
        }
    }

    fun rupeesToPaise(rupees: Double): Long {
        if (!rupees.isFinite()) return 0L
        return BigDecimal.valueOf(rupees)
            .multiply(BigDecimal(100))
            .setScale(0, RoundingMode.HALF_UP)
            .longValueExact()
    }

    fun paiseToRupeesString(paise: Long): String {
        val bd = BigDecimal.valueOf(paise, 2)
        return if (paise % 100L == 0L) bd.setScale(0, RoundingMode.UNNECESSARY).toPlainString()
        else bd.setScale(2, RoundingMode.HALF_UP).toPlainString()
    }

    /**
     * Formats integer paise in Indian numbering system, e.g. ₹1,25,450 or ₹1,500.50
     */
    fun formatCurrency(paise: Long, symbol: String = "₹", alwaysShowPaise: Boolean = false): String {
        val isNeg = paise < 0L
        val absPaise = abs(paise)
        val rupees = absPaise / 100L
        val remPaise = absPaise % 100L

        val formattedInt = formatIndianInteger(rupees)
        val decimalPart = when {
            alwaysShowPaise || remPaise != 0L -> String.format(Locale.US, ".%02d", remPaise)
            else -> ""
        }
        return "${if (isNeg) "-" else ""}$symbol$formattedInt$decimalPart"
    }

    fun formatIndianInteger(value: Long): String {
        val s = value.toString()
        if (s.length <= 3) return s
        val lastThree = s.substring(s.length - 3)
        val rest = s.substring(0, s.length - 3)
        val sb = StringBuilder()
        var i = rest.length
        while (i > 0) {
            val start = maxOf(0, i - 2)
            if (sb.isNotEmpty()) sb.insert(0, ',')
            sb.insert(0, rest.substring(start, i))
            i = start
        }
        return "$sb,$lastThree"
    }

    fun hoursMinutesToDecimal(hours: Int, minutes: Int): Double {
        val h = maxOf(0, hours)
        val m = maxOf(0, minutes)
        return BigDecimal(h)
            .add(BigDecimal(m).divide(BigDecimal(60), 6, RoundingMode.HALF_UP))
            .toDouble()
    }

    /**
     * Converts a decimal-hours quantity to exact integer minutes (HALF_UP).
     */
    fun decimalHoursToMinutes(hoursDecimal: Double): Int {
        if (!hoursDecimal.isFinite() || hoursDecimal <= 0.0) return 0
        return BigDecimal.valueOf(hoursDecimal)
            .multiply(BigDecimal(60))
            .setScale(0, RoundingMode.HALF_UP)
            .intValueExact()
    }

    /**
     * Human-readable duration formatter used consistently across UI and PDFs:
     * 60 min -> "1 hr", 90 min -> "1 hr 30 min", 25 min -> "25 min", 1825 min -> "30 hr 25 min".
     */
    fun formatMinutesDuration(totalMinutes: Int): String {
        val safe = maxOf(0, totalMinutes)
        if (safe == 0) return "0 min"
        val h = safe / 60
        val m = safe % 60
        return when {
            h > 0 && m > 0 -> "$h hr $m min"
            h > 0 -> "$h hr"
            else -> "$m min"
        }
    }

    fun formatDurationHours(hoursDecimal: Double): String =
        formatMinutesDuration(decimalHoursToMinutes(hoursDecimal))

    /**
     * Exact integer-minute hourly calculation using BigDecimal (ZERO floating-point drift):
     * 1,825 min (30 hr 25 min) × ₹60/hr (6000 paise) = 182,500 paise (₹1,825).
     */
    fun calculateHourlyAmountPaise(totalMinutes: Int, hourlyRatePaise: Long): Long {
        if (totalMinutes <= 0 || hourlyRatePaise <= 0L) return 0L
        return BigDecimal(totalMinutes)
            .multiply(BigDecimal.valueOf(hourlyRatePaise))
            .divide(BigDecimal(60), 0, RoundingMode.HALF_UP)
            .longValueExact()
    }

    fun formatQuantity(qty: Double): String {
        if (!qty.isFinite()) return "0"
        val bd = BigDecimal.valueOf(qty).stripTrailingZeros()
        return bd.toPlainString()
    }

    /**
     * Calculates line-item total in exact paise using BigDecimal arithmetic.
     * - Fixed / Monthly Package: ratePaise (if qty <= 0, treated as 1 for fixed project; for monthly package qty is clamped to 1 so packages are never charged twice)
     * - Hourly: converts to exact integer minutes first so 30 hr 25 min × ₹60/hr = ₹1,825 exactly.
     * - Per Question / Per Page / Per Video / Per Design / Per Item / Custom Unit: qty * ratePaise
     */
    fun calculateItemAmountPaise(
        billingType: String,
        quantity: Double,
        ratePaise: Long
    ): Long {
        if (ratePaise <= 0L) return 0L
        return when (billingType) {
            BillingType.FIXED_AMOUNT -> ratePaise
            BillingType.MONTHLY_PACKAGE -> {
                // Prevent monthly package double-charging: 0 means skipped, >0 means 1 month package
                if (quantity <= 0.0) 0L else ratePaise
            }
            BillingType.HOURLY -> {
                val mins = decimalHoursToMinutes(quantity)
                calculateHourlyAmountPaise(mins, ratePaise)
            }
            else -> {
                if (!quantity.isFinite() || quantity <= 0.0) return 0L
                BigDecimal.valueOf(quantity)
                    .multiply(BigDecimal.valueOf(ratePaise))
                    .setScale(0, RoundingMode.HALF_UP)
                    .longValueExact()
            }
        }
    }

    fun calculateExpenseAmountPaise(quantity: Double, unitPricePaise: Long): Long {
        if (!quantity.isFinite() || quantity <= 0.0 || unitPricePaise <= 0L) return 0L
        return BigDecimal.valueOf(quantity)
            .multiply(BigDecimal.valueOf(unitPricePaise))
            .setScale(0, RoundingMode.HALF_UP)
            .longValueExact()
    }

    /**
     * Computes full monthly bill totals.
     * Current month total = Service charges + Additional project charges + Reimbursable expenses
     *                       - Discount + Adjustment + Tax (clamped >= 0).
     * Non-reimbursable expenses are tracked separately and excluded from client payable total.
     */
    fun calculateBillTotals(
        items: List<BillItemEntity>,
        expenses: List<ExpenseItemEntity>,
        discountPaise: Long = 0L,
        adjustmentPaise: Long = 0L,
        taxPaise: Long = 0L
    ): BillTotals {
        var serviceSub = 0L
        var projectSub = 0L
        for (item in items) {
            // Exclude unconfirmed draft entries from confirmed bill totals
            if (isUnconfirmedDraftItem(item)) continue
            val amt = calculateItemAmountPaise(item.billingType, item.quantity, item.ratePaise)
            if (item.section == ItemSection.PROJECT) projectSub += amt else serviceSub += amt
        }

        var reimbSub = 0L
        var nonReimbSub = 0L
        for (exp in expenses) {
            val amt = calculateExpenseAmountPaise(exp.quantity, exp.unitPricePaise)
            if (exp.isReimbursable) reimbSub += amt else nonReimbSub += amt
        }

        val safeDiscount = maxOf(0L, discountPaise)
        val safeTax = maxOf(0L, taxPaise)
        val rawTotal = serviceSub + projectSub + reimbSub - safeDiscount + adjustmentPaise + safeTax
        val finalTotal = maxOf(0L, rawTotal)

        return BillTotals(
            serviceSubtotalPaise = serviceSub,
            projectSubtotalPaise = projectSub,
            reimbursableExpenseSubtotalPaise = reimbSub,
            nonReimbursableExpenseSubtotalPaise = nonReimbSub,
            discountPaise = safeDiscount,
            adjustmentPaise = adjustmentPaise,
            taxPaise = safeTax,
            currentMonthTotalPaise = finalTotal
        )
    }

    /**
     * Remaining balance for a single bill = max(0, billTotal - allocatedPayments).
     */
    fun computeRemainingBalancePaise(billTotalPaise: Long, allocatedPaymentsPaise: Long): Long {
        return maxOf(0L, billTotalPaise - maxOf(0L, allocatedPaymentsPaise))
    }

    /**
     * Derives bill payment status from total and allocated payments (when not DRAFT or CANCELLED).
     */
    fun computeFinalizedBillStatus(billTotalPaise: Long, allocatedPaymentsPaise: Long): String {
        val paid = maxOf(0L, allocatedPaymentsPaise)
        return when {
            billTotalPaise <= 0L -> BillStatus.PAID
            paid >= billTotalPaise -> BillStatus.PAID
            paid > 0L -> BillStatus.PARTIALLY_PAID
            else -> BillStatus.UNPAID
        }
    }

    /**
     * Returns true when a BillItemEntity represents an unconfirmed in-progress draft
     * (excluded from confirmed totals, invoices, PDFs, and payment allocations).
     */
    fun isUnconfirmedDraftItem(item: BillItemEntity): Boolean {
        return item.structuredDataJson.contains("\"isDraft\":true")
    }

    /**
     * Copy Previous Month Structure rule (explicit user action ONLY):
     * - NEVER copies previous transactional topic/paper/fixed entries (Antonyms, Synonyms, Vocabulary,
     *   BioPoint papers, fixed project charges, expenses, or portal installations).
     * - Copies ONLY reusable standard/recurring service structure with transactional quantities reset to 0
     *   (retaining MONTHLY_PACKAGE rate with qty = 1.0, clearing any previous deliverable counts).
     */
    fun buildNextMonthDraftItems(
        previousItems: List<BillItemEntity>,
        targetBillId: Long
    ): List<BillItemEntity> {
        return previousItems
            .filter { prev ->
                prev.section == ItemSection.SERVICE &&
                    !isUnconfirmedDraftItem(prev) &&
                    prev.templateType != com.codemastersk.workledger.data.entity.BillingTemplate.LEVEL_BASED &&
                    prev.templateType != com.codemastersk.workledger.data.entity.BillingTemplate.TOPIC_BASED &&
                    prev.templateType != com.codemastersk.workledger.data.entity.BillingTemplate.MULTI_COMPONENT &&
                    prev.billingType != BillingType.FIXED_AMOUNT
            }
            .sortedBy { it.sortOrder }
            .mapIndexed { idx, prev ->
                val isPackage = prev.billingType == BillingType.MONTHLY_PACKAGE
                val nextQty = if (isPackage) 1.0 else 0.0
                val nextAmt = calculateItemAmountPaise(prev.billingType, nextQty, prev.ratePaise)
                BillItemEntity(
                    id = 0,
                    billId = targetBillId,
                    section = ItemSection.SERVICE,
                    sourceServiceId = prev.sourceServiceId,
                    itemName = prev.itemName,
                    description = if (isPackage) "" else prev.description,
                    billingType = prev.billingType,
                    unitLabel = prev.unitLabel,
                    quantity = nextQty,
                    ratePaise = prev.ratePaise,
                    agreedBudgetPaise = null,
                    amountPaise = nextAmt,
                    notes = "",
                    sortOrder = idx + 1,
                    templateType = if (isPackage) prev.templateType else com.codemastersk.workledger.data.entity.BillingTemplate.STANDARD,
                    structuredDataJson = ""
                )
            }
    }

    fun generateInvoiceNumber(prefix: String, year: Int, month: Int, sequence: Int): String {
        val cleanPrefix = prefix.trim().ifEmpty { "SK" }.uppercase(Locale.US)
        return String.format(Locale.US, "%s-%04d%02d-%03d", cleanPrefix, year, month, sequence)
    }
}
