
package com.niftyaipro.app

import android.app.Activity
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.Path
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import java.net.HttpURLConnection
import java.net.URL
import org.json.JSONObject

class MainActivity : Activity() {

    private val baseUrl = "https://nifty-ai-pro-axk8.onrender.com"

    private val bg = Color.rgb(8, 16, 31)
    private val card = Color.rgb(29, 47, 68)
    private val blue = Color.rgb(25, 139, 255)
    private val green = Color.rgb(34, 210, 153)
    private val white = Color.WHITE
    private val muted = Color.rgb(169, 190, 210)

    private lateinit var content: LinearLayout
    private lateinit var status: TextView

    private var segment = "INDEX"
    private var market = "NIFTY 50"
    private var timeframe = "5 MIN"
    private var tab = "HOME"

    private val handler = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val main = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bg)
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(22, 25, 22, 18)
        }

        header.addView(label("NIFTY AI PRO", 29f, white, true))
        header.addView(
            label("FOR SMART TRADER  •  MARKET INTELLIGENCE", 12f, muted, true)
        )

        status = label("● BACKEND: CHECKING...", 13f, green, true)
        status.setPadding(0, 15, 0, 0)
        header.addView(status)
        main.addView(header)

        val scroll = ScrollView(this)

        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(16, 5, 16, 20)
        }

        scroll.addView(content)
        main.addView(
            scroll,
            LinearLayout.LayoutParams(-1, 0, 1f)
        )

        val nav = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(4, 8, 4, 8)
            setBackgroundColor(Color.rgb(14, 25, 42))
        }

        listOf("HOME", "CHARTS", "ALERTS", "PORTFOLIO", "SETTINGS")
            .forEach { tabName ->

                val item = label(tabName, 10f, white, true).apply {
                    gravity = Gravity.CENTER
                    background = shape(
                        if (tab == tabName) blue else bg, 10
                    )
                    setPadding(2, 15, 2, 15)

                    setOnClickListener {
                        tab = tabName
                        showScreen()
                    }
                }

                nav.addView(
                    item,
                    LinearLayout.LayoutParams(0, 48, 1f).apply {
                        setMargins(2, 0, 2, 0)
                    }
                )
            }

        main.addView(nav)
        setContentView(main)

        showScreen()
        checkBackend()
    }

    private fun label(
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

    private fun shape(color: Int, radius: Int): GradientDrawable {
        return GradientDrawable().apply {
            setColor(color)
            cornerRadius = radius.toFloat()
        }
    }

    private fun heading(value: String) {
        val t = label(value, 17f, blue, true)
        t.setPadding(2, 22, 2, 12)
        content.addView(t)
    }

    private fun makeCard(view: View) {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(17, 17, 17, 17)
            background = shape(card, 20)
        }

        box.addView(view)

        content.addView(
            box,
            LinearLayout.LayoutParams(-1, -2).apply {
                bottomMargin = 12
            }
        )
    }

    private fun segmentCard(
        icon: String,
        name: String,
        subtitle: String,
        selected: Boolean,
        action: () -> Unit
    ): LinearLayout {

        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(5, 15, 5, 15)

            background = shape(
                if (selected) Color.rgb(39, 65, 91) else card,
                18
            )

            addView(
                label(icon, 25f, green, true).apply {
                    gravity = Gravity.CENTER
                }
            )

            addView(
                label(name, 14f, white, true).apply {
                    gravity = Gravity.CENTER
                    setPadding(0, 8, 0, 8)
                }
            )

            addView(
                label(subtitle, 12f, muted).apply {
                    gravity = Gravity.CENTER
                }
            )

            setOnClickListener { action() }
        }
    }

    private fun actionButton(
        value: String,
        selected: Boolean,
        action: () -> Unit
    ) {
        val b = label(value, 14f, white, true).apply {
            gravity = Gravity.CENTER
            background = shape(
                if (selected) blue else Color.rgb(22, 36, 55),
                12
            )
            setPadding(10, 13, 10, 13)
            setOnClickListener { action() }
        }

        content.addView(
            b,
            LinearLayout.LayoutParams(-1, -2).apply {
                bottomMargin = 7
            }
        )
    }

    private fun showScreen() {
        content.removeAllViews()

        when (tab) {
            "HOME" -> showHome()
            "CHARTS" -> showCharts()
            "ALERTS" -> showAlerts()
            "PORTFOLIO" -> showPortfolio()
            else -> showSettings()
        }
    }

    private fun showHome() {

        heading("MARKET SEGMENTS")

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }

        val segments = listOf(
            Triple("⌁", "INDEX", "NIFTY 50"),
            Triple("◇", "COMMODITY", "GOLD / SILVER"),
            Triple("▥", "EQUITY", "STOCKS")
        )

        segments.forEach { item ->

            row.addView(
                segmentCard(
                    item.first,
                    item.second,
                    item.third,
                    segment == item.second
                ) {
                    segment = item.second

                    market = when (segment) {
                        "INDEX" -> "NIFTY 50"
                        "COMMODITY" -> "GOLD"
                        else -> "RELIANCE"
                    }

                    showScreen()
                },
                LinearLayout.LayoutParams(0, 112, 1f).apply {
                    setMargins(3, 0, 3, 0)
                }
            )
        }

        content.addView(row)

        heading("SELECT MARKET")

        val markets = when (segment) {
            "INDEX" -> listOf("NIFTY 50", "BANK NIFTY")
            "COMMODITY" -> listOf(
                "GOLD", "SILVER", "CRUDE OIL", "NATURAL GAS"
            )
            else -> listOf(
                "RELIANCE", "TCS", "INFOSYS",
                "HDFC BANK", "ICICI BANK"
            )
        }

        val spinner = Spinner(this)

        val adapter = object : ArrayAdapter<String>(
            this,
            android.R.layout.simple_spinner_item,
            markets
        ) {
            override fun getView(
                position: Int,
                convertView: View?,
                parent: ViewGroup
            ): View {
                return label(
                    getItem(position) ?: "",
                    16f,
                    white,
                    true
                ).apply {
                    setPadding(12, 16, 12, 16)
                }
            }

            override fun getDropDownView(
                position: Int,
                convertView: View?,
                parent: ViewGroup
            ): View {
                return label(
                    getItem(position) ?: "",
                    16f,
                    white
                ).apply {
                    setPadding(18, 15, 18, 15)
                    setBackgroundColor(card)
                }
            }
        }

        spinner.adapter = adapter
        spinner.background = shape(card, 16)

        val index = markets.indexOf(market)
        spinner.setSelection(if (index >= 0) index else 0)

        spinner.onItemSelectedListener =
            object : AdapterView.OnItemSelectedListener {

                override fun onNothingSelected(
                    parent: AdapterView<*>?
                ) {}

                override fun onItemSelected(
                    parent: AdapterView<*>?,
                    view: View?,
                    position: Int,
                    id: Long
                ) {
                    market = markets[position]
                }
            }

        makeCard(spinner)

        heading("TIMEFRAME")

        listOf("5 MIN", "15 MIN").forEach { time ->

            actionButton(time, timeframe == time) {
                timeframe = time
                showScreen()
            }
        }

        heading("MARKET OVERVIEW")

        val overview = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        top.addView(
            label("MARKET OVERVIEW", 16f, white, true),
            LinearLayout.LayoutParams(0, -2, 1f)
        )

        top.addView(
            label("DATA PENDING", 11f, Color.rgb(255, 178, 85), true)
                .apply {
                    background = shape(
                        Color.rgb(83, 57, 48), 20
                    )
                    setPadding(10, 7, 10, 7)
                }
        )

        overview.addView(top)

        overview.addView(
            label(market, 29f, white, true).apply {
                setPadding(0, 25, 0, 8)
            }
        )

        overview.addView(
            label("Verified live price pending", 14f, muted)
        )

        overview.addView(
            View(this).apply {
                setBackgroundColor(Color.rgb(79, 100, 123))
            },
            LinearLayout.LayoutParams(-1, 1).apply {
                setMargins(0, 20, 0, 18)
            }
        )

        val metrics = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }

        listOf("RSI", "EMA 9/21", "MACD").forEach { metric ->

            metrics.addView(
                label("$metric\n\n--", 14f, muted),
                LinearLayout.LayoutParams(0, -2, 1f)
            )
        }

        overview.addView(metrics)
        makeCard(overview)

        heading("CHART ANALYSIS")

        val chartBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        val chartTitle = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }

        chartTitle.addView(
            label("Candlestick Chart", 14f, white),
            LinearLayout.LayoutParams(0, -2, 1f)
        )

        chartTitle.addView(
            label("5 MIN | 15 MIN", 13f, green, true)
        )

        chartBox.addView(chartTitle)

        chartBox.addView(
            SampleChart(this),
            LinearLayout.LayoutParams(-1, 190).apply {
                topMargin = 15
                bottomMargin = 12
            }
        )

        chartBox.addView(
            label("Pattern • Support • Resistance", 13f, muted)
        )

        makeCard(chartBox)

        heading("AI MARKET ANALYSIS")

        val analysis = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        analysis.addView(label("HOLD", 30f, muted, true))
        analysis.addView(
            label("Waiting for verified market data", 13f, muted)
        )

        makeCard(analysis)

        heading("BACKEND CONNECTION")

        actionButton("CHECK BACKEND", true) {
            checkBackend()
        }

        makeCard(
            label(
                "Educational market analysis only.\n" +
                "Paper analysis mode. No real orders are placed.",
                12f,
                muted
            )
        )
    }

    private fun showCharts() {
        heading("CHART ANALYSIS")
        makeCard(SampleChart(this))
        makeCard(
            label(
                "Sample chart preview.\nVerified market data is pending.",
                14f,
                muted
            )
        )
    }

    private fun showAlerts() {
        heading("ALERT CENTER")

        makeCard(
            label(
                "Breakout Alert: Pending data\n\n" +
                "Breakdown Alert: Pending data\n\n" +
                "RSI Alert: Pending data\n\n" +
                "EMA Alert: Pending data\n\n" +
                "Notifications are not active yet.",
                15f,
                white
            )
        )
    }

    private fun showPortfolio() {
        heading("PAPER PORTFOLIO")

        makeCard(
            label(
                "Virtual Balance: Not configured\n\n" +
                "Open Positions: 0\n\n" +
                "Paper Trades: 0\n\n" +
                "No real money or orders are used.",
                15f,
                white
            )
        )
    }

    private fun showSettings() {
        heading("APP SETTINGS")

        makeCard(
            label(
                "NIFTY AI PRO\n\n" +
                "Version: Multi-Market UI\n\n" +
                "Backend:\n$baseUrl\n\n" +
                "Mode: Educational / Paper Analysis",
                14f,
                white
            )
        )

        actionButton("CHECK BACKEND", true) {
            checkBackend()
        }
    }

    private fun checkBackend() {
        status.text = "● BACKEND: CONNECTING..."
        status.setTextColor(Color.YELLOW)

        Thread {
            var connection: HttpURLConnection? = null

            try {
                connection = URL("$baseUrl/signals")
                    .openConnection() as HttpURLConnection

                connection.connectTimeout = 15000
                connection.readTimeout = 15000
                connection.requestMethod = "GET"

                val code = connection.responseCode

                val stream = if (code in 200..299) {
                    connection.inputStream
                } else {
                    connection.errorStream
                }

                val response = stream.bufferedReader().use {
                    it.readText()
                }

                if (code !in 200..299) {
                    throw Exception(response)
                }

                JSONObject(response)

                handler.post {
                    status.text = "● BACKEND: CONNECTED"
                    status.setTextColor(green)
                }

            } catch (e: Exception) {

                handler.post {
                    status.text = "● BACKEND: CONNECTION FAILED"
                    status.setTextColor(Color.RED)
                }

            } finally {
                connection?.disconnect()
            }
        }.start()
    }

    private class SampleChart(context: android.content.Context) :
        View(context) {

        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)

            canvas.drawRoundRect(
                0f,
                0f,
                width.toFloat(),
                height.toFloat(),
                18f,
                18f,
                Paint().apply {
                    color = Color.rgb(9, 18, 31)
                }
            )

            val grid = Paint().apply {
                color = Color.rgb(48, 66, 86)
                strokeWidth = 1f
            }

            for (i in 1..4) {
                val y = height * i / 5f
                canvas.drawLine(
                    12f, y, width - 12f, y, grid
                )
            }

            val values = floatArrayOf(
                0.68f, 0.60f, 0.72f, 0.55f, 0.63f,
                0.45f, 0.52f, 0.38f, 0.48f, 0.30f,
                0.40f, 0.25f, 0.32f, 0.18f, 0.23f
            )

            val step = (width - 40f) / values.size

            values.forEachIndexed { i, value ->

                val x = 20f + i * step
                val y = value * height

                paint.color =
                    if (i % 3 == 0) {
                        Color.rgb(255, 91, 110)
                    } else {
                        Color.rgb(34, 210, 153)
                    }

                paint.strokeWidth = 3f

                canvas.drawLine(
                    x, y - 13f, x, y + 13f, paint
                )

                canvas.drawRect(
                    x - 4f, y - 7f, x + 4f, y + 7f, paint
                )
            }

            paint.color = Color.rgb(25, 139, 255)
            paint.strokeWidth = 2f
            paint.style = Paint.Style.STROKE

            val path = Path()

            values.forEachIndexed { i, value ->
                val x = 20f + i * step
                val y = value * height + 22f

                if (i == 0) {
                    path.moveTo(x, y)
                } else {
                    path.lineTo(x, y)
                }
            }

            canvas.drawPath(path, paint)
            paint.style = Paint.Style.FILL

            paint.color = Color.rgb(169, 190, 210)
            paint.textSize = 11f

            canvas.drawText(
                "SAMPLE CHART PREVIEW",
                15f,
                height - 12f,
                paint
            )
        }
    }
}
