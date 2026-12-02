
package com.niftyaipro.app

import android.app.Activity
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.graphics.Color
import android.view.View
import android.widget.*
import android.graphics.Typeface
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val layout = LinearLayout(this)
        layout.orientation = LinearLayout.VERTICAL
        layout.setPadding(24, 30, 24, 24)
        layout.setBackgroundColor(Color.rgb(13, 25, 45))

        val title = TextView(this)
        title.text = "NIFTY AI PRO"
        title.textSize = 28f
        title.setTextColor(Color.WHITE)
        title.typeface = Typeface.DEFAULT_BOLD
        layout.addView(title)

        val subtitle = TextView(this)
        subtitle.text = "Professional Technical Dashboard"
        subtitle.textSize = 14f
        subtitle.setTextColor(Color.LTGRAY)
        layout.addView(subtitle)

        status = TextView(this)
        status.text = "Backend: Checking..."
        status.textSize = 18f
        status.setTextColor(Color.YELLOW)
        status.setPadding(0, 30, 0, 20)
        layout.addView(status)

        val marketLabel = TextView(this)
        marketLabel.text = "Select Market"
        marketLabel.setTextColor(Color.WHITE)
        layout.addView(marketLabel)

        market = Spinner(this)
        val markets = arrayOf("NIFTY 50", "BANK NIFTY")
        market.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            markets
        )
        layout.addView(market)

        val timeframeLabel = TextView(this)
        timeframeLabel.text = "Select Timeframe"
        timeframeLabel.setTextColor(Color.WHITE)
        layout.addView(timeframeLabel)

        timeframe = Spinner(this)
        val times = arrayOf("5 MIN", "15 MIN")
        timeframe.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            times
        )
        layout.addView(timeframe)

        button = Button(this)
        button.text = "CHECK BACKEND"
        layout.addView(button)

        result = TextView(this)
        result.text = """
            MARKET ANALYSIS

            EMA 9: Awaiting data
            EMA 21: Awaiting data
            RSI 14: Awaiting data

            Signal: Not available

            Mode: PAPER TRADING
            Live Data: Not connected
        """.trimIndent()

        result.textSize = 16f
        result.setTextColor(Color.WHITE)
        result.setPadding(0, 30, 0, 20)
        layout.addView(result)

        val note = TextView(this)
        note.text =
            "Educational analysis only. No real orders are placed."
        note.textSize = 12f
        note.setTextColor(Color.LTGRAY)
        layout.addView(note)

        setContentView(layout)

        button.setOnClickListener {
            checkBackend()
        }

        checkBackend()
    }

    private fun checkBackend() {

        status.text = "Backend: Connecting..."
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

                val responseStream = if (code in 200..299) {
                    connection.inputStream
                } else {
                    connection.errorStream
                }

                val response = responseStream
                    ?.bufferedReader()
                    ?.use { it.readText() }
                    ?: "Empty server response"

                if (code !in 200..299) {
                    throw Exception("HTTP $code: $response")
                }

                val data = JSONObject(response)

                val message = """
                    MARKET ANALYSIS

                    Markets: ${data.optJSONArray("markets")}
                    Timeframes: ${data.optJSONArray("timeframes")}

                    Available Signals:
                    ${data.optJSONArray("available_signals")}

                    Mode: ${data.optString("mode", "Unknown")}
                    Live Data: ${data.optBoolean("live_data", false)}

                    ${data.optString("message", "Backend connected successfully")}
                """.trimIndent()

                mainHandler.post {
                    status.text = "Backend: CONNECTED"
                    status.setTextColor(Color.GREEN)
                    result.text = message
                    button.isEnabled = true
                }

            } catch (e: Exception) {

                mainHandler.post {
                    status.text = "Backend: CONNECTION FAILED"
                    status.setTextColor(Color.RED)

                    result.text = """
                        CONNECTION ERROR

                        ${e.message ?: "Unknown error"}

                        Please check your internet
                        and try again.
                    """.trimIndent()

                    button.isEnabled = true
                }

            } finally {
                connection?.disconnect()
            }

        }.start()
    }
}
