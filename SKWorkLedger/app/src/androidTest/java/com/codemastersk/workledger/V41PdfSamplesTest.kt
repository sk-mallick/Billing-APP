package com.codemastersk.workledger

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.codemastersk.workledger.data.entity.*
import com.codemastersk.workledger.data.model.*
import com.codemastersk.workledger.domain.BillingEngine
import com.codemastersk.workledger.domain.StructuredBillingEngine
import com.codemastersk.workledger.pdf.InvoicePdfGenerator
import com.google.gson.Gson
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream
import java.util.Calendar

/**
 * Generates real A4 PDF samples for v4.1.0 across all 5 required client scenarios
 * using the actual InvoicePdfGenerator engine on Android and renders page PNGs
 * for visual QA inspection.
 */
@RunWith(AndroidJUnit4::class)
class V41PdfSamplesTest {

    private val gson = Gson()

    private fun renderFirstPagePng(pdf: File, pngOut: File) {
        ParcelFileDescriptor.open(pdf, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { renderer ->
                assertTrue("PDF must have >= 1 page", renderer.pageCount >= 1)
                renderer.openPage(0).use { page ->
                    val bmp = Bitmap.createBitmap(page.width * 2, page.height * 2, Bitmap.Config.ARGB_8888)
                    bmp.eraseColor(Color.WHITE)
                    page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    FileOutputStream(pngOut).use { bmp.compress(Bitmap.CompressFormat.PNG, 95, it) }
                }
            }
        }
    }

    @Test
    fun generateAndVerifyAllV41SamplePdfs() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val gen = InvoicePdfGenerator(ctx)
        val outDir = File(ctx.getExternalFilesDir(null), "v41_samples").apply { mkdirs() }
        val settings = AppSettingsEntity(
            businessName = "Code Master SK",
            businessEmail = "codemastersk@offline.local",
            businessPhone = "+91 98765 43210",
            paymentInstructions = "Please pay via UPI or Bank Transfer. Mention Invoice Number in remarks."
        )

        // 1. BioPoint November 2026 Invoice (₹5,635, PAID via 2 cross-month UPI payments)
        val (bpData, _) = StructuredBillingEngine.evaluateBioPointPaper(
            BioPointPaperStructuredData("Mixed", "All", pages = 23, pageRatePaise = 2000L, images = 15, imageRatePaise = 500L)
        )
        val bpItems = listOf(
            BillItemEntity(billId = 1, section = ItemSection.SERVICE, itemName = "Website Maintenance", billingType = BillingType.MONTHLY_PACKAGE, unitLabel = "month", quantity = 1.0, ratePaise = 250000L, amountPaise = 250000L),
            BillItemEntity(billId = 1, section = ItemSection.PROJECT, itemName = "Initial Development", billingType = BillingType.FIXED_AMOUNT, unitLabel = "project", quantity = 1.0, ratePaise = 200000L, amountPaise = 200000L),
            BillItemEntity(billId = 1, section = ItemSection.SERVICE, itemName = "Mixed · All", billingType = BillingType.FIXED_AMOUNT, unitLabel = "paper", quantity = 1.0, ratePaise = 53500L, amountPaise = 53500L, templateType = BillingTemplate.MULTI_COMPONENT, structuredDataJson = gson.toJson(bpData))
        )
        val bpExpenses = listOf(
            ExpenseItemEntity(billId = 1, itemName = "Pendrive 32 GB", quantity = 1.0, unitPricePaise = 60000L, totalPaise = 60000L, isReimbursable = true)
        )
        val nov22 = Calendar.getInstance().apply { set(2026, Calendar.NOVEMBER, 22, 12, 0, 0) }.timeInMillis
        val nov30 = Calendar.getInstance().apply { set(2026, Calendar.NOVEMBER, 30, 12, 0, 0) }.timeInMillis
        val dec08 = Calendar.getInstance().apply { set(2026, Calendar.DECEMBER, 8, 12, 0, 0) }.timeInMillis
        val bpP1 = PaymentEntity(id = 101, clientId = 1, paymentDateMillis = nov22, amountPaise = 400000L, method = PaymentMethod.UPI)
        val bpP2 = PaymentEntity(id = 102, clientId = 1, paymentDateMillis = dec08, amountPaise = 163500L, method = PaymentMethod.UPI)
        val bpTotals = BillingEngine.calculateBillTotals(bpItems, bpExpenses)
        val bpDetails = BillWithDetails(
            bill = MonthlyBillEntity(
                id = 1, clientId = 1, billingYear = 2026, billingMonth = 11,
                invoiceNumber = "SK-202611-001", status = BillStatus.PAID,
                issueDateMillis = nov30,
                serviceSubtotalPaise = bpTotals.serviceSubtotalPaise,
                projectSubtotalPaise = bpTotals.projectSubtotalPaise,
                reimbursableExpenseSubtotalPaise = bpTotals.reimbursableExpenseSubtotalPaise,
                totalAmountPaise = bpTotals.currentMonthTotalPaise
            ),
            client = ClientEntity(id = 1, name = "BioPoint", businessCategory = "Education & Website Services"),
            items = bpItems,
            expenses = bpExpenses,
            allocations = listOf(
                PaymentAllocationEntity(1, 101, 1, 400000L),
                PaymentAllocationEntity(2, 102, 1, 163500L)
            ),
            allocatedPaymentsPaise = 563500L,
            remainingBalancePaise = 0L,
            previousOutstandingPaise = 0L,
            allocatedPayments = listOf(bpP1, bpP2)
        )

