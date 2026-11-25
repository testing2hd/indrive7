package com.example.ridecalc

import android.content.Context

/**
 * Take / maybe / skip advice for one ride request. It never replaces the Rs/km figure; it adjusts
 * it for the empty drive back when the drop-off is a quiet area.
 */
object Suggest {
    enum class Kind { TAKE, MAYBE, SKIP }

    /** line = one short line for the notification; detail = the longer explanation for History. */
    class Verdict(val kind: Kind, val line: String, val detail: String)

    private fun label(k: Kind): String = when (k) {
        Kind.TAKE -> "✅ TAKE"
        Kind.MAYBE -> "🟡 MAYBE"
        Kind.SKIP -> "🔴 SKIP"
    }

    private fun kindOf(ratio: Double): Kind = when {
        ratio >= 1.0 -> Kind.TAKE
        ratio >= 0.85 -> Kind.MAYBE
        else -> Kind.SKIP
    }

    private fun outlook(score: Double): String = when {
        score < 0.8 -> "quiet"
        score < 1.6 -> "slow"
        score < 2.4 -> "busy"
        else -> "peak"
    }

    fun evaluate(
        c: Context, parsed: ParseResult, comp: Computation, s: AppSettings, nowMs: Long
    ): Verdict? {
        val target = comp.target
        if (target <= 0.0 || comp.rows.isEmpty()) return null
        val keep = 1.0 - s.commissionPct / 100.0
        val dest = Places.resolve(parsed.destText)

        if (dest == null) {
            val kind = kindOf(comp.rows[0].ratePerKm / target)
            return Verdict(
                kind,
                label(kind) + " · destination unknown",
                "The drop-off area wasn't recognised, so this is judged on Rs per km alone."
            )
        }

        val slot = Slots.index(nowMs)
        val scores = Stats.allScores(c, slot)
        val score = scores[dest.id] ?: Places.prior(dest, slot).toDouble()

        // Distance from the drop-off to the nearest busy area (0 if the drop-off is itself busy).
        var hubKm = Double.MAX_VALUE
        for (p in Places.ALL) {
            if ((scores[p.id] ?: 0.0) >= 1.8) {
                val d = Places.km(dest, p)
                if (d < hubKm) hubKm = d
            }
        }
        if (hubKm == Double.MAX_VALUE) hubKm = 0.0
        val roadKm = hubKm * 1.3

        val chanceBack = 0.15 + score / 3.0 * 0.70
        val emptyKm = (1.0 - chanceBack) * roadKm
        val adjRate = parsed.price * keep / (comp.totalKm + emptyKm)
        val kind = kindOf(adjRate / target)

        val word = outlook(score)
        var line = label(kind) + " · " + dest.name + " " + word
        if (emptyKm >= 0.5) line += " · ~" + Fmt.f1(emptyKm) + " km empty back"
        val detail = dest.name + " is " + word + " in the " + Slots.partName(slot) +
            ". Chance of a quick next ride is about " + Fmt.f0(chanceBack * 100) + "%. " +
            "Expected empty drive back: " + Fmt.f1(emptyKm) + " km. " +
            "Rs per km including that: " + Fmt.f1(adjRate) + " (target " + Fmt.f1(target) + ")."
        return Verdict(kind, line, detail)
    }
}
