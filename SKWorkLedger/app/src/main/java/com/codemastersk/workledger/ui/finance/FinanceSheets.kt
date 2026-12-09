package com.codemastersk.workledger.ui.finance

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.annotation.DrawableRes
import androidx.core.content.ContextCompat
import com.codemastersk.workledger.R
import com.codemastersk.workledger.data.ClientExpenseLinkCandidate
import com.codemastersk.workledger.data.FinanceReportData
import com.codemastersk.workledger.data.FinanceRepository
import com.codemastersk.workledger.data.entity.*
import com.codemastersk.workledger.domain.BillingEngine
import com.codemastersk.workledger.domain.FinanceEngine
import com.codemastersk.workledger.domain.SavingsPlanProgress
import com.codemastersk.workledger.pdf.FinanceReportGenerator
import com.codemastersk.workledger.ui.ContextMenuAction
import com.codemastersk.workledger.ui.UiHelpers
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Calendar

object FinanceIconMapper {
    @DrawableRes
    fun iconForKey(iconKey: String): Int = when (iconKey) {
        "food" -> R.drawable.ic_food
        "fuel" -> R.drawable.ic_fuel
        "travel" -> R.drawable.ic_travel
        "shopping" -> R.drawable.ic_shopping
        "recharge" -> R.drawable.ic_phone
        "health" -> R.drawable.ic_health
        "education" -> R.drawable.ic_grad
        "entertainment" -> R.drawable.ic_video
        "family" -> R.drawable.ic_home
        "domain", "internet" -> R.drawable.ic_globe
        "hosting", "software" -> R.drawable.ic_code
        "ai" -> R.drawable.ic_sparkles
        "equipment" -> R.drawable.ic_keyboard
        "printing" -> R.drawable.ic_print
        "marketing" -> R.drawable.ic_palette
        "salary", "freelance", "interest" -> R.drawable.ic_payment_in
        else -> R.drawable.ic_more_vert
    }

    @DrawableRes
    fun iconForSavingsType(type: String): Int = when (type) {
        SavingsType.RD -> R.drawable.ic_calendar
        SavingsType.FD -> R.drawable.ic_savings
        SavingsType.EMERGENCY_FUND -> R.drawable.ic_health
        SavingsType.OTHER_INVESTMENT -> R.drawable.ic_chart
        else -> R.drawable.ic_finance
    }
}

object FinanceSheets {

    private fun dp(ctx: Context, v: Int): Int = UiHelpers.dp(ctx, v)

