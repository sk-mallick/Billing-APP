package com.codemastersk.workledger.ui.billing

import android.content.Context
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.core.content.ContextCompat
import com.codemastersk.workledger.R
import com.codemastersk.workledger.data.WorkLedgerRepository
import com.codemastersk.workledger.data.entity.*
import com.codemastersk.workledger.data.model.*
import com.codemastersk.workledger.domain.BillingEngine
import com.codemastersk.workledger.domain.StructuredBillingEngine
import com.codemastersk.workledger.ui.UiHelpers
import com.google.android.material.button.MaterialButton
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

object StructuredItemSheets {

    private val gson = Gson()

    fun parseLinkedComponents(json: String): List<LinkedPricingComponent> {
        if (json.isBlank()) return emptyList()
        val type = object : TypeToken<List<LinkedPricingComponent>>() {}.type
        return runCatching { gson.fromJson<List<LinkedPricingComponent>>(json, type) }.getOrDefault(emptyList())
    }

    /**
     * Entry router for Question Typing (Topic-Based vs Level-Based Sequential Stepper).
     */
    fun openQuestionTypingFlow(
        ctx: Context,
        scope: CoroutineScope,
        repo: WorkLedgerRepository,
        billId: Long,
        clientId: Long,
        service: ClientServiceEntity?,
        existingItem: BillItemEntity?,
        currencySymbol: String,
        onSave: (BillItemEntity) -> Unit
    ) {
        val existingData = existingItem?.structuredDataJson?.takeIf { it.isNotBlank() }?.let {
            runCatching { gson.fromJson(it, QuestionWorkStructuredData::class.java) }.getOrNull()
        }
        if (existingData != null) {
            if (existingData.entryFormat == BillingTemplate.LEVEL_BASED) {
                showLevelBasedStepperSheet(ctx, scope, repo, billId, clientId, service, existingItem, existingData, currencySymbol, onSave)
            } else {
                showTopicBasedSheet(ctx, scope, repo, billId, clientId, service, existingItem, existingData, currencySymbol, onSave)
            }
            return
        }

        val linked = parseLinkedComponents(service?.linkedComponentsJson.orEmpty())
        val qRate = service?.defaultRatePaise?.takeIf { it > 0L } ?: 150L
        val tRate = linked.find { it.key == "TEACHER_PORTAL" }?.defaultRatePaise ?: 2000L
        val sRate = linked.find { it.key == "STUDENT_PORTAL" }?.defaultRatePaise ?: 5000L
        val pRate = linked.find { it.key == "PDF_PREP" }?.defaultRatePaise ?: 200L

        val baseData = QuestionWorkStructuredData(
            questionRatePaise = qRate,
            teacherPortalRatePaise = tRate,
            studentPortalRatePaise = sRate,
            pdfPageRatePaise = pRate
        )

        val workCfg = ServiceWorkConfig.parse(service?.defaultEntryFormat)
        val prefFormat = workCfg.entryFormat
        if (prefFormat == BillingTemplate.TOPIC_BASED) {
            showTopicBasedSheet(ctx, scope, repo, billId, clientId, service, null, baseData.copy(entryFormat = BillingTemplate.TOPIC_BASED), currencySymbol, onSave)
        } else if (prefFormat == BillingTemplate.LEVEL_BASED) {
            showLevelBasedStepperSheet(ctx, scope, repo, billId, clientId, service, null, baseData.copy(entryFormat = BillingTemplate.LEVEL_BASED), currencySymbol, onSave)
        } else {
            // Compact format chooser
            UiHelpers.showSelectionSheet(
                ctx, "Question Typing Format",
                listOf("Level-Based (Primary → Middle → High)", "Topic-Based (Single Topic)"),
                0
            ) { idx ->
                if (idx == 0) {
                    showLevelBasedStepperSheet(ctx, scope, repo, billId, clientId, service, null, baseData.copy(entryFormat = BillingTemplate.LEVEL_BASED), currencySymbol, onSave)
                } else {
                    showTopicBasedSheet(ctx, scope, repo, billId, clientId, service, null, baseData.copy(entryFormat = BillingTemplate.TOPIC_BASED), currencySymbol, onSave)
                }
            }
        }
    }

    /**
     * Renders Subject & Topic inputs according to the client service's ServiceWorkConfig.
     * Subject is ALWAYS optional (or hidden when SubjectInputMode.HIDDEN).
     * Topic supports MANUAL text, SUGGESTIONS (text + clickable saved topic chips), or DROPDOWN.
     */
    private fun addConfiguredSubjectAndTopicInputs(
        ctx: Context,
        scope: CoroutineScope,
        repo: WorkLedgerRepository,
        parent: LinearLayout,
        service: ClientServiceEntity?,
        initialSubject: String,
        initialTopic: String,
        onChanged: () -> Unit = {}
    ): Pair<() -> String, () -> String> {
        val cfg = ServiceWorkConfig.parse(service?.defaultEntryFormat)
        val serviceScope = service?.id?.takeIf { it > 0L }?.let { ServiceWorkConfig.serviceScopeKey(it) } ?: ""

        val getSubject: () -> String = when (cfg.subjectMode) {
            SubjectInputMode.HIDDEN -> {
                val getter: () -> String = { "" }
                getter
            }
            SubjectInputMode.DROPDOWN -> {
                val ddSub = UiHelpers.addSmartDropdown(
                    ctx, scope, repo, parent, "Subject (optional)",
                    DropdownGroup.SUBJECT, initialSubject,
                    parentValueProvider = { serviceScope },
                    onChanged = { onChanged() }
                )
                val getter: () -> String = { ddSub.selectedValue }
                getter
            }
            else -> {
                val etSub = UiHelpers.addLabeledInput(
                    ctx, parent, "Subject (optional)", initialSubject,
                    hint = "Leave blank if not needed"
                )
                etSub.addTextChangedListener(object : TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
                    override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
                    override fun afterTextChanged(s: Editable?) = onChanged()
                })
                val getter: () -> String = { etSub.text.toString().trim() }
                getter
            }
        }

