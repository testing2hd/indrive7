package com.example.ridecalc

import java.util.Calendar
import java.util.Locale
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

enum class PType { CORE, TRANSPORT, AIRPORT, RESIDENTIAL, SUBURB, OUTER }

/**
 * A named area (locality). Coordinates are approximate and the demand priors are guesses made
 * without real data; the shared stats (see Stats.kt) take over as they accumulate.
 */
class Place(
    val id: String,
    val name: String,
    val lat: Double,
    val lon: Double,
    val type: PType,
    val aliases: List<String>,
    val prior: IntArray? = null
)

/** 12 time slots: [Sun-Fri, Saturday] x [05-09, 09-12, 12-16, 16-20, 20-24, 00-05]. */
object Slots {
    const val COUNT = 12

    fun index(ms: Long): Int {
        val cal = Calendar.getInstance()
        cal.timeInMillis = ms
        val sat = if (cal.get(Calendar.DAY_OF_WEEK) == Calendar.SATURDAY) 1 else 0
        val h = cal.get(Calendar.HOUR_OF_DAY)
        val part = when {
            h in 5..8 -> 0
            h in 9..11 -> 1
            h in 12..15 -> 2
            h in 16..19 -> 3
            h in 20..23 -> 4
            else -> 5
        }
        return sat * 6 + part
    }

    fun partName(slot: Int): String =
        arrayOf("morning", "late morning", "afternoon", "evening", "night", "late night")[slot % 6]
}

