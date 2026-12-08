package com.codemastersk.workledger.ui.clients

import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import com.codemastersk.workledger.R
import com.codemastersk.workledger.WorkLedgerApp
import com.codemastersk.workledger.data.entity.BillingType
import com.codemastersk.workledger.data.entity.ClientEntity
import com.codemastersk.workledger.data.entity.ClientServiceEntity
import com.codemastersk.workledger.data.entity.PaymentMethod
import com.codemastersk.workledger.data.model.BillWithDetails
import com.codemastersk.workledger.data.model.PaymentWithDetails
import com.codemastersk.workledger.domain.BillingEngine
import com.codemastersk.workledger.ui.ContextMenuAction
import com.codemastersk.workledger.ui.UiHelpers
import com.codemastersk.workledger.ui.billing.BillEditorActivity
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.tabs.TabLayout
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

class ClientDetailActivity : AppCompatActivity() {

    private var clientId: Long = 0L
    private var currentClient: ClientEntity? = null
    private var currentTab = 0
    private var currencySymbol = "₹"

    private var servicesCache: List<ClientServiceEntity> = emptyList()
    private var packagesCache: List<com.codemastersk.workledger.data.entity.MonthlyPackageEntity> = emptyList()
    private var billsCache: List<BillWithDetails> = emptyList()
    private var paymentsCache: List<PaymentWithDetails> = emptyList()
    private val gson = com.google.gson.Gson()

