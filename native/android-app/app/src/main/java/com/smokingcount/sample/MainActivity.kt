package com.smokingcount.sample

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import com.smokingcount.core.DaySummary
import com.smokingcount.core.SmokingCore
import com.smokingcount.core.SmokingI18n
import com.smokingcount.core.SmokingPermissions
import com.smokingcount.core.SmokingReminders

class MainActivity : Activity() {
    private lateinit var core: SmokingCore
    private lateinit var reminders: SmokingReminders

    private lateinit var titleView: TextView
    private lateinit var dateView: TextView
    private lateinit var statusBadge: TextView
    private lateinit var countView: TextView
    private lateinit var limitSubView: TextView
    private lateinit var limitBar: ProgressBar
    private lateinit var messageBox: TextView
    private lateinit var streakValueView: TextView
    private lateinit var packsValueView: TextView
    private lateinit var limitValueView: TextView
    private lateinit var langLabelView: TextView
    private lateinit var langSpinner: Spinner
    private var spinnerInitialized = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        core = SmokingCore(this)
        reminders = SmokingReminders(this)
        SmokingPermissions.requestNeededOnFirstLaunch(this)

        window.statusBarColor = Color.parseColor("#F5F7FB")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
        }

        val root = ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#F5F7FB"))
            isFillViewport = true
        }

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(24), dp(20), dp(28))
        }

        // Header
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val titleCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        titleView = TextView(this).apply {
            textSize = 24f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#0F172A"))
        }
        dateView = TextView(this).apply {
            textSize = 13f
            setTextColor(Color.parseColor("#64748B"))
            setPadding(0, dp(2), 0, 0)
        }
        titleCol.addView(titleView)
        titleCol.addView(dateView)

        statusBadge = TextView(this).apply {
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            setPadding(dp(12), dp(6), dp(12), dp(6))
        }
        header.addView(titleCol)
        header.addView(statusBadge)
        container.addView(header)

        // Hero Card
        val heroCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = cardDrawable("#FFFFFF", "#E2E8F0", 20f)
            setPadding(dp(20), dp(22), dp(20), dp(20))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(18) }
        }

        val countRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.BOTTOM
        }
        countView = TextView(this).apply {
            textSize = 48f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#0F172A"))
        }
        limitSubView = TextView(this).apply {
            textSize = 16f
            setTextColor(Color.parseColor("#64748B"))
            setPadding(dp(8), 0, 0, dp(8))
        }
        countRow.addView(countView)
        countRow.addView(limitSubView)
        heroCard.addView(countRow)

        limitBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(8)
            ).apply {
                topMargin = dp(12)
                bottomMargin = dp(16)
            }
        }
        heroCard.addView(limitBar)

        messageBox = TextView(this).apply {
            textSize = 14f
            setLineSpacing(dp(3).toFloat(), 1f)
            setTextColor(Color.parseColor("#334155"))
            background = cardDrawable("#F8FAFC", "#E2E8F0", 12f)
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        heroCard.addView(messageBox)
        container.addView(heroCard)

        // Action Buttons
        val actionsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(16) }
        }

        val addOneBtn = styledButton("+1", "#2563EB", "#FFFFFF", weight = 1.4f) {
            val day = core.addStickToday()
            reminders.notifyLimitIfNeeded(day)
            render(day)
        }
        val addPackBtn = styledButton("+1 Pack", "#EFF6FF", "#1D4ED8", weight = 1.2f, leftMarginDp = 10) {
            val day = core.addPackToday()
            reminders.notifyLimitIfNeeded(day)
            render(day)
        }
        val undoBtn = styledButton("Undo", "#E2E8F0", "#334155", weight = 1f, leftMarginDp = 10) {
            render(core.undoStickToday())
        }
        actionsRow.addView(addOneBtn)
        actionsRow.addView(addPackBtn)
        actionsRow.addView(undoBtn)
        container.addView(actionsRow)

        // Stats Row
        val statsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(16) }
        }
        val (streakCard, streakVal) = statCard("Clean Streak", leftMarginDp = 0)
        val (packsCard, packsVal) = statCard("Packs", leftMarginDp = 10)
        val (limitCard, limitVal) = statCard("Daily Limit", leftMarginDp = 10)
        streakValueView = streakVal
        packsValueView = packsVal
        limitValueView = limitVal
        statsRow.addView(streakCard)
        statsRow.addView(packsCard)
        statsRow.addView(limitCard)
        container.addView(statsRow)

        // Language Card
        val langCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = cardDrawable("#FFFFFF", "#E2E8F0", 16f)
            setPadding(dp(16), dp(14), dp(16), dp(14))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(16) }
        }
        langLabelView = TextView(this).apply {
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#475569"))
            setPadding(0, 0, 0, dp(6))
        }
        langCard.addView(langLabelView)

        val langOptions = SmokingI18n.supportedLanguages
        langSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(
                this@MainActivity,
                android.R.layout.simple_spinner_dropdown_item,
                langOptions.map { "${it.nativeName} (${it.code})" }
            )
            val current = SmokingI18n.baseLanguage(core.getLanguage())
            val idx = langOptions.indexOfFirst { it.code == current }.coerceAtLeast(0)
            setSelection(idx)
            onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(parent: AdapterView<*>?, view: View?, pos: Int, id: Long) {
                    if (!spinnerInitialized) {
                        spinnerInitialized = true
                        return
                    }
                    core.setLanguage(langOptions[pos].code)
                    refresh()
                }
                override fun onNothingSelected(parent: AdapterView<*>?) {}
            }
        }
        langCard.addView(langSpinner)
        container.addView(langCard)

        root.addView(container)
        setContentView(root)
        refresh()
    }

    private fun refresh() {
        render(core.getToday())
    }

    private fun render(day: DaySummary) {
        val strings = SmokingI18n.strings(this)
        titleView.text = strings.appTitle
        dateView.text = day.date
        langLabelView.text = strings.languageLabel

        countView.text = "${day.sticks}"
        limitSubView.text = "/ ${day.limitSticks}"
        limitBar.progress = day.percentOfLimit.toInt().coerceIn(0, 100)
        messageBox.text = day.message

        streakValueView.text = "${day.cleanStreak}"
        packsValueView.text = String.format("%.2f", day.packsDecimal)
        limitValueView.text = "${day.limitSticks}"

        val (bgHex, fgHex) = when (day.status) {
            "clean" -> "#DCFCE7" to "#166534"
            "ok" -> "#DBEAFE" to "#1E40AF"
            "warning" -> "#FEF3C7" to "#92400E"
            else -> "#FEE2E2" to "#991B1B"
        }
        statusBadge.text = day.status.uppercase()
        statusBadge.setTextColor(Color.parseColor(fgHex))
        statusBadge.background = cardDrawable(bgHex, bgHex, 999f)
    }

    private fun statCard(label: String, leftMarginDp: Int): Pair<LinearLayout, TextView> {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = cardDrawable("#FFFFFF", "#E2E8F0", 16f)
            setPadding(dp(14), dp(14), dp(14), dp(14))
            layoutParams = LinearLayout.LayoutParams(
                0,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                1f
            ).apply {
                if (leftMarginDp > 0) leftMargin = dp(leftMarginDp)
            }
        }
        val title = TextView(this).apply {
            text = label
            textSize = 12f
            setTextColor(Color.parseColor("#64748B"))
        }
        val value = TextView(this).apply {
            textSize = 20f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#0F172A"))
            setPadding(0, dp(4), 0, 0)
        }
        card.addView(title)
        card.addView(value)
        return card to value
    }

    private fun styledButton(
        label: String,
        bgHex: String,
        fgHex: String,
        weight: Float,
        leftMarginDp: Int = 0,
        onClick: () -> Unit
    ): Button = Button(this).apply {
        text = label
        isAllCaps = false
        textSize = 15f
        setTypeface(null, Typeface.BOLD)
        setTextColor(Color.parseColor(fgHex))
        background = cardDrawable(bgHex, bgHex, 14f)
        stateListAnimator = null
        setPadding(dp(12), dp(14), dp(12), dp(14))
        layoutParams = LinearLayout.LayoutParams(
            0,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            weight
        ).apply {
            if (leftMarginDp > 0) leftMargin = dp(leftMarginDp)
        }
        setOnClickListener { onClick() }
    }

    private fun cardDrawable(fillHex: String, strokeHex: String, radiusDp: Float): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(radiusDp).toFloat()
            setColor(Color.parseColor(fillHex))
            setStroke(dp(1), Color.parseColor(strokeHex))
        }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    private fun dp(value: Float): Int =
        (value * resources.displayMetrics.density).toInt()
}
