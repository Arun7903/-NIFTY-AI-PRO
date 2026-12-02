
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
import android.view.ViewGroup
import android.widget.*
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

class MainActivity : Activity() {

    private lateinit var status: TextView
    private lateinit var result: TextView
    private lateinit var market: Spinner
    private lateinit var timeframe: Spinner
    private lateinit var button: Button

    private val baseUrl =
        "https://nifty-ai-pro-axk8.onrender.com"

    private val mainHandler = Handler(Looper.getMainLooper())

    private val bg = Color.rgb(8, 15, 28)
    private val card = Color.rgb(18, 30, 48)
    private val blue = Color.rgb(22, 139, 255)
    private val green = Color.rgb(0, 214, 143)
    private val red = Color.rgb(255, 82, 104)
    private val gray = Color.rgb(146, 155, 169)
    private val white = Color.WHITE
    private val muted = Color.rgb(156, 176, 200)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setPadding(20, 28, 20, 24)
        root.setBackgroundColor(bg)

        val scroll = ScrollView(this)
        scroll.addView(root)

        val title = TextView(this).apply {
            text = "NIFTY AI PRO"
            textSize = 28f
            setTextColor(white)
            typeface = Typeface.DEFAULT_BOLD
        }
        root.addView(title)

        val subtitle = TextView(this).apply {
            text = "PROFESSIONAL AI MARKET INTELLIGENCE"
            textSize = 11f
            setTextColor(muted)
            setPadding(0, 4, 0, 18)
        }
        root.addView(subtitle)

        status = TextView(this).apply {
            text = "● BACKEND: CHECKING..."
            textSize = 13f
            setTextColor(Color.YELLOW)
            typeface = Typeface.DEFAULT_BOLD
        }
        addCard(root, status)

        addHeading(root, "MARKET SELECTION")

        market = Spinner(this)
        market.adapter = adapter(arrayOf("NIFTY 50", "BANK NIFTY"))
        addCard(root, market)

        timeframe = Spinner(this)
        timeframe.adapter = adapter(arrayOf("5 MIN", "15 MIN"))
        addCard(root, timeframe)

        addHeading(root, "MARKET OVERVIEW")

