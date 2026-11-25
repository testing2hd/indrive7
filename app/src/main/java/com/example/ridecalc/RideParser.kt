package com.example.ridecalc

import kotlin.math.abs
import kotlin.math.ceil

/** One line of OCR text and the vertical centre of its bounding box, in screenshot pixels. */
data class OcrLine(val text: String, val centerY: Float, val left: Float = 0f)

/**
 * price     = fare from the "Accept for NPR..." button
 * pickupKm  = the "~1,3 km" value in the bottom card
 * tripKm    = the km value in the map bubble at the destination
 * problem   = set when the ride screen was detected but the numbers can't be trusted.
 *             When problem != null the screenshot is never deleted.
 * offers    = the other fares on the screen (counter-offer buttons), ascending, max 4
 * pickupMin / tripMin = minutes shown in the two map bubbles, null when not readable
 */
data class ParseResult(
    val price: Int,
    val pickupKm: Double?,
    val tripKm: Double?,
    val problem: String?,
    val offers: List<Int> = emptyList(),
    val pickupMin: Int? = null,
    val tripMin: Int? = null,
    val pickupText: String? = null,   // address next to the A marker, null if not found
    val destText: String? = null      // address next to the B marker, null if not found
)

object RideParser {
    // "Accept for NPR195", "Accept for NPR 1,250", "Accept for NPR1.250"
    private val acceptRe = Regex(
        """accept\s*for\s*(?:npr|rs\.?)?\s*([0-9](?:[0-9,. ]*[0-9])?)""",
        RegexOption.IGNORE_CASE
    )

    // Counter-offer buttons: "NPR205", "NPR 1,250"
    private val offerRe = Regex("""npr\s*([0-9](?:[0-9,]*[0-9])?)""", RegexOption.IGNORE_CASE)

    // "9,6 km", "9.6km", "10 km"; not "1234 km" (left boundary stops a partial match)
    private val kmRe = Regex("""(?<![\d.,])(\d{1,3}(?:[.,]\d{1,2})?)\s*k(?:m|rn)""", RegexOption.IGNORE_CASE)

    // "850 m" but not "5 min" / "21 min"
    private val metreRe = Regex("""(?<![\d.,])(\d{2,4})\s*(?:m|rn)(?![a-z])""", RegexOption.IGNORE_CASE)

    // "21 min", "1 h 5 min"
    private val minRe = Regex(
        """(?<![\d.,])(?:(\d{1,2})\s*h(?:rs?|ours?)?\s*)?(\d{1,3})\s*(?:min|rnin)""",
        RegexOption.IGNORE_CASE
    )

    // Map occupies the top of the ride-request screen, the card with the fare is below.
    private const val MAP_FRACTION = 0.47f

    // A "N min" line counts as belonging to a km line if it sits just above it, within this
    // fraction of the screen height.
    private const val MIN_GAP_FRACTION = 0.07f

    // The map's pickup bubble must agree with the card's pickup value this closely (km).
    private const val PICKUP_TOLERANCE = 0.15

    // A lone map bubble this close to the card's pickup value could be the pickup bubble itself.
    private const val LONE_BUBBLE_MIN_GAP = 0.5

    const val PROBLEM_MAP = "can't read both map distances"
    const val PROBLEM_PICKUP_MISMATCH = "map pickup doesn't match card"

    /** True when only the map bubbles failed, so a second OCR pass on the map may fix it. */
    fun isMapProblem(r: ParseResult): Boolean =
        r.problem == PROBLEM_MAP || r.problem == PROBLEM_PICKUP_MISMATCH

    const val MIN_FARE = 20
    const val MAX_FARE = 50000

    private class MapDist(val value: Double, val y: Float, val inlineMin: Int?)

    private fun distances(text: String): List<Double> {
        val out = ArrayList<Double>()
        for (m in kmRe.findAll(text)) {
            m.groupValues[1].replace(',', '.').toDoubleOrNull()?.let { out.add(it) }
        }
        for (m in metreRe.findAll(text)) {
            m.groupValues[1].toDoubleOrNull()?.let { out.add(it / 1000.0) }
        }
        return out
    }

