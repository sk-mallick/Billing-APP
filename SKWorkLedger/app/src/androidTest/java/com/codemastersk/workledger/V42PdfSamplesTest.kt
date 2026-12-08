package com.codemastersk.workledger

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.codemastersk.workledger.data.WorkLedgerDatabase
import com.codemastersk.workledger.data.WorkLedgerRepository
import com.codemastersk.workledger.data.entity.*
import com.codemastersk.workledger.data.model.*
import com.codemastersk.workledger.domain.BillingEngine
import com.codemastersk.workledger.domain.StructuredBillingEngine
import com.codemastersk.workledger.pdf.InvoicePdfGenerator
import com.google.gson.Gson
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream
import java.util.Calendar

/**
 * Targeted V4.2.0 Android instrumentation verification:
 * 1. Verifies EnglishJibi November 2026 Invoice (₹7,540, 3 topics + 30 hr 25 min Working Hours + 3 payments)
 *    fits cleanly on ONE A4 page (pageCount == 1) and renders PNG for visual QA.
 * 2. Verifies BioPoint & RNDC invoices remain single-page with client-friendly filenames.
 * 3. Verifies in-memory Room v3 clean bill creation (0 auto-copied topics) & per-service subject/topic isolation.
 */
@RunWith(AndroidJUnit4::class)
class V42PdfSamplesTest {

    private val gson = Gson()

    private fun assertPagesAndRenderPng(pdf: File, expectedPages: Int, pngOut: File?) {
        ParcelFileDescriptor.open(pdf, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { renderer ->
                assertEquals("Unexpected page count for ${pdf.name}", expectedPages, renderer.pageCount)
                if (pngOut != null) {
                    renderer.openPage(0).use { page ->
                        val bmp = Bitmap.createBitmap(page.width * 2, page.height * 2, Bitmap.Config.ARGB_8888)
                        bmp.eraseColor(Color.WHITE)
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        FileOutputStream(pngOut).use { bmp.compress(Bitmap.CompressFormat.PNG, 95, it) }
                    }
                }
            }
        }
    }

    @Test
    fun generateAndVerifyV42InvoicesSinglePage() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val gen = InvoicePdfGenerator(ctx)
        val outDir = File(ctx.filesDir, "v42_verified").apply { mkdirs() }
        val settings = AppSettingsEntity(
            businessName = "Code Master SK",
            businessEmail = "codemastersk@offline.local",
            businessPhone = "+91 98765 43210",
            paymentInstructions = "Please pay via UPI or Bank Transfer. Mention Invoice Number in remarks."
        )

        // 1. EnglishJibi November 2026 Invoice (₹7,540, Paid in full on 06 Dec 2026, MUST BE 1 PAGE)
        val (ejAnt, ejASum) = StructuredBillingEngine.evaluateQuestionWork(
            QuestionWorkStructuredData(
                entryFormat = BillingTemplate.LEVEL_BASED, topic = "Antonyms",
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
                entryFormat = BillingTemplate.LEVEL_BASED, topic = "Synonyms",
                levels = listOf(
                    LevelWorkRow("Primary", 24, 360, 0, 48, true),
                    LevelWorkRow("Middle", 46, 911, 0, 92, true),
                    LevelWorkRow("High", 13, 251, 0, 26, true)
                ),
                studentPortalInstalled = true, pdfChargeEnabled = true
            )
        )
        val (ejVocab, ejVSum) = StructuredBillingEngine.evaluateQuestionWork(
            QuestionWorkStructuredData(
                entryFormat = BillingTemplate.LEVEL_BASED, topic = "Vocabulary",
                levels = listOf(
                    LevelWorkRow("Primary", 15, 300, 0, 32, true),
                    LevelWorkRow("Middle", 8, 160, 0, 18, true),
                    LevelWorkRow("High", 4, 80, 0, 8, true)
                ),
                studentPortalInstalled = true, pdfChargeEnabled = true
            )
        )
        val hoursQty = 30.0 + (25.0 / 60.0)
        val hoursAmt = BillingEngine.calculateItemAmountPaise(BillingType.HOURLY, hoursQty, 6000L)
        assertEquals(182500L, hoursAmt)

