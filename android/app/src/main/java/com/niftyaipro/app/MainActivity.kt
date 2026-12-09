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
import android.widget.*
import com.google.firebase.auth.FirebaseAuth
import com.google.android.gms.tasks.Tasks
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlin.concurrent.thread

class MainActivity : Activity() {

private var currentScreen = "DASHBOARD"    
private var exitDialogOpen = false
  
private val baseUrl = "https://nifty-ai-pro-axk8.onrender.com"    
  
private val bg = Color.rgb(10, 18, 35)    
private val card = Color.rgb(22, 35, 58)    
private val blue = Color.rgb(45, 130, 255)    
private val green = Color.rgb(35, 210, 135)    
private val white = Color.WHITE    
private val muted = Color.rgb(155, 172, 198)    
private val red = Color.rgb(245, 85, 95)    
private val yellow = Color.rgb(255, 190, 65)    
  
private val prefs by lazy {    
    getSharedPreferences("nifty_ai_pro_prefs", MODE_PRIVATE)    
}    
  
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
private lateinit var indicatorList: LinearLayout    
private lateinit var indicatorToggle: TextView    
private lateinit var candleStatus: TextView    
private lateinit var chart: CandleChartView    
private lateinit var refreshButton: TextView    
private lateinit var instrumentsCard: LinearLayout    
  
private val indicatorRows = linkedMapOf<String, TextView>()    
private val handler = Handler(Looper.getMainLooper())    
  
private var category = "INDEX"    
private var market = "NIFTY 50"    
private var timeframe = "5 MIN"    
  
private var indicatorsExpanded = false    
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
        fetchMarketAnalysis()    
        fetchQuote()    
        fetchCandles()    
        handler.postDelayed(this, 30000L)    
    }    
}    
  
override fun onCreate(savedInstanceState: Bundle?) {    
    super.onCreate(savedInstanceState)    

    if (FirebaseAuth.getInstance().currentUser == null) {
        startActivity(android.content.Intent(this, AuthActivity::class.java))
        finish()
        return
    }
  
    val savedTimeframe =    
        prefs.getString("selected_timeframe", "5 MIN") ?: "5 MIN"    
  
    timeframe = if (savedTimeframe in listOf(    
            "5 MIN", "15 MIN", "30 MIN", "1 HOUR"    
        )    
    ) savedTimeframe else "5 MIN"    
  
    checkSubscriptionGate()    
}    
  
private fun checkSubscriptionGate() {
    currentScreen = "CHECKING_SUBSCRIPTION"
    setContentView(makeText("Checking subscription access...", 17f, yellow, true).apply {
        gravity = Gravity.CENTER
        setBackgroundColor(bg)
    })

    thread {
        var entitlement = "ERROR"
        try {
            val user = FirebaseAuth.getInstance().currentUser
                ?: throw Exception("Please sign in again.")
            val token = Tasks.await(user.getIdToken(true)).token
                ?: throw Exception("Could not verify your account.")
            val connection = (URL("$baseUrl/subscription/status").openConnection() as HttpURLConnection).apply {
                connectTimeout = 20000
                readTimeout = 25000
                requestMethod = "GET"
                setRequestProperty("Authorization", "Bearer $token")
            }
            try {
                val code = connection.responseCode
                val stream = if (code in 200..299) connection.inputStream else connection.errorStream
                val body = stream?.bufferedReader()?.use { it.readText() } ?: ""
                if (code !in 200..299) {
                    val detail = JSONObject(body).optString("detail", "Subscription access unavailable.")
                    throw Exception(detail)
                }
                entitlement = JSONObject(body).optString("entitlement", "UNKNOWN")
            } finally {
                connection.disconnect()
            }
        } catch (_: Exception) {
            entitlement = "ERROR"
        }

        runOnUiThread {
            if (isFinishing) return@runOnUiThread
            if (entitlement == "TRIAL" || entitlement == "ACTIVE") {
                openEntitledDashboard()
            } else if (entitlement == "NOT_STARTED" || entitlement == "EXPIRED") {
                showAccessOptions(entitlement)
            } else {
                showAccessOptions("ERROR")
            }
        }
    }
}

private fun openEntitledDashboard() {
    currentScreen = "DASHBOARD"
    showDashboard()
    checkBackend()
    fetchSectionLists()
    fetchAll()
    handler.removeCallbacks(autoRefresh)
    handler.postDelayed(autoRefresh, 30000L)
}

private fun showAccessOptions(entitlement: String) {
    currentScreen = "ACCESS_OPTIONS"
    val scroll = ScrollView(this)
    root = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(20), dp(28), dp(20), dp(28))
        setBackgroundColor(bg)
    }
    scroll.addView(root)
    setContentView(scroll)

    space(root, 18)
    addFullWidth(root, makeText("NIFTY AI PRO", 29f, green, true))
    addFullWidth(root, makeText("CHOOSE HOW YOU WANT TO ACCESS", 13f, muted, true))
    space(root, 22)

    if (entitlement == "ERROR") {
        val errorCard = cardLayout()
        addFullWidth(errorCard, makeText("Could not verify subscription access. Please check your internet and try again.", 14f, red, true))
        addFullWidth(root, errorCard)
        space(root, 14)
        val retry = actionButton("RETRY")
        retry.setOnClickListener { checkSubscriptionGate() }
        addFullWidth(root, retry, 48)
        return
    }

    if (entitlement == "EXPIRED") {
        val expiredCard = cardLayout()
        addFullWidth(expiredCard, makeText(
            "You have no active subscription plan. To access NIFTY AI PRO, please subscribe.",
            16f, red, true
        ))
        addFullWidth(root, expiredCard)
        space(root, 18)
    }

    val trialCard = cardLayout()
    addFullWidth(trialCard, makeText("OPTION 1", 12f, muted, true))
    space(trialCard, 6)
    addFullWidth(trialCard, makeText("20 DAYS FREE TRIAL", 20f, green, true))
    addFullWidth(trialCard, makeText("Get full NIFTY AI PRO access for 20 days. One trial per verified account.", 12f, muted))
    space(trialCard, 12)
    val trialButton = actionButton("START 20 DAYS FREE TRIAL")
    if (entitlement == "EXPIRED") {
        trialButton.text = "FREE TRIAL ALREADY USED"
        trialButton.isEnabled = false
        trialButton.alpha = 0.55f
    } else {
        trialButton.setOnClickListener { startFreeTrial() }
    }
    addFullWidth(trialCard, trialButton, 50)
    addFullWidth(root, trialCard)
    space(root, 16)

    val plansCard = cardLayout()
    addFullWidth(plansCard, makeText("OPTION 2", 12f, muted, true))
    space(plansCard, 6)
    addFullWidth(plansCard, makeText("SUBSCRIPTION PLANS", 20f, white, true))
    addFullWidth(plansCard, makeText("Monthly ₹399 • Quarterly ₹999 • Yearly ₹3,999", 12f, muted))
    space(plansCard, 12)
    val plansButton = actionButton("VIEW SUBSCRIPTION PLANS")
    plansButton.setOnClickListener { showSubscriptionScreen() }
    addFullWidth(plansCard, plansButton, 50)
    addFullWidth(root, plansCard)

    space(root, 20)
    val logout = actionButton("LOG OUT")
    logout.setOnClickListener {
        FirebaseAuth.getInstance().signOut()
        startActivity(android.content.Intent(this, AuthActivity::class.java))
        finish()
    }
    addFullWidth(root, logout, 44)
}

