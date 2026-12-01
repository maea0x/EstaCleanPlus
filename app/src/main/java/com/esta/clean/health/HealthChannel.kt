package com.esta.clean.health

import android.app.AppOpsManager
import android.app.usage.NetworkStats
import android.app.usage.NetworkStatsManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.os.Process
import android.provider.Settings
import io.flutter.plugin.common.MethodCall
import io.flutter.plugin.common.MethodChannel

/**
 * قناة Flutter ‏"phone_doctor/health" — نفس القناة والأساليب في مشروع Phone Doctor
 * الأصلي، لذلك وحدة Flutter للتشخيص تعمل كما هي داخل EstaClean+.
 *
 * تُسجَّل هذه المعالجات في DiagnosticsActivity عند إنشاء محرك Flutter.
 */
object HealthChannel {

    const val NAME = "phone_doctor/health"

    fun handle(call: MethodCall, result: MethodChannel.Result, ctx: Context) {
        try {
            when (call.method) {
                "getBattery" -> result.success(Collector.battery(ctx))
                "getStorage" -> result.success(Collector.storage())
                "getMemory" -> result.success(Collector.memory(ctx))
                "getSecurity" -> result.success(Collector.security(ctx))
                "getBatteryAdvanced" -> result.success(batteryAdvanced(ctx))
                "getThermal" -> result.success(thermal(ctx))
                "hasUsageAccess" -> result.success(hasUsageAccess(ctx))
                "openUsageSettings" -> {
                    ctx.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    result.success(null)
                }
                "getUsage" -> result.success(usage(ctx))
                // ---- المراقبة الخلفية ----
                "startMonitoring" -> { Monitor.start(ctx); result.success(null) }
                "stopMonitoring" -> { Monitor.stop(ctx); result.success(null) }
                "isMonitoring" -> result.success(Monitor.isOn(ctx))
                "drainSamples" -> result.success(MonitorStore.drain(ctx))
                "setThresholds" -> {
                    val t = call.argument<Double>("temp") ?: 45.0
                    val r = call.argument<Double>("rate") ?: 20.0
                    MonitorStore.setThresholds(ctx, t, r)
                    result.success(null)
                }
                "testNotification" -> result.success(
                    Alerts.notify(ctx, "test_${System.currentTimeMillis()}",
                        R.string.alert_test_title, ctx.getString(R.string.alert_test_body)))
                else -> result.notImplemented()
            }
        } catch (e: Exception) {
            result.error("HEALTH_ERROR", e.message, null)
        }
    }

    // ---------- بطارية متقدمة ----------
    private fun batteryAdvanced(ctx: Context): Map<String, Any?> {
        val bm = ctx.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        val i = ctx.registerReceiver(null, android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val cycles = i?.getIntExtra("android.os.extra.CYCLE_COUNT", -1) ?: -1
        fun prop(id: Int): Int? = try {
            val v = bm.getIntProperty(id)
            if (v == Int.MIN_VALUE || v == -1) null else v
        } catch (e: Exception) { null }
        val soh = prop(10) // BATTERY_PROPERTY_STATE_OF_HEALTH (Android 14+)
        val plugged = when (i?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) {
            BatteryManager.BATTERY_PLUGGED_AC -> "ac"
            BatteryManager.BATTERY_PLUGGED_USB -> "usb"
            BatteryManager.BATTERY_PLUGGED_WIRELESS -> "wireless"
            else -> "none"
        }
        return mapOf(
            "cycleCount" to (if (cycles > 0) cycles else null),
            "soh" to soh,
            "currentRaw" to prop(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW),
            "plugged" to plugged
        )
    }

    // ---------- حرارة ----------
    private fun thermal(ctx: Context): Map<String, Any?> {
        val pm = ctx.getSystemService(Context.POWER_SERVICE) as PowerManager
        val status: Int? = if (Build.VERSION.SDK_INT >= 29) pm.currentThermalStatus else null
        var headroom: Double? = null
        if (Build.VERSION.SDK_INT >= 30) {
            val h = pm.getThermalHeadroom(10)
            if (!h.isNaN()) headroom = h.toDouble()
        }
        return mapOf("status" to status, "headroom" to headroom)
    }

    // ---------- استخدام التطبيقات (يتطلب صلاحية Usage Access) ----------
    private fun hasUsageAccess(ctx: Context): Boolean {
        val ops = ctx.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = if (Build.VERSION.SDK_INT >= 29)
            ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
        else
            @Suppress("DEPRECATION")
            ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
        return mode == AppOpsManager.MODE_ALLOWED
    }

    private fun usage(ctx: Context): List<Map<String, Any>> {
        val end = System.currentTimeMillis()
        val start = end - 24L * 3600L * 1000L
        val usm = ctx.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val fg = HashMap<String, Long>()
        usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, start, end)?.forEach {
            fg[it.packageName] = (fg[it.packageName] ?: 0L) + it.totalTimeInForeground
        }
        val bytes = HashMap<String, Long>()
        val nsm = ctx.getSystemService(Context.NETWORK_STATS_SERVICE) as NetworkStatsManager
        for (type in listOf(ConnectivityManager.TYPE_WIFI, ConnectivityManager.TYPE_MOBILE)) {
            try {
                val stats = nsm.querySummary(type, null, start, end)
                val b = NetworkStats.Bucket()
                while (stats.hasNextBucket()) {
                    stats.getNextBucket(b)
                    val p = ctx.packageManager.getPackagesForUid(b.uid)?.firstOrNull() ?: continue
                    bytes[p] = (bytes[p] ?: 0L) + b.rxBytes + b.txBytes
                }
                stats.close()
            } catch (e: Exception) { /* بعض الأجهزة لا تدعم الشبكة الخلوية بدون صلاحية إضافية */ }
        }
        return (fg.keys + bytes.keys).distinct()
            .filter { (fg[it] ?: 0L) > 60_000L || (bytes[it] ?: 0L) > 1_048_576L }
            .sortedByDescending { fg[it] ?: 0L }
            .take(15)
            .map {
                mapOf("pkg" to it, "label" to Collector.label(ctx, it),
                    "fgMs" to (fg[it] ?: 0L), "bytes" to (bytes[it] ?: 0L))
            }
    }
}
