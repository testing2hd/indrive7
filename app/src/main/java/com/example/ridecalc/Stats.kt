package com.example.ridecalc

import android.content.Context
import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors

/**
 * Request counts per place and time slot, shared between drivers through one Firestore document
 * (shared/stats). Only place ids and counters are shared, never addresses, names or fares.
 *
 *   o_<place>_<slot>  = ride requests seen with this place as the PICKUP (activity near it)
 *   d_<place>_<slot>  = ride requests seen with this place as the DESTINATION
 *
 * Everything is cached on the phone (stats.json). The app uploads its own pending counts and
 * downloads the shared totals only occasionally, and never needs the network to give a verdict.
 */
object Stats {
    private const val FILE = "stats.json"
    private const val MIN_TOTAL = 30          // below this many requests in a slot, use priors only
    private const val K = 15.0                // how fast real data outweighs the prior
    private const val DOWN_EVERY_MS = 12L * 3600_000L
    private const val UP_EVERY_MS = 6L * 3600_000L
    private const val UP_AT_PENDING = 40
    private const val DEDUPE_MS = 10L * 60_000L

    private val lock = Any()
    private var loaded = false
    private val base = HashMap<String, Int>()      // last downloaded shared totals
    private val pending = HashMap<String, Int>()   // this phone's counts not uploaded yet
    private var lastDown = 0L
    private var lastUp = 0L
    @Volatile
    private var lastTry = 0L
    private val recent = ArrayList<Pair<String, Long>>()

    private val io = Executors.newSingleThreadExecutor()
    private val ui = Handler(Looper.getMainLooper())

    // ---- local cache --------------------------------------------------------------------------

    private fun ensure(c: Context) {
        if (loaded) return
        loaded = true
        try {
            val f = File(c.filesDir, FILE)
            if (!f.exists()) return
            val o = JSONObject(f.readText())
            readMap(o.optJSONObject("base"), base)
            readMap(o.optJSONObject("pending"), pending)
            lastDown = o.optLong("down", 0L)
            lastUp = o.optLong("up", 0L)
        } catch (e: Exception) {
            // corrupt cache: start empty
        }
    }

    private fun readMap(o: JSONObject?, into: HashMap<String, Int>) {
        if (o == null) return
        val it = o.keys()
        while (it.hasNext()) {
            val k = it.next()
            into[k] = o.optInt(k, 0)
        }
    }

    private fun save(c: Context) {
        try {
            val o = JSONObject()
            o.put("base", JSONObject(base as Map<*, *>))
            o.put("pending", JSONObject(pending as Map<*, *>))
            o.put("down", lastDown)
            o.put("up", lastUp)
            File(c.filesDir, FILE).writeText(o.toString())
        } catch (e: Exception) {
            // best effort
        }
    }

    private fun count(key: String): Int = (base[key] ?: 0) + (pending[key] ?: 0)

    private fun bump(key: String) {
        pending[key] = (pending[key] ?: 0) + 1
    }

    // ---- learning from the driver's own screenshots -------------------------------------------

    /** Counts one ride request. Two screenshots of the same ride within 10 minutes count once. */
    fun recordRide(c: Context, parsed: ParseResult, nowMs: Long) {
        val origin = Places.resolve(parsed.pickupText)
        val dest = Places.resolve(parsed.destText)
        if (origin == null && dest == null) return
        val sig = "${parsed.price}|${parsed.pickupKm}|${parsed.tripKm}"
        synchronized(lock) {
            ensure(c)
            recent.removeAll { nowMs - it.second > DEDUPE_MS }
            if (recent.any { it.first == sig }) return
            recent.add(Pair(sig, nowMs))
            val slot = Slots.index(nowMs)
            if (origin != null) bump("o_${origin.id}_$slot")
            if (dest != null) bump("d_${dest.id}_$slot")
            save(c)
        }
    }

    // ---- scores (0..3, higher = more likely to get a ride soon) -------------------------------

    fun allScores(c: Context, slot: Int): Map<String, Double> = synchronized(lock) {
        ensure(c)
        var total = 0
        for (p in Places.ALL) total += count("o_${p.id}_$slot")
        val out = HashMap<String, Double>()
        for (p in Places.ALL) {
            val prior = Places.prior(p, slot).toDouble()
            if (total < MIN_TOTAL) {
                out[p.id] = prior
                continue
            }
            val n = count("o_${p.id}_$slot")
            val ratio = n.toDouble() / total * Places.ALL.size
            val obs = when {
                ratio < 0.3 -> 0.0
                ratio < 0.8 -> 1.0
                ratio < 1.8 -> 2.0
                else -> 3.0
            }
            val w = n / (n + K)
            out[p.id] = prior * (1.0 - w) + obs * w
        }
        out
    }

