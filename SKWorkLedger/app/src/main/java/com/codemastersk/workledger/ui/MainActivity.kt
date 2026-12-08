package com.codemastersk.workledger.ui

import android.os.Bundle
import android.text.InputType
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.codemastersk.workledger.R
import com.codemastersk.workledger.WorkLedgerApp
import com.codemastersk.workledger.ui.billing.BillsFragment
import com.codemastersk.workledger.ui.clients.ClientsFragment
import com.codemastersk.workledger.ui.dashboard.DashboardFragment
import com.codemastersk.workledger.ui.finance.FinanceFragment
import com.codemastersk.workledger.ui.payments.PaymentsFragment
import com.codemastersk.workledger.util.SecurityUtils
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.navigationrail.NavigationRailView
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private var currentTag: String = TAG_HOME
    private var unlocked = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        // Apply proper status bar top inset so headers never overlap system status bar
        val root = findViewById<View>(R.id.rootContainer)
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val sysBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(sysBars.left, sysBars.top, sysBars.right, 0)
            insets
        }

        val bottomNav = findViewById<BottomNavigationView?>(R.id.bottomNav)
        val navRail = findViewById<NavigationRailView?>(R.id.navRail)

        bottomNav?.setOnItemSelectedListener { item ->
            when (item.itemId) {
                R.id.nav_home -> { switchTo(TAG_HOME); true }
                R.id.nav_clients -> { switchTo(TAG_CLIENTS); true }
                R.id.nav_bills -> { switchTo(TAG_BILLS); true }
                R.id.nav_payments -> { switchTo(TAG_PAYMENTS); true }
                R.id.nav_finance -> { switchTo(TAG_FINANCE); true }
                else -> false
            }
        }

        navRail?.setOnItemSelectedListener { item ->
            when (item.itemId) {
                R.id.nav_home -> { switchTo(TAG_HOME); true }
                R.id.nav_clients -> { switchTo(TAG_CLIENTS); true }
                R.id.nav_bills -> { switchTo(TAG_BILLS); true }
                R.id.nav_payments -> { switchTo(TAG_PAYMENTS); true }
                R.id.nav_finance -> { switchTo(TAG_FINANCE); true }
                else -> false
            }
        }

        if (savedInstanceState == null) {
            switchTo(TAG_HOME)
        } else {
            currentTag = savedInstanceState.getString("current_tag", TAG_HOME)
            unlocked = savedInstanceState.getBoolean("unlocked", false)
        }

        checkAppPinIfNeeded()
    }

    private fun checkAppPinIfNeeded() {
        if (unlocked) return
        val app = application as WorkLedgerApp
        lifecycleScope.launch {
            val settings = app.repository.getSettings()
            if (settings.appPinHash.isBlank()) {
                unlocked = true
                return@launch
            }
            promptAppPin(settings.appPinHash)
        }
    }

    private fun promptAppPin(pinHash: String) {
        val container = UiHelpers.makeDialogFormContainer(this)
        val etPin = UiHelpers.addLabeledInput(
            this, container, "Enter App PIN",
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
        )
        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle("WorkLedger Locked")
            .setCancelable(false)
            .setView(container)
            .setPositiveButton("Unlock", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                if (SecurityUtils.verifyPin(etPin.text.toString(), pinHash)) {
                    unlocked = true
                    dialog.dismiss()
                } else {
                    Toast.makeText(this, "Incorrect PIN", Toast.LENGTH_SHORT).show()
                    etPin.setText("")
                }
            }
        }
        dialog.show()
    }

    fun openPaymentsTab() {
        findViewById<BottomNavigationView?>(R.id.bottomNav)?.selectedItemId = R.id.nav_payments
        findViewById<NavigationRailView?>(R.id.navRail)?.selectedItemId = R.id.nav_payments
    }

    fun switchTo(tag: String) {
        currentTag = tag
        val fragment: Fragment = when (tag) {
            TAG_CLIENTS -> ClientsFragment()
            TAG_BILLS -> BillsFragment()
            TAG_PAYMENTS -> PaymentsFragment()
            TAG_FINANCE -> FinanceFragment()
            else -> DashboardFragment()
        }
        supportFragmentManager.beginTransaction()
            .replace(R.id.fragmentContainer, fragment, tag)
            .commit()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("current_tag", currentTag)
        outState.putBoolean("unlocked", unlocked)
    }

    companion object {
        const val TAG_HOME = "home"
        const val TAG_CLIENTS = "clients"
        const val TAG_BILLS = "bills"
        const val TAG_PAYMENTS = "payments"
        const val TAG_FINANCE = "finance"
    }
}