private fun startFreeTrial() {
    Toast.makeText(this, "Starting your 20-day free trial...", Toast.LENGTH_SHORT).show()
    thread {
        try {
            postJson("/subscription/trial/start", JSONObject())
            runOnUiThread {
                Toast.makeText(this, "20-day free trial activated.", Toast.LENGTH_LONG).show()
                openEntitledDashboard()
            }
        } catch (e: Exception) {
            runOnUiThread {
                Toast.makeText(this, e.message ?: "Could not start free trial.", Toast.LENGTH_LONG).show()
                checkSubscriptionGate()
            }
        }
    }
}

override fun onDestroy() {    
    handler.removeCallbacks(autoRefresh)    
    super.onDestroy()    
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
  
// DASHBOARD    
  
private fun showDashboard() {    
    currentScreen = "DASHBOARD"    
  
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
  
    
    val accountRow = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }
    val signedInUser = FirebaseAuth.getInstance().currentUser?.email
        ?: FirebaseAuth.getInstance().currentUser?.phoneNumber
        ?: "Account signed in"
    val accountLabel = makeText("SIGNED IN: $signedInUser", 10f, muted, true)
    accountRow.addView(accountLabel, LinearLayout.LayoutParams(0, dp(42), 1f))
    val logoutButton = actionButton("LOG OUT")
    logoutButton.setOnClickListener {
        handler.removeCallbacks(autoRefresh)
        FirebaseAuth.getInstance().signOut()
        startActivity(android.content.Intent(this, AuthActivity::class.java))
        finish()
    }
    accountRow.addView(logoutButton, LinearLayout.LayoutParams(dp(92), dp(42)))
    addFullWidth(root, accountRow)
    space(root, 8)    
  
    backendStatus = makeText("● CHECKING BACKEND...", 12f, yellow, true)    
    addFullWidth(root, backendStatus)    
  
    space(root, 12)    
  
    val reportButton = actionButton("📊  SIGNAL REPORT")    
    reportButton.setOnClickListener { showSignalReport() }    
    addFullWidth(root, reportButton, 48)    

    space(root, 8)

    val subscriptionButton = actionButton("💳  SUBSCRIPTION PLANS")
    subscriptionButton.setOnClickListener { showSubscriptionScreen() }
    addFullWidth(root, subscriptionButton, 48)
  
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
  
    liveStatus = makeText("● LIVE DATA", 12f, yellow, true)    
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
  
    val signalGuidance = makeText(
        "(Paper-analysis guideline: Review a CALL setup only when rule strength is above 60%. Not a live-trading recommendation.)",
        11f, muted, true
    )
    addFullWidth(root, signalGuidance)
  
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
  
    indicatorList = LinearLayout(this).apply {    
        orientation = LinearLayout.VERTICAL    
        visibility = View.GONE    
    }    
  
    indicatorToggle = actionButton("INDICATOR  +").apply {    
        setOnClickListener {    
            indicatorsExpanded = !indicatorsExpanded    
            indicatorList.visibility =    
                if (indicatorsExpanded) View.VISIBLE else View.GONE    
  
            text = if (indicatorsExpanded)    
                "INDICATOR  −"    
            else    
                "INDICATOR  +"    
        }    
    }    
  
    addFullWidth(indicatorCard, indicatorToggle, 46)    
    space(indicatorCard, 8)    
    addFullWidth(indicatorCard, indicatorList)    
  
    listOf(    
        "SMA 20", "SMA 50", "SMA 200",    
        "EMA 9", "EMA 21", "EMA 50", "EMA 200",    
        "RSI 14", "MACD", "MACD Signal", "MACD Histogram",    
        "Bollinger Upper", "Bollinger Middle", "Bollinger Lower",    
        "ATR 14", "Support", "Resistance",    
        "Candlestick Pattern", "Breakout / Breakdown"    
    ).forEach {    
        addIndicatorRow(indicatorList, it)    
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
  
    space(root, 15)    
  
    val signalControlButton = actionButton("🎛  SIGNAL CONTROL")    
    signalControlButton.setOnClickListener { showSignalControl() }    
    addFullWidth(root, signalControlButton, 48)    
  
    space(root, 8)    
  
    val studentPageButton = actionButton("👤  STUDENT USER PAGE")
    studentPageButton.setOnClickListener {
        startActivity(android.content.Intent(this, StudentPageActivity::class.java))
    }
    addFullWidth(root, studentPageButton, 48)

    space(root, 8)

    val settingsButton = actionButton("⚙  SETTINGS")    
    settingsButton.setOnClickListener { showSettings() }    
    addFullWidth(root, settingsButton, 48)    
}    
  

 // SUBSCRIPTION SCREEN

private fun showSubscriptionScreen() {
    currentScreen = "SUBSCRIPTION"
    val scroll = ScrollView(this)
    root = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(20), dp(16), dp(24))
        setBackgroundColor(bg)
    }
    scroll.addView(root)
    setContentView(scroll)

    val back = actionButton("← BACK TO ACCESS OPTIONS")
    back.setOnClickListener { checkSubscriptionGate() }
    addFullWidth(root, back, 46)
    space(root, 16)

    addFullWidth(root, makeText("SUBSCRIPTION PLANS", 25f, green, true))
    addFullWidth(root, makeText("20-day free trial • Secure account-based access", 12f, muted))
    space(root, 14)

    val statusCard = cardLayout()
    val statusText = makeText("Checking your trial status...", 15f, yellow, true)
    addFullWidth(statusCard, statusText)
    space(statusCard, 6)
    addFullWidth(statusCard, makeText(
        "Your trial starts when your account first checks subscription status. One trial per verified account.",
        12f, muted
    ))
    addFullWidth(root, statusCard)
    space(root, 16)

    addFullWidth(root, makeText("AVAILABLE PLANS", 18f, white, true))
    space(root, 8)

    val plans = listOf(
        Triple("MONTHLY", "MONTHLY • 30 DAYS", "₹399"),
        Triple("QUARTERLY", "QUARTERLY • 90 DAYS", "₹999"),
        Triple("YEARLY", "YEARLY • 365 DAYS", "₹3,999")
    )
    plans.forEach { plan ->
        val planCard = cardLayout()
        addFullWidth(planCard, makeText(plan.second, 13f, green, true))
        space(planCard, 4)
        addFullWidth(planCard, makeText(plan.third, 25f, white, true))
        addFullWidth(planCard, makeText(
            "Pay directly using any UPI app. Enter the UTR after payment; access activates after admin verification.",
            11f, muted
        ))
        val payButton = actionButton("PAY ${plan.third} • UPI")
        payButton.setOnClickListener {
            startSubscriptionPayment(plan.first)
        }
        addFullWidth(planCard, payButton, 46)
        addFullWidth(root, planCard)
        space(root, 10)
    }

    val refresh = actionButton("REFRESH SUBSCRIPTION STATUS")
    refresh.setOnClickListener {
        statusText.text = "Refreshing status..."
        statusText.setTextColor(yellow)
        loadSubscriptionStatus(statusText)
    }
    addFullWidth(root, refresh, 48)
    space(root, 12)
    addFullWidth(root, makeText(
        "Direct UPI payment: submit your UTR after paying. Admin verifies the bank credit before your subscription is activated.",
        11f, muted
    ))

    loadSubscriptionStatus(statusText)
}

