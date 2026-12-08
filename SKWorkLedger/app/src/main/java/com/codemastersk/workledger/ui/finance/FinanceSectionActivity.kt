package com.codemastersk.workledger.ui.finance

import android.app.Activity
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import com.codemastersk.workledger.R
import com.codemastersk.workledger.WorkLedgerApp
import com.codemastersk.workledger.data.FinanceMonthData
import com.codemastersk.workledger.data.entity.*
import com.codemastersk.workledger.domain.BillingEngine
import com.codemastersk.workledger.domain.FinanceEngine
import com.codemastersk.workledger.domain.MonthlyTargetStatus
import com.codemastersk.workledger.domain.YearlyFinanceSummary
import com.codemastersk.workledger.ui.ContextMenuAction
import com.codemastersk.workledger.ui.UiHelpers
import com.codemastersk.workledger.ui.components.FinanceYearlyBarChartView
import com.codemastersk.workledger.ui.components.SavingsDistributionBarView
import com.codemastersk.workledger.ui.components.SavingsPalette
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Calendar

/**
 * Simplified internal Finance sections:
 *   EXPENSES | SAVINGS | HISTORY | SETTINGS
 */
class FinanceSectionActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_SECTION = "section"
        const val EXTRA_YEAR = "year"
        const val EXTRA_MONTH = "month"

        const val SECTION_EXPENSES = "EXPENSES"
        const val SECTION_SAVINGS = "SAVINGS"
        const val SECTION_HISTORY = "HISTORY"
        const val SECTION_SETTINGS = "SETTINGS"
    }

    private var section: String = SECTION_EXPENSES
    private var selectedYear = Calendar.getInstance().get(Calendar.YEAR)
    private var selectedMonth = Calendar.getInstance().get(Calendar.MONTH) + 1
    private var currencySymbol = "₹"

    private var expenseScopeFilter = "ALL"
    private var expenseCategoryFilterId: Long? = null

    private lateinit var tvTitle: TextView
    private lateinit var periodChipBox: LinearLayout
    private lateinit var tvPeriodLabel: TextView
    private lateinit var btnFilter: ImageView
    private lateinit var bodyCol: LinearLayout
    private var cachedMonthData: FinanceMonthData? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        section = intent.getStringExtra(EXTRA_SECTION) ?: SECTION_EXPENSES
        selectedYear = intent.getIntExtra(EXTRA_YEAR, selectedYear)
        selectedMonth = intent.getIntExtra(EXTRA_MONTH, selectedMonth)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(ContextCompat.getColor(this@FinanceSectionActivity, R.color.bg_app))
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val sb = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(sb.left, sb.top, sb.right, sb.bottom)
            insets
        }

        // Standardised Top Bar (Back arrow | Title | Standardised Dropdown Chip | Optional Filter)
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(8), dp(12), dp(8))
        }
        topBar.addView(ImageView(this).apply {
            setImageResource(R.drawable.ic_back)
            imageTintList = ContextCompat.getColorStateList(this@FinanceSectionActivity, R.color.text_primary)
            contentDescription = "Back"
            setPadding(dp(10), dp(10), dp(10), dp(10))
            layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
            setOnClickListener { finish() }
        })
        tvTitle = TextView(this).apply {
            text = titleForSection(section)
            textSize = 18.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(this@FinanceSectionActivity, R.color.text_primary))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(4) }
        }
        topBar.addView(tvTitle)

        val initPeriodStr = if (section == SECTION_HISTORY) "$selectedYear" else "${BillingEngine.monthShort(selectedMonth)} $selectedYear"
        val (chipBox, chipTv) = FinanceSheets.createCompactDropdownChip(this, initPeriodStr) {
            UiHelpers.showMonthYearPickerSheet(this, selectedMonth, selectedYear, if (section == SECTION_HISTORY) "Select Year" else "Select Month") { m, y ->
                selectedMonth = m
                selectedYear = y
                tvPeriodLabel.text = if (section == SECTION_HISTORY) "$y" else "${BillingEngine.monthShort(m)} $y"
                refresh()
            }
        }
        periodChipBox = chipBox
        tvPeriodLabel = chipTv
        periodChipBox.visibility = if (section == SECTION_SETTINGS || section == SECTION_SAVINGS) View.GONE else View.VISIBLE
        topBar.addView(periodChipBox)

        btnFilter = ImageView(this).apply {
            setImageResource(R.drawable.ic_filter)
            imageTintList = ContextCompat.getColorStateList(this@FinanceSectionActivity, R.color.text_secondary)
            contentDescription = "Filter expenses"
            setPadding(dp(10), dp(10), dp(6), dp(10))
            layoutParams = LinearLayout.LayoutParams(dp(42), dp(42))
            visibility = View.GONE
            setOnClickListener { cachedMonthData?.let { showExpenseFilterSheet(it) } }
        }
        topBar.addView(btnFilter)
        root.addView(topBar)

        root.addView(View(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1))
            setBackgroundColor(ContextCompat.getColor(this@FinanceSectionActivity, R.color.divider_subtle))
        })

        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
            isFillViewport = true
        }
        bodyCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(24))
        }
        scroll.addView(bodyCol)
        root.addView(scroll)
        setContentView(root)

        refresh()
    }

    private fun titleForSection(sec: String): String = when (sec) {
        SECTION_EXPENSES -> "Expenses"
        SECTION_SAVINGS -> "Savings"
        SECTION_HISTORY -> "Monthly History"
        SECTION_SETTINGS -> "Finance Settings"
        else -> "Finance"
    }

    private fun refresh() {
        val app = application as WorkLedgerApp
        lifecycleScope.launch {
            val settings = app.repository.getSettings()
            currencySymbol = settings.currencySymbol.ifBlank { "₹" }
            when (section) {
                SECTION_EXPENSES -> {
                    val data = app.financeRepository.getMonthData(selectedYear, selectedMonth)
                    cachedMonthData = data
                    withContext(Dispatchers.Main) { renderExpenses(data) }
                }
                SECTION_SAVINGS -> {
                    val data = app.financeRepository.getMonthData(selectedYear, selectedMonth)
                    val allSavTxs = app.database.financeDao().getAllTransactions().filter {
                        it.transactionType == FinanceTxType.SAVINGS_CONTRIBUTION ||
                            it.transactionType == FinanceTxType.SAVINGS_WITHDRAWAL ||
                            it.transactionType == FinanceTxType.SAVINGS_INTEREST
                    }
                    withContext(Dispatchers.Main) { renderSavings(data, allSavTxs) }
                }
                SECTION_HISTORY -> {
                    val yearly = app.financeRepository.getYearlySummary(selectedYear)
                    withContext(Dispatchers.Main) { renderHistory(yearly) }
                }
                SECTION_SETTINGS -> {
                    val otherIncomeCount = app.financeRepository.getMonthData(selectedYear, selectedMonth)
                        .transactions.count { it.transactionType == FinanceTxType.OTHER_INCOME }
                    withContext(Dispatchers.Main) { renderSettings(settings, otherIncomeCount) }
                }
            }
        }
    }

    // ==================== 1. EXPENSES ====================
    private fun renderExpenses(data: FinanceMonthData) {
        val repo = (application as WorkLedgerApp).financeRepository
        val sym = currencySymbol
        bodyCol.removeAllViews()

        val allExpTxs = data.transactions.filter { tx ->
            tx.transactionType == FinanceTxType.PERSONAL_EXPENSE ||
                tx.transactionType == FinanceTxType.BUSINESS_EXPENSE ||
                tx.transactionType == FinanceTxType.CLIENT_PURCHASE ||
                tx.transactionType == FinanceTxType.EXPENSE_REFUND
        }
        val hasFilter = expenseScopeFilter != "ALL" || expenseCategoryFilterId != null
        btnFilter.visibility = if (allExpTxs.isNotEmpty() || hasFilter) View.VISIBLE else View.GONE
        btnFilter.imageTintList = ContextCompat.getColorStateList(this, if (hasFilter) R.color.accent_link else R.color.text_secondary)

        bodyCol.addView(MaterialButton(this).apply {
            text = "Add Expense"
            icon = ContextCompat.getDrawable(this@FinanceSectionActivity, R.drawable.ic_add)
            iconSize = dp(16); iconPadding = dp(6)
            iconTint = ContextCompat.getColorStateList(this@FinanceSectionActivity, R.color.accent_on_primary)
            isAllCaps = false; textSize = 13.5f
            setTextColor(ContextCompat.getColor(this@FinanceSectionActivity, R.color.accent_on_primary))
            setBackgroundColor(ContextCompat.getColor(this@FinanceSectionActivity, R.color.accent_primary))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)).apply { bottomMargin = dp(10) }
            setOnClickListener {
                FinanceSheets.showUnifiedExpenseSheet(this@FinanceSectionActivity, lifecycleScope, repo, sym, selectedYear, selectedMonth) { refresh() }
            }
        })

        val filtered = allExpTxs.filter { tx ->
            val scopeOk = when (expenseScopeFilter) {
                "PERSONAL" -> tx.transactionType == FinanceTxType.PERSONAL_EXPENSE
                "BUSINESS" -> tx.transactionType == FinanceTxType.BUSINESS_EXPENSE || tx.transactionType == FinanceTxType.CLIENT_PURCHASE
                else -> true
            }
            val catOk = expenseCategoryFilterId == null || tx.categoryId == expenseCategoryFilterId
            scopeOk && catOk
        }

        if (hasFilter) {
            val activeLabel = buildString {
                if (expenseScopeFilter != "ALL") append(if (expenseScopeFilter == "PERSONAL") "Personal" else "Business")
                expenseCategoryFilterId?.let { cid ->
                    if (isNotEmpty()) append(" · ")
                    append(data.categoriesById[cid]?.name ?: "Category")
                }
            }
            val bar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, 0, 0, dp(8)) }
            bar.addView(TextView(this).apply {
                text = "Filtered: $activeLabel"; textSize = 12.5f
                setTextColor(ContextCompat.getColor(this@FinanceSectionActivity, R.color.accent_link))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            bar.addView(TextView(this).apply {
                text = "Clear"; textSize = 12.5f; setTypeface(null, Typeface.BOLD)
                setTextColor(ContextCompat.getColor(this@FinanceSectionActivity, R.color.text_secondary))
                setOnClickListener { expenseScopeFilter = "ALL"; expenseCategoryFilterId = null; renderExpenses(data) }
            })
            bodyCol.addView(bar)
        }

        if (filtered.isEmpty()) {
            addEmptyText(if (hasFilter) "No expenses match this filter." else "No expenses recorded for ${BillingEngine.monthShort(selectedMonth)} $selectedYear.")
            return
        }

        val totalShown = filtered.sumOf { if (it.transactionType == FinanceTxType.EXPENSE_REFUND) -it.amountPaise else it.amountPaise }
        bodyCol.addView(TextView(this).apply {
            text = "Total ${FinanceEngine.formatSignedCurrency(totalShown, sym)}"
            textSize = 13f; setTypeface(null, Typeface.BOLD); fontFeatureSettings = "tnum"
            setTextColor(ContextCompat.getColor(this@FinanceSectionActivity, R.color.text_secondary))
            setPadding(0, 0, 0, dp(8))
        })

        val (card, col) = makeCard()
        filtered.forEachIndexed { idx, tx ->
            if (idx > 0) addDivider(col)
            val cat = tx.categoryId?.let { data.categoriesById[it] }
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(56); setPadding(dp(14), dp(10), dp(14), dp(10))
            }
            row.addView(ImageView(this).apply {
                setImageResource(FinanceIconMapper.iconForKey(cat?.iconKey ?: "other"))
                imageTintList = ContextCompat.getColorStateList(this@FinanceSectionActivity, R.color.text_secondary)
                layoutParams = LinearLayout.LayoutParams(dp(18), dp(18)).apply { marginEnd = dp(12) }
            })
            val mid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f) }
            mid.addView(TextView(this).apply {
                text = tx.title.ifBlank { cat?.name ?: FinanceTxType.displayLabel(tx.transactionType) }
                textSize = 14f; setTypeface(null, Typeface.BOLD)
                setTextColor(ContextCompat.getColor(this@FinanceSectionActivity, R.color.text_primary))
            })
            val dateStr = if (tx.sourceType == FinanceSourceType.MONTHLY_CONSOLIDATED || tx.sourceType == FinanceSourceType.MONTHLY_ADJUSTMENT) {
                "${BillingEngine.monthShort(tx.reportingMonth)} ${tx.reportingYear}"
            } else UiHelpers.formatDate(tx.transactionDateMillis)
            val meta = listOfNotNull(
                dateStr,
                if (tx.transactionType == FinanceTxType.BUSINESS_EXPENSE) "Business"
                else if (tx.transactionType == FinanceTxType.CLIENT_PURCHASE) "Client"
                else null
            ).joinToString(" · ")
            mid.addView(TextView(this).apply {
                text = meta; textSize = 11.5f
                setTextColor(ContextCompat.getColor(this@FinanceSectionActivity, R.color.text_muted))
            })
            row.addView(mid)
            val isRefund = tx.transactionType == FinanceTxType.EXPENSE_REFUND
            val amtStr = if (isRefund || tx.amountPaise < 0L) "+${BillingEngine.formatCurrency(kotlin.math.abs(tx.amountPaise), sym)}"
            else BillingEngine.formatCurrency(tx.amountPaise, sym)
            row.addView(TextView(this).apply {
                text = amtStr; textSize = 14f; setTypeface(null, Typeface.BOLD); fontFeatureSettings = "tnum"
                setTextColor(ContextCompat.getColor(this@FinanceSectionActivity, if (isRefund) R.color.accent_success else R.color.text_primary))
            })

            row.setOnClickListener { FinanceSheets.showUnifiedExpenseSheet(this, lifecycleScope, repo, sym, selectedYear, selectedMonth, tx) { refresh() } }
            row.setOnLongClickListener {
                UiHelpers.showContextMenuSheet(
                    this, tx.title.ifBlank { cat?.name ?: "Expense" }, amtStr,
                    listOf(
                        ContextMenuAction(R.drawable.ic_edit, "Edit") { FinanceSheets.showUnifiedExpenseSheet(this, lifecycleScope, repo, sym, selectedYear, selectedMonth, tx) { refresh() } },
                        ContextMenuAction(R.drawable.ic_delete, "Delete", destructive = true) {
                            MaterialAlertDialogBuilder(this)
                                .setTitle("Delete Expense?")
                                .setMessage("Remove \"${tx.title}\" ($amtStr)?")
                                .setNegativeButton("Cancel", null)
                                .setPositiveButton("Delete") { _, _ ->
                                    lifecycleScope.launch { repo.deleteTransaction(tx); withContext(Dispatchers.Main) { refresh() } }
                                }.show()
                        }
                    )
                )
                true
            }
            col.addView(row)
        }
        bodyCol.addView(card)
    }

    private fun showExpenseFilterSheet(data: FinanceMonthData) {
        val (sheet, content, _) = UiHelpers.createExpandedBottomSheet(this, "Filter Expenses")
        val scopeIdx = when (expenseScopeFilter) { "PERSONAL" -> 1; "BUSINESS" -> 2; else -> 0 }
        val selScope = UiHelpers.addStyledSelector(this, content, "Group", listOf("All", "Personal", "Business"), scopeIdx)
        val usedCats = data.categoriesById.values.filter { it.type != FinanceCategoryType.OTHER_INCOME }.sortedBy { it.name }
        val catIdx = expenseCategoryFilterId?.let { id -> usedCats.indexOfFirst { it.id == id } + 1 } ?: 0
        val selCat = UiHelpers.addStyledSelector(this, content, "Category", listOf("All Categories") + usedCats.map { it.name }, catIdx)

        UiHelpers.addPrimarySheetButton(this, content, "Apply Filter") {
            expenseScopeFilter = when (selScope.selectedIndex) { 1 -> "PERSONAL"; 2 -> "BUSINESS"; else -> "ALL" }
            expenseCategoryFilterId = if (selCat.selectedIndex > 0) usedCats[selCat.selectedIndex - 1].id else null
            sheet.dismiss()
            renderExpenses(data)
        }
        sheet.show()
    }

    // ==================== 2. REDESIGNED SAVINGS & HISTORY (Sections 17 & 18) ====================
    private fun renderSavings(data: FinanceMonthData, allSavingsTxs: List<FinanceTransactionEntity>) {
        val repo = (application as WorkLedgerApp).financeRepository
        val cum = data.cumulativeSavings
        val sym = currencySymbol
        bodyCol.removeAllViews()

        // Overall All-Time Confirmed Savings Card + Thin Segmented Distribution Bar
        val (topCard, topCol) = makeCard()
        topCol.setPadding(dp(16), dp(14), dp(16), dp(14))
        topCol.addView(TextView(this).apply {
            text = "All-time Savings"
            textSize = 12f; setTextColor(ContextCompat.getColor(this@FinanceSectionActivity, R.color.text_muted))
        })
        topCol.addView(TextView(this).apply {
            text = BillingEngine.formatCurrency(cum.totalConfirmedSavingsPaise, sym)
            textSize = 26f; setTypeface(null, Typeface.BOLD); fontFeatureSettings = "tnum"
            setTextColor(ContextCompat.getColor(this@FinanceSectionActivity, R.color.text_primary))
            setPadding(0, dp(2), 0, dp(8))
        })

        if (cum.totalConfirmedSavingsPaise > 0L) {
            val dist = FinanceEngine.calculateSavingsDistribution(cum)
            topCol.addView(SavingsDistributionBarView(this).apply {
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(9)).apply {
                    bottomMargin = dp(12)
                }
                setDistribution(dist)
            })

            data class LegendItem(val colorInt: Int, val label: String, val amountPaise: Long, val pct: Double)
            val legend = listOf(
                LegendItem(SavingsPalette.RD_BLUE, "Recurring Deposit", cum.rdTotalPaise, dist.rdPercent),
                LegendItem(SavingsPalette.FD_AMBER, "Fixed Deposit", cum.fdTotalPaise, dist.fdPercent),
                LegendItem(SavingsPalette.GENERAL_EMERALD, "General Savings", cum.otherSavingsTotalPaise, dist.generalPercent)
            ).filter { it.amountPaise > 0L }

            legend.forEach { item ->
                val lr = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, dp(3), 0, dp(3))
                }
                lr.addView(View(this).apply {
                    background = android.graphics.drawable.GradientDrawable().apply {
                        shape = android.graphics.drawable.GradientDrawable.OVAL
                        setColor(item.colorInt)
                    }
                    layoutParams = LinearLayout.LayoutParams(dp(8), dp(8)).apply { marginEnd = dp(8) }
                })
                lr.addView(TextView(this).apply {
                    text = item.label
                    textSize = 13f
                    setTextColor(ContextCompat.getColor(this@FinanceSectionActivity, R.color.text_secondary))
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                })
                lr.addView(TextView(this).apply {
                    text = BillingEngine.formatCurrency(item.amountPaise, sym)
                    textSize = 13f
                    setTypeface(null, Typeface.BOLD)
                    fontFeatureSettings = "tnum"
                    setTextColor(ContextCompat.getColor(this@FinanceSectionActivity, R.color.text_primary))
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        marginEnd = dp(10)
                    }
                })
                lr.addView(TextView(this).apply {
                    text = FinanceEngine.formatDistributionPercent(item.pct)
                    textSize = 12f
                    gravity = Gravity.END
                    fontFeatureSettings = "tnum"
                    minWidth = dp(40)
                    setTextColor(ContextCompat.getColor(this@FinanceSectionActivity, R.color.text_muted))
                })
                topCol.addView(lr)
            }
        }
        if (cum.pendingDepositsCount > 0) {
            topCol.addView(TextView(this).apply {
                text = "${cum.pendingDepositsCount} pending deposit(s) · ${BillingEngine.formatCurrency(cum.pendingDepositsPaise, sym)} (excluded until completed)"
                textSize = 11.5f
                setTextColor(ContextCompat.getColor(this@FinanceSectionActivity, R.color.accent_warning))
                setPadding(0, dp(8), 0, 0)
            })
        }
        bodyCol.addView(topCard)

        // Two clean top actions: Add Deposit | New Plan
        val actRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(12); bottomMargin = dp(10)
            }
        }
        actRow.addView(MaterialButton(this).apply {
            text = "Add Deposit"
            icon = ContextCompat.getDrawable(this@FinanceSectionActivity, R.drawable.ic_add)
            iconSize = dp(16); iconPadding = dp(6)
            iconTint = ContextCompat.getColorStateList(this@FinanceSectionActivity, R.color.accent_on_primary)
            isAllCaps = false; textSize = 13.5f
            setTextColor(ContextCompat.getColor(this@FinanceSectionActivity, R.color.accent_on_primary))
            setBackgroundColor(ContextCompat.getColor(this@FinanceSectionActivity, R.color.accent_primary))
            layoutParams = LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginEnd = dp(6) }
            setOnClickListener { FinanceSheets.showDepositFormSheet(this@FinanceSectionActivity, lifecycleScope, repo, sym, selectedYear, selectedMonth) { refresh() } }
        })
        actRow.addView(MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            text = "New Plan"
            icon = ContextCompat.getDrawable(this@FinanceSectionActivity, R.drawable.ic_savings)
            iconSize = dp(16); iconPadding = dp(6)
            iconTint = ContextCompat.getColorStateList(this@FinanceSectionActivity, R.color.text_primary)
            isAllCaps = false; textSize = 13.5f
            setTextColor(ContextCompat.getColor(this@FinanceSectionActivity, R.color.text_primary))
            strokeColor = ContextCompat.getColorStateList(this@FinanceSectionActivity, R.color.border_default)
            layoutParams = LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginStart = dp(6) }
            setOnClickListener { FinanceSheets.showSavingsPlanSheet(this@FinanceSectionActivity, lifecycleScope, repo, sym) { refresh() } }
        })
        bodyCol.addView(actRow)

        // Compact Savings Plans list (safe distinction if duplicate names already existed)
        if (data.savingsProgress.isEmpty()) {
            addEmptyText("No savings plans yet. Tap New Plan to add an RD, FD, or General Savings plan.")
            return
        }

        addSectionTitle("Savings Plans")
        val (plansCard, plansCol) = makeCard()
        val activeList = data.savingsProgress
        activeList.forEachIndexed { idx, prog ->
            if (idx > 0) addDivider(plansCol)
            val p = prog.plan
            val dupCount = activeList.count { it.plan.name.trim().equals(p.name.trim(), ignoreCase = true) }
            val displayName = if (dupCount > 1) {
                val tag = p.institution.takeIf { it.isNotBlank() } ?: "#${p.id}"
                "${p.name} ($tag)"
            } else p.name

            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(60); setPadding(dp(14), dp(10), dp(4), dp(10))
            }
            val planAccentColor = when (p.savingsType) {
                SavingsType.RD -> SavingsPalette.RD_BLUE
                SavingsType.FD -> SavingsPalette.FD_AMBER
                else -> SavingsPalette.GENERAL_EMERALD
            }
            row.addView(ImageView(this).apply {
                setImageResource(FinanceIconMapper.iconForSavingsType(p.savingsType))
                imageTintList = android.content.res.ColorStateList.valueOf(planAccentColor)
                layoutParams = LinearLayout.LayoutParams(dp(20), dp(20)).apply { marginEnd = dp(12) }
            })
            val mid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f) }
            mid.addView(TextView(this).apply {
                text = if (p.status == SavingsPlanStatus.ACTIVE) displayName else "$displayName (${SavingsPlanStatus.displayLabel(p.status)})"
                textSize = 14.5f; setTypeface(null, Typeface.BOLD)
                setTextColor(ContextCompat.getColor(this@FinanceSectionActivity, if (p.status == SavingsPlanStatus.ACTIVE) R.color.text_primary else R.color.text_muted))
            })
            val subParts = mutableListOf(SavingsType.shortLabel(p.savingsType))
            if (p.monthlyTargetPaise > 0L) subParts.add("${BillingEngine.formatCurrency(p.monthlyTargetPaise, sym)}/mo")
            if (prog.totalPendingDepositsPaise > 0L) subParts.add("Pending ${BillingEngine.formatCurrency(prog.totalPendingDepositsPaise, sym)}")
            mid.addView(TextView(this).apply {
                text = subParts.joinToString(" · "); textSize = 12f
                setTextColor(ContextCompat.getColor(this@FinanceSectionActivity, R.color.text_secondary))
                setPadding(0, dp(2), 0, 0)
            })
            row.addView(mid)
            row.addView(TextView(this).apply {
                text = BillingEngine.formatCurrency(prog.netSavedBalancePaise, sym)
                textSize = 14.5f; setTypeface(null, Typeface.BOLD); fontFeatureSettings = "tnum"
                setTextColor(ContextCompat.getColor(this@FinanceSectionActivity, R.color.accent_link))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    marginStart = dp(8)
                }
            })

            fun openPlanMenu() {
                val actions = mutableListOf<ContextMenuAction>()
                if (p.status == SavingsPlanStatus.ACTIVE) {
                    actions.add(ContextMenuAction(R.drawable.ic_add, "Add Deposit") {
                        FinanceSheets.showDepositFormSheet(this, lifecycleScope, repo, sym, selectedYear, selectedMonth, preselectedPlanId = p.id) { refresh() }
                    })
                    if (p.savingsType == SavingsType.RD) {
                        actions.add(ContextMenuAction(R.drawable.ic_calendar, "Record Contributions") {
                            FinanceSheets.showBulkRdDepositSheet(this, lifecycleScope, repo, sym, p, selectedYear) { refresh() }
                        })
                    }
                }
                actions.add(ContextMenuAction(R.drawable.ic_edit, "Edit / Rename Plan") {
                    FinanceSheets.showSavingsPlanSheet(this, lifecycleScope, repo, sym, p) { refresh() }
                })
                actions.add(ContextMenuAction(R.drawable.ic_payment_in, "Withdraw / Close") {
                    FinanceSheets.showSavingsWithdrawalSheet(this, lifecycleScope, repo, sym, prog) { refresh() }
                })
                actions.add(ContextMenuAction(R.drawable.ic_archive, if (p.status == SavingsPlanStatus.ARCHIVED) "Restore Plan" else "Archive Plan") {
                    lifecycleScope.launch {
                        repo.saveSavingsPlan(p.copy(status = if (p.status == SavingsPlanStatus.ARCHIVED) SavingsPlanStatus.ACTIVE else SavingsPlanStatus.ARCHIVED))
                        withContext(Dispatchers.Main) { refresh() }
                    }
                })
                actions.add(ContextMenuAction(R.drawable.ic_delete, "Delete (if empty)", destructive = true) {
                    lifecycleScope.launch {
                        val res = repo.deleteSavingsPlanIfEmpty(p)
                        withContext(Dispatchers.Main) {
                            if (res.isSuccess) refresh()
                            else Toast.makeText(this@FinanceSectionActivity, res.exceptionOrNull()?.message, Toast.LENGTH_LONG).show()
                        }
                    }
                })
                UiHelpers.showContextMenuSheet(this, displayName, SavingsType.displayLabel(p.savingsType), actions)
            }

            row.addView(ImageView(this).apply {
                setImageResource(R.drawable.ic_more_vert)
                scaleType = ImageView.ScaleType.CENTER_INSIDE
                imageTintList = ContextCompat.getColorStateList(this@FinanceSectionActivity, R.color.text_muted)
                contentDescription = "Plan options"
                setPadding(dp(10), dp(10), dp(10), dp(10))
                layoutParams = LinearLayout.LayoutParams(dp(40), dp(40))
                setOnClickListener { openPlanMenu() }
            })
            row.setOnClickListener {
                if (p.status == SavingsPlanStatus.ACTIVE) {
                    FinanceSheets.showDepositFormSheet(this, lifecycleScope, repo, sym, selectedYear, selectedMonth, preselectedPlanId = p.id) { refresh() }
                } else openPlanMenu()
            }
            row.setOnLongClickListener { openPlanMenu(); true }
            plansCol.addView(row)
        }
        bodyCol.addView(plansCard)

        // Contribution History grouped cleanly by Month with crisp status pills
        if (allSavingsTxs.isNotEmpty()) {
            addSectionTitle("Contribution History")
            val byMonth = allSavingsTxs
                .sortedByDescending { it.transactionDateMillis }
                .groupBy { it.reportingYear to it.reportingMonth }

            fun makeStatusPill(label: String, bgColorRes: Int, textColorRes: Int): TextView = TextView(this).apply {
                text = label
                textSize = 10.5f
                setTypeface(null, Typeface.BOLD)
                setTextColor(ContextCompat.getColor(this@FinanceSectionActivity, textColorRes))
                background = android.graphics.drawable.GradientDrawable().apply {
                    cornerRadius = dp(6).toFloat()
                    setColor(ContextCompat.getColor(this@FinanceSectionActivity, bgColorRes))
                }
                setPadding(dp(6), dp(2), dp(6), dp(2))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    marginStart = dp(6)
                }
            }

            byMonth.entries.forEachIndexed { monthIdx, (ym, monthTxs) ->
                bodyCol.addView(TextView(this).apply {
                    text = BillingEngine.periodLabel(ym.second, ym.first)
                    textSize = 12.5f; setTypeface(null, Typeface.BOLD)
                    setTextColor(ContextCompat.getColor(this@FinanceSectionActivity, R.color.text_secondary))
                    setPadding(dp(2), dp(if (monthIdx == 0) 4 else 14), 0, dp(6))
                })
                val (hCard, hCol) = makeCard()
                monthTxs.forEachIndexed { idx, tx ->
                    if (idx > 0) addDivider(hCol)
                    val isDeposit = tx.transactionType == FinanceTxType.SAVINGS_CONTRIBUTION
                    val r = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                        minimumHeight = dp(60); setPadding(dp(14), dp(10), dp(4), dp(10))
                    }
                    val l = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f) }
                    l.addView(TextView(this).apply {
                        text = tx.title.ifBlank { FinanceTxType.displayLabel(tx.transactionType) }
                        textSize = 14f; setTypeface(null, Typeface.BOLD)
                        setTextColor(ContextCompat.getColor(this@FinanceSectionActivity, R.color.text_primary))
                    })
                    val dateDisplay = if (tx.sourceType == "SAVINGS_BULK_MONTH") {
                        "${BillingEngine.monthShort(tx.reportingMonth)} ${tx.reportingYear}"
                    } else {
                        UiHelpers.formatDate(tx.transactionDateMillis)
                    }
                    val metaRow = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding(0, dp(4), 0, 0)
                    }
                    metaRow.addView(TextView(this).apply {
                        text = dateDisplay
                        textSize = 11.5f
                        setTextColor(ContextCompat.getColor(this@FinanceSectionActivity, R.color.text_muted))
                    })
                    when {
                        isDeposit && !tx.isCompleted -> {
                            metaRow.addView(makeStatusPill("Pending", R.color.tile_partial_bg, R.color.tile_partial_fg))
                        }
                        isDeposit -> {
                            metaRow.addView(makeStatusPill("Deposited", R.color.tile_completed_bg, R.color.tile_completed_fg))
                            if (!tx.deductFromMonthlyBalance) {
                                metaRow.addView(makeStatusPill("Not deducted", R.color.bg_surface_secondary, R.color.text_muted))
                            }
                        }
                        else -> {
                            metaRow.addView(makeStatusPill(FinanceTxType.displayLabel(tx.transactionType), R.color.bg_surface_secondary, R.color.text_secondary))
                        }
                    }
                    l.addView(metaRow)
                    r.addView(l)

                    val amtColor = when {
                        isDeposit && !tx.isCompleted -> R.color.accent_warning
                        tx.transactionType == FinanceTxType.SAVINGS_INTEREST -> R.color.accent_success
                        tx.transactionType == FinanceTxType.SAVINGS_WITHDRAWAL -> R.color.text_secondary
                        else -> R.color.accent_link
                    }
                    r.addView(TextView(this).apply {
                        text = BillingEngine.formatCurrency(tx.amountPaise, sym)
                        textSize = 14.5f; setTypeface(null, Typeface.BOLD); fontFeatureSettings = "tnum"
                        setTextColor(ContextCompat.getColor(this@FinanceSectionActivity, amtColor))
                        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                            marginStart = dp(8)
                        }
                    })

                    fun openTxMenu() {
                        val actions = mutableListOf<ContextMenuAction>()
                        if (isDeposit && !tx.isCompleted) {
                            actions.add(ContextMenuAction(R.drawable.ic_check, "Mark as Completed") {
                                FinanceSheets.showConfirmPendingDepositSheet(this, lifecycleScope, repo, sym, tx) { refresh() }
                            })
                        }
                        if (isDeposit) {
                            actions.add(ContextMenuAction(R.drawable.ic_edit, "Edit Deposit") {
                                FinanceSheets.showDepositFormSheet(this, lifecycleScope, repo, sym, tx.reportingYear, tx.reportingMonth, existingTx = tx) { refresh() }
                            })
                        }
                        actions.add(ContextMenuAction(R.drawable.ic_delete, "Delete", destructive = true) {
                            MaterialAlertDialogBuilder(this)
                                .setTitle("Delete Savings Entry?")
                                .setMessage("Remove ${tx.title} (${BillingEngine.formatCurrency(tx.amountPaise, sym)})? Totals will recalculate immediately.")
                                .setNegativeButton("Cancel", null)
                                .setPositiveButton("Delete") { _, _ ->
                                    lifecycleScope.launch { repo.deleteTransaction(tx); withContext(Dispatchers.Main) { refresh() } }
                                }.show()
                        })
                        UiHelpers.showContextMenuSheet(this, tx.title, BillingEngine.formatCurrency(tx.amountPaise, sym), actions)
                    }

                    r.addView(ImageView(this).apply {
                        setImageResource(R.drawable.ic_more_vert)
                        scaleType = ImageView.ScaleType.CENTER_INSIDE
                        imageTintList = ContextCompat.getColorStateList(this@FinanceSectionActivity, R.color.text_muted)
                        contentDescription = "Entry options"
                        setPadding(dp(10), dp(10), dp(10), dp(10))
                        layoutParams = LinearLayout.LayoutParams(dp(40), dp(40))
                        setOnClickListener { openTxMenu() }
                    })
                    r.setOnClickListener {
                        if (isDeposit) {
                            FinanceSheets.showDepositFormSheet(this, lifecycleScope, repo, sym, tx.reportingYear, tx.reportingMonth, existingTx = tx) { refresh() }
                        } else openTxMenu()
                    }
                    r.setOnLongClickListener { openTxMenu(); true }
                    hCol.addView(r)
                }
                bodyCol.addView(hCard)
            }
        }
    }

    // ==================== 3. MONTHLY HISTORY (Section 25) ====================
    private fun renderHistory(yearly: YearlyFinanceSummary) {
        val sym = currencySymbol
        bodyCol.removeAllViews()

        val (chartCard, chartCol) = makeCard()
        chartCol.setPadding(dp(14), dp(14), dp(14), dp(12))

        val totalsRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, 0, 0, dp(10)) }
        fun addCol(lbl: String, value: String, cRes: Int) {
            val c = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f) }
            c.addView(TextView(this).apply { text = lbl; textSize = 11.5f; setTextColor(ContextCompat.getColor(this@FinanceSectionActivity, R.color.text_muted)) })
            c.addView(TextView(this).apply { text = value; textSize = 14f; setTypeface(null, Typeface.BOLD); fontFeatureSettings = "tnum"; setTextColor(ContextCompat.getColor(this@FinanceSectionActivity, cRes)) })
            totalsRow.addView(c)
        }
        addCol("Received", BillingEngine.formatCurrency(yearly.totalEarnedIncomePaise, sym), R.color.accent_success)
        addCol("Spent", BillingEngine.formatCurrency(yearly.totalExpensesPaise, sym), R.color.accent_warning)
        addCol("Deducted", FinanceEngine.formatSignedCurrency(yearly.totalNetSavingsPaise, sym), R.color.accent_link)
        chartCol.addView(totalsRow)

        chartCol.addView(FinanceYearlyBarChartView(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(148))
            setData(yearly.months)
        })
        bodyCol.addView(chartCard)

        addSectionTitle("Months in ${yearly.year}")
        val nonZero = yearly.months.filter { it.earnedIncomePaise != 0L || it.totalExpensesPaise != 0L || it.netSavingsPaise != 0L }
        val display = if (nonZero.isEmpty()) listOf(yearly.months[selectedMonth - 1]) else nonZero.reversed()

        val (mCard, mCol) = makeCard()
        display.forEachIndexed { idx, rowData ->
            if (idx > 0) addDivider(mCol)
            val r = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(58); setPadding(dp(14), dp(10), dp(12), dp(10))
                setOnClickListener {
                    setResult(Activity.RESULT_OK, Intent().putExtra(EXTRA_YEAR, yearly.year).putExtra(EXTRA_MONTH, rowData.month))
                    finish()
                }
            }
            val l = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f) }
            l.addView(TextView(this).apply {
                text = BillingEngine.monthName(rowData.month); textSize = 14.5f; setTypeface(null, Typeface.BOLD)
                setTextColor(ContextCompat.getColor(this@FinanceSectionActivity, R.color.text_primary))
            })
            l.addView(TextView(this).apply {
                text = "In ${BillingEngine.formatCurrency(rowData.earnedIncomePaise, sym)} · Spent ${BillingEngine.formatCurrency(rowData.totalExpensesPaise, sym)} · Deducted ${FinanceEngine.formatSignedCurrency(rowData.netSavingsPaise, sym)}"
                textSize = 11.5f; setTextColor(ContextCompat.getColor(this@FinanceSectionActivity, R.color.text_muted))
            })
            r.addView(l)
            r.addView(TextView(this).apply {
                text = FinanceEngine.formatSignedCurrency(rowData.surplusPaise, sym)
                textSize = 14f; setTypeface(null, Typeface.BOLD); fontFeatureSettings = "tnum"
                setTextColor(ContextCompat.getColor(this@FinanceSectionActivity, if (rowData.surplusPaise < 0L) R.color.accent_error_text else R.color.accent_success))
                setPadding(dp(6), 0, dp(4), 0)
            })
            r.addView(ImageView(this).apply {
                setImageResource(R.drawable.ic_chevron_right)
                imageTintList = ContextCompat.getColorStateList(this@FinanceSectionActivity, R.color.text_muted)
                layoutParams = LinearLayout.LayoutParams(dp(16), dp(16))
            })
            mCol.addView(r)
        }
        bodyCol.addView(mCard)
    }

    // ==================== 4. MINIMAL FINANCE SETTINGS (Section 26) ====================
    private fun renderSettings(settings: AppSettingsEntity, otherIncomeCount: Int) {
        val repo = (application as WorkLedgerApp).financeRepository
        bodyCol.removeAllViews()

        val (card, col) = makeCard()
        val items = listOf(
            Triple(R.drawable.ic_food, "Expense Categories" to "Manage Personal & Business categories") {
                FinanceSheets.showUnifiedCategoriesSheet(this, lifecycleScope, repo) { refresh() }
            },
            Triple(R.drawable.ic_download, "Export Report" to "Private PDF or CSV summary") {
                FinanceSheets.showConsolidatedExportSheet(this, lifecycleScope, repo, settings, selectedYear, selectedMonth)
            },
            Triple(
                R.drawable.ic_payment_in,
                "Additional Income" to if (otherIncomeCount > 0) "$otherIncomeCount non-client entry this month" else "Record non-client income"
            ) {
                showOtherIncomeListSheet()
            }
        )
        items.forEachIndexed { idx, (icon, texts, onClick) ->
            if (idx > 0) addDivider(col)
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(58); setPadding(dp(14), dp(10), dp(12), dp(10))
                setOnClickListener { onClick() }
            }
            row.addView(ImageView(this).apply {
                setImageResource(icon)
                imageTintList = ContextCompat.getColorStateList(this@FinanceSectionActivity, R.color.text_secondary)
                layoutParams = LinearLayout.LayoutParams(dp(18), dp(18)).apply { marginEnd = dp(12) }
            })
            val mid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f) }
            mid.addView(TextView(this).apply { text = texts.first; textSize = 14.5f; setTypeface(null, Typeface.BOLD); setTextColor(ContextCompat.getColor(this@FinanceSectionActivity, R.color.text_primary)) })
            mid.addView(TextView(this).apply { text = texts.second; textSize = 12f; setTextColor(ContextCompat.getColor(this@FinanceSectionActivity, R.color.text_muted)) })
            row.addView(mid)
            row.addView(ImageView(this).apply {
                setImageResource(R.drawable.ic_chevron_right)
                imageTintList = ContextCompat.getColorStateList(this@FinanceSectionActivity, R.color.text_muted)
                layoutParams = LinearLayout.LayoutParams(dp(18), dp(18))
            })
            col.addView(row)
        }
        bodyCol.addView(card)
    }

    private fun showOtherIncomeListSheet() {
        val repo = (application as WorkLedgerApp).financeRepository
        val sym = currencySymbol
        val (sheet, content, _) = UiHelpers.createExpandedBottomSheet(this, "Additional Income · ${BillingEngine.monthShort(selectedMonth)} $selectedYear")
        content.addView(MaterialButton(this).apply {
            text = "Add Additional Income"
            icon = ContextCompat.getDrawable(this@FinanceSectionActivity, R.drawable.ic_add)
            iconSize = dp(16); iconPadding = dp(6)
            iconTint = ContextCompat.getColorStateList(this@FinanceSectionActivity, R.color.accent_on_primary)
            isAllCaps = false; textSize = 13f
            setTextColor(ContextCompat.getColor(this@FinanceSectionActivity, R.color.accent_on_primary))
            setBackgroundColor(ContextCompat.getColor(this@FinanceSectionActivity, R.color.accent_primary))
            setOnClickListener {
                sheet.dismiss()
                FinanceSheets.showOtherIncomeSheet(this@FinanceSectionActivity, lifecycleScope, repo, sym) { refresh() }
            }
        })
        val listCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(10), 0, 0) }
        content.addView(listCol)

        lifecycleScope.launch {
            val data = repo.getMonthData(selectedYear, selectedMonth)
            val others = data.transactions.filter { it.transactionType == FinanceTxType.OTHER_INCOME }
            withContext(Dispatchers.Main) {
                if (others.isEmpty()) {
                    listCol.addView(TextView(this@FinanceSectionActivity).apply {
                        text = "No additional income recorded for ${BillingEngine.monthShort(selectedMonth)} $selectedYear."
                        textSize = 13f; setTextColor(ContextCompat.getColor(this@FinanceSectionActivity, R.color.text_muted))
                    })
                } else {
                    others.forEachIndexed { idx, tx ->
                        if (idx > 0) addDivider(listCol)
                        val r = LinearLayout(this@FinanceSectionActivity).apply {
                            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                            setPadding(0, dp(8), 0, dp(8))
                            setOnClickListener {
                                sheet.dismiss()
                                FinanceSheets.showOtherIncomeSheet(this@FinanceSectionActivity, lifecycleScope, repo, sym, tx) { refresh() }
                            }
                        }
                        val l = LinearLayout(this@FinanceSectionActivity).apply { orientation = LinearLayout.VERTICAL; layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f) }
                        l.addView(TextView(this@FinanceSectionActivity).apply { text = tx.title; textSize = 14f; setTextColor(ContextCompat.getColor(this@FinanceSectionActivity, R.color.text_primary)) })
                        l.addView(TextView(this@FinanceSectionActivity).apply { text = UiHelpers.formatDate(tx.transactionDateMillis); textSize = 11.5f; setTextColor(ContextCompat.getColor(this@FinanceSectionActivity, R.color.text_muted)) })
                        r.addView(l)
                        r.addView(TextView(this@FinanceSectionActivity).apply {
                            text = "+${BillingEngine.formatCurrency(tx.amountPaise, sym)}"; textSize = 14f; setTypeface(null, Typeface.BOLD)
                            setTextColor(ContextCompat.getColor(this@FinanceSectionActivity, R.color.accent_success))
                        })
                        listCol.addView(r)
                    }
                }
            }
        }
        sheet.show()
    }

    private fun addSectionTitle(title: String) {
        bodyCol.addView(TextView(this).apply {
            text = title; textSize = 14f; setTypeface(null, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(this@FinanceSectionActivity, R.color.text_primary))
            setPadding(0, dp(16), 0, dp(6))
        })
    }

    private fun addEmptyText(msg: String) {
        bodyCol.addView(TextView(this).apply {
            text = msg; textSize = 13.5f; gravity = Gravity.CENTER
            setTextColor(ContextCompat.getColor(this@FinanceSectionActivity, R.color.text_muted))
            setPadding(dp(16), dp(24), dp(16), dp(24))
        })
    }

    private fun makeCard(): Pair<MaterialCardView, LinearLayout> {
        val card = MaterialCardView(this).apply {
            radius = dp(12).toFloat(); cardElevation = 0f; strokeWidth = dp(1)
            strokeColor = ContextCompat.getColor(this@FinanceSectionActivity, R.color.border_default)
            setCardBackgroundColor(ContextCompat.getColor(this@FinanceSectionActivity, R.color.bg_card))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        card.addView(col)
        return card to col
    }

    private fun addDivider(parent: LinearLayout) {
        parent.addView(View(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1))
            setBackgroundColor(ContextCompat.getColor(this@FinanceSectionActivity, R.color.divider_subtle))
        })
    }

    private fun dp(v: Int): Int = UiHelpers.dp(this, v)
}
