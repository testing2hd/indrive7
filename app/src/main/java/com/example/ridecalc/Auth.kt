package com.example.ridecalc

import android.content.Context
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.Executors

/**
 * Login with Firebase email/password through Firebase's plain web API (no SDK).
 *
 * Access = a Firebase account AND a document drivers/{uid} in Firestore (optionally with a
 * boolean field "active" = false to suspend). The owner adds/removes drivers from their web app.
 *
 * Offline: after one successful sign-in the app works with no internet. Whenever the app is opened
 * online it re-checks; if the account was deleted/disabled or the drivers/{uid} document is gone,
 * the session is wiped. A failed network call never logs anyone out.
 */
object Auth {
    // Web API keys are public by design; access is enforced by Firebase rules, not by hiding this.
    private const val API_KEY = "AIzaSyDIQCYhbvqvwMqVKlMFHzCQbAF75crHaTM"
    const val PROJECT_ID = "indrive-a1ba9"

    /** After this many days without a successful online check the app asks for one. 0 = never. */
    const val OFFLINE_GRACE_DAYS = 30
    private const val RECHECK_MS = 10 * 60 * 1000L

    private const val FILE = "ridecalc_auth"
    private const val DAY_MS = 24L * 60 * 60 * 1000

    enum class Outcome { OK, REJECTED, NETWORK }

    private enum class Allow { YES, NO, UNKNOWN }

    private val io = Executors.newSingleThreadExecutor()
    private val ui = Handler(Looper.getMainLooper())

    @Volatile
    private var lastAttempt = 0L

    /** HTTP status of the last drivers/{uid} lookup, used only to explain a refusal. */
    @Volatile
    private var lastAllowCode = 0

    private fun sp(c: Context) = c.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    // ---- state --------------------------------------------------------------------------------

    fun hasSession(c: Context): Boolean = !sp(c).getString("refresh", "").isNullOrEmpty()

    /** Signed in and verified recently enough to use the app. */
    fun isActive(c: Context): Boolean {
        if (!hasSession(c)) return false
        if (OFFLINE_GRACE_DAYS <= 0) return true
        return System.currentTimeMillis() - sp(c).getLong("verified", 0L) <= OFFLINE_GRACE_DAYS * DAY_MS
    }

    fun email(c: Context): String = sp(c).getString("email", "") ?: ""
    fun lastVerified(c: Context): Long = sp(c).getLong("verified", 0L)

    fun dueForCheck(): Boolean = System.currentTimeMillis() - lastAttempt > RECHECK_MS

    fun logout(c: Context) {
        sp(c).edit().clear().apply()
    }

    private fun save(c: Context, uid: String, email: String?, refresh: String) {
        val e = sp(c).edit()
            .putString("uid", uid)
            .putString("refresh", refresh)
            .putLong("verified", System.currentTimeMillis())
        if (email != null) e.putString("email", email)
        e.apply()
    }

    // ---- http ---------------------------------------------------------------------------------

    internal class Resp(val code: Int, val body: String)

