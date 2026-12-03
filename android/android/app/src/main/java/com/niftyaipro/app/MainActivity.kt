
package com.niftyaipro.app

import android.app.Activity
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.*
import android.net.Uri
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlin.concurrent.thread

class MainActivity : Activity() {

    private val bg = Color.rgb(8, 15, 32)
    private val card = Color.rgb(18, 29, 52)
    private val blue = Color.rgb(45, 130, 255)
    private val green = Color.rgb(35, 210, 135)
    private val selectedGreen = Color.rgb(15, 75, 58)
    private val white = Color.WHITE
    private val muted = Color.rgb(155, 172, 198)
    private val red = Color.rgb(245, 85, 95)
    private val yellow = Color.rgb(255, 190, 65)

    private val baseUrl =
        "https://nifty-ai-pro-axk8.onrender.com"

    private lateinit var mainLayout: LinearLayout
    private lateinit var marketOptions: LinearLayout
    private lateinit var selectedMarketText: TextView
    private lateinit var statusText: TextView
    private lateinit var overviewText: TextView
    private lateinit var signalText: TextView
    private lateinit var strengthText: TextView
    private lateinit var signalMessage: TextView
    private lateinit var signalStatus: TextView
    private lateinit var refreshButton: TextView
    private lateinit var timeframeRow: LinearLayout
    private lateinit var indicatorStatusText: TextView

    private lateinit var livePriceText: TextView
    private lateinit var liveQuoteStatus: TextView
    private lateinit var liveQuoteDetails: TextView

    private val categoryBoxes =
        mutableMapOf<String, LinearLayout>()

    private var category = "INDEX"
    private var market = "NIFTY 50"
    private var timeframe = "5 MIN"
    private var signalLoading = false
    private var quoteLoading = false

    private val quoteHandler = Handler(Looper.getMainLooper())

    private val quoteRefreshRunnable = object : Runnable {
        override fun run() {
            fetchMarketData()
            quoteHandler.postDelayed(this, 30000)
        }
    }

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

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        showDashboard()
        checkBackend()
        checkIndicatorConfig()

