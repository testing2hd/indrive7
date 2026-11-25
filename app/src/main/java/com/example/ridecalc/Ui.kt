package com.example.ridecalc

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class Theme(val night: Boolean) {
    val bg: Int = Color.parseColor(if (night) "#0F1318" else "#F4F6F8")
    val card: Int = Color.parseColor(if (night) "#1A2028" else "#FFFFFF")
    val text: Int = Color.parseColor(if (night) "#ECEFF4" else "#14181F")
    val sub: Int = Color.parseColor(if (night) "#9AA5B1" else "#5B6572")
    val field: Int = Color.parseColor(if (night) "#252E39" else "#EBEFF3")
    val accent: Int = Color.parseColor(if (night) "#34C26A" else "#1B8A3E")
    val onAccent: Int = Color.WHITE
}

/** Colour bands: how close a fare's Rs/km is to the target. */
object Bands {
    fun solid(b: Band): Int = Color.parseColor(
        when (b) {
            Band.GREAT -> "#2E9E4F"
            Band.NEAR -> "#8BC34A"
            Band.FAIR -> "#F9A825"
            Band.POOR -> "#FB8C00"
            Band.BAD -> "#E53935"
        }
    )

    /** Light versions, dark text on top. Used in the notification. */
    fun pastel(b: Band): Int = Color.parseColor(
        when (b) {
            Band.GREAT -> "#A5D6A7"
            Band.NEAR -> "#DCEDC8"
            Band.FAIR -> "#FFE082"
            Band.POOR -> "#FFCC80"
            Band.BAD -> "#EF9A9A"
        }
    )

    fun emoji(b: Band): String = when (b) {
        Band.GREAT -> "✅"
        Band.NEAR -> "🟢"
        Band.FAIR -> "🟡"
        Band.POOR -> "🟠"
        Band.BAD -> "🔴"
    }

    fun label(b: Band): String = when (b) {
        Band.GREAT -> "On target"
        Band.NEAR -> "Near target"
        Band.FAIR -> "A bit low"
        Band.POOR -> "Low"
        Band.BAD -> "Very low"
    }

    /** Text colour that stays readable on the solid chip colour. */
    fun onSolid(b: Band): Int = when (b) {
        Band.NEAR, Band.FAIR -> Color.parseColor("#1B1B1B")
        else -> Color.WHITE
    }
}

object Ui {
    private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

    fun theme(c: Context): Theme {
        val mode = c.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        return Theme(mode == Configuration.UI_MODE_NIGHT_YES)
    }

    fun dp(c: Context, v: Int): Int = (v * c.resources.displayMetrics.density + 0.5f).toInt()

    fun rounded(c: Context, color: Int, radiusDp: Int): GradientDrawable {
        val d = GradientDrawable()
        d.setColor(color)
        d.cornerRadius = dp(c, radiusDp).toFloat()
        return d
    }

    fun lp(c: Context, topDp: Int = 0, bottomDp: Int = 0): LinearLayout.LayoutParams {
        val p = LinearLayout.LayoutParams(MATCH, WRAP)
        p.setMargins(0, dp(c, topDp), 0, dp(c, bottomDp))
        return p
    }

    fun timeText(ms: Long): String =
        SimpleDateFormat("d MMM, HH:mm", Locale.US).format(Date(ms))

    /** Empty string for "not set" so the hint shows. */
    fun numText(v: Double): String {
        if (v <= 0.0) return ""
        return String.format(Locale.US, "%.2f", v).trimEnd('0').trimEnd('.')
    }

    // ---- basic pieces -------------------------------------------------------------------------

    fun column(c: Context, th: Theme): LinearLayout {
        val col = LinearLayout(c)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(dp(c, 16), dp(c, 24), dp(c, 16), dp(c, 24))
        col.setBackgroundColor(th.bg)
        return col
    }

    fun text(
        c: Context, th: Theme, s: String, sizeSp: Float,
        bold: Boolean = false, color: Int = th.text
    ): TextView {
        val t = TextView(c)
        t.text = s
        t.textSize = sizeSp
        t.setTextColor(color)
        if (bold) t.typeface = Typeface.DEFAULT_BOLD
        return t
    }

    fun section(c: Context, th: Theme, s: String): TextView {
        val t = text(c, th, s.uppercase(Locale.US), 12f, bold = true, color = th.sub)
        t.setPadding(dp(c, 4), dp(c, 12), 0, dp(c, 6))
        return t
    }

