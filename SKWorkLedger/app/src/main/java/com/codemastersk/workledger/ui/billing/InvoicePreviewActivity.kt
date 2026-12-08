package com.codemastersk.workledger.ui.billing

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.view.GestureDetector
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import com.codemastersk.workledger.R
import com.codemastersk.workledger.WorkLedgerApp
import com.codemastersk.workledger.data.entity.BillStatus
import com.codemastersk.workledger.data.entity.BillingTemplate
import com.codemastersk.workledger.data.entity.InvoiceTemplate
import com.codemastersk.workledger.data.model.BillWithDetails
import com.codemastersk.workledger.pdf.InvoicePdfGenerator
import com.codemastersk.workledger.ui.UiHelpers
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class InvoicePreviewActivity : AppCompatActivity() {

    private var billId: Long = 0L
    private var templateOverride: String? = null
    private var docType: String = com.codemastersk.workledger.data.entity.DocumentType.COMBINED_INVOICE_REPORT
    private var docOptions: com.codemastersk.workledger.data.model.DocumentOptions = com.codemastersk.workledger.data.model.DocumentOptions()
    private var currentDetails: BillWithDetails? = null
    private var renderedFile: File? = null
    private var zoomScale: Float = 1f
    private val pageImageViews = mutableListOf<Pair<ImageView, Bitmap>>()

    private lateinit var tvSub: TextView
    private lateinit var pdfPagesContainer: LinearLayout
    private lateinit var btnPrimary: MaterialButton
    private lateinit var btnSecondary: MaterialButton

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_invoice_preview)

        val root = findViewById<View>(R.id.rootInvoicePreview)
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        billId = intent.getLongExtra("bill_id", 0L)
        if (billId == 0L) { finish(); return }

        tvSub = findViewById(R.id.tvPreviewSub)
        pdfPagesContainer = findViewById(R.id.pdfPagesContainer)
        btnPrimary = findViewById(R.id.btnPrimaryPreview)
        btnSecondary = findViewById(R.id.btnSecondaryPreview)

        findViewById<ImageButton>(R.id.btnBack).setOnClickListener { finish() }

        val pdfGen = InvoicePdfGenerator(this)

        findViewById<ImageButton>(R.id.btnPrint).setOnClickListener {
            renderedFile?.let { pdfGen.printPdf(this, it, "Invoice_${currentDetails?.bill?.invoiceNumber.orEmpty()}") }
        }
        findViewById<ImageButton>(R.id.btnOverflow).setOnClickListener { anchor ->
            PopupMenu(this, anchor).apply {
                menu.add(0, 10, 0, "Document options...")
                menu.add(0, 11, 1, "Invoice + Work Breakdown")
                menu.add(0, 14, 2, "Updated Payment Statement")
                menu.add(0, 12, 3, "Original / Simple Invoice")
                menu.add(0, 13, 4, "Detailed Work Report")
                menu.add(0, 1, 5, "Detailed layout")
                menu.add(0, 2, 6, "Compact layout")
                menu.add(0, 3, 7, "Share PDF")
                setOnMenuItemClickListener { item ->
                    when (item.itemId) {
                        10 -> showDocumentOptionsSheet()
                        11 -> { docType = com.codemastersk.workledger.data.entity.DocumentType.COMBINED_INVOICE_REPORT; renderPreview() }
                        14 -> { docType = com.codemastersk.workledger.data.entity.DocumentType.PAYMENT_STATEMENT; renderPreview() }
                        12 -> { docType = com.codemastersk.workledger.data.entity.DocumentType.MONTHLY_INVOICE; renderPreview() }
                        13 -> { docType = com.codemastersk.workledger.data.entity.DocumentType.DETAILED_WORK_REPORT; renderPreview() }
                        1 -> { templateOverride = InvoiceTemplate.DETAILED; renderPreview() }
                        2 -> { templateOverride = InvoiceTemplate.COMPACT; renderPreview() }
                        3 -> renderedFile?.let { pdfGen.sharePdf(it, "Invoice ${currentDetails?.bill?.invoiceNumber.orEmpty()}") }
                    }
                    true
                }
                show()
            }
        }

        btnSecondary.setOnClickListener {
            renderedFile?.let {
                Toast.makeText(this, "Saved offline: ${it.name}", Toast.LENGTH_LONG).show()
            }
        }

        var isFinalizing = false
        btnPrimary.setOnClickListener {
            val d = currentDetails ?: return@setOnClickListener
            val repo = (application as WorkLedgerApp).repository
            if (d.bill.status == BillStatus.DRAFT) {
                if (isFinalizing) return@setOnClickListener
                isFinalizing = true
                btnPrimary.isEnabled = false
                lifecycleScope.launch {
                    try {
                        repo.finalizeBill(billId)
                        withContext(Dispatchers.Main) {
                            Toast.makeText(this@InvoicePreviewActivity, "Invoice finalized", Toast.LENGTH_SHORT).show()
                            renderPreview()
                        }
                    } finally {
                        withContext(Dispatchers.Main) {
                            isFinalizing = false
                            btnPrimary.isEnabled = true
                        }
                    }
                }
            } else {
                renderedFile?.let { pdfGen.sharePdf(it, "Invoice ${d.bill.invoiceNumber}") }
            }
        }

        renderPreview()
    }

    private fun renderPreview() {
        val repo = (application as WorkLedgerApp).repository
        lifecycleScope.launch {
            val d = repo.getBillWithDetails(billId) ?: run { finish(); return@launch }
            val settings = repo.getSettings()
            docOptions = repo.getDocumentOptions(d.client.id, docType)
            currentDetails = d

            val pdfFile = withContext(Dispatchers.IO) {
                InvoicePdfGenerator(this@InvoicePreviewActivity).generateInvoicePdf(d, settings, templateOverride, docType, docOptions)
            }
            renderedFile = pdfFile

            val bitmaps = withContext(Dispatchers.IO) { renderPdfToBitmaps(pdfFile) }

            withContext(Dispatchers.Main) {
                tvSub.text = "${d.bill.invoiceNumber} • ${BillStatus.displayLabel(d.bill.status)}"
                btnPrimary.text = if (d.bill.status == BillStatus.DRAFT) "Generate Invoice" else "Share Invoice"

                pdfPagesContainer.removeAllViews()
                pageImageViews.clear()
                val baseWidthPx = (resources.displayMetrics.widthPixels - UiHelpers.dp(this@InvoicePreviewActivity, 34)).coerceAtLeast(300)

                fun applyZoom(newScale: Float) {
                    zoomScale = newScale.coerceIn(1f, 2.5f)
                    pageImageViews.forEach { (iv, bmp) ->
                        val targetW = (baseWidthPx * zoomScale).toInt()
                        val targetH = (targetW.toFloat() * bmp.height.toFloat() / bmp.width.toFloat()).toInt()
                        iv.layoutParams = iv.layoutParams.apply {
                            width = targetW
                            height = targetH
                        }
                        iv.requestLayout()
                    }
                }

                val scaleDetector = ScaleGestureDetector(this@InvoicePreviewActivity, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
                    override fun onScale(detector: ScaleGestureDetector): Boolean {
                        applyZoom(zoomScale * detector.scaleFactor)
                        return true
                    }
                })
                val tapDetector = GestureDetector(this@InvoicePreviewActivity, object : GestureDetector.SimpleOnGestureListener() {
                    override fun onDoubleTap(e: android.view.MotionEvent): Boolean {
                        applyZoom(if (zoomScale > 1.2f) 1f else 1.75f)
                        return true
                    }
                })

                bitmaps.forEachIndexed { idx, bmp ->
                    val card = MaterialCardView(this@InvoicePreviewActivity, null, com.google.android.material.R.attr.materialCardViewOutlinedStyle).apply {
                        radius = UiHelpers.dp(this@InvoicePreviewActivity, 8).toFloat()
                        cardElevation = 0f
                        strokeWidth = UiHelpers.dp(this@InvoicePreviewActivity, 1)
                        strokeColor = ContextCompat.getColor(this@InvoicePreviewActivity, R.color.border_default)
                        setCardBackgroundColor(Color.WHITE)
                        layoutParams = LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT
                        ).apply { bottomMargin = UiHelpers.dp(this@InvoicePreviewActivity, 14) }
                    }
                    val hScroll = HorizontalScrollView(this@InvoicePreviewActivity).apply {
                        isFillViewport = true
                        isHorizontalScrollBarEnabled = false
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT
                        )
                    }
                    val targetW = (baseWidthPx * zoomScale).toInt()
                    val targetH = (targetW.toFloat() * bmp.height.toFloat() / bmp.width.toFloat()).toInt()
                    val iv = object : androidx.appcompat.widget.AppCompatImageView(this@InvoicePreviewActivity) {
                        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                            val w = layoutParams?.width?.takeIf { it > 0 } ?: targetW
                            val h = layoutParams?.height?.takeIf { it > 0 } ?: targetH
                            setMeasuredDimension(w, h)
                        }
                    }.apply {
                        setImageBitmap(bmp)
                        scaleType = ImageView.ScaleType.FIT_XY
                        contentDescription = "Invoice page ${idx + 1}"
                        layoutParams = ViewGroup.LayoutParams(targetW, targetH)
                        setOnTouchListener { v, event ->
                            scaleDetector.onTouchEvent(event)
                            tapDetector.onTouchEvent(event)
                            if (event.pointerCount > 1) {
                                v.parent?.requestDisallowInterceptTouchEvent(true)
                            }
                            event.pointerCount > 1
                        }
                    }
                    pageImageViews.add(iv to bmp)
                    hScroll.addView(iv)
                    card.addView(hScroll)
                    pdfPagesContainer.addView(card)
                }
            }
        }
    }

    private fun renderPdfToBitmaps(file: File): List<Bitmap> {
        val list = mutableListOf<Bitmap>()
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { renderer ->
                for (i in 0 until renderer.pageCount) {
                    renderer.openPage(i).use { page ->
                        val scale = 2
                        val bmp = Bitmap.createBitmap(page.width * scale, page.height * scale, Bitmap.Config.ARGB_8888)
                        bmp.eraseColor(Color.WHITE)
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        list.add(bmp)
                    }
                }
            }
        }
        return list
    }

    private fun showDocumentOptionsSheet() {
        val d = currentDetails ?: return
        val repo = (application as WorkLedgerApp).repository
        val (sheet, content, _) = UiHelpers.createExpandedBottomSheet(this, "Document Options")

        val hasQuestionItems = d.items.any { it.templateType == BillingTemplate.LEVEL_BASED || it.templateType == BillingTemplate.TOPIC_BASED }
        val hasLevelItems = d.items.any { it.templateType == BillingTemplate.LEVEL_BASED }
        val hasBioPointItems = d.items.any { it.templateType == BillingTemplate.MULTI_COMPONENT }
        val hasPackageItems = d.items.any { it.templateType == BillingTemplate.MONTHLY_PACKAGE }
        val hasCompletionDates = d.items.any { it.completionDateMillis != null }
        val hasExpenses = d.expenses.any { it.isReimbursable && it.totalPaise > 0L }
        val hasPayments = d.allocatedPaymentEntries.isNotEmpty()
        val hasNotes = d.bill.notes.isNotBlank()
        val hasAnyStructured = hasQuestionItems || hasBioPointItems || hasPackageItems

        var incWork = docOptions.includeWorkBreakdown
        var incComponents = docOptions.includePricingComponents
        var incDescriptions = docOptions.includeWorkDescriptions
        var incLevels = docOptions.includeLevelDetails
        var incTP = docOptions.includeTeacherPortal
        var incSP = docOptions.includeStudentPortal
        var incPages = docOptions.includePdfPages
        var incInst = docOptions.includeInstituteAndClass
        var incDates = docOptions.includeCompletionDates
        var incPkg = docOptions.includePackageProgress
        var incExpenses = docOptions.includeExpenses
        var incPurchaseDates = docOptions.includePurchaseDates
        var incPaymentHistory = docOptions.includePaymentHistory
        var showPayDates = docOptions.showPaymentDates
        var showPayMethods = docOptions.showPaymentMethods
        var showPayRefs = docOptions.showTransactionRefs
        var incNotes = docOptions.includeNotes
        var incBizContact = docOptions.includeBusinessContact

        fun addGroupLabel(title: String) {
            content.addView(TextView(this).apply {
                text = title.uppercase()
                textSize = 11.5f
                setTypeface(null, android.graphics.Typeface.BOLD)
                setTextColor(ContextCompat.getColor(this@InvoicePreviewActivity, R.color.text_muted))
                setPadding(0, UiHelpers.dp(this@InvoicePreviewActivity, 10), 0, UiHelpers.dp(this@InvoicePreviewActivity, 2))
            })
        }

        addGroupLabel("Services & Work Details")
        UiHelpers.addSelectableCheckboxRow(this, content, "Work descriptions", initialChecked = incDescriptions) { incDescriptions = it }
        if (hasAnyStructured) {
            UiHelpers.addSelectableCheckboxRow(
                this, content,
                label = "Detailed work breakdown",
                subtitle = "Structured work tables below invoice items",
                initialChecked = incWork
            ) { incWork = it }
        }
        if (hasBioPointItems) {
            UiHelpers.addSelectableCheckboxRow(
                this, content,
                label = "Pricing components",
                subtitle = "Show page typing and additional image sub-lines",
                initialChecked = incComponents
            ) { incComponents = it }
            UiHelpers.addSelectableCheckboxRow(this, content, "Institute & class details", initialChecked = incInst) { incInst = it }
        }
        if (hasLevelItems) {
            UiHelpers.addSelectableCheckboxRow(this, content, "Level-wise details", subtitle = "Primary, Middle, and High table", initialChecked = incLevels) { incLevels = it }
        }
        if (hasQuestionItems) {
            UiHelpers.addSelectableCheckboxRow(this, content, "Teacher Portal details", initialChecked = incTP) { incTP = it }
            UiHelpers.addSelectableCheckboxRow(this, content, "Student Portal details", initialChecked = incSP) { incSP = it }
            UiHelpers.addSelectableCheckboxRow(this, content, "PDF page counts & charges", initialChecked = incPages) { incPages = it }
        }
        if (hasCompletionDates || hasBioPointItems) {
            UiHelpers.addSelectableCheckboxRow(this, content, "Work completion dates", initialChecked = incDates) { incDates = it }
        }
        if (hasPackageItems) {
            UiHelpers.addSelectableCheckboxRow(this, content, "Monthly package deliverables", subtitle = "Agreed, delivered, and remaining counts", initialChecked = incPkg) { incPkg = it }
        }

        if (hasExpenses) {
            addGroupLabel("Expenses")
            UiHelpers.addSelectableCheckboxRow(this, content, "Reimbursable expenses", initialChecked = incExpenses) { incExpenses = it }
            UiHelpers.addSelectableCheckboxRow(this, content, "Purchase dates", initialChecked = incPurchaseDates) { incPurchaseDates = it }
        }

        if (hasPayments) {
            addGroupLabel("Payment Documentation")
            UiHelpers.addSelectableCheckboxRow(this, content, "Payment history table", subtitle = "Show each allocated payment transaction", initialChecked = incPaymentHistory) { incPaymentHistory = it }
            UiHelpers.addSelectableCheckboxRow(this, content, "Payment received dates", initialChecked = showPayDates) { showPayDates = it }
            UiHelpers.addSelectableCheckboxRow(this, content, "Payment methods", initialChecked = showPayMethods) { showPayMethods = it }
            UiHelpers.addSelectableCheckboxRow(this, content, "Transaction references", initialChecked = showPayRefs) { showPayRefs = it }
        }

        addGroupLabel("General")
        if (hasNotes) {
            UiHelpers.addSelectableCheckboxRow(this, content, "Client-facing notes", initialChecked = incNotes) { incNotes = it }
        }
        UiHelpers.addSelectableCheckboxRow(this, content, "Business contact details", initialChecked = incBizContact) { incBizContact = it }

        UiHelpers.addPrimarySheetButton(this, content, "Apply & Refresh Preview") {
            val updated = docOptions.copy(
                includeWorkBreakdown = incWork,
                includePricingComponents = incComponents,
                includeWorkDescriptions = incDescriptions,
                includeLevelDetails = incLevels,
                includeTeacherPortal = incTP,
                includeStudentPortal = incSP,
                includePdfPages = incPages,
                includeInstituteAndClass = incInst,
                includeCompletionDates = incDates,
                includePackageProgress = incPkg,
                includeExpenses = incExpenses,
                includePurchaseDates = incPurchaseDates,
                includePaymentHistory = incPaymentHistory,
                showPaymentDates = showPayDates,
                showPaymentMethods = showPayMethods,
                showTransactionRefs = showPayRefs,
                includeNotes = incNotes,
                includeBusinessContact = incBizContact
            )
            lifecycleScope.launch {
                repo.saveDocumentOptions(d.client.id, docType, updated)
                withContext(Dispatchers.Main) {
                    sheet.dismiss()
                    renderPreview()
                }
            }
        }
        sheet.show()
    }
}