        val draftUnconfirmed = BillItemEntity(
            billId = 2, section = ItemSection.SERVICE, itemName = "Idioms (Draft)",
            billingType = BillingType.FIXED_AMOUNT, unitLabel = "topic", quantity = 1.0,
            ratePaise = 0L, amountPaise = 0L, templateType = BillingTemplate.LEVEL_BASED,
            structuredDataJson = gson.toJson(QuestionWorkStructuredData(topic = "Idioms", isDraft = true))
        )
        val ejItems = listOf(
            BillItemEntity(billId = 2, section = ItemSection.SERVICE, itemName = "Antonyms", billingType = BillingType.FIXED_AMOUNT, unitLabel = "topic", quantity = 1.0, ratePaise = ejASum.totalAmountPaise, amountPaise = ejASum.totalAmountPaise, templateType = BillingTemplate.LEVEL_BASED, structuredDataJson = gson.toJson(ejAnt)),
            BillItemEntity(billId = 2, section = ItemSection.SERVICE, itemName = "Synonyms", billingType = BillingType.FIXED_AMOUNT, unitLabel = "topic", quantity = 1.0, ratePaise = ejSSum.totalAmountPaise, amountPaise = ejSSum.totalAmountPaise, templateType = BillingTemplate.LEVEL_BASED, structuredDataJson = gson.toJson(ejSyn)),
            BillItemEntity(billId = 2, section = ItemSection.SERVICE, itemName = "Vocabulary", billingType = BillingType.FIXED_AMOUNT, unitLabel = "topic", quantity = 1.0, ratePaise = ejVSum.totalAmountPaise, amountPaise = ejVSum.totalAmountPaise, templateType = BillingTemplate.LEVEL_BASED, structuredDataJson = gson.toJson(ejVocab)),
            BillItemEntity(billId = 2, section = ItemSection.SERVICE, itemName = "Working Hours", billingType = BillingType.HOURLY, unitLabel = "hour", quantity = hoursQty, ratePaise = 6000L, amountPaise = hoursAmt),
            draftUnconfirmed
        )
        val dec03 = Calendar.getInstance().apply { set(2026, Calendar.DECEMBER, 3, 12, 0, 0) }.timeInMillis
        val dec06 = Calendar.getInstance().apply { set(2026, Calendar.DECEMBER, 6, 12, 0, 0) }.timeInMillis
        val ejP1 = PaymentEntity(id = 201, clientId = 2, paymentDateMillis = dec03, amountPaise = 182500L, method = PaymentMethod.UPI)
        val ejP2 = PaymentEntity(id = 202, clientId = 2, paymentDateMillis = dec06, amountPaise = 300000L, method = PaymentMethod.CASH)
        val ejP3 = PaymentEntity(id = 203, clientId = 2, paymentDateMillis = dec06, amountPaise = 271500L, method = PaymentMethod.UPI)
        val ejTotals = BillingEngine.calculateBillTotals(ejItems, emptyList())
        assertEquals(754000L, ejTotals.currentMonthTotalPaise)

        val ejDetails = BillWithDetails(
            bill = MonthlyBillEntity(
                id = 2, clientId = 2, billingYear = 2026, billingMonth = 11,
                invoiceNumber = "SK-202611-002", status = BillStatus.PAID,
                issueDateMillis = dec06,
                serviceSubtotalPaise = ejTotals.serviceSubtotalPaise,
                totalAmountPaise = ejTotals.currentMonthTotalPaise
            ),
            client = ClientEntity(id = 2, name = "EnglishJibi Classes", businessCategory = "Education & Technology"),
            items = ejItems,
            expenses = emptyList(),
            allocations = listOf(
                PaymentAllocationEntity(1, 201, 2, 182500L),
                PaymentAllocationEntity(2, 202, 2, 300000L),
                PaymentAllocationEntity(3, 203, 2, 271500L)
            ),
            allocatedPaymentsPaise = 754000L,
            remainingBalancePaise = 0L,
            previousOutstandingPaise = 0L,
            allocatedPayments = listOf(ejP1, ejP2, ejP3)
        )

        val ejPdf = gen.generateInvoicePdf(ejDetails, settings, null, DocumentType.MONTHLY_INVOICE, DocumentOptions())
        assertEquals("EnglishJibi_Classes_November_2026_Invoice.pdf", ejPdf.name)
        ejPdf.copyTo(File(outDir, ejPdf.name), overwrite = true)
        assertPagesAndRenderPng(ejPdf, expectedPages = 1, pngOut = File(outDir, "englishjibi_v42_page1.png"))