    fun statusLine(c: Context): String = synchronized(lock) {
        ensure(c)
        val up = if (pending.isEmpty()) "nothing waiting to upload" else "${pending.size} counters waiting to upload"
        val down = if (lastDown > 0L) "shared data from ${Ui.timeText(lastDown)}" else "no shared data downloaded yet"
        "$down; $up"
    }

    // ---- sync ---------------------------------------------------------------------------------

    /** Quiet background sync: only does anything when an upload or download is due. */
    fun syncIfDue(c: Context) {
        sync(c, false, null)
    }

    fun syncNow(c: Context, done: (String) -> Unit) {
        sync(c, true, done)
    }

    private fun sync(c: Context, force: Boolean, done: ((String) -> Unit)?) {
        val app = c.applicationContext
        if (!Auth.isActive(app)) {
            if (done != null) done("Sign in first")
            return
        }
        io.execute {
            val msg = try {
                doSync(app, force)
            } catch (e: Exception) {
                "No connection"
            }
            if (done != null) ui.post { done(msg) }
        }
    }

    private fun doSync(c: Context, force: Boolean): String {
        val now = System.currentTimeMillis()
        val share = Prefs.shareStats(c)
        var needUp = false
        var needDown = false
        synchronized(lock) {
            ensure(c)
            val pendingTotal = pending.values.sum()
            needUp = share && pending.isNotEmpty() &&
                (force || now - lastUp > UP_EVERY_MS || pendingTotal >= UP_AT_PENDING)
            needDown = force || now - lastDown > DOWN_EVERY_MS
        }
        if (!needUp && !needDown) return "Up to date"
        if (!force) {
            if (now - lastTry < 10 * 60_000L) return "Up to date"   // don't hammer when offline
            lastTry = now
        }
        val token = Auth.freshIdToken(c) ?: return "Couldn't reach the server"

        val parts = ArrayList<String>()
        if (needUp) {
            val snap = synchronized(lock) { HashMap(pending) }
            if (upload(snap, token)) {
                synchronized(lock) {
                    for ((k, v) in snap) {
                        base[k] = (base[k] ?: 0) + v
                        val left = (pending[k] ?: 0) - v
                        if (left <= 0) pending.remove(k) else pending[k] = left
                    }
                    lastUp = now
                    save(c)
                }
                parts.add("uploaded ${snap.size}")
            } else {
                parts.add("upload failed")
            }
        }
        if (needDown) {
            val m = download(token)
            if (m != null) {
                synchronized(lock) {
                    base.clear()
                    base.putAll(m)
                    lastDown = now
                    save(c)
                }
                parts.add("downloaded ${m.size}")
            } else {
                parts.add("download failed (owner: create shared/stats and publish the rules)")
            }
        }
        return parts.joinToString(", ").replaceFirstChar { it.uppercase() }
    }

    private fun docPath() = "projects/${Auth.PROJECT_ID}/databases/(default)/documents/shared/stats"

    private fun upload(snap: Map<String, Int>, token: String): Boolean {
        val keys = ArrayList(snap.keys)
        var i = 0
        while (i < keys.size) {
            val chunk = keys.subList(i, minOf(i + 100, keys.size))
            val transforms = JSONArray()
            for (k in chunk) {
                transforms.put(
                    JSONObject()
                        .put("fieldPath", k)
                        .put("increment", JSONObject().put("integerValue", (snap[k] ?: 0).toString()))
                )
            }
            val write = JSONObject()
                .put("update", JSONObject().put("name", docPath()))
                .put("updateMask", JSONObject().put("fieldPaths", JSONArray()))
                .put("updateTransforms", transforms)
            val body = JSONObject().put("writes", JSONArray().put(write)).toString()
            val r = Auth.http(
                "POST",
                "https://firestore.googleapis.com/v1/projects/${Auth.PROJECT_ID}/databases/(default)/documents:commit",
                body, "application/json", token
            )
            if (r.code != 200) return false
            i += 100
        }
        return true
    }

    private fun download(token: String): Map<String, Int>? {
        val r = Auth.http(
            "GET",
            "https://firestore.googleapis.com/v1/projects/${Auth.PROJECT_ID}/databases/(default)/documents/shared/stats",
            null, "application/json", token
        )
        if (r.code != 200) return null
        val fields = JSONObject(r.body).optJSONObject("fields") ?: return HashMap()
        val out = HashMap<String, Int>()
        val it = fields.keys()
        while (it.hasNext()) {
            val k = it.next()
            val v = fields.optJSONObject(k)?.optString("integerValue", "") ?: ""
            val n = v.toLongOrNull() ?: continue
            if (n > 0) out[k] = n.coerceAtMost(1_000_000L).toInt()
        }
        return out
    }
}