object Places {
    val ALL: List<Place> = listOf(
        Place("newroad", "New Road", 27.704, 85.3125, PType.CORE, listOf("new road", "newroad", "bishal bazar")),
        Place("ratnapark", "Ratna Park", 27.706, 85.315, PType.CORE, listOf("ratna park", "ratnapark")),
        Place("thamel", "Thamel", 27.7154, 85.3123, PType.CORE, listOf("thamel"), intArrayOf(1,2,2,3,3,1,1,2,3,3,3,1)),
        Place("durbarmarg", "Durbar Marg", 27.712, 85.317, PType.CORE, listOf("durbar marg", "durbarmarg", "hattisar")),
        Place("kamaladi", "Kamaladi", 27.708, 85.32, PType.CORE, listOf("kamaladi")),
        Place("putalisadak", "Putalisadak", 27.705, 85.322, PType.CORE, listOf("putali sadak", "putalisadak")),
        Place("sundhara", "Sundhara", 27.701, 85.315, PType.CORE, listOf("sundhara")),
        Place("tripureshwor", "Tripureshwor", 27.695, 85.314, PType.CORE, listOf("tripureshwor", "tripureshwar", "tripureswor")),
        Place("thapathali", "Thapathali", 27.693, 85.319, PType.CORE, listOf("thapathali")),
        Place("maitighar", "Maitighar", 27.6945, 85.3205, PType.CORE, listOf("maitighar", "maiti ghar")),
        Place("bagbazar", "Bagbazar", 27.705, 85.327, PType.CORE, listOf("bagbazar", "bag bazar")),
        Place("dillibazar", "Dillibazar", 27.706, 85.329, PType.CORE, listOf("dillibazar", "dilli bazar")),
        Place("naxal", "Naxal", 27.7167, 85.3279, PType.CORE, listOf("naxal", "nakshal")),
        Place("lazimpat", "Lazimpat", 27.7236, 85.32, PType.CORE, listOf("lazimpat")),
        Place("maharajgunj", "Maharajgunj", 27.737, 85.33, PType.CORE, listOf("maharajgunj", "maharajganj", "teaching hospital", "tuth")),
        Place("chabahil", "Chabahil", 27.718, 85.346, PType.CORE, listOf("chabahil", "chabahill")),
        Place("tinkune", "Tinkune", 27.687, 85.348, PType.CORE, listOf("tinkune")),
        Place("baneshwor", "New Baneshwor", 27.6915, 85.3427, PType.CORE, listOf("new baneshwor", "baneshwor", "baneshwar", "new baneshwar")),
        Place("sinamangal", "Sinamangal", 27.695, 85.347, PType.CORE, listOf("sinamangal")),
        Place("kupondole", "Kupondole", 27.686, 85.315, PType.CORE, listOf("kupondole")),
        Place("pulchowk", "Pulchowk", 27.678, 85.317, PType.CORE, listOf("pulchowk")),
        Place("jawalakhel", "Jawalakhel", 27.673, 85.314, PType.CORE, listOf("jawalakhel", "jawalakhal")),
        Place("patan", "Patan", 27.6727, 85.325, PType.CORE, listOf("patan", "mangal bazar", "patan durbar")),
        Place("kalimati", "Kalimati", 27.698, 85.299, PType.CORE, listOf("kalimati")),
        Place("teku", "Teku", 27.695, 85.304, PType.CORE, listOf("teku")),
        Place("koteshwor", "Koteshwor", 27.6797, 85.3496, PType.TRANSPORT, listOf("koteshwor", "koteshwar", "koteshwore")),
        Place("kalanki", "Kalanki", 27.6932, 85.281, PType.TRANSPORT, listOf("kalanki")),
        Place("balkhu", "Balkhu", 27.684, 85.297, PType.TRANSPORT, listOf("balkhu")),
        Place("gongabu", "Gongabu", 27.735, 85.315, PType.TRANSPORT, listOf("gongabu", "new bus park")),
        Place("lagankhel", "Lagankhel", 27.667, 85.323, PType.TRANSPORT, listOf("lagankhel")),
        Place("satdobato", "Satdobato", 27.658, 85.325, PType.TRANSPORT, listOf("satdobato")),
        Place("tia", "Tribhuvan Airport", 27.6966, 85.3591, PType.AIRPORT, listOf("tribhuvan airport", "tribhuvan international", "airport")),
        Place("kirtipur", "Kirtipur", 27.6783, 85.279, PType.RESIDENTIAL, listOf("kirtipur")),
        Place("balaju", "Balaju", 27.734, 85.305, PType.RESIDENTIAL, listOf("balaju")),
        Place("samakhusi", "Samakhusi", 27.734, 85.322, PType.RESIDENTIAL, listOf("samakhusi")),
        Place("baluwatar", "Baluwatar", 27.729, 85.328, PType.RESIDENTIAL, listOf("baluwatar")),
        Place("basundhara", "Basundhara", 27.739, 85.337, PType.RESIDENTIAL, listOf("basundhara")),
        Place("sanepa", "Sanepa", 27.685, 85.304, PType.RESIDENTIAL, listOf("sanepa")),
        Place("ekantakuna", "Ekantakuna", 27.663, 85.304, PType.RESIDENTIAL, listOf("ekantakuna")),
        Place("gwarko", "Gwarko", 27.667, 85.333, PType.RESIDENTIAL, listOf("gwarko")),
        Place("imadol", "Imadol", 27.66, 85.345, PType.RESIDENTIAL, listOf("imadol")),
        Place("balkumari", "Balkumari", 27.671, 85.352, PType.RESIDENTIAL, listOf("balkumari")),
        Place("lokanthali", "Lokanthali", 27.676, 85.364, PType.RESIDENTIAL, listOf("lokanthali")),
        Place("kausaltar", "Kausaltar", 27.674, 85.375, PType.RESIDENTIAL, listOf("kausaltar")),
        Place("lalitpur", "Lalitpur (area)", 27.67, 85.32, PType.RESIDENTIAL, listOf("lalitpur")),
        Place("swayambhu", "Swayambhu", 27.7149, 85.2905, PType.SUBURB, listOf("swayambhu", "swayambhunath", "swoyambhu")),
        Place("boudha", "Boudha", 27.7215, 85.362, PType.SUBURB, listOf("boudha", "bouddha", "boudhanath")),
        Place("jorpati", "Jorpati", 27.724, 85.379, PType.SUBURB, listOf("jorpati")),
        Place("gokarneshwor", "Gokarneshwor", 27.739, 85.389, PType.SUBURB, listOf("gokarneshwor", "gokarneshwar")),
        Place("kapan", "Kapan", 27.743, 85.36, PType.SUBURB, listOf("kapan")),
        Place("budhanilkantha", "Budhanilkantha", 27.778, 85.365, PType.SUBURB, listOf("budhanilkantha", "budhanilkanth")),
        Place("tokha", "Tokha", 27.76, 85.33, PType.SUBURB, listOf("tokha")),
        Place("sitapaila", "Sitapaila", 27.708, 85.264, PType.SUBURB, listOf("sitapaila")),
        Place("thimi", "Thimi", 27.68, 85.388, PType.SUBURB, listOf("thimi", "madhyapur thimi")),
        Place("bhaktapur", "Bhaktapur", 27.671, 85.4298, PType.SUBURB, listOf("bhaktapur", "bhadgaon")),
        Place("suryabinayak", "Suryabinayak", 27.655, 85.435, PType.SUBURB, listOf("suryabinayak", "surya binayak")),
        Place("changunarayan", "Changunarayan", 27.716, 85.425, PType.SUBURB, listOf("changunarayan", "changu narayan")),
        Place("harisiddhi", "Harisiddhi", 27.637, 85.34, PType.SUBURB, listOf("harisiddhi")),
        Place("thankot", "Thankot", 27.687, 85.22, PType.OUTER, listOf("thankot")),
        Place("godawari", "Godawari", 27.595, 85.375, PType.OUTER, listOf("godawari")),
        Place("bungamati", "Bungamati", 27.634, 85.308, PType.OUTER, listOf("bungamati", "khokana")),
        Place("chapagaun", "Chapagaun", 27.6, 85.3, PType.OUTER, listOf("chapagaun")),
        Place("sankhu", "Sankhu", 27.738, 85.465, PType.OUTER, listOf("sankhu")),
        Place("nagarkot", "Nagarkot", 27.715, 85.52, PType.OUTER, listOf("nagarkot")),
        Place("banepa", "Banepa", 27.632, 85.521, PType.OUTER, listOf("banepa")),
        Place("dhulikhel", "Dhulikhel", 27.619, 85.539, PType.OUTER, listOf("dhulikhel")),
        Place("panauti", "Panauti", 27.587, 85.519, PType.OUTER, listOf("panauti")),
        Place("kakani", "Kakani", 27.8, 85.25, PType.OUTER, listOf("kakani")),
        Place("hetauda", "Hetauda", 27.429, 85.032, PType.OUTER, listOf("hetauda")),
        Place("bharatpur", "Bharatpur", 27.683, 84.43, PType.OUTER, listOf("bharatpur", "narayanghat", "chitwan")),
        Place("bidur", "Bidur", 27.91, 85.17, PType.OUTER, listOf("bidur", "trishuli", "nuwakot"))
    )

