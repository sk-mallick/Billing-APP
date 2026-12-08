package com.codemastersk.workledger.ui

import android.app.DatePickerDialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.annotation.ColorRes
import androidx.annotation.DrawableRes
import androidx.core.content.ContextCompat
import androidx.core.widget.NestedScrollView
import com.codemastersk.workledger.R
import com.codemastersk.workledger.data.WorkLedgerRepository
import com.codemastersk.workledger.data.entity.*
import com.codemastersk.workledger.domain.BillingEngine
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

class SelectorField(
    val valueView: TextView,
    private val getIdx: () -> Int,
    private val setIdx: (Int) -> Unit
) {
    var selectedIndex: Int
        get() = getIdx()
        set(v) = setIdx(v)
}

class DateField(
    val container: View,
    private val getMillis: () -> Long?,
    private val setMillis: (Long?) -> Unit
) {
    var dateMillis: Long?
        get() = getMillis()
        set(v) = setMillis(v)
}

class SmartDropdownField(
    val valueView: TextView,
    private val getValue: () -> String,
    private val setValue: (String) -> Unit
) {
    var selectedValue: String
        get() = getValue()
        set(v) = setValue(v)
}

data class ContextMenuAction(
    val iconRes: Int,
    val label: String,
    val destructive: Boolean = false,
    val onClick: () -> Unit
)

class CurrencyInputField(
    val container: LinearLayout,
    val editText: EditText,
    private val errorView: TextView,
    private val ctx: Context
) {
    val rawText: String get() = editText.text?.toString().orEmpty()

    fun setError(message: String?) {
        if (message.isNullOrBlank()) {
            errorView.visibility = View.GONE
            errorView.text = ""
            container.background = ContextCompat.getDrawable(ctx, R.drawable.bg_input_box)
        } else {
            errorView.text = message
            errorView.visibility = View.VISIBLE
            container.background = ContextCompat.getDrawable(ctx, R.drawable.bg_input_box_error)
        }
    }

    fun parseStrictPaise(): BillingEngine.CurrencyParseResult =
        BillingEngine.parseStrictCurrencyPaise(rawText, allowNegative = false)

    fun paiseOrZero(): Long = BillingEngine.rupeesToPaise(rawText)
}

object UiHelpers {

    private val DISPLAY_DATE_FMT = SimpleDateFormat("dd MMM yyyy", Locale.US)

    // Muted, charcoal-compatible avatar tints (restrained, never garish)
    private val AVATAR_DARK_TINTS = intArrayOf(
        Color.parseColor("#1B263B"), // muted navy
        Color.parseColor("#1D2E28"), // muted forest
        Color.parseColor("#2A2236"), // muted plum
        Color.parseColor("#2E251B"), // muted bronze
        Color.parseColor("#1B2B30")  // muted teal
    )
    private val AVATAR_LIGHT_TINTS = intArrayOf(
        Color.parseColor("#DBEAFE"),
        Color.parseColor("#DCFCE7"),
        Color.parseColor("#EDE9FE"),
        Color.parseColor("#FEF3C7"),
        Color.parseColor("#CFFAFE")
    )

    fun formatDate(millis: Long?): String {
        if (millis == null || millis <= 0L) return ""
        return DISPLAY_DATE_FMT.format(Date(millis))
    }

    fun styleClientAvatar(tv: TextView, clientId: Long, initials: String, fallbackName: String = "") {
        val ctx = tv.context
        tv.text = initials.ifBlank { fallbackName.take(2).uppercase(Locale.US) }.ifBlank { "CL" }
        val isNight = (ctx.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        val palette = if (isNight) AVATAR_DARK_TINTS else AVATAR_LIGHT_TINTS
        val fill = palette[(kotlin.math.abs(clientId) % palette.size).toInt()]
        val bg = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(fill)
            setStroke(dp(ctx, 1), ContextCompat.getColor(ctx, R.color.border_default))
        }
        tv.background = bg
        tv.setTextColor(ContextCompat.getColor(ctx, R.color.text_primary))
    }

    @ColorRes
    fun statusTextColorRes(status: String): Int = when (status) {
        BillStatus.PAID -> R.color.status_paid
        BillStatus.PARTIALLY_PAID -> R.color.status_partial
        BillStatus.UNPAID -> R.color.status_unpaid
        BillStatus.DRAFT -> R.color.status_draft
        else -> R.color.status_neutral
    }

