package com.example.service

import android.content.Context

/**
 * Synchronous persistence helper tracking whether the user wants the VPN tunnel or
 * background monitor service to stay running. Used by [V2FailoverVpnService] and
 * [FailoverMonitorService] to safely survive task removal ("Clear all" in recents)
 * and OS START_STICKY restarts (where onStartCommand receives a null Intent), while
 * still honoring explicit user Stop / Revoke actions.
 */
object ServiceKeepAlivePrefs {
    private const val PREFS_NAME = "v2failover_service_keepalive"
    private const val KEY_VPN_DESIRED = "vpn_desired_running"
    private const val KEY_MONITOR_DESIRED = "monitor_desired_running"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun isVpnDesiredRunning(context: Context): Boolean =
        prefs(context).getBoolean(KEY_VPN_DESIRED, false)

    fun setVpnDesiredRunning(context: Context, running: Boolean) {
        prefs(context).edit().putBoolean(KEY_VPN_DESIRED, running).commit()
    }

    fun isMonitorDesiredRunning(context: Context): Boolean =
        prefs(context).getBoolean(KEY_MONITOR_DESIRED, false)

    fun setMonitorDesiredRunning(context: Context, running: Boolean) {
        prefs(context).edit().putBoolean(KEY_MONITOR_DESIRED, running).commit()
    }
}
