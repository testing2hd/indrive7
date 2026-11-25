package com.example.ridecalc

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.os.Environment
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

private const val TAB_MATCH = ViewGroup.LayoutParams.MATCH_PARENT
private const val TAB_WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

private fun scroll(c: Context, th: Theme, col: LinearLayout): ScrollView {
    val s = ScrollView(c)
    s.setBackgroundColor(th.bg)
    s.addView(col, ViewGroup.LayoutParams(TAB_MATCH, TAB_WRAP))
    return s
}

private fun pageTitle(c: Context, th: Theme, title: String, subtitle: String?): LinearLayout {
    val box = LinearLayout(c)
    box.orientation = LinearLayout.VERTICAL
    box.setPadding(0, 0, 0, Ui.dp(c, 12))
    box.addView(Ui.text(c, th, title, 28f, bold = true))
    if (subtitle != null) box.addView(Ui.text(c, th, subtitle, 14f, color = th.sub))
    return box
}

private fun padTop(v: TextView, c: Context, dp: Int): TextView {
    v.setPadding(0, Ui.dp(c, dp), 0, 0)
    return v
}

/** ----------------------------------------------------------------------------------------- */

object HomeTab {
    fun build(act: MainActivity, th: Theme): View {
        val c: Context = act
        val col = Ui.column(c, th)
        col.addView(pageTitle(c, th, "Ride Calc", "Fare per km from a screenshot"))

        // Status + start/stop
        val running = WatcherService.running
        val status = Ui.card(c, th)
        status.addView(
            Ui.text(c, th, if (running) "Watching for screenshots" else "Not watching", 20f, bold = true)
        )
        status.addView(
            padTop(
                Ui.text(
                    c, th,
                    if (running) {
                        "Take a screenshot of a ride request. A banner shows Rs per km."
                    } else {
                        "Tap Start, then take a screenshot of a ride request."
                    },
                    14f, color = th.sub
                ),
                c, 4
            )
        )
        status.addView(
            Ui.button(c, th, if (running) "Stop watching" else "Start watching", !running) {
                if (running) WatcherService.stop(c) else WatcherService.start(c)
                act.refreshSoon()
            }
        )
        col.addView(status)

        // Setup checklist
        val setup = Ui.card(c, th)
        setup.addView(Ui.text(c, th, "Setup", 16f, bold = true))
        setup.addView(
            Ui.statusRow(c, th, "Notifications and photos", act.hasBasicPermissions(), "Allow") {
                act.requestBasicPermissions()
            }
        )
        setup.addView(
            Ui.statusRow(
                c, th, "All files access (optional, only to delete screenshots)",
                Environment.isExternalStorageManager(), "Open"
            ) { act.openAllFilesSettings() }
        )
        col.addView(setup)

        // Last result, or how to use it
        val lastOk = History.load(c).firstOrNull { it.kind == "ok" }
        val comp = lastOk?.comp
        if (lastOk != null && comp != null && comp.rows.isNotEmpty()) {
            val head = comp.rows[0]
            val card = Ui.card(c, th)
            card.addView(Ui.text(c, th, "Last ride request", 13f, color = th.sub))
            card.addView(Ui.text(c, th, Fmt.rate(head.ratePerKm), 32f, bold = true))
            card.addView(Ui.chip(c, Bands.label(head.band), Bands.solid(head.band), Bands.onSolid(head.band)))
            val mins = comp.totalMin
            val line = "NPR ${head.fare} · ${Fmt.f1(comp.totalKm)} km" +
                (if (mins != null) " · ${Fmt.minutes(mins)}" else "")
            card.addView(padTop(Ui.text(c, th, line, 14f, color = th.sub), c, 8))
            card.addView(padTop(Ui.text(c, th, Ui.timeText(lastOk.time), 12f, color = th.sub), c, 2))
            col.addView(card)
        } else {
            val how = Ui.card(c, th)
            how.addView(Ui.text(c, th, "How it works", 16f, bold = true))
            how.addView(
                padTop(
                    Ui.text(
                        c, th,
                        "1. Tap Start watching.\n" +
                            "2. Open a ride request in inDrive.\n" +
                            "3. Take a normal screenshot.\n" +
                            "4. A banner shows Rs per km within a couple of seconds. " +
                            "Pull it down for all the fares.",
                        14f, color = th.sub
                    ),
                    c, 6
                )
            )
            col.addView(how)
        }

        val privacy = Ui.text(
            c, th,
            "Ride data stays on this phone. Internet is used only to sign in and check your account.",
            12f, color = th.sub
        )
        privacy.setPadding(Ui.dp(c, 4), Ui.dp(c, 4), 0, 0)
        col.addView(privacy)
        return scroll(c, th, col)
    }
}