        val getTopic: () -> String = when (cfg.topicMode) {
            TopicInputMode.DROPDOWN -> {
                val ddTop = UiHelpers.addSmartDropdown(
                    ctx, scope, repo, parent, "Topic *",
                    DropdownGroup.TOPIC, initialTopic,
                    parentValueProvider = { serviceScope },
                    onChanged = { onChanged() }
                )
                val getter: () -> String = { ddTop.selectedValue }
                getter
            }
            TopicInputMode.MANUAL -> {
                val etTop = UiHelpers.addLabeledInput(
                    ctx, parent, "Topic *", initialTopic,
                    hint = "e.g. Antonyms, Synonyms"
                )
                etTop.addTextChangedListener(object : TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
                    override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
                    override fun afterTextChanged(s: Editable?) = onChanged()
                })
                val getter: () -> String = { etTop.text.toString().trim() }
                getter
            }
            else -> {
                val etTop = UiHelpers.addLabeledInput(
                    ctx, parent, "Topic *", initialTopic,
                    hint = "Type topic or tap suggestion below"
                )
                etTop.addTextChangedListener(object : TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
                    override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
                    override fun afterTextChanged(s: Editable?) = onChanged()
                })
                // Load service-scoped topic suggestions as compact clickable chips
                if (service != null && service.id > 0L) {
                    val chipScroll = HorizontalScrollView(ctx).apply {
                        isHorizontalScrollBarEnabled = false
                        visibility = View.GONE
                        setPadding(0, dp(ctx, 6), 0, dp(ctx, 2))
                    }
                    val chipRow = LinearLayout(ctx).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                    }
                    chipScroll.addView(chipRow)
                    parent.addView(chipScroll)
                    scope.launch {
                        val savedTopics = repo.getServiceScopedOptions(DropdownGroup.TOPIC, service.id, includeArchived = false)
                        withContext(Dispatchers.Main) {
                            if (savedTopics.isNotEmpty()) {
                                chipRow.removeAllViews()
                                savedTopics.forEach { opt ->
                                    val chip = TextView(ctx).apply {
                                        text = opt.label
                                        textSize = 12f
                                        setTextColor(ContextCompat.getColor(ctx, R.color.accent_link))
                                        background = ContextCompat.getDrawable(ctx, R.drawable.bg_box_outline)
                                        setPadding(dp(ctx, 10), dp(ctx, 5), dp(ctx, 10), dp(ctx, 5))
                                        layoutParams = LinearLayout.LayoutParams(
                                            ViewGroup.LayoutParams.WRAP_CONTENT,
                                            ViewGroup.LayoutParams.WRAP_CONTENT
                                        ).apply { marginEnd = dp(ctx, 6) }
                                        setOnClickListener {
                                            etTop.setText(opt.label)
                                            etTop.setSelection(opt.label.length)
                                            onChanged()
                                        }
                                    }
                                    chipRow.addView(chip)
                                }
                                chipScroll.visibility = View.VISIBLE
                            }
                        }
                    }
                }
                { etTop.text.toString().trim() }
            }
        }
        return getSubject to getTopic
    }

    /**
     * Topic-Based Question Typing (no Primary/Middle/High classification).
     */
    private fun showTopicBasedSheet(
        ctx: Context,
        scope: CoroutineScope,
        repo: WorkLedgerRepository,
        billId: Long,
        clientId: Long,
        service: ClientServiceEntity?,
        existingItem: BillItemEntity?,
        initial: QuestionWorkStructuredData,
        sym: String,
        onSave: (BillItemEntity) -> Unit
    ) {
        val (sheet, content, _) = UiHelpers.createExpandedBottomSheet(ctx, "Topic-Based Question Typing")

        val (getSubject, getTopic) = addConfiguredSubjectAndTopicInputs(
            ctx, scope, repo, content, service, initial.subject, initial.topic
        )
        val etQuestions = UiHelpers.addLabeledInput(ctx, content, "Number of Questions *", if (initial.questions > 0) initial.questions.toString() else "", InputType.TYPE_CLASS_NUMBER, "0")
        val etSets = UiHelpers.addLabeledInput(ctx, content, "Sets (optional)", if (initial.sets > 0) initial.sets.toString() else "", InputType.TYPE_CLASS_NUMBER, "0")
        val etPdfPages = UiHelpers.addLabeledInput(ctx, content, "PDF Pages (optional)", if (initial.pdfPages > 0) initial.pdfPages.toString() else "", InputType.TYPE_CLASS_NUMBER, "0")

        val cbPdfCharge = UiHelpers.addSelectableCheckboxRow(
            ctx, content, "PDF Preparation",
            subtitle = "${BillingEngine.formatCurrency(initial.pdfPageRatePaise, sym)}/page",
            initialChecked = initial.pdfChargeEnabled
        )
        val etTeacherQty = UiHelpers.addLabeledInput(ctx, content, "Teacher Portal Installations (qty × ${BillingEngine.formatCurrency(initial.teacherPortalRatePaise, sym)})", if (initial.teacherPortalQty > 0) initial.teacherPortalQty.toString() else "0", InputType.TYPE_CLASS_NUMBER)
        val cbStudentPortal = UiHelpers.addSelectableCheckboxRow(
            ctx, content, "Student Portal Installation",
            trailingText = "${BillingEngine.formatCurrency(initial.studentPortalRatePaise, sym)}/topic",
            initialChecked = initial.studentPortalInstalled
        )

        val extra = UiHelpers.addExpandableSection(ctx, content, "Additional details")
        val etPdfDocs = UiHelpers.addLabeledInput(ctx, extra, "Generated PDF Documents (optional)", if (initial.pdfDocs > 0) initial.pdfDocs.toString() else "", InputType.TYPE_CLASS_NUMBER)
        val compDate = UiHelpers.addDatePickerField(ctx, extra, "Work Completion Date (optional)", existingItem?.completionDateMillis, allowFuture = false, optional = true)

        val tvLive = TextView(ctx).apply {
            textSize = 17f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setTextColor(ContextCompat.getColor(ctx, R.color.accent_link))
            setPadding(0, UiHelpers.dp(ctx, 12), 0, 0)
        }
        content.addView(tvLive)

        fun buildCurrent(): Pair<QuestionWorkStructuredData, com.codemastersk.workledger.domain.QuestionWorkSummary> {
            val d = initial.copy(
                entryFormat = BillingTemplate.TOPIC_BASED,
                subject = getSubject(),
                topic = getTopic(),
                questions = etQuestions.text.toString().toIntOrNull()?.coerceAtLeast(0) ?: 0,
                sets = etSets.text.toString().toIntOrNull()?.coerceAtLeast(0) ?: 0,
                pdfDocs = etPdfDocs.text.toString().toIntOrNull()?.coerceAtLeast(0) ?: 0,
                pdfPages = etPdfPages.text.toString().toIntOrNull()?.coerceAtLeast(0) ?: 0,
                teacherPortalQty = etTeacherQty.text.toString().toIntOrNull()?.coerceAtLeast(0) ?: 0,
                studentPortalInstalled = cbStudentPortal.isChecked,
                pdfChargeEnabled = cbPdfCharge.isChecked,
                isDraft = false
            )
            return StructuredBillingEngine.evaluateQuestionWork(d)
        }

        fun refreshLive() {
            val (_, sum) = buildCurrent()
            tvLive.text = "Total: ${BillingEngine.formatCurrency(sum.totalAmountPaise, sym)}"
        }
        val tw = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) = refreshLive()
        }
        etQuestions.addTextChangedListener(tw)
        etPdfPages.addTextChangedListener(tw)
        etTeacherQty.addTextChangedListener(tw)
        cbPdfCharge.setOnCheckedChangeListener { _, _ -> refreshLive() }
        cbStudentPortal.setOnCheckedChangeListener { _, _ -> refreshLive() }
        refreshLive()

        UiHelpers.addPrimarySheetButton(ctx, content, "Save Topic") {
            if (getTopic().isBlank()) {
                Toast.makeText(ctx, "Enter or select a Topic", Toast.LENGTH_SHORT).show()
                return@addPrimarySheetButton
            }
            val (evaluated, sum) = buildCurrent()
            val resolvedServiceId = service?.id ?: existingItem?.sourceServiceId
            if (resolvedServiceId != null && resolvedServiceId > 0L && evaluated.topic.isNotBlank()) {
                scope.launch { repo.addServiceScopedOption(DropdownGroup.TOPIC, resolvedServiceId, evaluated.topic) }
            }
            val item = (existingItem ?: BillItemEntity(billId = billId, sourceServiceId = resolvedServiceId, section = ItemSection.SERVICE, itemName = evaluated.topic)).copy(
                sourceServiceId = resolvedServiceId,
                section = ItemSection.SERVICE,
                itemName = evaluated.topic,
                description = evaluated.subject,
                billingType = BillingType.FIXED_AMOUNT,
                unitLabel = "topic",
                quantity = 1.0,
                ratePaise = sum.totalAmountPaise,
                amountPaise = sum.totalAmountPaise,
                completionDateMillis = compDate.dateMillis,
                templateType = BillingTemplate.TOPIC_BASED,
                structuredDataJson = gson.toJson(evaluated.copy(isDraft = false))
            )
            sheet.dismiss()
            onSave(item)
        }
        sheet.show()
    }

    /**
     * Level-Based Question Typing Sequential Stepper (Steps 1..6):
     * 1: Topic (& optional Subject) -> 2: Primary -> 3: Middle -> 4: High -> 5: Additional Services -> 6: Review & Save.
     * Unfinished entries prompt Continue / Save Draft / Discard instead of silently adding unconfirmed charges.
     */
    private fun showLevelBasedStepperSheet(
        ctx: Context,
        scope: CoroutineScope,
        repo: WorkLedgerRepository,
        billId: Long,
        clientId: Long,
        service: ClientServiceEntity?,
        existingItem: BillItemEntity?,
        initial: QuestionWorkStructuredData,
        sym: String,
        onSave: (BillItemEntity) -> Unit
    ) {
        val (sheet, root, _) = UiHelpers.createExpandedBottomSheet(ctx, "Level-Based Question Typing")
        sheet.setCancelable(false)
        sheet.setCanceledOnTouchOutside(false)

        var step = 1
        var subject = initial.subject
        var topic = initial.topic
        val defaultLevelNames = listOf("Primary", "Middle", "High")
        val levels = defaultLevelNames.map { ln ->
            initial.levels.find { it.levelName.equals(ln, ignoreCase = true) } ?: LevelWorkRow(ln)
        }.toMutableList()
        var studentPortal = initial.studentPortalInstalled
        var pdfChargeEnabled = initial.pdfChargeEnabled
        var compDateMillis: Long? = existingItem?.completionDateMillis
        var hasChanges = initial.isDraft

        val headerRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val tvStepHeader = TextView(ctx).apply {
            textSize = 13f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setTextColor(ContextCompat.getColor(ctx, R.color.accent_link))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val tvCloseAction = TextView(ctx).apply {
            text = "Close"
            textSize = 13f
            setTextColor(ContextCompat.getColor(ctx, R.color.text_muted))
            setPadding(dp(ctx, 10), dp(ctx, 4), dp(ctx, 2), dp(ctx, 4))
        }
        headerRow.addView(tvStepHeader)
        headerRow.addView(tvCloseAction)

        val progBar = LinearProgressIndicator(ctx).apply {
            max = 6
            progress = 1
            trackThickness = UiHelpers.dp(ctx, 4)
            trackCornerRadius = UiHelpers.dp(ctx, 2)
            setIndicatorColor(ContextCompat.getColor(ctx, R.color.accent_primary))
            trackColor = ContextCompat.getColor(ctx, R.color.progress_track)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = UiHelpers.dp(ctx, 6)
                bottomMargin = UiHelpers.dp(ctx, 12)
            }
        }
        val stepBody = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        val navRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = UiHelpers.dp(ctx, 16)
            }
        }
        val btnBack = MaterialButton(ctx, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            text = "Back"
            isAllCaps = false
            layoutParams = LinearLayout.LayoutParams(0, UiHelpers.dp(ctx, 48), 1f).apply { marginEnd = UiHelpers.dp(ctx, 8) }
        }
        val btnNext = MaterialButton(ctx).apply {
            text = "Next"
            isAllCaps = false
            setTextColor(ContextCompat.getColor(ctx, R.color.accent_on_primary))
            setBackgroundColor(ContextCompat.getColor(ctx, R.color.accent_primary))
            layoutParams = LinearLayout.LayoutParams(0, UiHelpers.dp(ctx, 48), 1f)
        }
        navRow.addView(btnBack)
        navRow.addView(btnNext)

        root.addView(headerRow)
        root.addView(progBar)
        root.addView(stepBody)
        root.addView(navRow)

        var commitCurrentStep: () -> Boolean = { true }
        var syncDraftInputs: () -> Unit = {}

        fun saveAsDraftAndDismiss() {
            syncDraftInputs()
            val draftData = initial.copy(
                entryFormat = BillingTemplate.LEVEL_BASED,
                subject = subject,
                topic = topic.ifBlank { "Untitled Draft" },
                levels = levels.toList(),
                studentPortalInstalled = studentPortal,
                pdfChargeEnabled = pdfChargeEnabled,
                isDraft = true
            )
            val resolvedServiceId = service?.id ?: existingItem?.sourceServiceId
            val draftItem = (existingItem ?: BillItemEntity(billId = billId, sourceServiceId = resolvedServiceId, section = ItemSection.SERVICE, itemName = draftData.topic)).copy(
                sourceServiceId = resolvedServiceId,
                section = ItemSection.SERVICE,
                itemName = draftData.topic,
                description = draftData.subject,
                billingType = BillingType.FIXED_AMOUNT,
                unitLabel = "topic",
                quantity = 1.0,
                ratePaise = 0L,
                amountPaise = 0L,
                completionDateMillis = compDateMillis,
                templateType = BillingTemplate.LEVEL_BASED,
                structuredDataJson = gson.toJson(draftData)
            )
            sheet.dismiss()
            onSave(draftItem)
        }

        fun handleExitRequest() {
            syncDraftInputs()
            val hasAnyEnteredData = hasChanges ||
                topic.isNotBlank() ||
                levels.any { it.questions > 0 || it.sets > 0 || it.pdfPages > 0 || it.teacherPortalInstalled }
            if (!hasAnyEnteredData) {
                sheet.dismiss()
                return
            }
            com.google.android.material.dialog.MaterialAlertDialogBuilder(ctx)
                .setTitle("Incomplete work entry")
                .setMessage("Save as draft to resume later (excluded from totals and invoices), or discard changes?")
                .setPositiveButton("Save Draft") { _, _ -> saveAsDraftAndDismiss() }
                .setNeutralButton("Continue", null)
                .setNegativeButton("Discard") { _, _ -> sheet.dismiss() }
                .show()
        }

        tvCloseAction.setOnClickListener { handleExitRequest() }
        sheet.setOnKeyListener { _, keyCode, event ->
            if (keyCode == android.view.KeyEvent.KEYCODE_BACK && event.action == android.view.KeyEvent.ACTION_UP) {
                handleExitRequest()
                true
            } else {
                false
            }
        }

        fun renderStep() {
            stepBody.removeAllViews()
            progBar.progress = step
            btnBack.visibility = if (step > 1) View.VISIBLE else View.GONE
            btnNext.text = if (step == 6) "Confirm & Save" else "Next"

            when (step) {
                1 -> {
                    val cfg = ServiceWorkConfig.parse(service?.defaultEntryFormat)
                    tvStepHeader.text = if (cfg.subjectMode == SubjectInputMode.HIDDEN) {
                        "Step 1 of 6 • Topic"
                    } else {
                        "Step 1 of 6 • Topic & Subject"
                    }
                    val (getSub, getTop) = addConfiguredSubjectAndTopicInputs(
                        ctx, scope, repo, stepBody, service, subject, topic
                    ) { hasChanges = true }
                    val extra = UiHelpers.addExpandableSection(ctx, stepBody, "Additional details", compDateMillis != null)
                    val dateF = UiHelpers.addDatePickerField(ctx, extra, "Completion Date (optional)", compDateMillis, allowFuture = false, optional = true)
                    syncDraftInputs = {
                        subject = getSub()
                        topic = getTop()
                        compDateMillis = dateF.dateMillis
                    }
                    commitCurrentStep = {
                        syncDraftInputs()
                        if (topic.isBlank()) {
                            Toast.makeText(ctx, "Please enter or select a Topic", Toast.LENGTH_SHORT).show()
                            false
                        } else {
                            hasChanges = true
                            true
                        }
                    }
                }
                2, 3, 4 -> {
                    val idx = step - 2
                    val cur = levels[idx]
                    tvStepHeader.text = "Step $step of 6 • ${cur.levelName} Level"

                    // Compact 2-column quantity grid (Row 1: Questions | Sets; Row 2: PDF Pages | PDF Docs)
                    fun addTwoColRow(l1: String, v1: Int, l2: String, v2: Int): Pair<EditText, EditText> {
                        val row = LinearLayout(ctx).apply {
                            orientation = LinearLayout.HORIZONTAL
                            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                        }
                        val col1 = LinearLayout(ctx).apply {
                            orientation = LinearLayout.VERTICAL
                            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(ctx, 8) }
                        }
                        val col2 = LinearLayout(ctx).apply {
                            orientation = LinearLayout.VERTICAL
                            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                        }
                        val e1 = UiHelpers.addLabeledInput(ctx, col1, l1, if (v1 > 0) v1.toString() else "", InputType.TYPE_CLASS_NUMBER, "0")
                        val e2 = UiHelpers.addLabeledInput(ctx, col2, l2, if (v2 > 0) v2.toString() else "", InputType.TYPE_CLASS_NUMBER, "0")
                        row.addView(col1); row.addView(col2)
                        stepBody.addView(row)
                        return e1 to e2
                    }

                    val (etQ, etSets) = addTwoColRow("Questions", cur.questions, "Sets", cur.sets)
                    val (etPages, etDocs) = addTwoColRow("PDF Pages", cur.pdfPages, "PDF Docs (opt.)", cur.pdfDocs)
                    val changeTw = object : TextWatcher {
                        override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
                        override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
                        override fun afterTextChanged(s: Editable?) { hasChanges = true }
                    }
                    etQ.addTextChangedListener(changeTw); etSets.addTextChangedListener(changeTw)
                    etPages.addTextChangedListener(changeTw); etDocs.addTextChangedListener(changeTw)

                    stepBody.addView(TextView(ctx).apply {
                        text = "Skip ${cur.levelName} level"
                        textSize = 13f
                        setTextColor(ContextCompat.getColor(ctx, R.color.accent_link))
                        setPadding(0, dp(ctx, 12), 0, dp(ctx, 4))
                        setOnClickListener {
                            levels[idx] = cur.copy(questions = 0, sets = 0, pdfPages = 0, pdfDocs = 0, teacherPortalInstalled = false)
                            step++
                            renderStep()
                        }
                    })

                    syncDraftInputs = {
                        levels[idx] = cur.copy(
                            questions = etQ.text.toString().toIntOrNull()?.coerceAtLeast(0) ?: 0,
                            sets = etSets.text.toString().toIntOrNull()?.coerceAtLeast(0) ?: 0,
                            pdfPages = etPages.text.toString().toIntOrNull()?.coerceAtLeast(0) ?: 0,
                            pdfDocs = etDocs.text.toString().toIntOrNull()?.coerceAtLeast(0) ?: 0
                        )
                    }
                    commitCurrentStep = {
                        syncDraftInputs()
                        true
                    }
                }
                5 -> {
                    tvStepHeader.text = "Step 5 of 6 • Additional Services"
                    val totalPages = levels.sumOf { maxOf(0, it.pdfPages) }

                    val tvSubLive = TextView(ctx).apply {
                        textSize = 14.5f
                        setTypeface(null, android.graphics.Typeface.BOLD)
                        setTextColor(ContextCompat.getColor(ctx, R.color.accent_link))
                        setPadding(0, dp(ctx, 12), 0, 0)
                    }

                    fun addSectionLabel(txt: String) {
                        stepBody.addView(TextView(ctx).apply {
                            text = txt
                            textSize = 12.5f
                            setTypeface(null, android.graphics.Typeface.BOLD)
                            setTextColor(ContextCompat.getColor(ctx, R.color.text_muted))
                            setPadding(0, dp(ctx, 10), 0, dp(ctx, 2))
                        })
                    }

                    lateinit var tpChecks: List<CheckBox>
                    lateinit var cbSP: CheckBox
                    lateinit var cbPdf: CheckBox

                    fun refreshAddSubtotal() {
                        val tpCount = tpChecks.count { it.isChecked }
                        val tpAmt = tpCount.toLong() * initial.teacherPortalRatePaise
                        val spAmt = if (cbSP.isChecked) initial.studentPortalRatePaise else 0L
                        val pdfAmt = if (cbPdf.isChecked) totalPages.toLong() * initial.pdfPageRatePaise else 0L
                        tvSubLive.text = "Additional charges: ${BillingEngine.formatCurrency(tpAmt + spAmt + pdfAmt, sym)}"
                    }

                    addSectionLabel("TEACHER PORTAL")
                    tpChecks = levels.map { lv ->
                        UiHelpers.addSelectableCheckboxRow(
                            ctx, stepBody, lv.levelName,
                            subtitle = if (lv.questions > 0) "${lv.questions} questions" else "",
                            trailingText = BillingEngine.formatCurrency(initial.teacherPortalRatePaise, sym),
                            initialChecked = lv.teacherPortalInstalled
                        ) { hasChanges = true; refreshAddSubtotal() }
                    }

                    addSectionLabel("STUDENT PORTAL")
                    cbSP = UiHelpers.addSelectableCheckboxRow(
                        ctx, stepBody, "Student Portal Installation",
                        subtitle = "Charged once per topic",
                        trailingText = BillingEngine.formatCurrency(initial.studentPortalRatePaise, sym),
                        initialChecked = studentPortal
                    ) { hasChanges = true; refreshAddSubtotal() }

                    addSectionLabel("PDF PREPARATION")
                    val pdfEst = totalPages.toLong() * initial.pdfPageRatePaise
                    cbPdf = UiHelpers.addSelectableCheckboxRow(
                        ctx, stepBody, "PDF Preparation",
                        subtitle = "$totalPages pages × ${BillingEngine.formatCurrency(initial.pdfPageRatePaise, sym)}",
                        trailingText = BillingEngine.formatCurrency(pdfEst, sym),
                        initialChecked = pdfChargeEnabled
                    ) { hasChanges = true; refreshAddSubtotal() }

                    stepBody.addView(tvSubLive)
                    refreshAddSubtotal()

                    syncDraftInputs = {
                        tpChecks.forEachIndexed { idx, cb ->
                            levels[idx] = levels[idx].copy(teacherPortalInstalled = cb.isChecked)
                        }
                        studentPortal = cbSP.isChecked
                        pdfChargeEnabled = cbPdf.isChecked
                    }
                    commitCurrentStep = {
                        syncDraftInputs()
                        true
                    }
                }
                6 -> {
                    tvStepHeader.text = "Step 6 of 6 • Final Topic Review"
                    val data = initial.copy(
                        entryFormat = BillingTemplate.LEVEL_BASED,
                        subject = subject,
                        topic = topic,
                        levels = levels.toList(),
                        studentPortalInstalled = studentPortal,
                        pdfChargeEnabled = pdfChargeEnabled,
                        isDraft = false
                    )
                    val (evaluated, sum) = StructuredBillingEngine.evaluateQuestionWork(data)

                    // Header
                    stepBody.addView(TextView(ctx).apply {
                        text = if (subject.isNotBlank()) "$topic • $subject" else topic
                        textSize = 16f
                        setTypeface(null, android.graphics.Typeface.BOLD)
                        setTextColor(ContextCompat.getColor(ctx, R.color.text_primary))
                    })
                    stepBody.addView(TextView(ctx).apply {
                        text = "${sum.totalQuestions} Questions  |  ${sum.totalSets} Sets  |  ${sum.totalPdfPages} Pages"
                        textSize = 12.5f
                        setTextColor(ContextCompat.getColor(ctx, R.color.text_secondary))
                        setPadding(0, dp(ctx, 2), 0, dp(ctx, 10))
                    })

                    // Section B: Compact Level Breakdown Table (Level | Sets | Questions | Pages)
                    fun addTableRow(c1: String, c2: String, c3: String, c4: String, header: Boolean = false) {
                        val r = LinearLayout(ctx).apply {
                            orientation = LinearLayout.HORIZONTAL
                            setPadding(0, dp(ctx, 5), 0, dp(ctx, 5))
                        }
                        val colorRes = if (header) R.color.text_muted else R.color.text_primary
                        val sz = if (header) 11.5f else 13f
                        fun cell(t: String, weight: Float, end: Boolean) = TextView(ctx).apply {
                            text = t; textSize = sz
                            gravity = if (end) Gravity.END else Gravity.START
                            if (header) setTypeface(null, android.graphics.Typeface.BOLD)
                            setTextColor(ContextCompat.getColor(ctx, colorRes))
                            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, weight)
                        }
                        r.addView(cell(c1, 1.4f, false))
                        r.addView(cell(c2, 0.8f, true))
                        r.addView(cell(c3, 1.1f, true))
                        r.addView(cell(c4, 0.9f, true))
                        stepBody.addView(r)
                    }
                    addTableRow("LEVEL", "SETS", "QNS", "PAGES", header = true)
                    evaluated.levels.filter { it.questions > 0 || it.sets > 0 || it.pdfPages > 0 || it.teacherPortalInstalled }.forEach { lv ->
                        addTableRow(lv.levelName, lv.sets.toString(), lv.questions.toString(), lv.pdfPages.toString())
                    }

                    stepBody.addView(View(ctx).apply {
                        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 1)).apply {
                            topMargin = dp(ctx, 8); bottomMargin = dp(ctx, 8)
                        }
                        setBackgroundColor(ContextCompat.getColor(ctx, R.color.divider_subtle))
                    })

                    // Section C: Charge Breakdown (hide zero-value rows)
                    fun addChargeRow(left: String, right: String, bold: Boolean = false) {
                        val r = LinearLayout(ctx).apply {
                            orientation = LinearLayout.HORIZONTAL
                            setPadding(0, dp(ctx, 4), 0, dp(ctx, 4))
                        }
                        r.addView(TextView(ctx).apply {
                            text = left
                            textSize = if (bold) 15.5f else 13f
                            setTypeface(null, if (bold) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
                            setTextColor(ContextCompat.getColor(ctx, if (bold) R.color.text_primary else R.color.text_secondary))
                            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                        })
                        r.addView(TextView(ctx).apply {
                            text = right
                            textSize = if (bold) 16.5f else 13.5f
                            setTypeface(null, android.graphics.Typeface.BOLD)
                            setTextColor(ContextCompat.getColor(ctx, if (bold) R.color.accent_link else R.color.text_primary))
                        })
                        stepBody.addView(r)
                    }

                    if (sum.questionTypingAmountPaise > 0L) {
                        addChargeRow("Question Typing (${sum.totalQuestions} × ${BillingEngine.formatCurrency(evaluated.questionRatePaise, sym)})", BillingEngine.formatCurrency(sum.questionTypingAmountPaise, sym))
                    }
                    if (sum.teacherPortalAmountPaise > 0L) {
                        addChargeRow("Teacher Portal (${sum.teacherPortalInstalledCount} × ${BillingEngine.formatCurrency(evaluated.teacherPortalRatePaise, sym)})", BillingEngine.formatCurrency(sum.teacherPortalAmountPaise, sym))
                    }
                    if (sum.studentPortalAmountPaise > 0L) {
                        addChargeRow("Student Portal (1 × ${BillingEngine.formatCurrency(evaluated.studentPortalRatePaise, sym)})", BillingEngine.formatCurrency(sum.studentPortalAmountPaise, sym))
                    }
                    if (sum.pdfPrepAmountPaise > 0L) {
                        addChargeRow("PDF Preparation (${sum.totalPdfPages} × ${BillingEngine.formatCurrency(evaluated.pdfPageRatePaise, sym)})", BillingEngine.formatCurrency(sum.pdfPrepAmountPaise, sym))
                    }
                    stepBody.addView(View(ctx).apply {
                        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 1)).apply {
                            topMargin = dp(ctx, 6); bottomMargin = dp(ctx, 6)
                        }
                        setBackgroundColor(ContextCompat.getColor(ctx, R.color.divider_subtle))
                    })
                    addChargeRow("Topic Total", BillingEngine.formatCurrency(sum.totalAmountPaise, sym), bold = true)

                    syncDraftInputs = {}
                    commitCurrentStep = {
                        val resolvedServiceId = service?.id ?: existingItem?.sourceServiceId
                        if (resolvedServiceId != null && resolvedServiceId > 0L && topic.isNotBlank()) {
                            scope.launch { repo.addServiceScopedOption(DropdownGroup.TOPIC, resolvedServiceId, topic) }
                        }
                        val item = (existingItem ?: BillItemEntity(billId = billId, sourceServiceId = resolvedServiceId, section = ItemSection.SERVICE, itemName = topic)).copy(
                            sourceServiceId = resolvedServiceId,
                            section = ItemSection.SERVICE,
                            itemName = topic,
                            description = subject,
                            billingType = BillingType.FIXED_AMOUNT,
                            unitLabel = "topic",
                            quantity = 1.0,
                            ratePaise = sum.totalAmountPaise,
                            amountPaise = sum.totalAmountPaise,
                            completionDateMillis = compDateMillis,
                            templateType = BillingTemplate.LEVEL_BASED,
                            structuredDataJson = gson.toJson(evaluated.copy(isDraft = false))
                        )
                        sheet.dismiss()
                        onSave(item)
                        true
                    }
                }
            }
        }

        btnBack.setOnClickListener {
            if (step > 1) {
                commitCurrentStep()
                step--
                renderStep()
            }
        }
        btnNext.setOnClickListener {
            if (!commitCurrentStep()) return@setOnClickListener
            if (step < 6) {
                step++
                renderStep()
            }
        }

        renderStep()
        sheet.show()
    }

    /**
     * Independent Teacher Portal or Student Portal Installation (without rebilling Question Typing).
     * Displays previous installation records for the chosen topic to prevent accidental duplicates.
     */
    fun showPortalInstallationSheet(
        ctx: Context,
        scope: CoroutineScope,
        repo: WorkLedgerRepository,
        billId: Long,
        clientId: Long,
        isTeacherPortal: Boolean,
        defaultRatePaise: Long,
        sym: String,
        onSave: (BillItemEntity) -> Unit
    ) {
        val title = if (isTeacherPortal) "Teacher Portal Installation" else "Student Portal Installation"
        val (sheet, content, _) = UiHelpers.createExpandedBottomSheet(ctx, title)

        val tvHistory = TextView(ctx).apply {
            textSize = 12f
            setTextColor(ContextCompat.getColor(ctx, R.color.accent_warning))
            setPadding(0, UiHelpers.dp(ctx, 6), 0, 0)
            visibility = View.GONE
        }
        val ddTopic = UiHelpers.addSmartDropdown(ctx, scope, repo, content, "Topic *", DropdownGroup.TOPIC) { selectedTopic ->
            scope.launch {
                val prior = repo.getInstallationsForTopic(clientId, selectedTopic)
                    .filter { it.portalType == if (isTeacherPortal) PortalType.TEACHER else PortalType.STUDENT }
                withContext(Dispatchers.Main) {
                    if (prior.isNotEmpty()) {
                        tvHistory.visibility = View.VISIBLE
                        tvHistory.text = "Previously installed: ${prior.joinToString(", ") { it.levelName.ifBlank { "Topic" } }}"
                    } else {
                        tvHistory.visibility = View.GONE
                    }
                }
            }
        }
        content.addView(tvHistory)

        val levelChecks = mutableListOf<Pair<String, CheckBox>>()
        if (isTeacherPortal) {
            content.addView(TextView(ctx).apply {
                text = "Select Installed Levels (${BillingEngine.formatCurrency(defaultRatePaise, sym)}/level)"
                textSize = 12.5f
                setTextColor(ContextCompat.getColor(ctx, R.color.text_secondary))
                setPadding(0, UiHelpers.dp(ctx, 10), 0, dp(ctx, 4))
            })
            listOf("Primary", "Middle", "High").forEach { lv ->
                val cb = UiHelpers.addSelectableCheckboxRow(
                    ctx, content, lv,
                    trailingText = BillingEngine.formatCurrency(defaultRatePaise, sym),
                    initialChecked = false
                )
                levelChecks.add(lv to cb)
            }
        }

        val etRate = UiHelpers.addLabeledInput(ctx, content, "Rate ($sym)", BillingEngine.paiseToRupeesString(defaultRatePaise), InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
        val instDate = UiHelpers.addDatePickerField(ctx, content, "Installation Date (optional)", System.currentTimeMillis(), allowFuture = false, optional = true)

        UiHelpers.addPrimarySheetButton(ctx, content, "Add Installation Charge") {
            val topic = ddTopic.selectedValue.trim()
            if (topic.isEmpty()) { Toast.makeText(ctx, "Select a Topic", Toast.LENGTH_SHORT).show(); return@addPrimarySheetButton }
            val rate = BillingEngine.rupeesToPaise(etRate.text.toString())
            val data = if (isTeacherPortal) {
                val checkedLevels = levelChecks.filter { it.second.isChecked }.map {
                    LevelWorkRow(it.first, teacherPortalInstalled = true, teacherPortalDateMillis = instDate.dateMillis)
                }
                if (checkedLevels.isEmpty()) { Toast.makeText(ctx, "Select at least one installed level", Toast.LENGTH_SHORT).show(); return@addPrimarySheetButton }
                QuestionWorkStructuredData(
                    entryFormat = BillingTemplate.LEVEL_BASED,
                    topic = topic,
                    questionRatePaise = 0L,
                    teacherPortalRatePaise = rate,
                    levels = checkedLevels,
                    pdfChargeEnabled = false
                )
            } else {
                QuestionWorkStructuredData(
                    entryFormat = BillingTemplate.TOPIC_BASED,
                    topic = topic,
                    questionRatePaise = 0L,
                    studentPortalRatePaise = rate,
                    studentPortalInstalled = true,
                    studentPortalDateMillis = instDate.dateMillis,
                    pdfChargeEnabled = false
                )
            }
            val (evaluated, sum) = StructuredBillingEngine.evaluateQuestionWork(data)
            val item = BillItemEntity(
                billId = billId,
                section = ItemSection.SERVICE,
                itemName = "$title — $topic",
                billingType = BillingType.FIXED_AMOUNT,
                unitLabel = if (isTeacherPortal) "level" else "topic",
                quantity = 1.0,
                ratePaise = sum.totalAmountPaise,
                amountPaise = sum.totalAmountPaise,
                completionDateMillis = instDate.dateMillis,
                templateType = evaluated.entryFormat,
                structuredDataJson = gson.toJson(evaluated)
            )
            sheet.dismiss()
            onSave(item)
        }
        sheet.show()
    }

    /**
     * BioPoint Multi-Component Question Paper Form (Institute + Class + Pages + Images + Save & Add Another).
     */
    fun showBioPointPaperSheet(
        ctx: Context,
        scope: CoroutineScope,
        repo: WorkLedgerRepository,
        billId: Long,
        service: ClientServiceEntity?,
        existingItem: BillItemEntity?,
        sym: String,
        onSave: (BillItemEntity, addAnother: Boolean) -> Unit
    ) {
        val existing = existingItem?.structuredDataJson?.takeIf { it.isNotBlank() }?.let {
            runCatching { gson.fromJson(it, BioPointPaperStructuredData::class.java) }.getOrNull()
        }
        val linked = parseLinkedComponents(service?.linkedComponentsJson.orEmpty())
        val pageRate = existing?.pageRatePaise ?: service?.defaultRatePaise?.takeIf { it > 0L } ?: 2000L
        val imgRate = existing?.imageRatePaise ?: linked.find { it.key == "ADDITIONAL_IMAGES" }?.defaultRatePaise ?: 500L

        val (sheet, content, _) = UiHelpers.createExpandedBottomSheet(ctx, if (existingItem != null) "Edit Question Paper" else "Add Question Paper")

        val ddInstitute = UiHelpers.addSmartDropdown(ctx, scope, repo, content, "Institute *", DropdownGroup.INSTITUTE, existing?.institute.orEmpty())
        val ddClass = UiHelpers.addSmartDropdown(ctx, scope, repo, content, "Class *", DropdownGroup.CLASS_NAME, existing?.className.orEmpty())
        val etPages = UiHelpers.addLabeledInput(ctx, content, "Number of Pages (${BillingEngine.formatCurrency(pageRate, sym)}/pg) *", if ((existing?.pages ?: 0) > 0) existing!!.pages.toString() else "", InputType.TYPE_CLASS_NUMBER, "0")
        val etImages = UiHelpers.addLabeledInput(ctx, content, "Additional Images (${BillingEngine.formatCurrency(imgRate, sym)}/img)", (existing?.images ?: 0).toString(), InputType.TYPE_CLASS_NUMBER, "0")

        val tvLive = TextView(ctx).apply {
            textSize = 17f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setTextColor(ContextCompat.getColor(ctx, R.color.accent_link))
            setPadding(0, UiHelpers.dp(ctx, 12), 0, 0)
        }
        content.addView(tvLive)

        fun evalCurrent(): Pair<BioPointPaperStructuredData, com.codemastersk.workledger.domain.BioPointPaperResult> {
            val d = BioPointPaperStructuredData(
                institute = ddInstitute.selectedValue,
                className = ddClass.selectedValue,
                pages = etPages.text.toString().toIntOrNull()?.coerceAtLeast(0) ?: 0,
                pageRatePaise = pageRate,
                images = etImages.text.toString().toIntOrNull()?.coerceAtLeast(0) ?: 0,
                imageRatePaise = imgRate
            )
            return StructuredBillingEngine.evaluateBioPointPaper(d)
        }

        fun updateLive() {
            val (d, res) = evalCurrent()
            val detail = if (d.images > 0) "${d.pages} pg + ${d.images} img = " else "${d.pages} pg = "
            tvLive.text = "$detail${BillingEngine.formatCurrency(res.totalAmountPaise, sym)}"
        }
        val tw = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) = updateLive()
        }
        etPages.addTextChangedListener(tw)
        etImages.addTextChangedListener(tw)
        updateLive()

        val hasExtra = existing != null && (existing.subject.isNotBlank() || existing.paperTitle.isNotBlank() || existingItem?.completionDateMillis != null)
        val extra = UiHelpers.addExpandableSection(ctx, content, "Additional details", hasExtra)
        val ddSubj = UiHelpers.addSmartDropdown(ctx, scope, repo, extra, "Subject", DropdownGroup.SUBJECT, existing?.subject.orEmpty())
        val etTitle = UiHelpers.addLabeledInput(ctx, extra, "Paper Title", existing?.paperTitle.orEmpty())
        val compDate = UiHelpers.addDatePickerField(ctx, extra, "Work Completion Date", existingItem?.completionDateMillis, allowFuture = false, optional = true)

        fun buildAndSave(addAnother: Boolean) {
            val inst = ddInstitute.selectedValue.trim()
            val cls = ddClass.selectedValue.trim()
            if (inst.isEmpty()) { Toast.makeText(ctx, "Select an Institute", Toast.LENGTH_SHORT).show(); return }
            val (d, res) = evalCurrent()
            if (d.pages <= 0) { etPages.error = "Enter pages"; return }
            val fullData = d.copy(subject = ddSubj.selectedValue, paperTitle = etTitle.text.toString().trim())
            val serviceTitle = service?.name?.takeIf { it.isNotBlank() }
                ?: existingItem?.itemName?.takeIf {
                    it.isNotBlank() && !it.contains("Mixed", ignoreCase = true) && !it.equals("$inst · $cls", ignoreCase = true)
                }
                ?: "Question Paper Typing"
            val item = (existingItem ?: BillItemEntity(billId = billId, section = ItemSection.SERVICE, itemName = serviceTitle)).copy(
                section = ItemSection.SERVICE,
                itemName = serviceTitle,
                description = fullData.paperTitle.ifBlank { fullData.subject },
                billingType = BillingType.FIXED_AMOUNT,
                unitLabel = "paper",
                quantity = 1.0,
                ratePaise = res.totalAmountPaise,
                amountPaise = res.totalAmountPaise,
                completionDateMillis = compDate.dateMillis,
                templateType = BillingTemplate.MULTI_COMPONENT,
                structuredDataJson = gson.toJson(fullData)
            )
            sheet.dismiss()
            onSave(item, addAnother)
        }

        UiHelpers.addPrimarySheetButton(ctx, content, if (existingItem != null) "Update Paper" else "Save Paper") {
            buildAndSave(false)
        }
        if (existingItem == null) {
            content.addView(MaterialButton(ctx, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
                text = "Save & Add Another Paper"
                isAllCaps = false
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, UiHelpers.dp(ctx, 48)).apply {
                    topMargin = UiHelpers.dp(ctx, 8)
                }
                setOnClickListener { buildAndSave(true) }
            })
        }
        sheet.show()
    }

    /**
     * RNDC / Generic Monthly Package Deliverable Progress Sheet:
     * Compact -/+ controls per deliverable, thin progress bar, independent monthly storage.
     */
    fun showMonthlyPackageProgressSheet(
        ctx: Context,
        scope: CoroutineScope,
        repo: WorkLedgerRepository,
        billId: Long,
        pkg: MonthlyPackageEntity,
        year: Int,
        month: Int,
        existingItem: BillItemEntity?,
        sym: String,
        onSave: (BillItemEntity) -> Unit
    ) {
        scope.launch {
            val progressEntity = repo.getOrCreatePackageProgress(pkg, year, month, billId)
            val listType = object : TypeToken<MutableList<PackageDeliverableProgress>>() {}.type
            val list: MutableList<PackageDeliverableProgress> = runCatching {
                gson.fromJson<MutableList<PackageDeliverableProgress>>(progressEntity.deliverablesProgressJson, listType)
            }.getOrDefault(mutableListOf())

            withContext(Dispatchers.Main) {
                val (sheet, content, _) = UiHelpers.createExpandedBottomSheet(ctx, pkg.name)

                val tvOverall = TextView(ctx).apply {
                    textSize = 13.5f
                    setTypeface(null, android.graphics.Typeface.BOLD)
                    setTextColor(ContextCompat.getColor(ctx, R.color.accent_link))
                    setPadding(0, 0, 0, UiHelpers.dp(ctx, 8))
                }
                content.addView(tvOverall)

                val rowsBox = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
                content.addView(rowsBox)

                fun renderDeliverables() {
                    val sum = StructuredBillingEngine.evaluatePackageProgress(list)
                    tvOverall.text = "Completion: ${sum.totalCompleted}/${sum.totalTarget} deliverables (${sum.completionPercent}%)"
                    rowsBox.removeAllViews()
                    list.forEachIndexed { idx, d ->
                        val itemCol = LinearLayout(ctx).apply {
                            orientation = LinearLayout.VERTICAL
                            setPadding(0, UiHelpers.dp(ctx, 8), 0, UiHelpers.dp(ctx, 8))
                        }
                        val top = LinearLayout(ctx).apply {
                            orientation = LinearLayout.HORIZONTAL
                            gravity = Gravity.CENTER_VERTICAL
                        }
                        top.addView(TextView(ctx).apply {
                            text = d.name
                            textSize = 14.5f
                            setTextColor(ContextCompat.getColor(ctx, R.color.text_primary))
                            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                        })
                        val btnMinus = TextView(ctx).apply {
                            text = "−"
                            textSize = 18f
                            gravity = Gravity.CENTER
                            background = ContextCompat.getDrawable(ctx, R.drawable.bg_box_outline)
                            setTextColor(ContextCompat.getColor(ctx, R.color.text_primary))
                            layoutParams = LinearLayout.LayoutParams(UiHelpers.dp(ctx, 36), UiHelpers.dp(ctx, 36))
                            setOnClickListener {
                                if (d.completedQty > 0) {
                                    list[idx] = d.copy(completedQty = d.completedQty - 1)
                                    renderDeliverables()
                                }
                            }
                        }
                        val tvCount = TextView(ctx).apply {
                            text = "${d.completedQty} / ${d.targetQty}"
                            textSize = 14f
                            gravity = Gravity.CENTER
                            setTypeface(null, android.graphics.Typeface.BOLD)
                            setTextColor(ContextCompat.getColor(ctx, R.color.text_primary))
                            layoutParams = LinearLayout.LayoutParams(UiHelpers.dp(ctx, 64), ViewGroup.LayoutParams.WRAP_CONTENT)
                        }
                        val btnPlus = TextView(ctx).apply {
                            text = "+"
                            textSize = 18f
                            gravity = Gravity.CENTER
                            background = ContextCompat.getDrawable(ctx, R.drawable.bg_box_outline)
                            setTextColor(ContextCompat.getColor(ctx, R.color.text_primary))
                            layoutParams = LinearLayout.LayoutParams(UiHelpers.dp(ctx, 36), UiHelpers.dp(ctx, 36))
                            setOnClickListener {
                                list[idx] = d.copy(completedQty = d.completedQty + 1)
                                renderDeliverables()
                            }
                        }
                        top.addView(btnMinus); top.addView(tvCount); top.addView(btnPlus)
                        itemCol.addView(top)

                        val pct = if (d.targetQty > 0) ((d.completedQty * 100) / d.targetQty).coerceIn(0, 100) else 0
                        itemCol.addView(LinearProgressIndicator(ctx).apply {
                            max = 100
                            progress = pct
                            trackThickness = UiHelpers.dp(ctx, 4)
                            trackCornerRadius = UiHelpers.dp(ctx, 2)
                            setIndicatorColor(ContextCompat.getColor(ctx, R.color.accent_primary))
                            trackColor = ContextCompat.getColor(ctx, R.color.progress_track)
                            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                                topMargin = UiHelpers.dp(ctx, 6)
                            }
                        })
                        rowsBox.addView(itemCol)
                    }
                }
                renderDeliverables()

                val initialPrice = existingItem?.ratePaise?.takeIf { it > 0L } ?: pkg.monthlyPricePaise
                val etPrice = UiHelpers.addLabeledInput(
                    ctx, content, "Agreed Monthly Package Amount ($sym) *",
                    initial = if (initialPrice > 0L) BillingEngine.paiseToRupeesString(initialPrice) else "",
                    inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL,
                    hint = "Enter agreed monthly price"
                )

                UiHelpers.addPrimarySheetButton(ctx, content, "Save Package to Bill") {
                    val price = BillingEngine.rupeesToPaise(etPrice.text.toString())
                    val snap = MonthlyPackageStructuredData(pkg.id, pkg.name, list.toList())
                    val sum = StructuredBillingEngine.evaluatePackageProgress(list)
                    scope.launch {
                        repo.savePackageProgress(progressEntity.copy(deliverablesProgressJson = gson.toJson(list)))
                        withContext(Dispatchers.Main) {
                            val item = (existingItem ?: BillItemEntity(billId = billId, section = ItemSection.SERVICE, itemName = pkg.name)).copy(
                                section = ItemSection.SERVICE,
                                itemName = pkg.name,
                                description = "${sum.totalCompleted}/${sum.totalTarget} deliverables (${sum.completionPercent}%)",
                                billingType = BillingType.MONTHLY_PACKAGE,
                                unitLabel = "month",
                                quantity = 1.0,
                                ratePaise = price,
                                amountPaise = price,
                                templateType = BillingTemplate.MONTHLY_PACKAGE,
                                structuredDataJson = gson.toJson(snap)
                            )
                            sheet.dismiss()
                            onSave(item)
                        }
                    }
                }
                sheet.show()
            }
        }
    }

    private fun dp(ctx: Context, v: Int): Int = UiHelpers.dp(ctx, v)
}
