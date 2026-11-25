package com.example.ridecalc

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

class MainActivity : Activity() {

    private lateinit var pal: Theme
    private lateinit var content: FrameLayout
    private val tabViews = ArrayList<TextView>()
    private val tabIcons = ArrayList<ImageView>()
    private val tabPills = ArrayList<LinearLayout>()
    private var current = 0
    private lateinit var bar: LinearLayout
    private var loginMessage: String? = null
    private var verifying = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pal = Ui.theme(this)

        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(pal.bg)

        content = FrameLayout(this)
        root.addView(
            content,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        )

        bar = LinearLayout(this)
        bar.orientation = LinearLayout.HORIZONTAL
        bar.setBackgroundColor(pal.card)
        val labels = listOf("Home", "History", "Settings")
        val icons = listOf(R.drawable.ic_tab_home, R.drawable.ic_tab_history, R.drawable.ic_tab_settings)
        for ((i, name) in labels.withIndex()) {
            val item = LinearLayout(this)
            item.orientation = LinearLayout.VERTICAL
            item.gravity = Gravity.CENTER_HORIZONTAL
            item.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 8))
            item.isClickable = true
            item.setOnClickListener { showTab(i) }

            // Icon sits in a pill that lights up for the active tab.
            val pill = LinearLayout(this)
            pill.gravity = Gravity.CENTER
            pill.setPadding(Ui.dp(this, 20), Ui.dp(this, 4), Ui.dp(this, 20), Ui.dp(this, 4))
            val img = ImageView(this)
            img.setImageResource(icons[i])
            pill.addView(img, LinearLayout.LayoutParams(Ui.dp(this, 24), Ui.dp(this, 24)))
            item.addView(
                pill,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
                )
            )

            val t = TextView(this)
            t.text = name
            t.textSize = 12f
            t.typeface = Typeface.DEFAULT_BOLD
            t.gravity = Gravity.CENTER
            t.setPadding(0, Ui.dp(this, 2), 0, 0)
            item.addView(
                t,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
                )
            )
            tabViews.add(t)
            tabIcons.add(img)
            tabPills.add(pill)
            bar.addView(
                item,
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            )
        }
        // thin divider above the bar
        val divider = View(this)
        divider.setBackgroundColor(if (pal.night) Color.parseColor("#2A333E") else Color.parseColor("#E3E8EE"))
        root.addView(divider, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1))
        root.addView(
            bar,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )
        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        showTab(current)
        maybeVerify()
        if (Auth.isActive(this)) Stats.syncIfDue(this)
    }

    private fun showGate(v: View) {
        bar.visibility = View.GONE
        content.removeAllViews()
        content.addView(
            v,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
    }

    fun showTab(i: Int) {
        current = i
        if (!Auth.hasSession(this)) {
            showGate(LoginScreen.signIn(this, pal, loginMessage))
            return
        }
        if (!Auth.isActive(this)) {
            showGate(LoginScreen.verifyNeeded(this, pal, verifying))
            return
        }
        bar.visibility = View.VISIBLE
        content.removeAllViews()
        val v: View = when (i) {
            0 -> HomeTab.build(this, pal)
            1 -> HistoryTab.build(this, pal)
            else -> SettingsTab.build(this, pal)
        }
        content.addView(
            v,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        val soft = (pal.accent and 0x00FFFFFF) or 0x33000000
        for ((idx, t) in tabViews.withIndex()) {
            val on = idx == i
            val col = if (on) pal.accent else pal.sub
            t.setTextColor(col)
            tabIcons[idx].imageTintList = ColorStateList.valueOf(col)
            tabPills[idx].background = if (on) Ui.rounded(this, soft, 16) else null
        }
    }

    // ---- account ------------------------------------------------------------------------------

    fun onSignedIn() {
        loginMessage = null
        current = 0
        showTab(0)
    }

    fun signOut() {
        Auth.logout(this)
        WatcherService.stop(this)
        loginMessage = null
        showTab(current)
    }

    fun retryVerify() {
        maybeVerify(force = true)
    }

    /** Online re-check when the app is opened. Offline or errors never log anyone out. */
    private fun maybeVerify(force: Boolean = false) {
        if (!Auth.hasSession(this) || verifying) return
        if (!force && Auth.isActive(this) && !Auth.dueForCheck()) return
        verifying = true
        val wasGated = !Auth.isActive(this)
        if (wasGated) showTab(current)
        Auth.verify(this) { outcome ->
            verifying = false
            if (isDestroyed || isFinishing) return@verify
            if (outcome == Auth.Outcome.REJECTED) {
                WatcherService.stop(this)
                loginMessage = "Your access was removed. Contact the app owner."
            }
            if (wasGated || outcome == Auth.Outcome.REJECTED) showTab(current)
        }
    }

    fun refresh() {
        showTab(current)
    }

    /** Redraw shortly after something changes asynchronously (service start/stop). */
    fun refreshSoon() {
        content.postDelayed({ refresh() }, 700)
    }

    // ---- permissions --------------------------------------------------------------------------

    private fun neededPermissions(): Array<String> =
        if (Build.VERSION.SDK_INT >= 33) {
            arrayOf(Manifest.permission.POST_NOTIFICATIONS, Manifest.permission.READ_MEDIA_IMAGES)
        } else {
            arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        }

    fun hasBasicPermissions(): Boolean =
        neededPermissions().all { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    fun requestBasicPermissions() {
        requestPermissions(neededPermissions(), 100)
    }

    fun openAllFilesSettings() {
        startActivity(
            Intent(
                Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                Uri.parse("package:$packageName")
            )
        )
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        refresh()
    }
}