    fun styleStatusBadge(tv: TextView, status: String) {
        val ctx = tv.context
        val (textColor, bgColor) = when (status) {
            BillStatus.PAID -> R.color.status_paid to R.color.status_paid_bg
            BillStatus.PARTIALLY_PAID -> R.color.status_partial to R.color.status_partial_bg
            BillStatus.UNPAID -> R.color.status_unpaid to R.color.status_unpaid_bg
            BillStatus.DRAFT -> R.color.status_draft to R.color.status_draft_bg
            else -> R.color.status_neutral to R.color.status_neutral_bg
        }
        tv.text = BillStatus.displayLabel(status)
        tv.setTextColor(ContextCompat.getColor(ctx, textColor))
        val bg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 100f * ctx.resources.displayMetrics.density
            setColor(ContextCompat.getColor(ctx, bgColor))
        }
        tv.background = bg
    }

    @DrawableRes
    fun iconForService(name: String, billingType: String): Int {
        val n = name.lowercase(Locale.US)
        return when {
            n.contains("teacher portal") -> R.drawable.ic_teach
            n.contains("student portal") -> R.drawable.ic_grad
            n.contains("working hour") || billingType == BillingType.HOURLY -> R.drawable.ic_clock
            n.contains("website maintenance") -> R.drawable.ic_globe
            n.contains("module") || n.contains("feature") || n.contains("dev") || n.contains("website") -> R.drawable.ic_code
            n.contains("question update") -> R.drawable.ic_edit
            n.contains("question typing") || billingType == BillingType.PER_QUESTION -> R.drawable.ic_keyboard
            n.contains("pdf") -> R.drawable.ic_pdf
            n.contains("word") -> R.drawable.ic_bills
            n.contains("ai video") -> R.drawable.ic_sparkles
            n.contains("video") || n.contains("reel") || billingType == BillingType.PER_VIDEO -> R.drawable.ic_video
            n.contains("poster") || n.contains("animat") || n.contains("design") || billingType == BillingType.PER_DESIGN -> R.drawable.ic_design
            n.contains("social") -> R.drawable.ic_share
            n.contains("image") || billingType == BillingType.PER_IMAGE -> R.drawable.ic_image
            n.contains("package") || billingType == BillingType.MONTHLY_PACKAGE -> R.drawable.ic_package
            n.contains("purchase") || n.contains("expense") -> R.drawable.ic_bag
            else -> R.drawable.ic_briefcase
        }
    }

    /**
     * Reusable, properly aligned checkbox selection row.
     * Prevents text from wrapping below the checkbox and avoids double-toggle bugs.
     */
    fun addSelectableCheckboxRow(
        ctx: Context,
        parent: LinearLayout,
        label: String,
        subtitle: String = "",
        trailingText: String = "",
        initialChecked: Boolean = false,
        onCheckedChanged: ((Boolean) -> Unit)? = null
    ): CheckBox {
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(ctx, 48)
            setPadding(0, dp(ctx, 6), 0, dp(ctx, 6))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        val cb = CheckBox(ctx).apply {
            isChecked = initialChecked
            isClickable = false
            isFocusable = false
            buttonTintList = android.content.res.ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                intArrayOf(
                    ContextCompat.getColor(ctx, R.color.accent_primary),
                    ContextCompat.getColor(ctx, R.color.text_muted)
                )
            )
            minWidth = 0
            minimumWidth = 0
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginEnd = dp(ctx, 8)
            }
        }
        val textCol = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        textCol.addView(TextView(ctx).apply {
            text = label
            textSize = 14f
            setTextColor(ContextCompat.getColor(ctx, R.color.text_primary))
        })
        if (subtitle.isNotBlank()) {
            textCol.addView(TextView(ctx).apply {
                text = subtitle
                textSize = 12f
                setTextColor(ContextCompat.getColor(ctx, R.color.text_secondary))
            })
        }
        row.addView(cb)
        row.addView(textCol)
        if (trailingText.isNotBlank()) {
            row.addView(TextView(ctx).apply {
                text = trailingText
                textSize = 13.5f
                setTypeface(null, android.graphics.Typeface.BOLD)
                setTextColor(ContextCompat.getColor(ctx, R.color.text_primary))
                setPadding(dp(ctx, 8), 0, 0, 0)
            })
        }
        row.setOnClickListener {
            cb.isChecked = !cb.isChecked
            onCheckedChanged?.invoke(cb.isChecked)
        }
        parent.addView(row)
        return cb
    }

    fun formatShortUnit(unit: String): String = when (unit.lowercase(Locale.US)) {
        "question", "questions" -> "qn"
        "hour", "hours" -> "hr"
        "page", "pages" -> "pg"
        "month", "months" -> "mo"
        else -> unit
    }

    fun dp(ctx: Context, v: Int): Int = (v * ctx.resources.displayMetrics.density).toInt()

    fun makeDialogFormContainer(ctx: Context): LinearLayout = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        val p = dp(ctx, 20)
        setPadding(p, dp(ctx, 8), p, dp(ctx, 16))
    }

    fun createExpandedBottomSheet(ctx: Context, title: String): Triple<BottomSheetDialog, LinearLayout, NestedScrollView> {
        val dialog = BottomSheetDialog(ctx, R.style.ThemeOverlay_App_BottomSheetDialog)
        val basePadH = dp(ctx, 16)
        val basePadTop = dp(ctx, 12)
        val basePadBottom = dp(ctx, 20)
        val wrapper = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(basePadH, basePadTop, basePadH, basePadBottom)
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        val handle = View(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(dp(ctx, 36), dp(ctx, 4)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                bottomMargin = dp(ctx, 14)
            }
            background = GradientDrawable().apply {
                cornerRadius = dp(ctx, 4).toFloat()
                setColor(ContextCompat.getColor(ctx, R.color.border_default))
            }
        }
        val tvTitle = TextView(ctx).apply {
            text = title
            textSize = 18f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setTextColor(ContextCompat.getColor(ctx, R.color.text_primary))
            setPadding(0, 0, 0, dp(ctx, 8))
        }
        val scroll = NestedScrollView(ctx).apply {
            isFillViewport = false
            isSmoothScrollingEnabled = true
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        val content = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        scroll.addView(content)
        wrapper.addView(handle)
        wrapper.addView(tvTitle)
        wrapper.addView(scroll)
        dialog.setContentView(wrapper)
        dialog.setOnShowListener {
            dialog.behavior.isFitToContents = true
            dialog.behavior.state = BottomSheetBehavior.STATE_EXPANDED
            dialog.behavior.skipCollapsed = true

            // Single-source-of-truth IME & system bar inset handling on the transparent
            // CoordinatorLayout host (never pads inside the dark sheet, never double-counts).
            val coord = dialog.findViewById<View>(com.google.android.material.R.id.coordinator)
            if (coord != null) {
                androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(coord) { v, insets ->
                    val sys = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars())
                    val ime = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.ime())
                    val bottomInset = maxOf(sys.bottom, ime.bottom)
                    v.setPadding(sys.left, sys.top, sys.right, bottomInset)
                    dialog.behavior.state = BottomSheetBehavior.STATE_EXPANDED
                    androidx.core.view.WindowInsetsCompat.CONSUMED
                }
                androidx.core.view.ViewCompat.requestApplyInsets(coord)
            }
        }
        return Triple(dialog, content, scroll)
    }

    /**
     * Compact native contextual action sheet (triggered by long press or accessible menu).
     */
    fun showContextMenuSheet(
        ctx: Context,
        title: String,
        subtitle: String = "",
        actions: List<ContextMenuAction>
    ) {
        if (actions.isEmpty()) return
        val (sheet, content, _) = createExpandedBottomSheet(ctx, title)
        if (subtitle.isNotBlank()) {
            content.addView(TextView(ctx).apply {
                text = subtitle
                textSize = 12.5f
                setTextColor(ContextCompat.getColor(ctx, R.color.text_secondary))
                setPadding(0, 0, 0, dp(ctx, 10))
            })
        }
        actions.forEachIndexed { idx, act ->
            if (idx > 0) {
                content.addView(View(ctx).apply {
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 1))
                    setBackgroundColor(ContextCompat.getColor(ctx, R.color.divider_subtle))
                })
            }
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(ctx, 50)
                setPadding(dp(ctx, 2), dp(ctx, 10), dp(ctx, 2), dp(ctx, 10))
                setOnClickListener {
                    sheet.dismiss()
                    act.onClick()
                }
            }
            val tintColor = ContextCompat.getColor(
                ctx, if (act.destructive) R.color.accent_error_text else R.color.text_secondary
            )
            val textColor = ContextCompat.getColor(
                ctx, if (act.destructive) R.color.accent_error_text else R.color.text_primary
            )
            row.addView(ImageView(ctx).apply {
                setImageResource(act.iconRes)
                imageTintList = android.content.res.ColorStateList.valueOf(tintColor)
                layoutParams = LinearLayout.LayoutParams(dp(ctx, 20), dp(ctx, 20))
            })
            row.addView(TextView(ctx).apply {
                text = act.label
                textSize = 15f
                setTextColor(textColor)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginStart = dp(ctx, 14)
                }
            })
            content.addView(row)
        }
        sheet.show()
    }

    /**
     * Attaches standard Android long-press with subtle native haptic feedback.
     * Returns true so single-tap never fires after a long press.
     */
    fun attachLongPressMenu(
        view: View,
        ctx: Context,
        title: String,
        subtitle: String = "",
        actionsProvider: () -> List<ContextMenuAction>
    ) {
        view.isLongClickable = true
        view.setOnLongClickListener { v ->
            val actions = actionsProvider()
            if (actions.isEmpty()) return@setOnLongClickListener false
            v.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
            showContextMenuSheet(ctx, title, subtitle, actions)
            true
        }
    }

    private fun hideSoftKeyboard(view: View) {
        val imm = view.context.getSystemService(Context.INPUT_METHOD_SERVICE) as? android.view.inputmethod.InputMethodManager
        imm?.hideSoftInputFromWindow(view.windowToken, 0)
        view.clearFocus()
    }

    private fun attachScrollIntoViewOnFocus(targetView: View, focusSource: EditText) {
        focusSource.setOnFocusChangeListener { _, hasFocus ->
            if (targetView !== focusSource) {
                targetView.isActivated = hasFocus
            }
            if (hasFocus) {
                targetView.postDelayed({
                    var p = targetView.parent
                    while (p != null && p !is NestedScrollView) {
                        p = p.parent
                    }
                    if (p is NestedScrollView) {
                        val rect = android.graphics.Rect(0, 0, targetView.width, targetView.height + dp(targetView.context, 32))
                        targetView.requestRectangleOnScreen(rect, false)
                    }
                }, 180L)
            }
        }
    }

    /**
     * InputFilter for monetary fields:
     * Strips pasted commas / ₹ / whitespace, rejects invalid chars & negatives,
     * allows intermediate states ("", ".", "0."), enforces max 1 decimal point and max 2 decimal places.
     */
    fun createCurrencyInputFilter(): android.text.InputFilter {
        return android.text.InputFilter { source, start, end, dest, dstart, dend ->
            val rawInsert = source.subSequence(start, end).toString()
            if (rawInsert.isEmpty()) return@InputFilter null // deletion always allowed
            val sanitized = rawInsert.replace(",", "").replace("₹", "").replace(" ", "")
            val candidate = StringBuilder(dest).replace(dstart, dend, sanitized).toString()
            if (candidate.isEmpty()) return@InputFilter ""
            if (!Regex("^\\d*(\\.\\d{0,2})?$").matches(candidate)) {
                return@InputFilter ""
            }
            if (sanitized != rawInsert) sanitized else null
        }
    }

    fun addLabeledInput(
        ctx: Context,
        parent: LinearLayout,
        label: String,
        initial: String = "",
        inputType: Int = InputType.TYPE_CLASS_TEXT,
        hint: String = "",
        imeAction: Int = android.view.inputmethod.EditorInfo.IME_ACTION_NEXT
    ): EditText {
        val tv = TextView(ctx).apply {
            text = label
            textSize = 12.5f
            setTextColor(ContextCompat.getColor(ctx, R.color.text_secondary))
            setPadding(0, dp(ctx, 10), 0, dp(ctx, 4))
        }
        val isMultiLine = (inputType and InputType.TYPE_TEXT_FLAG_MULTI_LINE) != 0
        val et = EditText(ctx).apply {
            setText(initial)
            this.hint = hint
            this.inputType = inputType
            isSingleLine = !isMultiLine
            imeOptions = if (isMultiLine) android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI
            else imeAction or android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI
            textSize = 15f
            minHeight = dp(ctx, 48)
            setTextColor(ContextCompat.getColor(ctx, R.color.text_primary))
            setHintTextColor(ContextCompat.getColor(ctx, R.color.text_placeholder))
            background = ContextCompat.getDrawable(ctx, R.drawable.bg_input_box)
            val padH = dp(ctx, 12)
            val padV = dp(ctx, 10)
            setPadding(padH, padV, padH, padV)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            setOnEditorActionListener { v, actionId, _ ->
                if (actionId == android.view.inputmethod.EditorInfo.IME_ACTION_DONE) {
                    hideSoftKeyboard(v)
                    true
                } else false
            }
        }
        attachScrollIntoViewOnFocus(et, et)
        parent.addView(tv)
        parent.addView(et)
        return et
    }

    /**
     * Dedicated Monetary Input Component:
     * - Clean separate ₹ prefix (never mixed into editable numeric text).
     * - Numeric decimal keyboard with strict 2-decimal paste-safe filter.
     * - Synced blue focus border & clear inline validation error below the field.
     */
    fun addCurrencyInput(
        ctx: Context,
        parent: LinearLayout,
        label: String,
        currencySymbol: String = "₹",
        initialPaise: Long = 0L,
        hint: String = "0.00",
        imeAction: Int = android.view.inputmethod.EditorInfo.IME_ACTION_DONE
    ): CurrencyInputField {
        val tv = TextView(ctx).apply {
            text = label
            textSize = 12.5f
            setTextColor(ContextCompat.getColor(ctx, R.color.text_secondary))
            setPadding(0, dp(ctx, 10), 0, dp(ctx, 4))
        }
        val box = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(ctx, 48)
            background = ContextCompat.getDrawable(ctx, R.drawable.bg_input_box)
            setPadding(dp(ctx, 12), 0, dp(ctx, 12), 0)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        val tvPrefix = TextView(ctx).apply {
            text = currencySymbol
            textSize = 15.5f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setTextColor(ContextCompat.getColor(ctx, R.color.text_secondary))
            setPadding(0, 0, dp(ctx, 8), 0)
        }
        val et = EditText(ctx).apply {
            if (initialPaise > 0L) setText(BillingEngine.paiseToRupeesString(initialPaise))
            this.hint = hint
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            isSingleLine = true
            imeOptions = imeAction or android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI
            filters = arrayOf(createCurrencyInputFilter())
            textSize = 15.5f
            minHeight = dp(ctx, 48)
            background = null
            setTextColor(ContextCompat.getColor(ctx, R.color.text_primary))
            setHintTextColor(ContextCompat.getColor(ctx, R.color.text_placeholder))
            setPadding(0, dp(ctx, 10), 0, dp(ctx, 10))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setOnEditorActionListener { v, actionId, _ ->
                if (actionId == android.view.inputmethod.EditorInfo.IME_ACTION_DONE) {
                    hideSoftKeyboard(v)
                    true
                } else false
            }
        }
        val tvErr = TextView(ctx).apply {
            textSize = 12f
            setTextColor(ContextCompat.getColor(ctx, R.color.accent_error_text))
            setPadding(dp(ctx, 2), dp(ctx, 4), 0, 0)
            visibility = View.GONE
        }
        box.addView(tvPrefix)
        box.addView(et)
        box.setOnClickListener {
            et.requestFocus()
            val imm = ctx.getSystemService(Context.INPUT_METHOD_SERVICE) as? android.view.inputmethod.InputMethodManager
            imm?.showSoftInput(et, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT)
        }
        attachScrollIntoViewOnFocus(box, et)
        val field = CurrencyInputField(box, et, tvErr, ctx)
        et.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) {
                if (tvErr.visibility == View.VISIBLE) field.setError(null)
            }
        })
        parent.addView(tv)
        parent.addView(box)
        parent.addView(tvErr)
        return field
    }

    /**
     * Professionally styled dark-surface selection control replacing raw Android Spinner.
     * Opens a clean Material Modal Bottom Sheet with 48dp rows, subtle dividers, and a blue checkmark.
     */
    fun addStyledSelector(
        ctx: Context,
        parent: LinearLayout,
        label: String,
        items: List<String>,
        selectedIndex: Int = 0,
        enabled: Boolean = true,
        onSelected: ((Int) -> Unit)? = null
    ): SelectorField {
        var currentIdx = selectedIndex.coerceIn(0, maxOf(0, items.size - 1))

        val tvLabel = TextView(ctx).apply {
            text = label
            textSize = 12.5f
            setTextColor(ContextCompat.getColor(ctx, R.color.text_secondary))
            setPadding(0, dp(ctx, 10), 0, dp(ctx, 4))
        }
        val box = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(ctx, 48)
            background = ContextCompat.getDrawable(ctx, R.drawable.bg_box_outline)
            setPadding(dp(ctx, 12), dp(ctx, 8), dp(ctx, 10), dp(ctx, 8))
            alpha = if (enabled) 1f else 0.65f
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        val tvValue = TextView(ctx).apply {
            text = items.getOrElse(currentIdx) { "" }
            textSize = 14.5f
            setTextColor(ContextCompat.getColor(ctx, R.color.text_primary))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val arrow = ImageView(ctx).apply {
            setImageResource(R.drawable.ic_chevron_down)
            imageTintList = ContextCompat.getColorStateList(ctx, R.color.text_secondary)
            layoutParams = LinearLayout.LayoutParams(dp(ctx, 22), dp(ctx, 22)).apply {
                marginStart = dp(ctx, 6)
            }
        }
        box.addView(tvValue)
        box.addView(arrow)

        if (enabled) {
            box.setOnClickListener {
                showSelectionSheet(ctx, label, items, currentIdx) { idx ->
                    currentIdx = idx
                    tvValue.text = items.getOrElse(idx) { "" }
                    onSelected?.invoke(idx)
                }
            }
        }

        parent.addView(tvLabel)
        parent.addView(box)

        return SelectorField(
            valueView = tvValue,
            getIdx = { currentIdx },
            setIdx = { idx ->
                if (idx in items.indices) {
                    currentIdx = idx
                    tvValue.text = items[idx]
                }
            }
        )
    }

    fun showSelectionSheet(
        ctx: Context,
        title: String,
        items: List<String>,
        selectedIndex: Int,
        onPicked: (Int) -> Unit
    ) {
        val (sheet, content, _) = createExpandedBottomSheet(ctx, title)
        items.forEachIndexed { idx, label ->
            if (idx > 0) {
                content.addView(View(ctx).apply {
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 1))
                    setBackgroundColor(ContextCompat.getColor(ctx, R.color.divider_subtle))
                })
            }
            val isSelected = idx == selectedIndex
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(ctx, 50)
                setPadding(dp(ctx, 10), dp(ctx, 10), dp(ctx, 10), dp(ctx, 10))
                if (isSelected) {
                    background = GradientDrawable().apply {
                        cornerRadius = dp(ctx, 8).toFloat()
                        setColor(ContextCompat.getColor(ctx, R.color.bg_elevated))
                    }
                }
                setOnClickListener {
                    sheet.dismiss()
                    onPicked(idx)
                }
            }
            row.addView(TextView(ctx).apply {
                text = label
                textSize = 14.5f
                setTypeface(null, if (isSelected) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
                setTextColor(ContextCompat.getColor(ctx, if (isSelected) R.color.accent_link else R.color.text_primary))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            if (isSelected) {
                row.addView(ImageView(ctx).apply {
                    setImageResource(R.drawable.ic_check)
                    imageTintList = ContextCompat.getColorStateList(ctx, R.color.accent_link)
                    layoutParams = LinearLayout.LayoutParams(dp(ctx, 20), dp(ctx, 20))
                })
            }
            content.addView(row)
        }
        sheet.show()
    }

    /**
     * Reusable Smart Dropdown backed by Room MasterDropdownOptionEntity.
     * Supports selecting saved values OR "+ Add New..." inline with duplicate validation.
     */
    fun addSmartDropdown(
        ctx: Context,
        scope: CoroutineScope,
        repo: WorkLedgerRepository,
        parent: LinearLayout,
        label: String,
        groupKey: String,
        initialValue: String = "",
        parentValueProvider: (() -> String)? = null,
        placeholder: String = "Select...",
        onChanged: ((String) -> Unit)? = null
    ): SmartDropdownField {
        var currentVal = initialValue.trim()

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
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        val tvVal = TextView(ctx).apply {
            textSize = 14.5f
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        fun renderVal() {
            if (currentVal.isNotEmpty()) {
                tvVal.text = currentVal
                tvVal.setTextColor(ContextCompat.getColor(ctx, R.color.text_primary))
            } else {
                tvVal.text = placeholder
                tvVal.setTextColor(ContextCompat.getColor(ctx, R.color.text_placeholder))
            }
        }
        renderVal()

        box.addView(tvVal)
        box.addView(ImageView(ctx).apply {
            setImageResource(R.drawable.ic_chevron_down)
            imageTintList = ContextCompat.getColorStateList(ctx, R.color.text_secondary)
            layoutParams = LinearLayout.LayoutParams(dp(ctx, 22), dp(ctx, 22)).apply {
                marginStart = dp(ctx, 6)
            }
        })

        box.setOnClickListener {
            val parentKey = parentValueProvider?.invoke()?.trim().orEmpty()
            scope.launch {
                val opts = if (parentValueProvider != null && parentKey.isNotEmpty()) {
                    val scoped = repo.getDropdownOptions(groupKey, parentKey)
                    if (scoped.isNotEmpty()) scoped else repo.getDropdownOptions(groupKey)
                } else {
                    repo.getDropdownOptions(groupKey)
                }
                val labels = opts.map { it.label }.distinct()
                val displayList = labels + "+ Add New..."
                val selIdx = labels.indexOfFirst { it.equals(currentVal, ignoreCase = true) }

                withContext(Dispatchers.Main) {
                    showSelectionSheet(ctx, label, displayList, selIdx) { idx ->
                        if (idx == displayList.lastIndex) {
                            // Prompt compact Add New dialog
                            val dlgBox = makeDialogFormContainer(ctx)
                            val etNew = addLabeledInput(ctx, dlgBox, "New $label", hint = "Enter value")
                            com.google.android.material.dialog.MaterialAlertDialogBuilder(ctx)
                                .setTitle("Add New $label")
                                .setView(dlgBox)
                                .setNegativeButton("Cancel", null)
                                .setPositiveButton("Save") { _, _ ->
                                    val newVal = etNew.text.toString().trim()
                                    if (newVal.isEmpty()) return@setPositiveButton
                                    scope.launch {
                                        val res = repo.addDropdownOption(groupKey, newVal, parentKey)
                                        withContext(Dispatchers.Main) {
                                            res.onSuccess { saved ->
                                                currentVal = saved.label
                                                renderVal()
                                                onChanged?.invoke(currentVal)
                                            }.onFailure { err ->
                                                Toast.makeText(ctx, err.message ?: "Already exists", Toast.LENGTH_SHORT).show()
                                                currentVal = newVal
                                                renderVal()
                                                onChanged?.invoke(currentVal)
                                            }
                                        }
                                    }
                                }
                                .show()
                        } else {
                            currentVal = labels[idx]
                            renderVal()
                            onChanged?.invoke(currentVal)
                        }
                    }
                }
            }
        }

        parent.addView(box)
        return SmartDropdownField(tvVal, { currentVal }, { v -> currentVal = v.trim(); renderVal() })
    }

    /**
     * Compact 3x4 Month/Year Grid Picker Sheet:
     * Year stepper above, 3-col x 4-row Jan..Dec grid with blue selected highlight, single Apply button.
     */
    fun showMonthYearPickerSheet(
        ctx: Context,
        initialMonth: Int,
        initialYear: Int,
        title: String = "Select Billing Period",
        onSelected: (month: Int, year: Int) -> Unit
    ) {
        var pickedMonth = initialMonth.coerceIn(1, 12)
        var pickedYear = initialYear

        val (sheet, content, _) = createExpandedBottomSheet(ctx, title)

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
            setTypeface(null, android.graphics.Typeface.BOLD)
            setTextColor(ContextCompat.getColor(ctx, R.color.text_primary))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val btnPrevY = ImageButton(ctx).apply {
            setImageResource(R.drawable.ic_chevron_right)
            rotation = 180f
            background = null
            imageTintList = ContextCompat.getColorStateList(ctx, R.color.text_secondary)
            contentDescription = "Previous year"
            layoutParams = LinearLayout.LayoutParams(dp(ctx, 44), dp(ctx, 44))
            setOnClickListener { pickedYear--; tvYear.text = pickedYear.toString() }
        }
        val btnNextY = ImageButton(ctx).apply {
            setImageResource(R.drawable.ic_chevron_right)
            background = null
            imageTintList = ContextCompat.getColorStateList(ctx, R.color.text_secondary)
            contentDescription = "Next year"
            layoutParams = LinearLayout.LayoutParams(dp(ctx, 44), dp(ctx, 44))
            setOnClickListener { pickedYear++; tvYear.text = pickedYear.toString() }
        }
        yearRow.addView(btnPrevY)
        yearRow.addView(tvYear)
        yearRow.addView(btnNextY)
        content.addView(yearRow)

        // 3 columns x 4 rows month grid
        val monthButtons = mutableListOf<TextView>()
        fun styleMonthButtons() {
            monthButtons.forEachIndexed { idx, btn ->
                val isSel = (idx + 1) == pickedMonth
                val bg = GradientDrawable().apply {
                    cornerRadius = dp(ctx, 10).toFloat()
                    if (isSel) {
                        setColor(ContextCompat.getColor(ctx, R.color.accent_primary))
                    } else {
                        setColor(ContextCompat.getColor(ctx, R.color.bg_input))
                        setStroke(dp(ctx, 1), ContextCompat.getColor(ctx, R.color.border_default))
                    }
                }
                btn.background = bg
                btn.setTextColor(
                    ContextCompat.getColor(ctx, if (isSel) R.color.accent_on_primary else R.color.text_primary)
                )
                btn.setTypeface(null, if (isSel) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
            }
        }

        for (r in 0 until 4) {
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = dp(ctx, 8)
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
                        pickedMonth = monthNum
                        styleMonthButtons()
                    }
                }
                monthButtons.add(cell)
                row.addView(cell)
            }
            content.addView(row)
        }
        styleMonthButtons()

        addPrimarySheetButton(ctx, content, "Apply") {
            sheet.dismiss()
            onSelected(pickedMonth, pickedYear)
        }
        sheet.show()
    }



    /**
     * Native Date Picker field formatted as "08 Dec 2026".
     * Supports past dates, blocks accidental future dates when allowFuture = false, and optional clear.
     */
    fun addDatePickerField(
        ctx: Context,
        parent: LinearLayout,
        label: String,
        initialMillis: Long?,
        allowFuture: Boolean = false,
        optional: Boolean = true,
        onChanged: ((Long?) -> Unit)? = null
    ): DateField {
        var currentMillis: Long? = initialMillis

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
            setPadding(dp(ctx, 12), 0, dp(ctx, 8), 0)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        val icon = ImageView(ctx).apply {
            setImageResource(R.drawable.ic_calendar)
            imageTintList = ContextCompat.getColorStateList(ctx, R.color.text_secondary)
            layoutParams = LinearLayout.LayoutParams(dp(ctx, 18), dp(ctx, 18))
        }
        val tvDate = TextView(ctx).apply {
            textSize = 14f
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(ctx, 10)
            }
        }
        val btnClear = TextView(ctx).apply {
            text = "×"
            textSize = 18f
            gravity = Gravity.CENTER
            setTextColor(ContextCompat.getColor(ctx, R.color.text_muted))
            layoutParams = LinearLayout.LayoutParams(dp(ctx, 36), dp(ctx, 36))
        }

        fun updateDisplay() {
            if (currentMillis != null && currentMillis!! > 0L) {
                tvDate.text = formatDate(currentMillis)
                tvDate.setTextColor(ContextCompat.getColor(ctx, R.color.text_primary))
                btnClear.visibility = if (optional) View.VISIBLE else View.GONE
            } else {
                tvDate.text = "Not set"
                tvDate.setTextColor(ContextCompat.getColor(ctx, R.color.text_placeholder))
                btnClear.visibility = View.GONE
            }
        }
        updateDisplay()

        btnClear.setOnClickListener {
            currentMillis = null
            updateDisplay()
            onChanged?.invoke(null)
        }

        box.setOnClickListener {
            val cal = Calendar.getInstance().apply {
                if (currentMillis != null && currentMillis!! > 0L) timeInMillis = currentMillis!!
            }
            val dlg = DatePickerDialog(ctx, { _, y, m, d ->
                val picked = Calendar.getInstance().apply {
                    set(y, m, d, 12, 0, 0)
                    set(Calendar.MILLISECOND, 0)
                }.timeInMillis
                currentMillis = picked
                updateDisplay()
                onChanged?.invoke(picked)
            }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH))
            if (!allowFuture) {
                dlg.datePicker.maxDate = System.currentTimeMillis()
            }
            dlg.show()
        }

        box.addView(icon)
        box.addView(tvDate)
        box.addView(btnClear)
        parent.addView(box)

        return DateField(box, { currentMillis }, { v -> currentMillis = v; updateDisplay() })
    }

    fun addExpandableSection(
        ctx: Context,
        parent: LinearLayout,
        label: String,
        hasExistingData: Boolean = false
    ): LinearLayout {
        val collapsedText = if (hasExistingData) "+ $label  •  added" else "+ $label"
        val toggle = TextView(ctx).apply {
            text = collapsedText
            textSize = 13f
            setTextColor(ContextCompat.getColor(ctx, R.color.accent_link))
            setPadding(0, dp(ctx, 14), 0, dp(ctx, 6))
        }
        val section = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }
        toggle.setOnClickListener {
            val showing = section.visibility == View.VISIBLE
            section.visibility = if (showing) View.GONE else View.VISIBLE
            toggle.text = if (showing) collapsedText else "− Hide $label"
        }
        parent.addView(toggle)
        parent.addView(section)
        return section
    }

    fun setPrimaryButtonEnabled(btn: MaterialButton, enabled: Boolean) {
        btn.isEnabled = enabled
        btn.alpha = if (enabled) 1f else 0.45f
    }

    fun addPrimarySheetButton(ctx: Context, parent: LinearLayout, text: String, onClick: () -> Unit): MaterialButton {
        var lastClickAt = 0L
        val btn = MaterialButton(ctx).apply {
            this.text = text
            isAllCaps = false
            textSize = 14.5f
            minHeight = dp(ctx, 48)
            cornerRadius = dp(ctx, 10)
            setTextColor(ContextCompat.getColor(ctx, R.color.accent_on_primary))
            setBackgroundColor(ContextCompat.getColor(ctx, R.color.accent_primary))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(ctx, 18) }
            setOnClickListener {
                val now = android.os.SystemClock.elapsedRealtime()
                if (now - lastClickAt < 600L) return@setOnClickListener
                lastClickAt = now
                onClick()
            }
        }
        parent.addView(btn)
        return btn
    }

    fun showCreateBillDialog(
        ctx: Context,
        scope: CoroutineScope,
        repo: WorkLedgerRepository,
        defaultMonth: Int,
        defaultYear: Int,
        preselectedClientId: Long? = null,
        onBillReady: (Long) -> Unit
    ) {
        scope.launch {
            val clients = repo.getAllClients(includeArchived = false)
            if (clients.isEmpty()) {
                withContext(Dispatchers.Main) { Toast.makeText(ctx, "Add a client first", Toast.LENGTH_SHORT).show() }
                return@launch
            }
            val initialClient = preselectedClientId?.let { id -> clients.find { it.id == id } } ?: clients.first()
            var pickedMonth = defaultMonth
            var pickedYear = defaultYear
            val hasPrevInitial = repo.hasPreviousBillBefore(initialClient.id, pickedYear, pickedMonth)

            withContext(Dispatchers.Main) {
                val (sheet, content, _) = createExpandedBottomSheet(ctx, "Create Monthly Bill")

                val clientIdx = clients.indexOfFirst { it.id == initialClient.id }.coerceAtLeast(0)
                val cbCopy = addSelectableCheckboxRow(
                    ctx, content, "Copy previous month's recurring services",
                    initialChecked = false
                )
                (cbCopy.parent as View).visibility = if (hasPrevInitial) View.VISIBLE else View.GONE

                lateinit var selClient: SelectorField
                fun refreshPrevAvailability() {
                    val c = clients[selClient.selectedIndex]
                    scope.launch {
                        val hasPrev = repo.hasPreviousBillBefore(c.id, pickedYear, pickedMonth)
                        withContext(Dispatchers.Main) {
                            (cbCopy.parent as View).visibility = if (hasPrev) View.VISIBLE else View.GONE
                            if (!hasPrev) cbCopy.isChecked = false
                        }
                    }
                }

                selClient = addStyledSelector(ctx, content, "Client", clients.map { it.name }, clientIdx) {
                    refreshPrevAvailability()
                }

                // Compact Billing Month/Year selector using 3x4 grid picker
                content.addView(TextView(ctx).apply {
                    text = "Billing Period"
                    textSize = 12.5f
                    setTextColor(ContextCompat.getColor(ctx, R.color.text_secondary))
                    setPadding(0, dp(ctx, 10), 0, dp(ctx, 4))
                })
                val periodBox = LinearLayout(ctx).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    minimumHeight = dp(ctx, 48)
                    background = ContextCompat.getDrawable(ctx, R.drawable.bg_box_outline)
                    setPadding(dp(ctx, 12), 0, dp(ctx, 10), 0)
                }
                val tvPeriod = TextView(ctx).apply {
                    text = BillingEngine.periodLabel(pickedMonth, pickedYear)
                    textSize = 14.5f
                    setTextColor(ContextCompat.getColor(ctx, R.color.text_primary))
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                        marginStart = dp(ctx, 10)
                    }
                }
                periodBox.addView(ImageView(ctx).apply {
                    setImageResource(R.drawable.ic_calendar)
                    imageTintList = ContextCompat.getColorStateList(ctx, R.color.text_secondary)
                    layoutParams = LinearLayout.LayoutParams(dp(ctx, 18), dp(ctx, 18))
                })
                periodBox.addView(tvPeriod)
                periodBox.addView(ImageView(ctx).apply {
                    setImageResource(R.drawable.ic_chevron_right)
                    rotation = 90f
                    imageTintList = ContextCompat.getColorStateList(ctx, R.color.text_muted)
                    layoutParams = LinearLayout.LayoutParams(dp(ctx, 20), dp(ctx, 20))
                })
                periodBox.setOnClickListener {
                    showMonthYearPickerSheet(ctx, pickedMonth, pickedYear, "Billing Month") { m, y ->
                        pickedMonth = m
                        pickedYear = y
                        tvPeriod.text = BillingEngine.periodLabel(m, y)
                        refreshPrevAvailability()
                    }
                }
                content.addView(periodBox)

                val adv = addExpandableSection(ctx, content, "Advanced options")
                val cbSupp = addSelectableCheckboxRow(ctx, adv, "Create as supplementary invoice", initialChecked = false)

                addPrimarySheetButton(ctx, content, "Continue") {
                    val client = clients[selClient.selectedIndex]
                    sheet.dismiss()
                    scope.launch {
                        val id = repo.createOrOpenBillForPeriod(
                            clientId = client.id,
                            month = pickedMonth,
                            year = pickedYear,
                            supplementary = cbSupp.isChecked,
                            copyPreviousMonth = (cbCopy.parent as View).visibility == View.VISIBLE && cbCopy.isChecked
                        )
                        withContext(Dispatchers.Main) { onBillReady(id) }
                    }
                }
                sheet.show()
            }
        }
    }

    fun showRecordPaymentDialog(
        ctx: Context,
        scope: CoroutineScope,
        repo: WorkLedgerRepository,
        preselectedClientId: Long? = null,
        targetBillId: Long? = null,
        suggestedAmountPaise: Long = 0L,
        billPeriodLabel: String? = null,
        onSaved: () -> Unit
    ) {
        scope.launch {
            val clients = repo.getAllClients(includeArchived = false)
            val sym = repo.getSettings().currencySymbol.ifBlank { "₹" }
            val outstandingByClient = clients.associate { c ->
                c.id to repo.getBillsWithDetails(clientId = c.id)
                    .filter { it.bill.status == BillStatus.UNPAID || it.bill.status == BillStatus.PARTIALLY_PAID }
                    .sumOf { it.remainingBalancePaise }
            }

            withContext(Dispatchers.Main) {
                if (clients.isEmpty()) {
                    Toast.makeText(ctx, "No active clients", Toast.LENGTH_SHORT).show()
                    return@withContext
                }
                val (sheet, content, _) = createExpandedBottomSheet(ctx, "Record Payment")

                val cIdx = preselectedClientId?.let { id -> clients.indexOfFirst { it.id == id }.coerceAtLeast(0) } ?: 0
                var activeOutstanding = if (suggestedAmountPaise > 0L) suggestedAmountPaise else (outstandingByClient[clients[cIdx].id] ?: 0L)

                val tvOutstandingInfo = TextView(ctx).apply {
                    textSize = 12.5f
                    setTextColor(ContextCompat.getColor(ctx, R.color.text_secondary))
                    setPadding(0, dp(ctx, 6), 0, dp(ctx, 2))
                }
                val tvRemainingPreview = TextView(ctx).apply {
                    textSize = 12.5f
                    setTypeface(null, android.graphics.Typeface.BOLD)
                    setPadding(0, dp(ctx, 6), 0, 0)
                }

                val selClient = addStyledSelector(
                    ctx, content, "Client",
                    clients.map { it.name }, cIdx,
                    enabled = preselectedClientId == null
                ) { idx ->
                    activeOutstanding = outstandingByClient[clients[idx].id] ?: 0L
                    tvOutstandingInfo.text = "Outstanding balance: ${BillingEngine.formatCurrency(activeOutstanding, sym)}"
                }

                tvOutstandingInfo.text = buildString {
                    if (!billPeriodLabel.isNullOrBlank()) append("$billPeriodLabel  •  ")
                    append("Outstanding: ${BillingEngine.formatCurrency(activeOutstanding, sym)}")
                }
                content.addView(tvOutstandingInfo)

                val curAmt = addCurrencyInput(
                    ctx, content, "Received Amount *",
                    currencySymbol = sym,
                    initialPaise = suggestedAmountPaise,
                    hint = "0.00"
                )

                fun refreshRemaining() {
                    val entered = curAmt.paiseOrZero()
                    if (activeOutstanding > 0L) {
                        val rem = maxOf(0L, activeOutstanding - entered)
                        tvRemainingPreview.visibility = View.VISIBLE
                        tvRemainingPreview.text = if (rem == 0L && entered > 0L) {
                            "Bill will be marked Paid"
                        } else {
                            "Remaining balance: ${BillingEngine.formatCurrency(rem, sym)}"
                        }
                        tvRemainingPreview.setTextColor(
                            ContextCompat.getColor(ctx, if (rem == 0L && entered > 0L) R.color.accent_success else R.color.accent_warning)
                        )
                    } else {
                        tvRemainingPreview.visibility = View.GONE
                    }
                }
                curAmt.editText.addTextChangedListener(object : TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
                    override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
                    override fun afterTextChanged(s: Editable?) { refreshRemaining() }
                })
                content.addView(tvRemainingPreview)
                refreshRemaining()

                // Compact Payment Method chips
                content.addView(TextView(ctx).apply {
                    text = "Payment Method"
                    textSize = 12.5f
                    setTextColor(ContextCompat.getColor(ctx, R.color.text_secondary))
                    setPadding(0, dp(ctx, 10), 0, dp(ctx, 4))
                })
                var selectedMethod = PaymentMethod.UPI
                val chipGroup = ChipGroup(ctx).apply {
                    isSingleSelection = true
                    isSelectionRequired = true
                }
                val methods = listOf(
                    PaymentMethod.UPI to "UPI",
                    PaymentMethod.CASH to "Cash",
                    PaymentMethod.BANK_TRANSFER to "Bank",
                    PaymentMethod.OTHER to "Other"
                )
                methods.forEachIndexed { idx, (code, label) ->
                    chipGroup.addView(Chip(ctx).apply {
                        id = View.generateViewId()
                        text = label
                        isCheckable = true
                        isChecked = idx == 0
                        setOnClickListener { selectedMethod = code }
                    })
                }
                content.addView(chipGroup)

                // Actual Payment Received Date (editable, defaults to today, allows past, blocks future)
                val dateField = addDatePickerField(
                    ctx, content, "Payment Received Date",
                    initialMillis = System.currentTimeMillis(),
                    allowFuture = false,
                    optional = false
                )

                val extra = addExpandableSection(ctx, content, "Additional details")
                val etRef = addLabeledInput(ctx, extra, "Transaction Reference", hint = "UPI / UTR #")
                val etNotes = addLabeledInput(ctx, extra, "Internal Notes", imeAction = android.view.inputmethod.EditorInfo.IME_ACTION_DONE)
                val cbAdvance = addSelectableCheckboxRow(ctx, extra, "Record as advance payment", initialChecked = false)

                var submitting = false
                addPrimarySheetButton(ctx, content, "Save Payment") {
                    if (submitting) return@addPrimarySheetButton
                    val paise = when (val res = curAmt.parseStrictPaise()) {
                        is BillingEngine.CurrencyParseResult.Valid -> res.paise
                        is BillingEngine.CurrencyParseResult.Invalid -> {
                            curAmt.setError(res.message)
                            curAmt.editText.requestFocus()
                            return@addPrimarySheetButton
                        }
                        is BillingEngine.CurrencyParseResult.Empty -> {
                            curAmt.setError("Enter a valid amount")
                            curAmt.editText.requestFocus()
                            return@addPrimarySheetButton
                        }
                    }
                    if (paise <= 0L) {
                        curAmt.setError("Enter a valid amount")
                        curAmt.editText.requestFocus()
                        return@addPrimarySheetButton
                    }
                    submitting = true
                    val client = clients[selClient.selectedIndex]
                    scope.launch {
                        repo.recordPayment(
                            clientId = client.id,
                            amountPaise = paise,
                            method = selectedMethod,
                            paymentDateMillis = dateField.dateMillis ?: System.currentTimeMillis(),
                            transactionRef = etRef.text.toString(),
                            notes = etNotes.text.toString(),
                            isAdvance = cbAdvance.isChecked,
                            targetBillId = targetBillId
                        )
                        withContext(Dispatchers.Main) {
                            sheet.dismiss()
                            Toast.makeText(ctx, "Payment recorded", Toast.LENGTH_SHORT).show()
                            onSaved()
                        }
                    }
                }
                sheet.show()
            }
        }
    }

    fun showClientFormDialog(
        ctx: Context,
        scope: CoroutineScope,
        repo: WorkLedgerRepository,
        existing: ClientEntity? = null,
        onSaved: (Long) -> Unit
    ) {
        val (sheet, content, _) = createExpandedBottomSheet(ctx, if (existing == null) "Add Client" else "Edit Client")

        val etName = addLabeledInput(ctx, content, "Client Name *", existing?.name.orEmpty(), hint = "e.g. EnglishJibi Classes")
        val etCat = addLabeledInput(ctx, content, "Business Category", existing?.businessCategory.orEmpty(), hint = "e.g. Education & Tech")

        val hasExtra = existing != null && (existing.contactPerson.isNotBlank() || existing.phone.isNotBlank() ||
            existing.email.isNotBlank() || existing.address.isNotBlank() || existing.notes.isNotBlank())
        val extra = addExpandableSection(ctx, content, "Additional details", hasExtra)
        val etContact = addLabeledInput(ctx, extra, "Contact Person", existing?.contactPerson.orEmpty())
        val etPhone = addLabeledInput(ctx, extra, "Phone", existing?.phone.orEmpty(), InputType.TYPE_CLASS_PHONE)
        val etEmail = addLabeledInput(ctx, extra, "Email", existing?.email.orEmpty(), InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS)
        val etAddr = addLabeledInput(ctx, extra, "Address", existing?.address.orEmpty())
        val etInitials = addLabeledInput(ctx, extra, "Custom Initials", existing?.initials.orEmpty(), hint = "Auto-generated if blank")
        val etNotes = addLabeledInput(ctx, extra, "Notes", existing?.notes.orEmpty())

        addPrimarySheetButton(ctx, content, if (existing == null) "Add Client" else "Save Changes") {
            val name = etName.text.toString().trim()
            if (name.isEmpty()) {
                etName.error = "Client name is required"
                return@addPrimarySheetButton
            }
            val entity = (existing ?: ClientEntity(name = name)).copy(
                name = name,
                businessCategory = etCat.text.toString().trim(),
                contactPerson = etContact.text.toString().trim(),
                phone = etPhone.text.toString().trim(),
                email = etEmail.text.toString().trim(),
                address = etAddr.text.toString().trim(),
                initials = etInitials.text.toString().trim().take(3),
                notes = etNotes.text.toString().trim()
            )
            scope.launch {
                val id = repo.saveClient(entity)
                withContext(Dispatchers.Main) {
                    sheet.dismiss()
                    onSaved(id)
                }
            }
        }
        sheet.show()
    }


}