private fun startSubscriptionPayment(planCode: String) {
    Toast.makeText(this, "Creating UPI payment request...", Toast.LENGTH_SHORT).show()
    thread {
        try {
            val order = postJson(
                "/subscription/payment/order",
                JSONObject().put("plan_code", planCode)
            )
            val orderId = order.getString("order_id")
            val upiId = order.getString("upi_id")
            val payee = order.optString("payee_name", "NIFTY AI PRO")
            val amount = order.getInt("amount")
            runOnUiThread {
                val panel = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(20), dp(8), dp(20), dp(8))
                }
                val info = makeText(
                    "Amount: ₹$amount\nUPI ID: $upiId\nOrder: $orderId\n\n1. Open any UPI app and complete payment.\n2. Return here and enter the UTR / transaction ID.\n3. Admin will verify the bank credit before activating your plan.",
                    13f, white
                )
                panel.addView(info)
                val utrInput = EditText(this).apply {
                    hint = "Enter 8-40 character UTR"
                    setSingleLine(true)
                    setTextColor(white)
                    setHintTextColor(muted)
                    setPadding(dp(12), dp(10), dp(12), dp(10))
                }
                val dialog = android.app.AlertDialog.Builder(this)
                    .setTitle("Direct UPI Payment")
                    .setView(panel)
                    .setNegativeButton("CLOSE", null)
                    .setNeutralButton("OPEN UPI APP", null)
                    .setPositiveButton("SUBMIT UTR", null)
                    .create()
                panel.addView(utrInput, LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, dp(52)
                ).apply { topMargin = dp(14) })
                dialog.setOnShowListener {
                    dialog.getButton(android.app.AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                        try {
                            val uri = Uri.Builder().scheme("upi").authority("pay")
                                .appendQueryParameter("pa", upiId)
                                .appendQueryParameter("pn", payee)
                                .appendQueryParameter("am", String.format(Locale.US, "%.2f", amount.toDouble()))
                                .appendQueryParameter("cu", "INR")
                                .appendQueryParameter("tn", "NIFTY AI PRO $planCode")
                                .appendQueryParameter("tr", orderId)
                                .build()
                            val intent = android.content.Intent(android.content.Intent.ACTION_VIEW, uri)
                            startActivity(android.content.Intent.createChooser(intent, "Pay with UPI"))
                        } catch (e: Exception) {
                            Toast.makeText(this, "No compatible UPI app found. Please check your UPI apps.", Toast.LENGTH_LONG).show()
                        }
                    }
                    dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                        val utr = utrInput.text.toString().trim()
                        if (utr.length < 8 || !utr.all { it.isLetterOrDigit() }) {
                            utrInput.error = "Enter a valid UTR / transaction ID"
                            return@setOnClickListener
                        }
                        thread {
                            try {
                                postJson(
                                    "/subscription/payment/submit",
                                    JSONObject().put("order_id", orderId).put("utr", utr)
                                )
                                runOnUiThread {
                                    dialog.dismiss()
                                    Toast.makeText(
                                        this,
                                        "UTR submitted. Subscription will activate after admin verifies payment.",
                                        Toast.LENGTH_LONG
                                    ).show()
                                    showSubscriptionScreen()
                                }
                            } catch (e: Exception) {
                                runOnUiThread {
                                    Toast.makeText(this, e.message ?: "Could not submit UTR.", Toast.LENGTH_LONG).show()
                                }
                            }
                        }
                    }
                }
                dialog.show()
            }
        } catch (e: Exception) {
            runOnUiThread {
                Toast.makeText(this, e.message ?: "Could not create UPI payment request.", Toast.LENGTH_LONG).show()
            }
        }
    }
}

private fun postJson(path: String, payload: JSONObject): JSONObject {
    val user = FirebaseAuth.getInstance().currentUser
        ?: throw Exception("Please sign in again.")
    val token = Tasks.await(user.getIdToken(true)).token
        ?: throw Exception("Could not verify your account.")
    val connection = (URL("$baseUrl$path").openConnection() as HttpURLConnection).apply {
        connectTimeout = 20000
        readTimeout = 30000
        requestMethod = "POST"
        doOutput = true
        setRequestProperty("Authorization", "Bearer $token")
        setRequestProperty("Content-Type", "application/json; charset=utf-8")
    }
    try {
        connection.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
        val code = connection.responseCode
        val stream = if (code in 200..299) connection.inputStream else connection.errorStream
        val body = stream?.bufferedReader()?.use { it.readText() } ?: ""
        if (code !in 200..299) {
            val detail = try { JSONObject(body).optString("detail", "Payment request failed.") }
                catch (_: Exception) { "Payment request failed (HTTP $code)." }
            throw Exception(detail)
        }
        return JSONObject(body)
    } finally {
        connection.disconnect()
    }
}

