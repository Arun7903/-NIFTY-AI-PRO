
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
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

class MainActivity : Activity() {

    private val baseUrl = "https://nifty-ai-pro-axk8.onrender.com"

    private val bg = Color.rgb(8, 15, 28)
    private val card = Color.rgb(18, 30, 48)
    private val blue = Color.rgb(22, 139, 255)
    private val green = Color.rgb(0, 214, 143)
    private val red = Color.rgb(255, 82, 104)
    private val white = Color.WHITE
    private val muted = Color.rgb(156, 176, 200)

    private lateinit var root: LinearLayout
    private lateinit var content: LinearLayout
    private lateinit var backendStatus: TextView
    private lateinit var marketInfo: TextView

    private var selectedSegment = "INDEX"
    private var selectedMarket = "NIFTY 50"
    private var selectedTime = "5 MIN"
    private var currentTab = "HOME"

    private val handler = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bg)
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(20, 22, 20, 14)
        }

        val title = text("NIFTY AI PRO", 27f, white, true)
        header.addView(title)

        header.addView(
            text("FOR SMART TRADER  •  MARKET INTELLIGENCE", 11f, muted, true)
        )

        backendStatus = text("● BACKEND: CHECKING...", 12f, Color.YELLOW, true)
        backendStatus.setPadding(0, 14, 0, 0)
        header.addView(backendStatus)

        root.addView(header)

        val scroll = ScrollView(this)
        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(16, 8, 16, 20)
        }

        scroll.addView(content)
        root.addView(
            scroll,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
            )
        )

        val nav = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(4, 8, 4, 8)
            setBackgroundColor(card)
        }

        val tabs = listOf("HOME", "CHARTS", "ALERTS", "PORTFOLIO", "SETTINGS")

        tabs.forEach { tab ->
            val button = Button(this).apply {
                text = tab
                textSize = 9f
                isAllCaps = false
                setTextColor(white)
                background = rounded(bg, 10)
                setPadding(2, 8, 2, 8)
                setOnClickListener {
                    currentTab = tab
                    showScreen()
                }
            }

            nav.addView(
                button,
                LinearLayout.LayoutParams(0, 52, 1f).apply {
                    setMargins(2, 0, 2, 0)
                }
            )
        }

        root.addView(nav)
        setContentView(root)

        showScreen()
        checkBackend()
    }

    private fun text(
        value: String,
        size: Float,
        color: Int,
        bold: Boolean = false
    ): TextView {
        return TextView(this).apply {
            text = value
            textSize = size
            setTextColor(color)
            if (bold) typeface = Typeface.DEFAULT_BOLD
        }
    }

    private fun rounded(color: Int, radius: Int): GradientDrawable {
        return GradientDrawable().apply {
            setColor(color)
            cornerRadius = radius.toFloat()
        }
    }

    private fun heading(value: String) {
        val t = text(value, 15f, blue, true)
        t.setPadding(2, 20, 2, 10)
        content.addView(t)
    }

    private fun cardView(view: View) {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(16, 14, 16, 14)
            background = rounded(card, 16)
        }
        box.addView(view)

        val params = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        params.bottomMargin = 10
        content.addView(box, params)
    }

    private fun addButton(
        label: String,
        active: Boolean = false,
        action: () -> Unit
    ) {
        val b = Button(this).apply {
            text = label
            textSize = 12f
            isAllCaps = false
            setTextColor(white)
            background = rounded(if (active) blue else card, 12)
            setOnClickListener { action() }
        }

        content.addView(
            b,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 48
            ).apply {
                bottomMargin = 7
            }
        )
    }

    private fun showScreen() {
        content.removeAllViews()

        when (currentTab) {
            "HOME" -> showHome()
            "CHARTS" -> showCharts()
            "ALERTS" -> showAlerts()
            "PORTFOLIO" -> showPortfolio()
            "SETTINGS" -> showSettings()
        }
    }

    private fun showHome() {
        heading("MARKET SEGMENTS")

        listOf("INDEX", "COMMODITY", "EQUITY").forEach { segment ->
            addButton(
                segment,
                selectedSegment == segment
            ) {
                selectedSegment = segment
                selectedMarket = when (segment) {
                    "INDEX" -> "NIFTY 50"
                    "COMMODITY" -> "GOLD"
                    else -> "RELIANCE"
                }
                showScreen()
            }
        }

        heading("SELECT MARKET")

        val markets = when (selectedSegment) {
            "INDEX" -> listOf("NIFTY 50", "BANK NIFTY")
            "COMMODITY" -> listOf(
                "GOLD", "SILVER", "CRUDE OIL", "NATURAL GAS"
            )
            else -> listOf(
                "RELIANCE", "TCS", "INFOSYS", "HDFC BANK", "ICICI BANK"
            )
        }

        val spinner = Spinner(this)
        spinner.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            markets
        )

        val selectedIndex = markets.indexOf(selectedMarket)
        spinner.setSelection(if (selectedIndex >= 0) selectedIndex else 0)

        spinner.onItemSelectedListener =
            object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(
                    parent: AdapterView<*>?,
                    view: View?,
                    position: Int,
                    id: Long
                ) {
                    selectedMarket = markets[position]
                    updateMarketInfo()
                }

                override fun onNothingSelected(parent: AdapterView<*>?) {}
            }

        cardView(spinner)

        heading("TIMEFRAME")

        listOf("5 MIN", "15 MIN").forEach { time ->
            addButton(time, selectedTime == time) {
                selectedTime = time
                showScreen()
            }
        }

        heading("MARKET OVERVIEW")

        marketInfo = text(
            "$selectedMarket\n\nPrice: Not available\nMarket data pending verification",
            17f, white, true
        )
        cardView(marketInfo)

        heading("AI MARKET ANALYSIS")

        val signal = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(20, 20, 20, 20)
        }

        signal.addView(text("HOLD", 28f, muted, true))
        signal.addView(
            text("Waiting for verified market data", 12f, muted)
        )
        cardView(signal)

        heading("TECHNICAL INDICATORS")

        cardView(
            text(
                "RSI (14)                 --\n\n" +
                "EMA (9)                  --\n\n" +
                "EMA (21)                 --\n\n" +
                "MACD                    --\n\n" +
                "Market Trend             --",
                14f, white
            )
        )

        heading("BACKEND CONNECTION")

        addButton("CHECK BACKEND") {
            checkBackend()
        }

        cardView(
            text(
                "Educational market analysis only.\n" +
                "Paper analysis mode. No real orders are placed.",
                11f, muted
            )
        )
    }

    private fun updateMarketInfo() {
        if (::marketInfo.isInitialized) {
            marketInfo.text =
                "$selectedMarket\n\nPrice: Not available\nMarket data pending verification"
        }
    }

    private fun showCharts() {
        heading("MARKET CHARTS")

        addButton("INDEX") {
            selectedSegment = "INDEX"
            currentTab = "HOME"
            showScreen()
        }

        addButton("COMMODITY") {
            selectedSegment = "COMMODITY"
            currentTab = "HOME"
            showScreen()
        }

        addButton("EQUITY") {
            selectedSegment = "EQUITY"
            currentTab = "HOME"
            showScreen()
        }

        cardView(
            text(
                "Candlestick charts will appear here after verified market data is connected.\n\n" +
                "Selected Market: $selectedMarket\n" +
                "Timeframe: $selectedTime",
                14f, white
            )
        )
    }

    private fun showAlerts() {
        heading("ALERT CENTER")

        cardView(
            text(
                "Market Alerts\n\n" +
                "• Breakout alert: Pending data\n" +
                "• Breakdown alert: Pending data\n" +
                "• RSI alert: Pending data\n" +
                "• EMA alert: Pending data\n\n" +
                "Notifications are not active yet.",
                14f, white
            )
        )
    }

    private fun showPortfolio() {
        heading("PAPER PORTFOLIO")

        cardView(
            text(
                "Virtual Portfolio\n\n" +
                "Virtual Balance: Not configured\n" +
                "Open Positions: 0\n" +
                "Paper Trades: 0\n\n" +
                "No real money or orders are used.",
                15f, white
            )
        )
    }

    private fun showSettings() {
        heading("APP SETTINGS")

        cardView(
            text(
                "NIFTY AI PRO\n" +
                "Version: Multi-Market UI\n\n" +
                "Backend:\n$baseUrl\n\n" +
                "Segments:\nINDEX • COMMODITY • EQUITY\n\n" +
                "Mode: Educational / Paper Analysis",
                13f, white
            )
        )

        addButton("CHECK BACKEND") {
            checkBackend()
        }
    }

    private fun checkBackend() {
        backendStatus.text = "● BACKEND: CONNECTING..."
        backendStatus.setTextColor(Color.YELLOW)

        Thread {
            var connection: HttpURLConnection? = null

            try {
                connection = URL("$baseUrl/signals")
                    .openConnection() as HttpURLConnection

                connection.requestMethod = "GET"
                connection.connectTimeout = 20000
                connection.readTimeout = 20000
                connection.setRequestProperty("Accept", "application/json")

                val code = connection.responseCode

                val stream = if (code in 200..299) {
                    connection.inputStream
                } else {
                    connection.errorStream
                }

                val response = stream?.bufferedReader()?.use {
                    it.readText()
                } ?: "Empty response"

                if (code !in 200..299) {
                    throw Exception("HTTP $code: $response")
                }

                JSONObject(response)

                handler.post {
                    backendStatus.text = "● BACKEND: CONNECTED"
                    backendStatus.setTextColor(green)
                }

            } catch (e: Exception) {
                handler.post {
                    backendStatus.text = "● BACKEND: CONNECTION FAILED"
                    backendStatus.setTextColor(red)
                }
            } finally {
                connection?.disconnect()
            }
        }.start()
    }
}
