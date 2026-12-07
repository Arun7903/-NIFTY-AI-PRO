package com.niftyaipro.app

import android.app.Activity
import android.os.Bundle
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

class StudentPageActivity : Activity() {
    private val bg = Color.rgb(8, 15, 32)
    private val card = Color.rgb(18, 29, 52)
    private val green = Color.rgb(35, 210, 135)
    private val blue = Color.rgb(45, 130, 255)
    private val white = Color.WHITE
    private val muted = Color.rgb(155, 172, 198)

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun panel(color: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(16).toFloat()
    }
    private fun label(value: String, size: Float, color: Int = white, bold: Boolean = false) =
        TextView(this).apply {
            text = value
            textSize = size
            setTextColor(color)
            if (bold) setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER_VERTICAL
        }
    private fun add(parent: LinearLayout, view: View, height: Int = -2) {
        parent.addView(view, LinearLayout.LayoutParams(-1, if (height == -2) -2 else dp(height)))
    }
    private fun gap(parent: LinearLayout, h: Int = 12) {
        add(parent, View(this), h)
    }
    private fun section(parent: LinearLayout, title: String, body: String) {
        add(parent, label(title, 16f, green, true))
        gap(parent, 6)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(14), dp(14), dp(14))
            background = panel(card)
        }
        add(box, label(body, 13f, white))
        add(parent, box)
        gap(parent, 14)
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(22), dp(18), dp(28))
            setBackgroundColor(bg)
        }
        val scroll = ScrollView(this).apply { addView(content) }
        setContentView(scroll)

        val back = label("← BACK TO DASHBOARD", 14f, white, true).apply {
            gravity = Gravity.CENTER
            background = panel(blue)
            setPadding(dp(12), dp(12), dp(12), dp(12))
            setOnClickListener { finish() }
        }
        add(content, back, 46)
        gap(content, 18)

        add(content, label("STUDENT PORTAL", 27f, green, true))
        add(content, label("NIFTY AI PRO • EDUCATIONAL MODE", 11f, muted, true))
        gap(content, 18)

        val profile = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
            background = panel(card)
        }
        add(profile, label("WELCOME, STUDENT", 19f, white, true))
        gap(profile, 6)
        add(profile, label("Account type: Student\nUser ID: Not assigned yet\nAccount status: Demo preview", 13f, muted))
        add(content, profile)
        gap(content, 20)

        section(content, "MY LEARNING", "Learning modules and progress will appear here.\n\nStatus: Coming soon")
        section(content, "PAPER PRACTICE", "Educational practice workspace using a virtual balance only.\n\nNo real orders or money transactions.")
        section(content, "MY ACTIVITY", "Your saved learning activity and practice history will appear here.\n\nNo records yet.")
        section(content, "MY PROFILE", "Name: Student\nRole: Student\nInstitute: Not applicable")
        add(content, label("This is a preview page. Student accounts and secure sign-in are not connected yet.", 11f, muted))
    }
}
