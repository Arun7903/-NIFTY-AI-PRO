
package com.niftyaipro.app

import android.app.Activity
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.view.Gravity
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlin.concurrent.thread

class MainActivity : Activity() {

    private val baseUrl = "https://nifty-ai-pro-axk8.onrender.com"

    private val bg = Color.rgb(8, 15, 32)
    private val card = Color.rgb(18, 29, 52)
    private val blue = Color.rgb(45, 130, 255)
    private val green = Color.rgb(35, 210, 135)
    private val white = Color.WHITE
    private val muted = Color.rgb(155, 172, 198)
    private val red = Color.rgb(245, 85, 95)
    private val yellow = Color.rgb(255, 190, 65)

    private lateinit var root: LinearLayout
    private lateinit var categoryRow: LinearLayout
    private lateinit var instrumentRow: LinearLayout
    private lateinit var timeframeRow: LinearLayout
    private lateinit var backendStatus: TextView
    private lateinit var sectionStatus: TextView
    private lateinit var selectedMarketText: TextView
    private lateinit var liveStatus: TextView
    private lateinit var livePrice: TextView
    private lateinit var liveDetails: TextView
    private lateinit var signalStatus: TextView
    private lateinit var signalValue: TextView
    private lateinit var signalStrength: TextView
    private lateinit var signalReasons: TextView
    private lateinit var signalLevels: TextView
    private lateinit var overview: TextView
    private lateinit var indicatorStatus: TextView
    private lateinit var candleStatus: TextView
    private lateinit var chart: CandleChartView
    private lateinit var refreshButton: TextView
    private lateinit var instrumentsCard: LinearLayout

    private lateinit var reportButton: TextView
    private var showingReport = false
    private var reportMarketFilter = "ALL"
    private var reportTimeframeFilter = "ALL"
    private var reportLoading = false
    private var reportRoot: LinearLayout? = null

    private val indicatorRows = linkedMapOf<String, TextView>()
    private val handler = Handler(Looper.getMainLooper())

    private var category = "INDEX"
    private var market = "NIFTY 50"
    private var timeframe = "5 MIN"

    private var marketAnalysisLoading = false
    private var quoteLoading = false
    private var candlesLoading = false
    private var listsLoading = false

    private var top10Stocks = JSONArray()
    private var dayGainers = JSONArray()
    private var commodities = JSONArray()

    data class Candle(
        val timestamp: String,
        val open: Double,
        val high: Double,
        val low: Double,
        val close: Double
    )

    private val autoRefresh = object : Runnable {
        override fun run() {
            if (!showingReport) {
                fetchMarketAnalysis()
                fetchQuote()
                fetchCandles()
            }
            handler.postDelayed(this, 10000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        showDashboard()
        checkBackend()
        fetchSectionLists()
        fetchAll()
        handler.postDelayed(autoRefresh, 10000L)
    }

    override fun onDestroy() {
        handler.removeCallbacks(autoRefresh)
        super.onDestroy()
    }

    override fun onBackPressed() {
        if (showingReport) {
            showDashboard()
            fetchAll()
        } else {
            super.onBackPressed()
        }
    }

    private fun dp(v: Int): Int =
        (v * resources.displayMetrics.density).toInt()

    private fun rounded(color: Int, radius: Int = 16): GradientDrawable =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radius).toFloat()
        }

    private fun makeText(
        value: String,
        size: Float,
        color: Int = white,
        bold: Boolean = false
    ): TextView = TextView(this).apply {
        text = value
        textSize = size
        setTextColor(color)
        if (bold) setTypeface(null, Typeface.BOLD)
        gravity = Gravity.CENTER_VERTICAL
    }

    private fun space(parent: LinearLayout, height: Int = 10) {
        parent.addView(View(this), LinearLayout.LayoutParams(1, dp(height)))
    }

    private fun heading(value: String) {
        root.addView(
            makeText(value, 17f, white, true).apply {
                setPadding(dp(3), dp(14), dp(3), dp(8))
            }
        )
    }

