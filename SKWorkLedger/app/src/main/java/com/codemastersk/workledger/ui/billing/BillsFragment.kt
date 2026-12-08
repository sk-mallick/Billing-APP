package com.codemastersk.workledger.ui.billing

import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.codemastersk.workledger.R
import com.codemastersk.workledger.WorkLedgerApp
import com.codemastersk.workledger.data.entity.BillStatus
import com.codemastersk.workledger.domain.BillingEngine
import com.codemastersk.workledger.export.CsvExporter
import com.codemastersk.workledger.pdf.InvoicePdfGenerator
import com.codemastersk.workledger.ui.ContextMenuAction
import com.codemastersk.workledger.ui.UiHelpers
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.card.MaterialCardView
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.progressindicator.LinearProgressIndicator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Calendar

class BillsFragment : Fragment() {

    private var selectedYear: Int? = null // null = all years
    private var selectedClientId: Long? = null
    private var statusFilter: String = "ALL"
    private var searchQuery: String = ""
    private var searchVisible = false

    private lateinit var filterBar: LinearLayout
    private lateinit var summaryContainer: LinearLayout
    private lateinit var listContainer: LinearLayout
    private lateinit var tvSubtitle: TextView
    private lateinit var tvEmpty: TextView
    private var etSearch: EditText? = null

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        return inflater.inflate(R.layout.fragment_list_screen, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val repo = (requireActivity().application as WorkLedgerApp).repository

        view.findViewById<TextView>(R.id.tvScreenTitle).text = "Bills"
        tvSubtitle = view.findViewById(R.id.tvScreenSubtitle)
        filterBar = view.findViewById(R.id.filterBar)
        summaryContainer = view.findViewById(R.id.summaryContainer)
        listContainer = view.findViewById(R.id.listContainer)
        tvEmpty = view.findViewById(R.id.tvEmptyState)

        // Search icon toggle
        val btnSearch = view.findViewById<ImageButton>(R.id.btnHeaderSearch)
        btnSearch.visibility = View.VISIBLE
        btnSearch.setOnClickListener {
            searchVisible = !searchVisible
            etSearch?.visibility = if (searchVisible) View.VISIBLE else View.GONE
            if (!searchVisible) {
                etSearch?.setText("")
                searchQuery = ""
                refresh()
            }
        }

        // Filter icon (Client / Year filter sheet)
        val btnFilter = view.findViewById<ImageButton>(R.id.btnHeaderFilter)
        btnFilter.visibility = View.VISIBLE
        btnFilter.setOnClickListener { showFilterSheet() }

        // Overflow (Export Annual PDF / CSV)
        val btnOverflow = view.findViewById<ImageButton>(R.id.btnHeaderOverflow)
        btnOverflow.visibility = View.VISIBLE
        btnOverflow.setOnClickListener { anchor ->
            val y = selectedYear ?: Calendar.getInstance().get(Calendar.YEAR)
            PopupMenu(requireContext(), anchor).apply {
                menu.add(0, 1, 0, "Export $y Annual PDF")
                menu.add(0, 2, 1, "Export $y Annual CSV")
                setOnMenuItemClickListener { item ->
                    if (item.itemId == 1) exportAnnualPdf(y) else exportAnnualCsv(y)
                    true
                }
                show()
            }
        }

        // Add icon
        view.findViewById<ImageButton>(R.id.btnHeaderAdd).setOnClickListener {
            val cal = Calendar.getInstance()
            UiHelpers.showCreateBillDialog(
                requireContext(), viewLifecycleOwner.lifecycleScope, repo,
                cal.get(Calendar.MONTH) + 1, cal.get(Calendar.YEAR)
            ) { billId ->
                startActivity(Intent(requireContext(), BillEditorActivity::class.java).putExtra("bill_id", billId))
            }
        }

        // Search box (hidden until search icon tapped) + compact status chips
        filterBar.visibility = View.VISIBLE
        val searchBox = EditText(requireContext()).apply {
            hint = "Search client, month or invoice #..."
            textSize = 14f
            minHeight = UiHelpers.dp(requireContext(), 44)
            visibility = View.GONE
            setTextColor(ContextCompat.getColor(requireContext(), R.color.text_primary))
            setHintTextColor(ContextCompat.getColor(requireContext(), R.color.text_placeholder))
            background = ContextCompat.getDrawable(requireContext(), R.drawable.bg_box_outline)
            setPadding(UiHelpers.dp(requireContext(), 12), UiHelpers.dp(requireContext(), 8), UiHelpers.dp(requireContext(), 12), UiHelpers.dp(requireContext(), 8))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = UiHelpers.dp(requireContext(), 8)
            }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
                override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    searchQuery = s?.toString().orEmpty()
                    refresh()
                }
            })
        }
        etSearch = searchBox
        filterBar.addView(searchBox)

        val chipScroll = HorizontalScrollView(requireContext()).apply { isHorizontalScrollBarEnabled = false }
        val chipGroup = ChipGroup(requireContext()).apply {
            isSingleSelection = true
            isSelectionRequired = true
            isSingleLine = true
        }
        val chips = listOf(
            "ALL" to "All",
            BillStatus.UNPAID to "Unpaid",
            BillStatus.PARTIALLY_PAID to "Partial",
            BillStatus.PAID to "Paid",
            BillStatus.DRAFT to "Draft"
        )
        chips.forEachIndexed { idx, (code, label) ->
            chipGroup.addView(Chip(requireContext()).apply {
                id = View.generateViewId()
                text = label
                isCheckable = true
                isChecked = idx == 0
                setOnClickListener {
                    statusFilter = code
                    refresh()
                }
            })
        }
        chipScroll.addView(chipGroup)
        filterBar.addView(chipScroll)

        repo.observeAllBills().observe(viewLifecycleOwner) { refresh() }
        repo.observeAllPayments().observe(viewLifecycleOwner) { refresh() }
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun showFilterSheet() {
        val repo = (requireActivity().application as WorkLedgerApp).repository
        viewLifecycleOwner.lifecycleScope.launch {
            val clients = repo.getAllClients(includeArchived = true)
            withContext(Dispatchers.Main) {
                val (sheet, content, _) = UiHelpers.createExpandedBottomSheet(requireContext(), "Filter Bills")

                val clientLabels = listOf("All Clients") + clients.map { it.name }
                val cIdx = selectedClientId?.let { id -> clients.indexOfFirst { it.id == id } + 1 } ?: 0
                val selClient = UiHelpers.addStyledSelector(requireContext(), content, "Client", clientLabels, cIdx.coerceAtLeast(0))

                val curY = Calendar.getInstance().get(Calendar.YEAR)
                val years = ((curY - 3)..(curY + 1)).toList().reversed()
                val yearLabels = listOf("All Years") + years.map { it.toString() }
                val yIdx = selectedYear?.let { y -> years.indexOf(y) + 1 } ?: 0
                val selYear = UiHelpers.addStyledSelector(requireContext(), content, "Year", yearLabels, yIdx.coerceAtLeast(0))

                val statusCodes = listOf("ALL", BillStatus.UNPAID, BillStatus.PARTIALLY_PAID, BillStatus.PAID, BillStatus.DRAFT, BillStatus.CANCELLED)
                val statusLabels = listOf("All Statuses", "Unpaid", "Partially Paid", "Paid", "Draft", "Cancelled")
                val sIdx = statusCodes.indexOf(statusFilter).coerceAtLeast(0)
                val selStatus = UiHelpers.addStyledSelector(requireContext(), content, "Status", statusLabels, sIdx)

                UiHelpers.addPrimarySheetButton(requireContext(), content, "Apply Filters") {
                    selectedClientId = if (selClient.selectedIndex == 0) null else clients[selClient.selectedIndex - 1].id
                    selectedYear = if (selYear.selectedIndex == 0) null else years[selYear.selectedIndex - 1]
                    statusFilter = statusCodes[selStatus.selectedIndex]
                    sheet.dismiss()
                    refresh()
                }
                sheet.show()
            }
        }
    }

    private fun refresh() {
        if (!isAdded) return
        val repo = (requireActivity().application as WorkLedgerApp).repository
        viewLifecycleOwner.lifecycleScope.launch {
            val sym = repo.getSettings().currencySymbol.ifBlank { "₹" }
            val bills = repo.getBillsWithDetails(
                clientId = selectedClientId,
                year = selectedYear,
                status = statusFilter,
                query = searchQuery
            )

            withContext(Dispatchers.Main) {
                if (!isAdded) return@withContext
                val filterDesc = buildString {
                    append("${bills.size} ")
                    append(if (bills.size == 1) "invoice" else "invoices")
                    if (selectedYear != null) append(" • $selectedYear")
                }
                tvSubtitle.text = filterDesc

                listContainer.removeAllViews()
                tvEmpty.visibility = View.GONE
                if (bills.isEmpty()) {
                    val hasFilters = selectedClientId != null || selectedYear != null || statusFilter != "ALL" || searchQuery.isNotBlank()
                    val emptyBox = LinearLayout(requireContext()).apply {
                        orientation = LinearLayout.VERTICAL
                        gravity = Gravity.CENTER_HORIZONTAL
                        setPadding(UiHelpers.dp(requireContext(), 20), UiHelpers.dp(requireContext(), 48), UiHelpers.dp(requireContext(), 20), UiHelpers.dp(requireContext(), 24))
                    }
                    val msg = when {
                        searchQuery.isNotBlank() -> "No bills match \"$searchQuery\""
                        statusFilter != "ALL" -> "No ${BillStatus.displayLabel(statusFilter).lowercase()} bills found"
                        selectedYear != null -> "No bills recorded in $selectedYear"
                        else -> "No monthly bills yet"
                    }
                    emptyBox.addView(TextView(requireContext()).apply {
                        text = msg
                        textSize = 15f
                        setTypeface(null, android.graphics.Typeface.BOLD)
                        setTextColor(ContextCompat.getColor(requireContext(), R.color.text_primary))
                    })
                    emptyBox.addView(TextView(requireContext()).apply {
                        text = if (hasFilters) "Try adjusting or clearing your active filters." else "Tap + in the top right to create your first monthly bill."
                        textSize = 13f
                        setTextColor(ContextCompat.getColor(requireContext(), R.color.text_secondary))
                        setPadding(0, UiHelpers.dp(requireContext(), 4), 0, UiHelpers.dp(requireContext(), 12))
                    })
                    if (hasFilters) {
                        emptyBox.addView(com.google.android.material.button.MaterialButton(requireContext(), null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
                            text = "Clear Filters"
                            isAllCaps = false
                            setOnClickListener {
                                selectedClientId = null
                                selectedYear = null
                                statusFilter = "ALL"
                                searchQuery = ""
                                etSearch?.setText("")
                                refresh()
                            }
                        })
                    }
                    listContainer.addView(emptyBox)
                    return@withContext
                }

                val card = MaterialCardView(requireContext(), null, com.google.android.material.R.attr.materialCardViewOutlinedStyle).apply {
                    radius = UiHelpers.dp(requireContext(), 12).toFloat()
                    cardElevation = 0f
                    strokeWidth = UiHelpers.dp(requireContext(), 1)
                    strokeColor = ContextCompat.getColor(requireContext(), R.color.border_default)
                    setCardBackgroundColor(ContextCompat.getColor(requireContext(), R.color.bg_surface_primary))
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                }
                val col = LinearLayout(requireContext()).apply { orientation = LinearLayout.VERTICAL }
                card.addView(col)

                bills.forEachIndexed { idx, b ->
                    if (idx > 0) {
                        col.addView(View(requireContext()).apply {
                            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, UiHelpers.dp(requireContext(), 1))
                            setBackgroundColor(ContextCompat.getColor(requireContext(), R.color.divider_subtle))
                        })
                    }
                    val row = LinearLayout(requireContext()).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        minimumHeight = UiHelpers.dp(requireContext(), 66)
                        setPadding(UiHelpers.dp(requireContext(), 14), UiHelpers.dp(requireContext(), 12), UiHelpers.dp(requireContext(), 12), UiHelpers.dp(requireContext(), 12))
                        setOnClickListener {
                            startActivity(Intent(requireContext(), BillEditorActivity::class.java).putExtra("bill_id", b.bill.id))
                        }
                    }

                    val left = LinearLayout(requireContext()).apply {
                        orientation = LinearLayout.VERTICAL
                        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                            marginEnd = UiHelpers.dp(requireContext(), 10)
                        }
                    }
                    left.addView(TextView(requireContext()).apply {
                        text = b.client.name
                        textSize = 15f
                        setTypeface(null, android.graphics.Typeface.BOLD)
                        setTextColor(ContextCompat.getColor(requireContext(), R.color.text_primary))
                    })
                    left.addView(TextView(requireContext()).apply {
                        text = "${BillingEngine.periodLabel(b.bill.billingMonth, b.bill.billingYear)} • ${b.bill.invoiceNumber}"
                        textSize = 12f
                        setTextColor(ContextCompat.getColor(requireContext(), R.color.text_secondary))
                    })
                    if (b.bill.status == BillStatus.PARTIALLY_PAID && b.bill.totalAmountPaise > 0L) {
                        val pct = ((b.allocatedPaymentsPaise * 100L) / b.bill.totalAmountPaise).toInt().coerceIn(0, 100)
                        left.addView(LinearProgressIndicator(requireContext()).apply {
                            max = 100
                            progress = pct
                            trackThickness = UiHelpers.dp(requireContext(), 4)
                            trackCornerRadius = UiHelpers.dp(requireContext(), 2)
                            setIndicatorColor(ContextCompat.getColor(requireContext(), R.color.accent_success))
                            trackColor = ContextCompat.getColor(requireContext(), R.color.progress_track)
                            layoutParams = LinearLayout.LayoutParams(UiHelpers.dp(requireContext(), 90), ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                                topMargin = UiHelpers.dp(requireContext(), 6)
                            }
                        })
                    }

                    val right = LinearLayout(requireContext()).apply {
                        orientation = LinearLayout.VERTICAL
                        gravity = Gravity.END
                        setPadding(0, 0, UiHelpers.dp(requireContext(), 6), 0)
                    }
                    right.addView(TextView(requireContext()).apply {
                        text = BillingEngine.formatCurrency(b.bill.totalAmountPaise, sym)
                        textSize = 15f
                        setTypeface(null, android.graphics.Typeface.BOLD)
                        setTextColor(ContextCompat.getColor(requireContext(), R.color.text_primary))
                    })
                    right.addView(TextView(requireContext()).apply {
                        text = BillStatus.displayLabel(b.bill.status)
                        textSize = 11.5f
                        setTextColor(ContextCompat.getColor(requireContext(), UiHelpers.statusTextColorRes(b.bill.status)))
                    })

                    row.addView(left)
                    row.addView(right)
                    row.addView(ImageView(requireContext()).apply {
                        setImageResource(R.drawable.ic_chevron_right)
                        imageTintList = ContextCompat.getColorStateList(requireContext(), R.color.text_muted)
                        layoutParams = LinearLayout.LayoutParams(UiHelpers.dp(requireContext(), 18), UiHelpers.dp(requireContext(), 18))
                    })

                    val periodLabel = BillingEngine.periodLabel(b.bill.billingMonth, b.bill.billingYear)
                    UiHelpers.attachLongPressMenu(row, requireContext(), b.client.name, "$periodLabel • ${b.bill.invoiceNumber}") {
                        if (b.bill.status == BillStatus.DRAFT) {
                            listOf(
                                ContextMenuAction(R.drawable.ic_edit, "Continue editing") {
                                    startActivity(Intent(requireContext(), BillEditorActivity::class.java).putExtra("bill_id", b.bill.id))
                                },
                                ContextMenuAction(R.drawable.ic_pdf, "Preview invoice") {
                                    startActivity(Intent(requireContext(), InvoicePreviewActivity::class.java).putExtra("bill_id", b.bill.id))
                                },
                                ContextMenuAction(R.drawable.ic_calendar, "Copy to another month") {
                                    UiHelpers.showMonthYearPickerSheet(
                                        requireContext(),
                                        initialMonth = b.bill.billingMonth,
                                        initialYear = b.bill.billingYear,
                                        title = "Copy Recurring Services to Month"
                                    ) { m, y ->
                                        viewLifecycleOwner.lifecycleScope.launch {
                                            val newId = repo.createOrOpenBillForPeriod(b.client.id, m, y, supplementary = false, copyPreviousMonth = true)
                                            withContext(Dispatchers.Main) {
                                                startActivity(Intent(requireContext(), BillEditorActivity::class.java).putExtra("bill_id", newId))
                                            }
                                        }
                                    }
                                },
                                ContextMenuAction(R.drawable.ic_close, "Delete draft", destructive = true) {
                                    MaterialAlertDialogBuilder(requireContext())
                                        .setTitle("Delete Draft Bill?")
                                        .setMessage("Permanently remove the draft bill for ${b.client.name} ($periodLabel)?")
                                        .setNegativeButton("Cancel", null)
                                        .setPositiveButton("Delete") { _, _ ->
                                            viewLifecycleOwner.lifecycleScope.launch {
                                                repo.deleteDraftBill(b.bill.id)
                                                withContext(Dispatchers.Main) { refresh() }
                                            }
                                        }.show()
                                }
                            )
                        } else {
                            buildList {
                                add(ContextMenuAction(R.drawable.ic_bills, "View invoice") {
                                    startActivity(Intent(requireContext(), BillEditorActivity::class.java).putExtra("bill_id", b.bill.id))
                                })
                                add(ContextMenuAction(R.drawable.ic_pdf, "Preview & export PDF") {
                                    startActivity(Intent(requireContext(), InvoicePreviewActivity::class.java).putExtra("bill_id", b.bill.id))
                                })
                                if (b.remainingBalancePaise > 0L && b.bill.status != BillStatus.CANCELLED) {
                                    add(ContextMenuAction(R.drawable.ic_payment_in, "Record payment") {
                                        UiHelpers.showRecordPaymentDialog(
                                            requireContext(), viewLifecycleOwner.lifecycleScope, repo,
                                            preselectedClientId = b.client.id,
                                            targetBillId = b.bill.id,
                                            suggestedAmountPaise = b.remainingBalancePaise
                                        ) { refresh() }
                                    })
                                }
                            }
                        }
                    }
                    col.addView(row)
                }
                listContainer.addView(card)
            }
        }
    }

    private fun exportAnnualPdf(year: Int) {
        val repo = (requireActivity().application as WorkLedgerApp).repository
        viewLifecycleOwner.lifecycleScope.launch {
            val summary = repo.getAnnualSummary(year)
            val settings = repo.getSettings()
            val gen = InvoicePdfGenerator(requireContext())
            val file = withContext(Dispatchers.IO) { gen.generateAnnualSummaryPdf(summary, settings) }
            withContext(Dispatchers.Main) { gen.sharePdf(file, "Annual Summary $year") }
        }
    }

    private fun exportAnnualCsv(year: Int) {
        val repo = (requireActivity().application as WorkLedgerApp).repository
        viewLifecycleOwner.lifecycleScope.launch {
            val summary = repo.getAnnualSummary(year)
            val file = withContext(Dispatchers.IO) { CsvExporter(requireContext()).exportAnnualSummaryCsv(summary) }
            withContext(Dispatchers.Main) {
                val uri = FileProvider.getUriForFile(requireContext(), "${requireContext().packageName}.fileprovider", file)
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/csv"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                startActivity(Intent.createChooser(intent, "Export Annual CSV"))
            }
        }
    }
}
