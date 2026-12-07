package com.niftyaipro.admin

import android.app.Activity
import android.os.Bundle
import android.graphics.Color
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.widget.*
import org.json.JSONObject
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

class AdminActivity : Activity() {
    private val bg = Color.rgb(5, 13, 25)
    private val card = Color.rgb(16, 29, 47)
    private val green = Color.rgb(35, 210, 135)
    private val blue = Color.rgb(45, 130, 255)
    private val white = Color.WHITE
    private val muted = Color.rgb(155, 172, 198)
    private lateinit var root: LinearLayout
    private lateinit var status: TextView
    private var token: String? = null
    private var users = JSONArray()
    private lateinit var search: EditText

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun text(value: String, size: Float, color: Int = white, bold: Boolean = false) =
        TextView(this).apply {
            text = value; textSize = size; setTextColor(color)
            if (bold) setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER_VERTICAL
        }
    private fun field(hintText: String, password: Boolean = false) = EditText(this).apply {
        hint = hintText; setHintTextColor(muted); setTextColor(white); textSize = 15f
        setSingleLine(true); setPadding(dp(14), dp(10), dp(14), dp(10))
        setBackgroundColor(card)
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
        val stats = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), dp(12), dp(14), dp(12)); setBackgroundColor(card) }
        add(root, stats)
        add(stats, text("TOTAL USERS     ${counts[0]}     •     VERIFIED     ${counts[1]}", 14f, green, true))
        add(stats, text("PENDING EMAIL     ${counts[2]}     •     DISABLED     ${counts[3]}", 13f, muted))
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
        val old = root.findViewWithTag<LinearLayout>("user-list")
        if (old != null) root.removeView(old)
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; tag = "user-list" }
        for (i in 0 until users.length()) {
            val u = users.optJSONObject(i) ?: continue
            val values = listOf("display_name", "email", "phone_number", "uid")
            val matches = values.any { u.optString(it).lowercase().contains(q) }
            if (!matches) continue
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; setPadding(dp(14), dp(12), dp(14), dp(12))
                setBackgroundColor(card)
            }
            val name = u.optString("display_name").ifBlank { "Name not available" }
            add(item, text(name, 17f, white, true))
            add(item, text("Email: ${u.optString("email", "—")}", 13f, muted))
            add(item, text("Mobile: ${u.optString("phone_number", "—")}", 13f, muted))
            add(item, text("Email: ${if (u.optBoolean("email_verified")) "Verified" else "Pending"}   •   Account: ${if (u.optBoolean("disabled")) "Disabled" else "Active"}", 12f, green))
            add(item, text("UID: ${u.optString("uid")}", 10f, muted))
            add(list, item)
            val gap = View(this); add(list, gap, 7)
        }
        add(root, list)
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
