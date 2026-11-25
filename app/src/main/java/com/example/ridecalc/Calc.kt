package com.example.ridecalc

import java.util.Locale

/** Pure logic (no Android classes): colour bands, fuel cost, net profit, text formatting. */

enum class Band { GREAT, NEAR, FAIR, POOR, BAD }

data class AppSettings(
    val vehicle: Int,            // 0 = bike, 1 = car
    val kmPerLitre: Double,      // for the selected vehicle; 0 = not set
    val petrolPrice: Double,     // Rs per litre; 0 = not set
    val wearPerKm: Double,       // Rs per km, >= 0
    val commissionPct: Double,
    val autoTarget: Boolean,     // target = fuel cost per km + margin
    val manualTarget: Double,    // Rs per km
    val margin: Double           // Rs per km on top of fuel cost, used when autoTarget
)

data class NotifOptions(
    val offers: Boolean,
    val distances: Boolean,
    val fuelNet: Boolean,
    val perHour: Boolean,
    val target: Boolean,
    val footnote: Boolean
) {
    companion object {
        val SIMPLE = NotifOptions(
            offers = true, distances = false, fuelNet = false,
            perHour = false, target = true, footnote = false
        )
        val DETAILED = NotifOptions(
            offers = true, distances = true, fuelNet = true,
            perHour = true, target = true, footnote = false
        )
    }
}

data class FareRow(val label: String, val fare: Int, val ratePerKm: Double, val band: Band)

data class Computation(
    val pickupKm: Double,
    val tripKm: Double,
    val totalKm: Double,
    val pickupMin: Int?,
    val tripMin: Int?,
    val totalMin: Int?,
    val rows: List<FareRow>,         // first row is the Accept fare
    val target: Double,              // effective target, Rs per km
    val targetIsAuto: Boolean,
    val needFare: Int,
    val fuelCostPerKm: Double?,      // null when petrol price or mileage is not set
    val fuelCostRide: Double?,
    val netRide: Double?,            // Accept fare after commission, minus fuel
    val perHour: Double?,            // null when minutes could not be read
    val perHourAfterFuel: Boolean,
    val warning: String?
)

object Calc {
    fun fuelCostPerKm(s: AppSettings): Double? =
        if (s.kmPerLitre > 0.0 && s.petrolPrice > 0.0) {
            s.petrolPrice / s.kmPerLitre + maxOf(0.0, s.wearPerKm)
        } else {
            null
        }

    fun bandOf(rate: Double, target: Double): Band {
        if (target <= 0.0) return Band.GREAT
        val r = rate / target
        return when {
            r >= 1.0 -> Band.GREAT
            r >= 0.9 -> Band.NEAR
            r >= 0.75 -> Band.FAIR
            r >= 0.6 -> Band.POOR
            else -> Band.BAD
        }
    }

    /** Returns null unless both distances were read. */
    fun compute(parsed: ParseResult, s: AppSettings): Computation? {
        val pickup = parsed.pickupKm ?: return null
        val trip = parsed.tripKm ?: return null
        val total = pickup + trip
        if (total <= 0.0) return null

        val keep = 1.0 - s.commissionPct / 100.0
        val fuelKm = fuelCostPerKm(s)

        var warning: String? = null
        val target: Double
        val auto: Boolean
        if (s.autoTarget) {
            if (fuelKm != null) {
                target = fuelKm + s.margin
                auto = true
            } else {
                target = s.manualTarget
                auto = false
                warning = "Auto target needs petrol price and mileage (Settings)."
            }
        } else {
            target = s.manualTarget
            auto = false
        }

        val rows = ArrayList<FareRow>()
        fun addRow(label: String, fare: Int) {
            val rate = fare * keep / total
            rows.add(FareRow(label, fare, rate, bandOf(rate, target)))
        }
        addRow("Accept", parsed.price)
        for (o in parsed.offers) addRow("Offer", o)

        val pMin = parsed.pickupMin
        val tMin = parsed.tripMin
        val totalMin = if (pMin != null && tMin != null) pMin + tMin else null

        val acceptNet = parsed.price * keep
        val fuelRide = if (fuelKm != null) fuelKm * total else null
        val net = if (fuelRide != null) acceptNet - fuelRide else null
        val hours = if (totalMin != null && totalMin > 0) totalMin / 60.0 else null
        val perHour = if (hours != null) (net ?: acceptNet) / hours else null

        return Computation(
            pickupKm = pickup,
            tripKm = trip,
            totalKm = total,
            pickupMin = pMin,
            tripMin = tMin,
            totalMin = totalMin,
            rows = rows,
            target = target,
            targetIsAuto = auto,
            needFare = RideParser.neededFare(total, target, s.commissionPct),
            fuelCostPerKm = fuelKm,
            fuelCostRide = fuelRide,
            netRide = net,
            perHour = perHour,
            perHourAfterFuel = net != null,
            warning = warning
        )
    }
}

/** Text shared by the notification and the in-app history. */
object Fmt {
    fun f1(v: Double): String = String.format(Locale.US, "%.1f", v)
    fun f0(v: Double): String = String.format(Locale.US, "%.0f", v)

    fun minutes(m: Int): String =
        if (m >= 60) "${m / 60} h ${m % 60} min" else "$m min"

    /** Short distances read better in metres: 0.9 -> "900 m", 10.9 -> "10.9 km". */
    fun dist(km: Double): String =
        if (km < 1.0) "${Math.round(km * 1000)} m" else "${f1(km)} km"

    fun rate(r: Double): String = "Rs ${f1(r)} /km"

    fun header(c: Computation): String {
        val pm = c.pickupMin
        val tm = c.tripMin
        val totm = c.totalMin
        val p = if (pm != null) " (${minutes(pm)})" else ""
        val t = if (tm != null) " (${minutes(tm)})" else ""
        val total = if (totm != null) " · ${minutes(totm)}" else ""
        return "Pickup ${dist(c.pickupKm)}$p + Trip ${dist(c.tripKm)}$t\n" +
            "Total ${dist(c.totalKm)}$total"
    }

    /** Fuel and net lines, or a hint when petrol price / mileage are not set. */
    fun fuelLines(c: Computation): String {
        val perKm = c.fuelCostPerKm
        val ride = c.fuelCostRide
        val net = c.netRide
        if (perKm == null || ride == null || net == null) {
            return "Set petrol price and mileage in Settings"
        }
        return "Fuel  Rs ${f1(perKm)} /km → Rs ${f0(ride)} this ride\n" +
            "Net  Rs ${f0(net)} after fuel"
    }

    fun hourLine(c: Computation): String? {
        val h = c.perHour ?: return null
        return "Rs ${f0(h)} /hour " + if (c.perHourAfterFuel) "after fuel" else "before fuel"
    }

    fun targetLine(c: Computation): String =
        "Target Rs ${f1(c.target)} /km" + (if (c.targetIsAuto) " (auto)" else "") +
            " → need NPR ${c.needFare}"

    fun footnote(s: AppSettings): String {
        val v = if (s.vehicle == 0) "Bike" else "Car"
        if (s.petrolPrice <= 0.0 || s.kmPerLitre <= 0.0) return v
        return "Petrol Rs ${f0(s.petrolPrice)} · ${f1(s.kmPerLitre)} km/l · $v"
    }
}