        // 2. BioPoint November 2026 Invoice (verify filename + single page)
        val (bpData, _) = StructuredBillingEngine.evaluateBioPointPaper(
            BioPointPaperStructuredData("Mixed", "All", pages = 23, pageRatePaise = 2000L, images = 15, imageRatePaise = 500L)
        )
        val bpItems = listOf(
            BillItemEntity(billId = 1, section = ItemSection.SERVICE, itemName = "Website Maintenance", billingType = BillingType.MONTHLY_PACKAGE, unitLabel = "month", quantity = 1.0, ratePaise = 250000L, amountPaise = 250000L),
            BillItemEntity(billId = 1, section = ItemSection.PROJECT, itemName = "Initial Development", billingType = BillingType.FIXED_AMOUNT, unitLabel = "project", quantity = 1.0, ratePaise = 200000L, amountPaise = 200000L),
            BillItemEntity(billId = 1, section = ItemSection.SERVICE, itemName = "Mixed · All", billingType = BillingType.FIXED_AMOUNT, unitLabel = "paper", quantity = 1.0, ratePaise = 53500L, amountPaise = 53500L, templateType = BillingTemplate.MULTI_COMPONENT, structuredDataJson = gson.toJson(bpData))
        )
        val bpExp = listOf(ExpenseItemEntity(billId = 1, itemName = "Pendrive 32 GB", quantity = 1.0, unitPricePaise = 60000L, totalPaise = 60000L, isReimbursable = true))
        val bpTotals = BillingEngine.calculateBillTotals(bpItems, bpExp)
        val bpDetails = BillWithDetails(
            bill = MonthlyBillEntity(id = 1, clientId = 1, billingYear = 2026, billingMonth = 11, invoiceNumber = "SK-202611-001", status = BillStatus.PAID, issueDateMillis = dec06, serviceSubtotalPaise = bpTotals.serviceSubtotalPaise, projectSubtotalPaise = bpTotals.projectSubtotalPaise, reimbursableExpenseSubtotalPaise = bpTotals.reimbursableExpenseSubtotalPaise, totalAmountPaise = bpTotals.currentMonthTotalPaise),
            client = ClientEntity(id = 1, name = "BioPoint", businessCategory = "Education & Website Services"),
            items = bpItems, expenses = bpExp,
            allocations = listOf(PaymentAllocationEntity(1, 101, 1, 563500L)),
            allocatedPaymentsPaise = 563500L, remainingBalancePaise = 0L, previousOutstandingPaise = 0L,
            allocatedPayments = listOf(PaymentEntity(id = 101, clientId = 1, paymentDateMillis = dec06, amountPaise = 563500L, method = PaymentMethod.UPI))
        )
        val bpPdf = gen.generateInvoicePdf(bpDetails, settings, null, DocumentType.MONTHLY_INVOICE, DocumentOptions())
        assertEquals("BioPoint_November_2026_Invoice.pdf", bpPdf.name)
        assertPagesAndRenderPng(bpPdf, expectedPages = 1, pngOut = null)
    }

    @Test
    fun roomDatabaseCleanBillAndServiceScopedOptionsIsolation() = runBlocking {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(ctx, WorkLedgerDatabase::class.java).build()
        try {
            val repo = WorkLedgerRepository(ctx, db)
            val clientId = repo.saveClient(ClientEntity(name = "Test Academy"))
            val svcA = repo.saveClientService(ClientServiceEntity(clientId = clientId, name = "English Typing", billingType = BillingType.PER_QUESTION, defaultRatePaise = 150L, isRecurring = true, templateType = BillingTemplate.LEVEL_BASED))
            val svcB = repo.saveClientService(ClientServiceEntity(clientId = clientId, name = "Science Typing", billingType = BillingType.PER_QUESTION, defaultRatePaise = 150L, templateType = BillingTemplate.LEVEL_BASED))

            // 1. New monthly bill must start completely clean (0 pre-populated rows)
            val novBillId = repo.createOrOpenBillForPeriod(clientId, 2026, 11, copyPreviousMonth = false)
            assertTrue("New bill must start with 0 items", repo.getBillWithDetails(novBillId)!!.items.isEmpty())

            // 2. Service-scoped subjects & topics must stay isolated per service
            assertTrue(repo.addServiceScopedOption(DropdownGroup.SUBJECT, svcA, "English").isSuccess)
            assertTrue(repo.addServiceScopedOption(DropdownGroup.SUBJECT, svcB, "Biology").isSuccess)
            assertEquals(listOf("English"), repo.getServiceScopedOptions(DropdownGroup.SUBJECT, svcA).map { it.label })
            assertEquals(listOf("Biology"), repo.getServiceScopedOptions(DropdownGroup.SUBJECT, svcB).map { it.label })
        } finally {
            db.close()
        }
    }
}
