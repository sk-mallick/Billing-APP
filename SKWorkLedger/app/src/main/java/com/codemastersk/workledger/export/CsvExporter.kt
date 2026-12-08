package com.codemastersk.workledger.export

import android.content.Context
import com.codemastersk.workledger.data.model.AnnualSummary
import com.codemastersk.workledger.domain.BillingEngine
import java.io.File

class CsvExporter(private val context: Context) {

    fun exportAnnualSummaryCsv(summary: AnnualSummary): File {
        val sb = StringBuilder()
        sb.appendLine("SK WorkLedger Annual Financial Summary,${summary.year}")
        sb.appendLine()
        sb.appendLine("Overall Totals")
        sb.appendLine("Total Billed (INR),Service Income (INR),Project Income (INR),Reimbursable Expenses (INR),Payments Received (INR),Outstanding (INR)")
        sb.appendLine(
            listOf(
                BillingEngine.paiseToRupeesString(summary.totalBilledPaise),
                BillingEngine.paiseToRupeesString(summary.totalServiceIncomePaise),
                BillingEngine.paiseToRupeesString(summary.totalProjectIncomePaise),
                BillingEngine.paiseToRupeesString(summary.totalReimbursableExpensesPaise),
                BillingEngine.paiseToRupeesString(summary.totalPaymentsReceivedPaise),
                BillingEngine.paiseToRupeesString(summary.totalOutstandingPaise)
            ).joinToString(",")
        )
        sb.appendLine()
        sb.appendLine("Month-Wise Summary")
        sb.appendLine("Month,Bills,Service Income (INR),Project Income (INR),Reimbursable Expenses (INR),Total Billed (INR),Received (INR),Outstanding (INR)")
        for (m in summary.months) {
            sb.appendLine(
                listOf(
                    csvEsc(BillingEngine.monthName(m.month)),
                    m.billCount.toString(),
                    BillingEngine.paiseToRupeesString(m.serviceIncomePaise),
                    BillingEngine.paiseToRupeesString(m.projectIncomePaise),
                    BillingEngine.paiseToRupeesString(m.reimbursableExpensePaise),
                    BillingEngine.paiseToRupeesString(m.totalBilledPaise),
                    BillingEngine.paiseToRupeesString(m.paymentsReceivedPaise),
                    BillingEngine.paiseToRupeesString(m.outstandingPaise)
                ).joinToString(",")
            )
        }
        sb.appendLine()
        sb.appendLine("Client-Wise Summary")
        sb.appendLine("Client,Bills,Service + Project Income (INR),Reimbursable Expenses (INR),Total Billed (INR),Received (INR),Outstanding (INR)")
        for (c in summary.clients) {
            sb.appendLine(
                listOf(
                    csvEsc(c.clientName),
                    c.billCount.toString(),
                    BillingEngine.paiseToRupeesString(c.serviceIncomePaise),
                    BillingEngine.paiseToRupeesString(c.reimbursableExpensePaise),
                    BillingEngine.paiseToRupeesString(c.totalBilledPaise),
                    BillingEngine.paiseToRupeesString(c.paymentsReceivedPaise),
                    BillingEngine.paiseToRupeesString(c.outstandingPaise)
                ).joinToString(",")
            )
        }

        val outDir = File(context.filesDir, "exports").apply { mkdirs() }
        val file = File(outDir, "SKWorkLedger_Annual_${summary.year}.csv")
        file.writeText(sb.toString(), Charsets.UTF_8)
        return file
    }

    private fun csvEsc(s: String): String {
        return if (s.contains(',') || s.contains('"') || s.contains('\n')) {
            "\"${s.replace("\"", "\"\"")}\""
        } else s
    }
}
