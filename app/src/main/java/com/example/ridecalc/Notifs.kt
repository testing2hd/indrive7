package com.example.ridecalc

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.view.View
import android.widget.RemoteViews
import java.util.Locale

/**
 * The app has exactly one notification (id 1). Android requires a visible notification while the
 * background service runs, so that same notification shows "Watching..." when idle and turns into
 * the ride result, then goes back to idle.
 */
object Notifs {
    const val ID = 1
    const val RESULT_ID = 2   // only used in "separate" style
    private const val CH_IDLE = "idle"
    private const val CH_RESULT = "result_v2"

    fun createChannels(c: Context) {
        val nm = c.getSystemService(NotificationManager::class.java)
        // Channels from the first version of the app
        nm.deleteNotificationChannel("watch")
        nm.deleteNotificationChannel("result")

        nm.createNotificationChannel(
            NotificationChannel(CH_IDLE, "Watcher status", NotificationManager.IMPORTANCE_LOW)
        )
        val result = NotificationChannel(
            CH_RESULT, "Ride result", NotificationManager.IMPORTANCE_HIGH
        )
        result.description = "Rs per km for the screenshot you just took"
        result.enableVibration(false)
        result.setSound(null, null)
        nm.createNotificationChannel(result)
    }

    private fun openApp(c: Context): PendingIntent = PendingIntent.getActivity(
        c, 0, Intent(c, MainActivity::class.java),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    fun idle(c: Context, text: String): Notification =
        Notification.Builder(c, CH_IDLE)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle("Ride Calc")
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openApp(c))
            .build()

    /**
     * merged = true: this replaces the status notification (same id, ongoing).
     * merged = false: its own alert that goes away by itself after a minute.
     */
    private fun applyMode(b: Notification.Builder, merged: Boolean): Notification.Builder {
        b.setOngoing(merged)
        b.setAutoCancel(!merged)
        b.setOnlyAlertOnce(false)
        if (!merged) b.setTimeoutAfter(60_000L)
        return b
    }

    /** Shown when a ride request was recognised but the numbers could not be trusted. */
    fun problem(c: Context, title: String, text: String, merged: Boolean): Notification {
        val b = Notification.Builder(c, CH_RESULT)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setCategory(Notification.CATEGORY_MESSAGE)
            .setContentIntent(openApp(c))
        return applyMode(b, merged).build()
    }

    private fun minOrNull(m: Int?): String? = if (m == null) null else Fmt.minutes(m)

    /** A small rounded stat tile: LABEL / value / optional sub line. */
    private fun tile(pkg: String, label: String, value: String, sub: String?, valueColor: Int? = null): RemoteViews {
        val t = RemoteViews(pkg, R.layout.notif_tile)
        t.setTextViewText(R.id.tile_label, label.uppercase(Locale.US))
        t.setTextViewText(R.id.tile_value, value)
        if (valueColor != null) t.setTextColor(R.id.tile_value, valueColor)
        if (sub == null) t.setViewVisibility(R.id.tile_sub, View.GONE) else t.setTextViewText(R.id.tile_sub, sub)
        return t
    }

