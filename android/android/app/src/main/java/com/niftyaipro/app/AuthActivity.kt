package com.niftyaipro.app

import android.app.Activity
import android.os.Bundle
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.content.res.ColorStateList
import android.view.Gravity
import android.view.View
import android.widget.*
import android.text.method.PasswordTransformationMethod
import com.google.firebase.FirebaseException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.PhoneAuthCredential
import com.google.firebase.auth.PhoneAuthOptions
import com.google.firebase.auth.PhoneAuthProvider
import java.util.concurrent.TimeUnit

class AuthActivity : Activity() {
    private val auth by lazy { FirebaseAuth.getInstance() }
    private val bg = Color.rgb(5, 43, 27)
    private val card = Color.rgb(13, 66, 43)
    private val blue = Color.rgb(45, 130, 255)
    private val green = Color.rgb(35, 210, 135)
    private val white = Color.WHITE
    private val muted = Color.rgb(155, 172, 198)

    private lateinit var emailInput: EditText
    private lateinit var passwordInput: EditText
    private lateinit var confirmPasswordInput: EditText
    private lateinit var phoneInput: EditText
    private lateinit var otpInput: EditText
    private lateinit var message: TextView
    private var isSignUp = false
    private var verificationId: String? = null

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
            foreground = RippleDrawable(ColorStateList.valueOf(Color.argb(75, 255, 255, 255)), null, panel(Color.WHITE))
            isClickable = true
            isFocusable = true
            setPadding(dp(12), dp(14), dp(12), dp(14))
            setOnClickListener { action() }
        }
    private fun addPasswordRow(parent: LinearLayout, edit: EditText) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        row.addView(edit, LinearLayout.LayoutParams(0, dp(54), 1f))
        val eye = TextView(this).apply {
            text = "👁"
            textSize = 21f
            gravity = Gravity.CENTER
            setTextColor(white)
            setPadding(dp(14), 0, dp(14), 0)
            setOnClickListener {
                val showing = edit.transformationMethod !is PasswordTransformationMethod
                edit.transformationMethod = if (showing) PasswordTransformationMethod.getInstance() else null
                edit.setSelection(edit.text.length)
                text = if (showing) "👁" else "🙈"
            }
        }
        row.addView(eye, LinearLayout.LayoutParams(dp(54), dp(54)))
        parent.addView(row, LinearLayout.LayoutParams(-1, dp(54)))
    }

    private fun gap(parent: LinearLayout, h: Int = 12) {
        parent.addView(View(this), LinearLayout.LayoutParams(1, dp(h)))
    }
    private fun add(parent: LinearLayout, view: View, h: Int = -2) {
        parent.addView(view, LinearLayout.LayoutParams(-1, if (h == -2) -2 else dp(h)))
    }
    private fun showMessage(text: String, success: Boolean = false) {
        if (!::message.isInitialized) return
        message.text = text
        message.setTextColor(if (success) green else Color.rgb(255, 190, 65))
    }
    private fun openDashboard() {
        try {
            val intent = android.content.Intent(this, MainActivity::class.java)
            intent.addFlags(android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP)
            startActivity(intent)
            finish()
        } catch (e: Exception) {
            showMessage("Login successful, but dashboard could not open: " +
                (e.localizedMessage ?: e.javaClass.simpleName))
        }
    }

    private fun isEmailPasswordAccount(user: FirebaseUser): Boolean =
        user.providerData.any { it.providerId == "password" }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val user = auth.currentUser
        if (user != null) {
            if (isEmailPasswordAccount(user) && !user.isEmailVerified) {
                auth.signOut()
            } else {
                openDashboard()
                return
            }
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
        passwordInput = field("Enter password (minimum 6 characters)", android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD).apply {
            transformationMethod = PasswordTransformationMethod.getInstance()
        }
        addPasswordRow(box, passwordInput)

        if (isSignUp) {
            gap(box, 12)
            add(box, label("CONFIRM PASSWORD", 12f, muted, true))
            gap(box, 5)
            confirmPasswordInput = field("Re-enter your password", android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD).apply {
                transformationMethod = PasswordTransformationMethod.getInstance()
            }
            addPasswordRow(box, confirmPasswordInput)
        }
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

        val accountButton = label(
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
        if (!isSignUp) {
            gap(box, 4)
            add(box, button("RESEND VERIFICATION LINK") { resendVerificationLink() }, 48)
        }

        gap(box, 8)
        message = label("Verification and login messages will appear here.", 13f, muted)
        add(box, message)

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

        gap(content, 20)
        add(content, label("Email verification uses a link sent to your inbox. Never share your OTP.", 11f, muted))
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
        if (isSignUp && password != confirmPasswordInput.text.toString()) {
            showMessage("Password and confirm password do not match.")
            confirmPasswordInput.requestFocus()
            return
        }

        if (isSignUp) {
            showMessage("Creating your account...")
            auth.createUserWithEmailAndPassword(email, password)
                .addOnCompleteListener(this) { result ->
                    if (!result.isSuccessful) {
                        showMessage(result.exception?.localizedMessage ?: "Account creation failed.")
                        return@addOnCompleteListener
                    }
                    val user = auth.currentUser
                    if (user == null) {
                        showMessage("Account created. Please login and request verification email.")
                        isSignUp = false
                        render()
                        return@addOnCompleteListener
                    }
                    user.sendEmailVerification().addOnCompleteListener(this) { mailResult ->
                        auth.signOut()
                        isSignUp = false
                        render()
                        emailInput.setText(email)
                        if (mailResult.isSuccessful) {
                            showMessage("Verification link sent to $email. Check Gmail Inbox and Spam/Promotions, open the email, tap Verify, then LOGIN.", true)
                        } else {
                            showMessage("Account created, but verification link was NOT sent. Error: " +
                                (mailResult.exception?.localizedMessage ?: "Please LOGIN and retry verification."))
                        }
                    }
                }
        } else {
            auth.signInWithEmailAndPassword(email, password)
                .addOnCompleteListener(this) { result ->
                    if (!result.isSuccessful) {
                        showMessage(result.exception?.localizedMessage ?: "Authentication failed.")
                        return@addOnCompleteListener
                    }
                    val user = auth.currentUser
                    if (user == null) {
                        showMessage("Login failed. Please try again.")
                        return@addOnCompleteListener
                    }
                    user.reload().addOnCompleteListener(this) {
                        val refreshedUser = auth.currentUser
                        if (refreshedUser?.isEmailVerified == true) {
                            openDashboard()
                        } else {
                            val pendingUser = refreshedUser ?: user
                            pendingUser.sendEmailVerification().addOnCompleteListener(this) { mailResult ->
                                auth.signOut()
                                if (mailResult.isSuccessful) {
                                    showMessage("An email has been sent to $email. Please click the link in your email to verify your account, then LOGIN.")
                                } else {
                                    showMessage("Email is not verified. Check your inbox or try again. " +
                                        (mailResult.exception?.localizedMessage ?: ""))
                                }
                            }
                        }
                    }
                }
        }
    }

    private fun resendVerificationLink() {
        val email = emailInput.text.toString().trim()
        val password = passwordInput.text.toString()
        if (email.isBlank() || password.isBlank()) {
            showMessage("Enter your registered email and password first.")
            return
        }
        showMessage("Checking account and sending verification link...")
        auth.signInWithEmailAndPassword(email, password).addOnCompleteListener(this) { login ->
            if (!login.isSuccessful) {
                showMessage(login.exception?.localizedMessage ?: "Could not verify account details.")
                return@addOnCompleteListener
            }
            val user = auth.currentUser
            if (user == null) {
                auth.signOut()
                showMessage("Account session unavailable. Please try again.")
                return@addOnCompleteListener
            }
            user.reload().addOnCompleteListener(this) {
                val refreshed = auth.currentUser ?: user
                if (refreshed.isEmailVerified) {
                    auth.signOut()
                    showMessage("Email is already verified. You can LOGIN now.", true)
                } else {
                    refreshed.sendEmailVerification().addOnCompleteListener(this) { sent ->
                        auth.signOut()
                        if (sent.isSuccessful) {
                            showMessage("Verification email requested for $email. Check Inbox, Spam and Promotions. If it does not arrive, check Firebase Authentication email template and authorized domain.", true)
                        } else {
                            showMessage("Firebase could not send verification email: " +
                                (sent.exception?.localizedMessage ?: "Unknown error"))
                        }
                    }
                }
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
        try {
            val callbacks = object : PhoneAuthProvider.OnVerificationStateChangedCallbacks() {
                override fun onVerificationCompleted(credential: PhoneAuthCredential) {
                    runOnUiThread {
                        if (!isFinishing && !isDestroyed) signInWithPhoneCredential(credential)
                    }
                }
                override fun onVerificationFailed(e: FirebaseException) {
                    runOnUiThread {
                        if (!isFinishing && !isDestroyed) {
                            showMessage(e.localizedMessage ?: "Phone verification failed.")
                        }
                    }
                }
                override fun onCodeSent(id: String, token: PhoneAuthProvider.ForceResendingToken) {
                    runOnUiThread {
                        if (!isFinishing && !isDestroyed) {
                            verificationId = id
                            showMessage("OTP sent. Enter the 6-digit code.", true)
                        }
                    }
                }
                override fun onCodeAutoRetrievalTimeOut(id: String) {
                    runOnUiThread {
                        if (!isFinishing && !isDestroyed) {
                            verificationId = id
                            showMessage("Auto retrieval timed out. Enter the SMS OTP manually.")
                        }
                    }
                }
            }

            // Force the Firebase reCAPTCHA verification path on Android.
            // This avoids relying on Play Integrity app verification on devices where
            // Play services/device attestation is unavailable or misconfigured.
            val options = PhoneAuthOptions.newBuilder(auth)
                .setPhoneNumber(phone)
                .setTimeout(60L, TimeUnit.SECONDS)
                .setActivity(this)
                .setCallbacks(callbacks)
                .setForceRecaptchaFlow(true)
                .build()
            PhoneAuthProvider.verifyPhoneNumber(options)
        } catch (e: Throwable) {
            showMessage("OTP start error: " +
                (e.localizedMessage ?: e.javaClass.simpleName))
        }
    }

    private fun verifyOtp() {
        val id = verificationId
        val code = otpInput.text.toString().trim()
        if (id.isNullOrBlank()) {
            showMessage("First tap SEND OTP.")
            return
        }
        if (code.length != 6 || !code.all { it.isDigit() }) {
            showMessage("Enter the 6-digit OTP.")
            return
        }
        try {
            signInWithPhoneCredential(PhoneAuthProvider.getCredential(id, code))
        } catch (e: Exception) {
            showMessage(e.localizedMessage ?: "Invalid OTP. Please try again.")
        }
    }

    private fun signInWithPhoneCredential(credential: PhoneAuthCredential) {
        if (isFinishing || isDestroyed) return
        showMessage("Verifying mobile number...")
        try {
            auth.signInWithCredential(credential).addOnCompleteListener(this) { result ->
                if (isFinishing || isDestroyed) return@addOnCompleteListener
                if (result.isSuccessful && auth.currentUser != null) {
                    showMessage("Mobile number verified. Opening dashboard...", true)
                    openDashboard()
                } else {
                    showMessage(result.exception?.localizedMessage ?: "OTP verification failed. Please try again.")
                }
            }
        } catch (e: Exception) {
            showMessage("Could not verify OTP: " + (e.localizedMessage ?: e.javaClass.simpleName))
        }
    }
}