/** ----------------------------------------------------------------------------------------- */

object HistoryTab {
    fun build(act: MainActivity, th: Theme): View {
        val c: Context = act
        val col = Ui.column(c, th)
        col.addView(pageTitle(c, th, "History", "Every screenshot the app has read"))

        val entries = History.load(c)
        if (entries.isEmpty()) {
            val card = Ui.card(c, th)
            card.addView(Ui.text(c, th, "Nothing yet", 18f, bold = true))
            card.addView(
                padTop(
                    Ui.text(
                        c, th,
                        "Each screenshot you take appears here with its Rs per km, so you can check it against the request.",
                        14f, color = th.sub
                    ),
                    c, 4
                )
            )
            col.addView(card)
        } else {
            for (e in entries) col.addView(entryCard(act, th, e))
            col.addView(
                Ui.button(c, th, "Clear history", false) {
                    History.clear(c)
                    act.refresh()
                }
            )
        }
        return scroll(c, th, col)
    }

    private fun entryCard(act: MainActivity, th: Theme, e: Entry): View {
        val c: Context = act
        val card = Ui.card(c, th)
        val comp = e.comp
        val head = if (comp != null && comp.rows.isNotEmpty()) comp.rows[0] else null

        val top = LinearLayout(c)
        top.orientation = LinearLayout.HORIZONTAL
        top.gravity = Gravity.CENTER_VERTICAL

        val stripColor = when {
            head != null -> Bands.solid(head.band)
            e.kind == "unreadable" -> Color.parseColor("#E53935")
            else -> th.sub
        }
        val strip = View(c)
        strip.background = Ui.rounded(c, stripColor, 3)
        val sp = LinearLayout.LayoutParams(Ui.dp(c, 6), Ui.dp(c, 44))
        sp.setMargins(0, 0, Ui.dp(c, 12), 0)
        top.addView(strip, sp)

        val texts = LinearLayout(c)
        texts.orientation = LinearLayout.VERTICAL
        if (head != null && comp != null) {
            texts.addView(Ui.text(c, th, Fmt.rate(head.ratePerKm), 22f, bold = true))
            val mins = comp.totalMin
            val sub = "NPR ${head.fare} · ${Fmt.f1(comp.totalKm)} km" +
                (if (mins != null) " · ${Fmt.minutes(mins)}" else "")
            texts.addView(Ui.text(c, th, sub, 13f, color = th.sub))
        } else if (e.kind == "unreadable") {
            texts.addView(Ui.text(c, th, "Couldn't read", 18f, bold = true))
            val fare = e.fare
            val sub = e.message + (if (fare != null) " · NPR $fare" else "")
            texts.addView(Ui.text(c, th, sub, 13f, color = th.sub))
        } else {
            texts.addView(Ui.text(c, th, "Not a ride request", 18f, bold = true))
            texts.addView(Ui.text(c, th, "Ignored, nothing kept", 13f, color = th.sub))
        }
        top.addView(texts, LinearLayout.LayoutParams(0, TAB_WRAP, 1f))
        top.addView(Ui.text(c, th, Ui.timeText(e.time), 12f, color = th.sub))
        card.addView(top)

        val details = detailsView(c, th, e)
        details.visibility = View.GONE
        card.addView(details)
        card.isClickable = true
        card.setOnClickListener {
            details.visibility = if (details.visibility == View.GONE) View.VISIBLE else View.GONE
        }
        return card
    }

