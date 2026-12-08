package com.codemastersk.workledger.ui.billing

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import com.codemastersk.workledger.R
import com.codemastersk.workledger.WorkLedgerApp
import com.codemastersk.workledger.data.entity.*
import com.codemastersk.workledger.data.model.BillWithDetails
import com.codemastersk.workledger.domain.BillingEngine
import com.codemastersk.workledger.domain.InvoiceDisplayHelper
import com.codemastersk.workledger.pdf.InvoicePdfGenerator
import com.codemastersk.workledger.ui.ContextMenuAction
import com.codemastersk.workledger.ui.UiHelpers
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.google.android.material.snackbar.Snackbar
import com.google.android.material.textfield.TextInputEditText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class BillEditorActivity : AppCompatActivity() {

    private var billId: Long = 0L
    private var details: BillWithDetails? = null
    private var hasPreviousBill = false
    private var currencySymbol: String = "₹"

    // Unified list: Services (includes Fixed Project items) + Expenses
    private val serviceItems = mutableListOf<BillItemEntity>()
    private val expenseItems = mutableListOf<ExpenseItemEntity>()
    private val expandedServiceIndices = mutableSetOf<Int>()
    private var multiSelectMode = false
    private val selectedServiceIndices = mutableSetOf<Int>()
    private val selectedExpenseIndices = mutableSetOf<Int>()

    private lateinit var tvTitle: TextView
    private lateinit var tvSubtitle: TextView
    private lateinit var tvSaveStatus: TextView
    private lateinit var tvStatusPill: TextView
    private lateinit var finalizedHeaderCard: MaterialCardView
    private lateinit var emptyBillState: LinearLayout
    private lateinit var servicesSection: LinearLayout
    private lateinit var expensesSection: LinearLayout
    private lateinit var paymentHistorySection: LinearLayout
    private lateinit var serviceRowsContainer: LinearLayout
    private lateinit var expenseRowsContainer: LinearLayout
    private lateinit var paymentHistoryContainer: LinearLayout
    private lateinit var btnAddItem: MaterialButton
    private lateinit var tvToggleAdditional: TextView
    private lateinit var additionalOptionsCard: MaterialCardView
    private lateinit var etDiscount: TextInputEditText
    private lateinit var etAdjustment: TextInputEditText
    private lateinit var etTax: TextInputEditText
    private lateinit var etPublicNotes: TextInputEditText
    private lateinit var etInternalNotes: TextInputEditText
    private lateinit var stickyDraftFooter: LinearLayout
    private lateinit var tvSummaryBreakdown: TextView
    private lateinit var tvCurrentMonthTotal: TextView
    private lateinit var tvPreviousDueNote: TextView

    private var pendingExpenseIndexForReceipt: Int = -1
    private var autoSaveJob: Job? = null
    private var suppressWatchers = false
    private var draftIssueDateMillis: Long? = null
    private var draftDueDateMillis: Long? = null

    private val pickReceiptLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null || pendingExpenseIndexForReceipt !in expenseItems.indices) return@registerForActivityResult
        val idx = pendingExpenseIndexForReceipt
        val repo = (application as WorkLedgerApp).repository
        lifecycleScope.launch {
            val mime = contentResolver.getType(uri) ?: "application/octet-stream"
            val name = uri.lastPathSegment?.substringAfterLast('/') ?: "receipt"
            val saved = repo.saveAttachmentFromUri(uri, name, mime)
            expenseItems[idx] = expenseItems[idx].copy(receiptAttachmentId = saved.id)
            withContext(Dispatchers.Main) {
                Toast.makeText(this@BillEditorActivity, "Receipt attached", Toast.LENGTH_SHORT).show()
                renderAllSections()
                scheduleAutoSave()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_bill_editor)

        val root = findViewById<View>(R.id.rootBillEditor)
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        billId = intent.getLongExtra("bill_id", 0L)
        if (billId == 0L) { finish(); return }

        tvTitle = findViewById(R.id.tvEditorTitle)
        tvSubtitle = findViewById(R.id.tvEditorSubtitle)
        tvSaveStatus = findViewById(R.id.tvSaveStatus)
        tvStatusPill = findViewById(R.id.tvBillStatusPill)
        finalizedHeaderCard = findViewById(R.id.finalizedHeaderCard)
        emptyBillState = findViewById(R.id.emptyBillState)
        servicesSection = findViewById(R.id.servicesSection)
        expensesSection = findViewById(R.id.expensesSection)
        paymentHistorySection = findViewById(R.id.paymentHistorySection)
        serviceRowsContainer = findViewById(R.id.serviceRowsContainer)
        expenseRowsContainer = findViewById(R.id.expenseRowsContainer)
        paymentHistoryContainer = findViewById(R.id.paymentHistoryContainer)
        btnAddItem = findViewById(R.id.btnAddItem)
        tvToggleAdditional = findViewById(R.id.tvToggleAdditional)
        additionalOptionsCard = findViewById(R.id.additionalOptionsCard)
        etDiscount = findViewById(R.id.etDiscount)
        etAdjustment = findViewById(R.id.etAdjustment)
        etTax = findViewById(R.id.etTax)
        etPublicNotes = findViewById(R.id.etPublicNotes)
        etInternalNotes = findViewById(R.id.etInternalNotes)
        stickyDraftFooter = findViewById(R.id.stickyDraftFooter)
        tvSummaryBreakdown = findViewById(R.id.tvSummaryBreakdown)
        tvCurrentMonthTotal = findViewById(R.id.tvCurrentMonthTotal)
        tvPreviousDueNote = findViewById(R.id.tvPreviousDueNote)

        findViewById<ImageButton>(R.id.btnBack).setOnClickListener {
            saveNowIfEditable { finish() }
        }
        findViewById<ImageButton>(R.id.btnOverflow).setOnClickListener { showHeaderOverflow(it) }

        val watcher = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                if (!suppressWatchers) {
                    updateAdditionalToggleLabel()
                    updateLiveSummary()
                    scheduleAutoSave()
                }
            }
        }
        etDiscount.addTextChangedListener(watcher)
        etAdjustment.addTextChangedListener(watcher)
        etTax.addTextChangedListener(watcher)
        etPublicNotes.addTextChangedListener(watcher)
        etInternalNotes.addTextChangedListener(watcher)

        tvToggleAdditional.setOnClickListener {
            val open = additionalOptionsCard.visibility == View.VISIBLE
            additionalOptionsCard.visibility = if (open) View.GONE else View.VISIBLE
            updateAdditionalToggleLabel()
        }

        val tvIssueBtn = findViewById<TextView>(R.id.tvIssueDateBtn)
        val tvDueBtn = findViewById<TextView>(R.id.tvDueDateBtn)
        tvIssueBtn.setOnClickListener {
            if (!isEditable()) return@setOnClickListener
            val cal = java.util.Calendar.getInstance().apply {
                if (draftIssueDateMillis != null) timeInMillis = draftIssueDateMillis!!
            }
            val dlg = android.app.DatePickerDialog(this, { _, y, m, d ->
                cal.set(y, m, d, 12, 0, 0)
                draftIssueDateMillis = cal.timeInMillis
                tvIssueBtn.text = "Issue: ${UiHelpers.formatDate(draftIssueDateMillis)}"
                updateAdditionalToggleLabel()
                scheduleAutoSave()
            }, cal.get(java.util.Calendar.YEAR), cal.get(java.util.Calendar.MONTH), cal.get(java.util.Calendar.DAY_OF_MONTH))
            dlg.datePicker.maxDate = System.currentTimeMillis()
            dlg.show()
        }
        tvDueBtn.setOnClickListener {
            if (!isEditable()) return@setOnClickListener
            val cal = java.util.Calendar.getInstance().apply {
                if (draftDueDateMillis != null) timeInMillis = draftDueDateMillis!!
            }
            android.app.DatePickerDialog(this, { _, y, m, d ->
                cal.set(y, m, d, 12, 0, 0)
                draftDueDateMillis = cal.timeInMillis
                tvDueBtn.text = "Due: ${UiHelpers.formatDate(draftDueDateMillis)}"
                updateAdditionalToggleLabel()
                scheduleAutoSave()
            }, cal.get(java.util.Calendar.YEAR), cal.get(java.util.Calendar.MONTH), cal.get(java.util.Calendar.DAY_OF_MONTH)).show()
        }

        btnAddItem.setOnClickListener { showAddItemPickerSheet() }

        findViewById<MaterialButton>(R.id.btnPreviewBill).setOnClickListener {
            saveNowIfEditable {
                startActivity(Intent(this, InvoicePreviewActivity::class.java).putExtra("bill_id", billId))
            }
        }

        // Finalized read-only actions
        findViewById<MaterialButton>(R.id.btnFinalViewPdf).setOnClickListener {
            startActivity(Intent(this, InvoicePreviewActivity::class.java).putExtra("bill_id", billId))
        }
        findViewById<MaterialButton>(R.id.btnFinalRecordPayment).setOnClickListener {
            val d = details ?: return@setOnClickListener
            val repo = (application as WorkLedgerApp).repository
            UiHelpers.showRecordPaymentDialog(
                this, lifecycleScope, repo,
                preselectedClientId = d.client.id,
                targetBillId = d.bill.id,
                suggestedAmountPaise = d.remainingBalancePaise
            ) { loadBill() }
        }
        findViewById<ImageButton>(R.id.btnFinalShare).setOnClickListener { exportPdfAction("SHARE") }
        findViewById<ImageButton>(R.id.btnFinalDownload).setOnClickListener { exportPdfAction("DOWNLOAD") }

        loadBill()
    }

    override fun onResume() {
        super.onResume()
        if (billId != 0L && details != null) loadBill()
    }

    private fun isEditable(): Boolean = details?.bill?.status == BillStatus.DRAFT

    private fun loadBill() {
        val repo = (application as WorkLedgerApp).repository
        lifecycleScope.launch {
            currencySymbol = repo.getSettings().currencySymbol.ifBlank { "₹" }
            val loaded = repo.getBillWithDetails(billId) ?: run { finish(); return@launch }
            hasPreviousBill = repo.hasPreviousBillBefore(loaded.client.id, loaded.bill.billingYear, loaded.bill.billingMonth)
            details = loaded
            draftIssueDateMillis = loaded.bill.issueDateMillis
            draftDueDateMillis = loaded.bill.dueDateMillis
            serviceItems.clear()
            serviceItems.addAll(loaded.items) // Unified: both SERVICE & PROJECT live in Services group!
            expenseItems.clear()
            expenseItems.addAll(loaded.expenses)

            withContext(Dispatchers.Main) {
                suppressWatchers = true
                tvTitle.text = loaded.client.name
                tvSubtitle.text = BillingEngine.periodLabel(loaded.bill.billingMonth, loaded.bill.billingYear)
                UiHelpers.styleStatusBadge(tvStatusPill, loaded.bill.status)

                etDiscount.setText(if (loaded.bill.discountPaise > 0L) BillingEngine.paiseToRupeesString(loaded.bill.discountPaise) else "")
                etAdjustment.setText(if (loaded.bill.adjustmentPaise != 0L) BillingEngine.paiseToRupeesString(loaded.bill.adjustmentPaise) else "")
                etTax.setText(if (loaded.bill.taxPaise > 0L) BillingEngine.paiseToRupeesString(loaded.bill.taxPaise) else "")
                etPublicNotes.setText(loaded.bill.notes)
                etInternalNotes.setText(loaded.bill.internalNotes)
                findViewById<TextView>(R.id.tvIssueDateBtn).text =
                    if (draftIssueDateMillis != null) "Issue: ${UiHelpers.formatDate(draftIssueDateMillis)}" else "Issue date: Auto"
                findViewById<TextView>(R.id.tvDueDateBtn).text =
                    if (draftDueDateMillis != null) "Due: ${UiHelpers.formatDate(draftDueDateMillis)}" else "Due date: None"

                val editable = loaded.bill.status == BillStatus.DRAFT
                tvSaveStatus.visibility = if (editable) View.VISIBLE else View.GONE
                tvSaveStatus.text = "• Saved"

                updateAdditionalToggleLabel()

                // Switch cleanly between Draft Editor vs Finalized Read-Only Invoice Detail
                finalizedHeaderCard.visibility = if (editable) View.GONE else View.VISIBLE
                btnAddItem.visibility = if (editable) View.VISIBLE else View.GONE
                tvToggleAdditional.visibility = if (editable) View.VISIBLE else View.GONE
                stickyDraftFooter.visibility = if (editable) View.VISIBLE else View.GONE

                if (!editable) {
                    additionalOptionsCard.visibility = View.GONE
                    bindFinalizedHeader(loaded)
                }

                suppressWatchers = false
                renderAllSections()
                updateLiveSummary()
            }
        }
    }

    private fun bindFinalizedHeader(d: BillWithDetails) {
        findViewById<TextView>(R.id.tvFinalInvoiceNumber).text = d.bill.invoiceNumber
        findViewById<TextView>(R.id.tvFinalHeroAmount).text = BillingEngine.formatCurrency(d.bill.totalAmountPaise, currencySymbol)
        findViewById<TextView>(R.id.tvFinalReceived).text = BillingEngine.formatCurrency(d.allocatedPaymentsPaise, currencySymbol)
        findViewById<TextView>(R.id.tvFinalRemaining).text = BillingEngine.formatCurrency(d.remainingBalancePaise, currencySymbol)

        val pct = if (d.bill.totalAmountPaise > 0L) {
            ((d.allocatedPaymentsPaise * 100L) / d.bill.totalAmountPaise).toInt().coerceIn(0, 100)
        } else 100
        findViewById<LinearProgressIndicator>(R.id.finalPaymentProgress).progress = pct

        val btnPay = findViewById<MaterialButton>(R.id.btnFinalRecordPayment)
        btnPay.visibility = if (d.remainingBalancePaise > 0L && d.bill.status != BillStatus.CANCELLED) View.VISIBLE else View.GONE
    }

    private fun updateAdditionalToggleLabel() {
        val open = additionalOptionsCard.visibility == View.VISIBLE
        if (open) {
            tvToggleAdditional.text = "− Hide additional options"
            return
        }
        var count = 0
        if (BillingEngine.rupeesToPaise(etDiscount.text?.toString()) > 0L) count++
        if (BillingEngine.rupeesToPaise(etAdjustment.text?.toString()) != 0L) count++
        if (BillingEngine.rupeesToPaise(etTax.text?.toString()) > 0L) count++
        if (!etPublicNotes.text.isNullOrBlank()) count++
        if (!etInternalNotes.text.isNullOrBlank()) count++
        if (draftIssueDateMillis != null) count++
        if (draftDueDateMillis != null) count++
        tvToggleAdditional.text = if (count > 0) "+ Additional options · $count" else "+ Additional options (dates, discount, notes)"
    }

    private fun removeServiceWithUndo(idx: Int) {
        if (idx !in serviceItems.indices) return
        val removed = serviceItems.removeAt(idx)
        expandedServiceIndices.clear()
        renderAllSections(); updateLiveSummary(); scheduleAutoSave()
        Snackbar.make(findViewById(R.id.rootBillEditor), "\"${removed.itemName}\" removed", Snackbar.LENGTH_LONG)
            .setAction("Undo") {
                val restoreIdx = idx.coerceIn(0, serviceItems.size)
                serviceItems.add(restoreIdx, removed)
                renderAllSections(); updateLiveSummary(); scheduleAutoSave()
            }.show()
    }

    private fun removeExpenseWithUndo(idx: Int) {
        if (idx !in expenseItems.indices) return
        val removed = expenseItems.removeAt(idx)
        renderAllSections(); updateLiveSummary(); scheduleAutoSave()
        Snackbar.make(findViewById(R.id.rootBillEditor), "\"${removed.itemName}\" removed", Snackbar.LENGTH_LONG)
            .setAction("Undo") {
                val restoreIdx = idx.coerceIn(0, expenseItems.size)
                expenseItems.add(restoreIdx, removed)
                renderAllSections(); updateLiveSummary(); scheduleAutoSave()
            }.show()
    }

    private fun duplicateServiceItem(item: BillItemEntity) {
        if (item.templateType == BillingTemplate.MONTHLY_PACKAGE || item.billingType == BillingType.MONTHLY_PACKAGE) {
            Toast.makeText(this, "Monthly package can only appear once per bill", Toast.LENGTH_SHORT).show()
            return
        }
        val copy = item.copy(id = 0L)
        openEditorForExistingItem(copy, -1)
    }

    private fun duplicateExpenseItem(exp: ExpenseItemEntity) {
        val copy = exp.copy(id = 0L, receiptAttachmentId = null)
        showDynamicExpenseSheet(copy, -1)
    }

    private fun exitMultiSelect() {
        multiSelectMode = false
        selectedServiceIndices.clear()
        selectedExpenseIndices.clear()
        renderAllSections()
    }

    private fun removeSelectedItemsWithUndo() {
        val removedServices = selectedServiceIndices.sortedDescending().mapNotNull { i ->
            if (i in serviceItems.indices) i to serviceItems.removeAt(i) else null
        }
        val removedExpenses = selectedExpenseIndices.sortedDescending().mapNotNull { i ->
            if (i in expenseItems.indices) i to expenseItems.removeAt(i) else null
        }
        val totalCount = removedServices.size + removedExpenses.size
        exitMultiSelect()
        if (totalCount == 0) return
        expandedServiceIndices.clear()
        updateLiveSummary(); scheduleAutoSave()
        Snackbar.make(findViewById(R.id.rootBillEditor), "$totalCount item(s) removed", Snackbar.LENGTH_LONG)
            .setAction("Undo") {
                removedServices.sortedBy { it.first }.forEach { (i, item) ->
                    serviceItems.add(i.coerceIn(0, serviceItems.size), item)
                }
                removedExpenses.sortedBy { it.first }.forEach { (i, exp) ->
                    expenseItems.add(i.coerceIn(0, expenseItems.size), exp)
                }
                renderAllSections(); updateLiveSummary(); scheduleAutoSave()
            }.show()
    }

    private fun buildMultiSelectBar(): View {
        val totalSelected = selectedServiceIndices.size + selectedExpenseIndices.size
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(ContextCompat.getColor(this@BillEditorActivity, R.color.bg_surface_secondary))
            setPadding(UiHelpers.dp(this@BillEditorActivity, 14), UiHelpers.dp(this@BillEditorActivity, 10), UiHelpers.dp(this@BillEditorActivity, 10), UiHelpers.dp(this@BillEditorActivity, 10))
        }
        bar.addView(TextView(this).apply {
            text = "$totalSelected selected"
            textSize = 14f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setTextColor(ContextCompat.getColor(this@BillEditorActivity, R.color.text_primary))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        fun addBarAction(label: String, colorRes: Int, onClick: () -> Unit) {
            bar.addView(TextView(this).apply {
                text = label
                textSize = 13f
                setTypeface(null, android.graphics.Typeface.BOLD)
                setTextColor(ContextCompat.getColor(this@BillEditorActivity, colorRes))
                setPadding(UiHelpers.dp(this@BillEditorActivity, 10), UiHelpers.dp(this@BillEditorActivity, 6), UiHelpers.dp(this@BillEditorActivity, 10), UiHelpers.dp(this@BillEditorActivity, 6))
                setOnClickListener { onClick() }
            })
        }
        addBarAction("Select All", R.color.accent_link) {
            selectedServiceIndices.clear()
            selectedExpenseIndices.clear()
            serviceItems.indices.forEach { selectedServiceIndices.add(it) }
            expenseItems.indices.forEach { selectedExpenseIndices.add(it) }
            renderAllSections()
        }
        if (totalSelected > 0) {
            addBarAction("Remove", R.color.accent_error_text) { removeSelectedItemsWithUndo() }
        }
        addBarAction("Cancel", R.color.text_secondary) { exitMultiSelect() }
        return bar
    }

    private fun renderAllSections() {
        val editable = isEditable()
        if (!editable && multiSelectMode) {
            multiSelectMode = false
            selectedServiceIndices.clear()
            selectedExpenseIndices.clear()
        }
        val hasAny = serviceItems.isNotEmpty() || expenseItems.isNotEmpty()
        emptyBillState.visibility = if (!hasAny) View.VISIBLE else View.GONE

        // Group 1: Services (includes fixed project items, custom charges & structured expandable entries)
        servicesSection.visibility = if (serviceItems.isNotEmpty() || multiSelectMode) View.VISIBLE else View.GONE
        serviceRowsContainer.removeAllViews()
        if (multiSelectMode && editable) {
            serviceRowsContainer.addView(buildMultiSelectBar())
            addDivider(serviceRowsContainer)
        }
        val gson = com.google.gson.Gson()
        serviceItems.forEachIndexed { idx, item ->
            if (idx > 0) addDivider(serviceRowsContainer)
            val isDraftEntry = BillingEngine.isUnconfirmedDraftItem(item)
            val amt = if (isDraftEntry) 0L else BillingEngine.calculateItemAmountPaise(item.billingType, item.quantity, item.ratePaise)
            val resolvedTitle = InvoiceDisplayHelper.resolveServiceTitle(item, gson)
            val sub = InvoiceDisplayHelper.resolveUiRowSubtitle(item, gson, currencySymbol)
            val expandable = hasExpandableDetails(item) && !isDraftEntry && !multiSelectMode
            val isExpanded = expandable && expandedServiceIndices.contains(idx)
            val isSelected = multiSelectMode && selectedServiceIndices.contains(idx)
            val rowView = buildExpandableServiceRow(
                item = item,
                gson = gson,
                iconRes = UiHelpers.iconForService(resolvedTitle, item.billingType),
                title = resolvedTitle,
                subtitle = sub,
                amountText = if (isDraftEntry) "Draft" else BillingEngine.formatCurrency(amt, currencySymbol),
                editable = editable && !multiSelectMode,
                expandable = expandable,
                isExpanded = isExpanded,
                onToggleExpand = {
                    if (multiSelectMode) {
                        if (!selectedServiceIndices.add(idx)) selectedServiceIndices.remove(idx)
                        renderAllSections()
                    } else if (isDraftEntry) {
                        openEditorForExistingItem(item, idx)
                    } else {
                        if (expandedServiceIndices.contains(idx)) expandedServiceIndices.remove(idx)
                        else expandedServiceIndices.add(idx)
                        renderAllSections()
                    }
                },
                onEdit = {
                    if (multiSelectMode) {
                        if (!selectedServiceIndices.add(idx)) selectedServiceIndices.remove(idx)
                        renderAllSections()
                    } else {
                        openEditorForExistingItem(item, idx)
                    }
                },
                onDuplicate = { duplicateServiceItem(item) },
                onRemove = { removeServiceWithUndo(idx) }
            )
            if (isSelected) {
                rowView.setBackgroundColor(android.graphics.Color.parseColor("#222563EB"))
            }
            if (editable && !multiSelectMode) {
                val touchTarget = (rowView as? ViewGroup)?.getChildAt(0) ?: rowView
                UiHelpers.attachLongPressMenu(touchTarget, this, item.itemName, BillingEngine.formatCurrency(amt, currencySymbol)) {
                    listOf(
                        ContextMenuAction(R.drawable.ic_edit, "Edit item") { openEditorForExistingItem(item, idx) },
                        ContextMenuAction(R.drawable.ic_bills, "Duplicate item") { duplicateServiceItem(item) },
                        ContextMenuAction(R.drawable.ic_check, "Select items") {
                            multiSelectMode = true
                            selectedServiceIndices.clear()
                            selectedExpenseIndices.clear()
                            selectedServiceIndices.add(idx)
                            renderAllSections()
                        },
                        ContextMenuAction(R.drawable.ic_close, "Remove from bill", destructive = true) { removeServiceWithUndo(idx) }
                    )
                }
            } else if (multiSelectMode) {
                val touchTarget = (rowView as? ViewGroup)?.getChildAt(0) ?: rowView
                touchTarget.setOnClickListener {
                    if (!selectedServiceIndices.add(idx)) selectedServiceIndices.remove(idx)
                    renderAllSections()
                }
            }
            serviceRowsContainer.addView(rowView)
        }

        // Group 2: Expenses (only visible when expenses exist)
        expensesSection.visibility = if (expenseItems.isNotEmpty()) View.VISIBLE else View.GONE
        expenseRowsContainer.removeAllViews()
        expenseItems.forEachIndexed { idx, exp ->
            if (idx > 0) addDivider(expenseRowsContainer)
            val amt = BillingEngine.calculateExpenseAmountPaise(exp.quantity, exp.unitPricePaise)
            val sub = buildString {
                append("${BillingEngine.formatQuantity(exp.quantity)} × ${BillingEngine.formatCurrency(exp.unitPricePaise, currencySymbol)}")
                if (!exp.isReimbursable) append(" • Non-reimbursable")
                if (exp.receiptAttachmentId != null) append(" • Receipt")
            }
            val isSelected = multiSelectMode && selectedExpenseIndices.contains(idx)
            val rowView = buildItemRow(
                iconRes = R.drawable.ic_bag,
                title = exp.itemName,
                subtitle = sub,
                amountText = BillingEngine.formatCurrency(amt, currencySymbol),
                editable = editable && !multiSelectMode,
                onEdit = {
                    if (multiSelectMode) {
                        if (!selectedExpenseIndices.add(idx)) selectedExpenseIndices.remove(idx)
                        renderAllSections()
                    } else {
                        showDynamicExpenseSheet(exp, idx)
                    }
                },
                onDuplicate = { duplicateExpenseItem(exp) },
                onRemove = { removeExpenseWithUndo(idx) }
            )
            if (isSelected) {
                rowView.setBackgroundColor(android.graphics.Color.parseColor("#222563EB"))
            }
            if (editable && !multiSelectMode) {
                UiHelpers.attachLongPressMenu(rowView, this, exp.itemName, BillingEngine.formatCurrency(amt, currencySymbol)) {
                    listOf(
                        ContextMenuAction(R.drawable.ic_edit, "Edit expense") { showDynamicExpenseSheet(exp, idx) },
                        ContextMenuAction(R.drawable.ic_bills, "Duplicate expense") { duplicateExpenseItem(exp) },
                        ContextMenuAction(R.drawable.ic_check, "Select items") {
                            multiSelectMode = true
                            selectedServiceIndices.clear()
                            selectedExpenseIndices.clear()
                            selectedExpenseIndices.add(idx)
                            renderAllSections()
                        },
                        ContextMenuAction(R.drawable.ic_close, "Remove from bill", destructive = true) { removeExpenseWithUndo(idx) }
                    )
                }
            } else if (multiSelectMode) {
                rowView.setOnClickListener {
                    if (!selectedExpenseIndices.add(idx)) selectedExpenseIndices.remove(idx)
                    renderAllSections()
                }
            }
            expenseRowsContainer.addView(rowView)
        }

        // Group 3: Invoice-Specific Allocated Payment History
        renderPaymentHistorySection()
    }

    private fun renderPaymentHistorySection() {
        val d = details
        val entries = d?.allocatedPaymentEntries.orEmpty()
        paymentHistorySection.visibility = if (entries.isNotEmpty()) View.VISIBLE else View.GONE
        paymentHistoryContainer.removeAllViews()
        if (d == null || entries.isEmpty()) return

        entries.forEachIndexed { idx, entry ->
            if (idx > 0) addDivider(paymentHistoryContainer)
            val p = entry.payment
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = UiHelpers.dp(this@BillEditorActivity, 56)
                setPadding(UiHelpers.dp(this@BillEditorActivity, 14), UiHelpers.dp(this@BillEditorActivity, 10), UiHelpers.dp(this@BillEditorActivity, 14), UiHelpers.dp(this@BillEditorActivity, 10))
                setOnClickListener { showAllocatedPaymentReceiptSheet(d, entry) }
            }
            row.addView(ImageView(this).apply {
                setImageResource(R.drawable.ic_payment_in)
                imageTintList = ContextCompat.getColorStateList(this@BillEditorActivity, R.color.accent_success)
                layoutParams = LinearLayout.LayoutParams(UiHelpers.dp(this@BillEditorActivity, 20), UiHelpers.dp(this@BillEditorActivity, 20))
            })
            val mid = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginStart = UiHelpers.dp(this@BillEditorActivity, 12)
                    marginEnd = UiHelpers.dp(this@BillEditorActivity, 8)
                }
            }
            mid.addView(TextView(this).apply {
                text = "${UiHelpers.formatDate(p.paymentDateMillis)} · ${PaymentMethod.displayLabel(p.method)}"
                textSize = 14f
                setTypeface(null, android.graphics.Typeface.BOLD)
                setTextColor(ContextCompat.getColor(this@BillEditorActivity, R.color.text_primary))
            })
            val subText = buildString {
                if (p.transactionRef.isNotBlank()) append("Ref: ${p.transactionRef}")
                if (entry.allocatedPaise != p.amountPaise) {
                    if (isNotEmpty()) append(" • ")
                    append("Allocated from ${BillingEngine.formatCurrency(p.amountPaise, currencySymbol)}")
                }
                if (isEmpty()) append("Tap to view or export receipt")
            }
            mid.addView(TextView(this).apply {
                text = subText
                textSize = 12f
                setTextColor(ContextCompat.getColor(this@BillEditorActivity, R.color.text_secondary))
            })
            row.addView(mid)
            row.addView(TextView(this).apply {
                text = "+${BillingEngine.formatCurrency(entry.allocatedPaise, currencySymbol)}"
                textSize = 14.5f
                setTypeface(null, android.graphics.Typeface.BOLD)
                setTextColor(ContextCompat.getColor(this@BillEditorActivity, R.color.accent_success))
            })
            paymentHistoryContainer.addView(row)
        }

        addDivider(paymentHistoryContainer)
        val footer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(ContextCompat.getColor(this@BillEditorActivity, R.color.bg_app))
            setPadding(UiHelpers.dp(this@BillEditorActivity, 14), UiHelpers.dp(this@BillEditorActivity, 10), UiHelpers.dp(this@BillEditorActivity, 14), UiHelpers.dp(this@BillEditorActivity, 10))
        }
        footer.addView(TextView(this).apply {
            text = "Total received: ${BillingEngine.formatCurrency(d.allocatedPaymentsPaise, currencySymbol)}"
            textSize = 12.5f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setTextColor(ContextCompat.getColor(this@BillEditorActivity, R.color.accent_success))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        footer.addView(TextView(this).apply {
            text = "Balance: ${BillingEngine.formatCurrency(d.remainingBalancePaise, currencySymbol)}"
            textSize = 12.5f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setTextColor(ContextCompat.getColor(this@BillEditorActivity, if (d.remainingBalancePaise > 0L) R.color.accent_warning else R.color.accent_success))
        })
        paymentHistoryContainer.addView(footer)
    }

    private fun showAllocatedPaymentReceiptSheet(d: BillWithDetails, entry: com.codemastersk.workledger.data.model.AllocatedPaymentEntry) {
        val p = entry.payment
        val (sheet, content, _) = UiHelpers.createExpandedBottomSheet(this, "Payment Receipt")
        fun addRow(k: String, v: String) {
            if (v.isBlank()) return
            val r = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, UiHelpers.dp(this@BillEditorActivity, 6), 0, UiHelpers.dp(this@BillEditorActivity, 6))
            }
            r.addView(TextView(this).apply {
                text = k; textSize = 13.5f
                setTextColor(ContextCompat.getColor(this@BillEditorActivity, R.color.text_secondary))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            r.addView(TextView(this).apply {
                text = v; textSize = 14f
                setTypeface(null, android.graphics.Typeface.BOLD)
                setTextColor(ContextCompat.getColor(this@BillEditorActivity, R.color.text_primary))
            })
            content.addView(r)
        }
        addRow("Receipt #", "RCPT-${p.id}")
        addRow("Client", d.client.name)
        addRow("Invoice", d.bill.invoiceNumber)
        addRow("Billing Period", BillingEngine.periodLabel(d.bill.billingMonth, d.bill.billingYear))
        addRow("Received Date", UiHelpers.formatDate(p.paymentDateMillis))
        addRow("Method", PaymentMethod.displayLabel(p.method))
        addRow("Allocated Amount", BillingEngine.formatCurrency(entry.allocatedPaise, currencySymbol))
        if (p.transactionRef.isNotBlank()) addRow("Reference", p.transactionRef)
        addRow("Remaining Balance", BillingEngine.formatCurrency(d.remainingBalancePaise, currencySymbol))

        var showDate = true
        UiHelpers.addSelectableCheckboxRow(this, content, "Show payment received date on receipt", initialChecked = true) { showDate = it }

        UiHelpers.addPrimarySheetButton(this, content, "Export & Share Receipt PDF") {
            val repo = (application as WorkLedgerApp).repository
            lifecycleScope.launch {
                val settings = repo.getSettings()
                val gen = InvoicePdfGenerator(this@BillEditorActivity)
                val file = withContext(Dispatchers.IO) {
                    gen.generatePaymentReceiptPdf(
                        payment = p,
                        clientName = d.client.name,
                        allocatedBillNumbers = listOf(d.bill.invoiceNumber),
                        remainingClientBalancePaise = d.remainingBalancePaise,
                        settings = settings,
                        showPaymentDate = showDate,
                        showMethod = true,
                        showRef = true,
                        billingPeriodLabel = BillingEngine.periodLabel(d.bill.billingMonth, d.bill.billingYear),
                        allocatedAmountPaise = entry.allocatedPaise
                    )
                }
                withContext(Dispatchers.Main) {
                    sheet.dismiss()
                    gen.sharePdf(file, "Payment Receipt RCPT-${p.id}")
                }
            }
        }
        sheet.show()
    }

    private fun addDivider(parent: LinearLayout) {
        parent.addView(View(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, UiHelpers.dp(this@BillEditorActivity, 1))
            setBackgroundColor(ContextCompat.getColor(this@BillEditorActivity, R.color.divider_subtle))
        })
    }

    private fun hasExpandableDetails(item: BillItemEntity): Boolean {
        return item.structuredDataJson.isNotBlank() ||
            item.description.isNotBlank() ||
            item.completionDateMillis != null ||
            item.reference.isNotBlank()
    }

    private fun buildExpandableServiceRow(
        item: BillItemEntity,
        gson: com.google.gson.Gson,
        iconRes: Int,
        title: String,
        subtitle: String,
        amountText: String,
        editable: Boolean,
        expandable: Boolean,
        isExpanded: Boolean,
        onToggleExpand: () -> Unit,
        onEdit: () -> Unit,
        onDuplicate: () -> Unit,
        onRemove: () -> Unit
    ): View {
        val wrapper = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }

        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = UiHelpers.dp(this@BillEditorActivity, 62)
            setPadding(UiHelpers.dp(this@BillEditorActivity, 14), UiHelpers.dp(this@BillEditorActivity, 10), UiHelpers.dp(this@BillEditorActivity, 6), UiHelpers.dp(this@BillEditorActivity, 10))
            setOnClickListener {
                when {
                    expandable -> onToggleExpand()
                    editable -> onEdit()
                }
            }
        }
        headerRow.addView(ImageView(this).apply {
            setImageResource(iconRes)
            imageTintList = ContextCompat.getColorStateList(this@BillEditorActivity, R.color.text_secondary)
            layoutParams = LinearLayout.LayoutParams(UiHelpers.dp(this@BillEditorActivity, 20), UiHelpers.dp(this@BillEditorActivity, 20))
        })
        val mid = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = UiHelpers.dp(this@BillEditorActivity, 12)
                marginEnd = UiHelpers.dp(this@BillEditorActivity, 8)
            }
        }
        mid.addView(TextView(this).apply {
            text = title
            textSize = 14.5f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setTextColor(ContextCompat.getColor(this@BillEditorActivity, R.color.text_primary))
        })
        mid.addView(TextView(this).apply {
            text = subtitle
            textSize = 12.5f
            setTextColor(ContextCompat.getColor(this@BillEditorActivity, R.color.text_secondary))
        })
        headerRow.addView(mid)

        headerRow.addView(TextView(this).apply {
            text = amountText
            textSize = 14.5f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setTextColor(ContextCompat.getColor(this@BillEditorActivity, R.color.text_primary))
            setPadding(0, 0, if (expandable || editable) UiHelpers.dp(this@BillEditorActivity, 4) else UiHelpers.dp(this@BillEditorActivity, 8), 0)
        })

        if (expandable) {
            headerRow.addView(TextView(this).apply {
                text = if (isExpanded) "▴" else "▾"
                textSize = 13f
                setTextColor(ContextCompat.getColor(this@BillEditorActivity, R.color.text_muted))
                setPadding(UiHelpers.dp(this@BillEditorActivity, 4), 0, if (editable) 0 else UiHelpers.dp(this@BillEditorActivity, 10), 0)
            })
        }

        if (editable) {
            headerRow.addView(ImageButton(this).apply {
                setImageResource(R.drawable.ic_more_vert)
                imageTintList = ContextCompat.getColorStateList(this@BillEditorActivity, R.color.text_muted)
                background = null
                contentDescription = "Item options"
                layoutParams = LinearLayout.LayoutParams(UiHelpers.dp(this@BillEditorActivity, 40), UiHelpers.dp(this@BillEditorActivity, 40))
                setOnClickListener { anchor ->
                    PopupMenu(this@BillEditorActivity, anchor).apply {
                        menu.add(0, 1, 0, "Edit")
                        menu.add(0, 2, 1, "Duplicate")
                        menu.add(0, 3, 2, "Remove")
                        setOnMenuItemClickListener { m ->
                            when (m.itemId) {
                                1 -> onEdit()
                                2 -> onDuplicate()
                                3 -> onRemove()
                            }
                            true
                        }
                        show()
                    }
                }
            })
        }
        wrapper.addView(headerRow)

        if (isExpanded) {
            val detailBox = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundColor(ContextCompat.getColor(this@BillEditorActivity, R.color.bg_app))
                setPadding(UiHelpers.dp(this@BillEditorActivity, 16), UiHelpers.dp(this@BillEditorActivity, 10), UiHelpers.dp(this@BillEditorActivity, 16), UiHelpers.dp(this@BillEditorActivity, 12))
            }

            fun addKv(k: String, v: String, boldValue: Boolean = false) {
                val r = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, UiHelpers.dp(this@BillEditorActivity, 3), 0, UiHelpers.dp(this@BillEditorActivity, 3))
                }
                r.addView(TextView(this).apply {
                    text = k
                    textSize = 12.5f
                    setTextColor(ContextCompat.getColor(this@BillEditorActivity, R.color.text_secondary))
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                })
                r.addView(TextView(this).apply {
                    text = v
                    textSize = 12.5f
                    if (boldValue) setTypeface(null, android.graphics.Typeface.BOLD)
                    setTextColor(ContextCompat.getColor(this@BillEditorActivity, R.color.text_primary))
                })
                detailBox.addView(r)
            }

            when (item.templateType) {
                BillingTemplate.LEVEL_BASED, BillingTemplate.TOPIC_BASED -> {
                    val q = runCatching { gson.fromJson(item.structuredDataJson, com.codemastersk.workledger.data.model.QuestionWorkStructuredData::class.java) }.getOrNull()
                    if (q != null) {
                        val (calc, sum) = com.codemastersk.workledger.domain.StructuredBillingEngine.evaluateQuestionWork(q)
                        if (calc.entryFormat == BillingTemplate.LEVEL_BASED && calc.levels.any { it.questions > 0 || it.sets > 0 || it.pdfPages > 0 }) {
                            fun addTableRow(c1: String, c2: String, c3: String, c4: String, header: Boolean = false, bold: Boolean = false) {
                                val tr = LinearLayout(this).apply {
                                    orientation = LinearLayout.HORIZONTAL
                                    setPadding(0, UiHelpers.dp(this@BillEditorActivity, 3), 0, UiHelpers.dp(this@BillEditorActivity, 3))
                                }
                                fun cell(t: String, w: Float, right: Boolean = false) = TextView(this).apply {
                                    text = t
                                    textSize = if (header) 11f else 12.5f
                                    if (header || bold) setTypeface(null, android.graphics.Typeface.BOLD)
                                    setTextColor(ContextCompat.getColor(this@BillEditorActivity, if (header) R.color.text_muted else R.color.text_primary))
                                    gravity = if (right) Gravity.END else Gravity.START
                                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, w)
                                }
                                tr.addView(cell(c1, 1.5f, false))
                                tr.addView(cell(c2, 0.8f, true))
                                tr.addView(cell(c3, 1.0f, true))
                                tr.addView(cell(c4, 1.0f, true))
                                detailBox.addView(tr)
                            }
                            addTableRow("LEVEL", "SETS", "QNS", "PAGES", header = true)
                            val activeLevels = calc.levels.filter { it.questions > 0 || it.sets > 0 || it.pdfPages > 0 }
                            activeLevels.forEach { lv ->
                                addTableRow(lv.levelName, lv.sets.toString(), lv.questions.toString(), lv.pdfPages.toString())
                            }
                            if (activeLevels.size > 1) {
                                addTableRow("Total", sum.totalSets.toString(), sum.totalQuestions.toString(), sum.totalPdfPages.toString(), bold = true)
                            }
                            addDivider(detailBox)
                        }
                        if (calc.questionTypingAmountPaise > 0L) {
                            addKv("Question Typing (${sum.totalQuestions} × ${BillingEngine.formatCurrency(calc.questionRatePaise, currencySymbol)})", BillingEngine.formatCurrency(calc.questionTypingAmountPaise, currencySymbol))
                        }
                        if (calc.teacherPortalAmountPaise > 0L) {
                            addKv("Teacher Portal (${sum.teacherPortalInstalledCount} × ${BillingEngine.formatCurrency(calc.teacherPortalRatePaise, currencySymbol)})", BillingEngine.formatCurrency(calc.teacherPortalAmountPaise, currencySymbol))
                        }
                        if (calc.studentPortalAmountPaise > 0L) {
                            addKv("Student Portal", BillingEngine.formatCurrency(calc.studentPortalAmountPaise, currencySymbol))
                        }
                        if (calc.pdfPrepAmountPaise > 0L) {
                            addKv("PDF Preparation (${sum.totalPdfPages} pg × ${BillingEngine.formatCurrency(calc.pdfPageRatePaise, currencySymbol)})", BillingEngine.formatCurrency(calc.pdfPrepAmountPaise, currencySymbol))
                        }
                    }
                }
                BillingTemplate.MULTI_COMPONENT -> {
                    val bp = runCatching { gson.fromJson(item.structuredDataJson, com.codemastersk.workledger.data.model.BioPointPaperStructuredData::class.java) }.getOrNull()
                    if (bp != null) {
                        val (calc, _) = com.codemastersk.workledger.domain.StructuredBillingEngine.evaluateBioPointPaper(bp)
                        addKv("Scope", InvoiceDisplayHelper.resolveBioPointContextLabel(calc))
                        if (calc.subject.isNotBlank() || calc.paperTitle.isNotBlank()) {
                            addKv("Paper", listOf(calc.subject, calc.paperTitle).filter { it.isNotBlank() }.joinToString(" — "))
                        }
                        addKv("Page typing (${calc.pages} × ${BillingEngine.formatCurrency(calc.pageRatePaise, currencySymbol)})", BillingEngine.formatCurrency(calc.pageChargePaise, currencySymbol))
                        if (calc.images > 0) {
                            addKv("Additional images (${calc.images} × ${BillingEngine.formatCurrency(calc.imageRatePaise, currencySymbol)})", BillingEngine.formatCurrency(calc.imageChargePaise, currencySymbol))
                        }
                    }
                }
                BillingTemplate.MONTHLY_PACKAGE -> {
                    val pkg = runCatching { gson.fromJson(item.structuredDataJson, com.codemastersk.workledger.data.model.MonthlyPackageStructuredData::class.java) }.getOrNull()
                    pkg?.deliverables?.forEach { del ->
                        addKv(del.name, "${del.completedQty} / ${del.targetQty}")
                    }
                }
                else -> {
                    if (item.description.isNotBlank()) addKv("Description", item.description)
                    if (item.reference.isNotBlank()) addKv("Reference", item.reference)
                }
            }
            if (item.completionDateMillis != null) {
                addKv("Completed", UiHelpers.formatDate(item.completionDateMillis))
            }

            if (editable) {
                val actions = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.END
                    setPadding(0, UiHelpers.dp(this@BillEditorActivity, 8), 0, 0)
                }
                fun addInlineBtn(label: String, colorRes: Int, onClick: () -> Unit) {
                    actions.addView(TextView(this).apply {
                        text = label
                        textSize = 13f
                        setTypeface(null, android.graphics.Typeface.BOLD)
                        setTextColor(ContextCompat.getColor(this@BillEditorActivity, colorRes))
                        setPadding(UiHelpers.dp(this@BillEditorActivity, 14), UiHelpers.dp(this@BillEditorActivity, 6), UiHelpers.dp(this@BillEditorActivity, 6), UiHelpers.dp(this@BillEditorActivity, 4))
                        setOnClickListener { onClick() }
                    })
                }
                addInlineBtn("Edit", R.color.accent_link, onEdit)
                addInlineBtn("Duplicate", R.color.text_secondary, onDuplicate)
                addInlineBtn("Remove", R.color.accent_error_text, onRemove)
                detailBox.addView(actions)
            }
            wrapper.addView(detailBox)
        }
        return wrapper
    }

    private fun buildItemRow(
        iconRes: Int,
        title: String,
        subtitle: String,
        amountText: String,
        editable: Boolean,
        onEdit: () -> Unit,
        onDuplicate: () -> Unit,
        onRemove: () -> Unit
    ): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = UiHelpers.dp(this@BillEditorActivity, 62)
            setPadding(UiHelpers.dp(this@BillEditorActivity, 14), UiHelpers.dp(this@BillEditorActivity, 10), UiHelpers.dp(this@BillEditorActivity, 6), UiHelpers.dp(this@BillEditorActivity, 10))
            if (editable) setOnClickListener { onEdit() }
        }
        row.addView(ImageView(this).apply {
            setImageResource(iconRes)
            imageTintList = ContextCompat.getColorStateList(this@BillEditorActivity, R.color.text_secondary)
            layoutParams = LinearLayout.LayoutParams(UiHelpers.dp(this@BillEditorActivity, 20), UiHelpers.dp(this@BillEditorActivity, 20))
        })
        val mid = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = UiHelpers.dp(this@BillEditorActivity, 12)
                marginEnd = UiHelpers.dp(this@BillEditorActivity, 8)
            }
        }
        mid.addView(TextView(this).apply {
            text = title
            textSize = 14.5f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setTextColor(ContextCompat.getColor(this@BillEditorActivity, R.color.text_primary))
        })
        mid.addView(TextView(this).apply {
            text = subtitle
            textSize = 12.5f
            setTextColor(ContextCompat.getColor(this@BillEditorActivity, R.color.text_secondary))
        })
        row.addView(mid)
        row.addView(TextView(this).apply {
            text = amountText
            textSize = 14.5f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setTextColor(ContextCompat.getColor(this@BillEditorActivity, R.color.text_primary))
            setPadding(0, 0, if (editable) 0 else UiHelpers.dp(this@BillEditorActivity, 8), 0)
        })
        if (editable) {
            row.addView(ImageButton(this).apply {
                setImageResource(R.drawable.ic_more_vert)
                imageTintList = ContextCompat.getColorStateList(this@BillEditorActivity, R.color.text_muted)
                background = null
                contentDescription = "Item options"
                layoutParams = LinearLayout.LayoutParams(UiHelpers.dp(this@BillEditorActivity, 40), UiHelpers.dp(this@BillEditorActivity, 40))
                setOnClickListener { anchor ->
                    PopupMenu(this@BillEditorActivity, anchor).apply {
                        menu.add(0, 1, 0, "Edit")
                        menu.add(0, 2, 1, "Duplicate")
                        menu.add(0, 3, 2, "Remove")
                        setOnMenuItemClickListener { m ->
                            when (m.itemId) {
                                1 -> onEdit()
                                2 -> onDuplicate()
                                3 -> onRemove()
                            }
                            true
                        }
                        show()
                    }
                }
            })
        }
        return row
    }

    /**
     * Compact Add Item Selection Sheet:
     * - Service from catalogue
     * - Custom service
     * - Fixed project charge
     * - Purchase or expense
     */
    private fun showAddItemPickerSheet() {
        val (sheet, content, _) = UiHelpers.createExpandedBottomSheet(this, "Add to Bill")

        fun addOption(iconRes: Int, title: String, subtitle: String, onClick: () -> Unit) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = UiHelpers.dp(this@BillEditorActivity, 58)
                setPadding(UiHelpers.dp(this@BillEditorActivity, 4), UiHelpers.dp(this@BillEditorActivity, 10), UiHelpers.dp(this@BillEditorActivity, 4), UiHelpers.dp(this@BillEditorActivity, 10))
                setOnClickListener { sheet.dismiss(); onClick() }
            }
            row.addView(ImageView(this).apply {
                setImageResource(iconRes)
                imageTintList = ContextCompat.getColorStateList(this@BillEditorActivity, R.color.accent_link)
                layoutParams = LinearLayout.LayoutParams(UiHelpers.dp(this@BillEditorActivity, 22), UiHelpers.dp(this@BillEditorActivity, 22))
            })
            val col = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginStart = UiHelpers.dp(this@BillEditorActivity, 14)
                }
            }
            col.addView(TextView(this).apply {
                text = title
                textSize = 15f
                setTypeface(null, android.graphics.Typeface.BOLD)
                setTextColor(ContextCompat.getColor(this@BillEditorActivity, R.color.text_primary))
            })
            col.addView(TextView(this).apply {
                text = subtitle
                textSize = 12.5f
                setTextColor(ContextCompat.getColor(this@BillEditorActivity, R.color.text_secondary))
            })
            row.addView(col)
            content.addView(row)
        }

        addOption(R.drawable.ic_bills, "Service", "Select from client's configured services") { showCataloguePickerSheet() }
        addOption(R.drawable.ic_briefcase, "Custom charge", "One-time work, fixed fee, hourly or quantity") { showCustomChargeSheet(null, -1) }
        addOption(R.drawable.ic_bag, "Purchase or expense", "Pen drive, domain, printing, hosting") { showDynamicExpenseSheet(null, -1) }

        val d = details
        if (d != null) {
            val repo = (application as WorkLedgerApp).repository
            lifecycleScope.launch {
                val activePkg = repo.getActivePackageForPeriod(d.client.id, d.bill.billingYear, d.bill.billingMonth)
                if (activePkg != null) {
                    withContext(Dispatchers.Main) {
                        addOption(R.drawable.ic_design, activePkg.name, "Track monthly deliverables & package amount") {
                            val existingIdx = serviceItems.indexOfFirst { it.templateType == BillingTemplate.MONTHLY_PACKAGE }
                            val existingItem = if (existingIdx >= 0) serviceItems[existingIdx] else null
                            StructuredItemSheets.showMonthlyPackageProgressSheet(
                                this@BillEditorActivity, lifecycleScope, repo, billId,
                                activePkg, d.bill.billingYear, d.bill.billingMonth, existingItem, currencySymbol
                            ) { saved ->
                                if (existingIdx >= 0) serviceItems[existingIdx] = saved else serviceItems.add(saved)
                                renderAllSections(); updateLiveSummary(); scheduleAutoSave()
                            }
                        }
                    }
                }
            }
        }

        sheet.show()
    }

    private fun formatStructuredRowSubtitle(item: BillItemEntity, gson: com.google.gson.Gson): String {
        if (item.structuredDataJson.isNotBlank()) {
            when (item.templateType) {
                BillingTemplate.LEVEL_BASED, BillingTemplate.TOPIC_BASED -> {
                    val q = runCatching { gson.fromJson(item.structuredDataJson, com.codemastersk.workledger.data.model.QuestionWorkStructuredData::class.java) }.getOrNull()
                    if (q != null) {
                        val (_, sum) = com.codemastersk.workledger.domain.StructuredBillingEngine.evaluateQuestionWork(q)
                        val parts = mutableListOf<String>()
                        if (sum.totalQuestions > 0) parts.add("${sum.totalQuestions} questions")
                        if (sum.totalSets > 0) parts.add("${sum.totalSets} sets")
                        if (sum.totalPdfPages > 0) parts.add("${sum.totalPdfPages} pages")
                        if (sum.teacherPortalInstalledCount > 0) parts.add("TP: ${sum.teacherPortalInstalledCount}")
                        if (sum.studentPortalInstalledCount > 0) parts.add("SP")
                        if (parts.isNotEmpty()) return parts.joinToString(" · ")
                    }
                }
                BillingTemplate.MULTI_COMPONENT -> {
                    val bp = runCatching { gson.fromJson(item.structuredDataJson, com.codemastersk.workledger.data.model.BioPointPaperStructuredData::class.java) }.getOrNull()
                    if (bp != null) {
                        val imgPart = if (bp.images > 0) " · ${bp.images} images" else ""
                        return "${bp.pages} pages$imgPart"
                    }
                }
                BillingTemplate.MONTHLY_PACKAGE -> {
                    if (item.description.isNotBlank()) return item.description
                }
            }
        }
        return when {
            item.billingType == BillingType.FIXED_AMOUNT -> "Fixed charge"
            item.billingType == BillingType.MONTHLY_PACKAGE -> "Monthly package"
            item.billingType == BillingType.HOURLY -> "${BillingEngine.formatDurationHours(item.quantity)} × ${BillingEngine.formatCurrency(item.ratePaise, currencySymbol)}/hr"
            else -> "${BillingEngine.formatQuantity(item.quantity)} ${item.unitLabel} × ${BillingEngine.formatCurrency(item.ratePaise, currencySymbol)}"
        }
    }

    private fun openEditorForExistingItem(item: BillItemEntity, idx: Int) {
        val d = details ?: return
        val repo = (application as WorkLedgerApp).repository
        fun applyResult(saved: BillItemEntity) {
            if (idx in serviceItems.indices) serviceItems[idx] = saved else serviceItems.add(saved)
            renderAllSections(); updateLiveSummary(); scheduleAutoSave()
        }
        when (item.templateType) {
            BillingTemplate.LEVEL_BASED, BillingTemplate.TOPIC_BASED -> {
                lifecycleScope.launch {
                    val svcs = repo.getServicesForClient(d.client.id, activeOnly = false)
                    val matchedSvc = item.sourceServiceId?.let { sid -> svcs.find { it.id == sid } }
                        ?: svcs.find { it.templateType == BillingTemplate.LEVEL_BASED || it.templateType == BillingTemplate.TOPIC_BASED }
                    withContext(Dispatchers.Main) {
                        StructuredItemSheets.openQuestionTypingFlow(
                            this@BillEditorActivity, lifecycleScope, repo, billId, d.client.id, matchedSvc, item, currencySymbol
                        ) { updated -> applyResult(updated) }
                    }
                }
            }
            BillingTemplate.MULTI_COMPONENT -> {
                StructuredItemSheets.showBioPointPaperSheet(
                    this, lifecycleScope, repo, billId, null, item, currencySymbol
                ) { updated, _ -> applyResult(updated) }
            }
            BillingTemplate.MONTHLY_PACKAGE -> {
                lifecycleScope.launch {
                    val pkg = repo.getActivePackageForPeriod(d.client.id, d.bill.billingYear, d.bill.billingMonth)
                    withContext(Dispatchers.Main) {
                        if (pkg != null) {
                            StructuredItemSheets.showMonthlyPackageProgressSheet(
                                this@BillEditorActivity, lifecycleScope, repo, billId,
                                pkg, d.bill.billingYear, d.bill.billingMonth, item, currencySymbol
                            ) { updated -> applyResult(updated) }
                        } else {
                            showDynamicServiceItemSheet(item, idx)
                        }
                    }
                }
            }
            else -> {
                if (item.sourceServiceId == null) {
                    showCustomChargeSheet(item, idx)
                } else {
                    showDynamicServiceItemSheet(item, idx)
                }
            }
        }
    }

    private fun showCataloguePickerSheet() {
        val d = details ?: return
        val repo = (application as WorkLedgerApp).repository
        lifecycleScope.launch {
            val services = repo.getServicesForClient(d.client.id, activeOnly = true)
            withContext(Dispatchers.Main) {
                if (services.isEmpty()) {
                    showDynamicServiceItemSheet(null, -1, showTypeSelector = true)
                    return@withContext
                }
                val (sheet, content, _) = UiHelpers.createExpandedBottomSheet(this@BillEditorActivity, "Select Service")
                services.forEachIndexed { idx, svc ->
                    if (idx > 0) addDivider(content)
                    val row = LinearLayout(this@BillEditorActivity).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        minimumHeight = UiHelpers.dp(this@BillEditorActivity, 52)
                        setPadding(0, UiHelpers.dp(this@BillEditorActivity, 8), 0, UiHelpers.dp(this@BillEditorActivity, 8))
                        setOnClickListener {
                            sheet.dismiss()
                            when {
                                svc.templateType == BillingTemplate.LEVEL_BASED || svc.templateType == BillingTemplate.TOPIC_BASED -> {
                                    StructuredItemSheets.openQuestionTypingFlow(
                                        this@BillEditorActivity, lifecycleScope, repo, billId, d.client.id, svc, null, currencySymbol
                                    ) { saved ->
                                        serviceItems.add(saved)
                                        renderAllSections(); updateLiveSummary(); scheduleAutoSave()
                                    }
                                }
                                svc.templateType == BillingTemplate.MULTI_COMPONENT -> {
                                    fun launchBioPointPaper() {
                                        StructuredItemSheets.showBioPointPaperSheet(
                                            this@BillEditorActivity, lifecycleScope, repo, billId, svc, null, currencySymbol
                                        ) { saved, addAnother ->
                                            serviceItems.add(saved)
                                            renderAllSections(); updateLiveSummary(); scheduleAutoSave()
                                            if (addAnother) launchBioPointPaper()
                                        }
                                    }
                                    launchBioPointPaper()
                                }
                                svc.billingType == BillingType.PER_LEVEL && svc.name.contains("Portal", ignoreCase = true) -> {
                                    StructuredItemSheets.showPortalInstallationSheet(
                                        this@BillEditorActivity, lifecycleScope, repo, billId, d.client.id,
                                        isTeacherPortal = true, defaultRatePaise = svc.defaultRatePaise.takeIf { it > 0L } ?: 2000L, sym = currencySymbol
                                    ) { saved ->
                                        serviceItems.add(saved)
                                        renderAllSections(); updateLiveSummary(); scheduleAutoSave()
                                    }
                                }
                                svc.billingType == BillingType.PER_TOPIC && svc.name.contains("Portal", ignoreCase = true) -> {
                                    StructuredItemSheets.showPortalInstallationSheet(
                                        this@BillEditorActivity, lifecycleScope, repo, billId, d.client.id,
                                        isTeacherPortal = false, defaultRatePaise = svc.defaultRatePaise.takeIf { it > 0L } ?: 5000L, sym = currencySymbol
                                    ) { saved ->
                                        serviceItems.add(saved)
                                        renderAllSections(); updateLiveSummary(); scheduleAutoSave()
                                    }
                                }
                                svc.billingType == BillingType.FIXED_AMOUNT -> {
                                    val draft = BillItemEntity(
                                        billId = billId, section = ItemSection.PROJECT, sourceServiceId = svc.id,
                                        itemName = svc.name, billingType = BillingType.FIXED_AMOUNT,
                                        unitLabel = "project", quantity = 1.0, ratePaise = svc.defaultRatePaise
                                    )
                                    showFixedProjectSheet(draft, -1)
                                }
                                else -> {
                                    val draft = BillItemEntity(
                                        billId = billId, section = ItemSection.SERVICE, sourceServiceId = svc.id,
                                        itemName = svc.name, description = svc.description,
                                        billingType = svc.billingType, unitLabel = svc.defaultUnit,
                                        quantity = if (svc.billingType == BillingType.MONTHLY_PACKAGE) 1.0 else 0.0,
                                        ratePaise = svc.defaultRatePaise
                                    )
                                    showDynamicServiceItemSheet(draft, -1, showTypeSelector = false)
                                }
                            }
                        }
                    }
                    row.addView(ImageView(this@BillEditorActivity).apply {
                        setImageResource(UiHelpers.iconForService(svc.name, svc.billingType))
                        imageTintList = ContextCompat.getColorStateList(this@BillEditorActivity, R.color.text_secondary)
                        layoutParams = LinearLayout.LayoutParams(UiHelpers.dp(this@BillEditorActivity, 20), UiHelpers.dp(this@BillEditorActivity, 20))
                    })
                    row.addView(TextView(this@BillEditorActivity).apply {
                        text = svc.name
                        textSize = 14.5f
                        setTextColor(ContextCompat.getColor(this@BillEditorActivity, R.color.text_primary))
                        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                            marginStart = UiHelpers.dp(this@BillEditorActivity, 12)
                        }
                    })
                    val rateStr = if (svc.defaultRatePaise > 0L)
                        "${BillingEngine.formatCurrency(svc.defaultRatePaise, currencySymbol)}/${UiHelpers.formatShortUnit(svc.defaultUnit)}"
                    else "Custom"
                    row.addView(TextView(this@BillEditorActivity).apply {
                        text = rateStr
                        textSize = 13f
                        setTextColor(ContextCompat.getColor(this@BillEditorActivity, R.color.text_secondary))
                    })
                    content.addView(row)
                }
                sheet.show()
            }
        }
    }

    /**
     * Dedicated, reliable Custom Charge Bottom Sheet:
     * Default visible fields: Work Title, Billing Type (Fixed / Quantity / Hourly), Amount or Rate, Live Total.
     * Each billing mode uses its own dedicated wrapper container so toggling visibility never affects the scroll view.
     */
    private fun showCustomChargeSheet(existing: BillItemEntity?, index: Int) {
        val (sheet, content, _) = UiHelpers.createExpandedBottomSheet(
            this, if (index >= 0) "Edit Custom Charge" else "Add Custom Charge"
        )

        val etTitle = UiHelpers.addLabeledInput(
            this, content, "Work Title *",
            existing?.itemName.orEmpty(),
            hint = "e.g. New website module, Emergency fix"
        )

        val customModes = listOf(BillingType.FIXED_AMOUNT, BillingType.CUSTOM_UNIT, BillingType.HOURLY)
        val customModeLabels = listOf("Fixed Amount", "Quantity Based", "Hourly")
        val initialMode = when (existing?.billingType) {
            BillingType.HOURLY -> BillingType.HOURLY
            BillingType.FIXED_AMOUNT, null -> BillingType.FIXED_AMOUNT
            else -> BillingType.CUSTOM_UNIT
        }
        var activeMode = initialMode

        // Dedicated containers per billing type (never manipulates parent/scroll visibility)
        val fixedGroup = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val qtyGroup = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val hourlyGroup = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        var onModeChanged: (() -> Unit)? = null
        UiHelpers.addStyledSelector(
            this, content, "Billing Type",
            customModeLabels,
            customModes.indexOf(initialMode).coerceAtLeast(0)
        ) { idx ->
            activeMode = customModes[idx]
            onModeChanged?.invoke()
        }

        // 1. Fixed Amount group
        val curFixedAmt = UiHelpers.addCurrencyInput(
            this, fixedGroup, "Agreed Amount *",
            currencySymbol = currencySymbol,
            initialPaise = if (initialMode == BillingType.FIXED_AMOUNT) existing?.ratePaise ?: 0L else 0L,
            hint = "0.00"
        )

        // 2. Quantity Based group
        val etQty = UiHelpers.addLabeledInput(
            this, qtyGroup, "Quantity *",
            initial = if (initialMode == BillingType.CUSTOM_UNIT && (existing?.quantity ?: 0.0) > 0.0)
                BillingEngine.formatQuantity(existing!!.quantity) else "",
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL,
            hint = "1"
        )
        val etUnit = UiHelpers.addLabeledInput(
            this, qtyGroup, "Unit",
            initial = if (initialMode == BillingType.CUSTOM_UNIT && !existing?.unitLabel.isNullOrBlank())
                existing!!.unitLabel else "unit",
            hint = "e.g. page, video, item"
        )
        val curQtyRate = UiHelpers.addCurrencyInput(
            this, qtyGroup, "Rate per Unit *",
            currencySymbol = currencySymbol,
            initialPaise = if (initialMode == BillingType.CUSTOM_UNIT) existing?.ratePaise ?: 0L else 0L,
            hint = "0.00"
        )

        // 3. Hourly group
        val initHrs = if (initialMode == BillingType.HOURLY && (existing?.quantity ?: 0.0) > 0.0) {
            kotlin.math.floor(existing!!.quantity).toInt().toString()
        } else ""
        val initMins = if (initialMode == BillingType.HOURLY && (existing?.quantity ?: 0.0) > 0.0) {
            val rem = kotlin.math.round((existing!!.quantity - kotlin.math.floor(existing.quantity)) * 60.0).toInt()
            if (rem > 0) rem.toString() else ""
        } else ""
        val etHours = UiHelpers.addLabeledInput(
            this, hourlyGroup, "Total Hours *",
            initial = initHrs,
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL,
            hint = "0"
        )
        val etExtraMins = UiHelpers.addLabeledInput(
            this, hourlyGroup, "Extra Minutes (optional)",
            initial = initMins,
            inputType = InputType.TYPE_CLASS_NUMBER,
            hint = "0"
        )
        val curHourlyRate = UiHelpers.addCurrencyInput(
            this, hourlyGroup, "Hourly Rate *",
            currencySymbol = currencySymbol,
            initialPaise = if (initialMode == BillingType.HOURLY) existing?.ratePaise ?: 0L else 0L,
            hint = "0.00"
        )

        content.addView(fixedGroup)
        content.addView(qtyGroup)
        content.addView(hourlyGroup)

        val tvLiveTotal = TextView(this).apply {
            textSize = 18f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setTextColor(ContextCompat.getColor(this@BillEditorActivity, R.color.accent_link))
            setPadding(0, UiHelpers.dp(this@BillEditorActivity, 14), 0, 0)
        }
        content.addView(tvLiveTotal)

        fun computeCustomLive(): Triple<Double, Long, Long> {
            return when (activeMode) {
                BillingType.FIXED_AMOUNT -> {
                    val rate = curFixedAmt.paiseOrZero()
                    Triple(1.0, rate, rate)
                }
                BillingType.HOURLY -> {
                    val h = etHours.text.toString().toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0
                    val m = etExtraMins.text.toString().toIntOrNull()?.coerceAtLeast(0) ?: 0
                    val qty = h + (m / 60.0)
                    val rate = curHourlyRate.paiseOrZero()
                    val amt = BillingEngine.calculateItemAmountPaise(BillingType.HOURLY, qty, rate)
                    Triple(qty, rate, amt)
                }
                else -> {
                    val qty = etQty.text.toString().toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0
                    val rate = curQtyRate.paiseOrZero()
                    val amt = BillingEngine.calculateItemAmountPaise(BillingType.CUSTOM_UNIT, qty, rate)
                    Triple(qty, rate, amt)
                }
            }
        }

        fun syncModeUi() {
            fixedGroup.visibility = if (activeMode == BillingType.FIXED_AMOUNT) View.VISIBLE else View.GONE
            qtyGroup.visibility = if (activeMode == BillingType.CUSTOM_UNIT) View.VISIBLE else View.GONE
            hourlyGroup.visibility = if (activeMode == BillingType.HOURLY) View.VISIBLE else View.GONE
            val (_, _, amt) = computeCustomLive()
            tvLiveTotal.text = "Total: ${BillingEngine.formatCurrency(amt, currencySymbol)}"
        }
        onModeChanged = { syncModeUi() }

        val calcWatcher = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                val (_, _, amt) = computeCustomLive()
                tvLiveTotal.text = "Total: ${BillingEngine.formatCurrency(amt, currencySymbol)}"
            }
        }
        listOf(curFixedAmt.editText, etQty, curQtyRate.editText, etHours, etExtraMins, curHourlyRate.editText).forEach { it.addTextChangedListener(calcWatcher) }
        syncModeUi()

        val hasExtra = existing != null && (existing.completionDateMillis != null || existing.description.isNotBlank() || existing.notes.isNotBlank())
        val extra = UiHelpers.addExpandableSection(this, content, "Additional details", hasExtra)
        val completionDate = UiHelpers.addDatePickerField(this, extra, "Work Completion Date (optional)", existing?.completionDateMillis, allowFuture = false, optional = true)
        val etDesc = UiHelpers.addLabeledInput(this, extra, "Description", existing?.description.orEmpty(), hint = "Short client-facing summary")
        val etNotes = UiHelpers.addLabeledInput(this, extra, "Client-Facing Notes", existing?.notes.orEmpty(), imeAction = android.view.inputmethod.EditorInfo.IME_ACTION_DONE)
        var saveAsReusable = false
        if (index < 0) {
            UiHelpers.addSelectableCheckboxRow(
                this, extra,
                label = "Save as reusable service",
                subtitle = "Also add to this client's service catalogue (off by default)",
                initialChecked = false
            ) { saveAsReusable = it }
        }

        UiHelpers.addPrimarySheetButton(this, content, if (index >= 0) "Update Charge" else "Add to Bill") {
            val title = etTitle.text.toString().trim()
            if (title.isEmpty()) { etTitle.error = "Required"; etTitle.requestFocus(); return@addPrimarySheetButton }
            when (activeMode) {
                BillingType.FIXED_AMOUNT -> {
                    when (val res = curFixedAmt.parseStrictPaise()) {
                        is BillingEngine.CurrencyParseResult.Valid -> if (res.paise <= 0L) {
                            curFixedAmt.setError("Enter a valid amount"); curFixedAmt.editText.requestFocus(); return@addPrimarySheetButton
                        }
                        is BillingEngine.CurrencyParseResult.Invalid -> {
                            curFixedAmt.setError(res.message); curFixedAmt.editText.requestFocus(); return@addPrimarySheetButton
                        }
                        is BillingEngine.CurrencyParseResult.Empty -> {
                            curFixedAmt.setError("Enter a valid amount"); curFixedAmt.editText.requestFocus(); return@addPrimarySheetButton
                        }
                    }
                }
                BillingType.CUSTOM_UNIT -> {
                    val qtyVal = etQty.text.toString().toDoubleOrNull() ?: 0.0
                    if (qtyVal <= 0.0) { etQty.error = "Must be > 0"; etQty.requestFocus(); return@addPrimarySheetButton }
                    when (val res = curQtyRate.parseStrictPaise()) {
                        is BillingEngine.CurrencyParseResult.Valid -> if (res.paise <= 0L) {
                            curQtyRate.setError("Enter a valid rate"); curQtyRate.editText.requestFocus(); return@addPrimarySheetButton
                        }
                        is BillingEngine.CurrencyParseResult.Invalid -> {
                            curQtyRate.setError(res.message); curQtyRate.editText.requestFocus(); return@addPrimarySheetButton
                        }
                        is BillingEngine.CurrencyParseResult.Empty -> {
                            curQtyRate.setError("Enter a valid rate"); curQtyRate.editText.requestFocus(); return@addPrimarySheetButton
                        }
                    }
                }
                BillingType.HOURLY -> {
                    val h = etHours.text.toString().toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0
                    val m = etExtraMins.text.toString().toIntOrNull()?.coerceAtLeast(0) ?: 0
                    if (h + (m / 60.0) <= 0.0) { etHours.error = "Enter hours"; etHours.requestFocus(); return@addPrimarySheetButton }
                    when (val res = curHourlyRate.parseStrictPaise()) {
                        is BillingEngine.CurrencyParseResult.Valid -> if (res.paise <= 0L) {
                            curHourlyRate.setError("Enter a valid hourly rate"); curHourlyRate.editText.requestFocus(); return@addPrimarySheetButton
                        }
                        is BillingEngine.CurrencyParseResult.Invalid -> {
                            curHourlyRate.setError(res.message); curHourlyRate.editText.requestFocus(); return@addPrimarySheetButton
                        }
                        is BillingEngine.CurrencyParseResult.Empty -> {
                            curHourlyRate.setError("Enter a valid hourly rate"); curHourlyRate.editText.requestFocus(); return@addPrimarySheetButton
                        }
                    }
                }
            }
            val (qty, rate, amt) = computeCustomLive()
            val unit = when (activeMode) {
                BillingType.FIXED_AMOUNT -> "fixed"
                BillingType.HOURLY -> "hr"
                else -> etUnit.text.toString().trim().ifEmpty { "unit" }
            }
            val section = if (activeMode == BillingType.FIXED_AMOUNT) ItemSection.PROJECT else ItemSection.SERVICE
            val item = (existing ?: BillItemEntity(billId = billId, section = section, itemName = title)).copy(
                section = section,
                sourceServiceId = null,
                itemName = title,
                billingType = activeMode,
                unitLabel = unit,
                quantity = qty,
                ratePaise = rate,
                amountPaise = amt,
                completionDateMillis = completionDate.dateMillis,
                description = etDesc.text.toString().trim(),
                notes = etNotes.text.toString().trim()
            )
            if (index in serviceItems.indices) serviceItems[index] = item else serviceItems.add(item)

            if (saveAsReusable && details != null) {
                val clientId = details!!.client.id
                val repo = (application as WorkLedgerApp).repository
                lifecycleScope.launch {
                    repo.saveClientService(
                        ClientServiceEntity(
                            clientId = clientId,
                            name = title,
                            billingType = activeMode,
                            defaultUnit = unit,
                            defaultRatePaise = rate,
                            description = etDesc.text.toString().trim(),
                            isActive = true
                        )
                    )
                }
            }

            sheet.dismiss()
            renderAllSections()
            updateLiveSummary()
            scheduleAutoSave()
        }
        sheet.show()
    }

    /**
     * Dynamic Conditional Add/Edit Service Sheet (for catalogue services):
     * Adapts labels & fields strictly to the billing type (Hourly, Per Question, Per Video, Per Page, etc.)
     * with live calculated total.
     */
    private fun showDynamicServiceItemSheet(
        existing: BillItemEntity?,
        index: Int,
        showTypeSelector: Boolean = false
    ) {
        if (existing?.billingType == BillingType.FIXED_AMOUNT && !showTypeSelector) {
            showFixedProjectSheet(existing, index)
            return
        }
        val (sheet, content, _) = UiHelpers.createExpandedBottomSheet(
            this, if (index >= 0) "Edit Item" else "Add Service"
        )

        var bType = existing?.billingType ?: BillingType.HOURLY
        val etName = UiHelpers.addLabeledInput(this, content, "Service Name *", existing?.itemName.orEmpty())

        var selType: com.codemastersk.workledger.ui.SelectorField? = null
        var etCustomUnit: EditText? = null
        val minsGroup = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        var onTypeChangedCallback: ((String) -> Unit)? = null
        if (showTypeSelector) {
            selType = UiHelpers.addStyledSelector(
                this, content, "Billing Type",
                BillingType.ALL.map { BillingType.displayLabel(it) },
                BillingType.ALL.indexOf(bType).coerceAtLeast(0)
            ) { idx ->
                val chosen = BillingType.ALL[idx]
                etCustomUnit?.setText(BillingType.defaultUnitFor(chosen))
                onTypeChangedCallback?.invoke(chosen)
            }
            etCustomUnit = UiHelpers.addLabeledInput(this, content, "Unit Label", existing?.unitLabel ?: BillingType.defaultUnitFor(bType))
        }

        val qtyLabel = when (bType) {
            BillingType.HOURLY -> "Hours"
            BillingType.PER_QUESTION -> "Number of Questions"
            BillingType.PER_VIDEO -> "Number of Videos"
            BillingType.PER_PAGE -> "Number of Pages"
            BillingType.PER_DESIGN -> "Number of Designs"
            BillingType.MONTHLY_PACKAGE -> "Months (1 = active)"
            else -> "Quantity"
        }

        val etQty = UiHelpers.addLabeledInput(
            this, content, qtyLabel,
            initial = if ((existing?.quantity ?: 0.0) > 0.0) BillingEngine.formatQuantity(existing!!.quantity) else if (bType == BillingType.FIXED_AMOUNT) "1" else "",
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL,
            hint = "0"
        )

        val etMins: EditText? = if (bType == BillingType.HOURLY || showTypeSelector) {
            val e = UiHelpers.addLabeledInput(
                this, minsGroup, "Extra Minutes (optional)",
                initial = "", inputType = InputType.TYPE_CLASS_NUMBER, hint = "0"
            )
            content.addView(minsGroup)
            e
        } else null

        val rateLabel = when (bType) {
            BillingType.HOURLY -> "Hourly Rate"
            BillingType.PER_QUESTION -> "Rate per Question"
            BillingType.PER_VIDEO -> "Rate per Video"
            BillingType.PER_PAGE -> "Rate per Page"
            BillingType.MONTHLY_PACKAGE -> "Monthly Package"
            BillingType.FIXED_AMOUNT -> "Amount"
            else -> "Rate"
        }
        val curRate = UiHelpers.addCurrencyInput(
            this, content, rateLabel,
            currencySymbol = currencySymbol,
            initialPaise = existing?.ratePaise ?: 0L,
            hint = "0.00"
        )

        val tvLiveTotal = TextView(this).apply {
            textSize = 18f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setTextColor(ContextCompat.getColor(this@BillEditorActivity, R.color.accent_link))
            setPadding(0, UiHelpers.dp(this@BillEditorActivity, 14), 0, 0)
        }
        content.addView(tvLiveTotal)

        fun computeLive(): Long {
            val chosenType = selType?.let { BillingType.ALL[it.selectedIndex] } ?: bType
            val baseQty = etQty.text.toString().toDoubleOrNull()?.coerceAtLeast(0.0) ?: if (BillingType.isFixedLike(chosenType)) 1.0 else 0.0
            val mins = etMins?.text?.toString()?.toIntOrNull()?.coerceAtLeast(0) ?: 0
            val qty = if (chosenType == BillingType.HOURLY && mins > 0) baseQty + (mins / 60.0) else baseQty
            val rate = curRate.paiseOrZero()
            val amt = BillingEngine.calculateItemAmountPaise(chosenType, qty, rate)
            tvLiveTotal.text = "Total: ${BillingEngine.formatCurrency(amt, currencySymbol)}"
            return amt
        }

        fun applyTypeVisibility(chosen: String) {
            minsGroup.visibility = if (chosen == BillingType.HOURLY) View.VISIBLE else View.GONE
            if (BillingType.isFixedLike(chosen) && etQty.text.isNullOrBlank()) {
                etQty.setText("1")
            }
            computeLive()
        }
        onTypeChangedCallback = { chosen -> applyTypeVisibility(chosen) }

        val calcWatcher = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) { computeLive() }
        }
        etQty.addTextChangedListener(calcWatcher)
        etMins?.addTextChangedListener(calcWatcher)
        curRate.editText.addTextChangedListener(calcWatcher)
        applyTypeVisibility(bType)

        val hasExtra = existing != null && (existing.completionDateMillis != null || existing.description.isNotBlank() || existing.reference.isNotBlank() || existing.notes.isNotBlank())
        val extra = UiHelpers.addExpandableSection(this, content, "Additional details", hasExtra)
        val completionDate = UiHelpers.addDatePickerField(this, extra, "Work Completion Date (optional)", existing?.completionDateMillis, allowFuture = false, optional = true)
        val etDesc = UiHelpers.addLabeledInput(this, extra, "Description", existing?.description.orEmpty())
        val etRef = UiHelpers.addLabeledInput(this, extra, "Reference", existing?.reference.orEmpty())
        val etItemNotes = UiHelpers.addLabeledInput(this, extra, "Internal Notes", existing?.notes.orEmpty(), imeAction = android.view.inputmethod.EditorInfo.IME_ACTION_DONE)

        UiHelpers.addPrimarySheetButton(this, content, if (index >= 0) "Update Item" else "Add to Bill") {
            val name = etName.text.toString().trim()
            if (name.isEmpty()) { etName.error = "Required"; etName.requestFocus(); return@addPrimarySheetButton }
            val chosenType = selType?.let { BillingType.ALL[it.selectedIndex] } ?: bType
            val baseQty = etQty.text.toString().toDoubleOrNull() ?: if (BillingType.isFixedLike(chosenType)) 1.0 else 0.0
            if (baseQty < 0.0) { etQty.error = "Cannot be negative"; etQty.requestFocus(); return@addPrimarySheetButton }
            val mins = etMins?.text?.toString()?.toIntOrNull()?.coerceAtLeast(0) ?: 0
            val qty = if (chosenType == BillingType.HOURLY && mins > 0) baseQty + (mins / 60.0) else baseQty
            val rate = when (val res = curRate.parseStrictPaise()) {
                is BillingEngine.CurrencyParseResult.Valid -> res.paise
                is BillingEngine.CurrencyParseResult.Empty -> 0L
                is BillingEngine.CurrencyParseResult.Invalid -> {
                    curRate.setError(res.message); curRate.editText.requestFocus(); return@addPrimarySheetButton
                }
            }
            val unit = etCustomUnit?.text?.toString()?.trim()?.ifEmpty { BillingType.defaultUnitFor(chosenType) }
                ?: existing?.unitLabel ?: BillingType.defaultUnitFor(chosenType)

            val item = (existing ?: BillItemEntity(billId = billId, section = ItemSection.SERVICE, itemName = name)).copy(
                section = ItemSection.SERVICE,
                itemName = name,
                billingType = chosenType,
                unitLabel = unit,
                quantity = qty,
                ratePaise = rate,
                amountPaise = BillingEngine.calculateItemAmountPaise(chosenType, qty, rate),
                completionDateMillis = completionDate.dateMillis,
                description = etDesc.text.toString().trim(),
                reference = etRef.text.toString().trim(),
                notes = etItemNotes.text.toString().trim()
            )
            if (index in serviceItems.indices) serviceItems[index] = item else serviceItems.add(item)
            sheet.dismiss()
            renderAllSections()
            updateLiveSummary()
            scheduleAutoSave()
        }
        sheet.show()
    }

    /**
     * Minimal Fixed Project Charge Sheet:
     * Default visible fields: Project Name + Agreed Amount.
     */
    private fun showFixedProjectSheet(existing: BillItemEntity?, index: Int) {
        val (sheet, content, _) = UiHelpers.createExpandedBottomSheet(
            this, if (index >= 0) "Edit Fixed Charge" else "Add Fixed Charge"
        )
        val etName = UiHelpers.addLabeledInput(this, content, "Project / Deliverable Name *", existing?.itemName.orEmpty(), hint = "e.g. New website module")
        val curCharge = UiHelpers.addCurrencyInput(
            this, content, "Agreed Amount *",
            currencySymbol = currencySymbol,
            initialPaise = existing?.ratePaise ?: 0L,
            hint = "0.00"
        )
        val hasExtra = existing != null && (existing.completionDateMillis != null || existing.description.isNotBlank() || existing.reference.isNotBlank() || existing.notes.isNotBlank())
        val extra = UiHelpers.addExpandableSection(this, content, "Additional details", hasExtra)
        val completionDate = UiHelpers.addDatePickerField(this, extra, "Work Completion Date (optional)", existing?.completionDateMillis, allowFuture = false, optional = true)
        val etDesc = UiHelpers.addLabeledInput(this, extra, "Short Description", existing?.description.orEmpty())
        val etRef = UiHelpers.addLabeledInput(this, extra, "Reference", existing?.reference.orEmpty(), imeAction = android.view.inputmethod.EditorInfo.IME_ACTION_DONE)

        UiHelpers.addPrimarySheetButton(this, content, if (index >= 0) "Update Charge" else "Add to Bill") {
            val name = etName.text.toString().trim()
            if (name.isEmpty()) { etName.error = "Required"; etName.requestFocus(); return@addPrimarySheetButton }
            val charge = when (val res = curCharge.parseStrictPaise()) {
                is BillingEngine.CurrencyParseResult.Valid -> res.paise
                else -> {
                    curCharge.setError("Enter a valid amount"); curCharge.editText.requestFocus(); return@addPrimarySheetButton
                }
            }
            if (charge <= 0L) { curCharge.setError("Enter a valid amount"); curCharge.editText.requestFocus(); return@addPrimarySheetButton }
            val item = (existing ?: BillItemEntity(billId = billId, section = ItemSection.PROJECT, itemName = name)).copy(
                section = ItemSection.PROJECT,
                itemName = name,
                description = etDesc.text.toString().trim(),
                billingType = BillingType.FIXED_AMOUNT,
                unitLabel = "project",
                quantity = 1.0,
                ratePaise = charge,
                amountPaise = charge,
                completionDateMillis = completionDate.dateMillis,
                reference = etRef.text.toString().trim()
            )
            if (index in serviceItems.indices) serviceItems[index] = item else serviceItems.add(item)
            sheet.dismiss()
            renderAllSections()
            updateLiveSummary()
            scheduleAutoSave()
        }
        sheet.show()
    }

    /**
     * Minimal Expense Sheet:
     * Default visible fields: Item Name, Quantity (default 1), Unit Price, Live Total.
     * Expandable: Category, Reimbursable toggle, Attach Receipt.
     */
    private fun showDynamicExpenseSheet(existing: ExpenseItemEntity?, index: Int) {
        val (sheet, content, _) = UiHelpers.createExpandedBottomSheet(
            this, if (index >= 0) "Edit Expense" else "Add Purchase / Expense"
        )
        val etName = UiHelpers.addLabeledInput(this, content, "Item Name *", existing?.itemName.orEmpty(), hint = "e.g. Pen drive, Domain, Printing")
        val etQty = UiHelpers.addLabeledInput(
            this, content, "Quantity",
            initial = BillingEngine.formatQuantity(existing?.quantity ?: 1.0),
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
        )
        val curPrice = UiHelpers.addCurrencyInput(
            this, content, "Unit Price *",
            currencySymbol = currencySymbol,
            initialPaise = existing?.unitPricePaise ?: 0L,
            hint = "0.00"
        )
        val tvTotal = TextView(this).apply {
            textSize = 17f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setTextColor(ContextCompat.getColor(this@BillEditorActivity, R.color.accent_link))
            setPadding(0, UiHelpers.dp(this@BillEditorActivity, 12), 0, 0)
        }
        content.addView(tvTotal)

        fun updateExpTotal() {
            val q = etQty.text.toString().toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0
            val p = curPrice.paiseOrZero()
            tvTotal.text = "Total: ${BillingEngine.formatCurrency(BillingEngine.calculateExpenseAmountPaise(q, p), currencySymbol)}"
        }
        val w = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) { updateExpTotal() }
        }
        etQty.addTextChangedListener(w)
        curPrice.editText.addTextChangedListener(w)
        updateExpTotal()

        val hasExtra = existing != null && (existing.purchaseDateMillis != null || existing.reference.isNotBlank() || existing.receiptAttachmentId != null || !existing.isReimbursable)
        val extra = UiHelpers.addExpandableSection(this, content, "Additional details & receipt", hasExtra)
        val purchaseDate = UiHelpers.addDatePickerField(this, extra, "Actual Purchase Date (optional)", existing?.purchaseDateMillis, allowFuture = false, optional = true)
        val repo = (application as WorkLedgerApp).repository
        val selCat = UiHelpers.addSmartDropdown(this, lifecycleScope, repo, extra, "Category", DropdownGroup.EXPENSE_CATEGORY, existing?.category ?: "Purchase")
        val etRef = UiHelpers.addLabeledInput(this, extra, "Purchase Reference", existing?.reference.orEmpty(), imeAction = android.view.inputmethod.EditorInfo.IME_ACTION_DONE)
        val cbReimb = UiHelpers.addSelectableCheckboxRow(
            this, extra,
            label = "Include in client bill",
            subtitle = "Reimbursable expense added to invoice total",
            initialChecked = existing?.isReimbursable ?: true
        )
        if (index in expenseItems.indices) {
            extra.addView(MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
                text = if (existing?.receiptAttachmentId != null) "Change Receipt Attachment" else "Attach Receipt (Image/PDF)"
                isAllCaps = false
                setOnClickListener {
                    sheet.dismiss()
                    pendingExpenseIndexForReceipt = index
                    pickReceiptLauncher.launch(arrayOf("image/*", "application/pdf"))
                }
            })
        }

        UiHelpers.addPrimarySheetButton(this, content, if (index >= 0) "Update Expense" else "Add Expense") {
            val name = etName.text.toString().trim()
            if (name.isEmpty()) { etName.error = "Required"; etName.requestFocus(); return@addPrimarySheetButton }
            val q = etQty.text.toString().toDoubleOrNull() ?: 1.0
            if (q <= 0.0) { etQty.error = "Must be > 0"; etQty.requestFocus(); return@addPrimarySheetButton }
            val price = when (val res = curPrice.parseStrictPaise()) {
                is BillingEngine.CurrencyParseResult.Valid -> res.paise
                else -> {
                    curPrice.setError("Enter a valid amount"); curPrice.editText.requestFocus(); return@addPrimarySheetButton
                }
            }
            if (price <= 0L) { curPrice.setError("Enter a valid amount"); curPrice.editText.requestFocus(); return@addPrimarySheetButton }
            val exp = (existing ?: ExpenseItemEntity(billId = billId, itemName = name)).copy(
                itemName = name,
                category = selCat.selectedValue.trim().ifEmpty { "Purchase" },
                purchaseDateMillis = purchaseDate.dateMillis,
                reference = etRef.text.toString().trim(),
                quantity = q,
                unitPricePaise = price,
                totalPaise = BillingEngine.calculateExpenseAmountPaise(q, price),
                isReimbursable = cbReimb.isChecked
            )
            if (index in expenseItems.indices) expenseItems[index] = exp else expenseItems.add(exp)
            sheet.dismiss()
            renderAllSections()
            updateLiveSummary()
            scheduleAutoSave()
        }
        sheet.show()
    }

    private fun updateLiveSummary() {
        val disc = BillingEngine.rupeesToPaise(etDiscount.text?.toString())
        val adj = BillingEngine.rupeesToPaise(etAdjustment.text?.toString())
        val tax = BillingEngine.rupeesToPaise(etTax.text?.toString())
        val totals = BillingEngine.calculateBillTotals(serviceItems, expenseItems, disc, adj, tax)

        val parts = mutableListOf<String>()
        val svcTotal = totals.serviceSubtotalPaise + totals.projectSubtotalPaise
        if (svcTotal > 0L) parts.add("Services ${BillingEngine.formatCurrency(svcTotal, currencySymbol)}")
        if (totals.reimbursableExpenseSubtotalPaise > 0L) parts.add("Expenses ${BillingEngine.formatCurrency(totals.reimbursableExpenseSubtotalPaise, currencySymbol)}")
        if (totals.discountPaise > 0L) parts.add("Disc −${BillingEngine.formatCurrency(totals.discountPaise, currencySymbol)}")

        tvSummaryBreakdown.text = if (parts.isNotEmpty()) parts.joinToString(" • ") else "Total payable"
        tvCurrentMonthTotal.text = BillingEngine.formatCurrency(totals.currentMonthTotalPaise, currencySymbol)

        val prev = details?.previousOutstandingPaise ?: 0L
        if (prev > 0L) {
            tvPreviousDueNote.visibility = View.VISIBLE
            tvPreviousDueNote.text = "+ Prev due ${BillingEngine.formatCurrency(prev, currencySymbol)}"
        } else {
            tvPreviousDueNote.visibility = View.GONE
        }
    }

    private fun scheduleAutoSave() {
        if (!isEditable()) return
        tvSaveStatus.text = "• Saving..."
        tvSaveStatus.setTextColor(ContextCompat.getColor(this, R.color.text_muted))
        autoSaveJob?.cancel()
        autoSaveJob = lifecycleScope.launch {
            delay(500)
            try {
                persistDraftInternal()
                withContext(Dispatchers.Main) {
                    tvSaveStatus.text = "• Saved"
                    tvSaveStatus.setTextColor(ContextCompat.getColor(this@BillEditorActivity, R.color.accent_success))
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    tvSaveStatus.text = "• Save failed"
                    tvSaveStatus.setTextColor(ContextCompat.getColor(this@BillEditorActivity, R.color.accent_error_text))
                }
            }
        }
    }

    private fun saveNowIfEditable(onDone: () -> Unit) {
        if (!isEditable()) { onDone(); return }
        autoSaveJob?.cancel()
        lifecycleScope.launch {
            try {
                persistDraftInternal()
                withContext(Dispatchers.Main) { onDone() }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    Toast.makeText(this@BillEditorActivity, "Failed to save draft: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private suspend fun persistDraftInternal() {
        val repo = (application as WorkLedgerApp).repository
        val disc = BillingEngine.rupeesToPaise(etDiscount.text?.toString())
        val adj = BillingEngine.rupeesToPaise(etAdjustment.text?.toString())
        val tax = BillingEngine.rupeesToPaise(etTax.text?.toString())
        repo.saveBillDraft(
            billId = billId,
            items = serviceItems,
            expenses = expenseItems,
            discountPaise = disc,
            adjustmentPaise = adj,
            taxPaise = tax,
            notes = etPublicNotes.text?.toString().orEmpty().trim(),
            internalNotes = etInternalNotes.text?.toString().orEmpty().trim(),
            dueDateMillis = draftDueDateMillis,
            issueDateMillis = draftIssueDateMillis
        )
    }

    private fun showHeaderOverflow(anchor: View) {
        val d = details ?: return
        val repo = (application as WorkLedgerApp).repository
        PopupMenu(this, anchor).apply {
            if (d.bill.status == BillStatus.DRAFT) {
                if (hasPreviousBill) menu.add(0, 1, 0, "Copy previous month")
                menu.add(0, 2, 1, "Delete draft")
            } else {
                menu.add(0, 3, 0, "Print invoice")
                if (d.bill.status != BillStatus.CANCELLED) {
                    menu.add(0, 4, 1, "Revise invoice")
                    menu.add(0, 5, 2, "Cancel invoice")
                }
            }
            setOnMenuItemClickListener { item ->
                when (item.itemId) {
                    1 -> lifecycleScope.launch {
                        val c = repo.copyPreviousMonthIntoBill(billId)
                        withContext(Dispatchers.Main) {
                            Toast.makeText(this@BillEditorActivity, "Copied $c services", Toast.LENGTH_SHORT).show()
                            loadBill()
                        }
                    }
                    2 -> MaterialAlertDialogBuilder(this@BillEditorActivity)
                        .setTitle("Delete Draft?")
                        .setMessage("This draft monthly bill will be permanently removed.")
                        .setNegativeButton("Cancel", null)
                        .setPositiveButton("Delete") { _, _ ->
                            lifecycleScope.launch {
                                repo.deleteDraftBill(billId)
                                withContext(Dispatchers.Main) { finish() }
                            }
                        }.show()
                    3 -> exportPdfAction("PRINT")
                    4 -> MaterialAlertDialogBuilder(this@BillEditorActivity)
                        .setTitle("Revise Finalised Invoice?")
                        .setMessage("This will reopen ${d.bill.invoiceNumber} as a Draft for controlled edits.")
                        .setNegativeButton("Cancel", null)
                        .setPositiveButton("Revise") { _, _ ->
                            lifecycleScope.launch {
                                repo.reopenBillForRevision(billId)
                                withContext(Dispatchers.Main) { loadBill() }
                            }
                        }.show()
                    5 -> MaterialAlertDialogBuilder(this@BillEditorActivity)
                        .setTitle("Cancel Invoice?")
                        .setMessage("Mark ${d.bill.invoiceNumber} as Cancelled? Historical record will remain preserved.")
                        .setNegativeButton("Keep", null)
                        .setPositiveButton("Cancel Invoice") { _, _ ->
                            lifecycleScope.launch {
                                repo.cancelBill(billId)
                                withContext(Dispatchers.Main) { loadBill() }
                            }
                        }.show()
                }
                true
            }
            show()
        }
    }

    private fun exportPdfAction(action: String) {
        val repo = (application as WorkLedgerApp).repository
        lifecycleScope.launch {
            val fresh = repo.getBillWithDetails(billId) ?: return@launch
            val settings = repo.getSettings()
            val docType = com.codemastersk.workledger.data.entity.DocumentType.COMBINED_INVOICE_REPORT
            val options = repo.getDocumentOptions(fresh.client.id, docType)
            val gen = InvoicePdfGenerator(this@BillEditorActivity)
            val file = withContext(Dispatchers.IO) {
                gen.generateInvoicePdf(fresh, settings, templateOverride = null, docType = docType, options = options)
            }
            withContext(Dispatchers.Main) {
                when (action) {
                    "SHARE" -> gen.sharePdf(file, "Invoice ${fresh.bill.invoiceNumber}")
                    "PRINT" -> gen.printPdf(this@BillEditorActivity, file, "Invoice_${fresh.bill.invoiceNumber}")
                    "DOWNLOAD" -> Toast.makeText(this@BillEditorActivity, "Saved: ${file.name}", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }
}