    fun card(c: Context, th: Theme): LinearLayout {
        val box = LinearLayout(c)
        box.orientation = LinearLayout.VERTICAL
        box.background = rounded(c, th.card, 16)
        box.setPadding(dp(c, 16), dp(c, 14), dp(c, 16), dp(c, 16))
        box.layoutParams = lp(c, bottomDp = 12)
        return box
    }

    fun chip(c: Context, label: String, bg: Int, fg: Int): TextView {
        val t = TextView(c)
        t.text = label
        t.textSize = 12f
        t.typeface = Typeface.DEFAULT_BOLD
        t.setTextColor(fg)
        t.background = rounded(c, bg, 20)
        t.setPadding(dp(c, 10), dp(c, 4), dp(c, 10), dp(c, 4))
        val p = LinearLayout.LayoutParams(WRAP, WRAP)
        p.setMargins(0, dp(c, 6), 0, 0)
        t.layoutParams = p
        return t
    }

    fun button(c: Context, th: Theme, label: String, primary: Boolean, onClick: () -> Unit): TextView {
        val t = TextView(c)
        t.text = label
        t.textSize = 16f
        t.typeface = Typeface.DEFAULT_BOLD
        t.gravity = Gravity.CENTER
        t.setTextColor(if (primary) th.onAccent else th.accent)
        t.background = rounded(c, if (primary) th.accent else th.field, 14)
        t.setPadding(dp(c, 16), dp(c, 14), dp(c, 16), dp(c, 14))
        t.isClickable = true
        t.setOnClickListener { onClick() }
        t.layoutParams = lp(c, topDp = 12)
        return t
    }

    fun smallButton(c: Context, th: Theme, label: String, onClick: () -> Unit): TextView {
        val t = TextView(c)
        t.text = label
        t.textSize = 14f
        t.typeface = Typeface.DEFAULT_BOLD
        t.setTextColor(th.onAccent)
        t.background = rounded(c, th.accent, 10)
        t.setPadding(dp(c, 14), dp(c, 8), dp(c, 14), dp(c, 8))
        t.isClickable = true
        t.setOnClickListener { onClick() }
        return t
    }

    /** One line: tick or warning, label, and an action button when not OK. */
    fun statusRow(
        c: Context, th: Theme, label: String, ok: Boolean, actionLabel: String, onClick: () -> Unit
    ): LinearLayout {
        val row = LinearLayout(c)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        row.layoutParams = lp(c, topDp = 10)
        val mark = text(
            c, th, if (ok) "✓" else "!", 18f, bold = true,
            color = if (ok) th.accent else Color.parseColor("#E53935")
        )
        mark.setPadding(0, 0, dp(c, 10), 0)
        row.addView(mark)
        val lab = text(c, th, label, 15f)
        row.addView(lab, LinearLayout.LayoutParams(0, WRAP, 1f))
        if (!ok) row.addView(smallButton(c, th, actionLabel, onClick))
        return row
    }

    /** Fare line with the band colour behind it (used in history details). */
    fun fareRow(c: Context, row: FareRow): LinearLayout {
        val dark = Color.parseColor("#1B1B1B")
        val box = LinearLayout(c)
        box.orientation = LinearLayout.HORIZONTAL
        box.gravity = Gravity.CENTER_VERTICAL
        box.background = rounded(c, Bands.pastel(row.band), 8)
        box.setPadding(dp(c, 10), dp(c, 8), dp(c, 10), dp(c, 8))
        box.layoutParams = lp(c, topDp = 4)
        fun cell(s: String, weight: Float, bold: Boolean, gravity: Int): TextView {
            val t = TextView(c)
            t.text = s
            t.textSize = 14f
            t.setTextColor(dark)
            if (bold) t.typeface = Typeface.DEFAULT_BOLD
            t.gravity = gravity
            t.layoutParams = LinearLayout.LayoutParams(0, WRAP, weight)
            return t
        }
        box.addView(cell(row.label, 2f, false, Gravity.START))
        box.addView(cell("NPR ${row.fare}", 3f, false, Gravity.START))
        box.addView(cell(Fmt.rate(row.ratePerKm), 3.5f, true, Gravity.END))
        return box
    }

    // ---- inputs -------------------------------------------------------------------------------

