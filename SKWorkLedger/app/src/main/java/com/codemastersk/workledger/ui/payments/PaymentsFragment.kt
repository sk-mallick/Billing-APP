package com.codemastersk.workledger.ui.payments

import android.graphics.Paint
import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.codemastersk.workledger.R
import com.codemastersk.workledger.WorkLedgerApp
import com.codemastersk.workledger.data.entity.PaymentMethod
import com.codemastersk.workledger.data.model.PaymentWithDetails
import com.codemastersk.workledger.domain.BillingEngine
import com.codemastersk.workledger.ui.ContextMenuAction
import com.codemastersk.workledger.ui.UiHelpers
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

class PaymentsFragment : Fragment() {

    private lateinit var summaryContainer: LinearLayout
    private lateinit var listContainer: LinearLayout
    private lateinit var tvSubtitle: TextView
    private lateinit var tvEmpty: TextView
    private val dateFmt = SimpleDateFormat("dd MMM yyyy", Locale.US)
    private val monthGroupFmt = SimpleDateFormat("MMMM yyyy", Locale.US)

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        return inflater.inflate(R.layout.fragment_list_screen, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val repo = (requireActivity().application as WorkLedgerApp).repository

        view.findViewById<TextView>(R.id.tvScreenTitle).text = "Payments"
        tvSubtitle = view.findViewById(R.id.tvScreenSubtitle)
        summaryContainer = view.findViewById(R.id.summaryContainer)
        listContainer = view.findViewById(R.id.listContainer)
        tvEmpty = view.findViewById(R.id.tvEmptyState)

        view.findViewById<ImageButton>(R.id.btnHeaderAdd).setOnClickListener {
            UiHelpers.showRecordPaymentDialog(requireContext(), viewLifecycleOwner.lifecycleScope, repo) {
                refresh()
            }
        }

        repo.observeAllPayments().observe(viewLifecycleOwner) { refresh() }
        repo.observeAllBills().observe(viewLifecycleOwner) { refresh() }
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun refresh() {
        if (!isAdded) return
        val repo = (requireActivity().application as WorkLedgerApp).repository
        viewLifecycleOwner.lifecycleScope.launch {
            val sym = repo.getSettings().currencySymbol.ifBlank { "₹" }
            val payments = repo.getPaymentsWithDetails()
            val activePayments = payments.filter { !it.payment.isReversed }
            val cal = Calendar.getInstance()
            val curMonth = cal.get(Calendar.MONTH)
            val curYear = cal.get(Calendar.YEAR)

            val receivedThisMonth = activePayments.filter { p ->
                val pc = Calendar.getInstance().apply { timeInMillis = p.payment.paymentDateMillis }
                pc.get(Calendar.MONTH) == curMonth && pc.get(Calendar.YEAR) == curYear
            }.sumOf { it.payment.amountPaise }

            val totalPending = repo.getBillsWithDetails()
                .filter { it.bill.status == "UNPAID" || it.bill.status == "PARTIALLY_PAID" }
                .sumOf { it.remainingBalancePaise }

            withContext(Dispatchers.Main) {
                if (!isAdded) return@withContext
                tvSubtitle.text = "${activePayments.size} ${if (activePayments.size == 1) "payment" else "payments"}"

                // Compact Summary Card: Received This Month (left) | Total Pending (right-aligned)
                summaryContainer.removeAllViews()
                val sumCard = MaterialCardView(requireContext(), null, com.google.android.material.R.attr.materialCardViewOutlinedStyle).apply {
                    radius = UiHelpers.dp(requireContext(), 12).toFloat()
                    cardElevation = 0f
                    strokeWidth = UiHelpers.dp(requireContext(), 1)
                    strokeColor = ContextCompat.getColor(requireContext(), R.color.border_default)
                    setCardBackgroundColor(ContextCompat.getColor(requireContext(), R.color.bg_surface_primary))
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        bottomMargin = UiHelpers.dp(requireContext(), 16)
                    }
                }
                val sumRow = LinearLayout(requireContext()).apply {
                    orientation = LinearLayout.HORIZONTAL
                    val p = UiHelpers.dp(requireContext(), 16)
                    setPadding(p, p, p, p)
                }
                val leftCol = LinearLayout(requireContext()).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                }
                leftCol.addView(TextView(requireContext()).apply {
                    text = "Received this month"
                    textSize = 12f
                    setTextColor(ContextCompat.getColor(requireContext(), R.color.text_muted))
                })
                leftCol.addView(TextView(requireContext()).apply {
                    text = BillingEngine.formatCurrency(receivedThisMonth, sym)
                    textSize = 20f
                    setTypeface(null, android.graphics.Typeface.BOLD)
                    setTextColor(ContextCompat.getColor(requireContext(), R.color.accent_success))
                })
                val rightCol = LinearLayout(requireContext()).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.END
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                }
                rightCol.addView(TextView(requireContext()).apply {
                    text = "Total pending"
                    textSize = 12f
                    gravity = Gravity.END
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    setTextColor(ContextCompat.getColor(requireContext(), R.color.text_muted))
                })
                rightCol.addView(TextView(requireContext()).apply {
                    text = BillingEngine.formatCurrency(totalPending, sym)
                    textSize = 20f
                    gravity = Gravity.END
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    setTypeface(null, android.graphics.Typeface.BOLD)
                    setTextColor(ContextCompat.getColor(requireContext(), R.color.accent_warning))
                })
                sumRow.addView(leftCol); sumRow.addView(rightCol)
                sumCard.addView(sumRow)
                summaryContainer.addView(sumCard)

                // Grouped Transactions by Actual Payment Received Month
                listContainer.removeAllViews()
                tvEmpty.visibility = if (payments.isEmpty()) View.VISIBLE else View.GONE
                tvEmpty.text = "No payments recorded yet."
                if (payments.isEmpty()) return@withContext

                val grouped = payments.groupBy { monthGroupFmt.format(Date(it.payment.paymentDateMillis)) }
                for ((monthLabel, monthPayments) in grouped) {
                    listContainer.addView(TextView(requireContext()).apply {
                        text = monthLabel
                        textSize = 13f
                        setTypeface(null, android.graphics.Typeface.BOLD)
                        setTextColor(ContextCompat.getColor(requireContext(), R.color.text_secondary))
                        setPadding(0, UiHelpers.dp(requireContext(), 4), 0, UiHelpers.dp(requireContext(), 8))
                    })

                    val card = MaterialCardView(requireContext(), null, com.google.android.material.R.attr.materialCardViewOutlinedStyle).apply {
                        radius = UiHelpers.dp(requireContext(), 12).toFloat()
                        cardElevation = 0f
                        strokeWidth = UiHelpers.dp(requireContext(), 1)
                        strokeColor = ContextCompat.getColor(requireContext(), R.color.border_default)
                        setCardBackgroundColor(ContextCompat.getColor(requireContext(), R.color.bg_surface_primary))
                        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                            bottomMargin = UiHelpers.dp(requireContext(), 14)
                        }
                    }
                    val col = LinearLayout(requireContext()).apply { orientation = LinearLayout.VERTICAL }
                    card.addView(col)

                    monthPayments.forEachIndexed { idx, p ->
                        if (idx > 0) {
                            col.addView(View(requireContext()).apply {
                                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, UiHelpers.dp(requireContext(), 1))
                                setBackgroundColor(ContextCompat.getColor(requireContext(), R.color.divider_subtle))
                            })
                        }
                        val reversed = p.payment.isReversed
                        val row = LinearLayout(requireContext()).apply {
                            orientation = LinearLayout.HORIZONTAL
                            gravity = Gravity.CENTER_VERTICAL
                            minimumHeight = UiHelpers.dp(requireContext(), 60)
                            alpha = if (reversed) 0.55f else 1f
                            setPadding(UiHelpers.dp(requireContext(), 14), UiHelpers.dp(requireContext(), 10), UiHelpers.dp(requireContext(), 6), UiHelpers.dp(requireContext(), 10))
                            setOnClickListener { showPaymentDetailSheet(p, sym) }
                        }
                        row.addView(ImageView(requireContext()).apply {
                            setImageResource(R.drawable.ic_payment_in)
                            imageTintList = ContextCompat.getColorStateList(requireContext(), if (reversed) R.color.text_muted else R.color.accent_success)
                            layoutParams = LinearLayout.LayoutParams(UiHelpers.dp(requireContext(), 20), UiHelpers.dp(requireContext(), 20))
                        })
                        val mid = LinearLayout(requireContext()).apply {
                            orientation = LinearLayout.VERTICAL
                            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                                marginStart = UiHelpers.dp(requireContext(), 12)
                            }
                        }
                        mid.addView(TextView(requireContext()).apply {
                            text = p.clientName
                            textSize = 14.5f
                            setTypeface(null, android.graphics.Typeface.BOLD)
                            setTextColor(ContextCompat.getColor(requireContext(), R.color.text_primary))
                        })
                        mid.addView(TextView(requireContext()).apply {
                            val tag = if (reversed) " • Reversed" else ""
                            text = "${dateFmt.format(Date(p.payment.paymentDateMillis))} • ${PaymentMethod.displayLabel(p.payment.method)}$tag"
                            textSize = 12f
                            setTextColor(ContextCompat.getColor(requireContext(), R.color.text_secondary))
                        })
                        row.addView(mid)
                        row.addView(TextView(requireContext()).apply {
                            text = "+${BillingEngine.formatCurrency(p.payment.amountPaise, sym)}"
                            textSize = 14.5f
                            setTypeface(null, android.graphics.Typeface.BOLD)
                            setTextColor(ContextCompat.getColor(requireContext(), if (reversed) R.color.text_muted else R.color.accent_success))
                            if (reversed) paintFlags = paintFlags or Paint.STRIKE_THRU_TEXT_FLAG
                        })
                        row.addView(ImageButton(requireContext()).apply {
                            setImageResource(R.drawable.ic_more_vert)
                            imageTintList = ContextCompat.getColorStateList(requireContext(), R.color.text_muted)
                            background = null
                            contentDescription = "Payment options"
                            layoutParams = LinearLayout.LayoutParams(UiHelpers.dp(requireContext(), 40), UiHelpers.dp(requireContext(), 40))
                            setOnClickListener { anchor ->
                                PopupMenu(requireContext(), anchor).apply {
                                    menu.add(0, 1, 0, "View details")
                                    if (!reversed) {
                                        menu.add(0, 2, 1, "Edit date or reference")
                                        menu.add(0, 3, 2, "Reverse payment")
                                    }
                                    setOnMenuItemClickListener { item ->
                                        when (item.itemId) {
                                            1 -> showPaymentDetailSheet(p, sym)
                                            2 -> showEditPaymentSheet(p)
                                            3 -> confirmReversePayment(p, sym)
                                        }
                                        true
                                    }
                                    show()
                                }
                            }
                        })
                        UiHelpers.attachLongPressMenu(
                            row, requireContext(), p.clientName,
                            "${BillingEngine.formatCurrency(p.payment.amountPaise, sym)} • ${dateFmt.format(Date(p.payment.paymentDateMillis))}"
                        ) {
                            buildList {
                                add(ContextMenuAction(R.drawable.ic_receipt, "View details & receipt") { showPaymentDetailSheet(p, sym) })
                                if (!reversed) {
                                    add(ContextMenuAction(R.drawable.ic_edit, "Edit date or reference") { showEditPaymentSheet(p) })
                                    add(ContextMenuAction(R.drawable.ic_close, "Reverse payment", destructive = true) { confirmReversePayment(p, sym) })
                                }
                            }
                        }
                        col.addView(row)
                    }
                    listContainer.addView(card)
                }
            }
        }
    }

    private fun showPaymentDetailSheet(p: PaymentWithDetails, sym: String) {
        val (sheet, content, _) = UiHelpers.createExpandedBottomSheet(requireContext(), "Payment Details")

        fun addDetailRow(label: String, value: String) {
            if (value.isBlank()) return
            val row = LinearLayout(requireContext()).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, UiHelpers.dp(requireContext(), 7), 0, UiHelpers.dp(requireContext(), 7))
            }
            row.addView(TextView(requireContext()).apply {
                text = label
                textSize = 13f
                setTextColor(ContextCompat.getColor(requireContext(), R.color.text_secondary))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            row.addView(TextView(requireContext()).apply {
                text = value
                textSize = 13.5f
                setTypeface(null, android.graphics.Typeface.BOLD)
                setTextColor(ContextCompat.getColor(requireContext(), R.color.text_primary))
            })
            content.addView(row)
        }

        addDetailRow("Client", p.clientName)
        addDetailRow("Amount", BillingEngine.formatCurrency(p.payment.amountPaise, sym))
        addDetailRow("Received Date", dateFmt.format(Date(p.payment.paymentDateMillis)))
        addDetailRow("Recorded On", dateFmt.format(Date(p.payment.createdAt)))
        addDetailRow("Method", PaymentMethod.displayLabel(p.payment.method))
        if (p.payment.transactionRef.isNotBlank()) addDetailRow("Reference", p.payment.transactionRef)
        if (p.allocatedBillNumbers.isNotEmpty()) addDetailRow("Allocated Bills", p.allocatedBillNumbers.joinToString(", "))
        if (p.payment.notes.isNotBlank()) addDetailRow("Notes", p.payment.notes)
        if (p.payment.isReversed) {
            addDetailRow("Status", "Reversed on ${p.payment.reversedAtMillis?.let { dateFmt.format(Date(it)) } ?: ""}")
            if (p.payment.reversalReason.isNotBlank()) addDetailRow("Reason", p.payment.reversalReason)
        }

        if (!p.payment.isReversed) {
            val cbShowDate = UiHelpers.addSelectableCheckboxRow(
                requireContext(), content, "Show actual payment date on receipt",
                initialChecked = true
            )

            UiHelpers.addPrimarySheetButton(requireContext(), content, "Share Payment Receipt PDF") {
                val repo = (requireActivity().application as WorkLedgerApp).repository
                viewLifecycleOwner.lifecycleScope.launch {
                    val settings = repo.getSettings()
                    val remaining = repo.getBillsWithDetails(clientId = p.payment.clientId)
                        .filter { it.bill.status == "UNPAID" || it.bill.status == "PARTIALLY_PAID" }
                        .sumOf { it.remainingBalancePaise }
                    val gen = com.codemastersk.workledger.pdf.InvoicePdfGenerator(requireContext())
                    val file = withContext(Dispatchers.IO) {
                        gen.generatePaymentReceiptPdf(
                            payment = p.payment,
                            clientName = p.clientName,
                            allocatedBillNumbers = p.allocatedBillNumbers,
                            remainingClientBalancePaise = remaining,
                            settings = settings,
                            showPaymentDate = cbShowDate.isChecked
                        )
                    }
                    withContext(Dispatchers.Main) {
                        sheet.dismiss()
                        gen.sharePdf(file, "Payment Receipt ${p.clientName}")
                    }
                }
            }
            content.addView(MaterialButton(requireContext(), null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
                text = "Edit Date / Reference"
                isAllCaps = false
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, UiHelpers.dp(requireContext(), 46)).apply {
                    topMargin = UiHelpers.dp(requireContext(), 8)
                }
                setOnClickListener {
                    sheet.dismiss()
                    showEditPaymentSheet(p)
                }
            })
            content.addView(MaterialButton(requireContext(), null, com.google.android.material.R.attr.borderlessButtonStyle).apply {
                text = "Reverse Payment"
                isAllCaps = false
                setTextColor(ContextCompat.getColor(requireContext(), R.color.accent_error_text))
                setOnClickListener {
                    sheet.dismiss()
                    confirmReversePayment(p, sym)
                }
            })
        }
        sheet.show()
    }

    private fun showEditPaymentSheet(p: PaymentWithDetails) {
        val repo = (requireActivity().application as WorkLedgerApp).repository
        val (sheet, content, _) = UiHelpers.createExpandedBottomSheet(requireContext(), "Edit Payment Details")
        val dateField = UiHelpers.addDatePickerField(
            requireContext(), content, "Actual Payment Received Date",
            initialMillis = p.payment.paymentDateMillis, allowFuture = false, optional = false
        )
        val methodIdx = PaymentMethod.ALL.indexOf(p.payment.method).coerceAtLeast(0)
        val selMethod = UiHelpers.addStyledSelector(
            requireContext(), content, "Payment Method",
            PaymentMethod.ALL.map { PaymentMethod.displayLabel(it) }, methodIdx
        )
        val etRef = UiHelpers.addLabeledInput(requireContext(), content, "Transaction Reference", p.payment.transactionRef)
        val etNotes = UiHelpers.addLabeledInput(requireContext(), content, "Notes", p.payment.notes)

        UiHelpers.addPrimarySheetButton(requireContext(), content, "Save Changes") {
            viewLifecycleOwner.lifecycleScope.launch {
                repo.updatePaymentMetadata(
                    paymentId = p.payment.id,
                    paymentDateMillis = dateField.dateMillis ?: p.payment.paymentDateMillis,
                    method = PaymentMethod.ALL[selMethod.selectedIndex],
                    transactionRef = etRef.text.toString(),
                    notes = etNotes.text.toString()
                )
                withContext(Dispatchers.Main) {
                    sheet.dismiss()
                    Toast.makeText(requireContext(), "Payment updated", Toast.LENGTH_SHORT).show()
                    refresh()
                }
            }
        }
        sheet.show()
    }

    private fun confirmReversePayment(p: PaymentWithDetails, sym: String) {
        val repo = (requireActivity().application as WorkLedgerApp).repository
        val box = UiHelpers.makeDialogFormContainer(requireContext())
        val etReason = UiHelpers.addLabeledInput(requireContext(), box, "Reversal Reason (optional)", hint = "e.g. Duplicate entry or wrong amount")
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Reverse Payment?")
            .setMessage("Reverse ${BillingEngine.formatCurrency(p.payment.amountPaise, sym)} from ${p.clientName}? This removes its bill allocations and recalculates balances while keeping an audit record.")
            .setView(box)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Reverse Payment") { _, _ ->
                viewLifecycleOwner.lifecycleScope.launch {
                    repo.reversePayment(p.payment.id, etReason.text.toString())
                    withContext(Dispatchers.Main) {
                        Toast.makeText(requireContext(), "Payment reversed", Toast.LENGTH_SHORT).show()
                        refresh()
                    }
                }
            }
            .show()
    }
}