    private fun detailsView(c: Context, th: Theme, e: Entry): LinearLayout {
        val box = LinearLayout(c)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(0, Ui.dp(c, 12), 0, 0)

        val comp = e.comp
        if (comp != null) {
            box.addView(Ui.text(c, th, Fmt.header(comp), 13f, color = th.sub))
            for (r in comp.rows) box.addView(Ui.fareRow(c, r))
            box.addView(padTop(Ui.text(c, th, Fmt.fuelLines(comp), 13f), c, 10))
            val h = Fmt.hourLine(comp)
            if (h != null) box.addView(Ui.text(c, th, h, 13f))
            box.addView(padTop(Ui.text(c, th, Fmt.targetLine(comp), 14f, bold = true), c, 8))
        }

        val dest = e.dest
        if (dest != null) {
            box.addView(padTop(Ui.text(c, th, "Drop-off: $dest", 12f, color = th.sub), c, 10))
        }
        val verdict = e.verdict
        if (verdict != null) {
            val parts = verdict.split("\n", limit = 2)
            box.addView(padTop(Ui.text(c, th, parts[0], 14f, bold = true), c, 10))
            if (parts.size > 1) box.addView(Ui.text(c, th, parts[1], 12f, color = th.sub))
        }

        val note = e.deleteNote
        if (note != null) {
            box.addView(padTop(Ui.text(c, th, note, 12f, color = th.sub), c, 10))
        }

        val raw = e.raw
        if (raw != null) {
            box.addView(
                padTop(Ui.text(c, th, "Text read from the screenshot", 12f, bold = true, color = th.sub), c, 12)
            )
            val rt = TextView(c)
            rt.text = raw
            rt.typeface = Typeface.MONOSPACE
            rt.textSize = 10f
            rt.setTextColor(th.sub)
            rt.setTextIsSelectable(true)
            box.addView(rt)
            box.addView(Ui.button(c, th, "Copy text", false) { copyText(c, raw) })
        }
        return box
    }

    private fun copyText(c: Context, text: String) {
        val cm = c.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("Ride Calc", text))
        Toast.makeText(c, "Copied", Toast.LENGTH_SHORT).show()
    }
}

/** ----------------------------------------------------------------------------------------- */

