package com.codemastersk.workledger.ui.dashboard

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.codemastersk.workledger.R
import com.codemastersk.workledger.WorkLedgerApp
import com.codemastersk.workledger.data.entity.BillStatus
import com.codemastersk.workledger.domain.BillingEngine
import com.codemastersk.workledger.ui.UiHelpers
import com.codemastersk.workledger.ui.billing.BillEditorActivity
import com.codemastersk.workledger.ui.components.AnnualBarChartView
import com.codemastersk.workledger.ui.settings.SettingsActivity
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.progressindicator.LinearProgressIndicator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Calendar

class DashboardFragment : Fragment() {

    private var selectedMonth: Int = Calendar.getInstance().get(Calendar.MONTH) + 1
    private var selectedYear: Int = Calendar.getInstance().get(Calendar.YEAR)
    private var breakdownExpanded = false

    private lateinit var tvBusinessSubtitle: TextView
    private lateinit var tvSelectedPeriod: TextView
    private lateinit var tvTotalBilled: TextView
    private lateinit var progressPayments: LinearProgressIndicator
    private lateinit var tvReceived: TextView
    private lateinit var tvOutstanding: TextView
    private lateinit var tvServiceIncome: TextView
    private lateinit var tvReimbursable: TextView
    private lateinit var tvToggleBreakdown: TextView
    private lateinit var breakdownContainer: LinearLayout
    private lateinit var clientOverviewContainer: LinearLayout
    private lateinit var tvAnnualTitle: TextView
    private lateinit var annualChart: AnnualBarChartView
    private lateinit var tvAnnualBilled: TextView
    private lateinit var tvAnnualReceived: TextView
    private lateinit var tvAnnualPending: TextView

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        return inflater.inflate(R.layout.fragment_dashboard, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        tvBusinessSubtitle = view.findViewById(R.id.tvBusinessSubtitle)
        tvSelectedPeriod = view.findViewById(R.id.tvSelectedPeriod)
        tvTotalBilled = view.findViewById(R.id.tvTotalBilled)
        progressPayments = view.findViewById(R.id.progressPayments)
        tvReceived = view.findViewById(R.id.tvReceived)
        tvOutstanding = view.findViewById(R.id.tvOutstanding)
        tvServiceIncome = view.findViewById(R.id.tvServiceIncome)
        tvReimbursable = view.findViewById(R.id.tvReimbursable)
        tvToggleBreakdown = view.findViewById(R.id.tvToggleBreakdown)
        breakdownContainer = view.findViewById(R.id.breakdownContainer)
        clientOverviewContainer = view.findViewById(R.id.clientOverviewContainer)
        tvAnnualTitle = view.findViewById(R.id.tvAnnualTitle)
        annualChart = view.findViewById(R.id.annualChart)
        tvAnnualBilled = view.findViewById(R.id.tvAnnualBilled)
        tvAnnualReceived = view.findViewById(R.id.tvAnnualReceived)
        tvAnnualPending = view.findViewById(R.id.tvAnnualPending)

        val repo = (requireActivity().application as WorkLedgerApp).repository

        view.findViewById<View>(R.id.btnSettings).setOnClickListener {
            startActivity(Intent(requireContext(), SettingsActivity::class.java))
        }

        view.findViewById<View>(R.id.btnPrevMonth).setOnClickListener {
            selectedMonth--
            if (selectedMonth < 1) { selectedMonth = 12; selectedYear-- }
            refreshDashboard()
        }
        view.findViewById<View>(R.id.btnNextMonth).setOnClickListener {
            selectedMonth++
            if (selectedMonth > 12) { selectedMonth = 1; selectedYear++ }
            refreshDashboard()
        }
        tvSelectedPeriod.setOnClickListener { showMonthYearPicker() }

        tvToggleBreakdown.setOnClickListener {
            breakdownExpanded = !breakdownExpanded
            breakdownContainer.visibility = if (breakdownExpanded) View.VISIBLE else View.GONE
            tvToggleBreakdown.text = if (breakdownExpanded) "Hide breakdown" else "Show breakdown"
        }

        view.findViewById<View>(R.id.btnCreateBill).setOnClickListener {
            UiHelpers.showCreateBillDialog(
                requireContext(), viewLifecycleOwner.lifecycleScope, repo,
                selectedMonth, selectedYear
            ) { billId -> openBillEditor(billId) }
        }

        repo.observeAllBills().observe(viewLifecycleOwner) { refreshDashboard() }
        repo.observeAllPayments().observe(viewLifecycleOwner) { refreshDashboard() }
        repo.observeActiveClients().observe(viewLifecycleOwner) { refreshDashboard() }
        repo.observeSettings().observe(viewLifecycleOwner) { s ->
            if (s != null) tvBusinessSubtitle.text = s.businessName.ifBlank { "Code Master SK" }
        }
    }