    private fun minutesIn(text: String): Int? {
        val m = minRe.find(text) ?: return null
        val h = m.groupValues[1].toIntOrNull() ?: 0
        val mm = m.groupValues[2].toIntOrNull() ?: return null
        return h * 60 + mm
    }

    private fun minutesFor(d: MapDist, minLines: List<Pair<Float, Int>>, maxGap: Float): Int? {
        d.inlineMin?.let { return it }
        var best: Int? = null
        var bestGap = Float.MAX_VALUE
        for ((y, minutes) in minLines) {
            val gap = d.y - y
            if (gap >= -5f && gap <= maxGap && gap < bestGap) {
                best = minutes
                bestGap = gap
            }
        }
        return best
    }

    // This app's own banner / notification can be captured in the next screenshot (it sits at
    // the top of the screen). Its text must never be read as ride data.
    private const val TOP_IGNORE_FRACTION = 0.11f
    private val ownTextRe = Regex(
        """/\s*km|pickup\s*[\d~]|trip\s*[\d~]|\brs\s*[\d.,]+|need\s*npr|target\s*rs|^\(\s*\d.*km\s*\)$""",
        RegexOption.IGNORE_CASE
    )

    /** True for lines that belong to the status bar or to this app's own notification. */
    private fun isOwnOrStatusText(l: OcrLine, screenHeight: Int): Boolean =
        l.centerY < screenHeight * TOP_IGNORE_FRACTION || ownTextRe.containsMatchIn(l.text.trim())

    /** Returns null when this is not the ride-request detail screen. */
    fun parse(allLines: List<OcrLine>, screenHeight: Int, screenWidth: Int = 0): ParseResult? {
        val lines = allLines.filter { !isOwnOrStatusText(it, screenHeight) }
        var price: Int? = null
        var acceptY = 0f
        for (l in lines) {
            val m = acceptRe.find(l.text) ?: continue
            val p = m.groupValues[1].filter { it.isDigit() }.toIntOrNull()
            if (p != null && p > 0) {
                price = p
                acceptY = l.centerY
                break
            }
        }
        val fare = price ?: return null
        if (fare < MIN_FARE || fare > MAX_FARE) {
            return ParseResult(fare, null, null, "fare looks wrong ($fare)")
        }

        // Other fares: only below the Accept button (the big price above it is the same fare).
        val offers = ArrayList<Int>()
        for (l in lines.sortedBy { it.centerY }) {
            if (l.centerY <= acceptY + 5f) continue
            for (m in offerRe.findAll(l.text)) {
                val v = m.groupValues[1].replace(",", "").toIntOrNull() ?: continue
                if (v != fare && v in MIN_FARE..MAX_FARE && v !in offers) offers.add(v)
            }
        }
        offers.sort()
        val offersTop = offers.take(4)

        val splitY = screenHeight * MAP_FRACTION
        val cardKm = ArrayList<Double>()
        val mapDists = ArrayList<MapDist>()
        val mapMinLines = ArrayList<Pair<Float, Int>>()
        for (l in lines.sortedBy { it.centerY }) {
            val ds = distances(l.text)
            val mins = minutesIn(l.text)
            for (v in ds) {
                if (l.centerY > splitY) {
                    cardKm.add(v)
                } else {
                    mapDists.add(MapDist(v, l.centerY, if (ds.size == 1) mins else null))
                }
            }
            if (l.centerY <= splitY && ds.isEmpty() && mins != null) {
                mapMinLines.add(Pair(l.centerY, mins))
            }
        }

        val pickup = cardKm.firstOrNull()
            ?: return ParseResult(fare, null, null, "can't read pickup distance")

        // Collapse one bubble that was read twice (same value at almost the same height).
        val dists = ArrayList<MapDist>()
        for (d in mapDists) {
            val dup = dists.any {
                abs(it.value - d.value) < 0.05 && abs(it.y - d.y) < screenHeight * 0.03f
            }
            if (!dup) dists.add(d)
        }

        // Fail closed: the trip is the map distance that is NOT the card's pickup value. With
        // two bubbles one must match the pickup. With a different count (the pickup bubble can
        // be missing when you are at the pickup, or the map can carry an extra number) there
        // must still be exactly one non-pickup distance, and a lone one may not be suspiciously
        // close to the pickup (it could then be the pickup bubble itself).
        val pickupDist: MapDist?
        val tripDist: MapDist
        if (dists.size == 2) {
            val pickupIdx =
                if (abs(dists[0].value - pickup) <= abs(dists[1].value - pickup)) 0 else 1
            if (abs(dists[pickupIdx].value - pickup) > PICKUP_TOLERANCE) {
                return ParseResult(fare, pickup, null, PROBLEM_PICKUP_MISMATCH)
            }
            pickupDist = dists[pickupIdx]
            tripDist = dists[1 - pickupIdx]
        } else {
            val others = dists.filter { abs(it.value - pickup) > PICKUP_TOLERANCE }
            if (others.size != 1) {
                return ParseResult(fare, pickup, null, PROBLEM_MAP)
            }
            pickupDist = dists.firstOrNull { abs(it.value - pickup) <= PICKUP_TOLERANCE }
            if (pickupDist == null && abs(others[0].value - pickup) < LONE_BUBBLE_MIN_GAP) {
                return ParseResult(fare, pickup, null, PROBLEM_MAP)
            }
            tripDist = others[0]
        }
        val trip = tripDist.value
        if (pickup + trip < 0.1) {
            return ParseResult(fare, pickup, null, "distance looks like zero")
        }

        val maxGap = MIN_GAP_FRACTION * screenHeight
        val pickupMin = if (pickupDist != null) minutesFor(pickupDist, mapMinLines, maxGap) else null
        val tripMin = minutesFor(tripDist, mapMinLines, maxGap)
        val addr = addresses(lines, acceptY, screenHeight, screenWidth)
        return ParseResult(
            fare, pickup, trip, null, offersTop, pickupMin, tripMin, addr.first, addr.second
        )
    }

