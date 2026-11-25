package com.example.ridecalc

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * One screenshot the app looked at.
 * kind: "ok" (read fine), "not_ride" (screenshot wasn't a ride request),
 *       "unreadable" (ride request, but numbers couldn't be trusted)
 */
data class Entry(
    val time: Long,
    val kind: String,
    val message: String,
    val comp: Computation?,
    val fare: Int?,
    val deleteNote: String?,
    val raw: String?,
    val dest: String? = null,      // drop-off address text, kept on this phone only
    val verdict: String? = null    // take/skip line + explanation, separated by a newline
)

/** Local history, newest first, kept in a private file. Nothing here ever leaves the phone. */
object History {
    private const val FILE = "history.json"
    private const val MAX_ENTRIES = 200

    // Raw OCR text can contain names and addresses, so only the newest few keep it.
    private const val RAW_KEEP = 10

    private val lock = Any()

    fun add(c: Context, e: Entry) {
        synchronized(lock) {
            val list = ArrayList<Entry>(readAll(c))
            list.add(0, e)
            while (list.size > MAX_ENTRIES) list.removeAt(list.size - 1)
            for (i in list.indices) {
                if (i >= RAW_KEEP && list[i].raw != null) list[i] = list[i].copy(raw = null)
            }
            writeAll(c, list)
        }
    }

    fun load(c: Context): List<Entry> = synchronized(lock) { readAll(c) }

    fun clear(c: Context) {
        synchronized(lock) {
            try {
                File(c.filesDir, FILE).delete()
            } catch (e: Exception) {
                // nothing to do
            }
        }
    }

    // ---- file --------------------------------------------------------------------------------

    private fun readAll(c: Context): List<Entry> {
        val f = File(c.filesDir, FILE)
        if (!f.exists()) return emptyList()
        return try {
            val arr = JSONArray(f.readText())
            val out = ArrayList<Entry>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                out.add(entryFromJson(o))
            }
            out
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun writeAll(c: Context, list: List<Entry>) {
        try {
            val arr = JSONArray()
            for (e in list) arr.put(entryToJson(e))
            File(c.filesDir, FILE).writeText(arr.toString())
        } catch (e: Exception) {
            // history is best effort
        }
    }

    // ---- json --------------------------------------------------------------------------------

    private fun optD(o: JSONObject, k: String): Double? =
        if (o.has(k) && !o.isNull(k)) o.getDouble(k) else null

    private fun optI(o: JSONObject, k: String): Int? =
        if (o.has(k) && !o.isNull(k)) o.getInt(k) else null

    private fun optS(o: JSONObject, k: String): String? =
        if (o.has(k) && !o.isNull(k)) o.getString(k) else null

    private fun putIfNotNull(o: JSONObject, k: String, v: Any?) {
        if (v != null) o.put(k, v)
    }

    private fun entryToJson(e: Entry): JSONObject {
        val o = JSONObject()
        o.put("time", e.time)
        o.put("kind", e.kind)
        o.put("message", e.message)
        putIfNotNull(o, "fare", e.fare)
        putIfNotNull(o, "deleteNote", e.deleteNote)
        putIfNotNull(o, "raw", e.raw)
        putIfNotNull(o, "dest", e.dest)
        putIfNotNull(o, "verdict", e.verdict)
        val c = e.comp
        if (c != null) o.put("comp", compToJson(c))
        return o
    }

    private fun entryFromJson(o: JSONObject): Entry {
        val cj = o.optJSONObject("comp")
        return Entry(
            time = o.optLong("time"),
            kind = o.optString("kind", "ok"),
            message = o.optString("message", ""),
            comp = if (cj != null) compFromJson(cj) else null,
            fare = optI(o, "fare"),
            deleteNote = optS(o, "deleteNote"),
            raw = optS(o, "raw"),
            dest = optS(o, "dest"),
            verdict = optS(o, "verdict")
        )
    }

    private fun compToJson(c: Computation): JSONObject {
        val o = JSONObject()
        o.put("pickupKm", c.pickupKm)
        o.put("tripKm", c.tripKm)
        o.put("totalKm", c.totalKm)
        putIfNotNull(o, "pickupMin", c.pickupMin)
        putIfNotNull(o, "tripMin", c.tripMin)
        putIfNotNull(o, "totalMin", c.totalMin)
        val rows = JSONArray()
        for (r in c.rows) {
            val ro = JSONObject()
            ro.put("label", r.label)
            ro.put("fare", r.fare)
            ro.put("rate", r.ratePerKm)
            ro.put("band", r.band.name)
            rows.put(ro)
        }
        o.put("rows", rows)
        o.put("target", c.target)
        o.put("auto", c.targetIsAuto)
        o.put("need", c.needFare)
        putIfNotNull(o, "fuelKm", c.fuelCostPerKm)
        putIfNotNull(o, "fuelRide", c.fuelCostRide)
        putIfNotNull(o, "net", c.netRide)
        putIfNotNull(o, "perHour", c.perHour)
        o.put("afterFuel", c.perHourAfterFuel)
        putIfNotNull(o, "warning", c.warning)
        return o
    }

    private fun compFromJson(o: JSONObject): Computation {
        val rows = ArrayList<FareRow>()
        val arr = o.optJSONArray("rows") ?: JSONArray()
        for (i in 0 until arr.length()) {
            val ro = arr.getJSONObject(i)
            val band = try {
                Band.valueOf(ro.optString("band", "BAD"))
            } catch (e: IllegalArgumentException) {
                Band.BAD
            }
            rows.add(
                FareRow(ro.optString("label", ""), ro.optInt("fare"), ro.optDouble("rate"), band)
            )
        }
        return Computation(
            pickupKm = o.optDouble("pickupKm"),
            tripKm = o.optDouble("tripKm"),
            totalKm = o.optDouble("totalKm"),
            pickupMin = optI(o, "pickupMin"),
            tripMin = optI(o, "tripMin"),
            totalMin = optI(o, "totalMin"),
            rows = rows,
            target = o.optDouble("target"),
            targetIsAuto = o.optBoolean("auto"),
            needFare = o.optInt("need"),
            fuelCostPerKm = optD(o, "fuelKm"),
            fuelCostRide = optD(o, "fuelRide"),
            netRide = optD(o, "net"),
            perHour = optD(o, "perHour"),
            perHourAfterFuel = o.optBoolean("afterFuel"),
            warning = optS(o, "warning")
        )
    }
}