    override fun onResume() {
        super.onResume()
        refreshDashboard()
    }

    private fun showMonthYearPicker() {
        UiHelpers.showMonthYearPickerSheet(
            requireContext(), selectedMonth, selectedYear, "Select Billing Month"
        ) { m, y ->
            selectedMonth = m
            selectedYear = y
            refreshDashboard()
        }
    }

    private fun refreshDashboard() {
        if (!isAdded) return
        val repo = (requireActivity().application as WorkLedgerApp).repository
        tvSelectedPeriod.text = BillingEngine.periodLabel(selectedMonth, selectedYear)
        tvAnnualTitle.text = "Annual Overview ($selectedYear)"

        viewLifecycleOwner.lifecycleScope.launch {
            val settings = repo.getSettings()
            val sym = settings.currencySymbol.ifBlank { "₹" }
            val summary = repo.getDashboardSummary(selectedMonth, selectedYear)
            val annual = repo.getAnnualSummary(selectedYear)

            withContext(Dispatchers.Main) {
                if (!isAdded) return@withContext
                tvBusinessSubtitle.text = settings.businessName.ifBlank { "Code Master SK" }
                tvTotalBilled.text = BillingEngine.formatCurrency(summary.totalMonthlyBillingPaise, sym)
                tvReceived.text = BillingEngine.formatCurrency(summary.totalPaymentsReceivedPaise, sym)
                // Show current month due on the main card; previous dues live clearly in Breakdown!
                tvOutstanding.text = BillingEngine.formatCurrency(summary.currentMonthDuePaise, sym)
                tvServiceIncome.text = BillingEngine.formatCurrency(
                    summary.totalServiceIncomePaise + summary.totalProjectIncomePaise, sym
                )
                tvReimbursable.text = BillingEngine.formatCurrency(summary.totalReimbursableExpensesPaise, sym)

                view?.findViewById<View>(R.id.rowPreviousDues)?.visibility =
                    if (summary.previousDuesPaise > 0L) View.VISIBLE else View.GONE
                view?.findViewById<TextView>(R.id.tvPreviousDues)?.text =
                    BillingEngine.formatCurrency(summary.previousDuesPaise, sym)

                view?.findViewById<View>(R.id.rowCashInMonth)?.visibility =
                    if (summary.cashReceivedInMonthPaise > 0L && summary.cashReceivedInMonthPaise != summary.totalPaymentsReceivedPaise)
                        View.VISIBLE else View.GONE
                view?.findViewById<TextView>(R.id.tvCashInMonth)?.text =
                    BillingEngine.formatCurrency(summary.cashReceivedInMonthPaise, sym)

                if (!breakdownExpanded) {
                    tvToggleBreakdown.text = if (summary.previousDuesPaise > 0L)
                        "Show breakdown  •  Prev dues ${BillingEngine.formatCurrency(summary.previousDuesPaise, sym)}"
                    else "Show breakdown"
                }

                // Zero-safe payment progress strictly against selected month's issued bills
                val pct = if (summary.totalMonthlyBillingPaise > 0L) {
                    ((summary.totalPaymentsReceivedPaise * 100L) / summary.totalMonthlyBillingPaise)
                        .toInt().coerceIn(0, 100)
                } else 0
                progressPayments.setProgressCompat(pct, true)

                // Compact client rows with muted per-client avatars
                clientOverviewContainer.removeAllViews()
                val inflater = LayoutInflater.from(requireContext())
                summary.clientOverviews.forEachIndexed { idx, row ->
                    if (idx > 0) {
                        clientOverviewContainer.addView(View(requireContext()).apply {
                            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, UiHelpers.dp(requireContext(), 1))
                            setBackgroundColor(ContextCompat.getColor(requireContext(), R.color.divider_subtle))
                        })
                    }
                    val itemView = inflater.inflate(R.layout.item_client_overview, clientOverviewContainer, false)
                    UiHelpers.styleClientAvatar(
                        itemView.findViewById(R.id.tvAvatar),
                        row.client.id, row.client.initials, row.client.name
                    )
                    itemView.findViewById<TextView>(R.id.tvClientName).text = row.client.name

                    val tvStatus = itemView.findViewById<TextView>(R.id.tvStatusLabel)
                    val tvAmt = itemView.findViewById<TextView>(R.id.tvBillAmount)
                    val miniProg = itemView.findViewById<LinearProgressIndicator>(R.id.miniProgress)

                    if (row.billId == null) {
                        tvStatus.text = if (row.previousOutstandingPaise > 0L)
                            "Not billed • Prev due ${BillingEngine.formatCurrency(row.previousOutstandingPaise, sym)}"
                        else "Not billed"
                        tvStatus.setTextColor(ContextCompat.getColor(requireContext(), R.color.text_muted))
                        tvAmt.text = "—"
                        tvAmt.setTextColor(ContextCompat.getColor(requireContext(), R.color.text_muted))
                        miniProg.visibility = View.GONE
                    } else {
                        tvStatus.text = BillStatus.displayLabel(row.status)
                        tvStatus.setTextColor(ContextCompat.getColor(requireContext(), UiHelpers.statusTextColorRes(row.status)))
                        tvAmt.text = BillingEngine.formatCurrency(row.billAmountPaise, sym)
                        tvAmt.setTextColor(ContextCompat.getColor(requireContext(), R.color.text_primary))

                        if (row.status != BillStatus.DRAFT && row.billAmountPaise > 0L) {
                            val cPct = ((row.receivedPaise * 100L) / row.billAmountPaise).toInt().coerceIn(0, 100)
                            miniProg.visibility = View.VISIBLE
                            miniProg.progress = cPct
                        } else {
                            miniProg.visibility = View.GONE
                        }
                    }

                    itemView.setOnClickListener {
                        if (row.billId != null) {
                            openBillEditor(row.billId)
                        } else {
                            UiHelpers.showCreateBillDialog(
                                requireContext(), viewLifecycleOwner.lifecycleScope, repo,
                                selectedMonth, selectedYear, row.client.id
                            ) { billId -> openBillEditor(billId) }
                        }
                    }
                    clientOverviewContainer.addView(itemView)
                }

                // Annual Canvas chart (compact empty state when no issued bills exist for the year)
                val hasAnnualData = annual.totalBilledPaise > 0L
                view?.findViewById<View>(R.id.tvAnnualEmpty)?.visibility = if (hasAnnualData) View.GONE else View.VISIBLE
                view?.findViewById<View>(R.id.annualChartBlock)?.visibility = if (hasAnnualData) View.VISIBLE else View.GONE
                view?.findViewById<View>(R.id.tvAnnualLegend)?.visibility = if (hasAnnualData) View.VISIBLE else View.GONE
                if (hasAnnualData) {
                    annualChart.setData(annual.months)
                    tvAnnualBilled.text = BillingEngine.formatCurrency(annual.totalBilledPaise, sym)
                    tvAnnualReceived.text = BillingEngine.formatCurrency(annual.totalPaymentsReceivedPaise, sym)
                    tvAnnualPending.text = BillingEngine.formatCurrency(annual.totalOutstandingPaise, sym)
                }
            }
        }
    }

    private fun openBillEditor(billId: Long) {
        startActivity(Intent(requireContext(), BillEditorActivity::class.java).putExtra("bill_id", billId))
    }
}