private fun loadSubscriptionStatus(statusText: TextView) {
    thread {
        var message = ""
        var color = green
        try {
            val user = FirebaseAuth.getInstance().currentUser
                ?: throw Exception("Please sign in again.")
            val token = Tasks.await(user.getIdToken(true)).token
                ?: throw Exception("Could not verify your account.")
            val connection = (URL("$baseUrl/subscription/status").openConnection() as HttpURLConnection).apply {
                connectTimeout = 20000
                readTimeout = 25000
                requestMethod = "GET"
                setRequestProperty("Authorization", "Bearer $token")
            }
            try {
                val code = connection.responseCode
                val stream = if (code in 200..299) connection.inputStream else connection.errorStream
                val body = stream?.bufferedReader()?.use { it.readText() } ?: ""
                if (code !in 200..299) throw Exception("Subscription status unavailable (HTTP $code).")
                val json = JSONObject(body)
                val entitlement = json.optString("entitlement", "UNKNOWN")
                message = when (entitlement) {
                    "TRIAL" -> "● FREE TRIAL ACTIVE\nTrial valid until: " + json.optString("trial_ends_at")
                    "ACTIVE" -> "● PREMIUM ACTIVE\nPlan: " + json.optString("plan_code", "PAID") +
                        "\nValid until: " + json.optString("paid_until", "--")
                    else -> "● FREE TRIAL EXPIRED\nChoose a plan when secure payment becomes available."
                }
                color = if (entitlement == "EXPIRED") yellow else green
            } finally {
                connection.disconnect()
            }
        } catch (e: Exception) {
            message = "Could not load subscription status. " + (e.message ?: "Please try again.")
            color = red
        }
        runOnUiThread {
            if (currentScreen == "SUBSCRIPTION" && !isFinishing) {
                statusText.text = message
                statusText.setTextColor(color)
            }
        }
    }
}

// SCREEN 1: SIGNAL CONTROL    
  
private fun showSignalControl() {    
    currentScreen = "SIGNAL_CONTROL"    
  
    val scroll = ScrollView(this)    
  
    root = LinearLayout(this).apply {    
        orientation = LinearLayout.VERTICAL    
        setPadding(dp(16), dp(20), dp(16), dp(24))    
        setBackgroundColor(bg)    
    }    
  
    scroll.addView(root)    
    setContentView(scroll)    
  
    val back = actionButton("← BACK TO DASHBOARD")    
    back.setOnClickListener { showDashboard() }    
    addFullWidth(root, back, 46)    
  
    space(root, 14)    
  
    addFullWidth(root, makeText("SIGNAL CONTROL", 25f, green, true))    
  
    addFullWidth(    
        root,    
        makeText(    
            "Control your paper-analysis signal preferences.",    
            12f, muted    
        )    
    )    
  
    space(root, 14)    
  
    val controlCard = cardLayout()    
  
    addFullWidth(    
        controlCard,    
        makeText("MAXIMUM DAILY SIGNALS", 14f, white, true)    
    )    
  
    space(controlCard, 7)    
  
    val limitInput = EditText(this).apply {    
        setTextColor(white)    
        setHintTextColor(muted)    
        hint = "Enter daily signal limit"    
        inputType = android.text.InputType.TYPE_CLASS_NUMBER    
        setText(prefs.getInt("daily_signal_limit", 10).toString())    
        background = rounded(Color.rgb(30, 45, 70), 9)    
        setPadding(dp(12), dp(10), dp(12), dp(10))    
    }    
  
    addFullWidth(controlCard, limitInput)    
  
    space(controlCard, 14)    
  
    val notificationSwitch = Switch(this).apply {    
        text = "Enable signal notifications"    
        setTextColor(white)    
        isChecked = prefs.getBoolean("notifications_enabled", true)    
    }    
  
    addFullWidth(controlCard, notificationSwitch)    
  
    space(controlCard, 12)    
  
    addFullWidth(    
        controlCard,    
        makeText(    
            "Selected timeframe: $timeframe\nSelected market: $market",    
            12f, muted    
        )    
    )    
  
    space(controlCard, 14)    
  
    val saveButton = actionButton("SAVE SIGNAL CONTROL")    
  
    saveButton.setOnClickListener {    
        val limit = limitInput.text.toString().toIntOrNull()    
  
        if (limit == null || limit !in 1..500) {    
            Toast.makeText(    
                this,    
                "Daily limit 1 se 500 ke beech rakho",    
                Toast.LENGTH_LONG    
            ).show()    
            return@setOnClickListener    
        }    
  
        prefs.edit()    
            .putInt("daily_signal_limit", limit)    
            .putBoolean(    
                "notifications_enabled",    
                notificationSwitch.isChecked    
            )    
            .apply()    
  
        Toast.makeText(    
            this,    
            "Signal control preferences saved",    
            Toast.LENGTH_SHORT    
        ).show()    
    }    
  
    addFullWidth(controlCard, saveButton, 48)    
    addFullWidth(root, controlCard)    
  
    space(root, 12)    
  
    addFullWidth(    
        root,    
        makeText(    
            "Note: These preferences are saved on this device. " +    
                "Backend daily-limit enforcement and real push notifications " +    
                "are not connected by this screen yet.",    
            11f, muted    
        )    
    )    
}    
  
// SCREEN 2: SETTINGS    
  
