package com.niftyaipro.app

import android.app.Activity
import android.os.Bundle
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.*
import com.google.firebase.FirebaseException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.PhoneAuthCredential
import com.google.firebase.auth.PhoneAuthOptions
import com.google.firebase.auth.PhoneAuthProvider
import java.util.concurrent.TimeUnit

class AuthActivity : Activity() {
    private val auth by lazy { FirebaseAuth.getInstance() }
    private val bg = Color.rgb(8, 15, 32)
    private val card = Color.rgb(18, 29, 52)
    private val blue = Color.rgb(45, 130, 255)
    private val green = Color.rgb(35, 210, 135)
    private val white = Color.WHITE
    private val muted = Color.rgb(155, 172, 198)

    private lateinit var emailInput: EditText
    private lateinit var passwordInput: EditText
    private lateinit var phoneInput: EditText
    private lateinit var otpInput: EditText
    private lateinit var message: TextView
    private lateinit var accountButton: TextView
    private var isSignUp = false
    private var verificationId: String? = null
    private var resendToken: PhoneAuthProvider.ForceResendingToken? = null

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
    private fun field(hintText: String, inputType: Int): EditText =
        EditText(this).apply {
            hint = hintText
            setHintTextColor(muted)
            setTextColor(white)
            textSize = 15f
            this.inputType = inputType
            setSingleLine(true)
            setPadding(dp(14), dp(10), dp(14), dp(10))
            background = panel(card)
        }
    private fun button(text: String, action: () -> Unit) =
        TextView(this).apply {
            this.text = text
            textSize = 15f
            setTextColor(white)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = panel(blue)
            setPadding(dp(12), dp(14), dp(12), dp(14))
            setOnClickListener { action() }
        }
    private fun gap(parent: LinearLayout, h: Int = 12) {
        parent.addView(View(this), LinearLayout.LayoutParams(1, dp(h)))
    }
    private fun add(parent: LinearLayout, view: View, h: Int = -2) {
        parent.addView(view, LinearLayout.LayoutParams(-1, if (h == -2) -2 else dp(h)))
    }
    private fun showMessage(text: String, success: Boolean = false) {
        message.text = text
        message.setTextColor(if (success) green else Color.rgb(255, 190, 65))
    }
    private fun openDashboard() {
        startActivity(android.content.Intent(this, MainActivity::class.java))
        finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (auth.currentUser != null) {
            openDashboard()
            return
        }
        render()
    }