    internal fun http(
        method: String, url: String, body: String?, contentType: String, bearer: String?
    ): Resp {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.requestMethod = method
            conn.connectTimeout = 10_000
            conn.readTimeout = 10_000
            if (bearer != null) conn.setRequestProperty("Authorization", "Bearer $bearer")
            if (body != null) {
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", contentType)
                conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() } ?: ""
            return Resp(code, text)
        } finally {
            conn.disconnect()
        }
    }

    private fun errorMessage(body: String): String =
        try {
            JSONObject(body).optJSONObject("error")?.optString("message") ?: ""
        } catch (e: Exception) {
            ""
        }

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

    private fun checkAllowlist(uid: String, idToken: String): Allow {
        val url = "https://firestore.googleapis.com/v1/projects/$PROJECT_ID" +
            "/databases/(default)/documents/drivers/${enc(uid)}"
        val r = http("GET", url, null, "application/json", idToken)
        lastAllowCode = r.code
        return when (r.code) {
            200 -> {
                val active = try {
                    JSONObject(r.body).optJSONObject("fields")
                        ?.optJSONObject("active")?.opt("booleanValue")
                } catch (e: Exception) {
                    null
                }
                if (active == false) Allow.NO else Allow.YES
            }
            404, 403 -> Allow.NO
            else -> Allow.UNKNOWN
        }
    }

    // ---- sign in ------------------------------------------------------------------------------

    class SignInResult(val ok: Boolean, val message: String?)

    fun signIn(c: Context, email: String, password: String, done: (SignInResult) -> Unit) {
        val app = c.applicationContext
        io.execute {
            val result = try {
                doSignIn(app, email, password)
            } catch (e: Exception) {
                SignInResult(false, "No internet. The first sign-in needs a connection.")
            }
            ui.post { done(result) }
        }
    }

    private fun doSignIn(c: Context, email: String, password: String): SignInResult {
        val body = JSONObject()
            .put("email", email)
            .put("password", password)
            .put("returnSecureToken", true)
            .toString()
        val r = http(
            "POST",
            "https://identitytoolkit.googleapis.com/v1/accounts:signInWithPassword?key=$API_KEY",
            body, "application/json", null
        )
        if (r.code != 200) {
            val m = errorMessage(r.body)
            val text = when {
                m.startsWith("EMAIL_NOT_FOUND") || m.startsWith("INVALID_PASSWORD") ||
                    m.startsWith("INVALID_LOGIN_CREDENTIALS") || m.startsWith("INVALID_EMAIL") ->
                    "Wrong email or password."
                m.startsWith("USER_DISABLED") -> "This account is disabled."
                m.startsWith("TOO_MANY_ATTEMPTS") -> "Too many attempts. Try again later."
                else -> "Sign-in failed" + (if (m.isNotEmpty()) " ($m)" else " (${r.code})")
            }
            return SignInResult(false, text)
        }
        val j = JSONObject(r.body)
        val idToken = j.getString("idToken")
        val refresh = j.getString("refreshToken")
        val uid = j.getString("localId")
        return when (checkAllowlist(uid, idToken)) {
            Allow.YES -> {
                save(c, uid, email, refresh)
                SignInResult(true, null)
            }
            Allow.NO -> SignInResult(
                false,
                if (lastAllowCode == 403) {
                    "Firestore refused access (403). Owner: create the Firestore database and publish the rules."
                } else {
                    "Not approved: Firestore has no document drivers/$uid (or active is false). " +
                        "Owner: the document ID must be exactly this UID."
                }
            )
            Allow.UNKNOWN -> SignInResult(false, "Couldn't confirm access. Try again.")
        }
    }

    // ---- re-check when the app is opened online -----------------------------------------------

    /**
     * REJECTED = account deleted/disabled or removed from the drivers list (session is wiped).
     * NETWORK = couldn't tell; nothing changes.
     */
    fun verify(c: Context, done: (Outcome) -> Unit) {
        val app = c.applicationContext
        lastAttempt = System.currentTimeMillis()
        io.execute {
            val out = try {
                doVerify(app)
            } catch (e: Exception) {
                Outcome.NETWORK
            }
            ui.post { done(out) }
        }
    }

    private fun doVerify(c: Context): Outcome {
        val refresh = sp(c).getString("refresh", "") ?: ""
        if (refresh.isEmpty()) return Outcome.REJECTED
        val r = http(
            "POST", "https://securetoken.googleapis.com/v1/token?key=$API_KEY",
            "grant_type=refresh_token&refresh_token=${enc(refresh)}",
            "application/x-www-form-urlencoded", null
        )
        if (r.code != 200) {
            val m = errorMessage(r.body)
            val gone = m.startsWith("USER_NOT_FOUND") || m.startsWith("USER_DISABLED") ||
                m.startsWith("TOKEN_EXPIRED") || m.startsWith("INVALID_REFRESH_TOKEN")
            if (r.code == 400 && gone) {
                logout(c)
                return Outcome.REJECTED
            }
            return Outcome.NETWORK
        }
        val j = JSONObject(r.body)
        val idToken = j.getString("id_token")
        val uid = j.getString("user_id")
        val newRefresh = j.optString("refresh_token", refresh).ifEmpty { refresh }
        return when (checkAllowlist(uid, idToken)) {
            Allow.YES -> {
                // Don't resurrect a session the user signed out of while this check was running.
                if (sp(c).getString("refresh", "") == refresh) save(c, uid, null, newRefresh)
                Outcome.OK
            }
            Allow.NO -> {
                logout(c)
                Outcome.REJECTED
            }
            Allow.UNKNOWN -> Outcome.NETWORK
        }
    }

    /**
     * A fresh Firestore token for background data sync (call on a worker thread). Never touches
     * the "verified" time, so syncing can't extend the offline grace period.
     */
    internal fun freshIdToken(c: Context): String? {
        val refresh = sp(c).getString("refresh", "") ?: ""
        if (refresh.isEmpty()) return null
        val r = http(
            "POST", "https://securetoken.googleapis.com/v1/token?key=$API_KEY",
            "grant_type=refresh_token&refresh_token=${enc(refresh)}",
            "application/x-www-form-urlencoded", null
        )
        if (r.code != 200) return null
        val j = JSONObject(r.body)
        val idToken = j.getString("id_token")
        val newRefresh = j.optString("refresh_token", refresh).ifEmpty { refresh }
        if (newRefresh != refresh && sp(c).getString("refresh", "") == refresh) {
            sp(c).edit().putString("refresh", newRefresh).apply()
        }
        return idToken
    }
}