    private lateinit var btnQuickAction: MaterialButton
    private lateinit var tabContentContainer: LinearLayout
    private val dateFmt = SimpleDateFormat("dd MMM yyyy", Locale.US)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_client_detail)

        val root = findViewById<View>(R.id.rootClientDetail)
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        clientId = intent.getLongExtra("client_id", 0L)
        if (clientId == 0L) { finish(); return }

        val repo = (application as WorkLedgerApp).repository
        btnQuickAction = findViewById(R.id.btnQuickAction)
        tabContentContainer = findViewById(R.id.tabContentContainer)

        findViewById<ImageButton>(R.id.btnBack).setOnClickListener { finish() }

        findViewById<ImageButton>(R.id.btnOverflow).setOnClickListener { anchor ->
            val c = currentClient ?: return@setOnClickListener
            PopupMenu(this, anchor).apply {
                menu.add(0, 1, 0, "Edit client")
                menu.add(0, 3, 1, "Add Monthly Package")
                menu.add(0, 4, 2, "Date-Range Statement PDF")
                menu.add(0, 2, 3, if (c.isArchived) "Restore client" else "Archive client")
                setOnMenuItemClickListener { item ->
                    when (item.itemId) {
                        1 -> UiHelpers.showClientFormDialog(this@ClientDetailActivity, lifecycleScope, repo, c) { refresh() }
                        2 -> lifecycleScope.launch {
                            repo.setClientArchived(c.id, !c.isArchived)
                            withContext(Dispatchers.Main) { refresh() }
                        }
                        3 -> showMonthlyPackageSheet(null)
                        4 -> showDateRangeStatementSheet(c)
                    }
                    true
                }
                show()
            }
        }

        val tabLayout = findViewById<TabLayout>(R.id.tabLayout)
        tabLayout.addTab(tabLayout.newTab().setText("Services"))
        tabLayout.addTab(tabLayout.newTab().setText("Bills"))
        tabLayout.addTab(tabLayout.newTab().setText("Payments"))
        tabLayout.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab?) {
                currentTab = tab?.position ?: 0
                updateQuickActionForTab()
                renderActiveTab()
            }
            override fun onTabUnselected(tab: TabLayout.Tab?) {}
            override fun onTabReselected(tab: TabLayout.Tab?) {}
        })

        val initialTab = intent.getIntExtra("initial_tab", 0).coerceIn(0, 2)
        if (initialTab != 0) {
            currentTab = initialTab
            tabLayout.getTabAt(initialTab)?.select()
        }

        btnQuickAction.setOnClickListener {
            when (currentTab) {
                0 -> showServiceFormSheet(null)
                1 -> {
                    val cal = Calendar.getInstance()
                    UiHelpers.showCreateBillDialog(
                        this, lifecycleScope, repo,
                        cal.get(Calendar.MONTH) + 1, cal.get(Calendar.YEAR), clientId
                    ) { billId ->
                        startActivity(Intent(this, BillEditorActivity::class.java).putExtra("bill_id", billId))
                    }
                }
                2 -> UiHelpers.showRecordPaymentDialog(this, lifecycleScope, repo, preselectedClientId = clientId) {
                    refresh()
                }
            }
        }

        updateQuickActionForTab()
        refresh()
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun updateQuickActionForTab() {
        btnQuickAction.text = when (currentTab) {
            0 -> "+ Service"
            1 -> "+ Bill"
            else -> "+ Payment"
        }
    }

    private fun refresh() {
        val repo = (application as WorkLedgerApp).repository
        lifecycleScope.launch {
            val client = repo.getClientById(clientId) ?: run { finish(); return@launch }
            currentClient = client
            currencySymbol = repo.getSettings().currencySymbol.ifBlank { "₹" }
            servicesCache = repo.getServicesForClient(clientId)
            packagesCache = repo.getPackagesForClient(clientId)
            billsCache = repo.getBillsWithDetails(clientId = clientId)
            paymentsCache = repo.getPaymentsWithDetails(clientId = clientId)
            val outstanding = billsCache.sumOf { it.remainingBalancePaise }

            withContext(Dispatchers.Main) {
                findViewById<TextView>(R.id.tvTitle).text = client.name
                UiHelpers.styleClientAvatar(findViewById(R.id.tvAvatar), client.id, client.initials, client.name)
                findViewById<TextView>(R.id.tvClientCategory).text = client.businessCategory.ifBlank { "Client" }

                val tvDue = findViewById<TextView>(R.id.tvClientOutstanding)
                if (outstanding > 0L) {
                    tvDue.visibility = View.VISIBLE
                    tvDue.text = "Pending ${BillingEngine.formatCurrency(outstanding, currencySymbol)}"
                } else {
                    tvDue.visibility = View.GONE
                }
                renderActiveTab()
            }
        }
    }

    private fun renderActiveTab() {
        tabContentContainer.removeAllViews()
        when (currentTab) {
            0 -> renderServicesTab()
            1 -> renderBillsTab()
            2 -> renderPaymentsTab()
        }
    }

    private fun makeContainerCard(): Pair<MaterialCardView, LinearLayout> {
        val card = MaterialCardView(this, null, com.google.android.material.R.attr.materialCardViewOutlinedStyle).apply {
            radius = UiHelpers.dp(this@ClientDetailActivity, 12).toFloat()
            cardElevation = 0f
            strokeWidth = UiHelpers.dp(this@ClientDetailActivity, 1)
            strokeColor = ContextCompat.getColor(this@ClientDetailActivity, R.color.border_default)
            setCardBackgroundColor(ContextCompat.getColor(this@ClientDetailActivity, R.color.bg_surface_primary))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        card.addView(col)
        return card to col
    }

    private fun addDivider(col: LinearLayout) {
        col.addView(View(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, UiHelpers.dp(this@ClientDetailActivity, 1))
            setBackgroundColor(ContextCompat.getColor(this@ClientDetailActivity, R.color.divider_subtle))
        })
    }

    private fun renderServicesTab() {
        if (servicesCache.isEmpty()) {
            addEmptyState("No services configured yet. Tap + Service to add one.")
            return
        }
        val (card, col) = makeContainerCard()
        servicesCache.forEachIndexed { idx, svc ->
            if (idx > 0) addDivider(col)
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = UiHelpers.dp(this@ClientDetailActivity, 56)
                setPadding(UiHelpers.dp(this@ClientDetailActivity, 14), UiHelpers.dp(this@ClientDetailActivity, 10), UiHelpers.dp(this@ClientDetailActivity, 12), UiHelpers.dp(this@ClientDetailActivity, 10))
                setOnClickListener { showServiceFormSheet(svc) }
            }
            val icon = ImageView(this).apply {
                setImageResource(UiHelpers.iconForService(svc.name, svc.billingType))
                imageTintList = ContextCompat.getColorStateList(this@ClientDetailActivity, R.color.text_secondary)
                layoutParams = LinearLayout.LayoutParams(UiHelpers.dp(this@ClientDetailActivity, 20), UiHelpers.dp(this@ClientDetailActivity, 20))
            }
            val tvName = TextView(this).apply {
                text = if (svc.isActive) svc.name else "${svc.name} (Inactive)"
                textSize = 14.5f
                setTextColor(ContextCompat.getColor(this@ClientDetailActivity, if (svc.isActive) R.color.text_primary else R.color.text_muted))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginStart = UiHelpers.dp(this@ClientDetailActivity, 12)
                    marginEnd = UiHelpers.dp(this@ClientDetailActivity, 8)
                }
            }
            val rateLabel = if (svc.defaultRatePaise > 0L) {
                if (svc.billingType == BillingType.FIXED_AMOUNT) BillingEngine.formatCurrency(svc.defaultRatePaise, currencySymbol)
                else "${BillingEngine.formatCurrency(svc.defaultRatePaise, currencySymbol)}/${UiHelpers.formatShortUnit(svc.defaultUnit)}"
            } else "Custom"
            val tvRate = TextView(this).apply {
                text = rateLabel
                textSize = 13.5f
                setTypeface(null, android.graphics.Typeface.BOLD)
                setTextColor(ContextCompat.getColor(this@ClientDetailActivity, if (svc.defaultRatePaise > 0L) R.color.text_primary else R.color.text_muted))
                setPadding(0, 0, UiHelpers.dp(this@ClientDetailActivity, 4), 0)
            }
            val chev = ImageView(this).apply {
                setImageResource(R.drawable.ic_chevron_right)
                imageTintList = ContextCompat.getColorStateList(this@ClientDetailActivity, R.color.text_muted)
                layoutParams = LinearLayout.LayoutParams(UiHelpers.dp(this@ClientDetailActivity, 18), UiHelpers.dp(this@ClientDetailActivity, 18))
            }
            row.addView(icon); row.addView(tvName); row.addView(tvRate); row.addView(chev)
            UiHelpers.attachLongPressMenu(row, this, svc.name, rateLabel) {
                val repo = (application as WorkLedgerApp).repository
                listOf(
                    ContextMenuAction(R.drawable.ic_edit, "Edit service") { showServiceFormSheet(svc) },
                    ContextMenuAction(R.drawable.ic_bills, "Duplicate service") {
                        showServiceFormSheet(svc.copy(id = 0L, name = "${svc.name} (Copy)"))
                    },
                    ContextMenuAction(R.drawable.ic_archive, if (svc.isActive) "Archive service" else "Activate service") {
                        lifecycleScope.launch {
                            repo.saveClientService(svc.copy(isActive = !svc.isActive))
                            withContext(Dispatchers.Main) { refresh() }
                        }
                    },
                    ContextMenuAction(R.drawable.ic_close, "Delete service", destructive = true) {
                        MaterialAlertDialogBuilder(this)
                            .setTitle("Delete \"${svc.name}\"?")
                            .setMessage("This removes the service from the client's catalogue. Previously issued invoices and historical billing records will not be altered.")
                            .setNegativeButton("Cancel", null)
                            .setPositiveButton("Delete") { _, _ ->
                                lifecycleScope.launch {
                                    repo.deleteClientService(svc)
                                    withContext(Dispatchers.Main) { refresh() }
                                }
                            }.show()
                    }
                )
            }
            col.addView(row)
        }
        tabContentContainer.addView(card)

        // Monthly Packages section (e.g. RNDC Monthly Creative Package)
        if (packagesCache.isNotEmpty()) {
            tabContentContainer.addView(TextView(this).apply {
                text = "Monthly Packages"
                textSize = 15f
                setTypeface(null, android.graphics.Typeface.BOLD)
                setTextColor(ContextCompat.getColor(this@ClientDetailActivity, R.color.text_primary))
                setPadding(0, UiHelpers.dp(this@ClientDetailActivity, 18), 0, UiHelpers.dp(this@ClientDetailActivity, 8))
            })
            val (pkgCard, pkgCol) = makeContainerCard()
            packagesCache.forEachIndexed { idx, pkg ->
                if (idx > 0) addDivider(pkgCol)
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    minimumHeight = UiHelpers.dp(this@ClientDetailActivity, 58)
                    setPadding(UiHelpers.dp(this@ClientDetailActivity, 14), UiHelpers.dp(this@ClientDetailActivity, 10), UiHelpers.dp(this@ClientDetailActivity, 12), UiHelpers.dp(this@ClientDetailActivity, 10))
                    setOnClickListener { showMonthlyPackageSheet(pkg) }
                }
                val targetsType = object : com.google.gson.reflect.TypeToken<List<com.codemastersk.workledger.data.model.PackageDeliverableTarget>>() {}.type
                val targets: List<com.codemastersk.workledger.data.model.PackageDeliverableTarget> =
                    runCatching { gson.fromJson<List<com.codemastersk.workledger.data.model.PackageDeliverableTarget>>(pkg.deliverablesJson, targetsType) }.getOrDefault(emptyList())
                val left = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                }
                left.addView(TextView(this).apply {
                    text = pkg.name
                    textSize = 14.5f
                    setTypeface(null, android.graphics.Typeface.BOLD)
                    setTextColor(ContextCompat.getColor(this@ClientDetailActivity, R.color.text_primary))
                })
                left.addView(TextView(this).apply {
                    text = "${targets.sumOf { it.targetQty }} monthly deliverables • From ${BillingEngine.monthShort(pkg.effectiveMonth)} ${pkg.effectiveYear}"
                    textSize = 12f
                    setTextColor(ContextCompat.getColor(this@ClientDetailActivity, R.color.text_secondary))
                })
                val priceStr = if (pkg.monthlyPricePaise > 0L) "${BillingEngine.formatCurrency(pkg.monthlyPricePaise, currencySymbol)}/mo" else "Set price"
                val tvPrice = TextView(this).apply {
                    text = priceStr
                    textSize = 13.5f
                    setTypeface(null, android.graphics.Typeface.BOLD)
                    setTextColor(ContextCompat.getColor(this@ClientDetailActivity, if (pkg.monthlyPricePaise > 0L) R.color.accent_link else R.color.accent_warning))
                }
                row.addView(left); row.addView(tvPrice)
                pkgCol.addView(row)
            }
            tabContentContainer.addView(pkgCard)
        }
    }

    private fun renderBillsTab() {
        if (billsCache.isEmpty()) {
            addEmptyState("No monthly bills for this client yet.")
            return
        }
        val (card, col) = makeContainerCard()
        billsCache.forEachIndexed { idx, b ->
            if (idx > 0) addDivider(col)
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = UiHelpers.dp(this@ClientDetailActivity, 60)
                setPadding(UiHelpers.dp(this@ClientDetailActivity, 14), UiHelpers.dp(this@ClientDetailActivity, 10), UiHelpers.dp(this@ClientDetailActivity, 12), UiHelpers.dp(this@ClientDetailActivity, 10))
                setOnClickListener {
                    startActivity(Intent(this@ClientDetailActivity, BillEditorActivity::class.java).putExtra("bill_id", b.bill.id))
                }
            }
            val left = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            left.addView(TextView(this).apply {
                text = BillingEngine.periodLabel(b.bill.billingMonth, b.bill.billingYear)
                textSize = 14.5f
                setTypeface(null, android.graphics.Typeface.BOLD)
                setTextColor(ContextCompat.getColor(this@ClientDetailActivity, R.color.text_primary))
            })
            left.addView(TextView(this).apply {
                text = b.bill.invoiceNumber
                textSize = 12f
                setTextColor(ContextCompat.getColor(this@ClientDetailActivity, R.color.text_muted))
            })
            val right = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.END
                setPadding(0, 0, UiHelpers.dp(this@ClientDetailActivity, 6), 0)
            }
            right.addView(TextView(this).apply {
                text = BillingEngine.formatCurrency(b.bill.totalAmountPaise, currencySymbol)
                textSize = 14.5f
                setTypeface(null, android.graphics.Typeface.BOLD)
                setTextColor(ContextCompat.getColor(this@ClientDetailActivity, R.color.text_primary))
            })
            right.addView(TextView(this).apply {
                text = com.codemastersk.workledger.data.entity.BillStatus.displayLabel(b.bill.status)
                textSize = 11.5f
                setTextColor(ContextCompat.getColor(this@ClientDetailActivity, UiHelpers.statusTextColorRes(b.bill.status)))
            })
            row.addView(left); row.addView(right)
            row.addView(ImageView(this).apply {
                setImageResource(R.drawable.ic_chevron_right)
                imageTintList = ContextCompat.getColorStateList(this@ClientDetailActivity, R.color.text_muted)
                layoutParams = LinearLayout.LayoutParams(UiHelpers.dp(this@ClientDetailActivity, 18), UiHelpers.dp(this@ClientDetailActivity, 18))
            })
            col.addView(row)
        }
        tabContentContainer.addView(card)

    }

    private fun renderPaymentsTab() {
        if (paymentsCache.isEmpty()) {
            addEmptyState("No payments recorded for this client yet.")
            return
        }
        val (card, col) = makeContainerCard()
        paymentsCache.forEachIndexed { idx, p ->
            if (idx > 0) addDivider(col)
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = UiHelpers.dp(this@ClientDetailActivity, 58)
                setPadding(UiHelpers.dp(this@ClientDetailActivity, 14), UiHelpers.dp(this@ClientDetailActivity, 10), UiHelpers.dp(this@ClientDetailActivity, 14), UiHelpers.dp(this@ClientDetailActivity, 10))
            }
            val icon = ImageView(this).apply {
                setImageResource(R.drawable.ic_payment_in)
                imageTintList = ContextCompat.getColorStateList(this@ClientDetailActivity, R.color.accent_success)
                layoutParams = LinearLayout.LayoutParams(UiHelpers.dp(this@ClientDetailActivity, 20), UiHelpers.dp(this@ClientDetailActivity, 20))
            }
            val left = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginStart = UiHelpers.dp(this@ClientDetailActivity, 12)
                }
            }
            left.addView(TextView(this).apply {
                text = PaymentMethod.displayLabel(p.payment.method)
                textSize = 14.5f
                setTextColor(ContextCompat.getColor(this@ClientDetailActivity, R.color.text_primary))
            })
            left.addView(TextView(this).apply {
                text = dateFmt.format(Date(p.payment.paymentDateMillis))
                textSize = 12f
                setTextColor(ContextCompat.getColor(this@ClientDetailActivity, R.color.text_muted))
            })
            val amt = TextView(this).apply {
                text = "+${BillingEngine.formatCurrency(p.payment.amountPaise, currencySymbol)}"
                textSize = 14.5f
                setTypeface(null, android.graphics.Typeface.BOLD)
                setTextColor(ContextCompat.getColor(this@ClientDetailActivity, R.color.accent_success))
            }
            row.addView(icon); row.addView(left); row.addView(amt)
            col.addView(row)
        }
        tabContentContainer.addView(card)

    }

    private fun addEmptyState(msg: String) {
        tabContentContainer.addView(TextView(this).apply {
            text = msg
            gravity = Gravity.CENTER
            textSize = 13.5f
            setTextColor(ContextCompat.getColor(this@ClientDetailActivity, R.color.text_muted))
            setPadding(UiHelpers.dp(this@ClientDetailActivity, 16), UiHelpers.dp(this@ClientDetailActivity, 40), UiHelpers.dp(this@ClientDetailActivity, 16), UiHelpers.dp(this@ClientDetailActivity, 40))
        })
    }

    /**
     * Compact Add/Edit Service Bottom Sheet:
     * Default visible fields: Service Name, Billing Type, Rate.
     * Custom Unit shown ONLY when Custom Unit is selected.
     * Category & Description tucked into expandable Advanced options.
     */
    private fun showServiceFormSheet(existing: ClientServiceEntity?) {
        val repo = (application as WorkLedgerApp).repository
        val (sheet, content, _) = UiHelpers.createExpandedBottomSheet(this, if (existing == null) "Add Service" else "Edit Service")

        val etName = UiHelpers.addLabeledInput(this, content, "Service Name *", existing?.name.orEmpty(), hint = "e.g. Website maintenance")
        val typeIdx = existing?.let { BillingType.ALL.indexOf(it.billingType).coerceAtLeast(0) } ?: 0
        val customUnitWrap = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val etUnit = UiHelpers.addLabeledInput(this, customUnitWrap, "Custom Unit Name", existing?.defaultUnit ?: "unit", hint = "e.g. session, batch")
        customUnitWrap.visibility = if (existing?.billingType == BillingType.CUSTOM_UNIT) View.VISIBLE else View.GONE

        val selType = UiHelpers.addStyledSelector(this, content, "Billing Type", BillingType.ALL.map { BillingType.displayLabel(it) }, typeIdx) { pos ->
            customUnitWrap.visibility = if (BillingType.ALL[pos] == BillingType.CUSTOM_UNIT) View.VISIBLE else View.GONE
        }
        content.addView(customUnitWrap)

        val curRate = UiHelpers.addCurrencyInput(
            this, content, "Default Rate (leave blank for Custom)",
            currencySymbol = currencySymbol,
            initialPaise = existing?.defaultRatePaise ?: 0L,
            hint = "Custom"
        )

        val adv = UiHelpers.addExpandableSection(this, content, "Advanced options")
        val tplList = com.codemastersk.workledger.data.entity.BillingTemplate.SERVICE_TEMPLATES
        val tplIdx = existing?.let { tplList.indexOf(it.templateType).coerceAtLeast(0) } ?: 0
        val existingWorkCfg = com.codemastersk.workledger.data.model.ServiceWorkConfig.parse(existing?.defaultEntryFormat)
        val workCfgWrap = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val topicCfgWrap = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        fun refreshWorkCfgVisibility(tpl: String) {
            val isQuestion = tpl == com.codemastersk.workledger.data.entity.BillingTemplate.LEVEL_BASED ||
                tpl == com.codemastersk.workledger.data.entity.BillingTemplate.TOPIC_BASED
            val isMulti = tpl == com.codemastersk.workledger.data.entity.BillingTemplate.MULTI_COMPONENT
            workCfgWrap.visibility = if (isQuestion || isMulti) View.VISIBLE else View.GONE
            topicCfgWrap.visibility = if (isQuestion) View.VISIBLE else View.GONE
        }

        val selTemplate = UiHelpers.addStyledSelector(
            this, adv, "Entry Format",
            tplList.map { com.codemastersk.workledger.data.entity.BillingTemplate.displayLabel(it) },
            tplIdx
        ) { pos -> refreshWorkCfgVisibility(tplList[pos]) }

        val subjModeIdx = com.codemastersk.workledger.data.model.SubjectInputMode.ALL
            .indexOf(existingWorkCfg.subjectMode).coerceAtLeast(0)
        val selSubjMode = UiHelpers.addStyledSelector(
            this, workCfgWrap, "Subject Field",
            com.codemastersk.workledger.data.model.SubjectInputMode.ALL.map {
                com.codemastersk.workledger.data.model.SubjectInputMode.displayLabel(it)
            },
            subjModeIdx
        )

        val topicModeIdx = com.codemastersk.workledger.data.model.TopicInputMode.ALL
            .indexOf(existingWorkCfg.topicMode).coerceAtLeast(0)
        val selTopicMode = UiHelpers.addStyledSelector(
            this, topicCfgWrap, "Topic Entry Mode",
            com.codemastersk.workledger.data.model.TopicInputMode.ALL.map {
                com.codemastersk.workledger.data.model.TopicInputMode.displayLabel(it)
            },
            topicModeIdx
        )
        workCfgWrap.addView(topicCfgWrap)

        if (existing != null) {
            val btnRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, UiHelpers.dp(this@ClientDetailActivity, 8), 0, UiHelpers.dp(this@ClientDetailActivity, 4))
            }
            val btnSubjects = MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
                text = "Manage Subjects"
                isAllCaps = false
                textSize = 12.5f
                setTextColor(ContextCompat.getColor(this@ClientDetailActivity, R.color.accent_link))
                strokeColor = ContextCompat.getColorStateList(this@ClientDetailActivity, R.color.border_default)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = UiHelpers.dp(this@ClientDetailActivity, 6)
                }
                setOnClickListener {
                    showServiceOptionsManagerSheet(
                        existing,
                        com.codemastersk.workledger.data.entity.DropdownGroup.SUBJECT,
                        "Subjects"
                    )
                }
            }
            val btnTopics = MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
                text = "Manage Topics"
                isAllCaps = false
                textSize = 12.5f
                setTextColor(ContextCompat.getColor(this@ClientDetailActivity, R.color.accent_link))
                strokeColor = ContextCompat.getColorStateList(this@ClientDetailActivity, R.color.border_default)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginStart = UiHelpers.dp(this@ClientDetailActivity, 6)
                }
                setOnClickListener {
                    showServiceOptionsManagerSheet(
                        existing,
                        com.codemastersk.workledger.data.entity.DropdownGroup.TOPIC,
                        "Topics"
                    )
                }
            }
            btnRow.addView(btnSubjects)
            btnRow.addView(btnTopics)
            workCfgWrap.addView(btnRow)
        } else {
            workCfgWrap.addView(TextView(this).apply {
                text = "Save service first to manage client-specific subjects and topics."
                textSize = 11.5f
                setTextColor(ContextCompat.getColor(this@ClientDetailActivity, R.color.text_muted))
                setPadding(0, UiHelpers.dp(this@ClientDetailActivity, 6), 0, UiHelpers.dp(this@ClientDetailActivity, 2))
            })
        }
        adv.addView(workCfgWrap)
        refreshWorkCfgVisibility(tplList[tplIdx])

        val etDesc = UiHelpers.addLabeledInput(this, adv, "Description (optional)", existing?.description.orEmpty(), imeAction = android.view.inputmethod.EditorInfo.IME_ACTION_DONE)
        val cbRecurring = UiHelpers.addSelectableCheckboxRow(
            this, adv, "Recurring monthly service",
            subtitle = "Available when copying previous month",
            initialChecked = existing?.isRecurring ?: false
        )
        // Avoid redundant recurring checkbox when Billing Type is already Monthly
        (cbRecurring.parent as View).visibility =
            if (BillingType.ALL[selType.selectedIndex] == BillingType.MONTHLY_PACKAGE) View.GONE else View.VISIBLE

        val cbActive: CheckBox? = if (existing != null) {
            UiHelpers.addSelectableCheckboxRow(
                this, adv, "Service is active",
                initialChecked = existing.isActive
            )
        } else null

        UiHelpers.addPrimarySheetButton(this, content, if (existing == null) "Add Service" else "Save Service") {
            val name = etName.text.toString().trim()
            if (name.isEmpty()) {
                etName.error = "Required"
                etName.requestFocus()
                return@addPrimarySheetButton
            }
            val bType = BillingType.ALL[selType.selectedIndex]
            val unit = if (bType == BillingType.CUSTOM_UNIT) {
                etUnit.text.toString().trim().ifEmpty { "unit" }
            } else {
                BillingType.defaultUnitFor(bType)
            }
            val rate = when (val res = curRate.parseStrictPaise()) {
                is BillingEngine.CurrencyParseResult.Valid -> res.paise
                is BillingEngine.CurrencyParseResult.Empty -> 0L
                is BillingEngine.CurrencyParseResult.Invalid -> {
                    curRate.setError(res.message)
                    curRate.editText.requestFocus()
                    return@addPrimarySheetButton
                }
            }
            val updatedWorkCfg = existingWorkCfg.copy(
                subjectMode = com.codemastersk.workledger.data.model.SubjectInputMode.ALL[selSubjMode.selectedIndex],
                topicMode = com.codemastersk.workledger.data.model.TopicInputMode.ALL[selTopicMode.selectedIndex]
            )
            val entity = (existing ?: ClientServiceEntity(clientId = clientId, name = name)).copy(
                name = name,
                billingType = bType,
                defaultUnit = unit,
                defaultRatePaise = rate,
                description = etDesc.text.toString().trim(),
                isActive = cbActive?.isChecked ?: true,
                templateType = tplList[selTemplate.selectedIndex],
                defaultEntryFormat = updatedWorkCfg.encode(),
                isRecurring = if (bType == BillingType.MONTHLY_PACKAGE) true else cbRecurring.isChecked
            )
            lifecycleScope.launch {
                repo.saveClientService(entity)
                withContext(Dispatchers.Main) {
                    sheet.dismiss()
                    refresh()
                }
            }
        }

        if (existing != null) {
            content.addView(MaterialButton(this, null, com.google.android.material.R.attr.borderlessButtonStyle).apply {
                text = "Delete Service"
                isAllCaps = false
                setTextColor(ContextCompat.getColor(this@ClientDetailActivity, R.color.accent_error_text))
                setOnClickListener {
                    MaterialAlertDialogBuilder(this@ClientDetailActivity)
                        .setTitle("Delete Service?")
                        .setMessage("Remove \"${existing.name}\" from this client's catalogue? Historical bills will not be affected.")
                        .setNegativeButton("Cancel", null)
                        .setPositiveButton("Delete") { _, _ ->
                            lifecycleScope.launch {
                                repo.deleteClientService(existing)
                                withContext(Dispatchers.Main) { sheet.dismiss(); refresh() }
                            }
                        }
                        .show()
                }
            })
        }
        sheet.show()
    }

    private fun showMonthlyPackageSheet(existing: com.codemastersk.workledger.data.entity.MonthlyPackageEntity?) {
        val repo = (application as WorkLedgerApp).repository
        val (sheet, content, _) = UiHelpers.createExpandedBottomSheet(
            this, if (existing == null) "Add Monthly Package" else "Edit Monthly Package"
        )
        val cal = Calendar.getInstance()
        var effMonth = existing?.effectiveMonth ?: (cal.get(Calendar.MONTH) + 1)
        var effYear = existing?.effectiveYear ?: cal.get(Calendar.YEAR)

        val etName = UiHelpers.addLabeledInput(this, content, "Package Name *", existing?.name ?: "Monthly Creative Package")
        val curPrice = UiHelpers.addCurrencyInput(
            this, content, "Agreed Monthly Price",
            currencySymbol = currencySymbol,
            initialPaise = existing?.monthlyPricePaise ?: 0L,
            hint = "Enter agreed price"
        )

        val tvEff = TextView(this).apply {
            text = "Effective from: ${BillingEngine.periodLabel(effMonth, effYear)} (tap to change)"
            textSize = 13f
            setTextColor(ContextCompat.getColor(this@ClientDetailActivity, R.color.accent_link))
            setPadding(0, UiHelpers.dp(this@ClientDetailActivity, 10), 0, UiHelpers.dp(this@ClientDetailActivity, 6))
            setOnClickListener {
                UiHelpers.showMonthYearPickerSheet(this@ClientDetailActivity, effMonth, effYear, "Effective Month") { m, y ->
                    effMonth = m; effYear = y
                    text = "Effective from: ${BillingEngine.periodLabel(m, y)} (tap to change)"
                }
            }
        }
        content.addView(tvEff)

        val targetsType = object : com.google.gson.reflect.TypeToken<MutableList<com.codemastersk.workledger.data.model.PackageDeliverableTarget>>() {}.type
        val targets: MutableList<com.codemastersk.workledger.data.model.PackageDeliverableTarget> = existing?.let {
            runCatching { gson.fromJson<MutableList<com.codemastersk.workledger.data.model.PackageDeliverableTarget>>(it.deliverablesJson, targetsType) }.getOrNull()
        } ?: mutableListOf()

        content.addView(TextView(this).apply {
            text = "Monthly Deliverables"
            textSize = 13f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setTextColor(ContextCompat.getColor(this@ClientDetailActivity, R.color.text_secondary))
            setPadding(0, UiHelpers.dp(this@ClientDetailActivity, 8), 0, UiHelpers.dp(this@ClientDetailActivity, 4))
        })

        val delivContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(delivContainer)

        fun renderDelivs() {
            delivContainer.removeAllViews()
            targets.forEachIndexed { idx, t ->
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, UiHelpers.dp(this@ClientDetailActivity, 4), 0, UiHelpers.dp(this@ClientDetailActivity, 4))
                }
                row.addView(TextView(this).apply {
                    text = "${t.name}  •  Target: ${t.targetQty}/mo"
                    textSize = 14f
                    setTextColor(ContextCompat.getColor(this@ClientDetailActivity, R.color.text_primary))
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                })
                row.addView(TextView(this).apply {
                    text = "Remove"
                    textSize = 12f
                    setTextColor(ContextCompat.getColor(this@ClientDetailActivity, R.color.accent_error_text))
                    setOnClickListener { targets.removeAt(idx); renderDelivs() }
                })
                delivContainer.addView(row)
            }
        }
        renderDelivs()

        val btnAddDeliv = MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            text = "+ Add Deliverable"
            isAllCaps = false
            setOnClickListener {
                val (dSheet, dContent, _) = UiHelpers.createExpandedBottomSheet(this@ClientDetailActivity, "Add Deliverable")
                val dd = UiHelpers.addSmartDropdown(
                    this@ClientDetailActivity, lifecycleScope, repo, dContent,
                    "Deliverable", com.codemastersk.workledger.data.entity.DropdownGroup.PACKAGE_DELIVERABLE
                )
                val etTarget = UiHelpers.addLabeledInput(this@ClientDetailActivity, dContent, "Monthly Target Quantity", "4", InputType.TYPE_CLASS_NUMBER)
                UiHelpers.addPrimarySheetButton(this@ClientDetailActivity, dContent, "Add") {
                    val label = dd.selectedValue.trim()
                    val qty = etTarget.text.toString().toIntOrNull() ?: 1
                    if (label.isNotEmpty() && qty > 0) {
                        targets.add(com.codemastersk.workledger.data.model.PackageDeliverableTarget(label, qty))
                        dSheet.dismiss()
                        renderDelivs()
                    }
                }
                dSheet.show()
            }
        }
        content.addView(btnAddDeliv)

        UiHelpers.addPrimarySheetButton(this, content, "Save Package") {
            val name = etName.text.toString().trim()
            if (name.isEmpty()) { etName.error = "Required"; etName.requestFocus(); return@addPrimarySheetButton }
            val price = when (val res = curPrice.parseStrictPaise()) {
                is BillingEngine.CurrencyParseResult.Valid -> res.paise
                is BillingEngine.CurrencyParseResult.Empty -> 0L
                is BillingEngine.CurrencyParseResult.Invalid -> {
                    curPrice.setError(res.message); curPrice.editText.requestFocus(); return@addPrimarySheetButton
                }
            }
            val pkg = (existing ?: com.codemastersk.workledger.data.entity.MonthlyPackageEntity(
                clientId = clientId, name = name, effectiveYear = effYear, effectiveMonth = effMonth
            )).copy(
                name = name,
                monthlyPricePaise = price,
                effectiveYear = effYear,
                effectiveMonth = effMonth,
                deliverablesJson = gson.toJson(targets)
            )
            lifecycleScope.launch {
                repo.saveMonthlyPackage(pkg)
                withContext(Dispatchers.Main) { sheet.dismiss(); refresh() }
            }
        }
        sheet.show()
    }

    private fun showDateRangeStatementSheet(client: ClientEntity) {
        val repo = (application as WorkLedgerApp).repository
        val (sheet, content, _) = UiHelpers.createExpandedBottomSheet(this, "Date-Range Work Statement")
        val now = System.currentTimeMillis()
        val sixtyDaysAgo = now - 60L * 24L * 3600L * 1000L
        val startField = UiHelpers.addDatePickerField(this, content, "Start Date", sixtyDaysAgo, allowFuture = false, optional = false)
        val endField = UiHelpers.addDatePickerField(this, content, "End Date", now, allowFuture = false, optional = false)
        val selBasis = UiHelpers.addStyledSelector(
            this, content, "Date Basis",
            listOf("Work Completion Date", "Billing Period Month"), 0
        )

        UiHelpers.addPrimarySheetButton(this, content, "Generate Statement PDF") {
            val sMs = startField.dateMillis ?: sixtyDaysAgo
            val eMs = endField.dateMillis ?: now
            val useCompletion = selBasis.selectedIndex == 0
            sheet.dismiss()
            lifecycleScope.launch {
                val items = repo.getItemsForDateRange(client.id, sMs, eMs, useCompletion)
                val settings = repo.getSettings()
                val gen = com.codemastersk.workledger.pdf.InvoicePdfGenerator(this@ClientDetailActivity)
                val file = withContext(Dispatchers.IO) {
                    gen.generateDateRangeStatementPdf(client, items, sMs, eMs, useCompletion, settings)
                }
                withContext(Dispatchers.Main) {
                    gen.sharePdf(file, "${client.name} Work Statement")
                }
            }
        }
        sheet.show()
    }

    /**
     * Per-service subject / topic manager (client + service isolated).
     * Supports Add, Rename, Reorder, Archive/Restore, and Delete.
     */
    private fun showServiceOptionsManagerSheet(
        service: ClientServiceEntity,
        groupKey: String,
        titlePlural: String
    ) {
        val repo = (application as WorkLedgerApp).repository
        val singular = titlePlural.removeSuffix("s")
        val (sheet, content, _) = UiHelpers.createExpandedBottomSheet(
            this, "${service.name} · $titlePlural"
        )

        content.addView(TextView(this).apply {
            text = "Scoped only to ${service.name}. Tap an item to rename or long-press for actions."
            textSize = 12f
            setTextColor(ContextCompat.getColor(this@ClientDetailActivity, R.color.text_muted))
            setPadding(0, 0, 0, UiHelpers.dp(this@ClientDetailActivity, 8))
        })

        val addRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val etNew = UiHelpers.addLabeledInput(
            this, content, "Add $singular", "",
            hint = if (groupKey == com.codemastersk.workledger.data.entity.DropdownGroup.SUBJECT) "e.g. English, Biology" else "e.g. Antonyms, Synonyms",
            imeAction = android.view.inputmethod.EditorInfo.IME_ACTION_DONE
        )
        val btnAdd = MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            text = "+ Add $singular"
            isAllCaps = false
            textSize = 12.5f
            setTextColor(ContextCompat.getColor(this@ClientDetailActivity, R.color.accent_link))
            strokeColor = ContextCompat.getColorStateList(this@ClientDetailActivity, R.color.border_default)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = UiHelpers.dp(this@ClientDetailActivity, 6)
                bottomMargin = UiHelpers.dp(this@ClientDetailActivity, 8)
            }
        }
        addRow.addView(btnAdd)
        content.addView(addRow)

        val listCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(listCol)

        fun reloadList() {
            lifecycleScope.launch {
                val options = repo.getServiceScopedOptions(groupKey, service.id, includeArchived = true)
                withContext(Dispatchers.Main) {
                    listCol.removeAllViews()
                    if (options.isEmpty()) {
                        listCol.addView(TextView(this@ClientDetailActivity).apply {
                            text = "No saved ${titlePlural.lowercase()} yet."
                            textSize = 13f
                            setTextColor(ContextCompat.getColor(this@ClientDetailActivity, R.color.text_muted))
                            setPadding(0, UiHelpers.dp(this@ClientDetailActivity, 10), 0, UiHelpers.dp(this@ClientDetailActivity, 10))
                        })
                        return@withContext
                    }
                    val activeList = options.filter { !it.isArchived }
                    options.forEachIndexed { idx, opt ->
                        if (idx > 0) addDivider(listCol)
                        val row = LinearLayout(this@ClientDetailActivity).apply {
                            orientation = LinearLayout.HORIZONTAL
                            gravity = Gravity.CENTER_VERTICAL
                            minimumHeight = UiHelpers.dp(this@ClientDetailActivity, 48)
                            setPadding(UiHelpers.dp(this@ClientDetailActivity, 4), UiHelpers.dp(this@ClientDetailActivity, 6), UiHelpers.dp(this@ClientDetailActivity, 4), UiHelpers.dp(this@ClientDetailActivity, 6))
                        }
                        val tvLabel = TextView(this@ClientDetailActivity).apply {
                            text = if (opt.isArchived) "${opt.label} (Archived)" else opt.label
                            textSize = 14f
                            setTextColor(
                                ContextCompat.getColor(
                                    this@ClientDetailActivity,
                                    if (opt.isArchived) R.color.text_muted else R.color.text_primary
                                )
                            )
                            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                        }
                        row.addView(tvLabel)

                        if (!opt.isArchived && activeList.size > 1) {
                            val activeIdx = activeList.indexOfFirst { it.id == opt.id }
                            if (activeIdx > 0) {
                                row.addView(TextView(this@ClientDetailActivity).apply {
                                    text = "↑"
                                    textSize = 15f
                                    setTextColor(ContextCompat.getColor(this@ClientDetailActivity, R.color.text_secondary))
                                    setPadding(UiHelpers.dp(this@ClientDetailActivity, 8), UiHelpers.dp(this@ClientDetailActivity, 4), UiHelpers.dp(this@ClientDetailActivity, 8), UiHelpers.dp(this@ClientDetailActivity, 4))
                                    setOnClickListener {
                                        val reordered = activeList.toMutableList()
                                        java.util.Collections.swap(reordered, activeIdx, activeIdx - 1)
                                        lifecycleScope.launch {
                                            repo.reorderDropdownOptions(reordered)
                                            reloadList()
                                        }
                                    }
                                })
                            }
                            if (activeIdx in 0 until activeList.lastIndex) {
                                row.addView(TextView(this@ClientDetailActivity).apply {
                                    text = "↓"
                                    textSize = 15f
                                    setTextColor(ContextCompat.getColor(this@ClientDetailActivity, R.color.text_secondary))
                                    setPadding(UiHelpers.dp(this@ClientDetailActivity, 8), UiHelpers.dp(this@ClientDetailActivity, 4), UiHelpers.dp(this@ClientDetailActivity, 8), UiHelpers.dp(this@ClientDetailActivity, 4))
                                    setOnClickListener {
                                        val reordered = activeList.toMutableList()
                                        java.util.Collections.swap(reordered, activeIdx, activeIdx + 1)
                                        lifecycleScope.launch {
                                            repo.reorderDropdownOptions(reordered)
                                            reloadList()
                                        }
                                    }
                                })
                            }
                        }

                        fun promptRename() {
                            val (rSheet, rContent, _) = UiHelpers.createExpandedBottomSheet(this@ClientDetailActivity, "Rename $singular")
                            val etRename = UiHelpers.addLabeledInput(this@ClientDetailActivity, rContent, "$singular Name", opt.label)
                            UiHelpers.addPrimarySheetButton(this@ClientDetailActivity, rContent, "Save") {
                                val next = etRename.text.toString().trim()
                                lifecycleScope.launch {
                                    val res = repo.renameDropdownOption(opt, next)
                                    withContext(Dispatchers.Main) {
                                        if (res.isSuccess) {
                                            rSheet.dismiss()
                                            reloadList()
                                        } else {
                                            etRename.error = res.exceptionOrNull()?.message ?: "Invalid name"
                                        }
                                    }
                                }
                            }
                            rSheet.show()
                        }

                        fun showOptionActions() {
                            val actions = listOf(
                                com.codemastersk.workledger.ui.ContextMenuAction(R.drawable.ic_edit, "Rename") { promptRename() },
                                com.codemastersk.workledger.ui.ContextMenuAction(
                                    R.drawable.ic_check,
                                    if (opt.isArchived) "Restore" else "Archive"
                                ) {
                                    lifecycleScope.launch {
                                        repo.setDropdownOptionArchived(opt, !opt.isArchived)
                                        reloadList()
                                    }
                                },
                                com.codemastersk.workledger.ui.ContextMenuAction(R.drawable.ic_close, "Delete", destructive = true) {
                                    MaterialAlertDialogBuilder(this@ClientDetailActivity)
                                        .setTitle("Delete $singular?")
                                        .setMessage("Remove \"${opt.label}\"? Existing bills will not be affected.")
                                        .setNegativeButton("Cancel", null)
                                        .setPositiveButton("Delete") { _, _ ->
                                            lifecycleScope.launch {
                                                repo.deleteDropdownOption(opt)
                                                reloadList()
                                            }
                                        }.show()
                                }
                            )
                            UiHelpers.showContextMenuSheet(this@ClientDetailActivity, opt.label, "", actions)
                        }

                        row.setOnClickListener { promptRename() }
                        row.setOnLongClickListener { showOptionActions(); true }
                        row.addView(TextView(this@ClientDetailActivity).apply {
                            text = "⋮"
                            textSize = 16f
                            setTextColor(ContextCompat.getColor(this@ClientDetailActivity, R.color.text_muted))
                            setPadding(UiHelpers.dp(this@ClientDetailActivity, 8), UiHelpers.dp(this@ClientDetailActivity, 4), UiHelpers.dp(this@ClientDetailActivity, 6), UiHelpers.dp(this@ClientDetailActivity, 4))
                            setOnClickListener { showOptionActions() }
                        })
                        listCol.addView(row)
                    }
                }
            }
        }

        btnAdd.setOnClickListener {
            val v = etNew.text.toString().trim()
            if (v.isEmpty()) {
                etNew.error = "Enter a name"
                return@setOnClickListener
            }
            lifecycleScope.launch {
                val res = repo.addServiceScopedOption(groupKey, service.id, v)
                withContext(Dispatchers.Main) {
                    if (res.isSuccess) {
                        etNew.setText("")
                        reloadList()
                    } else {
                        etNew.error = res.exceptionOrNull()?.message ?: "Could not add"
                    }
                }
            }
        }

        reloadList()
        sheet.show()
    }
}
