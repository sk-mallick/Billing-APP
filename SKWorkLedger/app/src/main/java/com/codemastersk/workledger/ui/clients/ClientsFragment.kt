package com.codemastersk.workledger.ui.clients

import android.content.Intent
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
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.codemastersk.workledger.R
import com.codemastersk.workledger.WorkLedgerApp
import com.codemastersk.workledger.domain.BillingEngine
import com.codemastersk.workledger.ui.ContextMenuAction
import com.codemastersk.workledger.ui.UiHelpers
import com.codemastersk.workledger.ui.billing.BillEditorActivity
import com.google.android.material.card.MaterialCardView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.util.Calendar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ClientsFragment : Fragment() {

    private var showArchived = false
    private lateinit var listContainer: LinearLayout
    private lateinit var tvSubtitle: TextView
    private lateinit var tvEmpty: TextView

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        return inflater.inflate(R.layout.fragment_list_screen, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val repo = (requireActivity().application as WorkLedgerApp).repository

        view.findViewById<TextView>(R.id.tvScreenTitle).text = "Clients"
        tvSubtitle = view.findViewById(R.id.tvScreenSubtitle)
        listContainer = view.findViewById(R.id.listContainer)
        tvEmpty = view.findViewById(R.id.tvEmptyState)

        view.findViewById<ImageButton>(R.id.btnHeaderAdd).setOnClickListener {
            UiHelpers.showClientFormDialog(requireContext(), viewLifecycleOwner.lifecycleScope, repo) { id ->
                refresh()
                startActivity(Intent(requireContext(), ClientDetailActivity::class.java).putExtra("client_id", id))
            }
        }

        val btnOverflow = view.findViewById<ImageButton>(R.id.btnHeaderOverflow)
        btnOverflow.visibility = View.VISIBLE
        btnOverflow.setOnClickListener { anchor ->
            PopupMenu(requireContext(), anchor).apply {
                menu.add(if (showArchived) "Hide archived clients" else "Show archived clients")
                setOnMenuItemClickListener {
                    showArchived = !showArchived
                    refresh()
                    true
                }
                show()
            }
        }

        repo.observeAllClients().observe(viewLifecycleOwner) { refresh() }
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun refresh() {
        if (!isAdded) return
        val repo = (requireActivity().application as WorkLedgerApp).repository
        viewLifecycleOwner.lifecycleScope.launch {
            val clients = repo.getAllClients(includeArchived = showArchived)
            val sym = repo.getSettings().currencySymbol.ifBlank { "₹" }
            val billsByClient = repo.getBillsWithDetails().groupBy { it.bill.clientId }

            withContext(Dispatchers.Main) {
                if (!isAdded) return@withContext
                tvSubtitle.text = "${clients.size} ${if (showArchived) "total" else "active"}"
                listContainer.removeAllViews()
                tvEmpty.visibility = if (clients.isEmpty()) View.VISIBLE else View.GONE
                tvEmpty.text = "No clients yet. Tap + to add your first client."
                if (clients.isEmpty()) return@withContext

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

                clients.forEachIndexed { idx, c ->
                    if (idx > 0) {
                        col.addView(View(requireContext()).apply {
                            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, UiHelpers.dp(requireContext(), 1))
                            setBackgroundColor(ContextCompat.getColor(requireContext(), R.color.divider_subtle))
                        })
                    }
                    val outstanding = billsByClient[c.id].orEmpty().sumOf { it.remainingBalancePaise }
                    val row = LinearLayout(requireContext()).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        minimumHeight = UiHelpers.dp(requireContext(), 64)
                        setPadding(UiHelpers.dp(requireContext(), 14), UiHelpers.dp(requireContext(), 12), UiHelpers.dp(requireContext(), 14), UiHelpers.dp(requireContext(), 12))
                        setOnClickListener {
                            startActivity(Intent(requireContext(), ClientDetailActivity::class.java).putExtra("client_id", c.id))
                        }
                    }

                    val avatar = TextView(requireContext()).apply {
                        gravity = Gravity.CENTER
                        textSize = 13f
                        setTypeface(null, android.graphics.Typeface.BOLD)
                        layoutParams = LinearLayout.LayoutParams(UiHelpers.dp(requireContext(), 42), UiHelpers.dp(requireContext(), 42))
                    }
                    UiHelpers.styleClientAvatar(avatar, c.id, c.initials, c.name)

                    val textCol = LinearLayout(requireContext()).apply {
                        orientation = LinearLayout.VERTICAL
                        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                            marginStart = UiHelpers.dp(requireContext(), 12)
                            marginEnd = UiHelpers.dp(requireContext(), 8)
                        }
                    }
                    textCol.addView(TextView(requireContext()).apply {
                        text = if (c.isArchived) "${c.name} (Archived)" else c.name
                        textSize = 15f
                        setTypeface(null, android.graphics.Typeface.BOLD)
                        setTextColor(ContextCompat.getColor(requireContext(), R.color.text_primary))
                    })
                    if (c.businessCategory.isNotBlank()) {
                        textCol.addView(TextView(requireContext()).apply {
                            text = c.businessCategory
                            textSize = 12.5f
                            setTextColor(ContextCompat.getColor(requireContext(), R.color.text_secondary))
                        })
                    }

                    row.addView(avatar)
                    row.addView(textCol)

                    if (outstanding > 0L) {
                        row.addView(TextView(requireContext()).apply {
                            text = BillingEngine.formatCurrency(outstanding, sym)
                            textSize = 14f
                            setTypeface(null, android.graphics.Typeface.BOLD)
                            setTextColor(ContextCompat.getColor(requireContext(), R.color.accent_warning))
                            setPadding(0, 0, UiHelpers.dp(requireContext(), 6), 0)
                        })
                    }

                    row.addView(ImageView(requireContext()).apply {
                        setImageResource(R.drawable.ic_chevron_right)
                        imageTintList = ContextCompat.getColorStateList(requireContext(), R.color.text_muted)
                        layoutParams = LinearLayout.LayoutParams(UiHelpers.dp(requireContext(), 20), UiHelpers.dp(requireContext(), 20))
                    })

                    UiHelpers.attachLongPressMenu(
                        row, requireContext(), c.name,
                        c.businessCategory.ifBlank { if (c.isArchived) "Archived client" else "Active client" }
                    ) {
                        val cal = Calendar.getInstance()
                        listOf(
                            ContextMenuAction(R.drawable.ic_edit, "Edit client") {
                                UiHelpers.showClientFormDialog(requireContext(), viewLifecycleOwner.lifecycleScope, repo, existing = c) { refresh() }
                            },
                            ContextMenuAction(R.drawable.ic_add, "Create monthly bill") {
                                UiHelpers.showCreateBillDialog(
                                    requireContext(), viewLifecycleOwner.lifecycleScope, repo,
                                    cal.get(Calendar.MONTH) + 1, cal.get(Calendar.YEAR), c.id
                                ) { billId ->
                                    startActivity(Intent(requireContext(), BillEditorActivity::class.java).putExtra("bill_id", billId))
                                }
                            },
                            ContextMenuAction(R.drawable.ic_bills, "View billing history") {
                                startActivity(
                                    Intent(requireContext(), ClientDetailActivity::class.java)
                                        .putExtra("client_id", c.id)
                                        .putExtra("initial_tab", 1)
                                )
                            },
                            ContextMenuAction(
                                R.drawable.ic_archive,
                                if (c.isArchived) "Restore client" else "Archive client",
                                destructive = !c.isArchived
                            ) {
                                val titleText = if (c.isArchived) "Restore ${c.name}?" else "Archive ${c.name}?"
                                val msgText = if (c.isArchived) {
                                    "This client will return to your active client list."
                                } else {
                                    "Archived clients are hidden from active billing but all historical invoices and payment records remain safely preserved."
                                }
                                MaterialAlertDialogBuilder(requireContext())
                                    .setTitle(titleText)
                                    .setMessage(msgText)
                                    .setNegativeButton("Cancel", null)
                                    .setPositiveButton(if (c.isArchived) "Restore" else "Archive") { _, _ ->
                                        viewLifecycleOwner.lifecycleScope.launch {
                                            repo.setClientArchived(c.id, !c.isArchived)
                                            withContext(Dispatchers.Main) { refresh() }
                                        }
                                    }.show()
                            }
                        )
                    }
                    col.addView(row)
                }
                listContainer.addView(card)
            }
        }
    }
}
