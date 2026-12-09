package com.codemastersk.workledger.ui.finance

import android.app.Activity
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.codemastersk.workledger.R
import com.codemastersk.workledger.WorkLedgerApp
import com.codemastersk.workledger.data.FinanceMonthData
import com.codemastersk.workledger.data.entity.SavingsPlanStatus
import com.codemastersk.workledger.data.entity.SavingsType
import com.codemastersk.workledger.domain.BillingEngine
import com.codemastersk.workledger.domain.FinanceEngine
import com.codemastersk.workledger.ui.MainActivity
import com.codemastersk.workledger.ui.UiHelpers
import com.codemastersk.workledger.ui.components.FinanceDistributionBarView
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.progressindicator.LinearProgressIndicator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Calendar

/**
 * Refined Finance Overview (5th tab: Home | Clients | Bills | Payments | Finance).
 * Clearly separates:
 *   1. Monthly financial activity (Received, Spent, Savings deducted, Available this month)
 *   2. Overall accumulated savings (Total Savings across RD / FD / Other — independent of selected month)
 */
class FinanceFragment : Fragment() {

    private var selectedYear = Calendar.getInstance().get(Calendar.YEAR)
    private var selectedMonth = Calendar.getInstance().get(Calendar.MONTH) + 1
    private var currencySymbol = "₹"

    private lateinit var bodyCol: LinearLayout
    private lateinit var tvPeriodLabel: TextView

