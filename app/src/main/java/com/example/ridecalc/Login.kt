package com.example.ridecalc

import android.content.Context
import android.graphics.Color
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ScrollView
import android.widget.TextView

/** The sign-in page, and the "connect to continue" page shown when a re-check is overdue. */
object LoginScreen {
    private fun input(c: Context, th: Theme, hint: String, type: Int): EditText {
        val et = EditText(c)
        et.hint = hint
        et.setTextColor(th.text)
        et.setHintTextColor(th.sub)
        et.textSize = 17f
        et.inputType = type
        et.isSingleLine = true
        et.background = Ui.rounded(c, th.field, 12)
        et.setPadding(Ui.dp(c, 14), Ui.dp(c, 12), Ui.dp(c, 14), Ui.dp(c, 12))
        et.layoutParams = Ui.lp(c, topDp = 12)
        return et
    }

    private fun wrap(c: Context, th: Theme, col: View): View {
        val s = ScrollView(c)
        s.setBackgroundColor(th.bg)
        s.addView(col, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        return s
    }

    fun signIn(act: MainActivity, th: Theme, message: String?): View {
        val c: Context = act
        val col = Ui.column(c, th)
        col.setPadding(Ui.dp(c, 20), Ui.dp(c, 72), Ui.dp(c, 20), Ui.dp(c, 24))
        col.addView(Ui.text(c, th, "Ride Calc", 32f, bold = true))
        col.addView(Ui.text(c, th, "Sign in to continue", 15f, color = th.sub))

        val card = Ui.card(c, th)
        val email = input(
            c, th, "Email",
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
        )
        val pass = input(
            c, th, "Password",
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        )
        val saved = Auth.email(c)
        if (saved.isNotEmpty()) email.setText(saved)
        card.addView(email)
        card.addView(pass)

        val status: TextView = Ui.text(c, th, message ?: "", 13f, color = Color.parseColor("#E53935"))
        status.setPadding(0, Ui.dp(c, 10), 0, 0)
        status.visibility = if (message.isNullOrEmpty()) View.GONE else View.VISIBLE
        card.addView(status)

        var busy = false
        val btn = Ui.button(c, th, "Sign in", true) {}
        btn.setOnClickListener {
            if (busy) return@setOnClickListener
            val e = email.text.toString().trim()
            val p = pass.text.toString()
            if (e.isEmpty() || p.isEmpty()) {
                status.text = "Enter your email and password."
                status.visibility = View.VISIBLE
                return@setOnClickListener
            }
            busy = true
            btn.text = "Signing in..."
            status.visibility = View.GONE
            Auth.signIn(c, e, p) { r ->
                busy = false
                if (r.ok) {
                    act.onSignedIn()
                } else {
                    btn.text = "Sign in"
                    status.text = r.message ?: "Sign-in failed"
                    status.visibility = View.VISIBLE
                }
            }
        }
        card.addView(btn)
        col.addView(card)

        col.addView(
            Ui.text(
                c, th,
                "Accounts are created by the app owner. Internet is needed only to sign in and to " +
                    "re-check your account when you open the app online. Ride data never leaves the phone.",
                12f, color = th.sub
            ).also { it.setPadding(Ui.dp(c, 4), Ui.dp(c, 16), 0, 0) }
        )
        return wrap(c, th, col)
    }

    /** Shown when the last online check is too old and the phone is offline (or checking). */
    fun verifyNeeded(act: MainActivity, th: Theme, checking: Boolean): View {
        val c: Context = act
        val col = Ui.column(c, th)
        col.setPadding(Ui.dp(c, 20), Ui.dp(c, 72), Ui.dp(c, 20), Ui.dp(c, 24))
        col.addView(Ui.text(c, th, "Ride Calc", 32f, bold = true))
        val card = Ui.card(c, th)
        if (checking) {
            card.addView(Ui.text(c, th, "Checking your account...", 18f, bold = true))
        } else {
            card.addView(Ui.text(c, th, "Connect to the internet", 18f, bold = true))
            card.addView(
                Ui.text(
                    c, th,
                    "Your account needs an online check at least every ${Auth.OFFLINE_GRACE_DAYS} days. " +
                        "Turn on mobile data or Wi-Fi, then try again.",
                    14f, color = th.sub
                ).also { it.setPadding(0, Ui.dp(c, 6), 0, 0) }
            )
            card.addView(Ui.button(c, th, "Try again", true) { act.retryVerify() })
            card.addView(Ui.button(c, th, "Sign out", false) { act.signOut() })
        }
        col.addView(card)
        return wrap(c, th, col)
    }
}
