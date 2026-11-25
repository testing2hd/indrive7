package com.example.ridecalc

import android.content.Context
import android.content.SharedPreferences

object Prefs {
    const val DELETE_OFF = 0
    const val DELETE_DRY_RUN = 1
    const val DELETE_ON = 2

    const val PRESET_SIMPLE = 0
    const val PRESET_DETAILED = 1
    const val PRESET_CUSTOM = 2

    // Custom toggle keys
    const val T_OFFERS = "t_offers"
    const val T_DISTANCES = "t_distances"
    const val T_FUEL = "t_fuel"
    const val T_HOUR = "t_hour"
    const val T_TARGET = "t_target"
    const val T_NOTE = "t_note"

    private const val FILE = "ridecalc"

    private fun sp(c: Context): SharedPreferences =
        c.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    private fun getD(c: Context, key: String, def: Double): Double =
        sp(c).getFloat(key, def.toFloat()).toDouble()

    private fun putD(c: Context, key: String, v: Double) {
        sp(c).edit().putFloat(key, v.toFloat()).apply()
    }

    // ---- vehicle and fuel ---------------------------------------------------------------------

    /** 0 = bike (default), 1 = car */
    fun vehicle(c: Context): Int = sp(c).getInt("vehicle", 0)
    fun setVehicle(c: Context, v: Int) {
        sp(c).edit().putInt("vehicle", v).apply()
    }

    /** 0 means "not set yet". Nothing is guessed. */
    fun kmPerLitre(c: Context, vehicle: Int): Double = getD(c, "kmpl_$vehicle", 0.0)
    fun setKmPerLitre(c: Context, vehicle: Int, v: Double) = putD(c, "kmpl_$vehicle", maxOf(0.0, v))

    fun wear(c: Context, vehicle: Int): Double = getD(c, "wear_$vehicle", 0.0)
    fun setWear(c: Context, vehicle: Int, v: Double) = putD(c, "wear_$vehicle", maxOf(0.0, v))

    fun petrolPrice(c: Context): Double = getD(c, "petrol_price", 0.0)
    fun petrolUpdatedAt(c: Context): Long = sp(c).getLong("petrol_updated", 0L)
    fun setPetrolPrice(c: Context, v: Double) {
        val clean = maxOf(0.0, v)
        if (clean.toFloat().toDouble() != petrolPrice(c)) {
            sp(c).edit()
                .putFloat("petrol_price", clean.toFloat())
                .putLong("petrol_updated", System.currentTimeMillis())
                .apply()
        }
    }

    // ---- target and commission ----------------------------------------------------------------

    fun autoTarget(c: Context): Boolean = sp(c).getBoolean("auto_target", false)
    fun setAutoTarget(c: Context, v: Boolean) {
        sp(c).edit().putBoolean("auto_target", v).apply()
    }

    fun manualTarget(c: Context): Double = getD(c, "manual_target", 25.0)
    fun setManualTarget(c: Context, v: Double) = putD(c, "manual_target", maxOf(0.0, v))

    fun margin(c: Context): Double = getD(c, "margin", 0.0)
    fun setMargin(c: Context, v: Double) = putD(c, "margin", maxOf(0.0, v))

    fun commissionPct(c: Context): Double = getD(c, "commission_pct", 0.0)
    fun setCommissionPct(c: Context, v: Double) = putD(c, "commission_pct", v.coerceIn(0.0, 99.0))

    fun settings(c: Context): AppSettings {
        val v = vehicle(c)
        return AppSettings(
            vehicle = v,
            kmPerLitre = kmPerLitre(c, v),
            petrolPrice = petrolPrice(c),
            wearPerKm = wear(c, v),
            commissionPct = commissionPct(c),
            autoTarget = autoTarget(c),
            manualTarget = manualTarget(c),
            margin = margin(c)
        )
    }

    // ---- notification detail ------------------------------------------------------------------

    fun preset(c: Context): Int = sp(c).getInt("preset", PRESET_SIMPLE)
    fun setPreset(c: Context, v: Int) {
        sp(c).edit().putInt("preset", v).apply()
    }

    fun toggle(c: Context, key: String): Boolean {
        val default = key == T_OFFERS || key == T_TARGET
        return sp(c).getBoolean(key, default)
    }

    fun setToggle(c: Context, key: String, v: Boolean) {
        sp(c).edit().putBoolean(key, v).apply()
    }

    fun notifOptions(c: Context): NotifOptions = when (preset(c)) {
        PRESET_DETAILED -> NotifOptions.DETAILED
        PRESET_CUSTOM -> NotifOptions(
            offers = toggle(c, T_OFFERS),
            distances = toggle(c, T_DISTANCES),
            fuelNet = toggle(c, T_FUEL),
            perHour = toggle(c, T_HOUR),
            target = toggle(c, T_TARGET),
            footnote = toggle(c, T_NOTE)
        )
        else -> NotifOptions.SIMPLE
    }

    // ---- notification style -------------------------------------------------------------------

    const val BANNER_MERGED = 0     // one notification: idle -> result -> idle
    const val BANNER_SEPARATE = 1   // result is its own alert; the status one stays small

    fun bannerMode(c: Context): Int = sp(c).getInt("banner_mode", BANNER_MERGED)
    fun setBannerMode(c: Context, v: Int) {
        sp(c).edit().putInt("banner_mode", v).apply()
    }

    // ---- take / skip suggestion and shared place stats ----------------------------------------

    fun suggest(c: Context): Boolean = sp(c).getBoolean("suggest", true)
    fun setSuggest(c: Context, v: Boolean) {
        sp(c).edit().putBoolean("suggest", v).apply()
    }

    fun shareStats(c: Context): Boolean = sp(c).getBoolean("share_stats", true)
    fun setShareStats(c: Context, v: Boolean) {
        sp(c).edit().putBoolean("share_stats", v).apply()
    }

    // ---- screenshot deletion ------------------------------------------------------------------

    /** Default is dry run: records which file it would delete, deletes nothing. */
    fun deleteMode(c: Context): Int = sp(c).getInt("delete_mode", DELETE_DRY_RUN)
    fun saveDeleteMode(c: Context, mode: Int) {
        sp(c).edit().putInt("delete_mode", mode).apply()
    }
}