private fun showSettings() {    
    currentScreen = "SETTINGS"    
  
    val scroll = ScrollView(this)    
  
    root = LinearLayout(this).apply {    
        orientation = LinearLayout.VERTICAL    
        setPadding(dp(16), dp(20), dp(16), dp(24))    
        setBackgroundColor(bg)    
    }    
  
    scroll.addView(root)    
    setContentView(scroll)    
  
    val back = actionButton("← BACK TO DASHBOARD")    
    back.setOnClickListener { showDashboard() }    
    addFullWidth(root, back, 46)    
  
    space(root, 14)    
  
    addFullWidth(root, makeText("SETTINGS", 25f, green, true))    
  
    addFullWidth(    
        root,    
        makeText(    
            "App preferences and broker account information.",    
            12f, muted    
        )    
    )    
  
    space(root, 14)    
  
    val appCard = cardLayout()    
  
    addFullWidth(    
        appCard,    
        makeText("APP PREFERENCES", 16f, green, true)    
    )    
  
    space(appCard, 10)    
  
    addFullWidth(    
        appCard,    
        makeText(    
            "Market category: $category\n" +    
                "Selected instrument: $market\n" +    
                "Selected timeframe: $timeframe\n" +    
                "Mode: Educational Paper Analysis",    
            13f, white    
        )    
    )    
  
    addFullWidth(root, appCard)    
  
    space(root, 16)    
  
    addFullWidth(    
        root,    
        makeText("BROKER ACCOUNTS", 19f, green, true)    
    )    
  
    space(root, 8)    
  
    val brokerCard = cardLayout()    
  
    addFullWidth(    
        brokerCard,    
        makeText("UPSTOX", 16f, white, true)    
    )    
  
    space(brokerCard, 7)    
  
    addFullWidth(    
        brokerCard,    
        makeText(    
            "Upstox market-data connection is managed by the backend.",    
            12f, muted    
        )    
    )    
  
    space(brokerCard, 12)    
  
    addFullWidth(    
        brokerCard,    
        makeText("MULTI-BROKER SUPPORT", 14f, green, true)    
    )    
  
    space(brokerCard, 6)    
  
    addFullWidth(    
        brokerCard,    
        makeText(    
            "Multiple broker account linking is planned. " +    
                "Secure user login, separate account authorization " +    
                "and backend endpoints are required before connecting " +    
                "additional brokers.",    
            11f, muted    
        )    
    )    
  
    addFullWidth(root, brokerCard)    
  
    space(root, 16)    
  
    addFullWidth(    
        root,    
        makeText(    
            "NIFTY AI PRO • Version 1.0\n" +    
                "Educational paper-analysis application.",    
            11f, muted    
        )    
    )    
}    
  
// SCREEN 3: SIGNAL REPORT    
  
private fun showSignalReport() {    
    currentScreen = "REPORT"    
  
    val scroll = ScrollView(this)    
  
    root = LinearLayout(this).apply {    
        orientation = LinearLayout.VERTICAL    
        setPadding(dp(16), dp(20), dp(16), dp(24))    
        setBackgroundColor(bg)    
    }    
  
    scroll.addView(root)    
    setContentView(scroll)    
  
    val back = actionButton("← BACK TO DASHBOARD")    
    back.setOnClickListener { showDashboard() }    
    addFullWidth(root, back, 46)    
  
    space(root, 12)    
  
    addFullWidth(root, makeText("SIGNAL REPORT", 25f, green, true))    
  
    addFullWidth(    
        root,    
        makeText(    
            "Active, completed, superseded and cancelled signals",    
            12f, muted    
        )    
    )    
  
    space(root, 14)    
  
    val content = cardLayout()    
  
    fun reportTab(label: String, icon: String, filter: String) {    
        val button = actionButton("$icon  $label")    
        button.gravity = Gravity.CENTER_VERTICAL    
        button.setPadding(dp(16), dp(12), dp(12), dp(12))    
  
        button.setOnClickListener {    
            content.removeAllViews()    
            content.addView(    
                makeText("Loading $label...", 13f, yellow, true)    
            )    
            loadSignalHistory(content, filter)    
        }    
  
        addFullWidth(root, button, 48)    
        space(root, 9)    
    }    
  
    reportTab("1. ACTIVE SIGNAL", "🟢", "ACTIVE")    
    reportTab("2. COMPLETED SIGNAL", "🏁", "COMPLETE")    
    reportTab("3. SUPERSEDED SIGNAL", "🔁", "SUPERSEDED")    
    reportTab("4. CANCELLED SIGNAL", "🚫", "CANCELLED")    
  
    val overallButton = actionButton("📈  5. OVERALL SIGNAL REPORT")    
  
    overallButton.setOnClickListener {    
        content.removeAllViews()    
        content.addView(    
            makeText("Loading accuracy report...", 13f, yellow, true)    
        )    
        loadOverallAccuracy(content)    
    }    
  
    addFullWidth(root, overallButton, 48)    
    space(root, 12)    
  
    addFullWidth(root, content)    
  
    content.addView(    
        makeText(    
            "Select a report above to view its details.",    
            12f, muted    
        )    
    )    
}    
  
