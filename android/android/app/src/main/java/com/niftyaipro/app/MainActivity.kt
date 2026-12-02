
package com.niftyaipro.app

import android.app.Activity
import android.os.Bundle
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.*
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

class MainActivity : Activity() {

    private val bg = Color.rgb(8, 15, 32)
    private val card = Color.rgb(18, 29, 52)
    private val blue = Color.rgb(45, 130, 255)
    private val green = Color.rgb(35, 210, 135)
    private val selectedGreen = Color.rgb(15, 75, 58)
    private val white = Color.WHITE
    private val muted = Color.rgb(155, 172, 198)

    private lateinit var mainLayout: LinearLayout
    private lateinit var marketOptions: LinearLayout
    private lateinit var selectedMarketText: TextView
    private lateinit var statusText: TextView
    private lateinit var overviewText: TextView
    private lateinit var categoryRow: LinearLayout
    private lateinit var timeframeRow: LinearLayout

    private val categoryBoxes = mutableMapOf<String, LinearLayout>()

    private var category = "INDEX"
    private var market = "NIFTY 50"
    private var timeframe = "5 MIN"

    private val markets = mapOf(
        "INDEX" to listOf("NIFTY 50", "BANK NIFTY"),
        "COMMODITY" to listOf(
            "GOLD", "SILVER", "CRUDE OIL", "NATURAL GAS"
        ),
        "EQUITY" to listOf(
            "RELIANCE", "TCS", "INFOSYS",
            "HDFC BANK", "ICICI BANK"
        )
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        showDashboard()
        checkBackend()
    }

    private fun rounded(
        color: Int,
        radius: Float = 18f
    ): GradientDrawable {
        return GradientDrawable().apply {
            setColor(color)
            cornerRadius = radius
        }
    }

    private fun text(
        value: String,
        size: Float,
        color: Int = white,
        bold: Boolean = false
    ): TextView {
        return TextView(this).apply {
            text = value
            textSize = size
            setTextColor(color)
            if (bold) setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER_VERTICAL
        }
    }

    private fun addSpace(
        parent: LinearLayout,
        height: Int = 12
    ) {
        parent.addView(View(this),
            LinearLayout.LayoutParams(1, height))
    }

    private fun addHeading(value: String) {
        mainLayout.addView(
            text(value, 17f, white, true).apply {
                setPadding(4, 12, 4, 8)
            }
        )
    }

