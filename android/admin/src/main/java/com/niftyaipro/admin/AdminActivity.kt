package com.niftyaipro.admin

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.graphics.Color
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.graphics.drawable.GradientDrawable
import android.widget.*
import org.json.JSONObject
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

class AdminActivity : Activity() {
    private val bg = Color.rgb(5, 15, 29)
    private val card = Color.rgb(14, 30, 49)
    private val header = Color.rgb(19, 48, 69)
    private val green = Color.rgb(43, 222, 165)
    private val blue = Color.rgb(43, 126, 245)
    private val white = Color.rgb(244, 249, 255)
    private val muted = Color.rgb(161, 181, 204)
    private val line = Color.rgb(38, 67, 91)
    private lateinit var root: LinearLayout
    private lateinit var status: TextView
    private var token: String? = null
    private var users = JSONArray()
    private lateinit var search: EditText

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun rounded(color: Int, stroke: Int? = null) = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(12).toFloat()
        if (stroke != null) setStroke(dp(1), stroke)
    }
    private fun safe(u: JSONObject, key: String): String {
        val value = u.opt(key)
        return if (value == null || value == JSONObject.NULL || value.toString() == "null" || value.toString().isBlank()) "—" else value.toString()
    }
    private fun isFutureUtc(value: String): Boolean {
        if (value == "—" || value.length < 19) return false
        return try {
            val end = value.substring(0, 19).replace('T', ' ')
            val formatter = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
            end > formatter.format(Date())
        } catch (_: Exception) { false }
    }

    private fun trialLabel(u: JSONObject): String {
        if (safe(u, "trial_started_at") == "—") return "NOT STARTED"
        return if (u.optString("subscription_status") == "TRIAL" && isFutureUtc(safe(u, "trial_ends_at"))) "ACTIVE" else "EXPIRED"
    }

    private fun subscriptionLabel(u: JSONObject): String {
        val plan = safe(u, "plan_code").uppercase()
        return if (u.optString("subscription_status") == "ACTIVE" && isFutureUtc(safe(u, "paid_until"))) (if (plan == "—") "PAID" else plan) + " ACTIVE" else if (plan != "—") plan + " EXPIRED" else "NO PLAN"
    }
    private fun text(value: String, size: Float, color: Int = white, bold: Boolean = false) =
        TextView(this).apply {
            text = value; textSize = size; setTextColor(color)
            if (bold) setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER_VERTICAL
        }
    private fun field(hintText: String, password: Boolean = false) = EditText(this).apply {
        hint = hintText; setHintTextColor(muted); setTextColor(white); textSize = 15f
        setSingleLine(true); setPadding(dp(14), dp(10), dp(14), dp(10))
        background = rounded(card, line)
        if (password) inputType = 129 else inputType = 33
    }
    private fun add(parent: LinearLayout, view: View, height: Int = -2) {
        parent.addView(view, LinearLayout.LayoutParams(-1, if (height == -2) -2 else dp(height)).apply {
            bottomMargin = dp(10)
        })
    }
    private fun button(label: String, action: () -> Unit) = Button(this).apply {
        text = label; isAllCaps = false; setTextColor(white)
        setBackgroundColor(blue); setOnClickListener { action() }
    }
    private fun request(method: String, url: String, body: JSONObject? = null, bearer: String? = null): JSONObject {
        val c = (URL(url).openConnection() as HttpURLConnection)
        c.requestMethod = method
        c.connectTimeout = 15000; c.readTimeout = 20000
        c.setRequestProperty("Accept", "application/json")
        if (body != null) {
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
        }
        if (!bearer.isNullOrBlank()) c.setRequestProperty("Authorization", "Bearer $bearer")
        if (body != null) c.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
        val code = c.responseCode
        val stream = if (code in 200..299) c.inputStream else c.errorStream
        val raw = stream?.bufferedReader()?.use { it.readText() } ?: "{}"
        c.disconnect()
        val json = JSONObject(raw)
        if (code !in 200..299) {
            val detail = json.optString("detail", json.optJSONObject("error")?.optString("message") ?: "Request failed ($code)")
            throw Exception(detail)
        }
        return json
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = bg; window.navigationBarColor = bg
        showLogin()
    }

    private fun base(title: String, subtitle: String) {
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(26), dp(20), dp(24))
            setBackgroundColor(bg)
        }
        val scroll = ScrollView(this).apply { addView(root) }
        setContentView(scroll)
        add(root, text(title, 26f, green, true))
        add(root, text(subtitle, 12f, muted))
        status = text("", 13f, muted)
        add(root, status)
    }

    private fun showLogin() {
        base("NIFTY AI PRO ADMIN", "SECURE MASTER ADMIN ACCESS")
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(18), dp(16), dp(18))
            setBackgroundColor(card)
        }
        add(root, panel)
        add(panel, text("Admin Login", 20f, white, true))
        val email = field("Admin email address")
        val password = field("Password", true)
        add(panel, email, 54); add(panel, password, 54)
        add(panel, button("SIGN IN") {
            val e = email.text.toString().trim()
            val p = password.text.toString()
            if (e.isBlank() || p.isBlank()) { status.text = "Email aur password bharein."; return@button }
            status.text = "Signing in..."
            Thread {
                try {
                    val body = JSONObject().put("email", e).put("password", p).put("returnSecureToken", true)
                    val encodedKey = URLEncoder.encode(BuildConfig.FIREBASE_WEB_API_KEY, "UTF-8")
                    val result = request("POST", "https://identitytoolkit.googleapis.com/v1/accounts:signInWithPassword?key=$encodedKey", body)
                    val newToken = result.optString("idToken")
                    if (newToken.isBlank()) throw Exception("Firebase session token missing.")
                    token = newToken
                    val me = request("GET", BuildConfig.BACKEND_URL + "/admin/api/users", bearer = newToken)
                    runOnUiThread { showDashboard(me.optJSONArray("users") ?: JSONArray()) }
                } catch (ex: Exception) {
                    runOnUiThread { status.text = ex.message ?: "Login failed." }
                }
            }.start()
        })
        add(root, text("Access is restricted by the server to the verified Master Admin account.", 12f, muted))
    }

    private fun showDashboard(data: JSONArray) {
        users = data
        base("ADMIN DASHBOARD", "NIFTY AI PRO • USER MANAGEMENT")
        val counts = intArrayOf(data.length(), 0, 0, 0)
        for (i in 0 until data.length()) {
            val u = data.optJSONObject(i) ?: continue
            if (u.optBoolean("email_verified")) counts[1]++
            else counts[2]++
            if (u.optBoolean("disabled")) counts[3]++
        }
        val stats = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), dp(12), dp(14), dp(12)); background = rounded(card, line) }
        add(root, stats)
        add(stats, text("TOTAL USERS       ${counts[0]}", 14f, green, true))
        add(stats, text("VERIFIED             ${counts[1]}       •       PENDING EMAIL       ${counts[2]}", 12f, muted))
        add(stats, text("DISABLED              ${counts[3]}", 12f, muted))
        search = field("Search name, email, mobile or UID")
        add(root, search, 54)
        search.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { renderUsers() }
            override fun afterTextChanged(s: android.text.Editable?) {}
        })
        add(root, button("REFRESH USERS") { refreshUsers() })
        add(root, button("SIGN OUT") { token = null; showLogin() })
        renderUsers()
    }

    private fun renderUsers() {
        val q = if (::search.isInitialized) search.text.toString().trim().lowercase() else ""
        val old = root.findViewWithTag<HorizontalScrollView>("user-table")
        if (old != null) root.removeView(old)

        val tableContent = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(1), dp(1), dp(1), dp(1))
            background = rounded(line)
        }
        val columns = listOf(
            "NAME" to 150,
            "EMAIL" to 230,
            "MOBILE" to 140,
            "EMAIL STATUS" to 130,
            "ACCOUNT" to 110,
            "FREE TRIAL" to 125,
            "SUBSCRIPTION" to 150,
            "UID" to 230,
            "DETAILS" to 110,
            "ACTION" to 110
        )
        fun tableRow(values: List<String>, isHeader: Boolean, index: Int = 0, onDelete: (() -> Unit)? = null, onDetails: (() -> Unit)? = null) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setBackgroundColor(if (isHeader) header else if (index % 2 == 0) card else Color.rgb(10, 24, 41))
            }
            values.forEachIndexed { col, value ->
                val cell = TextView(this).apply {
                    text = value
                    textSize = if (isHeader) 11f else 12f
                    setTextColor(if (isHeader) green else if (col == 3 && value == "VERIFIED") green else if (col == 4 && value == "ACTIVE") green else white)
                    if (isHeader) setTypeface(null, Typeface.BOLD)
                    if (!isHeader && col == values.lastIndex && onDelete != null) { setTextColor(Color.RED); setTypeface(null, Typeface.BOLD); isClickable = true; setOnClickListener { onDelete() } }
                    if (!isHeader && col == values.lastIndex - 1 && onDetails != null) { setTextColor(blue); setTypeface(null, Typeface.BOLD); isClickable = true; setOnClickListener { onDetails() } }
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(12), dp(14), dp(12), dp(14))
                    maxLines = 2
                }
                row.addView(cell, LinearLayout.LayoutParams(dp(columns[col].second), dp(if (isHeader) 48 else 66)))
                if (col < values.lastIndex) {
                    val divider = View(this).apply { setBackgroundColor(line) }
                    row.addView(divider, LinearLayout.LayoutParams(dp(1), dp(if (isHeader) 48 else 66)))
                }
            }
            tableContent.addView(row)
            val separator = View(this).apply { setBackgroundColor(line) }
            tableContent.addView(separator, LinearLayout.LayoutParams(-1, dp(1)))
        }

        tableRow(columns.map { it.first }, true)
        var shown = 0
        for (i in 0 until users.length()) {
            val u = users.optJSONObject(i) ?: continue
            val name = safe(u, "display_name")
            val email = safe(u, "email")
            val mobile = safe(u, "phone_number")
            val uid = safe(u, "uid")
            val verified = if (u.optBoolean("email_verified")) "VERIFIED" else "PENDING"
            val account = if (u.optBoolean("disabled")) "DISABLED" else "ACTIVE"
            val searchable = listOf(name, email, mobile, uid).joinToString(" ").lowercase()
            if (!searchable.contains(q)) continue
            tableRow(listOf(name, email, mobile, verified, account, trialLabel(u), subscriptionLabel(u), uid, "VIEW", "DELETE"), false, shown,
                onDelete = { confirmDelete(uid, name, email) },
                onDetails = { showUserDetails(u) })
            shown++
        }
        if (shown == 0) {
            val empty = text("No users found", 14f, muted).apply { gravity = Gravity.CENTER; setPadding(dp(16), dp(24), dp(16), dp(24)) }
            tableContent.addView(empty)
        }

        val horizontal = HorizontalScrollView(this).apply {
            tag = "user-table"
            isHorizontalScrollBarEnabled = true
            addView(tableContent)
        }
        add(root, text("USER DIRECTORY  •  Swipe sideways to view all columns", 12f, muted, true))
        add(root, horizontal)
    }

    private fun showUserDetails(u: JSONObject) {
        val details = listOf(
            "Full name" to safe(u, "display_name"),
            "Email" to safe(u, "email"),
            "Mobile" to safe(u, "phone_number"),
            "User ID" to safe(u, "uid"),
            "Email verification" to if (u.optBoolean("email_verified")) "Verified" else "Pending",
            "Account status" to if (u.optBoolean("disabled")) "Disabled" else "Active",
            "Registered" to safe(u, "created_at"),
            "Last sign-in" to safe(u, "last_sign_in"),
            "Trial started" to safe(u, "trial_started_at"),
            "Trial ends" to safe(u, "trial_ends_at"),
            "Subscription status" to safe(u, "subscription_status"),
            "Plan" to safe(u, "plan_code"),
            "Paid until" to safe(u, "paid_until"),
            "Payment reference" to safe(u, "payment_reference"),
            "Latest payment status" to safe(u, "latest_payment_status"),
            "Latest payment amount (INR)" to safe(u, "latest_payment_amount_inr"),
            "Latest payment UTR" to safe(u, "latest_payment_utr"),
            "Payment submitted" to safe(u, "latest_payment_submitted_at"),
            "Latest order ID" to safe(u, "latest_order_id")
        )
        val message = details.joinToString("\\n") { "${it.first}: ${it.second}" }
        AlertDialog.Builder(this)
            .setTitle("USER DETAILS")
            .setMessage(message)
            .setPositiveButton("CLOSE", null)
            .show()
    }

    private fun confirmDelete(uid: String, name: String, email: String) {
        AlertDialog.Builder(this).setTitle("Delete user account?")
            .setMessage("Permanently delete this Firebase account?\n\nName: " + name + "\nEmail: " + email + "\n\nThis cannot be undone.")
            .setNegativeButton("CANCEL", null)
            .setPositiveButton("DELETE PERMANENTLY") { _, _ -> deleteUser(uid) }.show()
    }
    private fun deleteUser(uid: String) {
        val current = token ?: run { showLogin(); return }
        status.text = "Deleting user account..."
        Thread {
            try {
                request("DELETE", BuildConfig.BACKEND_URL + "/admin/api/users/" + URLEncoder.encode(uid, "UTF-8"), bearer = current)
                val result = request("GET", BuildConfig.BACKEND_URL + "/admin/api/users", bearer = current)
                runOnUiThread { showDashboard(result.optJSONArray("users") ?: JSONArray()); status.text = "User account deleted successfully."; status.setTextColor(green) }
            } catch (ex: Exception) {
                runOnUiThread { status.text = ex.message ?: "Could not delete user."; status.setTextColor(Color.RED) }
            }
        }.start()
    }

    private fun refreshUsers() {
        val current = token ?: run { showLogin(); return }
        status.text = "Refreshing users..."
        Thread {
            try {
                val result = request("GET", BuildConfig.BACKEND_URL + "/admin/api/users", bearer = current)
                runOnUiThread { showDashboard(result.optJSONArray("users") ?: JSONArray()) }
            } catch (ex: Exception) {
                runOnUiThread { status.text = ex.message ?: "Refresh failed." }
            }
        }.start()
    }
}