private fun loadSignalHistory(    
    target: LinearLayout,    
    filter: String    
) {    
    thread {    
        var history: JSONArray? = null    
        var error = ""    
  
        try {    
            val json = fetchJson("/signal-history?limit=200")    
  
            if (json.optString("status") != "success") {    
                throw Exception("Signal history unavailable")    
            }    
  
            history = json.optJSONArray("history") ?: JSONArray()    
        } catch (e: Exception) {    
            error = e.message ?: "Could not load signal history"    
        }    
  
        runOnUiThread {    
            target.removeAllViews()    
  
            if (error.isNotEmpty()) {    
                target.addView(makeText("Unable to load: $error", 12f, red))    
                return@runOnUiThread    
            }    
  
            val rows = history ?: JSONArray()    
            var shown = 0    
  
            for (i in 0 until rows.length()) {    
                val item = rows.optJSONObject(i) ?: continue    
  
                val status = item.optString("status", "")    
                    .uppercase(Locale.US)    
  
                val outcome = item.optString("outcome", "")    
                    .uppercase(Locale.US)    
  
                val include = when (filter) {    
                    "ACTIVE" ->    
                        status == "ACTIVE" || status == "TARGET_1_HIT"    
  
                    "COMPLETE" ->    
                        status == "TARGET_2_HIT" ||    
                        status == "STOP_LOSS_HIT" ||    
                        status == "STOP_AFTER_TARGET_1" ||    
                        status == "AMBIGUOUS" ||    
                        outcome == "WIN" ||    
                        outcome == "WIN_T1" ||    
                        outcome == "LOSS" ||    
                        outcome == "AMBIGUOUS"    
  
                    "SUPERSEDED" ->    
                        status == "SUPERSEDED" ||    
                        outcome == "SUPERSEDED"    
  
                    "CANCELLED" ->    
                        status == "CANCELLED" ||    
                        outcome == "CANCELLED"    
  
                    else -> false    
                }    
  
                if (!include) continue    
  
                shown++    
  
                val signal = item.optString("signal", "--")    
  
                val signalColor = when (signal) {    
                    "BUY" -> green    
                    "SELL" -> red    
                    else -> yellow    
                }    
  
                val entry = item.optDouble("entry_price", Double.NaN)    
                val t1 = item.optDouble("target_1", Double.NaN)    
                val t2 = item.optDouble("target_2", Double.NaN)    
                val sl = item.optDouble("stop_loss", Double.NaN)    
                val current = item.optDouble("current_price", Double.NaN)    
  
                val details =    
                    "${item.optString("market", "--")} • " +    
                    "${item.optString("timeframe", "--")}\n" +    
                    "Signal: $signal    Status: $status\n" +    
                    "Outcome: ${if (outcome.isBlank() || outcome == "null") "PENDING" else outcome}\n" +    
                    "Entry: ${formatNumber(entry)}   Current: ${formatNumber(current)}\n" +    
                    "Target 1: ${formatNumber(t1)}   Target 2: ${formatNumber(t2)}\n" +    
                    "Stop Loss: ${formatNumber(sl)}\n" +    
                    "Time: ${item.optString("timestamp", "--")}"    
  
                val itemCard = cardLayout()    
  
                itemCard.addView(    
                    makeText("$signal  •  $status", 14f, signalColor, true)    
                )    
  
                space(itemCard, 5)    
                itemCard.addView(makeText(details, 11f, white))    
                space(target, 9)    
                addFullWidth(target, itemCard)    
            }    
  
            if (shown == 0) {    
                target.addView(    
                    makeText(    
                        "No ${filter.lowercase(Locale.US)} signals found.",    
                        13f, muted    
                    )    
                )    
            }    
        }    
    }    
}    
  
private fun loadOverallAccuracy(target: LinearLayout) {    
    thread {    
        var data: JSONObject? = null    
        var error = ""    
  
        try {    
            val json = fetchJson("/signal-accuracy")    
  
            if (json.optString("status") != "success") {    
                throw Exception("Accuracy report unavailable")    
            }    
  
            data = json.optJSONObject("accuracy") ?: JSONObject()    
        } catch (e: Exception) {    
            error = e.message ?: "Could not load accuracy report"    
        }    
  
        runOnUiThread {    
            target.removeAllViews()    
  
            if (error.isNotEmpty()) {    
                target.addView(makeText("Unable to load: $error", 12f, red))    
                return@runOnUiThread    
            }    
  
            val report = data ?: JSONObject()    
  
            var total = 0    
            var wins = 0    
            var losses = 0    
            var active = 0    
            var superseded = 0    
            var ambiguous = 0    
            var t1 = 0    
            var t2 = 0    
  
            listOf("BUY", "SELL").forEach { direction ->    
                val item = report.optJSONObject(direction) ?: JSONObject()    
  
                total += item.optInt("total_saved")    
                wins += item.optInt("wins")    
                losses += item.optInt("losses")    
                active += item.optInt("active")    
                superseded += item.optInt("superseded")    
                ambiguous += item.optInt("ambiguous")    
                t1 += item.optInt("target_1_hits")    
                t2 += item.optInt("target_2_hits")    
            }    
  
            val resolved = wins + losses    
  
            val accuracy = if (resolved > 0) {    
                String.format(    
                    Locale.US,    
                    "%.2f%%",    
                    wins * 100.0 / resolved    
                )    
            } else {    
                "Not available yet"    
            }    
  
            target.addView(    
                makeText("OVERALL ACCURACY", 18f, green, true)    
            )    
  
            space(target, 8)    
  
            target.addView(makeText(accuracy, 30f, green, true))    
  
            target.addView(    
                makeText(    
                    "Wins ÷ (Wins + Losses). Active, ambiguous, " +    
                        "superseded and cancelled signals are excluded.",    
                    11f, muted    
                )    
            )    
  
            space(target, 14)    
  
            val summary =    
                "Total saved signals: $total\n" +    
                "Wins: $wins\n" +    
                "Losses: $losses\n" +    
                "Resolved signals: $resolved\n" +    
                "Active signals: $active\n" +    
                "Superseded signals: $superseded\n" +    
                "Ambiguous signals: $ambiguous\n" +    
                "Target 1 hits: $t1\n" +    
                "Target 2 hits: $t2"    
  
            target.addView(makeText(summary, 13f, white))    
            space(target, 10)    
  
            target.addView(    
                makeText(    
                    "24H and 48H accuracy require matching time-window " +    
                        "data from the backend. This screen currently " +    
                        "shows the overall report returned by the API.",    
                    11f, muted    
                )    
            )    
        }    
    }    
}    
  
// MARKET CATEGORY AND INSTRUMENTS    
  
