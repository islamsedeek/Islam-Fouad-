package com.islamfouad.carlauncher

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.Network
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings

private const val PARKED = 2 * 60_000L
private const val GIVE_UP = 10 * 60_000L

/**
 * Whether the car was started since the last check. Head units either boot or wake from sleep,
 * and some close every app while asleep, so opening the launcher alone proves nothing.
 */
fun isNewTrip(oldBoot: Int, boot: Int, oldSlept: Long, slept: Long, screenOff: Long) =
    boot != oldBoot || slept - oldSlept >= PARKED || screenOff >= PARKED

/** Starts the Quran radio once per trip, when the internet is up. */
class AutoRadio(private val context: Context, private val prefs: SharedPreferences) {
    private val network = context.getSystemService(ConnectivityManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private var offSince = 0L
    private var waitingSince = 0L
    private var waiting = false

    var enabled: Boolean
        get() = prefs.getBoolean("radio_auto", false)
        set(v) {
            prefs.edit().putBoolean("radio_auto", v).apply()
            if (v) remember() else cancel() // turning it on counts from the next trip
        }

    private val screen = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            if (i.action == Intent.ACTION_SCREEN_OFF) offSince = SystemClock.elapsedRealtime() else check()
        }
    }
    private val online = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(n: Network) {
            val waited = SystemClock.elapsedRealtime() - waitingSince
            cancel()
            // A late connection must not cut off something the driver has started meanwhile.
            val busy = waited > 60_000 && context.getSystemService(AudioManager::class.java).isMusicActive
            if (enabled && !busy && !RadioService.on && Stations.station == null) RadioService.toggle(context)
        }
    }

    fun start() {
        context.registerReceiver(screen, IntentFilter(Intent.ACTION_SCREEN_ON).apply { addAction(Intent.ACTION_SCREEN_OFF) })
    }

    fun stop() {
        context.unregisterReceiver(screen)
        cancel()
    }

    fun check() {
        val off = if (offSince == 0L) 0 else SystemClock.elapsedRealtime() - offSince
        offSince = 0
        val new = isNewTrip(prefs.getInt("trip_boot", -1), boot(), prefs.getLong("trip_slept", 0), slept(), off)
        if (!new) return
        remember()
        if (!enabled || waiting || RadioService.on) return
        waiting = true
        waitingSince = SystemClock.elapsedRealtime()
        network.registerDefaultNetworkCallback(online, handler) // answers at once if already connected
        handler.postDelayed({ cancel() }, GIVE_UP)
    }

    private fun boot() = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, 0)

    /** Time spent in deep sleep since the unit booted. */
    private fun slept() = SystemClock.elapsedRealtime() - SystemClock.uptimeMillis()

    private fun remember() =
        prefs.edit().putInt("trip_boot", boot()).putLong("trip_slept", slept()).apply()

    private fun cancel() {
        handler.removeCallbacksAndMessages(null)
        if (waiting) network.unregisterNetworkCallback(online)
        waiting = false
    }
}