    private val ratingRe = Regex("""^\(?\s*\d+([.,]\d+)?\s*\)?\.?$""")
    private val markerRe = Regex("""^[ab]$""", RegexOption.IGNORE_CASE)
    private const val ADDRESS_LEFT_FRACTION = 0.17f

    /**
     * The pickup (A) and destination (B) addresses from the card between the fare and the Accept
     * button. They are told apart by the biggest vertical gap, since a long address wraps onto a
     * second line. Returns (null, null) unless there are at least two address lines.
     */
    private fun addresses(
        lines: List<OcrLine>, acceptY: Float, screenHeight: Int, screenWidth: Int
    ): Pair<String?, String?> {
        val splitY = screenHeight * MAP_FRACTION
        val cand = lines.filter { l ->
            val t = l.text.trim()
            l.centerY > splitY && l.centerY < acceptY - 5f &&
                (screenWidth <= 0 || l.left >= screenWidth * ADDRESS_LEFT_FRACTION) &&
                t.length >= 3 &&
                !markerRe.matches(t) && !ratingRe.matches(t) &&
                !offerRe.containsMatchIn(t) && distances(t).isEmpty() && minutesIn(t) == null &&
                !t.contains('★')
        }.sortedBy { it.centerY }
        if (cand.size < 2) return Pair(null, null)
        var splitAt = 1
        var bestGap = -1f
        for (i in 1 until cand.size) {
            val gap = cand[i].centerY - cand[i - 1].centerY
            if (gap > bestGap) {
                bestGap = gap
                splitAt = i
            }
        }
        val a = cand.subList(0, splitAt).joinToString(" ") { it.text.trim() }
        val b = cand.subList(splitAt, cand.size).joinToString(" ") { it.text.trim() }
        return Pair(a, b)
    }

    /** Fare you keep per km after commission, over pickup + trip distance. */
    fun netRatePerKm(price: Int, totalKm: Double, commissionPct: Double): Double =
        price * (1.0 - commissionPct / 100.0) / totalKm

    /** Fare needed (rounded up to the next 5) to reach targetRate per km after commission. */
    fun neededFare(totalKm: Double, targetRate: Double, commissionPct: Double): Int {
        val keep = 1.0 - commissionPct / 100.0
        if (keep <= 0.0) return 0
        return (ceil(targetRate * totalKm / keep / 5.0) * 5.0).toInt()
    }
}