private fun buildCategoryButtons() {    
    categoryRow.removeAllViews()    
  
    listOf("INDEX", "EQUITY", "COMMODITY").forEach { item ->    
        val b = makeText(item, 12f, white, true).apply {    
            gravity = Gravity.CENTER    
            background = rounded(if (category == item) blue else card, 12)    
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
  
            if (fromApi.isEmpty()) {
                listOf(
                    "RELIANCE", "HDFCBANK", "ICICIBANK", "BHARTIARTL", "INFY",
                    "TCS", "ITC", "LT", "SBIN", "AXISBANK"
                )
            } else fromApi    
        }    
  
        else -> listOf("GOLD", "SILVER", "CRUDE OIL", "NATURAL GAS")    
    }    
  
    names.forEach { name ->    
        val b = makeText(name, 11f, white, true).apply {    
            gravity = Gravity.CENTER    
            background = rounded(if (market == name) green else card, 11)    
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
  
    listOf("5 MIN", "15 MIN", "30 MIN", "1 HOUR").forEach { tf ->    
        val b = makeText(tf, 11f, white, true).apply {    
            gravity = Gravity.CENTER    
            minWidth = 0    
            includeFontPadding = false    
            background = rounded(if (timeframe == tf) green else blue, 12)    
            setTextColor(if (timeframe == tf) bg else white)    
  
            setOnClickListener {    
                if (timeframe != tf) {    
                    timeframe = tf    
  
                    prefs.edit()    
                        .putString("selected_timeframe", tf)    
                        .apply()    
  
                    buildTimeframeButtons()    
                    resetDisplayedData()    
                    fetchAll()    
                }    
            }    
        }    
  
        val p = LinearLayout.LayoutParams(0, dp(44), 1f)    
        p.setMargins(dp(2), 0, dp(2), 0)    
        timeframeRow.addView(b, p)    
    }    
}    
  
private fun addIndicatorRow(parent: LinearLayout, name: String) {    
    val row = LinearLayout(this).apply {    
        orientation = LinearLayout.HORIZONTAL    
        gravity = Gravity.CENTER_VERTICAL    
        setPadding(dp(9), dp(7), dp(9), dp(7))    
        background = rounded(Color.rgb(24, 39, 65), 9)    
    }    
  
    val label = makeText(name, 12f, white, true)    
  
    // FIXED: makeText() uses value, size, color and bold parameters.    
    val value = makeText("", 12f, yellow, true).apply {    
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
  
private fun fetchAll() {    
    fetchMarketAnalysis()    
    fetchQuote()    
    fetchCandles()    
}    
  
private fun formatNumber(value: Double): String =    
    if (!value.isFinite() || value.isNaN()) "--"    
    else String.format(Locale.US, "%,.2f", value)    
  
// BACKEND API    
  
private fun fetchJson(path: String): JSONObject {    
    val connection =    
        (URL("$baseUrl$path").openConnection() as HttpURLConnection).apply {    
            connectTimeout = 20000    
            readTimeout = 25000    
            requestMethod = "GET"
            val user = FirebaseAuth.getInstance().currentUser
                ?: throw Exception("Please sign in again.")
            val token = Tasks.await(user.getIdToken(true)).token
                ?: throw Exception("Could not get Firebase authentication token.")
            setRequestProperty("Authorization", "Bearer $token")
        }    
  
    try {    
        val code = connection.responseCode    
  
        val stream =    
            if (code in 200..299) connection.inputStream    
            else connection.errorStream    
  
        val body = stream?.bufferedReader()?.use { it.readText() } ?: ""    
  
        if (code !in 200..299) {    
            throw Exception("HTTP $code: $body")    
        }    
  
        return JSONObject(body)    
    } finally {    
        connection.disconnect()    
    }    
}    
  
private fun fetchSectionLists() {
    if (listsLoading) return
    listsLoading = true

    thread {
        val errors = mutableListOf<String>()

        try {
            val top = fetchJson("/equity/top10")
            if (top.optString("status") == "success") {
                top10Stocks = top.optJSONArray("stocks") ?: JSONArray()
            } else {
                errors.add("Equity list: unsuccessful response")
            }
        } catch (e: Exception) {
            errors.add("Equity list: ${e.message ?: "API error"}")
        }

        try {
            val gain = fetchJson("/equity/day-gainers")
            if (gain.optString("status") == "success") {
                dayGainers = gain.optJSONArray("gainers") ?: JSONArray()
            } else {
                errors.add("Day gainers: unsuccessful response")
            }
        } catch (e: Exception) {
            errors.add("Day gainers: ${e.message ?: "API error"}")
        }

        try {
            val comm = fetchJson("/commodity/list")
            if (comm.optString("status") == "success") {
                commodities = comm.optJSONArray("commodities") ?: JSONArray()
            } else {
                errors.add("Commodity list: unsuccessful response")
            }
        } catch (e: Exception) {
            errors.add("Commodity list: ${e.message ?: "API error"}")
        }

        runOnUiThread {
            listsLoading = false
            buildInstrumentButtons()
            renderInstrumentLists()

            val error = errors.joinToString(" | ")
            sectionStatus.text = if (error.isEmpty()) {
                "● EQUITY & COMMODITY LISTS LOADED"
            } else {
                "● LIST WARNING: $error"
            }
            sectionStatus.setTextColor(if (error.isEmpty()) green else yellow)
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

        if (top10Stocks.length() == 0) {
            listOf(
                "RELIANCE", "HDFCBANK", "ICICIBANK", "BHARTIARTL", "INFY",
                "TCS", "ITC", "LT", "SBIN", "AXISBANK"
            ).forEach { symbol ->
                addListLine(
                    instrumentsCard,
                    symbol,
                    "Configured stock • Quote currently unavailable",
                    null
                ) {
                    selectInstrument(symbol)
                }
            }
        } else {
            for (i in 0 until top10Stocks.length()) {
                val item = top10Stocks.optJSONObject(i) ?: continue
                val symbol = item.optString("symbol")
                val price = item.optDouble("last_price", 0.0)
                val change = item.optDouble("net_change", 0.0)

                addListLine(
                    instrumentsCard,
                    if (price > 0) "$symbol  •  ₹${formatNumber(price)}" else symbol,
                    if (price > 0) {
                        "Change: ${formatNumber(change)}  |  ${if (item.optBoolean("live_data")) "LIVE" else "DATA"}"
                    } else {
                        "Configured stock • Quote currently unavailable"
                    },
                    if (price > 0) change >= 0 else null
                ) {
                    selectInstrument(symbol)
                }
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

        if (dayGainers.length() == 0) {
            addFullWidth(
                instrumentsCard,
                makeText("Day-gainer quotes are currently unavailable.", 10f, muted)
            )
        } else {
            for (i in 0 until dayGainers.length()) {
                val item = dayGainers.optJSONObject(i) ?: continue
                val symbol = item.optString("symbol")
                val pct = item.optDouble("change_percent", 0.0)

                addListLine(
                    instrumentsCard,
                    "$symbol  •  ${String.format(Locale.US, "%.2f", pct)}%",
                    "Price: ₹${formatNumber(item.optDouble("last_price", 0.0))}  |  Volume: ${item.optLong("volume")}",
                    pct >= 0
                ) {
                    selectInstrument(symbol)
                }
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

        if (commodities.length() == 0) {
            listOf("GOLD", "SILVER", "CRUDE OIL", "NATURAL GAS").forEach { name ->
                addListLine(
                    instrumentsCard,
                    name,
                    "Configured MCX commodity • Quote currently unavailable",
                    null
                ) {
                    selectInstrument(name)
                }
            }
        } else {
            for (i in 0 until commodities.length()) {
                val item = commodities.optJSONObject(i) ?: continue
                val name = item.optString("name")
                val symbol = item.optString("symbol")
                val price = item.optDouble("last_price", 0.0)
                val change = item.optDouble("net_change", 0.0)

                addListLine(
                    instrumentsCard,
                    if (price > 0) "$name  •  ₹${formatNumber(price)}" else name,
                    if (price > 0) {
                        "$symbol  |  Change: ${formatNumber(change)}  |  ${if (item.optBoolean("live_data")) "LIVE" else "DATA"}"
                    } else {
                        "$symbol • Quote currently unavailable"
                    },
                    if (price > 0) change >= 0 else null
                ) {
                    selectInstrument(name)
                }
            }
        }
    } else {
        addFullWidth(
            instrumentsCard,
            makeText("INDEX MARKET", 12f, green, true)
        )
        addListLine(instrumentsCard, "NIFTY 50", "NSE Index") {
            selectInstrument("NIFTY 50")
        }
        addListLine(instrumentsCard, "BANK NIFTY", "NSE Bank Index") {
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
  
// MARKET ANALYSIS    
  
private fun fetchMarketAnalysis() {    
    if (marketAnalysisLoading) return    
  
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
                    json?.optString("message", "Analysis unsuccessful")    
                )    
            }    
        } catch (e: Exception) {    
            error = e.message ?: "Analysis request failed"    
        }    
  
        runOnUiThread {    
            marketAnalysisLoading = false    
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
                    error + "\nThis instrument/timeframe may not be supported by the backend."    
  
                indicatorStatus.text = "● INDICATOR DATA UNAVAILABLE"    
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
            .append(analysis?.optString("note", "Paper analysis only."))    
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
        if (patterns == null || patterns.length() == 0) {    
            "None detected"    
        } else {    
            (0 until patterns.length())    
                .joinToString(", ") { patterns.optString(it) }    
        }    
  
    setIndicator("Candlestick Pattern", patternText)    
  
    setIndicator(    
        "Breakout / Breakdown",    
        breakout?.optString("status", "Unavailable") ?: "Unavailable"    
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
  
// LIVE MARKET QUOTE    
  
private fun fetchQuote() {    
    if (quoteLoading) return    
  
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
                    result?.optString("message", "Quote unavailable")    
                )    
            }    
        } catch (e: Exception) {    
            error = e.message ?: "Quote request failed"    
        }    
  
        runOnUiThread {    
            quoteLoading = false    
  
            if (market != requestedMarket) return@runOnUiThread    
  
            if (result != null && error.isEmpty()) {    
                val data = result!!.optJSONObject("data") ?: result!!    
  
                val price = data.optDouble("last_price", 0.0)    
                val open = data.optDouble("open", 0.0)    
                val high = data.optDouble("high", 0.0)    
                val low = data.optDouble("low", 0.0)    
                val change = data.optDouble("net_change", 0.0)    
                val live = data.optBoolean("live_data", false)    
                val stamp = data.optString("timestamp", "--")    
  
                liveStatus.text =    
                    if (live) "● LIVE DATA" else "● DATA RECEIVED"    
  
                liveStatus.setTextColor(if (live) green else yellow)    
  
                livePrice.text = "₹ ${formatNumber(price)}"    
                livePrice.setTextColor(if (change >= 0) green else red)    
  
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
  
// CANDLESTICK CHART    
  
private fun fetchCandles() {    
    if (candlesLoading) return    
  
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
                    json.optString("message", "Candle API unsuccessful")    
                )    
            }    
  
            val array = json.optJSONArray("candles")    
                ?: throw Exception("Response has no candles array")    
  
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
  
                if (c.open > 0 &&    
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
  
            if (market != requestedMarket ||    
                timeframe != requestedTimeframe    
            ) return@runOnUiThread    
  
            if (error.isEmpty()) {    
                chart.setCandles(list)    
                candleStatus.text =    
                    "● CHART DATA RECEIVED • ${list.size} CANDLES"    
                candleStatus.setTextColor(green)    
            } else {    
                candleStatus.text = "● CHART UNAVAILABLE: $error"    
                candleStatus.setTextColor(red)    
            }    
        }    
    }    
}    
  
// BACKEND STATUS    
  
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
            backendStatus.text =    
                if (ok) "● BACKEND CONNECTED • v$version"    
                else "● BACKEND CONNECTION FAILED"    
  
            backendStatus.setTextColor(if (ok) green else red)    
        }    
    }    
}    
  
// CHART VIEW    
  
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
        val range = (maxPrice - minPrice).coerceAtLeast(0.01)    
  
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
  
        val spacing = (right - left) / candles.size.toFloat()    
  
        val candleWidth =    
            (spacing * 0.58f).coerceAtLeast(dp(2).toFloat())    
  
        candles.forEachIndexed { index, c ->    
            val x = left + spacing * (index + 0.5f)    
  
            paint.color = if (c.close >= c.open) green else red    
            paint.strokeWidth = dp(1).toFloat()    
  
            canvas.drawLine(x, y(c.high), x, y(c.low), paint)    
  
            paint.style = Paint.Style.FILL    
  
            val bodyTop = minOf(y(c.open), y(c.close))    
            val bodyBottom = maxOf(y(c.open), y(c.close))    
  
            canvas.drawRect(    
                RectF(    
                    x - candleWidth / 2f,    
                    bodyTop,    
                    x + candleWidth / 2f,    
                    maxOf(bodyBottom, bodyTop + dp(2).toFloat())    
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
  
// EXIT CONFIRMATION AND BACK BUTTON    
  
private fun showExitConfirmation() {    
    if (exitDialogOpen) return    
  
    exitDialogOpen = true    
  
    android.app.AlertDialog.Builder(this)    
        .setTitle("Exit NIFTY AI PRO?")    
        .setMessage("Kya aap application band karna chahte hain?")    
        .setPositiveButton("YES") { _, _ ->    
            finish()    
        }    
        .setNegativeButton("NO") { dialog, _ ->    
            dialog.dismiss()    
        }    
        .setOnDismissListener {    
            exitDialogOpen = false    
        }    
        .show()    
}    
  
@Suppress("DEPRECATION")    
override fun onBackPressed() {    
    if (isFinishing) return    
  
    if (currentScreen == "DASHBOARD") {    
        showExitConfirmation()    
    } else {    
        showDashboard()    
    }    
}

}
