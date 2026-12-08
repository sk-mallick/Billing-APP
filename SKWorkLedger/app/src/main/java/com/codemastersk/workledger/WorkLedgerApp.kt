package com.codemastersk.workledger

import android.app.Application
import androidx.appcompat.app.AppCompatDelegate
import com.codemastersk.workledger.data.DatabaseSeeder
import com.codemastersk.workledger.data.WorkLedgerDatabase
import com.codemastersk.workledger.data.WorkLedgerRepository
import com.codemastersk.workledger.data.entity.ThemeMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class WorkLedgerApp : Application() {

    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val database: WorkLedgerDatabase by lazy {
        WorkLedgerDatabase.getInstance(this)
    }

    val repository: WorkLedgerRepository by lazy {
        WorkLedgerRepository(this, database)
    }

    val financeRepository: com.codemastersk.workledger.data.FinanceRepository by lazy {
        com.codemastersk.workledger.data.FinanceRepository(this, database)
    }

    override fun onCreate() {
        super.onCreate()
        // Default to Free OTP Gateway's charcoal dark theme until settings load
        AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_YES)
        appScope.launch {
            DatabaseSeeder.seedIfEmpty(database)
            financeRepository.ensureDefaultCategories()
            val settings = database.settingsDao().getSettings()
            applyThemeMode(settings?.themeMode ?: ThemeMode.DARK)
        }
    }

    companion object {
        fun applyThemeMode(mode: String) {
            val nightMode = when (mode) {
                ThemeMode.LIGHT -> AppCompatDelegate.MODE_NIGHT_NO
                ThemeMode.SYSTEM -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
                else -> AppCompatDelegate.MODE_NIGHT_YES
            }
            AppCompatDelegate.setDefaultNightMode(nightMode)
        }
    }
}