    private fun cardLayout(): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(14), dp(14), dp(14))
            background = rounded(card)
        }

    private fun actionButton(label: String): TextView =
        makeText(label, 13f, white, true).apply {
            gravity = Gravity.CENTER
            background = rounded(blue, 12)
            setPadding(dp(10), dp(10), dp(10), dp(10))
        }

    private fun addFullWidth(
        parent: LinearLayout,
        child: View,
        height: Int = -2
    ) {
        parent.addView(
            child,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                if (height == -2)
                    LinearLayout.LayoutParams.WRAP_CONTENT
                else dp(height)
            )
        )
    }

    private fun horizontalScroller(content: View): HorizontalScrollView =
        HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(content)
        }

    // ---------------------------------------------------------
    // MAIN DASHBOARD
    // ---------------------------------------------------------

    private fun showDashboard() {
        showingReport = false
        reportRoot = null

        val scroll = ScrollView(this)

        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(20), dp(16), dp(22))
            setBackgroundColor(bg)
        }

        scroll.addView(root)
        setContentView(scroll)

        addFullWidth(root, makeText("NIFTY AI PRO", 27f, green, true))
        addFullWidth(
            root,
            makeText(
                "PROFESSIONAL MARKET INTELLIGENCE • PAPER MODE",
                10f, muted, true
            )
        )

        space(root, 8)

        reportButton = actionButton("▤  REPORT • SIGNAL HISTORY & ACCURACY")
        reportButton.setOnClickListener {
            showReportScreen()
        }
        addFullWidth(root, reportButton, 48)

        space(root, 8)

        backendStatus = makeText("● CHECKING BACKEND...", 12f, yellow, true)
        addFullWidth(root, backendStatus)

        heading("MARKET CATEGORY")

        categoryRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        addFullWidth(root, horizontalScroller(categoryRow))
        buildCategoryButtons()

        heading("SELECT INSTRUMENT")

        selectedMarketText = makeText("SELECTED: $market", 13f, green, true)
        addFullWidth(root, selectedMarketText)

        instrumentRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        addFullWidth(root, horizontalScroller(instrumentRow))
        buildInstrumentButtons()

        sectionStatus = makeText("Loading market lists...", 11f, muted)
        addFullWidth(root, sectionStatus)

        instrumentsCard = cardLayout()
        heading("EQUITY WATCHLIST / COMMODITIES")
        addFullWidth(root, instrumentsCard)

        heading("TIMEFRAME")

        timeframeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        addFullWidth(root, timeframeRow)
        buildTimeframeButtons()

        heading("LIVE MARKET PRICE")

        val quoteCard = cardLayout()

        liveStatus = makeText("● CONNECTING TO UPSTOX", 12f, yellow, true)
        addFullWidth(quoteCard, liveStatus)

        space(quoteCard, 7)

        livePrice = makeText("₹ --", 30f, green, true)
        addFullWidth(quoteCard, livePrice)

        space(quoteCard, 6)

        liveDetails = makeText(
            "Open: --\nHigh: --\nLow: --\nChange: --\nUpdated: --",
            12f
        )
        addFullWidth(quoteCard, liveDetails)

        space(quoteCard, 8)

        val quoteRefresh = actionButton("REFRESH LIVE PRICE")
        quoteRefresh.setOnClickListener { fetchQuote() }
        addFullWidth(quoteCard, quoteRefresh, 44)

        addFullWidth(root, quoteCard)

        heading("PAPER ANALYSIS SIGNAL")

        val signalCard = cardLayout()

        signalStatus = makeText("● WAITING FOR DATA", 12f, yellow, true)
        addFullWidth(signalCard, signalStatus)

        space(signalCard, 8)

        signalValue = makeText("HOLD", 28f, yellow, true).apply {
            gravity = Gravity.CENTER
        }
        addFullWidth(signalCard, signalValue)

        space(signalCard, 5)

        signalStrength = makeText("Rule strength: --", 13f, muted, true)
        addFullWidth(signalCard, signalStrength)

        space(signalCard, 8)

        signalLevels = makeText(
            "Entry: --\nTarget 1: --\nTarget 2: --\nStop Loss: --",
            13f, white
        )
        addFullWidth(signalCard, signalLevels)

        space(signalCard, 8)

        signalReasons = makeText(
            "Analysis reasons will appear here.",
            12f, muted
        )
        addFullWidth(signalCard, signalReasons)

        space(signalCard, 10)

        refreshButton = actionButton("REFRESH ANALYSIS")
        refreshButton.setOnClickListener { fetchAll() }
        addFullWidth(signalCard, refreshButton, 46)

        addFullWidth(root, signalCard)

        heading("MARKET OVERVIEW")

        val overviewCard = cardLayout()

        overview = makeText(
            "Market: $market\nTimeframe: $timeframe\nPrice: --\nRSI 14: --\nEMA 9 / 21: --\nMACD: --",
            13f
        )
        addFullWidth(overviewCard, overview)
        addFullWidth(root, overviewCard)

        heading("TECHNICAL INDICATORS")

        val indicatorCard = cardLayout()

        indicatorStatus = makeText(
            "● WAITING FOR MARKET ANALYSIS",
            12f, yellow, true
        )
        addFullWidth(indicatorCard, indicatorStatus)

        space(indicatorCard, 10)

        listOf(
            "SMA 20", "SMA 50", "SMA 200",
            "EMA 9", "EMA 21", "EMA 50", "EMA 200",
            "RSI 14", "MACD", "MACD Signal", "MACD Histogram",
            "Bollinger Upper", "Bollinger Middle", "Bollinger Lower",
            "ATR 14", "Support", "Resistance",
            "Candlestick Pattern", "Breakout / Breakdown"
        ).forEach {
            addIndicatorRow(indicatorCard, it)
        }

        addFullWidth(root, indicatorCard)

        heading("REAL CANDLESTICK CHART")

        val chartCard = cardLayout()

        candleStatus = makeText("● LOADING CANDLES...", 12f, yellow, true)
        addFullWidth(chartCard, candleStatus)

        space(chartCard, 10)

        chart = CandleChartView()
        addFullWidth(chartCard, chart, 270)

        space(chartCard, 8)

        addFullWidth(
            chartCard,
            makeText(
                "GREEN: CLOSE ≥ OPEN  |  RED: CLOSE < OPEN",
                10f, muted, true
            )
        )

        addFullWidth(root, chartCard)

        space(root, 15)

        addFullWidth(
            root,
            makeText(
                "Educational paper analysis only • No real orders • No guaranteed predictions",
                10f, muted
            )
        )
    }

    // ---------------------------------------------------------
    // REPORT SCREEN
    // ---------------------------------------------------------

    private fun showReportScreen() {
        showingReport = true

        val scroll = ScrollView(this)

        val reportLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(20), dp(16), dp(24))
            setBackgroundColor(bg)
        }

        reportRoot = reportLayout

        scroll.addView(reportLayout)
        setContentView(scroll)

        addFullWidth(
            reportLayout,
            makeText("NIFTY AI PRO", 25f, green, true)
        )

        addFullWidth(
            reportLayout,
            makeText("SIGNAL REPORT & PERFORMANCE", 11f, muted, true)
        )

        space(reportLayout, 12)

        val back = actionButton("← BACK TO DASHBOARD")
        back.setOnClickListener {
            showDashboard()
            fetchAll()
        }
        addFullWidth(reportLayout, back, 46)

        space(reportLayout, 12)

        addFullWidth(
            reportLayout,
            makeText("MARKET FILTER", 15f, white, true)
        )

        val marketFilters = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }

        addFullWidth(reportLayout, horizontalScroller(marketFilters))

        val marketOptions = listOf(
            "ALL", "NIFTY 50", "BANK NIFTY"
        )

        marketOptions.forEach { option ->
            val button = makeText(option, 11f, white, true).apply {
                gravity = Gravity.CENTER
                background = rounded(
                    if (reportMarketFilter == option) green else card,
                    10
                )
                setTextColor(
                    if (reportMarketFilter == option) bg else white
                )
                setPadding(dp(12), dp(11), dp(12), dp(11))

                setOnClickListener {
                    reportMarketFilter = option
                    showReportScreen()
                    fetchReport()
                }
            }

            val params = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                dp(42)
            )
            params.setMargins(0, 0, dp(6), 0)
            marketFilters.addView(button, params)
        }

        space(reportLayout, 10)

        addFullWidth(
            reportLayout,
            makeText("TIMEFRAME FILTER", 15f, white, true)
        )

        val timeframeFilters = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }

        addFullWidth(reportLayout, timeframeFilters)

        listOf("ALL", "5 MIN", "15 MIN").forEach { option ->
            val button = makeText(option, 12f, white, true).apply {
                gravity = Gravity.CENTER
                background = rounded(
                    if (reportTimeframeFilter == option) green else card,
                    10
                )
                setTextColor(
                    if (reportTimeframeFilter == option) bg else white
                )
                setPadding(dp(12), dp(11), dp(12), dp(11))

                setOnClickListener {
                    reportTimeframeFilter = option
                    showReportScreen()
                    fetchReport()
                }
            }

            val params = LinearLayout.LayoutParams(
                0, dp(42), 1f
            )
            params.setMargins(dp(3), 0, dp(3), 0)
            timeframeFilters.addView(button, params)
        }

        space(reportLayout, 15)

        val refresh = actionButton("↻  REFRESH REPORT")
        refresh.setOnClickListener { fetchReport() }
        addFullWidth(reportLayout, refresh, 46)

        space(reportLayout, 12)

        addFullWidth(
            reportLayout,
            makeText("OVERALL PERFORMANCE", 17f, green, true)
        )

        val accuracyCard = cardLayout()
        accuracyCard.tag = "accuracy_card"

        addFullWidth(
            accuracyCard,
            makeText("Loading accuracy...", 12f, yellow, true)
        )

        addFullWidth(reportLayout, accuracyCard)

        space(reportLayout, 14)

        addFullWidth(
            reportLayout,
            makeText("BUY PERFORMANCE", 16f, green, true)
        )

        val buyCard = cardLayout()
        buyCard.tag = "buy_card"

        addFullWidth(
            buyCard,
            makeText("Loading BUY report...", 12f, yellow)
        )

        addFullWidth(reportLayout, buyCard)

        space(reportLayout, 12)

        addFullWidth(
            reportLayout,
            makeText("SELL PERFORMANCE", 16f, red, true)
        )

        val sellCard = cardLayout()
        sellCard.tag = "sell_card"

        addFullWidth(
            sellCard,
            makeText("Loading SELL report...", 12f, yellow)
        )

        addFullWidth(reportLayout, sellCard)

        space(reportLayout, 15)

        addFullWidth(
            reportLayout,
            makeText("SIGNAL HISTORY", 18f, green, true)
        )

        addFullWidth(
            reportLayout,
            makeText(
                "BUY and SELL paper-analysis records",
                11f, muted
            )
        )

        space(reportLayout, 8)

        val historyContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            tag = "history_container"
        }

        addFullWidth(reportLayout, historyContainer)

        space(reportLayout, 15)

        addFullWidth(
            reportLayout,
            makeText(
                "Accuracy is calculated from recorded closed outcomes. " +
                    "ACTIVE and ambiguous records are not counted as wins or losses.",
                10f, muted
            )
        )

        fetchReport()
    }

    private fun fetchReport() {
        if (!showingReport || reportLoading) return

        reportLoading = true

        val requestedMarket = reportMarketFilter
        val requestedTimeframe = reportTimeframeFilter

        thread {
            var historyJson: JSONObject? = null
            var accuracyJson: JSONObject? = null
            var error = ""

            try {
                val marketQuery =
                    if (requestedMarket != "ALL")
                        "&market=${Uri.encode(requestedMarket)}"
                    else ""

                historyJson = fetchJson(
                    "/signal-history?limit=200$marketQuery"
                )

                val accuracyQuery = buildString {
                    if (requestedMarket != "ALL") {
                        append("&market=${Uri.encode(requestedMarket)}")
                    }
                    if (requestedTimeframe != "ALL") {
                        append("&timeframe=${Uri.encode(requestedTimeframe)}")
                    }
                }

                accuracyJson = fetchJson(
                    "/signal-accuracy?${
                        accuracyQuery.removePrefix("&")
                    }"
                )

            } catch (e: Exception) {
                error = e.message ?: "Report loading failed"
            }

            runOnUiThread {
                reportLoading = false

                if (!showingReport ||
                    requestedMarket != reportMarketFilter ||
                    requestedTimeframe != reportTimeframeFilter
                ) return@runOnUiThread

                if (error.isNotEmpty()) {
                    showReportError(error)
                    return@runOnUiThread
                }

                if (historyJson != null && accuracyJson != null) {
                    renderReport(historyJson!!, accuracyJson!!)
                }
            }
        }
    }

    private fun showReportError(message: String) {
        val layout = reportRoot ?: return

        val history = layout.findViewWithTag<LinearLayout>(
            "history_container"
        )

        history?.removeAllViews()

        addListLine(
            history ?: layout,
            "REPORT NOT AVAILABLE",
            message,
            false
        )
    }

    private fun renderReport(
        historyJson: JSONObject,
        accuracyJson: JSONObject
    ) {
        val layout = reportRoot ?: return

        val accuracy = accuracyJson.optJSONObject("accuracy")
            ?: accuracyJson

        val buy = accuracy.optJSONObject("BUY") ?: JSONObject()
        val sell = accuracy.optJSONObject("SELL") ?: JSONObject()

        val buyWins = buy.optInt("wins", 0)
        val sellWins = sell.optInt("wins", 0)
        val buyLosses = buy.optInt("losses", 0)
        val sellLosses = sell.optInt("losses", 0)

        val totalWins = buyWins + sellWins
        val totalLosses = buyLosses + sellLosses
        val closed = totalWins + totalLosses

        val overallAccuracy = if (closed > 0) {
            totalWins * 100.0 / closed
        } else {
            Double.NaN
        }

        val accuracyCard = layout.findViewWithTag<LinearLayout>(
            "accuracy_card"
        )
        accuracyCard?.removeAllViews()

        addReportMetric(
            accuracyCard,
            "OVERALL ACCURACY",
            if (overallAccuracy.isNaN())
                "--"
            else
                String.format(Locale.US, "%.2f%%", overallAccuracy),
            green
        )

        addReportMetric(
            accuracyCard,
            "TOTAL WINS",
            totalWins.toString(),
            green
        )

        addReportMetric(
            accuracyCard,
            "TOTAL LOSSES",
            totalLosses.toString(),
            red
        )

        addReportMetric(
            accuracyCard,
            "CLOSED SIGNALS",
            closed.toString(),
            white
        )

        addReportMetric(
            accuracyCard,
            "ACTIVE SIGNALS",
            buy.optInt("active", 0).plus(
                sell.optInt("active", 0)
            ).toString(),
            yellow
        )

        val buyCard = layout.findViewWithTag<LinearLayout>("buy_card")
        buyCard?.removeAllViews()

        addReportMetric(
            buyCard,
            "BUY ACCURACY",
            accuracyPercent(buy),
            green
        )

        addReportMetric(buyCard, "BUY WINS", buyWins.toString(), green)
        addReportMetric(buyCard, "BUY LOSSES", buyLosses.toString(), red)
        addReportMetric(
            buyCard,
            "BUY ACTIVE",
            buy.optInt("active", 0).toString(),
            yellow
        )

        val sellCard = layout.findViewWithTag<LinearLayout>("sell_card")
        sellCard?.removeAllViews()

        addReportMetric(
            sellCard,
            "SELL ACCURACY",
            accuracyPercent(sell),
            red
        )

        addReportMetric(sellCard, "SELL WINS", sellWins.toString(), green)
        addReportMetric(sellCard, "SELL LOSSES", sellLosses.toString(), red)
        addReportMetric(
            sellCard,
            "SELL ACTIVE",
            sell.optInt("active", 0).toString(),
            yellow
        )

        val historyContainer =
            layout.findViewWithTag<LinearLayout>("history_container")

        historyContainer?.removeAllViews()

        val historyArray =
            historyJson.optJSONArray("history")
                ?: historyJson.optJSONArray("signals")
                ?: JSONArray()

        val filtered = mutableListOf<JSONObject>()

        for (i in 0 until historyArray.length()) {
            val item = historyArray.optJSONObject(i) ?: continue

            val itemTimeframe = item.optString("timeframe", "")
            if (reportTimeframeFilter != "ALL" &&
                itemTimeframe != reportTimeframeFilter
            ) continue

            filtered.add(item)
        }

        if (filtered.isEmpty()) {
            addListLine(
                historyContainer ?: layout,
                "NO SIGNAL RECORDS YET",
                "BUY/SELL paper-analysis records will appear here when saved by the backend.",
                null
            )
        } else {
            filtered.forEach { item ->
                addSignalHistoryCard(historyContainer ?: layout, item)
            }
        }
    }

    private fun accuracyPercent(data: JSONObject): String {
        val value = data.optDouble("accuracy_percent", Double.NaN)
        return if (value.isNaN() || !value.isFinite()) {
            "--"
        } else {
            String.format(Locale.US, "%.2f%%", value)
        }
    }

    private fun addReportMetric(
        parent: LinearLayout?,
        label: String,
        value: String,
        color: Int
    ) {
        if (parent == null) return

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(7), dp(7), dp(7), dp(7))
        }

        val left = makeText(label, 12f, muted, true)
        val right = makeText(value, 14f, color, true).apply {
            gravity = Gravity.END
        }

        row.addView(left, LinearLayout.LayoutParams(0, dp(32), 1f))
        row.addView(
            right,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                dp(32)
            )
        )

        addFullWidth(parent, row)
    }

    private fun firstString(
        json: JSONObject,
        vararg keys: String
    ): String {
        for (key in keys) {
            val value = json.optString(key, "")
            if (value.isNotBlank() && value != "null") return value
        }
        return "--"
    }

    private fun firstNumber(
        json: JSONObject,
        vararg keys: String
    ): String {
        for (key in keys) {
            if (json.has(key) && !json.isNull(key)) {
                val value = json.optDouble(key, Double.NaN)
                if (value.isFinite()) return formatNumber(value)
            }
        }
        return "--"
    }

    private fun addSignalHistoryCard(
        parent: LinearLayout,
        item: JSONObject
    ) {
        val signal = firstString(
            item, "signal_type", "signal", "type"
        ).uppercase(Locale.US)

        val status = firstString(item, "status").uppercase(Locale.US)
        val outcome = firstString(item, "outcome").uppercase(Locale.US)
        val itemMarket = firstString(item, "market")
        val itemTimeframe = firstString(item, "timeframe")
        val created = firstString(
            item, "created_at", "timestamp", "created"
        )

        val signalColor = when (signal) {
            "BUY" -> green
            "SELL" -> red
            else -> yellow
        }

        val statusColor = when (status) {
            "ACTIVE" -> green
            "TARGET_1_HIT" -> yellow
            "TARGET_2_HIT", "STOP_AFTER_TARGET_1" -> green
            "STOP_LOSS_HIT" -> red
            "SUPERSEDED" -> muted
            "AMBIGUOUS" -> yellow
            else -> white
        }

        val box = cardLayout()

        val titleRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val title = makeText(
            "$signal  •  $itemMarket",
            14f, signalColor, true
        )

        titleRow.addView(title, LinearLayout.LayoutParams(0, dp(34), 1f))

        val badge = makeText(status, 10f, statusColor, true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(6), dp(8), dp(6))
            background = rounded(Color.rgb(30, 48, 70), 8)
        }

        titleRow.addView(
            badge,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                dp(30)
            )
        )

        addFullWidth(box, titleRow)

        addFullWidth(
            box,
            makeText(
                "Timeframe: $itemTimeframe\nCreated: $created",
                10f, muted
            )
        )

        space(box, 7)

        addFullWidth(
            box,
            makeText(
                "Entry: ${firstNumber(item, "entry", "entry_price")}\n" +
                    "Target 1: ${firstNumber(item, "target_1", "target1")}\n" +
                    "Target 2: ${firstNumber(item, "target_2", "target2")}\n" +
                    "Stop Loss: ${firstNumber(item, "stop_loss", "sl")}",
                12f, white
            )
        )

        space(box, 6)

        addFullWidth(
            box,
            makeText(
                "Outcome: $outcome",
                11f,
                if (outcome == "LOSS") red else green,
                true
            )
        )

        addFullWidth(parent, box)
        space(parent, 8)
    }

    // ---------------------------------------------------------
    // CATEGORY AND INSTRUMENT BUTTONS
    // ---------------------------------------------------------

    private fun buildCategoryButtons() {
        categoryRow.removeAllViews()

        listOf("INDEX", "EQUITY", "COMMODITY").forEach { item ->
            val b = makeText(item, 12f, white, true).apply {
                gravity = Gravity.CENTER
                background = rounded(
                    if (category == item) blue else card,
                    12
                )
                setPadding(dp(15), dp(12), dp(15), dp(12))

                setOnClickListener {
                    if (category != item) {
                        category = item

                        market = when (item) {
                            "INDEX" -> "NIFTY 50"
                            "EQUITY" -> "RELIANCE"
                            else -> "GOLD"
                        }

                        buildCategoryButtons()
                        buildInstrumentButtons()

                        selectedMarketText.text = "SELECTED: $market"
                        renderInstrumentLists()
                        resetDisplayedData()
                        fetchAll()
                    }
                }
            }

            val p = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                dp(44)
            )
            p.setMargins(0, 0, dp(7), 0)
            categoryRow.addView(b, p)
        }
    }

    private fun buildInstrumentButtons() {
        instrumentRow.removeAllViews()

        val names = when (category) {
            "INDEX" -> listOf("NIFTY 50", "BANK NIFTY")

            "EQUITY" -> {
                val fromApi = mutableListOf<String>()

                for (i in 0 until top10Stocks.length()) {
                    val s = top10Stocks.optJSONObject(i)
                        ?.optString("symbol").orEmpty()

                    if (s.isNotBlank()) fromApi.add(s)
                }

                if (fromApi.isEmpty())
                    listOf("RELIANCE", "HDFCBANK", "ICICIBANK")
                else fromApi
            }

            else -> listOf(
                "GOLD", "SILVER", "CRUDE OIL", "NATURAL GAS"
            )
        }

        names.forEach { name ->
            val b = makeText(name, 11f, white, true).apply {
                gravity = Gravity.CENTER
                background = rounded(
                    if (market == name) green else card,
                    11
                )
                setTextColor(if (market == name) bg else white)
                setPadding(dp(12), dp(11), dp(12), dp(11))

                setOnClickListener {
                    if (market != name) {
                        market = name
                        selectedMarketText.text = "SELECTED: $market"
                        buildInstrumentButtons()
                        resetDisplayedData()
                        fetchAll()
                    }
                }
            }

            val p = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                dp(42)
            )
            p.setMargins(0, 0, dp(7), 0)
            instrumentRow.addView(b, p)
        }
    }

    private fun buildTimeframeButtons() {
        timeframeRow.removeAllViews()

        listOf("5 MIN", "15 MIN").forEach { tf ->
            val b = makeText(tf, 13f, white, true).apply {
                gravity = Gravity.CENTER
                background = rounded(
                    if (timeframe == tf) green else blue,
                    12
                )
                setTextColor(if (timeframe == tf) bg else white)

                setOnClickListener {
                    if (timeframe != tf) {
                        timeframe = tf
                        buildTimeframeButtons()
                        resetDisplayedData()
                        fetchAll()
                    }
                }
            }

            val p = LinearLayout.LayoutParams(0, dp(46), 1f)
            p.setMargins(dp(3), 0, dp(3), 0)
            timeframeRow.addView(b, p)
        }
    }

    private fun addIndicatorRow(
        parent: LinearLayout,
        name: String
    ) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(9), dp(7), dp(9), dp(7))
            background = rounded(Color.rgb(24, 39, 65), 9)
        }

        val label = makeText(name, 12f, white, true)

        val value = makeText("--", 12f, yellow, true).apply {
            gravity = Gravity.END
        }

        row.addView(label, LinearLayout.LayoutParams(0, dp(30), 1f))
        row.addView(
            value,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                dp(30)
            )
        )

        addFullWidth(parent, row)
        space(parent, 4)

        indicatorRows[name] = value
    }

    private fun resetDisplayedData() {
        signalStatus.text = "● LOADING SELECTED MARKET"
        signalValue.text = "HOLD"
        signalValue.setTextColor(yellow)
        signalStrength.text = "Rule strength: --"

        signalLevels.text =
            "Entry: --\nTarget 1: --\nTarget 2: --\nStop Loss: --"

        signalReasons.text = "Waiting for updated paper analysis..."

        indicatorRows.values.forEach {
            it.text = "--"
            it.setTextColor(yellow)
        }

        indicatorStatus.text = "● WAITING FOR MARKET ANALYSIS"
        candleStatus.text = "● LOADING CANDLES..."

        chart.setCandles(emptyList())

        livePrice.text = "₹ --"
        liveDetails.text =
            "Open: --\nHigh: --\nLow: --\nChange: --\nUpdated: --"
    }

    // ---------------------------------------------------------
    // API HELPERS
    // ---------------------------------------------------------

    private fun fetchAll() {
        fetchMarketAnalysis()
        fetchQuote()
        fetchCandles()
    }

    private fun formatNumber(value: Double): String =
        if (!value.isFinite() || value.isNaN()) "--"
        else String.format(Locale.US, "%,.2f", value)

    private fun fetchJson(path: String): JSONObject {
        val connection =
            (URL("$baseUrl$path").openConnection() as HttpURLConnection).apply {
                connectTimeout = 20000
                readTimeout = 25000
                requestMethod = "GET"
            }

        try {
            val code = connection.responseCode

            val stream =
                if (code in 200..299)
                    connection.inputStream
                else
                    connection.errorStream

            val body = stream?.bufferedReader()?.use {
                it.readText()
            } ?: ""

            if (code !in 200..299) {
                throw Exception("HTTP $code: $body")
            }

            return JSONObject(body)

        } finally {
            connection.disconnect()
        }
    }

    // ---------------------------------------------------------
    // EQUITY AND COMMODITY LISTS
    // ---------------------------------------------------------

    private fun fetchSectionLists() {
        if (listsLoading) return
        listsLoading = true

        thread {
            var error = ""

            try {
                val top = fetchJson("/equity/top10")
                val gain = fetchJson("/equity/day-gainers")
                val comm = fetchJson("/commodity/list")

                if (top.optString("status") == "success") {
                    top10Stocks =
                        top.optJSONArray("stocks") ?: JSONArray()
                }

                if (gain.optString("status") == "success") {
                    dayGainers =
                        gain.optJSONArray("gainers") ?: JSONArray()
                }

                if (comm.optString("status") == "success") {
                    commodities =
                        comm.optJSONArray("commodities") ?: JSONArray()
                }

            } catch (e: Exception) {
                error = e.message ?: "List API error"
            }

            runOnUiThread {
                listsLoading = false

                if (showingReport) return@runOnUiThread

                buildInstrumentButtons()
                renderInstrumentLists()

                sectionStatus.text =
                    if (error.isEmpty())
                        "● EQUITY & COMMODITY LISTS LOADED"
                    else
                        "● LIST WARNING: $error"

                sectionStatus.setTextColor(
                    if (error.isEmpty()) green else yellow
                )
            }
        }
    }

    private fun addListLine(
        parent: LinearLayout,
        title: String,
        detail: String,
        positive: Boolean? = null,
        onClick: (() -> Unit)? = null
    ) {
        val line = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(9), dp(8), dp(9), dp(8))
            background = rounded(Color.rgb(24, 39, 65), 9)

            if (onClick != null) {
                setOnClickListener { onClick() }
            }
        }

        val titleColor = when (positive) {
            true -> green
            false -> red
            null -> white
        }

        addFullWidth(line, makeText(title, 12f, titleColor, true))
        addFullWidth(line, makeText(detail, 10f, muted))

        addFullWidth(parent, line)
        space(parent, 5)
    }

    private fun renderInstrumentLists() {
        if (!::instrumentsCard.isInitialized) return

        instrumentsCard.removeAllViews()

        if (category == "EQUITY") {
            addFullWidth(
                instrumentsCard,
                makeText("TOP 10 CONFIGURED STOCKS", 12f, green, true)
            )

            for (i in 0 until top10Stocks.length()) {
                val item = top10Stocks.optJSONObject(i) ?: continue

                val symbol = item.optString("symbol")
                val price = item.optDouble("last_price", 0.0)
                val change = item.optDouble("net_change", 0.0)

                addListLine(
                    instrumentsCard,
                    "$symbol  •  ₹${formatNumber(price)}",
                    "Change: ${formatNumber(change)}  |  " +
                        if (item.optBoolean("live_data")) "LIVE" else "DATA",
                    change >= 0
                ) {
                    selectInstrument(symbol)
                }
            }

            space(instrumentsCard, 8)

            addFullWidth(
                instrumentsCard,
                makeText(
                    "DAY GAINERS • CONFIGURED NIFTY 50 WATCHLIST",
                    12f, green, true
                )
            )

            for (i in 0 until dayGainers.length()) {
                val item = dayGainers.optJSONObject(i) ?: continue

                val symbol = item.optString("symbol")
                val pct = item.optDouble("change_percent", 0.0)

                addListLine(
                    instrumentsCard,
                    "$symbol  •  ${String.format(Locale.US, "%.2f", pct)}%",
                    "Price: ₹${formatNumber(item.optDouble("last_price", 0.0))}  |  " +
                        "Volume: ${item.optLong("volume")}",
                    pct >= 0
                ) {
                    selectInstrument(symbol)
                }
            }

            addFullWidth(
                instrumentsCard,
                makeText(
                    "Note: Lists are configured universes, not the full NSE market ranking.",
                    10f, muted
                )
            )

        } else if (category == "COMMODITY") {
            addFullWidth(
                instrumentsCard,
                makeText(
                    "MCX FUTURES • NEAREST NON-EXPIRED CONTRACT",
                    12f, green, true
                )
            )

            for (i in 0 until commodities.length()) {
                val item = commodities.optJSONObject(i) ?: continue

                val name = item.optString("name")
                val symbol = item.optString("symbol")
                val price = item.optDouble("last_price", 0.0)
                val change = item.optDouble("net_change", 0.0)

                addListLine(
                    instrumentsCard,
                    "$name  •  ₹${formatNumber(price)}",
                    "$symbol  |  Change: ${formatNumber(change)}  |  " +
                        if (item.optBoolean("live_data")) "LIVE" else "DATA",
                    change >= 0
                ) {
                    selectInstrument(name)
                }
            }

        } else {
            addFullWidth(
                instrumentsCard,
                makeText("INDEX MARKET", 12f, green, true)
            )

            addListLine(
                instrumentsCard, "NIFTY 50", "NSE Index"
            ) {
                selectInstrument("NIFTY 50")
            }

            addListLine(
                instrumentsCard, "BANK NIFTY", "NSE Bank Index"
            ) {
                selectInstrument("BANK NIFTY")
            }
        }
    }

    private fun selectInstrument(name: String) {
        market = name
        selectedMarketText.text = "SELECTED: $market"
        buildInstrumentButtons()
        resetDisplayedData()
        fetchAll()
    }

    // ---------------------------------------------------------
    // MARKET ANALYSIS
    // ---------------------------------------------------------

    private fun setIndicator(
        name: String,
        value: String,
        color: Int = white
    ) {
        indicatorRows[name]?.apply {
            text = value
            setTextColor(color)
        }
    }

    private fun fetchMarketAnalysis() {
        if (marketAnalysisLoading || showingReport) return

        marketAnalysisLoading = true

        val requestedMarket = market
        val requestedTimeframe = timeframe

        signalStatus.text = "● FETCHING PAPER ANALYSIS..."
        signalStatus.setTextColor(yellow)
        refreshButton.text = "PLEASE WAIT"

        thread {
            var json: JSONObject? = null
            var error = ""

            try {
                json = fetchJson(
                    "/market-analysis/${Uri.encode(requestedMarket)}/" +
                        Uri.encode(requestedTimeframe)
                )

                if (json?.optString("status") != "success") {
                    throw Exception(
                        json?.optString(
                            "message",
                            "Analysis unsuccessful"
                        )
                    )
                }

            } catch (e: Exception) {
                error = e.message ?: "Analysis request failed"
            }

            runOnUiThread {
                marketAnalysisLoading = false

                if (showingReport) return@runOnUiThread

                refreshButton.text = "REFRESH ANALYSIS"

                if (market != requestedMarket ||
                    timeframe != requestedTimeframe
                ) return@runOnUiThread

                if (json != null && error.isEmpty()) {
                    renderAnalysis(json!!)
                } else {
                    signalStatus.text = "● ANALYSIS NOT AVAILABLE"
                    signalStatus.setTextColor(red)
                    signalReasons.text =
                        error +
                            "\nThis instrument/timeframe may not be supported by the backend."

                    indicatorStatus.text =
                        "● INDICATOR DATA UNAVAILABLE"
                    indicatorStatus.setTextColor(red)
                }
            }
        }
    }

    private fun renderAnalysis(json: JSONObject) {
        val indicators = json.optJSONObject("indicators")
        val analysis = json.optJSONObject("analysis")

        val sma = indicators?.optJSONObject("SMA")
        val ema = indicators?.optJSONObject("EMA")
        val macd = indicators?.optJSONObject("MACD")
        val bands = indicators?.optJSONObject("BOLLINGER_BANDS")
        val sr = indicators?.optJSONObject("SUPPORT_RESISTANCE")
        val breakout = indicators?.optJSONObject("BREAKOUT_BREAKDOWN")
        val patterns = indicators?.optJSONArray("CANDLESTICK_PATTERNS")

        val currentClose =
            indicators?.optDouble("current_close", 0.0) ?: 0.0

        val rsi = indicators?.optDouble("RSI_14", 0.0) ?: 0.0
        val atr = indicators?.optDouble("ATR_14", 0.0) ?: 0.0

        val signal = analysis?.optString("signal", "HOLD") ?: "HOLD"
        val score = analysis?.optInt("score", 0) ?: 0
        val confidence =
            analysis?.optInt("confidence_percent", 0) ?: 0

        signalValue.text = signal

        signalValue.setTextColor(
            when (signal) {
                "BUY" -> green
                "SELL" -> red
                else -> yellow
            }
        )

        signalStatus.text =
            "● PAPER ANALYSIS • ${json.optInt("candle_count")} CANDLES"

        signalStatus.setTextColor(green)

        signalStrength.text =
            "Rule score: $score  |  Rule strength: $confidence%"

        val entry =
            analysis?.optDouble("entry_price", Double.NaN) ?: Double.NaN

        val target1 =
            analysis?.optDouble("target_1", Double.NaN) ?: Double.NaN

        val target2 =
            analysis?.optDouble("target_2", Double.NaN) ?: Double.NaN

        val stop =
            analysis?.optDouble("stop_loss", Double.NaN) ?: Double.NaN

        signalLevels.text =
            if (signal == "HOLD") {
                "Entry: Not applicable\nTarget 1: Not applicable\n" +
                    "Target 2: Not applicable\nStop Loss: Not applicable"
            } else {
                "Entry: ${formatNumber(entry)}\n" +
                    "Target 1: ${formatNumber(target1)}\n" +
                    "Target 2: ${formatNumber(target2)}\n" +
                    "Stop Loss: ${formatNumber(stop)}"
            }

        val reasons = analysis?.optJSONArray("reasons")

        signalReasons.text = buildString {
            append("Analysis reasons:\n")

            if (reasons != null && reasons.length() > 0) {
                for (i in 0 until reasons.length()) {
                    append("• ")
                        .append(reasons.optString(i))
                        .append('\n')
                }
            } else {
                append("No additional reason supplied.")
            }

            append("\n")
                .append(
                    analysis?.optString(
                        "note",
                        "Paper analysis only."
                    )
                )
        }

        setIndicator(
            "SMA 20",
            formatNumber(sma?.optDouble("20", 0.0) ?: 0.0)
        )
        setIndicator(
            "SMA 50",
            formatNumber(sma?.optDouble("50", 0.0) ?: 0.0)
        )
        setIndicator(
            "SMA 200",
            formatNumber(sma?.optDouble("200", 0.0) ?: 0.0)
        )

        setIndicator(
            "EMA 9",
            formatNumber(ema?.optDouble("9", 0.0) ?: 0.0)
        )
        setIndicator(
            "EMA 21",
            formatNumber(ema?.optDouble("21", 0.0) ?: 0.0)
        )
        setIndicator(
            "EMA 50",
            formatNumber(ema?.optDouble("50", 0.0) ?: 0.0)
        )
        setIndicator(
            "EMA 200",
            formatNumber(ema?.optDouble("200", 0.0) ?: 0.0)
        )

        setIndicator("RSI 14", formatNumber(rsi))

        setIndicator(
            "MACD",
            formatNumber(macd?.optDouble("macd", 0.0) ?: 0.0)
        )
        setIndicator(
            "MACD Signal",
            formatNumber(macd?.optDouble("signal", 0.0) ?: 0.0)
        )
        setIndicator(
            "MACD Histogram",
            formatNumber(macd?.optDouble("histogram", 0.0) ?: 0.0)
        )

        setIndicator(
            "Bollinger Upper",
            formatNumber(bands?.optDouble("upper", 0.0) ?: 0.0)
        )
        setIndicator(
            "Bollinger Middle",
            formatNumber(bands?.optDouble("middle", 0.0) ?: 0.0)
        )
        setIndicator(
            "Bollinger Lower",
            formatNumber(bands?.optDouble("lower", 0.0) ?: 0.0)
        )

        setIndicator("ATR 14", formatNumber(atr))

        setIndicator(
            "Support",
            formatNumber(sr?.optDouble("support", 0.0) ?: 0.0)
        )
        setIndicator(
            "Resistance",
            formatNumber(sr?.optDouble("resistance", 0.0) ?: 0.0)
        )

        val patternText =
            if (patterns == null || patterns.length() == 0)
                "None detected"
            else
                (0 until patterns.length()).joinToString(", ") {
                    patterns.optString(it)
                }

        setIndicator("Candlestick Pattern", patternText)

        setIndicator(
            "Breakout / Breakdown",
            breakout?.optString("status", "Unavailable")
                ?: "Unavailable"
        )

        indicatorStatus.text =
            "● 9 INDICATOR GROUPS RECEIVED • VWAP NOT USED"

        indicatorStatus.setTextColor(green)

        overview.text =
            "Market: $market\n" +
                "Category: ${json.optString("category", category)}\n" +
                "Timeframe: $timeframe\n" +
                "Historical close: ${formatNumber(currentClose)}\n" +
                "RSI 14: ${formatNumber(rsi)}\n" +
                "EMA 9 / 21: " +
                "${formatNumber(ema?.optDouble("9", 0.0) ?: 0.0)} / " +
                "${formatNumber(ema?.optDouble("21", 0.0) ?: 0.0)}\n" +
                "MACD: ${formatNumber(macd?.optDouble("macd", 0.0) ?: 0.0)}\n" +
                "ATR 14: ${formatNumber(atr)}"
    }

    // ---------------------------------------------------------
    // LIVE QUOTE
    // ---------------------------------------------------------

    private fun fetchQuote() {
        if (quoteLoading || showingReport) return

        val requestedMarket = market
        quoteLoading = true

        liveStatus.text = "● FETCHING MARKET QUOTE..."
        liveStatus.setTextColor(yellow)

        thread {
            var result: JSONObject? = null
            var error = ""

            try {
                result = fetchJson(
                    "/market-data/${Uri.encode(requestedMarket)}"
                )

                if (result?.optString("status") != "success") {
                    throw Exception(
                        result?.optString(
                            "message",
                            "Quote unavailable"
                        )
                    )
                }

            } catch (e: Exception) {
                error = e.message ?: "Quote request failed"
            }

            runOnUiThread {
                quoteLoading = false

                if (showingReport) return@runOnUiThread

                if (market != requestedMarket) return@runOnUiThread

                if (result != null && error.isEmpty()) {
                    val data =
                        result!!.optJSONObject("data") ?: result!!

                    val price = data.optDouble("last_price", 0.0)
                    val open = data.optDouble("open", 0.0)
                    val high = data.optDouble("high", 0.0)
                    val low = data.optDouble("low", 0.0)
                    val change = data.optDouble("net_change", 0.0)
                    val live = data.optBoolean("live_data", false)
                    val stamp = data.optString("timestamp", "--")

                    liveStatus.text =
                        if (live) "● UPSTOX LIVE DATA"
                        else "● DATA RECEIVED"

                    liveStatus.setTextColor(
                        if (live) green else yellow
                    )

                    livePrice.text = "₹ ${formatNumber(price)}"
                    livePrice.setTextColor(
                        if (change >= 0) green else red
                    )

                    liveDetails.text =
                        "Open: ${formatNumber(open)}\n" +
                            "High: ${formatNumber(high)}\n" +
                            "Low: ${formatNumber(low)}\n" +
                            "Change: ${formatNumber(change)}\n" +
                            "Updated: $stamp"

                } else {
                    liveStatus.text = "● QUOTE NOT AVAILABLE"
                    liveStatus.setTextColor(red)
                    liveDetails.text = error
                }
            }
        }
    }

    // ---------------------------------------------------------
    // CANDLE DATA
    // ---------------------------------------------------------

    private fun fetchCandles() {
        if (candlesLoading || showingReport) return

        val requestedMarket = market
        val requestedTimeframe = timeframe

        candlesLoading = true

        candleStatus.text = "● FETCHING HISTORICAL CANDLES..."
        candleStatus.setTextColor(yellow)

        thread {
            var list = emptyList<Candle>()
            var error = ""

            try {
                val json = fetchJson(
                    "/candles/${Uri.encode(requestedMarket)}/" +
                        Uri.encode(requestedTimeframe)
                )

                if (json.optString("status") != "success") {
                    throw Exception(
                        json.optString(
                            "message",
                            "Candle API unsuccessful"
                        )
                    )
                }

                val array =
                    json.optJSONArray("candles")
                        ?: throw Exception(
                            "Response has no candles array"
                        )

                val parsed = mutableListOf<Candle>()

                for (i in 0 until array.length()) {
                    val item = array.optJSONObject(i) ?: continue

                    val c = Candle(
                        item.optString("timestamp"),
                        item.optDouble("open", 0.0),
                        item.optDouble("high", 0.0),
                        item.optDouble("low", 0.0),
                        item.optDouble("close", 0.0)
                    )

                    if (
                        c.open > 0 &&
                        c.high > 0 &&
                        c.low > 0 &&
                        c.close > 0 &&
                        c.high >= c.low
                    ) {
                        parsed.add(c)
                    }
                }

                if (parsed.isEmpty()) {
                    throw Exception("No valid candles received")
                }

                list = parsed

            } catch (e: Exception) {
                error = e.message ?: "Candle loading failed"
            }

            runOnUiThread {
                candlesLoading = false

                if (showingReport) return@runOnUiThread

                if (market != requestedMarket ||
                    timeframe != requestedTimeframe
                ) return@runOnUiThread

                if (error.isEmpty()) {
                    chart.setCandles(list)

                    candleStatus.text =
                        "● CHART DATA RECEIVED • ${list.size} CANDLES"

                    candleStatus.setTextColor(green)

                } else {
                    candleStatus.text =
                        "● CHART UNAVAILABLE: $error"

                    candleStatus.setTextColor(red)
                }
            }
        }
    }

    // ---------------------------------------------------------
    // BACKEND STATUS
    // ---------------------------------------------------------

    private fun checkBackend() {
        thread {
            var ok = false
            var version = ""

            try {
                val json = fetchJson("/health")

                ok = json.optString("status") == "healthy" ||
                    json.optString("status") == "success"

                version = json.optString("version", "")

                if (!ok) ok = true

            } catch (_: Exception) {
                ok = false
            }

            runOnUiThread {
                if (showingReport) return@runOnUiThread

                backendStatus.text =
                    if (ok)
                        "● BACKEND CONNECTED • v$version"
                    else
                        "● BACKEND CONNECTION FAILED"

                backendStatus.setTextColor(
                    if (ok) green else red
                )
            }
        }
    }

    // ---------------------------------------------------------
    // CANDLESTICK CHART
    // ---------------------------------------------------------

    inner class CandleChartView : View(this@MainActivity) {

        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private var candles: List<Candle> = emptyList()

        fun setCandles(data: List<Candle>) {
            candles = data.takeLast(80)
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)

            canvas.drawColor(card)

            if (candles.isEmpty()) {
                paint.color = muted
                paint.textSize = dp(14).toFloat()

                canvas.drawText(
                    "Waiting for candle data...",
                    dp(14).toFloat(),
                    height / 2f,
                    paint
                )

                return
            }

            val left = dp(12).toFloat()
            val right = width - dp(12).toFloat()
            val top = dp(28).toFloat()
            val bottom = height - dp(24).toFloat()

            val maxPrice = candles.maxOf { it.high }
            val minPrice = candles.minOf { it.low }

            val range =
                (maxPrice - minPrice).coerceAtLeast(0.01)

            fun y(price: Double): Float =
                bottom -
                    ((price - minPrice) / range).toFloat() *
                    (bottom - top)

            paint.color = Color.rgb(48, 65, 90)
            paint.strokeWidth = dp(1).toFloat()

            for (i in 0..4) {
                val gy = top + (bottom - top) * i / 4f
                canvas.drawLine(left, gy, right, gy, paint)
            }

            val spacing =
                (right - left) / candles.size.toFloat()

            val candleWidth =
                (spacing * 0.58f).coerceAtLeast(dp(2).toFloat())

            candles.forEachIndexed { index, c ->
                val x = left + spacing * (index + 0.5f)

                paint.color =
                    if (c.close >= c.open) green else red

                paint.strokeWidth = dp(1).toFloat()

                canvas.drawLine(
                    x,
                    y(c.high),
                    x,
                    y(c.low),
                    paint
                )

                paint.style = Paint.Style.FILL

                val bodyTop = minOf(y(c.open), y(c.close))
                val bodyBottom = maxOf(y(c.open), y(c.close))

                canvas.drawRect(
                    RectF(
                        x - candleWidth / 2f,
                        bodyTop,
                        x + candleWidth / 2f,
                        maxOf(
                            bodyBottom,
                            bodyTop + dp(2).toFloat()
                        )
                    ),
                    paint
                )
            }

            paint.color = muted
            paint.textSize = dp(10).toFloat()

            canvas.drawText(
                String.format(Locale.US, "%.2f", maxPrice),
                left,
                dp(16).toFloat(),
                paint
            )

            canvas.drawText(
                String.format(Locale.US, "%.2f", minPrice),
                left,
                height - dp(5).toFloat(),
                paint
            )
        }
    }
}