    fun result(
        c: Context, comp: Computation, opt: NotifOptions, s: AppSettings, merged: Boolean,
        verdict: Suggest.Verdict? = null
    ): Notification {
        val pkg = c.packageName
        val head = comp.rows[0]
        val rateText = Bands.emoji(head.band) + " " + Fmt.rate(head.ratePerKm)

        // Banner and collapsed view: only the Accept fare's Rs per km.
        val small = RemoteViews(pkg, R.layout.notif_small)
        small.setTextViewText(R.id.ns_rate, rateText)
        small.setInt(R.id.ns_root, "setBackgroundColor", Bands.pastel(head.band))

        // Expanded view.
        val big = RemoteViews(pkg, R.layout.notif_big)

        // Distance tiles: pickup / trip / total
        if (opt.distances) {
            big.addView(R.id.nb_dist, tile(pkg, "Pickup", Fmt.dist(comp.pickupKm), minOrNull(comp.pickupMin)))
            big.addView(R.id.nb_dist, tile(pkg, "Trip", Fmt.dist(comp.tripKm), minOrNull(comp.tripMin)))
            big.addView(R.id.nb_dist, tile(pkg, "Total", Fmt.dist(comp.totalKm), minOrNull(comp.totalMin)))
        } else {
            big.setViewVisibility(R.id.nb_dist, View.GONE)
        }

        // Fare rows
        val rows = if (opt.offers) comp.rows else comp.rows.take(1)
        for (r in rows) {
            val rv = RemoteViews(pkg, R.layout.notif_row)
            rv.setTextViewText(R.id.row_label, r.label)
            rv.setTextViewText(R.id.row_fare, "NPR ${r.fare}")
            rv.setTextViewText(R.id.row_rate, Fmt.rate(r.ratePerKm))
            rv.setInt(R.id.row_root, "setBackgroundColor", Bands.pastel(r.band))
            big.addView(R.id.nb_rows, rv)
        }

        // Money tiles: fuel / net / per hour
        var moneyCount = 0
        if (opt.fuelNet) {
            val perKm = comp.fuelCostPerKm
            val ride = comp.fuelCostRide
            val net = comp.netRide
            if (perKm == null || ride == null || net == null) {
                big.addView(R.id.nb_money, tile(pkg, "Fuel", "Not set", "Set in the app"))
                moneyCount++
            } else {
                big.addView(
                    R.id.nb_money,
                    tile(pkg, "Fuel", "Rs ${Fmt.f0(ride)}", "Rs ${Fmt.f1(perKm)} /km")
                )
                big.addView(
                    R.id.nb_money,
                    tile(
                        pkg, "Net", "Rs ${Fmt.f0(net)}", "after fuel",
                        if (net < 0) Color.parseColor("#C62828") else null
                    )
                )
                moneyCount += 2
            }
        }
        val hour = comp.perHour
        if (opt.perHour && hour != null) {
            big.addView(
                R.id.nb_money,
                tile(
                    pkg, "Per hour", "Rs ${Fmt.f0(hour)}",
                    if (comp.perHourAfterFuel) "after fuel" else "before fuel"
                )
            )
            moneyCount++
        }
        if (moneyCount == 0) big.setViewVisibility(R.id.nb_money, View.GONE)

        // Target bar, always last. The take/skip suggestion sits inside it as a second line.
        if (opt.target) {
            big.setTextViewText(
                R.id.nb_tg_left,
                "Target Rs ${Fmt.f1(comp.target)} /km" + (if (comp.targetIsAuto) " (auto)" else "")
            )
            if (head.band == Band.GREAT) {
                big.setTextViewText(R.id.nb_tg_right, "✓ Meets target")
                big.setTextColor(R.id.nb_tg_right, Color.parseColor("#8FE3A8"))
            } else {
                big.setTextViewText(R.id.nb_tg_right, "Need NPR ${comp.needFare}")
                big.setTextColor(R.id.nb_tg_right, Color.parseColor("#FFD27A"))
            }
        } else {
            big.setViewVisibility(R.id.nb_target_row, View.GONE)
        }
        if (verdict != null) {
            big.setTextViewText(R.id.nb_verdict, verdict.line)
            val vc = when (verdict.kind) {
                Suggest.Kind.TAKE -> "#8FE3A8"
                Suggest.Kind.MAYBE -> "#FFD27A"
                Suggest.Kind.SKIP -> "#FF8A80"
            }
            big.setTextColor(R.id.nb_verdict, Color.parseColor(vc))
        } else {
            big.setViewVisibility(R.id.nb_verdict, View.GONE)
        }
        if (!opt.target && verdict == null) big.setViewVisibility(R.id.nb_target_box, View.GONE)

        val noteParts = ArrayList<String>()
        if (opt.footnote) noteParts.add(Fmt.footnote(s))
        val warning = comp.warning
        if (warning != null) noteParts.add(warning)
        if (noteParts.isEmpty()) {
            big.setViewVisibility(R.id.nb_note, View.GONE)
        } else {
            big.setTextViewText(R.id.nb_note, noteParts.joinToString("\n"))
        }

        val b = Notification.Builder(c, CH_RESULT)
            .setSmallIcon(R.drawable.ic_stat)
            .setColor(Bands.solid(head.band))
            .setContentTitle(rateText)
            .setContentText(
                (if (verdict != null) verdict.line.substringBefore(" \u00B7 ") + " \u00B7 " else "") +
                    "NPR ${head.fare} \u00B7 ${Fmt.f1(comp.totalKm)} km"
            )
            .setStyle(Notification.DecoratedCustomViewStyle())
            .setCustomContentView(small)
            .setCustomBigContentView(big)
            .setCustomHeadsUpContentView(small)
            .setCategory(Notification.CATEGORY_MESSAGE)
            .setContentIntent(openApp(c))
        return applyMode(b, merged).build()
    }
}