        fetchMarketData()
        quoteHandler.postDelayed(quoteRefreshRunnable, 30000)
    }

    override fun onDestroy() {
        quoteHandler.removeCallbacks(quoteRefreshRunnable)
        super.onDestroy()
    }

    private fun rounded(
        color: Int,
        radius: Float = 18f
    ): GradientDrawable {
        return GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radius.toInt()).toFloat()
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
        parent.addView(
            View(this),
            LinearLayout.LayoutParams(1, dp(height))
        )
    }

    private fun addHeading(value: String) {
        mainLayout.addView(
            text(value, 17f, white, true).apply {
                setPadding(dp(4), dp(12), dp(4), dp(8))
            }
        )
    }

    private fun makeCard(): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(14), dp(14), dp(14))
            background = rounded(card)
        }
    }

    private fun showDashboard() {

        categoryBoxes.clear()

        val scroll = ScrollView(this)

        mainLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(20), dp(16), dp(20))
            setBackgroundColor(bg)
        }

        scroll.addView(mainLayout)
        setContentView(scroll)

        mainLayout.addView(
            text("NIFTY AI PRO", 27f, green, true)
        )

        mainLayout.addView(
            text(
                "PROFESSIONAL MARKET INTELLIGENCE",
                11f, muted, true
            )
        )

        addSpace(mainLayout)

        statusText = text(
            "● CHECKING BACKEND...", 12f, green, true
        )
        mainLayout.addView(statusText)

        // CATEGORY

        addHeading("SELECT MARKET CATEGORY")

        val categoryScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            clipToPadding = false
        }

        val categoryRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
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
                setPadding(dp(6), dp(12), dp(6), dp(12))
                isClickable = true
                isFocusable = true
            }

            val icon = text(item.first, 29f, white, true)
            icon.gravity = Gravity.CENTER

            val label = text(item.second, 11f, green, true)
            label.gravity = Gravity.CENTER
            label.includeFontPadding = false
            label.isSingleLine = true

            box.addView(
                icon,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    dp(42)
                )
            )

            addSpace(box, 8)

            box.addView(
                label,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    dp(25)
                )
            )

            categoryBoxes[item.third] = box

            box.setOnClickListener {
                selectCategory(item.third)
            }

            val params = LinearLayout.LayoutParams(
                dp(112), dp(112)
            )
            params.setMargins(dp(4), dp(2), dp(4), dp(2))
            categoryRow.addView(box, params)
        }

        categoryScroll.addView(categoryRow)
        mainLayout.addView(categoryScroll)

        updateCategoryAppearance()

        // MARKET

        addHeading("CHOOSE MARKET")

        val marketScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
        }

        marketOptions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }

        marketScroll.addView(marketOptions)
        mainLayout.addView(marketScroll)

        selectedMarketText = text(
            "SELECTED MARKET: $market", 14f, green, true
        )
        mainLayout.addView(selectedMarketText)

        // LIVE MARKET PRICE

        addHeading("LIVE MARKET PRICE")

        val liveCard = makeCard()

        liveQuoteStatus = text(
            "● CONNECTING TO UPSTOX",
            12f, yellow, true
        )
        liveCard.addView(liveQuoteStatus)

        addSpace(liveCard, 8)

        livePriceText = text(
            "₹ --",
            30f, green, true
        )
        liveCard.addView(livePriceText)

        addSpace(liveCard, 8)

        liveQuoteDetails = text(
            "Open: --\nHigh: --\nLow: --\nChange: --\nUpdated: --",
            13f, white
        )
        liveCard.addView(liveQuoteDetails)

        addSpace(liveCard, 10)

        val liveRefreshButton = button("REFRESH LIVE PRICE")
        liveRefreshButton.setOnClickListener {
            fetchMarketData()
        }

        liveCard.addView(
            liveRefreshButton,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(44)
            )
        )

        mainLayout.addView(liveCard)

        // SIGNAL

        addHeading("PAPER ANALYSIS SIGNAL")

        val signalCard = makeCard()

        signalStatus = text(
            "● WAITING FOR DATA", 12f, yellow, true
        )
        signalCard.addView(signalStatus)

        addSpace(signalCard, 10)

        signalText = text("HOLD", 25f, yellow, true)
        signalText.gravity = Gravity.CENTER
        signalCard.addView(signalText)

        addSpace(signalCard, 8)

        strengthText = text(
            "Signal Strength: --", 14f, muted, true
        )
        signalCard.addView(strengthText)

        addSpace(signalCard, 8)

        val signalRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }

        listOf(
            Triple("BUY", green, Color.rgb(15, 75, 58)),
            Triple("SELL", red, Color.rgb(90, 35, 45)),
            Triple("HOLD", yellow, Color.rgb(85, 65, 25))
        ).forEach { item ->

            val tile = TextView(this).apply {
                text = item.first
                textSize = 12f
                setTextColor(item.second)
                setTypeface(null, Typeface.BOLD)
                gravity = Gravity.CENTER
                background = rounded(item.third, 12f)
            }

            val params = LinearLayout.LayoutParams(
                0, dp(44), 1f
            )
            params.setMargins(dp(4), 0, dp(4), 0)
            signalRow.addView(tile, params)
        }

        signalCard.addView(signalRow)

        addSpace(signalCard, 10)

        signalMessage = text(
            "Paper analysis only. Historical candle data is required.",
            12f, muted
        )
        signalCard.addView(signalMessage)

        addSpace(signalCard, 12)

        refreshButton = button("REFRESH ANALYSIS")

        refreshButton.setOnClickListener {
            fetchSignal()
            fetchMarketData()
        }

        signalCard.addView(
            refreshButton,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(46)
            )
        )

        mainLayout.addView(signalCard)

        // OVERVIEW

        addHeading("MARKET OVERVIEW")

        val overviewCard = makeCard()

        overviewText = text(
            "Market: $market\n\n" +
            "Timeframe: $timeframe\n" +
            "Price: Waiting for data\n" +
            "RSI 14: --\n" +
            "EMA 9 / 21: --\n" +
            "MACD: --",
            14f, white
        )

        overviewCard.addView(overviewText)
        mainLayout.addView(overviewCard)

        // TIMEFRAME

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
                resetSignal()
                fetchSignal()
            }

            val params = LinearLayout.LayoutParams(
                0, dp(48), 1f
            )
            params.setMargins(dp(4), 0, dp(4), 0)
            timeframeRow.addView(b, params)
        }

        mainLayout.addView(timeframeRow)
        updateTimeframeAppearance()

        // TECHNICAL INDICATORS

        addHeading("TECHNICAL INDICATORS")

        val indicatorCard = makeCard()

        indicatorStatusText = text(
            "● CHECKING INDICATOR CONFIGURATION",
            12f, yellow, true
        )
        indicatorCard.addView(indicatorStatusText)

        addSpace(indicatorCard, 12)

        addIndicatorGroup(
            indicatorCard,
            "MOVING AVERAGES",
            "SMA 20",
            "SMA 50",
            "EMA 9",
            "EMA 21",
            "EMA 50",
            "EMA 200"
        )

        addIndicatorGroup(
            indicatorCard,
            "MOMENTUM INDICATORS",
            "RSI 14",
            "MACD 12 / 26 / 9"
        )

        addIndicatorGroup(
            indicatorCard,
            "VOLATILITY INDICATORS",
            "Bollinger Bands 20 / 2"
        )

        addIndicatorGroup(
            indicatorCard,
            "VOLUME ANALYSIS",
            "VWAP"
        )

        addIndicatorGroup(
            indicatorCard,
            "PRICE LEVEL ANALYSIS",
            "Support",
            "Resistance"
        )

        addIndicatorGroup(
            indicatorCard,
            "CANDLESTICK PATTERNS",
            "Doji",
            "Hammer",
            "Bullish Engulfing",
            "Bearish Engulfing"
        )

        addIndicatorGroup(
            indicatorCard,
            "BREAKOUT ANALYSIS",
            "Breakout",
            "Breakdown"
        )

        addSpace(indicatorCard, 10)

        indicatorCard.addView(
            text(
                "Indicator values will appear after verified " +
                "historical candle data becomes available.",
                12f, muted
            )
        )

        mainLayout.addView(indicatorCard)

        // CHART

        addHeading("CHART ANALYSIS")

        val chartCard = makeCard()

        chartCard.addView(
            text("CHART PREVIEW", 13f, green, true)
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
                "Support: Waiting for data\n" +
                "Resistance: Waiting for data\n" +
                "Pattern: Waiting for candles\n\n" +
                "Sample preview - not live market data.",
                13f, muted
            )
        )

        mainLayout.addView(chartCard)

        // BOTTOM MENU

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

            nav.addView(
                item,
                LinearLayout.LayoutParams(0, dp(48), 1f)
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

    // INDICATOR GROUP UI

    private fun addIndicatorGroup(
        parent: LinearLayout,
        heading: String,
        vararg names: String
    ) {

        parent.addView(
            text(heading, 13f, green, true)
        )

        addSpace(parent, 5)

        names.forEach { name ->

            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(8), dp(9), dp(8), dp(9))
                background = rounded(
                    Color.rgb(24, 39, 65),
                    10f
                )
            }

            val nameText = text(
                name, 13f, white, true
            )

            val valueText = text(
                "WAITING FOR DATA",
                10f, yellow, true
            )
            valueText.gravity = Gravity.END

            row.addView(
                nameText,
                LinearLayout.LayoutParams(0, dp(32), 1f)
            )

            row.addView(
                valueText,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    dp(32)
                )
            )

            parent.addView(row)
            addSpace(parent, 5)
        }

        addSpace(parent, 7)
    }

    // CATEGORY

    private fun selectCategory(newCategory: String) {

        if (newCategory !in markets) return

        category = newCategory
        market = markets[category]!!.first()

        updateCategoryAppearance()
        showMarketOptions()
        updateOverview()
        resetSignal()
        fetchMarketData()
    }

    private fun updateCategoryAppearance() {

        categoryBoxes.forEach { (name, box) ->

            val selected = name == category

            box.background = rounded(
                if (selected) selectedGreen else card,
                16f
            )

            box.alpha = if (selected) 1f else 0.85f
        }
    }

    // BUTTON

    private fun button(label: String): TextView {
        return text(label, 13f, white, true).apply {
            gravity = Gravity.CENTER
            background = rounded(blue, 12f)
            setPadding(dp(8), dp(8), dp(8), dp(8))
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

            item.setTextColor(if (selected) bg else white)
        }
    }

    // MARKET OPTIONS

    private fun showMarketOptions() {

        marketOptions.removeAllViews()

        markets[category]?.forEach { name ->

            val item = text(name, 12f, white, true)
            item.gravity = Gravity.CENTER
            item.setPadding(dp(14), dp(12), dp(14), dp(12))

            item.background = rounded(
                if (market == name) blue else card,
                12f
            )

            item.setOnClickListener {
                market = name
                showMarketOptions()
                updateOverview()
                resetSignal()
                fetchMarketData()
            }

            val params = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                dp(44)
            )

            params.setMargins(dp(3), dp(3), dp(3), dp(3))
            marketOptions.addView(item, params)
        }

        selectedMarketText.text = "SELECTED MARKET: $market"
    }

    // OVERVIEW

    private fun updateOverview() {

        selectedMarketText.text =
            "SELECTED MARKET: $market"

        overviewText.text =
            "Market: $market\n" +
            "Timeframe: $timeframe\n\n" +
            "Price: See Live Market Price card above\n" +
            "RSI 14: --\n" +
            "EMA 9 / 21: --\n" +
            "MACD: --"
    }

    // FETCH LIVE MARKET DATA

    private fun fetchMarketData() {

        if (quoteLoading) return

        val requestedMarket = market

        if (requestedMarket !in listOf("NIFTY 50", "BANK NIFTY")) {
            liveQuoteStatus.text = "● MARKET NOT SUPPORTED"
            liveQuoteStatus.setTextColor(yellow)
            livePriceText.text = "₹ --"
            liveQuoteDetails.text =
                "Live data is currently available for NIFTY 50 and BANK NIFTY."
            return
        }

        quoteLoading = true

        runOnUiThread {
            liveQuoteStatus.text = "● FETCHING LIVE DATA..."
            liveQuoteStatus.setTextColor(yellow)
        }

        thread {

            var price = 0.0
            var open = 0.0
            var high = 0.0
            var low = 0.0
            var change = 0.0
            var timestamp = "--"
            var live = false
            var errorMessage = ""

            try {

                val url = URL(
                    "$baseUrl/market-data/${Uri.encode(requestedMarket)}"
                )

                val connection =
                    url.openConnection() as HttpURLConnection

                connection.connectTimeout = 15000
                connection.readTimeout = 15000
                connection.requestMethod = "GET"

                val code = connection.responseCode

                val stream = if (code in 200..299) {
                    connection.inputStream
                } else {
                    connection.errorStream
                }

                val body = stream?.bufferedReader()?.use {
                    it.readText()
                } ?: ""

                connection.disconnect()

                if (code !in 200..299) {
                    throw Exception("Backend HTTP error: $code")
                }

                val json = JSONObject(body)

                if (json.optString("status") != "success") {
                    throw Exception(
                        json.optString("message", "Market data unavailable")
                    )
                }

                val data = json.getJSONObject("data")

                price = data.optDouble("last_price", 0.0)
                open = data.optDouble("open", 0.0)
                high = data.optDouble("high", 0.0)
                low = data.optDouble("low", 0.0)
                change = data.optDouble("net_change", 0.0)
                timestamp = data.optString("timestamp", "--")
                live = data.optBoolean("live_data", false)

                if (price <= 0.0) {
                    throw Exception("Invalid market price received")
                }

            } catch (e: Exception) {
                errorMessage =
                    e.message ?: "Unable to fetch market data"
            }

            runOnUiThread {

                quoteLoading = false

                if (market != requestedMarket) {
                    return@runOnUiThread
                }

                if (errorMessage.isEmpty()) {

                    liveQuoteStatus.text =
                        if (live) "● UPSTOX LIVE DATA CONNECTED"
                        else "● DATA RECEIVED"

                    liveQuoteStatus.setTextColor(
                        if (live) green else yellow
                    )

                    livePriceText.text =
                        "₹ ${String.format(Locale.US, "%.2f", price)}"

                    livePriceText.setTextColor(
                        if (change >= 0) green else red
                    )

                    liveQuoteDetails.text =
                        "Open: ₹ ${String.format(Locale.US, "%.2f", open)}\n" +
                        "High: ₹ ${String.format(Locale.US, "%.2f", high)}\n" +
                        "Low: ₹ ${String.format(Locale.US, "%.2f", low)}\n" +
                        "Change: ${String.format(Locale.US, "%.2f", change)}\n" +
                        "Updated: $timestamp"

                } else {

                    liveQuoteStatus.text = "● LIVE DATA ERROR"
                    liveQuoteStatus.setTextColor(red)

                    liveQuoteDetails.text = errorMessage
                }
            }
        }
    }

    // SIGNAL RESET

    private fun resetSignal() {

        signalText.text = "HOLD"
        signalText.setTextColor(yellow)

        signalStatus.text = "● WAITING FOR DATA"
        signalStatus.setTextColor(yellow)

        strengthText.text = "Signal Strength: --"

        signalMessage.text =
            "Historical candle data is required for analysis."
    }

    // FETCH SIGNAL

    private fun fetchSignal() {

        if (signalLoading) return

        if (market !in listOf("NIFTY 50", "BANK NIFTY")) {
            signalText.text = "HOLD"
            signalMessage.text =
                "Backend currently supports NIFTY 50 and BANK NIFTY only."
            return
        }

        signalLoading = true

        signalText.text = "LOADING..."
        signalStatus.text = "● REQUESTING DATA"
        signalStatus.setTextColor(yellow)
        signalMessage.text = "Connecting to signal endpoint..."
        refreshButton.text = "PLEASE WAIT"

        val requestedMarket = market
        val requestedTimeframe = timeframe

        thread {

            var resultSignal = ""
            var resultStrength = "--"
            var resultMessage = ""
            var errorMessage = ""

            try {

                val url = URL(
                    "$baseUrl/signals/" +
                    "${Uri.encode(requestedMarket)}/" +
                    "${Uri.encode(requestedTimeframe)}"
                )

                val connection =
                    url.openConnection() as HttpURLConnection

                connection.connectTimeout = 15000
                connection.readTimeout = 15000
                connection.requestMethod = "GET"

                val code = connection.responseCode

                val stream = if (code in 200..299) {
                    connection.inputStream
                } else {
                    connection.errorStream
                }

                val body = stream?.bufferedReader()?.use {
                    it.readText()
                } ?: ""

                connection.disconnect()

                if (code in 200..299) {

                    val json = JSONObject(body)

                    resultSignal =
                        json.optString("signal", "HOLD")
                            .uppercase()

                    resultStrength =
                        json.optString("strength", "--")

                    resultMessage =
                        json.optString(
                            "message",
                            "Backend response received."
                        )

                    if (resultSignal !in
                        listOf("BUY", "SELL", "HOLD")) {

                        resultSignal = ""
                        errorMessage =
                            "No valid signal in backend response."
                    }

                } else {
                    errorMessage = "Backend HTTP error: $code"
                }

            } catch (e: Exception) {
                errorMessage =
                    "Connection error: ${e.message ?: "Unknown error"}"
            }

            runOnUiThread {

                signalLoading = false
                refreshButton.text = "REFRESH ANALYSIS"

                if (market != requestedMarket ||
                    timeframe != requestedTimeframe) {
                    return@runOnUiThread
                }

                if (resultSignal.isNotEmpty()) {

                    signalText.text = resultSignal

                    signalText.setTextColor(
                        when (resultSignal) {
                            "BUY" -> green
                            "SELL" -> red
                            else -> yellow
                        }
                    )

                    signalStatus.text = "● BACKEND RESPONSE RECEIVED"
                    signalStatus.setTextColor(green)

                    strengthText.text =
                        "Signal Strength: $resultStrength"

                    signalMessage.text = resultMessage

                } else {

                    signalText.text = "HOLD"
                    signalText.setTextColor(yellow)

                    signalStatus.text = "● DATA UNAVAILABLE"
                    signalStatus.setTextColor(yellow)

                    strengthText.text = "Signal Strength: --"
                    signalMessage.text = errorMessage
                }
            }
        }
    }

    // INDICATOR CONFIGURATION CHECK

    private fun checkIndicatorConfig() {

        thread {

            var success = false

            try {

                val url = URL("$baseUrl/indicators")

                val connection =
                    url.openConnection() as HttpURLConnection

                connection.connectTimeout = 10000
                connection.readTimeout = 10000
                connection.requestMethod = "GET"

                val code = connection.responseCode

                if (code in 200..299) {
                    val body = connection.inputStream
                        .bufferedReader()
                        .use { it.readText() }

                    val json = JSONObject(body)

                    success =
                        json.optString("engine") ==
                        "MULTI_INDICATOR_ANALYSIS"
                }

                connection.disconnect()

            } catch (e: Exception) {
                success = false
            }

            runOnUiThread {

                indicatorStatusText.text =
                    if (success) {
                        "● INDICATOR CONFIGURATION CONNECTED"
                    } else {
                        "● CONFIGURATION CHECK FAILED"
                    }

                indicatorStatusText.setTextColor(
                    if (success) green else yellow
                )
            }
        }
    }

    // BACKEND HEALTH

    private fun checkBackend() {

        thread {

            try {

                val url = URL("$baseUrl/health")

                val connection =
                    url.openConnection() as HttpURLConnection

                connection.connectTimeout = 10000
                connection.readTimeout = 10000
                connection.requestMethod = "GET"

                val success = connection.responseCode == 200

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
                    statusText.text = "● CONNECTION ERROR"
                    statusText.setTextColor(Color.RED)
                }
            }
        }
    }
}