    private fun makeCard(): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(14, 14, 14, 14)
            background = rounded(card)
        }
    }

    private fun showDashboard() {

        categoryBoxes.clear()

        val scroll = ScrollView(this)

        mainLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(16, 20, 16, 20)
            setBackgroundColor(bg)
        }

        scroll.addView(mainLayout)
        setContentView(scroll)

        mainLayout.addView(
            text("NIFTY AI PRO", 27f, green, true)
        )

        mainLayout.addView(
            text(
                "FOR SMART TRADER • MARKET INTELLIGENCE",
                11f, muted, true
            )
        )

        addSpace(mainLayout, 12)

        statusText = text(
            "● CHECKING BACKEND...",
            12f, green, true
        )

        mainLayout.addView(statusText)

        addHeading("SELECT MARKET CATEGORY")

        categoryRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }

        val categories = listOf(
            Triple("📊", "INDEX", "INDEX"),
            Triple("🪙", "COMMODITY", "COMMODITY"),
            Triple("🏢", "EQUITY", "EQUITY")
        )

        categories.forEach { item ->

            val box = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(4, 12, 4, 12)
                isClickable = true
                isFocusable = true
            }

            val icon = text(item.first, 29f, white, true)
            icon.gravity = Gravity.CENTER

            val label = text(
                item.second,
                12f,
                green,
                true
            )
            label.gravity = Gravity.CENTER

            box.addView(icon)
            addSpace(box, 8)
            box.addView(label)

            categoryBoxes[item.third] = box

            box.setOnClickListener {
                selectCategory(item.third)
            }

            val params = LinearLayout.LayoutParams(
                0, 112, 1f
            )

            params.setMargins(4, 0, 4, 0)
            categoryRow.addView(box, params)
        }

        mainLayout.addView(categoryRow)

        updateCategoryAppearance()

        addHeading("CHOOSE MARKET")

        marketOptions = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        mainLayout.addView(marketOptions)

        selectedMarketText = text(
            "SELECTED MARKET: $market",
            14f, green, true
        )

        mainLayout.addView(selectedMarketText)

        addHeading("MARKET OVERVIEW")

        val overviewCard = makeCard()

        overviewText = text(
            "Market: $market\n\n" +
            "Price: Waiting for data\n" +
            "RSI: --\n" +
            "EMA 9 / 21: --\n" +
            "MACD: --",
            15f, white
        )

        overviewCard.addView(overviewText)
        mainLayout.addView(overviewCard)

        addHeading("TIMEFRAME")

        timeframeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }

        listOf("5 MIN", "15 MIN").forEach { tf ->

            val b = button(tf)

            b.setOnClickListener {
                timeframe = tf
                updateOverview()
                updateTimeframeAppearance()
            }

            val p = LinearLayout.LayoutParams(
                0, 48, 1f
            )

            p.setMargins(4, 0, 4, 0)
            timeframeRow.addView(b, p)
        }

        mainLayout.addView(timeframeRow)

        updateTimeframeAppearance()

        addHeading("CHART ANALYSIS")

        val chartCard = makeCard()

        chartCard.addView(
            text("SAMPLE CHART PREVIEW", 13f, green, true)
        )

        addSpace(chartCard, 8)

        chartCard.addView(
            text(
                "▂   ▄   ▃   ▆   ▅   ▇   ▄   ▆   ▇",
                25f, green, true
            )
        )

        addSpace(chartCard, 8)

        chartCard.addView(
            text(
                "Support: --\n" +
                "Resistance: --\n" +
                "Pattern: Awaiting market data\n\n" +
                "This is a sample preview, not live market data.",
                13f, muted
            )
        )

        mainLayout.addView(chartCard)

        addHeading("BOTTOM MENU")

        val nav = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }

        listOf(
            "HOME", "CHARTS", "ALERTS",
            "PORTFOLIO", "SETTINGS"
        ).forEach { name ->

            val item = text(name, 9f, white, true)
            item.gravity = Gravity.CENTER
            item.setPadding(3, 14, 3, 14)

            nav.addView(
                item,
                LinearLayout.LayoutParams(0, 48, 1f)
            )

            item.setOnClickListener {
                Toast.makeText(
                    this@MainActivity,
                    "$name section",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }

        mainLayout.addView(nav)

        addSpace(mainLayout, 15)

        mainLayout.addView(
            text(
                "Educational analysis only • Paper mode • No real orders",
                11f, muted
            )
        )

        showMarketOptions()
    }

    private fun selectCategory(newCategory: String) {

        if (newCategory !in markets) return

        category = newCategory
        market = markets[category]!!.first()

        updateCategoryAppearance()
        showMarketOptions()
        updateOverview()
    }

    private fun updateCategoryAppearance() {

        categoryBoxes.forEach { (name, box) ->

            val isSelected = name == category

            box.background = rounded(
                if (isSelected) selectedGreen else card,
                16f
            )

            box.alpha = if (isSelected) 1f else 0.85f
        }
    }

    private fun button(label: String): TextView {
        return text(label, 13f, white, true).apply {
            gravity = Gravity.CENTER
            background = rounded(blue, 12f)
            setPadding(8, 8, 8, 8)
        }
    }

    private fun updateTimeframeAppearance() {

        for (i in 0 until timeframeRow.childCount) {

            val item = timeframeRow.getChildAt(i) as TextView

            val selected = item.text.toString() == timeframe

            item.background = rounded(
                if (selected) green else blue,
                12f
            )

            item.setTextColor(
                if (selected) bg else white
            )
        }
    }

    private fun showMarketOptions() {

        marketOptions.removeAllViews()

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }

        markets[category]?.forEach { name ->

            val item = text(name, 11f, white, true)
            item.gravity = Gravity.CENTER
            item.setPadding(9, 13, 9, 13)

            item.background = rounded(
                if (market == name) blue else card,
                12f
            )

            item.setOnClickListener {

                market = name

                showMarketOptions()
                updateOverview()
            }

            val params = LinearLayout.LayoutParams(
                0,
                LinearLayout.LayoutParams.WRAP_CONTENT,
                1f
            )

            params.setMargins(3, 3, 3, 3)
            row.addView(item, params)
        }

        marketOptions.addView(row)
    }

    private fun updateOverview() {

        selectedMarketText.text =
            "SELECTED MARKET: $market"

        overviewText.text =
            "Market: $market\n" +
            "Timeframe: $timeframe\n\n" +
            "Price: Waiting for data\n" +
            "RSI: --\n" +
            "EMA 9 / 21: --\n" +
            "MACD: --"
    }

    private fun checkBackend() {

        thread {

            try {

                val url = URL(
                    "https://nifty-ai-pro-axk8.onrender.com/health"
                )

                val connection =
                    url.openConnection() as HttpURLConnection

                connection.connectTimeout = 10000
                connection.readTimeout = 10000
                connection.requestMethod = "GET"

                val success =
                    connection.responseCode == 200

                connection.disconnect()

                runOnUiThread {

                    statusText.text = if (success) {
                        "● BACKEND CONNECTED"
                    } else {
                        "● BACKEND NOT AVAILABLE"
                    }

                    statusText.setTextColor(
                        if (success) green else Color.RED
                    )
                }

            } catch (e: Exception) {

                runOnUiThread {

                    statusText.text =
                        "● CONNECTION ERROR"

                    statusText.setTextColor(Color.RED)
                }
            }
        }
    }
}