    /**
     * Compact instant-select Material Month & Year Picker (no Apply button):
     * - Year stepper uses standard 22dp left/right chevrons with 48dp touch targets.
     * - Changing the year updates only the picker grid; tapping a month immediately updates & closes.
     */
    fun showInstantMonthYearPickerSheet(
        ctx: Context,
        initialMonth: Int,
        initialYear: Int,
        title: String = "Select Month",
        onSelected: (month: Int, year: Int) -> Unit
    ) {
        var pickedYear = initialYear
        val (sheet, content, _) = UiHelpers.createExpandedBottomSheet(ctx, title)

        // Year stepper row
        val yearRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(ctx, 48)
            background = ContextCompat.getDrawable(ctx, R.drawable.bg_box_outline)
            setPadding(dp(ctx, 4), 0, dp(ctx, 4), 0)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(ctx, 4)
                bottomMargin = dp(ctx, 14)
            }
        }
        val tvYear = TextView(ctx).apply {
            text = pickedYear.toString()
            textSize = 16f
            gravity = Gravity.CENTER
            fontFeatureSettings = "tnum"
            setTypeface(null, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(ctx, R.color.text_primary))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val monthButtons = mutableListOf<TextView>()
        fun styleMonthButtons() {
            monthButtons.forEachIndexed { idx, btn ->
                val isSel = (idx + 1) == initialMonth && pickedYear == initialYear
                btn.background = GradientDrawable().apply {
                    cornerRadius = dp(ctx, 10).toFloat()
                    if (isSel) {
                        setColor(ContextCompat.getColor(ctx, R.color.accent_primary))
                    } else {
                        setColor(ContextCompat.getColor(ctx, R.color.bg_surface_secondary))
                        setStroke(dp(ctx, 1), ContextCompat.getColor(ctx, R.color.border_default))
                    }
                }
                btn.setTextColor(
                    ContextCompat.getColor(ctx, if (isSel) R.color.accent_on_primary else R.color.text_primary)
                )
                btn.setTypeface(null, if (isSel) Typeface.BOLD else Typeface.NORMAL)
            }
        }
        val btnPrevY = ImageButton(ctx).apply {
            setImageResource(R.drawable.ic_chevron_right)
            rotation = 180f
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            background = null
            imageTintList = ContextCompat.getColorStateList(ctx, R.color.text_secondary)
            contentDescription = "Previous year"
            setPadding(dp(ctx, 13), dp(ctx, 13), dp(ctx, 13), dp(ctx, 13))
            layoutParams = LinearLayout.LayoutParams(dp(ctx, 48), dp(ctx, 48))
            setOnClickListener {
                pickedYear--
                tvYear.text = pickedYear.toString()
                styleMonthButtons()
            }
        }
        val btnNextY = ImageButton(ctx).apply {
            setImageResource(R.drawable.ic_chevron_right)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            background = null
            imageTintList = ContextCompat.getColorStateList(ctx, R.color.text_secondary)
            contentDescription = "Next year"
            setPadding(dp(ctx, 13), dp(ctx, 13), dp(ctx, 13), dp(ctx, 13))
            layoutParams = LinearLayout.LayoutParams(dp(ctx, 48), dp(ctx, 48))
            setOnClickListener {
                pickedYear++
                tvYear.text = pickedYear.toString()
                styleMonthButtons()
            }
        }
        yearRow.addView(btnPrevY)
        yearRow.addView(tvYear)
        yearRow.addView(btnNextY)
        content.addView(yearRow)

        // Evenly spaced 3-column x 4-row month grid (tap immediately selects & closes)
        for (r in 0 until 4) {
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = if (r < 3) dp(ctx, 8) else dp(ctx, 4)
                }
            }
            for (c in 0 until 3) {
                val monthNum = r * 3 + c + 1
                val cell = TextView(ctx).apply {
                    text = BillingEngine.monthShort(monthNum)
                    textSize = 14f
                    gravity = Gravity.CENTER
                    minHeight = dp(ctx, 48)
                    layoutParams = LinearLayout.LayoutParams(0, dp(ctx, 48), 1f).apply {
                        if (c > 0) marginStart = dp(ctx, 8)
                    }
                    setOnClickListener {
                        sheet.dismiss()
                        onSelected(monthNum, pickedYear)
                    }
                }
                monthButtons.add(cell)
                row.addView(cell)
            }
            content.addView(row)
        }
        styleMonthButtons()
        sheet.show()
    }

    /**
     * Standardised compact header dropdown chip (e.g. "Dec 2026" or "2026")
     * with crisp 20dp Material downward chevron (ic_chevron_down) — zero tiny triangle chars.
     */
    fun createCompactDropdownChip(
        ctx: Context,
        initialText: String,
        onClick: () -> Unit
    ): Pair<LinearLayout, TextView> {
        val box = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(ctx, 40)
            background = ContextCompat.getDrawable(ctx, R.drawable.bg_box_outline)
            setPadding(dp(ctx, 12), dp(ctx, 6), dp(ctx, 8), dp(ctx, 6))
            setOnClickListener { onClick() }
        }
        val tv = TextView(ctx).apply {
            text = initialText
            textSize = 13.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(ctx, R.color.text_primary))
        }
        val chevron = ImageView(ctx).apply {
            setImageResource(R.drawable.ic_chevron_down)
            imageTintList = ContextCompat.getColorStateList(ctx, R.color.text_secondary)
            layoutParams = LinearLayout.LayoutParams(dp(ctx, 20), dp(ctx, 20)).apply {
                marginStart = dp(ctx, 4)
            }
        }
        box.addView(tv)
        box.addView(chevron)
        return box to tv
    }

    /**
     * Standardised full-width Material dropdown field (48dp height, leading icon optional,
     * trailing 22dp ic_chevron_down) used across Expense Category, Savings Plan, Month, etc.
     */
    data class IconDropdownField(
        val iconView: ImageView,
        val textView: TextView,
        val container: LinearLayout
    ) {
        fun update(@DrawableRes iconRes: Int?, label: String) {
            textView.text = label
            if (iconRes != null) {
                iconView.setImageResource(iconRes)
                iconView.visibility = View.VISIBLE
            } else {
                iconView.visibility = View.GONE
            }
        }
    }

    fun addIconDropdownField(
        ctx: Context,
        parent: LinearLayout,
        label: String,
        initialText: String,
        @DrawableRes initialIconRes: Int? = null,
        onClick: () -> Unit
    ): IconDropdownField {
        parent.addView(TextView(ctx).apply {
            text = label
            textSize = 12.5f
            setTextColor(ContextCompat.getColor(ctx, R.color.text_secondary))
            setPadding(0, dp(ctx, 10), 0, dp(ctx, 4))
        })
        val box = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(ctx, 48)
            background = ContextCompat.getDrawable(ctx, R.drawable.bg_box_outline)
            setPadding(dp(ctx, 12), dp(ctx, 8), dp(ctx, 10), dp(ctx, 8))
            setOnClickListener { onClick() }
        }
        val icon = ImageView(ctx).apply {
            imageTintList = ContextCompat.getColorStateList(ctx, R.color.text_secondary)
            layoutParams = LinearLayout.LayoutParams(dp(ctx, 19), dp(ctx, 19)).apply { marginEnd = dp(ctx, 10) }
            if (initialIconRes != null) {
                setImageResource(initialIconRes)
                visibility = View.VISIBLE
            } else {
                visibility = View.GONE
            }
        }
        val tv = TextView(ctx).apply {
            text = initialText
            textSize = 14.5f
            setTextColor(ContextCompat.getColor(ctx, R.color.text_primary))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val chevron = ImageView(ctx).apply {
            setImageResource(R.drawable.ic_chevron_down)
            imageTintList = ContextCompat.getColorStateList(ctx, R.color.text_secondary)
            layoutParams = LinearLayout.LayoutParams(dp(ctx, 22), dp(ctx, 22)).apply { marginStart = dp(ctx, 6) }
        }
        box.addView(icon); box.addView(tv); box.addView(chevron)
        parent.addView(box)
        return IconDropdownField(icon, tv, box)
    }

    /**
     * Standard aligned Material CheckBox row (Section 16):
     * Full-row 48dp tappable, vertically aligned checkbox + label, supporting text aligned with label.
     */
    data class CheckboxRowHandle(
        val row: LinearLayout,
        val checkBox: CheckBox,
        val labelView: TextView,
        val subtitleView: TextView
    ) {
        fun setEnabledState(enabled: Boolean) {
            checkBox.isEnabled = enabled
            row.isClickable = enabled
            row.alpha = if (enabled) 1f else 0.48f
        }
    }

    fun addAlignedCheckboxRow(
        ctx: Context,
        parent: LinearLayout,
        label: String,
        subtitle: String = "",
        initialChecked: Boolean = false,
        onCheckedChange: (Boolean) -> Unit
    ): CheckboxRowHandle {
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.TOP
            minimumHeight = dp(ctx, 48)
            setPadding(0, dp(ctx, 8), 0, dp(ctx, 6))
        }
        val cb = CheckBox(ctx).apply {
            isChecked = initialChecked
            buttonTintList = android.content.res.ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                intArrayOf(
                    ContextCompat.getColor(ctx, R.color.accent_primary),
                    ContextCompat.getColor(ctx, R.color.text_muted)
                )
            )
            minWidth = 0; minHeight = 0
            layoutParams = LinearLayout.LayoutParams(dp(ctx, 32), dp(ctx, 32)).apply {
                marginEnd = dp(ctx, 8)
            }
        }
        val textCol = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                topMargin = dp(ctx, 5)
            }
        }
        val tvLabel = TextView(ctx).apply {
            text = label
            textSize = 14.5f
            setTextColor(ContextCompat.getColor(ctx, R.color.text_primary))
        }
        val tvSub = TextView(ctx).apply {
            text = subtitle
            textSize = 12f
            setTextColor(ContextCompat.getColor(ctx, R.color.text_muted))
            visibility = if (subtitle.isBlank()) View.GONE else View.VISIBLE
            setPadding(0, dp(ctx, 2), 0, 0)
        }
        textCol.addView(tvLabel)
        textCol.addView(tvSub)
        row.addView(cb)
        row.addView(textCol)
        parent.addView(row)

        cb.setOnCheckedChangeListener { _, checked -> onCheckedChange(checked) }
        row.setOnClickListener {
            if (cb.isEnabled) cb.isChecked = !cb.isChecked
        }
        return CheckboxRowHandle(row, cb, tvLabel, tvSub)
    }

    /**
     * Grouped Category Picker Sheet with Material Icons & Checkmarks (Sections 21 & 22):
     * Groups cleanly under "Personal" and "Business" headings (no "Business" suffix per row!),
     * highlights selected row with blue tint + checkmark, and includes "+ Add Category" at bottom.
     */
    fun showGroupedCategoryPickerSheet(
        ctx: Context,
        scope: CoroutineScope,
        repo: FinanceRepository,
        categories: List<FinanceCategoryEntity>,
        selectedCategoryId: Long?,
        onPicked: (FinanceCategoryEntity) -> Unit,
        onCategoryAdded: (FinanceCategoryEntity) -> Unit
    ) {
        val (sheet, content, _) = UiHelpers.createExpandedBottomSheet(ctx, "Select Category")
        val personal = categories.filter { it.type == FinanceCategoryType.PERSONAL_EXPENSE }
        val business = categories.filter { it.type == FinanceCategoryType.BUSINESS_EXPENSE }

        fun addGroup(heading: String, list: List<FinanceCategoryEntity>) {
            if (list.isEmpty()) return
            content.addView(TextView(ctx).apply {
                text = heading
                textSize = 12f
                setTypeface(null, Typeface.BOLD)
                setTextColor(ContextCompat.getColor(ctx, R.color.text_muted))
                setPadding(dp(ctx, 4), dp(ctx, 10), 0, dp(ctx, 4))
            })
            list.forEach { cat ->
                val isSelected = cat.id == selectedCategoryId
                val row = LinearLayout(ctx).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    minimumHeight = dp(ctx, 48)
                    setPadding(dp(ctx, 10), dp(ctx, 8), dp(ctx, 10), dp(ctx, 8))
                    if (isSelected) {
                        background = GradientDrawable().apply {
                            cornerRadius = dp(ctx, 8).toFloat()
                            setColor(0x222563EB)
                        }
                    }
                    setOnClickListener {
                        sheet.dismiss()
                        onPicked(cat)
                    }
                }
                row.addView(ImageView(ctx).apply {
                    setImageResource(FinanceIconMapper.iconForKey(cat.iconKey))
                    imageTintList = ContextCompat.getColorStateList(ctx, if (isSelected) R.color.accent_link else R.color.text_secondary)
                    layoutParams = LinearLayout.LayoutParams(dp(ctx, 20), dp(ctx, 20)).apply { marginEnd = dp(ctx, 12) }
                })
                row.addView(TextView(ctx).apply {
                    text = cat.name
                    textSize = 14.5f
                    setTypeface(null, if (isSelected) Typeface.BOLD else Typeface.NORMAL)
                    setTextColor(ContextCompat.getColor(ctx, if (isSelected) R.color.accent_link else R.color.text_primary))
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                })
                if (isSelected) {
                    row.addView(ImageView(ctx).apply {
                        setImageResource(R.drawable.ic_check)
                        imageTintList = ContextCompat.getColorStateList(ctx, R.color.accent_link)
                        layoutParams = LinearLayout.LayoutParams(dp(ctx, 18), dp(ctx, 18))
                    })
                }
                content.addView(row)
            }
        }

        addGroup("Personal", personal)
        addGroup("Business", business)

        content.addView(MaterialButton(ctx, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            text = "Add Category"
            icon = ContextCompat.getDrawable(ctx, R.drawable.ic_add)
            iconSize = dp(ctx, 16); iconPadding = dp(ctx, 6)
            iconTint = ContextCompat.getColorStateList(ctx, R.color.accent_link)
            isAllCaps = false; textSize = 13.5f
            setTextColor(ContextCompat.getColor(ctx, R.color.accent_link))
            strokeColor = ContextCompat.getColorStateList(ctx, R.color.border_default)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 46)).apply { topMargin = dp(ctx, 12) }
            setOnClickListener {
                sheet.dismiss()
                showQuickAddCategoryDialog(ctx, scope, repo) { added ->
                    onCategoryAdded(added)
                    onPicked(added)
                }
            }
        })
        sheet.show()
    }

    private fun showQuickAddCategoryDialog(
        ctx: Context,
        scope: CoroutineScope,
        repo: FinanceRepository,
        onAdded: (FinanceCategoryEntity) -> Unit
    ) {
        val (s, c, _) = UiHelpers.createExpandedBottomSheet(ctx, "Add Category")
        val etName = UiHelpers.addLabeledInput(ctx, c, "Category Name *", "", hint = "e.g. Internet, Books")
        val selType = UiHelpers.addStyledSelector(ctx, c, "Group", listOf("Personal", "Business"), 0)
        UiHelpers.addPrimarySheetButton(ctx, c, "Add Category") {
            val name = etName.text.toString().trim()
            if (name.isEmpty()) { etName.error = "Required"; return@addPrimarySheetButton }
            val type = if (selType.selectedIndex == 1) FinanceCategoryType.BUSINESS_EXPENSE else FinanceCategoryType.PERSONAL_EXPENSE
            scope.launch {
                val res = repo.addCategory(type, name)
                withContext(Dispatchers.Main) {
                    if (res.isSuccess) { s.dismiss(); onAdded(res.getOrThrow()) }
                    else etName.error = res.exceptionOrNull()?.message
                }
            }
        }
        s.show()
    }

    /**
     * Unified Expense Entry Sheet (Sections 19-23):
     * Default visible fields: Amount, Grouped Category dropdown with icons, Date (or Month in Monthly Total mode).
     * Remembers last selected category & entry mode.
     */
    fun showUnifiedExpenseSheet(
        ctx: Context,
        scope: CoroutineScope,
        repo: FinanceRepository,
        sym: String,
        defaultYear: Int,
        defaultMonth: Int,
        existing: FinanceTransactionEntity? = null,
        onSaved: () -> Unit
    ) {
        scope.launch {
            val allCats = repo.getAllExpenseCategories(includeArchived = false).toMutableList()
            val clientExpCandidates = repo.getClientExpenseLinkCandidates()
                .filter { !it.alreadyLinked || it.expense.id == existing?.linkedClientExpenseId }

            withContext(Dispatchers.Main) {
                val isEdit = existing != null
                val (sheet, content, _) = UiHelpers.createExpandedBottomSheet(
                    ctx, if (isEdit) "Edit Expense" else "Add Expense"
                )

                var entryMode = if (isEdit) "INDIVIDUAL" else repo.getLastExpenseEntryMode()
                var pickedYear = existing?.reportingYear ?: defaultYear
                var pickedMonth = existing?.reportingMonth ?: defaultMonth
                val rememberedCatId = repo.getLastExpenseCategoryId()
                var chosenCat: FinanceCategoryEntity? = existing?.categoryId?.let { cid -> allCats.find { it.id == cid } }
                    ?: allCats.find { it.id == rememberedCatId }
                    ?: allCats.firstOrNull()
                var selectedClientExp: ClientExpenseLinkCandidate? = existing?.linkedClientExpenseId?.let { eid ->
                    clientExpCandidates.find { it.expense.id == eid }
                }

                // Compact Monthly Total (default) | Individual segmented selector
                val btnMonthly = MaterialButton(ctx, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
                    text = "Monthly Total"; isAllCaps = false; textSize = 13f
                    layoutParams = LinearLayout.LayoutParams(0, dp(ctx, 42), 1f).apply { marginEnd = dp(ctx, 6) }
                }
                val btnIndiv = MaterialButton(ctx, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
                    text = "Individual"; isAllCaps = false; textSize = 13f
                    layoutParams = LinearLayout.LayoutParams(0, dp(ctx, 42), 1f).apply { marginStart = dp(ctx, 6) }
                }
                if (!isEdit) {
                    val modeRow = LinearLayout(ctx).apply {
                        orientation = LinearLayout.HORIZONTAL
                        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                            bottomMargin = dp(ctx, 6)
                        }
                    }
                    modeRow.addView(btnMonthly); modeRow.addView(btnIndiv)
                    content.addView(modeRow)
                }

                // 1. Amount (₹)
                val curAmount = UiHelpers.addCurrencyInput(
                    ctx, content, "Amount *", sym,
                    initialPaise = existing?.amountPaise?.let { kotlin.math.abs(it) } ?: 0L,
                    hint = "0"
                )

                // 2. Icon-equipped Category dropdown
                val tvOverlapHint = TextView(ctx).apply {
                    textSize = 12f
                    setTextColor(ContextCompat.getColor(ctx, R.color.accent_warning))
                    setPadding(0, dp(ctx, 4), 0, 0)
                    visibility = View.GONE
                }
                fun refreshOverlapHint() {
                    val c = chosenCat
                    if (entryMode != "MONTHLY_TOTAL" || c == null) {
                        tvOverlapHint.visibility = View.GONE
                        return
                    }
                    scope.launch {
                        val existingSum = repo.getExistingCategoryTotalForPeriod(pickedYear, pickedMonth, c.id)
                        withContext(Dispatchers.Main) {
                            if (existingSum > 0L) {
                                tvOverlapHint.text = "Recorded so far in ${BillingEngine.monthShort(pickedMonth)}: ${BillingEngine.formatCurrency(existingSum, sym)}"
                                tvOverlapHint.visibility = View.VISIBLE
                            } else tvOverlapHint.visibility = View.GONE
                        }
                    }
                }

                lateinit var catDropdown: IconDropdownField
                catDropdown = addIconDropdownField(
                    ctx, content, "Category",
                    chosenCat?.name ?: "Select category",
                    chosenCat?.let { FinanceIconMapper.iconForKey(it.iconKey) }
                ) {
                    showGroupedCategoryPickerSheet(
                        ctx, scope, repo, allCats, chosenCat?.id,
                        onPicked = { picked ->
                            chosenCat = picked
                            catDropdown.update(FinanceIconMapper.iconForKey(picked.iconKey), picked.name)
                            refreshOverlapHint()
                        },
                        onCategoryAdded = { added -> allCats.add(added) }
                    )
                }
                content.addView(tvOverlapHint)

                // 3A. Date picker (Individual mode)
                val indivDateWrap = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
                val initialDate = existing?.transactionDateMillis ?: run {
                    val cal = Calendar.getInstance()
                    if (cal.get(Calendar.YEAR) == defaultYear && (cal.get(Calendar.MONTH) + 1) == defaultMonth) cal.timeInMillis
                    else {
                        cal.set(defaultYear, defaultMonth - 1, minOf(cal.get(Calendar.DAY_OF_MONTH), cal.getActualMaximum(Calendar.DAY_OF_MONTH)), 12, 0, 0)
                        cal.timeInMillis
                    }
                }
                val dateField = UiHelpers.addDatePickerField(ctx, indivDateWrap, "Date", initialDate, allowFuture = false, optional = false)
                content.addView(indivDateWrap)

                // 3B. Month picker (Monthly Total mode) with standardised downward chevron
                val monthlyPeriodWrap = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
                lateinit var monthDropdown: IconDropdownField
                monthDropdown = addIconDropdownField(
                    ctx, monthlyPeriodWrap, "Month",
                    BillingEngine.periodLabel(pickedMonth, pickedYear),
                    R.drawable.ic_calendar
                ) {
                    showInstantMonthYearPickerSheet(ctx, pickedMonth, pickedYear, "Select Month") { m, y ->
                        pickedMonth = m; pickedYear = y
                        monthDropdown.update(R.drawable.ic_calendar, BillingEngine.periodLabel(m, y))
                        refreshOverlapHint()
                    }
                }
                content.addView(monthlyPeriodWrap)

                fun refreshModeUi() {
                    val isIndiv = entryMode == "INDIVIDUAL"
                    btnIndiv.setBackgroundColor(ContextCompat.getColor(ctx, if (isIndiv) R.color.accent_primary else R.color.bg_surface_secondary))
                    btnIndiv.setTextColor(ContextCompat.getColor(ctx, if (isIndiv) R.color.accent_on_primary else R.color.text_secondary))
                    btnMonthly.setBackgroundColor(ContextCompat.getColor(ctx, if (!isIndiv) R.color.accent_primary else R.color.bg_surface_secondary))
                    btnMonthly.setTextColor(ContextCompat.getColor(ctx, if (!isIndiv) R.color.accent_on_primary else R.color.text_secondary))
                    indivDateWrap.visibility = if (isIndiv) View.VISIBLE else View.GONE
                    monthlyPeriodWrap.visibility = if (isIndiv) View.GONE else View.VISIBLE
                    refreshOverlapHint()
                }
                btnIndiv.setOnClickListener { entryMode = "INDIVIDUAL"; repo.setLastExpenseEntryMode(entryMode); refreshModeUi() }
                btnMonthly.setOnClickListener { entryMode = "MONTHLY_TOTAL"; repo.setLastExpenseEntryMode(entryMode); refreshModeUi() }
                refreshModeUi()

                // 4. Optional details under Additional Details
                val hasExtra = existing != null && (existing.title.isNotBlank() || existing.notes.isNotBlank() || existing.linkedClientExpenseId != null || existing.transactionType == FinanceTxType.EXPENSE_REFUND)
                val extra = UiHelpers.addExpandableSection(ctx, content, "Additional details", hasExtra)
                val etDesc = UiHelpers.addLabeledInput(ctx, extra, "Description (optional)", existing?.title.orEmpty(), hint = "Defaults to category name")
                val methodIdx = existing?.let { PaymentMethod.ALL.indexOf(it.paymentMethod).coerceAtLeast(0) } ?: 0
                val selMethod = UiHelpers.addStyledSelector(ctx, extra, "Payment Method", PaymentMethod.ALL.map { PaymentMethod.displayLabel(it) }, methodIdx)

                val cbRefundRow = addAlignedCheckboxRow(
                    ctx, extra, "Expense refund",
                    "Reduces category expenditure; not counted as income",
                    existing?.transactionType == FinanceTxType.EXPENSE_REFUND
                ) {}

                if (clientExpCandidates.isNotEmpty()) {
                    val linkLabels = listOf("None") + clientExpCandidates.map {
                        "${it.clientName}: ${it.expense.itemName} (${BillingEngine.formatCurrency(it.expense.totalPaise, sym)})"
                    }
                    val initLinkIdx = selectedClientExp?.let { sel ->
                        clientExpCandidates.indexOfFirst { it.expense.id == sel.expense.id } + 1
                    } ?: 0
                    UiHelpers.addStyledSelector(ctx, extra, "Link to client expense (optional)", linkLabels, initLinkIdx) { pos ->
                        selectedClientExp = if (pos > 0) clientExpCandidates[pos - 1] else null
                        if (selectedClientExp != null && curAmount.paiseOrZero() == 0L) {
                            val p = selectedClientExp!!.expense.totalPaise
                            curAmount.editText.setText(if (p % 100L == 0L) (p / 100L).toString() else String.format(java.util.Locale.US, "%.2f", p / 100.0))
                        }
                        if (selectedClientExp != null && etDesc.text.isNullOrBlank()) {
                            etDesc.setText("${selectedClientExp!!.expense.itemName} (${selectedClientExp!!.clientName})")
                        }
                    }
                }
                val etNotes = UiHelpers.addLabeledInput(ctx, extra, "Notes (optional)", existing?.notes.orEmpty(), imeAction = android.view.inputmethod.EditorInfo.IME_ACTION_DONE)

                UiHelpers.addPrimarySheetButton(ctx, content, if (isEdit) "Save Changes" else "Save Expense") {
                    val amt = when (val res = curAmount.parseStrictPaise()) {
                        is BillingEngine.CurrencyParseResult.Valid -> res.paise
                        is BillingEngine.CurrencyParseResult.Empty -> { curAmount.setError("Enter amount"); curAmount.editText.requestFocus(); return@addPrimarySheetButton }
                        is BillingEngine.CurrencyParseResult.Invalid -> { curAmount.setError(res.message); curAmount.editText.requestFocus(); return@addPrimarySheetButton }
                    }
                    if (amt <= 0L) { curAmount.setError("Must be greater than zero"); curAmount.editText.requestFocus(); return@addPrimarySheetButton }

                    val cat = chosenCat
                    if (cat != null) repo.setLastExpenseCategoryId(cat.id)
                    val method = PaymentMethod.ALL[selMethod.selectedIndex]
                    val notes = etNotes.text.toString().trim()

                    if (!isEdit && entryMode == "MONTHLY_TOTAL" && cat != null && !cbRefundRow.checkBox.isChecked && selectedClientExp == null) {
                        scope.launch {
                            val existingTotal = repo.getExistingCategoryTotalForPeriod(pickedYear, pickedMonth, cat.id)
                            withContext(Dispatchers.Main) {
                                fun commitMonthly(setTotal: Boolean) {
                                    scope.launch {
                                        repo.recordMonthlyCategoryExpense(pickedYear, pickedMonth, cat, amt, setMonthlyTotal = setTotal, paymentMethod = method, notes = notes)
                                        withContext(Dispatchers.Main) { sheet.dismiss(); onSaved() }
                                    }
                                }
                                if (existingTotal <= 0L) {
                                    commitMonthly(true)
                                } else {
                                    val rec = FinanceEngine.computeMonthlyCategoryReconciliation(existingTotal, amt)
                                    val msg = "${cat.name} already has ${BillingEngine.formatCurrency(existingTotal, sym)} recorded for ${BillingEngine.monthShort(pickedMonth)} $pickedYear.\n\n" +
                                        "• Set monthly total: ${BillingEngine.formatCurrency(rec.setTotalResultPaise, sym)} (adjustment ${FinanceEngine.formatSignedCurrency(rec.setTotalDeltaPaise, sym)})\n" +
                                        "• Add additional: ${BillingEngine.formatCurrency(rec.addAdditionalResultPaise, sym)}"
                                    MaterialAlertDialogBuilder(ctx)
                                        .setTitle("Existing Expenses Found")
                                        .setMessage(msg)
                                        .setPositiveButton("Set Monthly Total") { _, _ -> commitMonthly(true) }
                                        .setNeutralButton("Add Additional") { _, _ -> commitMonthly(false) }
                                        .setNegativeButton("Cancel", null)
                                        .show()
                                }
                            }
                        }
                        return@addPrimarySheetButton
                    }

                    val dt = dateField.dateMillis ?: System.currentTimeMillis()
                    val (ry, rm) = FinanceEngine.periodOfMillis(dt)
                    val linked = selectedClientExp
                    val txType = when {
                        cbRefundRow.checkBox.isChecked -> FinanceTxType.EXPENSE_REFUND
                        linked != null -> FinanceTxType.CLIENT_PURCHASE
                        cat?.type == FinanceCategoryType.BUSINESS_EXPENSE -> FinanceTxType.BUSINESS_EXPENSE
                        else -> FinanceTxType.PERSONAL_EXPENSE
                    }
                    val entity = (existing ?: FinanceTransactionEntity(
                        transactionType = txType, amountPaise = amt, transactionDateMillis = dt, reportingYear = ry, reportingMonth = rm
                    )).copy(
                        transactionType = txType,
                        categoryId = if (txType == FinanceTxType.CLIENT_PURCHASE) null else cat?.id,
                        amountPaise = amt,
                        transactionDateMillis = dt,
                        reportingYear = ry,
                        reportingMonth = rm,
                        title = etDesc.text.toString().trim().ifBlank {
                            if (linked != null) "${linked.expense.itemName} (${linked.clientName})" else cat?.name ?: "Expense"
                        },
                        paymentMethod = method,
                        linkedClientExpenseId = linked?.expense?.id,
                        sourceType = if (linked != null) FinanceSourceType.CLIENT_LINKED else (existing?.sourceType ?: FinanceSourceType.INDIVIDUAL),
                        sourceRef = linked?.let { FinanceEngine.clientExpenseSourceRef(it.expense.id) } ?: (existing?.sourceRef ?: ""),
                        notes = notes
                    )
                    scope.launch {
                        val res = repo.saveTransaction(entity)
                        withContext(Dispatchers.Main) {
                            if (res.isSuccess) { sheet.dismiss(); onSaved() }
                            else Toast.makeText(ctx, res.exceptionOrNull()?.message ?: "Could not save", Toast.LENGTH_LONG).show()
                        }
                    }
                }
                sheet.show()
                if (!isEdit) curAmount.editText.requestFocus()
            }
        }
    }

    /**
     * Unified Add / Edit Deposit Sheet (Sections 9–16, 18):
     * - Auto-selects when 1 active plan exists; icon-equipped dropdown when multiple exist + "+ New Savings Plan".
     * - Independent "Deposit completed" & "Deduct from monthly balance" aligned Material checkboxes.
     * - Dynamic deduction month label ("Deduct from November 2026") driven by ACTUAL deposit date!
     * - Compact Live Deposit Preview updating immediately on amount / date / checkbox changes!
     */
    fun showDepositFormSheet(
        ctx: Context,
        scope: CoroutineScope,
        repo: FinanceRepository,
        sym: String,
        defaultYear: Int,
        defaultMonth: Int,
        preselectedPlanId: Long? = null,
        existingTx: FinanceTransactionEntity? = null,
        onSaved: () -> Unit
    ) {
        scope.launch {
            val allPlans = repo.getAllSavingsPlans()
            val activePlans = allPlans.filter { it.status == SavingsPlanStatus.ACTIVE || it.id == existingTx?.linkedSavingsPlanId }
            val monthDataForPrefill = repo.getMonthData(defaultYear, defaultMonth)

            withContext(Dispatchers.Main) {
                if (activePlans.isEmpty()) {
                    // Guide directly to creating the first savings plan
                    showSavingsPlanSheet(ctx, scope, repo, sym, null, onSaved)
                    return@withContext
                }

                val isEdit = existingTx != null
                val (sheet, content, _) = UiHelpers.createExpandedBottomSheet(
                    ctx, if (isEdit) "Edit Deposit" else "Add Deposit"
                )

                fun distinguishablePlanLabel(p: SavingsPlanEntity): String {
                    val dupNameCount = activePlans.count { it.name.trim().equals(p.name.trim(), ignoreCase = true) }
                    return if (dupNameCount > 1) {
                        val extra = p.institution.takeIf { it.isNotBlank() }
                            ?: if (p.monthlyTargetPaise > 0L) "${BillingEngine.formatCurrency(p.monthlyTargetPaise, sym)}/mo"
                            else "#${p.id}"
                        "${p.name} ($extra)"
                    } else p.name
                }

                var selectedPlan: SavingsPlanEntity = (existingTx?.linkedSavingsPlanId ?: preselectedPlanId)?.let { pid ->
                    activePlans.find { it.id == pid }
                } ?: activePlans.first()

                fun suggestedAmountFor(p: SavingsPlanEntity): Long {
                    if (isEdit) return existingTx!!.amountPaise
                    val prog = monthDataForPrefill.savingsProgress.find { it.plan.id == p.id }
                    return when {
                        prog != null && prog.currentMonthRemainingPaise > 0L -> prog.currentMonthRemainingPaise
                        p.monthlyTargetPaise > 0L -> p.monthlyTargetPaise
                        p.savingsType == SavingsType.FD && p.principalAmountPaise > 0L -> p.principalAmountPaise
                        else -> 0L
                    }
                }

                // 1. Savings Plan dropdown (icon + distinguishable name + contextual New Savings Plan)
                lateinit var planDropdown: IconDropdownField
                lateinit var curAmt: com.codemastersk.workledger.ui.CurrencyInputField
                val bulkRdActionRow = LinearLayout(ctx).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    minimumHeight = dp(ctx, 44)
                    background = GradientDrawable().apply {
                        cornerRadius = dp(ctx, 10).toFloat()
                        setColor(ContextCompat.getColor(ctx, R.color.bg_surface_secondary))
                        setStroke(dp(ctx, 1), ContextCompat.getColor(ctx, R.color.border_default))
                    }
                    setPadding(dp(ctx, 12), dp(ctx, 8), dp(ctx, 10), dp(ctx, 8))
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        topMargin = dp(ctx, 8)
                    }
                    visibility = if (!isEdit && selectedPlan.savingsType == SavingsType.RD) View.VISIBLE else View.GONE
                    setOnClickListener {
                        sheet.dismiss()
                        showBulkRdDepositSheet(ctx, scope, repo, sym, selectedPlan, defaultYear, onSaved)
                    }
                }.also { row ->
                    row.addView(ImageView(ctx).apply {
                        setImageResource(R.drawable.ic_calendar)
                        imageTintList = ContextCompat.getColorStateList(ctx, R.color.accent_link)
                        layoutParams = LinearLayout.LayoutParams(dp(ctx, 18), dp(ctx, 18)).apply { marginEnd = dp(ctx, 10) }
                    })
                    row.addView(TextView(ctx).apply {
                        text = "Select Multiple Months"
                        textSize = 13.5f
                        setTypeface(null, Typeface.BOLD)
                        setTextColor(ContextCompat.getColor(ctx, R.color.accent_link))
                        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    })
                    row.addView(ImageView(ctx).apply {
                        setImageResource(R.drawable.ic_chevron_right)
                        imageTintList = ContextCompat.getColorStateList(ctx, R.color.text_muted)
                        layoutParams = LinearLayout.LayoutParams(dp(ctx, 18), dp(ctx, 18))
                    })
                }
                planDropdown = addIconDropdownField(
                    ctx, content, "Savings Plan",
                    distinguishablePlanLabel(selectedPlan),
                    FinanceIconMapper.iconForSavingsType(selectedPlan.savingsType)
                ) {
                    val (ps, pc, _) = UiHelpers.createExpandedBottomSheet(ctx, "Select Savings Plan")
                    activePlans.forEach { p ->
                        val isSel = p.id == selectedPlan.id
                        val r = LinearLayout(ctx).apply {
                            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                            minimumHeight = dp(ctx, 50); setPadding(dp(ctx, 10), dp(ctx, 8), dp(ctx, 10), dp(ctx, 8))
                            if (isSel) {
                                background = GradientDrawable().apply { cornerRadius = dp(ctx, 8).toFloat(); setColor(0x222563EB) }
                            }
                            setOnClickListener {
                                selectedPlan = p
                                planDropdown.update(FinanceIconMapper.iconForSavingsType(p.savingsType), distinguishablePlanLabel(p))
                                bulkRdActionRow.visibility = if (!isEdit && p.savingsType == SavingsType.RD) View.VISIBLE else View.GONE
                                if (!isEdit) {
                                    val sug = suggestedAmountFor(p)
                                    curAmt.editText.setText(if (sug > 0L) (if (sug % 100L == 0L) (sug / 100L).toString() else String.format(java.util.Locale.US, "%.2f", sug / 100.0)) else "")
                                }
                                ps.dismiss()
                            }
                        }
                        r.addView(ImageView(ctx).apply {
                            setImageResource(FinanceIconMapper.iconForSavingsType(p.savingsType))
                            imageTintList = ContextCompat.getColorStateList(ctx, if (isSel) R.color.accent_link else R.color.text_secondary)
                            layoutParams = LinearLayout.LayoutParams(dp(ctx, 20), dp(ctx, 20)).apply { marginEnd = dp(ctx, 12) }
                        })
                        val mid = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f) }
                        mid.addView(TextView(ctx).apply {
                            text = distinguishablePlanLabel(p); textSize = 14.5f
                            setTypeface(null, if (isSel) Typeface.BOLD else Typeface.NORMAL)
                            setTextColor(ContextCompat.getColor(ctx, if (isSel) R.color.accent_link else R.color.text_primary))
                        })
                        mid.addView(TextView(ctx).apply {
                            text = SavingsType.displayLabel(p.savingsType); textSize = 12f
                            setTextColor(ContextCompat.getColor(ctx, R.color.text_muted))
                        })
                        r.addView(mid)
                        if (isSel) {
                            r.addView(ImageView(ctx).apply {
                                setImageResource(R.drawable.ic_check)
                                imageTintList = ContextCompat.getColorStateList(ctx, R.color.accent_link)
                                layoutParams = LinearLayout.LayoutParams(dp(ctx, 18), dp(ctx, 18))
                            })
                        }
                        pc.addView(r)
                    }
                    pc.addView(MaterialButton(ctx, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
                        text = "New Savings Plan"
                        icon = ContextCompat.getDrawable(ctx, R.drawable.ic_add)
                        iconSize = dp(ctx, 16); iconPadding = dp(ctx, 6)
                        iconTint = ContextCompat.getColorStateList(ctx, R.color.accent_link)
                        isAllCaps = false; textSize = 13.5f
                        setTextColor(ContextCompat.getColor(ctx, R.color.accent_link))
                        strokeColor = ContextCompat.getColorStateList(ctx, R.color.border_default)
                        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 46)).apply { topMargin = dp(ctx, 12) }
                        setOnClickListener {
                            ps.dismiss()
                            sheet.dismiss()
                            showSavingsPlanSheet(ctx, scope, repo, sym, null, onSaved)
                        }
                    })
                    ps.show()
                }
                content.addView(bulkRdActionRow)

                // 2. Prominent Amount (₹)
                curAmt = UiHelpers.addCurrencyInput(ctx, content, "Amount *", sym, suggestedAmountFor(selectedPlan), "0")

                // 3. Deposit Date (actual deposit date drives deduction month!)
                var selectedDateMillis = existingTx?.transactionDateMillis ?: run {
                    val cal = Calendar.getInstance()
                    if (cal.get(Calendar.YEAR) == defaultYear && (cal.get(Calendar.MONTH) + 1) == defaultMonth) cal.timeInMillis
                    else {
                        cal.set(defaultYear, defaultMonth - 1, minOf(cal.get(Calendar.DAY_OF_MONTH), cal.getActualMaximum(Calendar.DAY_OF_MONTH)), 12, 0, 0)
                        cal.timeInMillis
                    }
                }
                var currentMonthSurplusCache = monthDataForPrefill.summary.availableSurplusPaise
                var cachedSurplusPeriod = defaultYear to defaultMonth

                lateinit var cbCompleted: CheckboxRowHandle
                lateinit var cbDeduct: CheckboxRowHandle
                lateinit var tvPrevSav: TextView
                lateinit var tvPrevDedLbl: TextView
                lateinit var tvPrevDedVal: TextView
                lateinit var tvPrevAfter: TextView

                fun updateLivePreview() {
                    val (dy, dm) = FinanceEngine.periodOfMillis(selectedDateMillis)
                    val completed = cbCompleted.checkBox.isChecked
                    val deduct = cbDeduct.checkBox.isChecked
                    cbDeduct.setEnabledState(completed)
                    cbDeduct.subtitleView.text = if (completed) {
                        "Deduct from ${BillingEngine.periodLabel(dm, dy)}"
                    } else {
                        "Deduction applies only after deposit is completed"
                    }
                    cbDeduct.subtitleView.visibility = View.VISIBLE

                    val priorDedSameMonth = if (existingTx != null && existingTx.isCompleted && existingTx.deductFromMonthlyBalance && existingTx.reportingYear == dy && existingTx.reportingMonth == dm) {
                        existingTx.amountPaise
                    } else 0L

                    val preview = FinanceEngine.previewDepositImpact(
                        currentMonthSurplusPaise = currentMonthSurplusCache,
                        depositAmountPaise = curAmt.paiseOrZero(),
                        isCompleted = completed,
                        deductFromMonthlyBalance = deduct,
                        priorMonthlyDeductionSameMonthPaise = priorDedSameMonth
                    )
                    tvPrevSav.text = BillingEngine.formatCurrency(preview.addedToConfirmedSavingsPaise, sym)
                    tvPrevDedLbl.text = "Monthly deduction (${BillingEngine.monthShort(dm)} $dy)"
                    tvPrevDedVal.text = BillingEngine.formatCurrency(preview.monthlyDeductionPaise, sym)
                    tvPrevAfter.text = FinanceEngine.formatSignedCurrency(preview.availableAfterDepositPaise, sym)
                    tvPrevAfter.setTextColor(
                        ContextCompat.getColor(
                            ctx,
                            if (preview.availableAfterDepositPaise < 0L) R.color.accent_error_text else R.color.accent_success
                        )
                    )
                }

                fun loadSurplusForSelectedDate() {
                    val (dy, dm) = FinanceEngine.periodOfMillis(selectedDateMillis)
                    if (cachedSurplusPeriod == (dy to dm)) {
                        updateLivePreview()
                        return
                    }
                    scope.launch {
                        val md = repo.getMonthData(dy, dm)
                        withContext(Dispatchers.Main) {
                            cachedSurplusPeriod = dy to dm
                            currentMonthSurplusCache = md.summary.availableSurplusPaise
                            updateLivePreview()
                        }
                    }
                }

                lateinit var dateDropdown: IconDropdownField
                dateDropdown = addIconDropdownField(
                    ctx, content, "Deposit Date",
                    UiHelpers.formatDate(selectedDateMillis),
                    R.drawable.ic_calendar
                ) {
                    val cal = Calendar.getInstance().apply { timeInMillis = selectedDateMillis }
                    android.app.DatePickerDialog(
                        ctx,
                        { _, y, m, d ->
                            val picked = Calendar.getInstance().apply { set(y, m, d, 12, 0, 0); set(Calendar.MILLISECOND, 0) }
                            selectedDateMillis = picked.timeInMillis
                            dateDropdown.update(R.drawable.ic_calendar, UiHelpers.formatDate(selectedDateMillis))
                            loadSurplusForSelectedDate()
                        },
                        cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)
                    ).apply {
                        datePicker.maxDate = System.currentTimeMillis()
                    }.show()
                }

                // 4. Independent Material Checkboxes
                cbCompleted = addAlignedCheckboxRow(
                    ctx, content,
                    label = "Deposit completed",
                    subtitle = "Uncheck to save as pending",
                    initialChecked = existingTx?.isCompleted ?: true
                ) { updateLivePreview() }

                val (initY, initM) = FinanceEngine.periodOfMillis(selectedDateMillis)
                cbDeduct = addAlignedCheckboxRow(
                    ctx, content,
                    label = "Deduct from monthly balance",
                    subtitle = "Deduct from ${BillingEngine.periodLabel(initM, initY)}",
                    initialChecked = existingTx?.deductFromMonthlyBalance ?: true
                ) { updateLivePreview() }

                // 5. Compact Live Deposit Preview (3 aligned rows)
                val previewBox = LinearLayout(ctx).apply {
                    orientation = LinearLayout.VERTICAL
                    background = ContextCompat.getDrawable(ctx, R.drawable.bg_box_outline)
                    setPadding(dp(ctx, 12), dp(ctx, 10), dp(ctx, 12), dp(ctx, 10))
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        topMargin = dp(ctx, 8); bottomMargin = dp(ctx, 4)
                    }
                }
                fun addPreviewRow(lbl: String, valueColorRes: Int, bold: Boolean = false): Pair<TextView, TextView> {
                    val r = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(ctx, 2), 0, dp(ctx, 2)) }
                    val tvL = TextView(ctx).apply {
                        text = lbl; textSize = 12.5f
                        setTextColor(ContextCompat.getColor(ctx, R.color.text_secondary))
                        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    }
                    val tvV = TextView(ctx).apply {
                        textSize = 13f; fontFeatureSettings = "tnum"
                        if (bold) setTypeface(null, Typeface.BOLD)
                        setTextColor(ContextCompat.getColor(ctx, valueColorRes))
                    }
                    r.addView(tvL); r.addView(tvV)
                    previewBox.addView(r)
                    return tvL to tvV
                }
                val (_, vSav) = addPreviewRow("Added to savings", R.color.accent_link, bold = true)
                val (lDed, vDed) = addPreviewRow("Monthly deduction", R.color.text_primary)
                val (_, vAfter) = addPreviewRow("Available after deposit", R.color.accent_success, bold = true)
                tvPrevSav = vSav; tvPrevDedLbl = lDed; tvPrevDedVal = vDed; tvPrevAfter = vAfter
                content.addView(previewBox)

                // 6. Optional details under Additional Details
                val extra = UiHelpers.addExpandableSection(ctx, content, "Additional details", existingTx != null && existingTx.notes.isNotBlank())
                val methodIdx = existingTx?.let { PaymentMethod.ALL.indexOf(it.paymentMethod).coerceAtLeast(0) } ?: 1
                val selMethod = UiHelpers.addStyledSelector(ctx, extra, "Payment Method", PaymentMethod.ALL.map { PaymentMethod.displayLabel(it) }, methodIdx)
                val etNotes = UiHelpers.addLabeledInput(ctx, extra, "Notes (optional)", existingTx?.notes.orEmpty(), imeAction = android.view.inputmethod.EditorInfo.IME_ACTION_DONE)

                var isSaving = false
                lateinit var btnSave: MaterialButton
                fun syncSaveState() {
                    UiHelpers.setPrimaryButtonEnabled(btnSave, !isSaving && curAmt.paiseOrZero() > 0L)
                }

                btnSave = UiHelpers.addPrimarySheetButton(ctx, content, if (isEdit) "Save Changes" else "Save Deposit") {
                    if (isSaving) return@addPrimarySheetButton
                    val amt = when (val res = curAmt.parseStrictPaise()) {
                        is BillingEngine.CurrencyParseResult.Valid -> res.paise
                        else -> { curAmt.setError("Enter valid amount"); curAmt.editText.requestFocus(); return@addPrimarySheetButton }
                    }
                    if (amt <= 0L) { curAmt.setError("Must be greater than zero"); curAmt.editText.requestFocus(); return@addPrimarySheetButton }
                    isSaving = true
                    syncSaveState()
                    val completed = cbCompleted.checkBox.isChecked
                    val deduct = cbDeduct.checkBox.isChecked
                    scope.launch {
                        repo.recordSavingsDeposit(
                            plan = selectedPlan,
                            amountPaise = amt,
                            depositDateMillis = selectedDateMillis,
                            paymentMethod = PaymentMethod.ALL[selMethod.selectedIndex],
                            notes = etNotes.text.toString(),
                            isCompleted = completed,
                            deductFromMonthlyBalance = deduct,
                            existingTx = existingTx
                        )
                        withContext(Dispatchers.Main) { sheet.dismiss(); onSaved() }
                    }
                }
                curAmt.editText.addTextChangedListener(object : TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
                    override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
                    override fun afterTextChanged(s: Editable?) {
                        updateLivePreview()
                        syncSaveState()
                    }
                })
                loadSurplusForSelectedDate()
                syncSaveState()
                sheet.show()
            }
        }
    }

    /**
     * Quick Confirm Pending Deposit Sheet (Section 11):
     * Allows selecting actual deposit date and whether to deduct from that month's balance.
     */
    fun showConfirmPendingDepositSheet(
        ctx: Context,
        scope: CoroutineScope,
        repo: FinanceRepository,
        sym: String,
        tx: FinanceTransactionEntity,
        onSaved: () -> Unit
    ) {
        val (sheet, content, _) = UiHelpers.createExpandedBottomSheet(ctx, "Mark Deposit Completed")
        content.addView(TextView(ctx).apply {
            text = "${tx.title} · ${BillingEngine.formatCurrency(tx.amountPaise, sym)}"
            textSize = 15f; setTypeface(null, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(ctx, R.color.accent_link))
            setPadding(0, 0, 0, dp(ctx, 8))
        })
        var actualDateMs = System.currentTimeMillis()
        lateinit var cbDeduct: CheckboxRowHandle
        lateinit var dateDrop: IconDropdownField
        dateDrop = addIconDropdownField(ctx, content, "Actual Deposit Date", UiHelpers.formatDate(actualDateMs), R.drawable.ic_calendar) {
            val cal = Calendar.getInstance().apply { timeInMillis = actualDateMs }
            android.app.DatePickerDialog(
                ctx,
                { _, y, m, d ->
                    actualDateMs = Calendar.getInstance().apply { set(y, m, d, 12, 0, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis
                    dateDrop.update(R.drawable.ic_calendar, UiHelpers.formatDate(actualDateMs))
                    val (dy, dm) = FinanceEngine.periodOfMillis(actualDateMs)
                    cbDeduct.subtitleView.text = "Deduct from ${BillingEngine.periodLabel(dm, dy)}"
                },
                cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)
            ).apply { datePicker.maxDate = System.currentTimeMillis() }.show()
        }
        val (iy, im) = FinanceEngine.periodOfMillis(actualDateMs)
        cbDeduct = addAlignedCheckboxRow(
            ctx, content,
            "Deduct from monthly balance",
            "Deduct from ${BillingEngine.periodLabel(im, iy)}",
            tx.deductFromMonthlyBalance
        ) {}
        UiHelpers.addPrimarySheetButton(ctx, content, "Confirm Deposit") {
            scope.launch {
                repo.markPendingDepositCompleted(tx, actualDateMs, cbDeduct.checkBox.isChecked)
                withContext(Dispatchers.Main) { sheet.dismiss(); onSaved() }
            }
        }
        sheet.show()
    }

    /**
     * Record Contributions — Polished Multi-Month RD Entry Sheet:
     * - Compact plan header with right-aligned year selector (standard downward chevron).
     * - Equal-sized 4x3 month grid with 4 distinct accessible states (Available, Selected, Completed, Partial).
     * - Clean status legend & completed count (no repetitive "Paid" text per tile).
     * - Structured bottom financial summary & disabled-aware Save Deposits guard.
     * - Defaults "Deduct from monthly balance" to OFF to protect historical monthly balances.
     */
    fun showBulkRdDepositSheet(
        ctx: Context,
        scope: CoroutineScope,
        repo: FinanceRepository,
        sym: String,
        plan: SavingsPlanEntity,
        initialYear: Int,
        onSaved: () -> Unit
    ) {
        val (sheet, content, _) = UiHelpers.createExpandedBottomSheet(ctx, "Record Contributions")

        var selectedYear = initialYear
        val selectedMonths = linkedSetOf<Int>()
        var slotsCache: List<com.codemastersk.workledger.domain.RdMonthSlotStatus> = emptyList()
        var isSaving = false

        // 1. Compact Header: Plan name + configured monthly amount (left) | Year selector chip (right)
        val headerRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(ctx, 8))
        }
        val planCol = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(ctx, 10)
            }
        }
        planCol.addView(TextView(ctx).apply {
            text = plan.name
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(ctx, R.color.text_primary))
        })
        planCol.addView(TextView(ctx).apply {
            text = if (plan.monthlyTargetPaise > 0L) {
                "${BillingEngine.formatCurrency(plan.monthlyTargetPaise, sym)} / month"
            } else {
                "Recurring Deposit"
            }
            textSize = 12.5f
            fontFeatureSettings = "tnum"
            setTextColor(ContextCompat.getColor(ctx, R.color.text_secondary))
            setPadding(0, dp(ctx, 2), 0, 0)
        })
        headerRow.addView(planCol)

        lateinit var tvYearChip: TextView
        lateinit var reloadGrid: () -> Unit
        val (yearChipBox, yTv) = createCompactDropdownChip(ctx, selectedYear.toString()) {
            val curY = Calendar.getInstance().get(Calendar.YEAR)
            val years = (curY - 4..curY + 1).toList().reversed()
            val idx = years.indexOf(selectedYear).coerceAtLeast(0)
            UiHelpers.showSelectionSheet(ctx, "Select Year", years.map { it.toString() }, idx) { pos ->
                selectedYear = years[pos]
                tvYearChip.text = selectedYear.toString()
                selectedMonths.clear()
                reloadGrid()
            }
        }
        tvYearChip = yTv
        headerRow.addView(yearChipBox)
        content.addView(headerRow)

        // 2. Editable monthly contribution amount (pre-filled with configured target)
        val curMonthly = UiHelpers.addCurrencyInput(
            ctx, content, "Monthly Contribution *", sym,
            plan.monthlyTargetPaise.takeIf { it > 0L } ?: 300000L, "3000"
        )

        // 3. Month Grid Section Heading + Completed count
        val gridHeader = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(ctx, 12), 0, dp(ctx, 6))
        }
        gridHeader.addView(TextView(ctx).apply {
            text = "Select months"
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(ctx, R.color.text_primary))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        val tvCompletedCount = TextView(ctx).apply {
            text = "0 of 12 completed"
            textSize = 12f
            fontFeatureSettings = "tnum"
            setTextColor(ContextCompat.getColor(ctx, R.color.text_muted))
        }
        gridHeader.addView(tvCompletedCount)
        content.addView(gridHeader)

        val gridWrap = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        content.addView(gridWrap)

        // 4. Compact Status Legend below the grid
        val legendRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(ctx, 2), dp(ctx, 8), dp(ctx, 2), dp(ctx, 6))
        }
        fun addLegendBadge(fillColorRes: Int, strokeColorRes: Int?, label: String, hasCheck: Boolean = false, checkColorRes: Int = R.color.tile_completed_fg) {
            val item = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    marginEnd = dp(ctx, 12)
                }
            }
            if (hasCheck) {
                item.addView(ImageView(ctx).apply {
                    setImageResource(R.drawable.ic_check)
                    imageTintList = ContextCompat.getColorStateList(ctx, checkColorRes)
                    layoutParams = LinearLayout.LayoutParams(dp(ctx, 12), dp(ctx, 12)).apply { marginEnd = dp(ctx, 4) }
                })
            } else {
                item.addView(View(ctx).apply {
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(ContextCompat.getColor(ctx, fillColorRes))
                        if (strokeColorRes != null) setStroke(dp(ctx, 1), ContextCompat.getColor(ctx, strokeColorRes))
                    }
                    layoutParams = LinearLayout.LayoutParams(dp(ctx, 8), dp(ctx, 8)).apply { marginEnd = dp(ctx, 5) }
                })
            }
            item.addView(TextView(ctx).apply {
                text = label
                textSize = 11f
                setTextColor(ContextCompat.getColor(ctx, R.color.text_muted))
            })
            legendRow.addView(item)
        }
        addLegendBadge(R.color.bg_surface_secondary, R.color.border_default, "Available")
        addLegendBadge(R.color.accent_primary, null, "Selected")
        addLegendBadge(R.color.tile_completed_fg, null, "Deposited", hasCheck = true, checkColorRes = R.color.tile_completed_fg)
        addLegendBadge(R.color.tile_partial_border, null, "Pending")
        content.addView(legendRow)

        // 5. Concise Independent Checkboxes (Deduct defaults to FALSE for retrospective multi-month entry)
        lateinit var cbDeduct: CheckboxRowHandle
        val cbCompleted = addAlignedCheckboxRow(
            ctx, content,
            label = "Deposit completed",
            subtitle = "Uncheck to save as pending",
            initialChecked = true
        ) { checked ->
            cbDeduct.setEnabledState(checked)
        }
        cbDeduct = addAlignedCheckboxRow(
            ctx, content,
            label = "Deduct from monthly balance",
            subtitle = "Off by default for past months",
            initialChecked = false
        ) {}

        // 6. Optional details under Additional Details
        val extra = UiHelpers.addExpandableSection(ctx, content, "Additional details")
        val optDateField = UiHelpers.addDatePickerField(ctx, extra, "Actual Payment Date (optional)", null, allowFuture = false, optional = true)
        val etNotes = UiHelpers.addLabeledInput(ctx, extra, "Notes (optional)", "", imeAction = android.view.inputmethod.EditorInfo.IME_ACTION_DONE)

        // 7. Structured Financial Summary Block above Save Button
        val summaryCard = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = GradientDrawable().apply {
                cornerRadius = dp(ctx, 10).toFloat()
                setColor(ContextCompat.getColor(ctx, R.color.bg_surface_secondary))
                setStroke(dp(ctx, 1), ContextCompat.getColor(ctx, R.color.border_default))
            }
            setPadding(dp(ctx, 14), dp(ctx, 12), dp(ctx, 14), dp(ctx, 12))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(ctx, 14)
            }
        }
        val leftSummary = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        leftSummary.addView(TextView(ctx).apply {
            text = "Selected months"
            textSize = 11.5f
            setTextColor(ContextCompat.getColor(ctx, R.color.text_muted))
        })
        val tvSelectedCount = TextView(ctx).apply {
            text = "None selected"
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            fontFeatureSettings = "tnum"
            setTextColor(ContextCompat.getColor(ctx, R.color.text_secondary))
            setPadding(0, dp(ctx, 2), 0, 0)
        }
        leftSummary.addView(tvSelectedCount)

        val rightSummary = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.END
        }
        rightSummary.addView(TextView(ctx).apply {
            text = "Total contribution"
            textSize = 11.5f
            setTextColor(ContextCompat.getColor(ctx, R.color.text_muted))
        })
        val tvTotalAmount = TextView(ctx).apply {
            text = BillingEngine.formatCurrency(0L, sym)
            textSize = 19f
            setTypeface(null, Typeface.BOLD)
            fontFeatureSettings = "tnum"
            setTextColor(ContextCompat.getColor(ctx, R.color.text_muted))
            setPadding(0, dp(ctx, 1), 0, 0)
        }
        rightSummary.addView(tvTotalAmount)
        summaryCard.addView(leftSummary)
        summaryCard.addView(rightSummary)
        content.addView(summaryCard)

        lateinit var btnSave: MaterialButton

        fun updateSummaryAndButton() {
            val baseAmt = curMonthly.paiseOrZero()
            val slotsByM = slotsCache.associateBy { it.month }
            val completedCount = slotsCache.count { it.isCompleted }
            tvCompletedCount.text = "$completedCount of 12 completed"

            val totalPaise = selectedMonths.sumOf { m ->
                val s = slotsByM[m]
                if (s != null && s.isPartial) s.remainingPaise else baseAmt
            }
            val hasSelection = selectedMonths.isNotEmpty()
            tvSelectedCount.text = when (selectedMonths.size) {
                0 -> "None selected"
                1 -> "1 month"
                else -> "${selectedMonths.size} months"
            }
            tvSelectedCount.setTextColor(
                ContextCompat.getColor(ctx, if (hasSelection) R.color.text_primary else R.color.text_muted)
            )
            tvTotalAmount.text = BillingEngine.formatCurrency(totalPaise, sym)
            tvTotalAmount.setTextColor(
                ContextCompat.getColor(ctx, if (hasSelection && totalPaise > 0L) R.color.accent_link else R.color.text_muted)
            )
            UiHelpers.setPrimaryButtonEnabled(btnSave, !isSaving && hasSelection && baseAmt > 0L && totalPaise > 0L)
        }

        fun renderMonthGrid() {
            gridWrap.removeAllViews()
            val slotsByM = slotsCache.associateBy { it.month }
            val tileHeight = dp(ctx, 54)
            val tileMargin = dp(ctx, 4)

            for (r in 0 until 3) {
                val row = LinearLayout(ctx).apply {
                    orientation = LinearLayout.HORIZONTAL
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                }
                for (c in 0 until 4) {
                    val m = r * 4 + c + 1
                    val slot = slotsByM[m]
                    val isDone = slot?.isCompleted == true
                    val isPartial = !isDone && slot?.isPartial == true
                    val isPending = !isDone && !isPartial && slot?.hasPending == true
                    val isAmber = isPartial || isPending
                    val isSelected = selectedMonths.contains(m)

                    val cell = LinearLayout(ctx).apply {
                        orientation = LinearLayout.VERTICAL
                        gravity = Gravity.CENTER
                        setPadding(dp(ctx, 4), dp(ctx, 4), dp(ctx, 4), dp(ctx, 4))
                        layoutParams = LinearLayout.LayoutParams(0, tileHeight, 1f).apply {
                            setMargins(
                                if (c == 0) 0 else tileMargin,
                                if (r == 0) 0 else tileMargin,
                                if (c == 3) 0 else tileMargin,
                                tileMargin
                            )
                        }
                        background = GradientDrawable().apply {
                            cornerRadius = dp(ctx, 10).toFloat()
                            when {
                                isDone -> {
                                    setColor(ContextCompat.getColor(ctx, R.color.tile_completed_bg))
                                    setStroke(dp(ctx, 1), ContextCompat.getColor(ctx, R.color.tile_completed_border))
                                }
                                isSelected -> {
                                    setColor(ContextCompat.getColor(ctx, R.color.tile_selected_bg))
                                    setStroke(dp(ctx, 2), ContextCompat.getColor(ctx, R.color.accent_primary))
                                }
                                isAmber -> {
                                    setColor(ContextCompat.getColor(ctx, R.color.tile_partial_bg))
                                    setStroke(dp(ctx, 1), ContextCompat.getColor(ctx, R.color.tile_partial_border))
                                }
                                else -> {
                                    setColor(ContextCompat.getColor(ctx, R.color.bg_surface_secondary))
                                    setStroke(dp(ctx, 1), ContextCompat.getColor(ctx, R.color.border_default))
                                }
                            }
                        }
                        isClickable = !isDone
                        if (!isDone) {
                            setOnClickListener {
                                if (!selectedMonths.add(m)) selectedMonths.remove(m)
                                renderMonthGrid()
                                updateSummaryAndButton()
                            }
                        }
                    }

                    val topLine = LinearLayout(ctx).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER
                    }
                    topLine.addView(TextView(ctx).apply {
                        text = BillingEngine.monthShort(m)
                        textSize = 13.5f
                        setTypeface(null, if (isSelected || isDone || isAmber) Typeface.BOLD else Typeface.NORMAL)
                        setTextColor(
                            ContextCompat.getColor(
                                ctx,
                                when {
                                    isDone -> R.color.tile_completed_fg
                                    isSelected -> R.color.tile_selected_fg
                                    isAmber -> R.color.tile_partial_fg
                                    else -> R.color.text_primary
                                }
                            )
                        )
                    })
                    if (isDone || isSelected) {
                        topLine.addView(ImageView(ctx).apply {
                            setImageResource(R.drawable.ic_check)
                            imageTintList = ContextCompat.getColorStateList(
                                ctx,
                                if (isDone) R.color.tile_completed_fg else R.color.tile_selected_fg
                            )
                            layoutParams = LinearLayout.LayoutParams(dp(ctx, 14), dp(ctx, 14)).apply {
                                marginStart = dp(ctx, 3)
                            }
                        })
                    }
                    cell.addView(topLine)

                    if (isAmber && !isSelected) {
                        cell.addView(TextView(ctx).apply {
                            text = if (isPartial) "${BillingEngine.formatCurrency(slot!!.remainingPaise, sym)} left" else "Pending"
                            textSize = 9.5f
                            maxLines = 1
                            fontFeatureSettings = "tnum"
                            setTextColor(ContextCompat.getColor(ctx, R.color.tile_partial_fg))
                            setPadding(0, dp(ctx, 1), 0, 0)
                        })
                    }
                    row.addView(cell)
                }
                gridWrap.addView(row)
            }
        }

        btnSave = UiHelpers.addPrimarySheetButton(ctx, content, "Save Deposits") {
            if (isSaving) return@addPrimarySheetButton
            val amt = when (val res = curMonthly.parseStrictPaise()) {
                is BillingEngine.CurrencyParseResult.Valid -> res.paise
                else -> { curMonthly.setError("Enter monthly amount"); curMonthly.editText.requestFocus(); return@addPrimarySheetButton }
            }
            if (amt <= 0L) { curMonthly.setError("Must be greater than zero"); return@addPrimarySheetButton }
            if (selectedMonths.isEmpty()) return@addPrimarySheetButton

            isSaving = true
            updateSummaryAndButton()
            val completed = cbCompleted.checkBox.isChecked
            val deduct = completed && cbDeduct.checkBox.isChecked
            val knownDate = optDateField.dateMillis
            val notes = etNotes.text.toString()
            scope.launch {
                val count = repo.recordBulkRdDeposits(
                    plan = plan,
                    year = selectedYear,
                    selectedMonths = selectedMonths.toList(),
                    monthlyAmountPaise = amt,
                    isCompleted = completed,
                    deductFromMonthlyBalance = deduct,
                    knownPaymentDateMillis = knownDate,
                    notes = notes
                )
                withContext(Dispatchers.Main) {
                    sheet.dismiss()
                    Toast.makeText(ctx, "Recorded $count contribution(s) for ${plan.name}", Toast.LENGTH_SHORT).show()
                    onSaved()
                }
            }
        }
        UiHelpers.setPrimaryButtonEnabled(btnSave, false)

        reloadGrid = {
            scope.launch {
                val txs = repo.getTransactionsForSavingsPlan(plan.id)
                val targetAmt = curMonthly.paiseOrZero().takeIf { it > 0L } ?: plan.monthlyTargetPaise
                slotsCache = FinanceEngine.evaluateRdYearMonthSlots(plan, txs, selectedYear, targetAmt)
                selectedMonths.removeAll { m -> slotsCache.find { it.month == m }?.isCompleted == true }
                withContext(Dispatchers.Main) {
                    renderMonthGrid()
                    updateSummaryAndButton()
                }
            }
        }

        curMonthly.editText.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) = reloadGrid()
        })

        reloadGrid()
        sheet.show()
    }

    /**
     * Unified Expense Categories Sheet (Sections 21 & 22):
     * Single screen for Personal & Business categories with icons, grouping, Add, Edit, Archive, Delete.
     */
    fun showUnifiedCategoriesSheet(
        ctx: Context,
        scope: CoroutineScope,
        repo: FinanceRepository,
        onChanged: () -> Unit
    ) {
        val (sheet, content, _) = UiHelpers.createExpandedBottomSheet(ctx, "Expense Categories")
        val etNew = UiHelpers.addLabeledInput(ctx, content, "New Category Name", "", hint = "e.g. Internet, Books")
        val selNewType = UiHelpers.addStyledSelector(ctx, content, "Group", listOf("Personal", "Business"), 0)
        val btnAdd = MaterialButton(ctx, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            text = "Add Category"
            icon = ContextCompat.getDrawable(ctx, R.drawable.ic_add)
            iconSize = dp(ctx, 16); iconPadding = dp(ctx, 6)
            iconTint = ContextCompat.getColorStateList(ctx, R.color.accent_link)
            isAllCaps = false; textSize = 13f
            setTextColor(ContextCompat.getColor(ctx, R.color.accent_link))
            strokeColor = ContextCompat.getColorStateList(ctx, R.color.border_default)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(ctx, 8); bottomMargin = dp(ctx, 10)
            }
        }
        content.addView(btnAdd)

        val listCol = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        content.addView(listCol)

        fun reload() {
            scope.launch {
                val all = repo.getAllExpenseCategories(includeArchived = true)
                val personal = all.filter { it.type == FinanceCategoryType.PERSONAL_EXPENSE }
                val business = all.filter { it.type == FinanceCategoryType.BUSINESS_EXPENSE }
                withContext(Dispatchers.Main) {
                    listCol.removeAllViews()
                    fun renderGroup(heading: String, list: List<FinanceCategoryEntity>) {
                        if (list.isEmpty()) return
                        listCol.addView(TextView(ctx).apply {
                            text = heading; textSize = 12f; setTypeface(null, Typeface.BOLD)
                            setTextColor(ContextCompat.getColor(ctx, R.color.text_muted))
                            setPadding(dp(ctx, 2), dp(ctx, 10), 0, dp(ctx, 4))
                        })
                        list.forEachIndexed { idx, cat ->
                            if (idx > 0) {
                                listCol.addView(View(ctx).apply {
                                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 1))
                                    setBackgroundColor(ContextCompat.getColor(ctx, R.color.divider_subtle))
                                })
                            }
                            val row = LinearLayout(ctx).apply {
                                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                                minimumHeight = dp(ctx, 48); setPadding(dp(ctx, 4), dp(ctx, 6), dp(ctx, 4), dp(ctx, 6))
                            }
                            row.addView(ImageView(ctx).apply {
                                setImageResource(FinanceIconMapper.iconForKey(cat.iconKey))
                                imageTintList = ContextCompat.getColorStateList(ctx, if (cat.isActive) R.color.text_secondary else R.color.text_muted)
                                layoutParams = LinearLayout.LayoutParams(dp(ctx, 18), dp(ctx, 18)).apply { marginEnd = dp(ctx, 10) }
                            })
                            row.addView(TextView(ctx).apply {
                                text = if (cat.isActive) cat.name else "${cat.name} (Archived)"
                                textSize = 14f
                                setTextColor(ContextCompat.getColor(ctx, if (cat.isActive) R.color.text_primary else R.color.text_muted))
                                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                            })

                            fun promptEdit() {
                                val (es, ec, _) = UiHelpers.createExpandedBottomSheet(ctx, "Edit Category")
                                val et = UiHelpers.addLabeledInput(ctx, ec, "Category Name", cat.name)
                                val selT = UiHelpers.addStyledSelector(ctx, ec, "Group", listOf("Personal", "Business"), if (cat.type == FinanceCategoryType.BUSINESS_EXPENSE) 1 else 0)
                                UiHelpers.addPrimarySheetButton(ctx, ec, "Save") {
                                    val nextType = if (selT.selectedIndex == 1) FinanceCategoryType.BUSINESS_EXPENSE else FinanceCategoryType.PERSONAL_EXPENSE
                                    scope.launch {
                                        val r1 = repo.renameCategory(cat, et.text.toString())
                                        if (r1.isFailure) {
                                            withContext(Dispatchers.Main) { et.error = r1.exceptionOrNull()?.message }
                                            return@launch
                                        }
                                        val r2 = repo.updateCategoryType(r1.getOrThrow(), nextType)
                                        withContext(Dispatchers.Main) {
                                            if (r2.isSuccess) { es.dismiss(); reload(); onChanged() }
                                            else Toast.makeText(ctx, r2.exceptionOrNull()?.message, Toast.LENGTH_LONG).show()
                                        }
                                    }
                                }
                                es.show()
                            }

                            fun openMenu() {
                                UiHelpers.showContextMenuSheet(
                                    ctx, cat.name, FinanceCategoryType.displayLabel(cat.type),
                                    listOf(
                                        ContextMenuAction(R.drawable.ic_edit, "Edit") { promptEdit() },
                                        ContextMenuAction(R.drawable.ic_archive, if (cat.isActive) "Archive" else "Restore") {
                                            scope.launch { repo.setCategoryActive(cat, !cat.isActive); reload(); withContext(Dispatchers.Main) { onChanged() } }
                                        },
                                        ContextMenuAction(R.drawable.ic_delete, "Delete (if unused)", destructive = true) {
                                            scope.launch {
                                                val del = repo.deleteCategoryIfUnused(cat)
                                                withContext(Dispatchers.Main) {
                                                    if (del.isSuccess) { reload(); onChanged() }
                                                    else Toast.makeText(ctx, del.exceptionOrNull()?.message, Toast.LENGTH_LONG).show()
                                                }
                                            }
                                        }
                                    )
                                )
                            }

                            row.setOnClickListener { promptEdit() }
                            row.setOnLongClickListener { openMenu(); true }
                            row.addView(ImageView(ctx).apply {
                                setImageResource(R.drawable.ic_more_vert)
                                imageTintList = ContextCompat.getColorStateList(ctx, R.color.text_muted)
                                setPadding(dp(ctx, 8), dp(ctx, 6), dp(ctx, 4), dp(ctx, 6))
                                layoutParams = LinearLayout.LayoutParams(dp(ctx, 34), dp(ctx, 34))
                                setOnClickListener { openMenu() }
                            })
                            listCol.addView(row)
                        }
                    }
                    renderGroup("Personal", personal)
                    renderGroup("Business", business)
                }
            }
        }

        btnAdd.setOnClickListener {
            val v = etNew.text.toString().trim()
            if (v.isEmpty()) { etNew.error = "Enter name"; return@setOnClickListener }
            val type = if (selNewType.selectedIndex == 1) FinanceCategoryType.BUSINESS_EXPENSE else FinanceCategoryType.PERSONAL_EXPENSE
            scope.launch {
                val res = repo.addCategory(type, v)
                withContext(Dispatchers.Main) {
                    if (res.isSuccess) { etNew.setText(""); reload(); onChanged() }
                    else etNew.error = res.exceptionOrNull()?.message
                }
            }
        }
        reload()
        sheet.show()
    }

    /**
     * Savings Plan Setup Sheet (Section 8 & 17):
     * Prevents accidental duplicate active plans with identical names, supports FD optional deduction flag.
     */
    fun showSavingsPlanSheet(
        ctx: Context,
        scope: CoroutineScope,
        repo: FinanceRepository,
        sym: String,
        existing: SavingsPlanEntity? = null,
        onSaved: () -> Unit
    ) {
        val (sheet, content, _) = UiHelpers.createExpandedBottomSheet(
            ctx, if (existing == null) "New Savings Plan" else "Edit Savings Plan"
        )
        val cal = Calendar.getInstance()
        var startYear = existing?.startYear ?: cal.get(Calendar.YEAR)
        var startMonth = existing?.startMonth ?: (cal.get(Calendar.MONTH) + 1)

        val baseTypes = mutableListOf(SavingsType.RD, SavingsType.FD, SavingsType.GENERAL_SAVINGS)
        if (existing != null && existing.savingsType !in baseTypes) baseTypes.add(existing.savingsType)
        val initTypeIdx = existing?.let { baseTypes.indexOf(it.savingsType).coerceAtLeast(0) } ?: 0

        val etName = UiHelpers.addLabeledInput(ctx, content, "Plan Name *", existing?.name ?: "Monthly RD", hint = "e.g. Monthly RD, SBI FD")

        val rdFieldsWrap = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        val rdStartMonthWrap = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        val fdFieldsWrap = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }

        val curMonthlyTarget = UiHelpers.addCurrencyInput(ctx, rdFieldsWrap, "Monthly Contribution", sym, existing?.monthlyTargetPaise ?: 300000L, "3000")
        lateinit var startMonthDrop: IconDropdownField
        startMonthDrop = addIconDropdownField(ctx, rdStartMonthWrap, "Starting Month", BillingEngine.periodLabel(startMonth, startYear), R.drawable.ic_calendar) {
            showInstantMonthYearPickerSheet(ctx, startMonth, startYear, "Starting Month") { m, y ->
                startMonth = m; startYear = y
                startMonthDrop.update(R.drawable.ic_calendar, BillingEngine.periodLabel(m, y))
            }
        }
        rdFieldsWrap.addView(rdStartMonthWrap)

        val curFdPrincipal = UiHelpers.addCurrencyInput(ctx, fdFieldsWrap, "Principal Amount *", sym, existing?.principalAmountPaise ?: 0L, "10000")
        val fdDateField = UiHelpers.addDatePickerField(ctx, fdFieldsWrap, "Deposit Date", existing?.startDateMillis ?: System.currentTimeMillis(), allowFuture = false, optional = false)
        var cbFdDeduct: CheckboxRowHandle? = null
        val cbFdRecordInitial: CheckboxRowHandle? = if (existing == null) {
            addAlignedCheckboxRow(
                ctx, fdFieldsWrap,
                "Record initial deposit now",
                "Optional — adds principal to confirmed savings immediately",
                initialChecked = false
            ) { checked ->
                cbFdDeduct?.setEnabledState(checked)
            }
        } else null
        cbFdDeduct = if (existing == null) {
            addAlignedCheckboxRow(
                ctx, fdFieldsWrap,
                "Deduct from monthly balance",
                "Uncheck if funded from existing savings",
                initialChecked = false
            ) {}.also { it.setEnabledState(false) }
        } else null

        fun applyTypeFieldVisibility(t: String) {
            val isFd = t == SavingsType.FD
            val isRd = t == SavingsType.RD
            rdFieldsWrap.visibility = if (isFd) View.GONE else View.VISIBLE
            rdStartMonthWrap.visibility = if (isRd) View.VISIBLE else View.GONE
            fdFieldsWrap.visibility = if (isFd) View.VISIBLE else View.GONE
        }

        val selType = UiHelpers.addStyledSelector(ctx, content, "Type", baseTypes.map { SavingsType.displayLabel(it) }, initTypeIdx) { pos ->
            val t = baseTypes[pos]
            applyTypeFieldVisibility(t)
            if (existing == null) {
                val cur = etName.text.toString().trim()
                if (cur.isEmpty() || cur in listOf("Monthly RD", "Fixed Deposit", "General Savings")) {
                    etName.setText(
                        when (t) {
                            SavingsType.FD -> "Fixed Deposit"
                            SavingsType.GENERAL_SAVINGS -> "General Savings"
                            else -> "Monthly RD"
                        }
                    )
                }
            }
        }
        content.addView(rdFieldsWrap)
        content.addView(fdFieldsWrap)
        applyTypeFieldVisibility(baseTypes[initTypeIdx])

        val extra = UiHelpers.addExpandableSection(ctx, content, "Additional details")
        val etBank = UiHelpers.addLabeledInput(ctx, extra, "Bank / Institution (optional)", existing?.institution.orEmpty(), hint = "e.g. Post Office, SBI")
        val etDuration = UiHelpers.addLabeledInput(ctx, extra, "Duration in Months (optional)", existing?.durationMonths?.toString().orEmpty(), InputType.TYPE_CLASS_NUMBER)
        val maturityDate = UiHelpers.addDatePickerField(ctx, extra, "Maturity Date (optional)", existing?.maturityDateMillis, allowFuture = true, optional = true)
        val etNotes = UiHelpers.addLabeledInput(ctx, extra, "Notes (optional)", existing?.notes.orEmpty(), imeAction = android.view.inputmethod.EditorInfo.IME_ACTION_DONE)

        var isSaving = false
        lateinit var btnSave: MaterialButton
        btnSave = UiHelpers.addPrimarySheetButton(ctx, content, if (existing == null) "Save Plan" else "Save Changes") {
            if (isSaving) return@addPrimarySheetButton
            val name = etName.text.toString().trim()
            if (name.isEmpty()) { etName.error = "Required"; etName.requestFocus(); return@addPrimarySheetButton }
            val sType = baseTypes[selType.selectedIndex]
            val isFd = sType == SavingsType.FD
            val monthlyTarget = if (isFd) 0L else curMonthlyTarget.paiseOrZero()
            val fdPrincipal = if (isFd) curFdPrincipal.paiseOrZero() else 0L
            if (isFd && fdPrincipal <= 0L) { curFdPrincipal.setError("Enter principal amount"); curFdPrincipal.editText.requestFocus(); return@addPrimarySheetButton }
            if (sType == SavingsType.RD && monthlyTarget <= 0L) { curMonthlyTarget.setError("Enter monthly contribution"); curMonthlyTarget.editText.requestFocus(); return@addPrimarySheetButton }

            isSaving = true
            UiHelpers.setPrimaryButtonEnabled(btnSave, false)
            scope.launch {
                val dup = repo.findDuplicateActiveSavingsPlan(name, sType, excludeId = existing?.id ?: 0L)
                if (dup != null) {
                    withContext(Dispatchers.Main) {
                        isSaving = false
                        UiHelpers.setPrimaryButtonEnabled(btnSave, true)
                        etName.error = "\"$name\" already exists — add deposits to it or use a distinct name"
                        etName.requestFocus()
                    }
                    return@launch
                }
                val startMs = if (isFd) fdDateField.dateMillis ?: System.currentTimeMillis()
                else Calendar.getInstance().apply { set(startYear, startMonth - 1, 1, 12, 0, 0) }.timeInMillis
                val (sy, sm) = FinanceEngine.periodOfMillis(startMs)

                val plan = (existing ?: SavingsPlanEntity(
                    name = name, savingsType = sType, startDateMillis = startMs, startYear = sy, startMonth = sm
                )).copy(
                    name = name, savingsType = sType, monthlyTargetPaise = monthlyTarget, principalAmountPaise = fdPrincipal,
                    startDateMillis = startMs, startYear = sy, startMonth = sm,
                    durationMonths = etDuration.text.toString().toIntOrNull()?.takeIf { it > 0 },
                    maturityDateMillis = maturityDate.dateMillis, institution = etBank.text.toString().trim(),
                    notes = etNotes.text.toString().trim()
                )
                val shouldRecordInitialFd = (existing == null && isFd && cbFdRecordInitial?.checkBox?.isChecked == true)
                repo.saveSavingsPlan(
                    plan,
                    recordInitialFdDeposit = shouldRecordInitialFd,
                    initialFdCompleted = true,
                    initialFdDeductFromMonth = shouldRecordInitialFd && cbFdDeduct?.checkBox?.isChecked == true
                )
                withContext(Dispatchers.Main) { sheet.dismiss(); onSaved() }
            }
        }
        sheet.show()
    }

    /**
     * Contextual Savings Withdrawal / Maturity Sheet.
     */
    fun showSavingsWithdrawalSheet(
        ctx: Context,
        scope: CoroutineScope,
        repo: FinanceRepository,
        sym: String,
        progress: SavingsPlanProgress,
        onSaved: () -> Unit
    ) {
        val plan = progress.plan
        val (sheet, content, _) = UiHelpers.createExpandedBottomSheet(ctx, "Withdraw / Close · ${plan.name}")
        val curPrincipal = UiHelpers.addCurrencyInput(ctx, content, "Principal Returned", sym, progress.netSavedBalancePaise, "0")
        val curInterest = UiHelpers.addCurrencyInput(ctx, content, "Interest Received (optional)", sym, 0L, "0")
        val dateField = UiHelpers.addDatePickerField(ctx, content, "Date", System.currentTimeMillis(), allowFuture = false, optional = false)
        val extra = UiHelpers.addExpandableSection(ctx, content, "Additional details")
        val curPenalty = UiHelpers.addCurrencyInput(ctx, extra, "Charges / Penalty (optional)", sym, 0L, "0")
        val cbComplete = addAlignedCheckboxRow(ctx, extra, "Mark plan as Completed", "", plan.savingsType == SavingsType.FD) {}
        val etNotes = UiHelpers.addLabeledInput(ctx, extra, "Notes (optional)", "", imeAction = android.view.inputmethod.EditorInfo.IME_ACTION_DONE)

        UiHelpers.addPrimarySheetButton(ctx, content, "Save") {
            val princ = curPrincipal.paiseOrZero()
            val intr = curInterest.paiseOrZero()
            val pen = curPenalty.paiseOrZero()
            if (princ <= 0L && intr <= 0L) { curPrincipal.setError("Enter amount"); return@addPrimarySheetButton }
            val dt = dateField.dateMillis ?: System.currentTimeMillis()
            scope.launch {
                repo.recordSavingsWithdrawalOrMaturity(plan, princ, intr, pen, dt, cbComplete.checkBox.isChecked, etNotes.text.toString())
                withContext(Dispatchers.Main) { sheet.dismiss(); onSaved() }
            }
        }
        sheet.show()
    }

    fun showOtherIncomeSheet(
        ctx: Context,
        scope: CoroutineScope,
        repo: FinanceRepository,
        sym: String,
        existing: FinanceTransactionEntity? = null,
        onSaved: () -> Unit
    ) {
        scope.launch {
            val cats = repo.getCategories(FinanceCategoryType.OTHER_INCOME)
            withContext(Dispatchers.Main) {
                val (sheet, content, _) = UiHelpers.createExpandedBottomSheet(
                    ctx, if (existing == null) "Add Additional Income" else "Edit Additional Income"
                )
                val curAmt = UiHelpers.addCurrencyInput(ctx, content, "Amount *", sym, existing?.amountPaise ?: 0L, "0")
                val catIdx = existing?.categoryId?.let { cid -> cats.indexOfFirst { it.id == cid }.coerceAtLeast(0) } ?: 0
                val selCat = UiHelpers.addStyledSelector(ctx, content, "Category", cats.map { it.name }, catIdx)
                val dateField = UiHelpers.addDatePickerField(ctx, content, "Date", existing?.transactionDateMillis ?: System.currentTimeMillis(), allowFuture = false, optional = false)
                val extra = UiHelpers.addExpandableSection(ctx, content, "Additional details", existing != null && (existing.merchant.isNotBlank() || existing.notes.isNotBlank()))
                val etSource = UiHelpers.addLabeledInput(ctx, extra, "Source (optional)", existing?.merchant.orEmpty())
                val etNotes = UiHelpers.addLabeledInput(ctx, extra, "Notes (optional)", existing?.notes.orEmpty(), imeAction = android.view.inputmethod.EditorInfo.IME_ACTION_DONE)

                UiHelpers.addPrimarySheetButton(ctx, content, "Save Income") {
                    val amt = curAmt.paiseOrZero()
                    if (amt <= 0L) { curAmt.setError("Enter valid amount"); return@addPrimarySheetButton }
                    val dt = dateField.dateMillis ?: System.currentTimeMillis()
                    val (ry, rm) = FinanceEngine.periodOfMillis(dt)
                    val chosen = cats.getOrNull(selCat.selectedIndex)
                    val src = etSource.text.toString().trim()
                    val tx = (existing ?: FinanceTransactionEntity(
                        transactionType = FinanceTxType.OTHER_INCOME, amountPaise = amt, transactionDateMillis = dt, reportingYear = ry, reportingMonth = rm
                    )).copy(
                        categoryId = chosen?.id, amountPaise = amt, transactionDateMillis = dt, reportingYear = ry, reportingMonth = rm,
                        title = src.ifBlank { chosen?.name ?: "Other Income" }, merchant = src, notes = etNotes.text.toString().trim()
                    )
                    scope.launch {
                        repo.saveTransaction(tx)
                        withContext(Dispatchers.Main) { sheet.dismiss(); onSaved() }
                    }
                }
                sheet.show()
                if (existing == null) curAmt.editText.requestFocus()
            }
        }
    }

    fun showConsolidatedExportSheet(
        ctx: Context,
        scope: CoroutineScope,
        repo: FinanceRepository,
        settings: AppSettingsEntity,
        selectedYear: Int,
        selectedMonth: Int
    ) {
        val (sheet, content, _) = UiHelpers.createExpandedBottomSheet(ctx, "Export Finance Report")
        val rangeWrap = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
        val now = System.currentTimeMillis()
        val thirtyDaysAgo = now - 30L * 24L * 3600L * 1000L
        val startF = UiHelpers.addDatePickerField(ctx, rangeWrap, "Start Date", thirtyDaysAgo, allowFuture = false, optional = false)
        val endF = UiHelpers.addDatePickerField(ctx, rangeWrap, "End Date", now, allowFuture = false, optional = false)

        val periodLabels = listOf(
            "Selected Month (${BillingEngine.periodLabel(selectedMonth, selectedYear)})",
            "Full Year ($selectedYear)",
            "Custom Date Range"
        )
        val selPeriod = UiHelpers.addStyledSelector(ctx, content, "Period", periodLabels, 0) { pos ->
            rangeWrap.visibility = if (pos == 2) View.VISIBLE else View.GONE
        }
        content.addView(rangeWrap)
        val selFormat = UiHelpers.addStyledSelector(ctx, content, "Format", listOf("PDF", "CSV"), 0)

        UiHelpers.addPrimarySheetButton(ctx, content, "Export Report") {
            val periodIdx = selPeriod.selectedIndex
            val isCsv = selFormat.selectedIndex == 1
            if (periodIdx == 2 && (endF.dateMillis ?: now) < (startF.dateMillis ?: thirtyDaysAgo)) {
                Toast.makeText(ctx, "End date must be on or after start date", Toast.LENGTH_SHORT).show()
                return@addPrimarySheetButton
            }
            sheet.dismiss()
            scope.launch {
                val gen = FinanceReportGenerator(ctx)
                val file = withContext(Dispatchers.IO) {
                    when (periodIdx) {
                        0 -> {
                            val data = repo.getMonthData(selectedYear, selectedMonth)
                            val rep = FinanceReportData("Personal Finance Report", BillingEngine.periodLabel(selectedMonth, selectedYear), data.summary, data.clientReceipts, data.transactions, data.categoriesById, data.savingsProgress)
                            if (isCsv) gen.exportFinanceCsv(rep, FinanceReportGenerator.buildMonthlyReportFilename(selectedMonth, selectedYear, "csv"))
                            else gen.generateMonthlyOrRangePdf(rep, settings, FinanceReportGenerator.buildMonthlyReportFilename(selectedMonth, selectedYear, "pdf"))
                        }
                        1 -> {
                            if (isCsv) {
                                val jan1 = Calendar.getInstance().apply { set(selectedYear, Calendar.JANUARY, 1, 0, 0, 0) }.timeInMillis
                                val dec31 = Calendar.getInstance().apply { set(selectedYear, Calendar.DECEMBER, 31, 23, 59, 59) }.timeInMillis
                                val rep = repo.getDateRangeReportData(jan1, dec31, "Personal Finance Report", "$selectedYear")
                                gen.exportFinanceCsv(rep, FinanceReportGenerator.buildYearlyReportFilename(selectedYear, "csv"))
                            } else {
                                val yearly = repo.getYearlySummary(selectedYear)
                                gen.generateYearlySummaryPdf(yearly, settings)
                            }
                        }
                        else -> {
                            val sMs = startF.dateMillis ?: thirtyDaysAgo
                            val eMs = endF.dateMillis ?: now
                            val rep = repo.getDateRangeReportData(sMs, eMs, "Personal Finance Report", "${UiHelpers.formatDate(sMs)} to ${UiHelpers.formatDate(eMs)}")
                            if (isCsv) gen.exportFinanceCsv(rep, "SK_WorkLedger_Finance_Range_${System.currentTimeMillis()}.csv")
                            else gen.generateMonthlyOrRangePdf(rep, settings, "SK_WorkLedger_Finance_Range_${System.currentTimeMillis()}.pdf")
                        }
                    }
                }
                withContext(Dispatchers.Main) {
                    gen.shareFile(file, if (isCsv) "text/csv" else "application/pdf", file.name)
                }
            }
        }
        sheet.show()
    }
}
