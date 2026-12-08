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
import com.google.firebase.auth.FirebaseAuth
import com.google.android.gms.tasks.Tasks
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.UserProfileChangeRequest
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

class AuthActivity : Activity() {
    private val auth by lazy { FirebaseAuth.getInstance() }
    // Premium midnight-navy and emerald palette
    private val bg = Color.rgb(5, 17, 31)
    private val card = Color.rgb(10, 38, 54)
    private val fieldBg = Color.rgb(6, 27, 42)
    private val blue = Color.rgb(40, 132, 255)
    private val green = Color.rgb(39, 224, 164)
    private val white = Color.rgb(245, 250, 255)
    private val muted = Color.rgb(164, 188, 207)
    private val border = Color.rgb(38, 170, 153)
    private val gold = Color.rgb(255, 197, 92)

    private lateinit var nameInput: EditText
    private lateinit var phoneInput: EditText
    private lateinit var emailInput: EditText
    private lateinit var passwordInput: EditText
    private lateinit var confirmPasswordInput: EditText
    private lateinit var message: TextView
    private var isSignUp = false

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun panel(color: Int, strokeColor: Int? = null, strokeWidth: Int = 1) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(16).toFloat()
        if (strokeColor != null) setStroke(dp(strokeWidth), strokeColor)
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
            setPadding(dp(16), dp(10), dp(16), dp(10))
            background = panel(fieldBg, border, 1)
            minHeight = dp(54)
            backgroundTintList = null
            if (android.os.Build.VERSION.SDK_INT >= 21) {
                elevation = dp(2).toFloat()
            }
        }
    private fun button(text: String, action: () -> Unit) =
        TextView(this).apply {
            this.text = text
            textSize = 15f
            setTextColor(white)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(Color.rgb(34, 112, 245), Color.rgb(22, 190, 168))
            ).apply {
                cornerRadius = dp(16).toFloat()
                setStroke(dp(1), Color.rgb(93, 205, 255))
            }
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
        add(content, label("SECURE ACCOUNT ACCESS  •  PREMIUM", 12f, gold, true))
        gap(content, 24)

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(22), dp(18), dp(22))
            background = panel(card, Color.rgb(31, 104, 116), 1)
            if (android.os.Build.VERSION.SDK_INT >= 21) elevation = dp(8).toFloat()
        }
        add(content, box)
        add(box, label(if (isSignUp) "CREATE YOUR ACCOUNT" else "WELCOME BACK", 21f, white, true))
        gap(box, 8)
        add(box, label(if (isSignUp) "Create a secure profile to continue" else "Sign in to access your market dashboard", 12f, muted))
        gap(box, 18)

        if (isSignUp) {
            add(box, label("FULL NAME", 12f, green, true))
            gap(box, 5)
            nameInput = field("Enter your full name", android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_CAP_WORDS)
            add(box, nameInput, 54)
            gap(box, 12)
            add(box, label("MOBILE NUMBER", 12f, green, true))
            gap(box, 5)
            phoneInput = field("Enter 10-digit mobile number", android.text.InputType.TYPE_CLASS_PHONE)
            add(box, phoneInput, 54)
            gap(box, 12)
        }

        add(box, label("EMAIL ADDRESS", 12f, green, true))
        gap(box, 5)
        emailInput = field("Enter your email", android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS)
        add(box, emailInput, 54)
        gap(box, 12)

        add(box, label("PASSWORD", 12f, green, true))
        gap(box, 5)
        passwordInput = field("Enter password (minimum 6 characters)", android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD).apply {
            transformationMethod = PasswordTransformationMethod.getInstance()
        }
        addPasswordRow(box, passwordInput)

        if (isSignUp) {
            gap(box, 12)
            add(box, label("CONFIRM PASSWORD", 12f, green, true))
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

        gap(content, 18)
        message = label("Your account is protected by Firebase Authentication.", 12f, muted)
        add(content, message)
        gap(content, 20)
        add(content, label("Email verification uses a link sent to your inbox.", 11f, muted))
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
        val fullName = if (isSignUp) nameInput.text.toString().trim() else ""
        val phone = if (isSignUp) phoneInput.text.toString().trim() else ""
        if (isSignUp && fullName.length < 2) {
            showMessage("Please enter your full name.")
            nameInput.requestFocus()
            return
        }
        if (isSignUp && !phone.matches(Regex("^[6-9][0-9]{9}$"))) {
            showMessage("Enter a valid 10-digit Indian mobile number.")
            phoneInput.requestFocus()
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
                    val profile = UserProfileChangeRequest.Builder().setDisplayName(fullName).build()
                    user.updateProfile(profile).addOnCompleteListener(this) { profileResult ->
                        if (!profileResult.isSuccessful) {
                            showMessage("Account created, but name could not be saved. Please contact support.")
                            return@addOnCompleteListener
                        }
                        Thread {
                            var profileSaved = false
                            try {
                                val token = Tasks.await(user.getIdToken(true)).token
                                if (!token.isNullOrBlank()) {
                                    val connection = URL("https://nifty-ai-pro-axk8.onrender.com/user/profile").openConnection() as HttpURLConnection
                                    connection.requestMethod = "POST"
                                    connection.connectTimeout = 15000
                                    connection.readTimeout = 15000
                                    connection.doOutput = true
                                    connection.setRequestProperty("Content-Type", "application/json")
                                    connection.setRequestProperty("Authorization", "Bearer $token")
                                    val body = JSONObject().put("full_name", fullName).put("phone_number", phone)
                                    connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                                    profileSaved = connection.responseCode in 200..299
                                    connection.disconnect()
                                }
                            } catch (_: Exception) { }
                            runOnUiThread {
                                if (!profileSaved) {
                                    showMessage("Account created, but profile details could not be saved. Please retry later.")
                                    return@runOnUiThread
                                }
                                user.sendEmailVerification().addOnCompleteListener(this) { mailResult ->
                                    auth.signOut()
                                    isSignUp = false
                                    render()
                                    if (mailResult.isSuccessful) {
                                        showMessage("Account created. Verification link sent to $email. Check Inbox and Spam.", true)
                                    } else {
                                        showMessage("Account created, but verification email failed: " +
                                            (mailResult.exception?.localizedMessage ?: "Please retry verification."))
                                    }
                                }
                            }
                        }.start()
                    }
                }
        } else {
            auth.signInWithEmailAndPassword(email, password)
                .addOnCompleteListener(this) { result ->
                    if (!result.isSuccessful) {
                        val authException = result.exception as? com.google.firebase.auth.FirebaseAuthException
                        val errorCode = authException?.errorCode
                        val errorMessage = when (errorCode) {
                            "ERROR_WRONG_PASSWORD", "ERROR_INVALID_CREDENTIAL" -> "Wrong password."
                            "ERROR_USER_NOT_FOUND" -> "Account not found."
                            "ERROR_INVALID_EMAIL" -> "Invalid email address."
                            "ERROR_USER_DISABLED" -> "This account has been disabled."
                            else -> result.exception?.localizedMessage ?: "Authentication failed."
                        }
                        showMessage(errorMessage)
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
                val authException = login.exception as? com.google.firebase.auth.FirebaseAuthException
                val errorCode = authException?.errorCode
                val errorMessage = when (errorCode) {
                    "ERROR_WRONG_PASSWORD", "ERROR_INVALID_CREDENTIAL" -> "Wrong password."
                    "ERROR_USER_NOT_FOUND" -> "Account not found."
                    "ERROR_INVALID_EMAIL" -> "Invalid email address."
                    "ERROR_USER_DISABLED" -> "This account has been disabled."
                    else -> login.exception?.localizedMessage ?: "Could not verify account details."
                }
                showMessage(errorMessage)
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

}