    private val PRIORS: Map<PType, IntArray> = mapOf(
        PType.CORE to intArrayOf(2,3,2,3,2,0,1,2,3,3,2,0),
        PType.TRANSPORT to intArrayOf(3,2,2,3,2,1,2,2,2,3,2,1),
        PType.AIRPORT to intArrayOf(2,2,2,2,2,1,2,2,2,2,2,1),
        PType.RESIDENTIAL to intArrayOf(3,1,1,2,1,0,1,1,2,2,1,0),
        PType.SUBURB to intArrayOf(2,1,1,2,1,0,1,1,1,2,1,0),
        PType.OUTER to intArrayOf(1,1,1,1,0,0,1,1,1,1,0,0)
    )

    fun prior(p: Place, slot: Int): Int = (p.prior ?: PRIORS[p.type] ?: IntArray(Slots.COUNT))[slot]

    /** Lowercase letters/digits separated by single spaces, with a space at both ends. */
    private fun norm(s: String): String {
        val sb = StringBuilder(" ")
        var lastSpace = true
        for (ch in s.lowercase(Locale.ROOT)) {
            if (ch.isLetterOrDigit()) {
                sb.append(ch)
                lastSpace = false
            } else if (!lastSpace) {
                sb.append(' ')
                lastSpace = true
            }
        }
        if (!lastSpace) sb.append(' ')
        return sb.toString()
    }

    private val aliasIndex: List<Pair<String, Place>> by lazy {
        val out = ArrayList<Pair<String, Place>>()
        for (p in ALL) for (a in p.aliases) out.add(Pair(norm(a), p))
        out
    }

    /** The place named in an address, or null. The longest matching name wins. */
    fun resolve(text: String?): Place? {
        if (text == null) return null
        val t = norm(text)
        var best: Place? = null
        var bestLen = 0
        for ((a, p) in aliasIndex) {
            if (a.length > bestLen && t.contains(a)) {
                best = p
                bestLen = a.length
            }
        }
        return best
    }

    /** Straight-line distance in km. */
    fun km(a: Place, b: Place): Double {
        val r = 6371.0
        val dLat = Math.toRadians(b.lat - a.lat)
        val dLon = Math.toRadians(b.lon - a.lon)
        val h = sin(dLat / 2).pow(2.0) +
            cos(Math.toRadians(a.lat)) * cos(Math.toRadians(b.lat)) * sin(dLon / 2).pow(2.0)
        return 2 * r * asin(sqrt(h))
    }
}
