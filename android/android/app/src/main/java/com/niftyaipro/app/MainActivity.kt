package com.niftyaipro.app

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import android.content.SharedPreferences
import android.text.InputType
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

class MainActivity : Activity() {

    private lateinit var prefs: SharedPreferences
    private lateinit var rootLayout: LinearLayout
    private lateinit var contentLayout: LinearLayout
    private lateinit var indicatorLayout: LinearLayout

    private var selectedTimeframe = "5 MIN"
    private var selectedMarket = "NIFTY 50"
    private var indicatorPanelExpanded = false

    private val apiBaseUrl =
        "https://nifty-ai-pro-axk8.onrender.com"

    private val indicatorNames = listOf(
        "RSI",
        "MACD",
        "EMA",
        "Supertrend",
        "ADX",
        "Bollinger Bands",
        "Stochastic",
        "ATR",
        "Volume Analysis"
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        prefs = getSharedPreferences(
            "NIFTY_AI_PRO_SETTINGS",
            MODE_PRIVATE
        )

        loadIndicatorSettings()
        buildDashboard()
    }

    private fun buildDashboard() {
        rootLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.rgb(10, 17, 32))
            setPadding(16, 16, 16, 16)
        }

        val scrollView = ScrollView(this)

        contentLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        val header = TextView(this).apply {
            text = "NIFTY AI PRO"
            textSize = 25f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(8, 18, 8, 18)
        }

        contentLayout.addView(header)

        val subtitle = TextView(this).apply {
            text = "AI Trading Signal Assistant"
            textSize = 13f
            gravity = Gravity.CENTER
            setTextColor(Color.LTGRAY)
            setPadding(8, 0, 8, 18)
        }

        contentLayout.addView(subtitle)

        addSectionTitle(contentLayout, "MARKET DASHBOARD")

        addActionButton(
            contentLayout,
            "INDEX — NIFTY 50",
            "NIFTY 50"
        ) {
            selectedMarket = "NIFTY 50"
            showMessage("Selected: NIFTY 50")
        }

        addActionButton(
            contentLayout,
            "INDEX — BANK NIFTY",
            "BANK NIFTY"
        ) {
            selectedMarket = "BANK NIFTY"
            showMessage("Selected: BANK NIFTY")
        }

        addActionButton(
            contentLayout,
            "EQUITY",
            "EQUITY"
        ) {
            selectedMarket = "EQUITY"
            showMessage("Equity section selected")
        }

        addActionButton(
            contentLayout,
            "COMMODITY",
            "COMMODITY"
        ) {
            selectedMarket = "COMMODITY"
            showMessage("Commodity section selected")
        }

        addSectionTitle(contentLayout, "TIMEFRAME")

        val timeframeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }

        listOf("5 MIN", "15 MIN", "30 MIN", "1 HOUR").forEach { timeframe ->
            val button = Button(this).apply {
                text = timeframe
                textSize = 10f
                setOnClickListener {
                    selectedTimeframe = timeframe
                    showMessage("Timeframe: $timeframe")
                    refreshIndicatorPanel()
                }
            }

            timeframeRow.addView(
                button,
                LinearLayout.LayoutParams(
                    0,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    1f
                )
            )
        }

        contentLayout.addView(timeframeRow)

        addSectionTitle(contentLayout, "INDICATORS")

        addActionButton(
            contentLayout,
            "INDICATOR  +",
            "INDICATOR"
        ) {
            indicatorPanelExpanded = !indicatorPanelExpanded
            refreshIndicatorPanel()
        }

        indicatorLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(8, 8, 8, 8)
            background = roundedBackground(
                Color.rgb(22, 32, 51),
                12
            )
        }

        contentLayout.addView(indicatorLayout)

        addActionButton(
            contentLayout,
            "SIGNAL REPORT",
            "REPORT"
        ) {
            showReportMenu()
        }

        addActionButton(
            contentLayout,
            "SIGNAL CONTROL",
            "CONTROL"
        ) {
            showSignalControl()
        }

        addActionButton(
            contentLayout,
            "SETTINGS",
            "SETTINGS"
        ) {
            showSettings()
        }

        addActionButton(
            contentLayout,
            "CHECK BACKEND",
            "BACKEND"
        ) {
            checkBackend()
        }

        scrollView.addView(contentLayout)
        rootLayout.addView(
            scrollView,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        )

        setContentView(rootLayout)
        refreshIndicatorPanel()
    }

    private fun addSectionTitle(
        parent: LinearLayout,
        title: String
    ) {
        val text = TextView(this).apply {
            this.text = title
            textSize = 16f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.rgb(80, 190, 255))
            setPadding(4, 18, 4, 8)
        }

        parent.addView(text)
    }

    private fun addActionButton(
        parent: LinearLayout,
        title: String,
        tag: String,
        action: () -> Unit
    ) {
        val button = Button(this).apply {
            text = title
            textSize = 13f
            setTextColor(Color.WHITE)
            background = roundedBackground(
                Color.rgb(29, 57, 91),
                10
            )
            setOnClickListener { action() }
        }

        val params = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )

        params.setMargins(0, 5, 0, 5)
        parent.addView(button, params)
    }

    private fun refreshIndicatorPanel() {
        if (!::indicatorLayout.isInitialized) return

        indicatorLayout.removeAllViews()

        indicatorLayout.visibility =
            if (indicatorPanelExpanded) View.VISIBLE
            else View.GONE

        if (!indicatorPanelExpanded) return

        val timeframeText = TextView(this).apply {
            text = "Settings for: $selectedTimeframe"
            textSize = 13f
            setTextColor(Color.WHITE)
            setPadding(8, 8, 8, 12)
        }

        indicatorLayout.addView(timeframeText)

        indicatorNames.forEach { name ->
            val enabled = isIndicatorEnabled(name)

            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(8, 6, 8, 6)
            }

            val label = TextView(this).apply {
                text = name
                textSize = 14f
                setTextColor(Color.WHITE)
            }

            row.addView(
                label,
                LinearLayout.LayoutParams(
                    0,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    1f
                )
            )

            val toggle = Switch(this).apply {
                isChecked = enabled
                setTextColor(Color.WHITE)
                setOnCheckedChangeListener { _, checked ->
                    setIndicatorEnabled(name, checked)
                }
            }

            row.addView(toggle)
            indicatorLayout.addView(row)
        }

        addActionButton(
            indicatorLayout,
            "CUSTOMIZE INDICATORS",
            "CUSTOMIZE"
        ) {
            showCustomizeDialog()
        }
    }

    private fun showCustomizeDialog() {
        showIndicatorCustomizationDialog()
    }

    private fun showMessage(message: String) {
        Toast.makeText(
            this,
            message,
            Toast.LENGTH_SHORT
        ).show()
    }

    private fun roundedBackground(
        color: Int,
        radius: Int
    ): GradientDrawable {
        return GradientDrawable().apply {
            setColor(color)
            cornerRadius = radius.toFloat()
        }
    }

    // PART 2 continues below this line.
        private val defaultValues = linkedMapOf(
        "RSI Period" to "14",
        "RSI Overbought" to "70",
        "RSI Oversold" to "30",

        "MACD Fast" to "12",
        "MACD Slow" to "26",
        "MACD Signal" to "9",

        "EMA Short" to "9",
        "EMA Medium" to "21",
        "EMA Long" to "50",

        "Supertrend ATR Period" to "10",
        "Supertrend Multiplier" to "3",

        "ADX Period" to "14",
        "ADX Threshold" to "25",

        "Bollinger Period" to "20",
        "Bollinger Standard Deviation" to "2",

        "Stochastic K Period" to "14",
        "Stochastic D Period" to "3",
        "Stochastic Smoothing" to "3",

        "ATR Period" to "14",

        "Volume Average Lookback" to "20"
    )

    private val indicatorValueMap = mutableMapOf<String, String>()

    private fun preferenceKey(name: String): String {
        return "${selectedTimeframe}_${name}"
            .replace(" ", "_")
    }

    private fun enabledKey(name: String): String {
        return "enabled_${preferenceKey(name)}"
    }

    private fun isIndicatorEnabled(name: String): Boolean {
        return prefs.getBoolean(enabledKey(name), true)
    }

    private fun setIndicatorEnabled(
        name: String,
        enabled: Boolean
    ) {
        prefs.edit()
            .putBoolean(enabledKey(name), enabled)
            .apply()
    }

    private fun loadIndicatorSettings() {
        indicatorValueMap.clear()

        defaultValues.forEach { (name, defaultValue) ->
            val key = preferenceKey(name)
            indicatorValueMap[name] =
                prefs.getString(key, defaultValue)
                    ?: defaultValue
        }
    }

    private fun saveIndicatorSettings() {
        val editor = prefs.edit()

        indicatorValueMap.forEach { (name, value) ->
            editor.putString(preferenceKey(name), value)
        }

        editor.apply()
    }

    private fun restoreIndicatorDefaults() {
        val editor = prefs.edit()

        defaultValues.forEach { (name, value) ->
            editor.putString(preferenceKey(name), value)
            indicatorValueMap[name] = value
        }

        indicatorNames.forEach { name ->
            editor.putBoolean(enabledKey(name), true)
        }

        editor.apply()
        refreshIndicatorPanel()
        showMessage("Default settings restored")
    }

    private fun showIndicatorCustomizationDialog() {
        loadIndicatorSettings()

        val outerLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(18, 10, 18, 10)
        }

        val scrollView = ScrollView(this)
        val fieldsLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        val editFields = mutableMapOf<String, EditText>()

        val descriptions = linkedMapOf(
            "RSI" to listOf(
                "RSI Period",
                "RSI Overbought",
                "RSI Oversold"
            ),
            "MACD" to listOf(
                "MACD Fast",
                "MACD Slow",
                "MACD Signal"
            ),
            "EMA" to listOf(
                "EMA Short",
                "EMA Medium",
                "EMA Long"
            ),
            "Supertrend" to listOf(
                "Supertrend ATR Period",
                "Supertrend Multiplier"
            ),
            "ADX" to listOf(
                "ADX Period",
                "ADX Threshold"
            ),
            "Bollinger Bands" to listOf(
                "Bollinger Period",
                "Bollinger Standard Deviation"
            ),
            "Stochastic" to listOf(
                "Stochastic K Period",
                "Stochastic D Period",
                "Stochastic Smoothing"
            ),
            "ATR" to listOf(
                "ATR Period"
            ),
            "Volume Analysis" to listOf(
                "Volume Average Lookback"
            )
        )

        descriptions.forEach { (group, fields) ->

            val heading = TextView(this).apply {
                text = group
                textSize = 16f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.rgb(30, 130, 210))
                setPadding(0, 14, 0, 5)
            }

            fieldsLayout.addView(heading)

            fields.forEach { fieldName ->

                val label = TextView(this).apply {
                    text = fieldName
                    textSize = 13f
                    setTextColor(Color.DKGRAY)
                    setPadding(0, 5, 0, 2)
                }

                fieldsLayout.addView(label)

                val editText = EditText(this).apply {
                    setSingleLine(true)
                    inputType =
                        InputType.TYPE_CLASS_NUMBER or
                        InputType.TYPE_NUMBER_FLAG_DECIMAL

                    setText(
                        indicatorValueMap[fieldName]
                            ?: defaultValues[fieldName]
                            ?: ""
                    )

                    textSize = 14f
                }

                fieldsLayout.addView(editText)
                editFields[fieldName] = editText
            }
        }

        scrollView.addView(fieldsLayout)
        outerLayout.addView(
            scrollView,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                520
            )
        )

        val dialog = AlertDialog.Builder(this)
            .setTitle("Customize Indicators")
            .setView(outerLayout)
            .setPositiveButton("SAVE", null)
            .setNeutralButton("RESTORE DEFAULTS", null)
            .setNegativeButton("CANCEL", null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener {

                    val newValues = mutableMapOf<String, String>()

                    for ((name, editText) in editFields) {
                        val value = editText.text.toString().trim()

                        if (value.isEmpty()) {
                            showMessage("$name cannot be empty")
                            return@setOnClickListener
                        }

                        val number = value.toDoubleOrNull()

                        if (number == null ||
                            !number.isFinite() ||
                            number <= 0
                        ) {
                            showMessage("Invalid value: $name")
                            return@setOnClickListener
                        }

                        if (number > 10000) {
                            showMessage("$name value is too high")
                            return@setOnClickListener
                        }

                        newValues[name] = value
                    }

                    if (!validateIndicatorValues(newValues)) {
                        return@setOnClickListener
                    }

                    indicatorValueMap.putAll(newValues)
                    saveIndicatorSettings()

                    dialog.dismiss()
                    showMessage("Custom settings saved on this phone")
                }

            dialog.getButton(AlertDialog.BUTTON_NEUTRAL)
                .setOnClickListener {
                    AlertDialog.Builder(this)
                        .setTitle("Restore Defaults?")
                        .setMessage(
                            "All indicator values for $selectedTimeframe " +
                            "will return to default settings."
                        )
                        .setPositiveButton("YES") { _, _ ->
                            restoreIndicatorDefaults()
                            dialog.dismiss()
                        }
                        .setNegativeButton("NO", null)
                        .show()
                }
        }

        dialog.show()
    }

    private fun validateIndicatorValues(
        values: Map<String, String>
    ): Boolean {

        fun number(key: String): Double {
            return values[key]?.toDoubleOrNull() ?: 0.0
        }

        if (number("RSI Oversold") >= number("RSI Overbought")) {
            showMessage("RSI Oversold must be less than Overbought")
            return false
        }

        if (number("RSI Overbought") > 100 ||
            number("RSI Oversold") >= 100
        ) {
            showMessage("RSI values must be below 100")
            return false
        }

        if (number("MACD Fast") >= number("MACD Slow")) {
            showMessage("MACD Fast must be less than Slow")
            return false
        }

        if (!(number("EMA Short") < number("EMA Medium") &&
              number("EMA Medium") < number("EMA Long"))
        ) {
            showMessage("EMA periods must be in ascending order")
            return false
        }

        return true
    }

    private fun showReportMenu() {
        val options = arrayOf(
            "Active Signal",
            "Completed Signal",
            "Superseded Signal",
            "Cancelled Signal",
            "Overall Report"
        )

        AlertDialog.Builder(this)
            .setTitle("Signal Report")
            .setItems(options) { _, which ->
                showMessage("${options[which]} report selected")
            }
            .setNegativeButton("CLOSE", null)
            .show()
    }

    private fun showSignalControl() {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(20, 10, 20, 10)
        }

        val limitInput = EditText(this).apply {
            hint = "Maximum daily signals"
            inputType = InputType.TYPE_CLASS_NUMBER
            setText(
                prefs.getInt("daily_signal_limit", 10).toString()
            )
        }

        val notificationSwitch = Switch(this).apply {
            text = "Enable notifications"
            isChecked = prefs.getBoolean(
                "notifications_enabled",
                true
            )
        }

        layout.addView(limitInput)
        layout.addView(notificationSwitch)

        AlertDialog.Builder(this)
            .setTitle("Signal Control")
            .setView(layout)
            .setPositiveButton("SAVE") { _, _ ->

                val limit = limitInput.text.toString().toIntOrNull()

                if (limit == null || limit !in 1..500) {
                    showMessage("Enter a limit between 1 and 500")
                    return@setPositiveButton
                }

                prefs.edit()
                    .putInt("daily_signal_limit", limit)
                    .putBoolean(
                        "notifications_enabled",
                        notificationSwitch.isChecked
                    )
                    .apply()

                showMessage("Signal control settings saved")
            }
            .setNegativeButton("CANCEL", null)
            .show()
    }

    private fun showSettings() {
        val options = arrayOf(
            "Upstox connection",
            "Multi-broker settings",
            "App information"
        )

        AlertDialog.Builder(this)
            .setTitle("Settings")
            .setItems(options) { _, which ->
                when (which) {
                    0 -> showMessage(
                        "Upstox credentials should be configured securely on backend"
                    )

                    1 -> showMessage(
                        "Multi-broker connection requires backend integration"
                    )

                    2 -> showMessage(
                        "NIFTY AI PRO — Signal Assistant"
                    )
                }
            }
            .setNegativeButton("CLOSE", null)
            .show()
    }

    private fun checkBackend() {
        showMessage("Checking backend...")

        thread {
            var result = "Backend connection failed"

            try {
                val url = URL("$apiBaseUrl/health")
                val connection =
                    url.openConnection() as HttpURLConnection

                connection.requestMethod = "GET"
                connection.connectTimeout = 10000
                connection.readTimeout = 10000

                val responseCode = connection.responseCode

                result = if (responseCode == 200) {
                    "Backend is healthy"
                } else {
                    "Backend response: $responseCode"
                }

                connection.disconnect()

            } catch (e: Exception) {
                result = "Connection error: ${e.message}"
            }

            runOnUiThread {
                showMessage(result)
            }
        }
    }

    override fun onBackPressed() {
        AlertDialog.Builder(this)
            .setTitle("Exit NIFTY AI PRO?")
            .setMessage("Do you want to close the app?")
            .setPositiveButton("EXIT") { _, _ ->
                finish()
            }
            .setNegativeButton("CANCEL", null)
            .show()
    }
}