    private val sectionLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        if (res.resultCode == Activity.RESULT_OK && res.data != null) {
            selectedYear = res.data!!.getIntExtra(FinanceSectionActivity.EXTRA_YEAR, selectedYear)
            selectedMonth = res.data!!.getIntExtra(FinanceSectionActivity.EXTRA_MONTH, selectedMonth)
            tvPeriodLabel.text = "${BillingEngine.monthShort(selectedMonth)} $selectedYear"
            loadData()
        }
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val ctx = requireContext()
        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(ContextCompat.getColor(ctx, R.color.bg_app))
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }

        // 1. Compact Header: Finance title | Standardised Month/Year dropdown | Distinct Settings gear icon
        val header = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(10), dp(10), dp(8))
        }
        header.addView(TextView(ctx).apply {
            text = "Finance"
            textSize = 22f
            setTypeface(null, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(ctx, R.color.text_primary))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })

        val (periodChip, periodTv) = FinanceSheets.createCompactDropdownChip(
            ctx, "${BillingEngine.monthShort(selectedMonth)} $selectedYear"
        ) {
            FinanceSheets.showInstantMonthYearPickerSheet(ctx, selectedMonth, selectedYear, "Select Month") { m, y ->
                selectedMonth = m
                selectedYear = y
                tvPeriodLabel.text = "${BillingEngine.monthShort(m)} $y"
                loadData()
            }
        }
        tvPeriodLabel = periodTv
        header.addView(periodChip)

        header.addView(ImageView(ctx).apply {
            setImageResource(R.drawable.ic_settings)
            imageTintList = ContextCompat.getColorStateList(ctx, R.color.text_secondary)
            contentDescription = "Finance Settings"
            setPadding(dp(10), dp(10), dp(10), dp(10))
            layoutParams = LinearLayout.LayoutParams(dp(46), dp(46)).apply { marginStart = dp(4) }
            setOnClickListener { openSection(FinanceSectionActivity.SECTION_SETTINGS) }
        })
        root.addView(header)

        val scroll = ScrollView(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
            isFillViewport = true
        }
        bodyCol = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(4), dp(16), dp(20))
        }
        scroll.addView(bodyCol)
        root.addView(scroll)
        return root
    }

    override fun onResume() {
        super.onResume()
        loadData()
    }

    private fun openSection(section: String) {
        val intent = Intent(requireContext(), FinanceSectionActivity::class.java)
            .putExtra(FinanceSectionActivity.EXTRA_SECTION, section)
            .putExtra(FinanceSectionActivity.EXTRA_YEAR, selectedYear)
            .putExtra(FinanceSectionActivity.EXTRA_MONTH, selectedMonth)
        sectionLauncher.launch(intent)
    }

    private fun loadData() {
        val app = requireActivity().application as WorkLedgerApp
        viewLifecycleOwner.lifecycleScope.launch {
            currencySymbol = app.repository.getSettings().currencySymbol.ifBlank { "₹" }
            val data = app.financeRepository.getMonthData(selectedYear, selectedMonth)
            withContext(Dispatchers.Main) {
                if (!isAdded) return@withContext
                renderOverview(data)
            }
        }
    }

    private fun renderOverview(data: FinanceMonthData) {
        val ctx = requireContext()
        val repo = (requireActivity().application as WorkLedgerApp).financeRepository
        val s = data.summary
        val cum = data.cumulativeSavings
        val sym = currencySymbol
        bodyCol.removeAllViews()

        // 2. Simplified Monthly Financial Summary Card (Received | Spent | Saved + optional Estimated Available)
        val showAvailable = repo.isShowAvailableBalanceEnabled()
        val (summaryCard, sumCol) = makeCard()
        sumCol.setPadding(dp(16), dp(14), dp(16), dp(14))

        if (showAvailable) {
            val labelRow = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            labelRow.addView(TextView(ctx).apply {
                text = "Estimated Available"
                textSize = 12.5f
                setTextColor(ContextCompat.getColor(ctx, R.color.text_secondary))
            })
            labelRow.addView(ImageView(ctx).apply {
                setImageResource(R.drawable.ic_info)
                imageTintList = ContextCompat.getColorStateList(ctx, R.color.text_muted)
                contentDescription = "About estimated available"
                setPadding(dp(6), dp(4), dp(6), dp(4))
                layoutParams = LinearLayout.LayoutParams(dp(26), dp(24))
                setOnClickListener {
                    MaterialAlertDialogBuilder(ctx)
                        .setTitle("Estimated Available")
                        .setMessage("Calculated from actual payments received this month minus recorded expenses and savings deducted from this month.\n\nThis is an estimate of tracked monthly surplus, not your actual bank balance.")
                        .setPositiveButton("OK", null)
                        .show()
                }
            })
            sumCol.addView(labelRow)

            val surplusColor = when {
                s.availableSurplusPaise < 0L -> R.color.accent_error_text
                s.availableSurplusPaise > 0L -> R.color.accent_success
                else -> R.color.text_primary
            }
            sumCol.addView(TextView(ctx).apply {
                text = FinanceEngine.formatSignedCurrency(s.availableSurplusPaise, sym)
                textSize = 26f
                setTypeface(null, Typeface.BOLD)
                fontFeatureSettings = "tnum"
                setTextColor(ContextCompat.getColor(ctx, surplusColor))
                setPadding(0, dp(2), 0, dp(10))
            })

            val hasAnyFlow = s.totalCashInflowsPaise > 0L || s.totalCashOutflowsForExpensesPaise > 0L || s.netSavingsAllocationPaise != 0L
            if (hasAnyFlow) {
                sumCol.addView(FinanceDistributionBarView(ctx).apply {
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(6)).apply {
                        bottomMargin = dp(12)
                    }
                    setSegments(FinanceEngine.computeDistributionSegments(s))
                })
            }
        } else {
            sumCol.addView(TextView(ctx).apply {
                text = BillingEngine.periodLabel(selectedMonth, selectedYear)
                textSize = 12f
                setTypeface(null, Typeface.BOLD)
                setTextColor(ContextCompat.getColor(ctx, R.color.text_muted))
                setPadding(0, 0, 0, dp(10))
            })
        }

        // Primary aligned 3-column row: Received | Spent | Saved
        val metricsRow = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        val metricValueSize = if (showAvailable) 15.5f else 17.5f
        fun addMetricCell(label: String, value: String, colorRes: Int, onClick: () -> Unit) {
            val cell = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                minimumHeight = dp(48)
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                setOnClickListener { onClick() }
            }
            cell.addView(TextView(ctx).apply {
                text = label
                textSize = 12f
                setTextColor(ContextCompat.getColor(ctx, R.color.text_muted))
            })
            cell.addView(TextView(ctx).apply {
                text = value
                textSize = metricValueSize
                setTypeface(null, Typeface.BOLD)
                fontFeatureSettings = "tnum"
                setTextColor(ContextCompat.getColor(ctx, colorRes))
                setPadding(0, dp(3), 0, 0)
            })
            metricsRow.addView(cell)
        }
        addMetricCell("Received", BillingEngine.formatCurrency(s.totalEarnedIncomePaise, sym), R.color.accent_success) {
            (activity as? MainActivity)?.openPaymentsTab()
        }
        addMetricCell("Spent", BillingEngine.formatCurrency(s.totalExpensesPaise, sym), R.color.accent_warning) {
            openSection(FinanceSectionActivity.SECTION_EXPENSES)
        }
        addMetricCell("Saved", BillingEngine.formatCurrency(s.confirmedSavedThisMonthPaise, sym), R.color.accent_link) {
            openSection(FinanceSectionActivity.SECTION_SAVINGS)
        }
        sumCol.addView(metricsRow)
        bodyCol.addView(summaryCard)

        // 3. Two Prominent Quick Entry Actions: Add Expense | Add Deposit
        val actionsRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(12)
            }
        }
        actionsRow.addView(MaterialButton(ctx).apply {
            text = "Add Expense"
            icon = ContextCompat.getDrawable(ctx, R.drawable.ic_receipt)
            iconSize = dp(16)
            iconPadding = dp(6)
            iconTint = ContextCompat.getColorStateList(ctx, R.color.accent_on_primary)
            isAllCaps = false
            textSize = 13.5f
            setTextColor(ContextCompat.getColor(ctx, R.color.accent_on_primary))
            setBackgroundColor(ContextCompat.getColor(ctx, R.color.accent_primary))
            layoutParams = LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginEnd = dp(6) }
            setOnClickListener {
                FinanceSheets.showUnifiedExpenseSheet(ctx, viewLifecycleOwner.lifecycleScope, repo, sym, selectedYear, selectedMonth) { loadData() }
            }
        })
        actionsRow.addView(MaterialButton(ctx, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            text = "Add Deposit"
            icon = ContextCompat.getDrawable(ctx, R.drawable.ic_payment_in)
            iconSize = dp(16)
            iconPadding = dp(6)
            iconTint = ContextCompat.getColorStateList(ctx, R.color.text_primary)
            isAllCaps = false
            textSize = 13.5f
            setTextColor(ContextCompat.getColor(ctx, R.color.text_primary))
            strokeColor = ContextCompat.getColorStateList(ctx, R.color.border_default)
            layoutParams = LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginStart = dp(6) }
            setOnClickListener {
                FinanceSheets.showDepositFormSheet(ctx, viewLifecycleOwner.lifecycleScope, repo, sym, selectedYear, selectedMonth) { loadData() }
            }
        })
        bodyCol.addView(actionsRow)

        // 4. Compact Monthly Expense Category Breakdown
        addSectionHeader("Expenses", if (s.categoryBreakdown.isNotEmpty()) "View All" else null) {
            openSection(FinanceSectionActivity.SECTION_EXPENSES)
        }
        val (expCard, expCol) = makeCard()
        if (s.categoryBreakdown.isEmpty()) {
            expCol.addView(TextView(ctx).apply {
                text = "No expenses recorded for ${BillingEngine.monthShort(selectedMonth)} $selectedYear."
                textSize = 13f
                setTextColor(ContextCompat.getColor(ctx, R.color.text_muted))
                setPadding(dp(14), dp(14), dp(14), dp(14))
                setOnClickListener { openSection(FinanceSectionActivity.SECTION_EXPENSES) }
            })
        } else {
            val topCats = s.categoryBreakdown.take(5)
            val maxCatAmt = topCats.first().totalPaise.coerceAtLeast(1L)
            topCats.forEachIndexed { idx, cat ->
                if (idx > 0) addDivider(expCol)
                val row = LinearLayout(ctx).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(14), dp(10), dp(14), dp(10))
                    setOnClickListener { openSection(FinanceSectionActivity.SECTION_EXPENSES) }
                }
                val top = LinearLayout(ctx).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }
                top.addView(ImageView(ctx).apply {
                    setImageResource(FinanceIconMapper.iconForKey(cat.iconKey))
                    imageTintList = ContextCompat.getColorStateList(ctx, R.color.text_secondary)
                    layoutParams = LinearLayout.LayoutParams(dp(17), dp(17)).apply { marginEnd = dp(10) }
                })
                top.addView(TextView(ctx).apply {
                    text = cat.categoryName
                    textSize = 14f
                    setTextColor(ContextCompat.getColor(ctx, R.color.text_primary))
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                })
                top.addView(TextView(ctx).apply {
                    text = BillingEngine.formatCurrency(cat.totalPaise, sym)
                    textSize = 14f
                    setTypeface(null, Typeface.BOLD)
                    fontFeatureSettings = "tnum"
                    setTextColor(ContextCompat.getColor(ctx, R.color.text_primary))
                })
                row.addView(top)
                row.addView(LinearProgressIndicator(ctx).apply {
                    max = 100
                    progress = ((cat.totalPaise.toDouble() / maxCatAmt.toDouble()) * 100.0).toInt().coerceIn(4, 100)
                    trackThickness = dp(3)
                    trackCornerRadius = dp(2)
                    setIndicatorColor(ContextCompat.getColor(ctx, R.color.accent_warning))
                    trackColor = ContextCompat.getColor(ctx, R.color.progress_track)
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        topMargin = dp(6)
                    }
                })
                expCol.addView(row)
            }
        }
        bodyCol.addView(expCard)

        // 5. All-Time Cumulative Savings Section (independent of selected month!)
        addSectionHeader("Total Savings", "View All") {
            openSection(FinanceSectionActivity.SECTION_SAVINGS)
        }
        val (savCard, savCol) = makeCard()
        val hasPlans = data.savingsProgress.any { it.plan.status != SavingsPlanStatus.ARCHIVED }
        if (cum.totalConfirmedSavingsPaise == 0L && !hasPlans && cum.pendingDepositsCount == 0) {
            savCol.addView(TextView(ctx).apply {
                text = "No savings recorded yet."
                textSize = 13f
                setTextColor(ContextCompat.getColor(ctx, R.color.text_muted))
                setPadding(dp(14), dp(14), dp(14), dp(14))
                setOnClickListener { openSection(FinanceSectionActivity.SECTION_SAVINGS) }
            })
        } else {
            // Primary all-time confirmed principal header row
            val totalRow = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(52)
                setPadding(dp(14), dp(12), dp(12), dp(10))
                setOnClickListener { openSection(FinanceSectionActivity.SECTION_SAVINGS) }
            }
            val totalLeft = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            totalLeft.addView(TextView(ctx).apply {
                text = "All-time Savings"
                textSize = 12f
                setTextColor(ContextCompat.getColor(ctx, R.color.text_muted))
            })
            totalLeft.addView(TextView(ctx).apply {
                text = BillingEngine.formatCurrency(cum.totalConfirmedSavingsPaise, sym)
                textSize = 20f
                setTypeface(null, Typeface.BOLD)
                fontFeatureSettings = "tnum"
                setTextColor(ContextCompat.getColor(ctx, R.color.accent_link))
            })
            totalRow.addView(totalLeft)
            if (cum.pendingDepositsCount > 0) {
                totalRow.addView(TextView(ctx).apply {
                    text = "${cum.pendingDepositsCount} pending"
                    textSize = 11.5f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(ContextCompat.getColor(ctx, R.color.accent_warning))
                    setPadding(dp(8), dp(4), dp(6), dp(4))
                })
            }
            totalRow.addView(ImageView(ctx).apply {
                setImageResource(R.drawable.ic_chevron_right)
                imageTintList = ContextCompat.getColorStateList(ctx, R.color.text_muted)
                layoutParams = LinearLayout.LayoutParams(dp(18), dp(18))
            })
            savCol.addView(totalRow)

            // Compact type breakdown rows (RD / FD / General) with consistent Savings palette colors
            data class TypeRowSpec(val iconRes: Int, val colorInt: Int, val label: String, val amountPaise: Long)
            val typeRows = mutableListOf<TypeRowSpec>()
            val hasRdPlan = data.savingsProgress.any { it.plan.savingsType == SavingsType.RD }
            val hasFdPlan = data.savingsProgress.any { it.plan.savingsType == SavingsType.FD }
            val hasOtherPlan = data.savingsProgress.any { it.plan.savingsType != SavingsType.RD && it.plan.savingsType != SavingsType.FD }
            if (cum.rdTotalPaise > 0L || hasRdPlan) typeRows.add(TypeRowSpec(R.drawable.ic_calendar, com.codemastersk.workledger.ui.components.SavingsPalette.RD_BLUE, "Recurring Deposit", cum.rdTotalPaise))
            if (cum.fdTotalPaise > 0L || hasFdPlan) typeRows.add(TypeRowSpec(R.drawable.ic_savings, com.codemastersk.workledger.ui.components.SavingsPalette.FD_AMBER, "Fixed Deposit", cum.fdTotalPaise))
            if (cum.otherSavingsTotalPaise > 0L || hasOtherPlan) typeRows.add(TypeRowSpec(R.drawable.ic_finance, com.codemastersk.workledger.ui.components.SavingsPalette.GENERAL_EMERALD, "General Savings", cum.otherSavingsTotalPaise))

            typeRows.forEach { spec ->
                addDivider(savCol)
                val r = LinearLayout(ctx).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    minimumHeight = dp(48)
                    setPadding(dp(14), dp(8), dp(12), dp(8))
                    setOnClickListener { openSection(FinanceSectionActivity.SECTION_SAVINGS) }
                }
                r.addView(ImageView(ctx).apply {
                    setImageResource(spec.iconRes)
                    imageTintList = android.content.res.ColorStateList.valueOf(spec.colorInt)
                    layoutParams = LinearLayout.LayoutParams(dp(17), dp(17)).apply { marginEnd = dp(10) }
                })
                r.addView(TextView(ctx).apply {
                    text = spec.label
                    textSize = 13.5f
                    setTextColor(ContextCompat.getColor(ctx, R.color.text_primary))
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                })
                r.addView(TextView(ctx).apply {
                    text = BillingEngine.formatCurrency(spec.amountPaise, sym)
                    textSize = 13.5f
                    setTypeface(null, Typeface.BOLD)
                    fontFeatureSettings = "tnum"
                    setTextColor(ContextCompat.getColor(ctx, R.color.text_primary))
                    setPadding(0, 0, dp(4), 0)
                })
                r.addView(ImageView(ctx).apply {
                    setImageResource(R.drawable.ic_chevron_right)
                    imageTintList = ContextCompat.getColorStateList(ctx, R.color.text_muted)
                    layoutParams = LinearLayout.LayoutParams(dp(16), dp(16))
                })
                savCol.addView(r)
            }
        }
        bodyCol.addView(savCard)

        // 6. Distinct Monthly History Navigation Row (Bar Chart icon + Right Chevron)
        val (histCard, histCol) = makeCard()
        (histCard.layoutParams as LinearLayout.LayoutParams).topMargin = dp(14)
        val histRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(52)
            setPadding(dp(14), dp(10), dp(12), dp(10))
            setOnClickListener { openSection(FinanceSectionActivity.SECTION_HISTORY) }
        }
        histRow.addView(ImageView(ctx).apply {
            setImageResource(R.drawable.ic_chart)
            imageTintList = ContextCompat.getColorStateList(ctx, R.color.text_secondary)
            layoutParams = LinearLayout.LayoutParams(dp(18), dp(18)).apply { marginEnd = dp(12) }
        })
        histRow.addView(TextView(ctx).apply {
            text = "Monthly History"
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(ctx, R.color.text_primary))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        histRow.addView(ImageView(ctx).apply {
            setImageResource(R.drawable.ic_chevron_right)
            imageTintList = ContextCompat.getColorStateList(ctx, R.color.text_muted)
            layoutParams = LinearLayout.LayoutParams(dp(18), dp(18))
        })
        histCol.addView(histRow)
        bodyCol.addView(histCard)
    }

    private fun addSectionHeader(title: String, actionText: String?, onAction: () -> Unit) {
        val ctx = requireContext()
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(16), 0, dp(6))
            setOnClickListener { onAction() }
        }
        row.addView(TextView(ctx).apply {
            text = title
            textSize = 14.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(ctx, R.color.text_primary))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        if (!actionText.isNullOrBlank()) {
            row.addView(TextView(ctx).apply {
                text = actionText
                textSize = 12.5f
                setTypeface(null, Typeface.BOLD)
                setTextColor(ContextCompat.getColor(ctx, R.color.accent_link))
                setPadding(dp(8), dp(4), dp(2), dp(4))
            })
        }
        bodyCol.addView(row)
    }

    private fun makeCard(): Pair<MaterialCardView, LinearLayout> {
        val ctx = requireContext()
        val card = MaterialCardView(ctx).apply {
            radius = dp(12).toFloat()
            cardElevation = 0f
            strokeWidth = dp(1)
            strokeColor = ContextCompat.getColor(ctx, R.color.border_default)
            setCardBackgroundColor(ContextCompat.getColor(ctx, R.color.bg_card))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        card.addView(col)
        return card to col
    }

    private fun addDivider(parent: LinearLayout) {
        parent.addView(View(requireContext()).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1))
            setBackgroundColor(ContextCompat.getColor(requireContext(), R.color.divider_subtle))
        })
    }

    private fun dp(v: Int): Int = UiHelpers.dp(requireContext(), v)
}