object SettingsTab {
    fun build(act: MainActivity, th: Theme): View {
        val c: Context = act
        val col = Ui.column(c, th)
        col.addView(pageTitle(c, th, "Settings", "Changes save as you type"))

        val vehicle = Prefs.vehicle(c)

        // Live line under the target card; updated whenever a number changes.
        val summary = Ui.text(c, th, "", 13f, color = th.sub)
        fun updateSummary() {
            val s = Prefs.settings(c)
            val fuel = Calc.fuelCostPerKm(s)
            summary.text = if (s.autoTarget) {
                if (fuel != null) {
                    "Fuel Rs ${Fmt.f1(fuel)} /km + margin Rs ${Fmt.f1(s.margin)} " +
                        "→ target Rs ${Fmt.f1(fuel + s.margin)} /km"
                } else {
                    "Auto target needs petrol price and mileage"
                }
            } else {
                "Target Rs ${Fmt.f1(s.manualTarget)} /km" +
                    (if (fuel != null) " (fuel costs Rs ${Fmt.f1(fuel)} /km)" else "")
            }
        }

        // ---- Vehicle
        col.addView(Ui.section(c, th, "Vehicle"))
        val vCard = Ui.card(c, th)
        vCard.addView(
            Ui.segmented(c, th, listOf("Bike", "Car"), vehicle) { idx ->
                Prefs.setVehicle(c, idx)
                act.refresh()
            }
        )
        vCard.addView(
            Ui.field(
                c, th, "Mileage (km per litre)", Ui.numText(Prefs.kmPerLitre(c, vehicle)), "your vehicle's km/l"
            ) { v ->
                Prefs.setKmPerLitre(c, vehicle, v)
                updateSummary()
            }
        )
        vCard.addView(
            Ui.field(
                c, th, "Wear and maintenance (Rs per km, optional)",
                Ui.numText(Prefs.wear(c, vehicle)), "0"
            ) { v ->
                Prefs.setWear(c, vehicle, v)
                updateSummary()
            }
        )
        col.addView(vCard)

        // ---- Petrol
        col.addView(Ui.section(c, th, "Petrol price"))
        val pCard = Ui.card(c, th)
        pCard.addView(
            Ui.field(c, th, "Rs per litre", Ui.numText(Prefs.petrolPrice(c)), "today's price") { v ->
                Prefs.setPetrolPrice(c, v)
                updateSummary()
            }
        )
        val upd = Prefs.petrolUpdatedAt(c)
        pCard.addView(
            padTop(
                Ui.text(
                    c, th,
                    if (upd > 0L) {
                        "Last changed ${Ui.timeText(upd)}"
                    } else {
                        "Not set yet. Fuel and net profit stay hidden until you set it."
                    },
                    12f, color = th.sub
                ),
                c, 8
            )
        )
        col.addView(pCard)

        // ---- Target
        col.addView(Ui.section(c, th, "Target"))
        val tCard = Ui.card(c, th)
        val manualBox = LinearLayout(c)
        manualBox.orientation = LinearLayout.VERTICAL
        manualBox.addView(
            Ui.field(c, th, "Target Rs per km", Ui.numText(Prefs.manualTarget(c)), "25") { v ->
                Prefs.setManualTarget(c, v)
                updateSummary()
            }
        )
        val autoBox = LinearLayout(c)
        autoBox.orientation = LinearLayout.VERTICAL
        autoBox.addView(
            Ui.field(
                c, th, "Margin on top of fuel cost (Rs per km)", Ui.numText(Prefs.margin(c)), "0"
            ) { v ->
                Prefs.setMargin(c, v)
                updateSummary()
            }
        )
        fun showMode(auto: Boolean) {
            manualBox.visibility = if (auto) View.GONE else View.VISIBLE
            autoBox.visibility = if (auto) View.VISIBLE else View.GONE
        }
        tCard.addView(
            Ui.segmented(
                c, th, listOf("Manual", "Auto: fuel + margin"), if (Prefs.autoTarget(c)) 1 else 0
            ) { idx ->
                Prefs.setAutoTarget(c, idx == 1)
                showMode(idx == 1)
                updateSummary()
            }
        )
        tCard.addView(manualBox)
        tCard.addView(autoBox)
        showMode(Prefs.autoTarget(c))
        tCard.addView(padTop(summary, c, 12))
        updateSummary()
        col.addView(tCard)

        // ---- Commission
        col.addView(Ui.section(c, th, "inDrive commission"))
        val cCard = Ui.card(c, th)
        cCard.addView(
            Ui.field(c, th, "Commission (%)", Ui.numText(Prefs.commissionPct(c)), "0") { v ->
                Prefs.setCommissionPct(c, v)
            }
        )
        cCard.addView(
            padTop(
                Ui.text(
                    c, th,
                    "Rs per km is calculated on the fare you keep after this percentage.",
                    12f, color = th.sub
                ),
                c, 8
            )
        )
        col.addView(cCard)

        // ---- Notification detail
        col.addView(Ui.section(c, th, "Notification detail"))
        val nCard = Ui.card(c, th)
        val customBox = LinearLayout(c)
        customBox.orientation = LinearLayout.VERTICAL
        val toggles = listOf(
            Prefs.T_OFFERS to "Offer fares",
            Prefs.T_DISTANCES to "Distances and minutes",
            Prefs.T_FUEL to "Fuel and net profit",
            Prefs.T_HOUR to "Rs per hour",
            Prefs.T_TARGET to "Target and fare needed",
            Prefs.T_NOTE to "Petrol price used (small text)"
        )
        for ((key, label) in toggles) {
            customBox.addView(
                Ui.switchRow(c, th, label, Prefs.toggle(c, key)) { on -> Prefs.setToggle(c, key, on) }
            )
        }
        val preset = Prefs.preset(c)
        customBox.visibility = if (preset == Prefs.PRESET_CUSTOM) View.VISIBLE else View.GONE
        nCard.addView(
            Ui.choiceList(
                c, th,
                listOf(
                    Pair("Simple", "Accept and offer fares with Rs per km, then the target"),
                    Pair("Detailed", "Adds distances, minutes, fuel, net profit and Rs per hour"),
                    Pair("Custom", "Choose each line yourself")
                ),
                preset
            ) { idx ->
                Prefs.setPreset(c, idx)
                customBox.visibility = if (idx == Prefs.PRESET_CUSTOM) View.VISIBLE else View.GONE
            }
        )
        nCard.addView(customBox)
        nCard.addView(
            padTop(
                Ui.text(
                    c, th,
                    "The banner always shows only the Rs per km of the fare you would accept. Pull the notification down for the rest.",
                    12f, color = th.sub
                ),
                c, 8
            )
        )
        col.addView(nCard)

        // ---- Ride suggestion
        col.addView(Ui.section(c, th, "Ride suggestion"))
        val gCard = Ui.card(c, th)
        gCard.addView(
            Ui.switchRow(c, th, "Show take / skip advice", Prefs.suggest(c)) { on -> Prefs.setSuggest(c, on) }
        )
        gCard.addView(
            Ui.switchRow(c, th, "Share place counts with other drivers", Prefs.shareStats(c)) { on ->
                Prefs.setShareStats(c, on)
            }
        )
        gCard.addView(
            padTop(
                Ui.text(
                    c, th,
                    "Advice uses the drop-off area, the time of day and the empty drive back. " +
                        "Only place names and counters are shared, never addresses, shops, fares or names. " +
                        "Data is saved on this phone and syncs every few hours when you open the app online.",
                    12f, color = th.sub
                ),
                c, 8
            )
        )
        gCard.addView(padTop(Ui.text(c, th, Stats.statusLine(c), 12f, color = th.sub), c, 6))
        gCard.addView(
            Ui.button(c, th, "Sync now", false) {
                Stats.syncNow(c) { msg ->
                    Toast.makeText(c, msg, Toast.LENGTH_LONG).show()
                    act.refresh()
                }
            }
        )
        col.addView(gCard)

        // ---- Notification style
        col.addView(Ui.section(c, th, "Notification style"))
        val sCard = Ui.card(c, th)
        sCard.addView(
            Ui.choiceList(
                c, th,
                listOf(
                    Pair("Single notification", "One notification: shows the result, then goes back to Watching"),
                    Pair("Separate banner", "Use this if no banner pops up. The result is its own alert")
                ),
                Prefs.bannerMode(c)
            ) { idx -> Prefs.setBannerMode(c, idx) }
        )
        sCard.addView(
            padTop(
                Ui.text(
                    c, th,
                    "Some phones also need pop-up (floating) notifications allowed for Ride Calc in the phone's notification settings.",
                    12f, color = th.sub
                ),
                c, 8
            )
        )
        col.addView(sCard)

        // ---- Deletion
        col.addView(Ui.section(c, th, "Screenshot deletion"))
        val dCard = Ui.card(c, th)
        val modes = listOf(Prefs.DELETE_DRY_RUN, Prefs.DELETE_ON, Prefs.DELETE_OFF)
        dCard.addView(
            Ui.choiceList(
                c, th,
                listOf(
                    Pair("Dry run", "History says which file it would delete. Nothing is deleted"),
                    Pair("On", "Deletes the screenshot after a successful read"),
                    Pair("Off", "Never deletes")
                ),
                modes.indexOf(Prefs.deleteMode(c)).coerceAtLeast(0)
            ) { idx ->
                Prefs.saveDeleteMode(c, modes[idx])
                if (modes[idx] == Prefs.DELETE_ON) {
                    Toast.makeText(
                        c, "Deleting is on. It only deletes a screenshot it just read.",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        )
        dCard.addView(
            padTop(
                Ui.text(
                    c, th,
                    "Keep Dry run until History has named the right file about ten times.",
                    12f, color = th.sub
                ),
                c, 8
            )
        )
        col.addView(dCard)

        // ---- Account
        col.addView(Ui.section(c, th, "Account"))
        val aCard = Ui.card(c, th)
        aCard.addView(Ui.text(c, th, Auth.email(c), 15f, bold = true))
        val lv = Auth.lastVerified(c)
        aCard.addView(
            padTop(
                Ui.text(
                    c, th,
                    if (lv > 0L) "Last checked online ${Ui.timeText(lv)}" else "Not checked yet",
                    12f, color = th.sub
                ),
                c, 4
            )
        )
        aCard.addView(Ui.button(c, th, "Sign out", false) { act.signOut() })
        col.addView(aCard)

        return scroll(c, th, col)
    }
}