        val marketBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(18, 18, 18, 18)
            background = rounded(card, 18)
        }

        val selectedMarket = TextView(this).apply {
            text = "NIFTY 50"
            textSize = 17f
            setTextColor(white)
            typeface = Typeface.DEFAULT_BOLD
        }

        val price = TextView(this).apply {
            text = "— — —"
            textSize = 30f
            setTextColor(white)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, 12, 0, 4)
        }

        val liveNote = TextView(this).apply {
            text = "LIVE DATA PENDING"
            textSize = 11f
            setTextColor(gray)
        }

        marketBox.addView(selectedMarket)
        marketBox.addView(price)
        marketBox.addView(liveNote)
        root.addView(marketBox)

        market.onItemSelectedListener =
            object : android.widget.AdapterView.OnItemSelectedListener {
                override fun onItemSelected(
                    parent: android.widget.AdapterView<*>?,
                    view: android.view.View?,
                    position: Int,
                    id: Long
                ) {
                    selectedMarket.text = market.selectedItem.toString()
                }

                override fun onNothingSelected(
                    parent: android.widget.AdapterView<*>?
                ) {}
            }

        addHeading(root, "AI SIGNAL")

        val signalBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(20, 20, 20, 20)
            background = rounded(card, 18)
        }

        val signal = TextView(this).apply {
            text = "HOLD"
            textSize = 26f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(gray)
        }

        val signalNote = TextView(this).apply {
            text = "Awaiting verified market data"
            textSize = 12f
            setTextColor(muted)
            setPadding(0, 6, 0, 0)
        }

        signalBox.addView(signal)
        signalBox.addView(signalNote)
        root.addView(signalBox)

        addHeading(root, "TECHNICAL INDICATORS")

        val indicatorBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(16, 12, 16, 12)
            background = rounded(card, 18)
        }

        result = TextView(this).apply {
            textSize = 14f
            setTextColor(white)
            text = """
                RSI (14)                 --
                EMA (9)                  --
                EMA (21)                 --
                Market Trend             --
            """.trimIndent()
            setLineSpacing(10f, 1f)
        }

        indicatorBox.addView(result)
        root.addView(indicatorBox)

        addHeading(root, "BACKEND CONNECTION")

        button = Button(this).apply {
            text = "CHECK BACKEND"
            setTextColor(white)
            background = rounded(blue, 14)
        }

        root.addView(button)

        val note = TextView(this).apply {
            text = "Educational analysis only. Paper analysis mode. No real orders are placed."
            textSize = 11f
            setTextColor(muted)
            setPadding(4, 18, 4, 12)
            gravity = Gravity.CENTER
        }
        root.addView(note)

        setContentView(scroll)

        button.setOnClickListener {
            checkBackend()
        }

        checkBackend()
    }

    // WHITE TEXT SPINNER FIX
    private fun adapter(items: Array<String>): ArrayAdapter<String> {

        return object : ArrayAdapter<String>(
            this,
            android.R.layout.simple_spinner_item,
            items
        ) {

            override fun getView(
                position: Int,
                convertView: View?,
                parent: ViewGroup
            ): View {

                val textView = super.getView(
                    position,
                    convertView,
                    parent
                ) as TextView

                textView.setTextColor(Color.WHITE)
                textView.textSize = 16f
                textView.setPadding(8, 8, 8, 8)

                return textView
            }

            override fun getDropDownView(
                position: Int,
                convertView: View?,
                parent: ViewGroup
            ): View {

                val textView = super.getDropDownView(
                    position,
                    convertView,
                    parent
                ) as TextView

                textView.setTextColor(Color.WHITE)
                textView.textSize = 16f
                textView.setBackgroundColor(card)
                textView.setPadding(16, 18, 16, 18)

                return textView
            }
        }.also {
            it.setDropDownViewResource(
                android.R.layout.simple_spinner_dropdown_item
            )
        }
    }

    private fun addHeading(root: LinearLayout, text: String) {
        val heading = TextView(this).apply {
            this.text = text
            textSize = 14f
            setTextColor(blue)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(2, 22, 2, 10)
        }
        root.addView(heading)
    }

    private fun addCard(root: LinearLayout, view: View) {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(14, 12, 14, 12)
            background = rounded(card, 14)
        }
        box.addView(view)

        val params = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        params.bottomMargin = 10
        root.addView(box, params)
    }

    private fun rounded(color: Int, radius: Int): GradientDrawable {
        return GradientDrawable().apply {
            setColor(color)
            cornerRadius = radius.toFloat()
        }
    }

    private fun checkBackend() {

        status.text = "● BACKEND: CONNECTING..."
        status.setTextColor(Color.YELLOW)
        button.isEnabled = false

        Thread {
            var connection: HttpURLConnection? = null

            try {
                connection = URL("$baseUrl/signals")
                    .openConnection() as HttpURLConnection

                connection.requestMethod = "GET"
                connection.connectTimeout = 20000
                connection.readTimeout = 20000

                connection.setRequestProperty(
                    "Accept",
                    "application/json"
                )

                val code = connection.responseCode

                val stream = if (code in 200..299) {
                    connection.inputStream
                } else {
                    connection.errorStream
                }

                val response = stream
                    ?.bufferedReader()
                    ?.use { it.readText() }
                    ?: "Empty server response"

                if (code !in 200..299) {
                    throw Exception("HTTP $code: $response")
                }

                val data = JSONObject(response)

                val message = """
                    RSI (14)                 --
                    EMA (9)                  --
                    EMA (21)                 --
                    Market Trend             --

                    Backend Markets:
                    ${data.optJSONArray("markets")}

                    Timeframes:
                    ${data.optJSONArray("timeframes")}

                    Mode: ${data.optString("mode", "Unknown")}
                    Live Data: ${data.optBoolean("live_data", false)}

                    ${data.optString("message", "Backend connected")}
                """.trimIndent()

                mainHandler.post {
                    status.text = "● BACKEND: CONNECTED"
                    status.setTextColor(green)
                    result.text = message
                    button.isEnabled = true
                }

            } catch (e: Exception) {

                mainHandler.post {
                    status.text = "● BACKEND: CONNECTION FAILED"
                    status.setTextColor(red)

                    result.text =
                        "Connection error:\n${e.message ?: "Unknown error"}"

                    button.isEnabled = true
                }

            } finally {
                connection?.disconnect()
            }

        }.start()
    }
}
