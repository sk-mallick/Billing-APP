package com.codemastersk.workledger.ui.settings

import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import com.codemastersk.workledger.R
import com.codemastersk.workledger.WorkLedgerApp
import com.codemastersk.workledger.backup.BackupManager
import com.codemastersk.workledger.data.entity.AppSettingsEntity
import com.codemastersk.workledger.data.entity.InvoiceTemplate
import com.codemastersk.workledger.data.entity.ThemeMode
import com.codemastersk.workledger.ui.UiHelpers
import com.codemastersk.workledger.util.SecurityUtils
import com.google.android.material.card.MaterialCardView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class SettingsActivity : AppCompatActivity() {

    private var currentSettings: AppSettingsEntity = AppSettingsEntity()
    private lateinit var container: LinearLayout
    private val dateFmt = SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.US)

    private val exportBackupLauncher = registerForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri: Uri? ->
        if (uri == null) return@registerForActivityResult
        val app = application as WorkLedgerApp
        lifecycleScope.launch {
            val rec = BackupManager(this@SettingsActivity, app.database).exportBackupToUri(uri)
            withContext(Dispatchers.Main) {
                Toast.makeText(this@SettingsActivity, "Backup exported (${rec.sizeBytes / 1024} KB)", Toast.LENGTH_LONG).show()
                loadAndRender()
            }
        }
    }

    private val importBackupLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@registerForActivityResult
        val app = application as WorkLedgerApp
        MaterialAlertDialogBuilder(this)
            .setTitle("Restore Backup?")
            .setMessage("A safety backup of your current data will be created automatically before restoring.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Restore") { _, _ ->
                lifecycleScope.launch {
                    val res = BackupManager(this@SettingsActivity, app.database).restoreFromUri(uri)
                    withContext(Dispatchers.Main) {
                        res.onSuccess { count ->
                            Toast.makeText(this@SettingsActivity, "Restored successfully ($count bills)", Toast.LENGTH_LONG).show()
                            loadAndRender()
                        }.onFailure { err ->
                            Toast.makeText(this@SettingsActivity, "Restore failed: ${err.message}", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            }.show()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)

        val root = findViewById<View>(R.id.rootSettings)
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        findViewById<ImageButton>(R.id.btnBack).setOnClickListener { finish() }
        container = findViewById(R.id.settingsListContainer)

        loadAndRender()
    }

    private fun loadAndRender() {
        val app = application as WorkLedgerApp
        lifecycleScope.launch {
            val s = app.repository.getSettings()
            currentSettings = s
            val backups = app.database.settingsDao().getBackupHistory()
            withContext(Dispatchers.Main) {
                renderGroups(s, backups.size)
            }
        }
    }

    private fun renderGroups(s: AppSettingsEntity, backupCount: Int) {
        container.removeAllViews()

        // 1. Business
        addGroup("Business", listOf(
            RowSpec(R.drawable.ic_business, "Business profile", s.businessName) { showBusinessSheet() }
        ))

        // 2. Invoice
        val tplLabel = if (s.invoiceTemplate == InvoiceTemplate.COMPACT) "Compact" else "Detailed"
        addGroup("Invoice", listOf(
            RowSpec(R.drawable.ic_bills, "Invoice preferences", "${s.invoicePrefix} • $tplLabel") { showInvoiceSheet() }
        ))

        // 3. Appearance & Security
        val themeLabel = s.themeMode.lowercase().replaceFirstChar { it.uppercase() }
        addGroup("Appearance", listOf(
            RowSpec(R.drawable.ic_palette, "Theme", themeLabel) { cycleTheme() },
            RowSpec(R.drawable.ic_lock, "App PIN lock", if (s.appPinHash.isBlank()) "Off" else "On") { showPinSheet() }
        ))

        // 4. Data
        val lastBak = s.lastBackupAt?.let { dateFmt.format(Date(it)) } ?: "Never"
        addGroup("Data", listOf(
            RowSpec(R.drawable.ic_backup, "Backup now", lastBak) { runLocalBackup() },
            RowSpec(R.drawable.ic_download, "Export backup ZIP", "") {
                val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
                exportBackupLauncher.launch("SKWorkLedger_Backup_$stamp.zip")
            },
            RowSpec(R.drawable.ic_restore, "Restore backup", if (backupCount > 0) "$backupCount local" else "") { showRestoreChooser() }
        ))

        // 5. About
        addGroup("About", listOf(
            RowSpec(R.drawable.ic_info, "SK WorkLedger", "v5.3.0") {
                MaterialAlertDialogBuilder(this)
                    .setTitle("SK WorkLedger")
                    .setMessage("Version 5.3.0\nOffline Monthly Client Billing & Personal Finance System for Code Master SK.\nAll data is stored locally on your device.")
                    .setPositiveButton("OK", null)
                    .show()
            }
        ))
    }

    private data class RowSpec(val icon: Int, val title: String, val value: String, val onClick: () -> Unit)

    private fun addGroup(header: String, rows: List<RowSpec>) {
        container.addView(TextView(this).apply {
            text = header
            textSize = 13f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setTextColor(ContextCompat.getColor(this@SettingsActivity, R.color.text_muted))
            setPadding(UiHelpers.dp(this@SettingsActivity, 4), UiHelpers.dp(this@SettingsActivity, 4), 0, UiHelpers.dp(this@SettingsActivity, 8))
        })

        val card = MaterialCardView(this, null, com.google.android.material.R.attr.materialCardViewOutlinedStyle).apply {
            radius = UiHelpers.dp(this@SettingsActivity, 12).toFloat()
            cardElevation = 0f
            strokeWidth = UiHelpers.dp(this@SettingsActivity, 1)
            strokeColor = ContextCompat.getColor(this@SettingsActivity, R.color.border_default)
            setCardBackgroundColor(ContextCompat.getColor(this@SettingsActivity, R.color.bg_surface_primary))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = UiHelpers.dp(this@SettingsActivity, 18)
            }
        }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        card.addView(col)

        rows.forEachIndexed { idx, spec ->
            if (idx > 0) {
                col.addView(View(this).apply {
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, UiHelpers.dp(this@SettingsActivity, 1))
                    setBackgroundColor(ContextCompat.getColor(this@SettingsActivity, R.color.divider_subtle))
                })
            }
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = UiHelpers.dp(this@SettingsActivity, 54)
                setPadding(UiHelpers.dp(this@SettingsActivity, 14), UiHelpers.dp(this@SettingsActivity, 10), UiHelpers.dp(this@SettingsActivity, 12), UiHelpers.dp(this@SettingsActivity, 10))
                setOnClickListener { spec.onClick() }
            }
            row.addView(ImageView(this).apply {
                setImageResource(spec.icon)
                imageTintList = ContextCompat.getColorStateList(this@SettingsActivity, R.color.text_secondary)
                layoutParams = LinearLayout.LayoutParams(UiHelpers.dp(this@SettingsActivity, 20), UiHelpers.dp(this@SettingsActivity, 20))
            })
            row.addView(TextView(this).apply {
                text = spec.title
                textSize = 14.5f
                setTextColor(ContextCompat.getColor(this@SettingsActivity, R.color.text_primary))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginStart = UiHelpers.dp(this@SettingsActivity, 12)
                }
            })
            if (spec.value.isNotBlank()) {
                row.addView(TextView(this).apply {
                    text = spec.value
                    textSize = 13f
                    setTextColor(ContextCompat.getColor(this@SettingsActivity, R.color.text_muted))
                    setPadding(0, 0, UiHelpers.dp(this@SettingsActivity, 6), 0)
                })
            }
            row.addView(ImageView(this).apply {
                setImageResource(R.drawable.ic_chevron_right)
                imageTintList = ContextCompat.getColorStateList(this@SettingsActivity, R.color.text_muted)
                layoutParams = LinearLayout.LayoutParams(UiHelpers.dp(this@SettingsActivity, 18), UiHelpers.dp(this@SettingsActivity, 18))
            })
            col.addView(row)
        }
        container.addView(card)
    }

    private fun showBusinessSheet() {
        val app = application as WorkLedgerApp
        val (sheet, content, _) = UiHelpers.createExpandedBottomSheet(this, "Business Profile")
        val etName = UiHelpers.addLabeledInput(this, content, "Business Name", currentSettings.businessName)
        val etPhone = UiHelpers.addLabeledInput(this, content, "Phone", currentSettings.businessPhone, InputType.TYPE_CLASS_PHONE)
        val etEmail = UiHelpers.addLabeledInput(this, content, "Email", currentSettings.businessEmail, InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS)
        val etAddr = UiHelpers.addLabeledInput(this, content, "Address", currentSettings.businessAddress)

        UiHelpers.addPrimarySheetButton(this, content, "Save") {
            val updated = currentSettings.copy(
                businessName = etName.text.toString().trim().ifEmpty { "Code Master SK" },
                businessPhone = etPhone.text.toString().trim(),
                businessEmail = etEmail.text.toString().trim(),
                businessAddress = etAddr.text.toString().trim()
            )
            lifecycleScope.launch {
                app.repository.saveSettings(updated)
                withContext(Dispatchers.Main) { sheet.dismiss(); loadAndRender() }
            }
        }
        sheet.show()
    }

    private fun showInvoiceSheet() {
        val app = application as WorkLedgerApp
        val (sheet, content, _) = UiHelpers.createExpandedBottomSheet(this, "Invoice Preferences")
        val etPrefix = UiHelpers.addLabeledInput(this, content, "Invoice Prefix", currentSettings.invoicePrefix)
        val etCurrency = UiHelpers.addLabeledInput(this, content, "Currency Symbol", currentSettings.currencySymbol)
        val selTpl = UiHelpers.addStyledSelector(
            this, content, "Default PDF Layout",
            listOf("Detailed", "Compact"),
            if (currentSettings.invoiceTemplate == InvoiceTemplate.COMPACT) 1 else 0
        )
        val etPayInstr = UiHelpers.addLabeledInput(this, content, "Payment Instructions", currentSettings.paymentInstructions)
        val cbPayDetails = UiHelpers.addSelectableCheckboxRow(
            this, content, "Include payment details on PDF",
            subtitle = "Shows actual received date, method & amount",
            initialChecked = currentSettings.includePaymentDetailsOnPdf
        )

        UiHelpers.addPrimarySheetButton(this, content, "Save") {
            val updated = currentSettings.copy(
                invoicePrefix = etPrefix.text.toString().trim().ifEmpty { "SK" },
                currencySymbol = etCurrency.text.toString().trim().ifEmpty { "₹" },
                invoiceTemplate = if (selTpl.selectedIndex == 1) InvoiceTemplate.COMPACT else InvoiceTemplate.DETAILED,
                paymentInstructions = etPayInstr.text.toString().trim(),
                includePaymentDetailsOnPdf = cbPayDetails.isChecked
            )
            lifecycleScope.launch {
                app.repository.saveSettings(updated)
                withContext(Dispatchers.Main) { sheet.dismiss(); loadAndRender() }
            }
        }
        sheet.show()
    }

    private fun cycleTheme() {
        val app = application as WorkLedgerApp
        val options = arrayOf("Dark", "Light", "System")
        val codes = listOf(ThemeMode.DARK, ThemeMode.LIGHT, ThemeMode.SYSTEM)
        val checked = codes.indexOf(currentSettings.themeMode).coerceAtLeast(0)
        MaterialAlertDialogBuilder(this)
            .setTitle("Appearance")
            .setSingleChoiceItems(options, checked) { dialog, which ->
                val next = codes[which]
                lifecycleScope.launch {
                    app.repository.saveSettings(currentSettings.copy(themeMode = next))
                    withContext(Dispatchers.Main) {
                        dialog.dismiss()
                        WorkLedgerApp.applyThemeMode(next)
                    }
                }
            }
            .show()
    }

    private fun showPinSheet() {
        val app = application as WorkLedgerApp
        val (sheet, content, _) = UiHelpers.createExpandedBottomSheet(this, "App PIN Lock")
        val etPin = UiHelpers.addLabeledInput(
            this, content, "Enter 4–6 digit PIN (leave blank to disable)",
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
        )
        UiHelpers.addPrimarySheetButton(this, content, "Save PIN") {
            val raw = etPin.text.toString().trim()
            val hash = if (raw.isEmpty()) "" else SecurityUtils.hashPin(raw)
            lifecycleScope.launch {
                app.repository.saveSettings(currentSettings.copy(appPinHash = hash))
                withContext(Dispatchers.Main) {
                    sheet.dismiss()
                    Toast.makeText(this@SettingsActivity, if (hash.isBlank()) "App PIN disabled" else "App PIN enabled", Toast.LENGTH_SHORT).show()
                    loadAndRender()
                }
            }
        }
        sheet.show()
    }

    private fun runLocalBackup() {
        val app = application as WorkLedgerApp
        lifecycleScope.launch {
            val rec = BackupManager(this@SettingsActivity, app.database).createBackupZip("MANUAL")
            withContext(Dispatchers.Main) {
                Toast.makeText(this@SettingsActivity, "Backup saved: ${rec.fileName}", Toast.LENGTH_SHORT).show()
                loadAndRender()
            }
        }
    }

    private fun showRestoreChooser() {
        val app = application as WorkLedgerApp
        lifecycleScope.launch {
            val history = app.database.settingsDao().getBackupHistory().take(5)
            withContext(Dispatchers.Main) {
                val labels = mutableListOf("Import backup ZIP from storage...")
                history.forEach { labels.add("${it.fileName} (${it.sizeBytes / 1024} KB)") }
                MaterialAlertDialogBuilder(this@SettingsActivity)
                    .setTitle("Restore Backup")
                    .setItems(labels.toTypedArray()) { _, which ->
                        if (which == 0) {
                            importBackupLauncher.launch(arrayOf("application/zip", "application/octet-stream"))
                        } else {
                            val rec = history[which - 1]
                            val f = File(rec.filePath)
                            if (f.exists()) {
                                lifecycleScope.launch {
                                    val res = BackupManager(this@SettingsActivity, app.database).restoreFromZipFile(f)
                                    withContext(Dispatchers.Main) {
                                        res.onSuccess { Toast.makeText(this@SettingsActivity, "Restored ($it bills)", Toast.LENGTH_SHORT).show() }
                                            .onFailure { Toast.makeText(this@SettingsActivity, "Error: ${it.message}", Toast.LENGTH_LONG).show() }
                                    }
                                }
                            }
                        }
                    }.show()
            }
        }
    }
}