    private fun render() {
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(28), dp(22), dp(30))
            setBackgroundColor(bg)
        }
        val scroll = ScrollView(this).apply { addView(content) }
        setContentView(scroll)

        gap(content, 22)
        add(content, label("NIFTY AI PRO", 30f, green, true))
        add(content, label("SECURE ACCOUNT ACCESS", 12f, muted, true))
        gap(content, 24)

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(20), dp(18), dp(20))
            background = panel(card)
        }
        add(content, box)
        add(box, label(if (isSignUp) "CREATE YOUR ACCOUNT" else "WELCOME BACK", 21f, white, true))
        gap(box, 8)
        add(box, label("Sign in to access your market dashboard", 12f, muted))
        gap(box, 18)

        add(box, label("EMAIL ADDRESS", 12f, muted, true))
        gap(box, 5)
        emailInput = field("Enter your email", android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS)
        add(box, emailInput, 54)
        gap(box, 12)

        add(box, label("PASSWORD", 12f, muted, true))
        gap(box, 5)
        passwordInput = field("Enter password (minimum 6 characters)", android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD)
        add(box, passwordInput, 54)
        gap(box, 14)

        add(box, button(if (isSignUp) "CREATE ACCOUNT" else "LOGIN") {
            emailLogin()
        }, 50)
        gap(box, 10)

        if (!isSignUp) {
            val forgot = label("Forgot password?", 13f, green, true).apply {
                gravity = Gravity.CENTER
                setPadding(0, dp(8), 0, dp(8))
                setOnClickListener { resetPassword() }
            }
            add(box, forgot)
        }

        accountButton = label(
            if (isSignUp) "Already have an account? LOGIN" else "New user? CREATE ACCOUNT",
            13f, blue, true
        ).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(12), 0, dp(12))
            setOnClickListener {
                isSignUp = !isSignUp
                render()
            }
        }
        add(box, accountButton)

        gap(content, 18)
        add(content, label("OR CONTINUE WITH MOBILE OTP", 13f, green, true))
        gap(content, 10)
        phoneInput = field("+91 mobile number", android.text.InputType.TYPE_CLASS_PHONE)
        add(content, phoneInput, 54)
        gap(content, 10)
        add(content, button("SEND OTP") { sendOtp() }, 50)
        gap(content, 10)
        otpInput = field("Enter 6-digit OTP", android.text.InputType.TYPE_CLASS_NUMBER)
        add(content, otpInput, 54)
        gap(content, 10)
        add(content, button("VERIFY OTP & LOGIN") { verifyOtp() }, 50)
        gap(content, 14)

        message = label("Your account is protected by Firebase Authentication.", 12f, muted)
        add(content, message)
        gap(content, 20)
        add(content, label("Use your own account credentials. Never share your OTP.", 11f, muted))
    }

    private fun emailLogin() {
        val email = emailInput.text.toString().trim()
        val password = passwordInput.text.toString()
        if (email.isBlank() || password.isBlank()) {
            showMessage("Please enter email and password.")
            return
        }
        if (password.length < 6) {
            showMessage("Password must be at least 6 characters.")
            return
        }
        val task = if (isSignUp) auth.createUserWithEmailAndPassword(email, password)
                   else auth.signInWithEmailAndPassword(email, password)
        task.addOnCompleteListener(this) { result ->
            if (result.isSuccessful) {
                openDashboard()
            } else {
                showMessage(result.exception?.localizedMessage ?: "Authentication failed.")
            }
        }
    }

    private fun resetPassword() {
        val email = emailInput.text.toString().trim()
        if (email.isBlank()) {
            showMessage("Enter your email first.")
            return
        }
        auth.sendPasswordResetEmail(email).addOnCompleteListener(this) { result ->
            if (result.isSuccessful) showMessage("Password reset email sent.", true)
            else showMessage(result.exception?.localizedMessage ?: "Could not send reset email.")
        }
    }

    private fun normalizedPhone(): String? {
        var number = phoneInput.text.toString().trim().replace(" ", "").replace("-", "")
        if (number.length == 10 && number.all { it.isDigit() }) number = "+91$number"
        else if (number.length == 12 && number.startsWith("91")) number = "+$number"
        return if (number.startsWith("+") && number.length in 11..16) number else null
    }

    private fun sendOtp() {
        val phone = normalizedPhone()
        if (phone == null) {
            showMessage("Enter a valid mobile number with country code, e.g. +91XXXXXXXXXX.")
            return
        }
        showMessage("Sending OTP...")
        val callbacks = object : PhoneAuthProvider.OnVerificationStateChangedCallbacks() {
            override fun onVerificationCompleted(credential: PhoneAuthCredential) {
                signInWithPhoneCredential(credential)
            }
            override fun onVerificationFailed(e: FirebaseException) {
                showMessage(e.localizedMessage ?: "Phone verification failed.")
            }
            override fun onCodeSent(id: String, token: PhoneAuthProvider.ForceResendingToken) {
                verificationId = id
                resendToken = token
                showMessage("OTP sent. Enter the 6-digit code.", true)
            }
        }
        val options = PhoneAuthOptions.newBuilder(auth)
            .setPhoneNumber(phone)
            .setTimeout(60L, TimeUnit.SECONDS)
            .setActivity(this)
            .setCallbacks(callbacks)
            .build()
        PhoneAuthProvider.verifyPhoneNumber(options)
    }

    private fun verifyOtp() {
        val id = verificationId
        val code = otpInput.text.toString().trim()
        if (id.isNullOrBlank()) {
            showMessage("First tap SEND OTP.")
            return
        }
        if (code.length != 6) {
            showMessage("Enter the 6-digit OTP.")
            return
        }
        signInWithPhoneCredential(PhoneAuthProvider.getCredential(id, code))
    }

    private fun signInWithPhoneCredential(credential: PhoneAuthCredential) {
        auth.signInWithCredential(credential).addOnCompleteListener(this) { result ->
            if (result.isSuccessful) openDashboard()
            else showMessage(result.exception?.localizedMessage ?: "OTP verification failed.")
        }
    }
}