    fun segmented(
        c: Context, th: Theme, options: List<String>, selected: Int, onSelect: (Int) -> Unit
    ): LinearLayout {
        val row = LinearLayout(c)
        row.orientation = LinearLayout.HORIZONTAL
        row.background = rounded(c, th.field, 12)
        row.setPadding(dp(c, 3), dp(c, 3), dp(c, 3), dp(c, 3))
        row.layoutParams = lp(c, topDp = 8)
        val tabs = ArrayList<TextView>()
        fun paint(sel: Int) {
            for ((i, t) in tabs.withIndex()) {
                val on = i == sel
                t.setTextColor(if (on) th.onAccent else th.text)
                t.background = if (on) rounded(c, th.accent, 10) else null
            }
        }
        for ((i, name) in options.withIndex()) {
            val t = TextView(c)
            t.text = name
            t.textSize = 15f
            t.typeface = Typeface.DEFAULT_BOLD
            t.gravity = Gravity.CENTER
            t.setPadding(dp(c, 8), dp(c, 10), dp(c, 8), dp(c, 10))
            t.layoutParams = LinearLayout.LayoutParams(0, WRAP, 1f)
            t.isClickable = true
            t.setOnClickListener {
                paint(i)
                onSelect(i)
            }
            tabs.add(t)
            row.addView(t)
        }
        paint(selected)
        return row
    }

    /** Number field. Empty counts as 0. Invalid text is ignored. */
    fun field(
        c: Context, th: Theme, label: String, initial: String, hint: String,
        onValue: (Double) -> Unit
    ): LinearLayout {
        val box = LinearLayout(c)
        box.orientation = LinearLayout.VERTICAL
        box.layoutParams = lp(c, topDp = 12)
        box.addView(text(c, th, label, 13f, color = th.sub))
        val et = EditText(c)
        et.setText(initial)
        et.hint = hint
        et.setTextColor(th.text)
        et.setHintTextColor(th.sub)
        et.textSize = 17f
        et.inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
        et.isSingleLine = true
        et.background = rounded(c, th.field, 12)
        et.setPadding(dp(c, 14), dp(c, 12), dp(c, 14), dp(c, 12))
        et.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                val t = (s?.toString() ?: "").trim().replace(',', '.')
                if (t.isEmpty()) {
                    onValue(0.0)
                } else {
                    val v = t.toDoubleOrNull()
                    if (v != null) onValue(v)
                }
            }
        })
        val p = LinearLayout.LayoutParams(MATCH, WRAP)
        p.setMargins(0, dp(c, 6), 0, 0)
        box.addView(et, p)
        return box
    }

    /** Pick one of several options. Updates its own tick marks; onSelect gets the index. */
    fun choiceList(
        c: Context, th: Theme, items: List<Pair<String, String>>, selected: Int,
        onSelect: (Int) -> Unit
    ): LinearLayout {
        val box = LinearLayout(c)
        box.orientation = LinearLayout.VERTICAL
        val marks = ArrayList<TextView>()
        fun paint(sel: Int) {
            for ((i, m) in marks.withIndex()) m.text = if (i == sel) "✓" else ""
        }
        for ((i, item) in items.withIndex()) {
            val row = LinearLayout(c)
            row.orientation = LinearLayout.HORIZONTAL
            row.gravity = Gravity.CENTER_VERTICAL
            row.setPadding(0, dp(c, 10), 0, dp(c, 10))
            val col = LinearLayout(c)
            col.orientation = LinearLayout.VERTICAL
            col.addView(text(c, th, item.first, 16f, bold = true))
            if (item.second.isNotBlank()) col.addView(text(c, th, item.second, 13f, color = th.sub))
            val mark = text(c, th, "", 20f, bold = true, color = th.accent)
            mark.gravity = Gravity.CENTER
            marks.add(mark)
            row.addView(col, LinearLayout.LayoutParams(0, WRAP, 1f))
            row.addView(mark, LinearLayout.LayoutParams(dp(c, 28), WRAP))
            row.isClickable = true
            row.setOnClickListener {
                paint(i)
                onSelect(i)
            }
            box.addView(row)
        }
        paint(selected)
        return box
    }

    fun switchRow(
        c: Context, th: Theme, label: String, checked: Boolean, onChange: (Boolean) -> Unit
    ): LinearLayout {
        val row = LinearLayout(c)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        row.setPadding(0, dp(c, 6), 0, dp(c, 6))
        row.addView(text(c, th, label, 15f), LinearLayout.LayoutParams(0, WRAP, 1f))
        val sw = Switch(c)
        sw.isChecked = checked
        sw.setOnCheckedChangeListener { _, v -> onChange(v) }
        row.addView(sw)
        return row
    }
}