        val bpInvPdf = gen.generateInvoicePdf(bpDetails, settings, null, DocumentType.COMBINED_INVOICE_REPORT, DocumentOptions())
        bpInvPdf.copyTo(File(outDir, bpInvPdf.name), overwrite = true)
        renderFirstPagePng(bpInvPdf, File(outDir, "preview_biopoint_invoice.png"))

        // 2. BioPoint Updated Payment Statement
        val bpStmtPdf = gen.generateInvoicePdf(bpDetails, settings, null, DocumentType.PAYMENT_STATEMENT, DocumentOptions(includeWorkBreakdown = false))
        bpStmtPdf.copyTo(File(outDir, bpStmtPdf.name), overwrite = true)
        renderFirstPagePng(bpStmtPdf, File(outDir, "preview_biopoint_statement.png"))

        // 3. Individual Payment Receipt (₹1,635 final settlement)
        val rcptPdf = gen.generatePaymentReceiptPdf(
            payment = bpP2,
            clientName = "BioPoint",
            allocatedBillNumbers = listOf("SK-202611-001"),
            remainingClientBalancePaise = 0L,
            settings = settings,
            showPaymentDate = true,
            showMethod = true,
            showRef = true,
            billingPeriodLabel = "November 2026",
            allocatedAmountPaise = 163500L
        )
        rcptPdf.copyTo(File(outDir, rcptPdf.name), overwrite = true)
        renderFirstPagePng(rcptPdf, File(outDir, "preview_payment_receipt.png"))

        // 4. EnglishJibi Detailed Invoice (₹5,715 level-based fixture, Partially Paid)
        val (ejVocab, ejVSum) = StructuredBillingEngine.evaluateQuestionWork(
            QuestionWorkStructuredData(
                entryFormat = BillingTemplate.LEVEL_BASED, subject = "English", topic = "Vocabulary",
                levels = listOf(
                    LevelWorkRow("Primary", 15, 300, 0, 32, true),
                    LevelWorkRow("Middle", 8, 160, 0, 18, true),
                    LevelWorkRow("High", 4, 80, 0, 8, true)
                ),
                studentPortalInstalled = true, pdfChargeEnabled = true
            )
        )
        val (ejAnt, ejASum) = StructuredBillingEngine.evaluateQuestionWork(
            QuestionWorkStructuredData(
                entryFormat = BillingTemplate.LEVEL_BASED, subject = "English", topic = "Antonyms",
                levels = listOf(
                    LevelWorkRow("Primary", 17, 340, 0, 34, true),
                    LevelWorkRow("Middle", 9, 225, 0, 18, true),
                    LevelWorkRow("High", 27, 523, 0, 54, true)
                ),
                studentPortalInstalled = true, pdfChargeEnabled = true
            )
        )
        val (ejSyn, ejSSum) = StructuredBillingEngine.evaluateQuestionWork(
            QuestionWorkStructuredData(
                entryFormat = BillingTemplate.LEVEL_BASED, subject = "English", topic = "Synonyms",
                levels = listOf(
                    LevelWorkRow("Primary", 24, 360, 0, 48, true),
                    LevelWorkRow("Middle", 46, 911, 0, 92, true),
                    LevelWorkRow("High", 13, 251, 0, 26, true)
                ),
                studentPortalInstalled = true, pdfChargeEnabled = true
            )
        )
        val ejItems = listOf(
            BillItemEntity(billId = 2, section = ItemSection.SERVICE, itemName = "English — Vocabulary", billingType = BillingType.FIXED_AMOUNT, unitLabel = "topic", quantity = 1.0, ratePaise = ejVSum.totalAmountPaise, amountPaise = ejVSum.totalAmountPaise, templateType = BillingTemplate.LEVEL_BASED, structuredDataJson = gson.toJson(ejVocab)),
            BillItemEntity(billId = 2, section = ItemSection.SERVICE, itemName = "English — Antonyms", billingType = BillingType.FIXED_AMOUNT, unitLabel = "topic", quantity = 1.0, ratePaise = ejASum.totalAmountPaise, amountPaise = ejASum.totalAmountPaise, templateType = BillingTemplate.LEVEL_BASED, structuredDataJson = gson.toJson(ejAnt)),
            BillItemEntity(billId = 2, section = ItemSection.SERVICE, itemName = "English — Synonyms", billingType = BillingType.FIXED_AMOUNT, unitLabel = "topic", quantity = 1.0, ratePaise = ejSSum.totalAmountPaise, amountPaise = ejSSum.totalAmountPaise, templateType = BillingTemplate.LEVEL_BASED, structuredDataJson = gson.toJson(ejSyn))
        )
        val ejTotals = BillingEngine.calculateBillTotals(ejItems, emptyList())
        val ejPay = PaymentEntity(id = 201, clientId = 2, paymentDateMillis = dec08, amountPaise = 300000L, method = PaymentMethod.BANK_TRANSFER, transactionRef = "NEFT-88219")
        val ejDetails = BillWithDetails(
            bill = MonthlyBillEntity(
                id = 2, clientId = 2, billingYear = 2026, billingMonth = 11,
                invoiceNumber = "SK-202611-002", status = BillStatus.PARTIALLY_PAID,
                issueDateMillis = nov30,
                serviceSubtotalPaise = ejTotals.serviceSubtotalPaise,
                totalAmountPaise = ejTotals.currentMonthTotalPaise
            ),
            client = ClientEntity(id = 2, name = "EnglishJibi Classes", businessCategory = "Education & Technology"),
            items = ejItems,
            expenses = emptyList(),
            allocations = listOf(PaymentAllocationEntity(3, 201, 2, 300000L)),
            allocatedPaymentsPaise = 300000L,
            remainingBalancePaise = ejTotals.currentMonthTotalPaise - 300000L,
            previousOutstandingPaise = 0L,
            allocatedPayments = listOf(ejPay)
        )
        val ejPdf = gen.generateInvoicePdf(ejDetails, settings, null, DocumentType.COMBINED_INVOICE_REPORT, DocumentOptions())
        ejPdf.copyTo(File(outDir, ejPdf.name), overwrite = true)
        renderFirstPagePng(ejPdf, File(outDir, "preview_englishjibi_invoice.png"))

        // 5. RNDC Monthly Creative Package Invoice (Unpaid)
        val rndcPkg = MonthlyPackageStructuredData(
            packageId = 1, packageName = "Monthly Creative Package",
            deliverables = listOf(
                PackageDeliverableProgress("Posters", 4, 4),
                PackageDeliverableProgress("Animated Videos", 4, 3),
                PackageDeliverableProgress("AI Videos", 2, 2),
                PackageDeliverableProgress("Normal Videos", 2, 2)
            )
        )
        val rndcItems = listOf(
            BillItemEntity(billId = 3, section = ItemSection.SERVICE, itemName = "Monthly Creative Package", description = "11 of 12 deliverables completed", billingType = BillingType.MONTHLY_PACKAGE, unitLabel = "month", quantity = 1.0, ratePaise = 1200000L, amountPaise = 1200000L, templateType = BillingTemplate.MONTHLY_PACKAGE, structuredDataJson = gson.toJson(rndcPkg)),
            BillItemEntity(billId = 3, section = ItemSection.PROJECT, itemName = "Additional Festival Banner", billingType = BillingType.FIXED_AMOUNT, unitLabel = "design", quantity = 1.0, ratePaise = 150000L, amountPaise = 150000L)
        )
        val rndcTotals = BillingEngine.calculateBillTotals(rndcItems, emptyList())
        val rndcDetails = BillWithDetails(
            bill = MonthlyBillEntity(
                id = 3, clientId = 3, billingYear = 2026, billingMonth = 11,
                invoiceNumber = "SK-202611-003", status = BillStatus.UNPAID,
                issueDateMillis = nov30,
                serviceSubtotalPaise = rndcTotals.serviceSubtotalPaise,
                projectSubtotalPaise = rndcTotals.projectSubtotalPaise,
                totalAmountPaise = rndcTotals.currentMonthTotalPaise
            ),
            client = ClientEntity(id = 3, name = "RN Design & Construction", businessCategory = "Creative & Social Media Services"),
            items = rndcItems,
            expenses = emptyList(),
            allocations = emptyList(),
            allocatedPaymentsPaise = 0L,
            remainingBalancePaise = rndcTotals.currentMonthTotalPaise,
            previousOutstandingPaise = 0L,
            allocatedPayments = emptyList()
        )
        val rndcPdf = gen.generateInvoicePdf(rndcDetails, settings, null, DocumentType.COMBINED_INVOICE_REPORT, DocumentOptions())
        rndcPdf.copyTo(File(outDir, rndcPdf.name), overwrite = true)
        renderFirstPagePng(rndcPdf, File(outDir, "preview_rndc_invoice.png"))
    }
}
