package com.esta.clean.health

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import androidx.annotation.StringRes
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.esta.clean.R
import kotlinx.coroutines.Dispatchers
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * المراقبة الخلفية للجهاز (منقولة من Phone Doctor ودمجت مع تنبيهات التنظيف):
 * عينة كل ساعة عبر WorkManager، ثم تشخيص وإشعارات عند تجاوز الحدود.
 */

object MonitorStore {
    private const val P = "pd_monitor"
    fun prefs(ctx: Context): SharedPreferences = ctx.getSharedPreferences(P, Context.MODE_PRIVATE)

    fun snapshotToJson(s: DeviceSnapshot): JSONObject = JSONObject().apply {
        put("tMs", s.time)
        put("level", s.level)
        put("charging", s.charging)
        put("tempC", s.tempC ?: JSONObject.NULL)
        put("health", s.health ?: "unknown")
        put("voltageMv", s.voltageMv ?: JSONObject.NULL)
        put("storageTotal", s.storageTotal)
        put("storageFree", s.storageFree)
        put("memTotal", s.memTotal)
        put("memAvail", s.memAvail)
        put("memLow", s.memLow)
    }

    private fun jsonToSnapshot(o: JSONObject): DeviceSnapshot = DeviceSnapshot(
        time = o.getLong("tMs"),
        level = o.getInt("level"),
        charging = o.getBoolean("charging"),
        tempC = if (o.isNull("tempC")) null else o.getDouble("tempC"),
        health = o.optString("health", "unknown"),
        voltageMv = if (o.isNull("voltageMv")) null else o.getInt("voltageMv"),
        storageTotal = o.getLong("storageTotal"),
        storageFree = o.getLong("storageFree"),
        memTotal = o.getLong("memTotal"),
        memAvail = o.getLong("memAvail"),
        memLow = o.getBoolean("memLow")
    )

    @Synchronized
    fun append(ctx: Context, s: DeviceSnapshot) {
        val arr = JSONArray(prefs(ctx).getString("samples", "[]"))
        arr.put(snapshotToJson(s))
        val out = if (arr.length() > 300) {
            JSONArray().also { n -> for (i in arr.length() - 300 until arr.length()) n.put(arr.get(i)) }
        } else arr
        prefs(ctx).edit().putString("samples", out.toString()).apply()
    }

    /** نسخة كاملة من السجل (بدون تفريغه) — للتحليل المحلي. */
    @Synchronized
    fun samples(ctx: Context): List<DeviceSnapshot> {
        val arr = JSONArray(prefs(ctx).getString("samples", "[]"))
        val out = ArrayList<DeviceSnapshot>(arr.length())
        for (i in 0 until arr.length()) out.add(jsonToSnapshot(arr.getJSONObject(i)))
        return out
    }

    /** إرجاع السجل وتفريغه — للعرض داخل صفحة المراقبة في وحدة Flutter. */
    @Synchronized
    fun drain(ctx: Context): List<Map<String, Any?>> {
        val arr = JSONArray(prefs(ctx).getString("samples", "[]"))
        prefs(ctx).edit().putString("samples", "[]").apply()
        val out = ArrayList<Map<String, Any?>>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            out.add(mapOf(
                "tMs" to o.getLong("tMs"),
                "level" to o.getInt("level"),
                "charging" to o.getBoolean("charging"),
                "tempC" to (if (o.isNull("tempC")) null else o.getDouble("tempC")),
                "health" to o.optString("health", "unknown"),
                "voltageMv" to (if (o.isNull("voltageMv")) null else o.getInt("voltageMv")),
                "storageTotal" to o.getLong("storageTotal"),
                "storageFree" to o.getLong("storageFree"),
                "memTotal" to o.getLong("memTotal"),
                "memAvail" to o.getLong("memAvail"),
                "memLow" to o.getBoolean("memLow")
            ))
        }
        return out
    }

    fun tempLimit(ctx: Context): Double = prefs(ctx).getFloat("temp_limit", -1f).toDouble().takeIf { it > 0 }
    fun rateLimit(ctx: Context): Double = prefs(ctx).getFloat("rate_limit", -1f).toDouble().takeIf { it > 0 }
    fun setThresholds(ctx: Context, temp: Double, rate: Double) {
        prefs(ctx).edit().putFloat("temp_limit", temp.toFloat()).putFloat("rate_limit", rate.toFloat()).apply()
    }
}

object Alerts {
    const val CH = "pd_alerts"
    private const val COOLDOWN_MS = 3L * 3600L * 1000L

    /** يعيد false إذا لم يُرسَل (إذن مرفوض أو ضمن فترة تهدئة). */
    fun notify(ctx: Context, key: String, @StringRes titleRes: Int, text: String): Boolean {
        if (Build.VERSION.SDK_INT >= 33 &&
            ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return false
        val prefs = MonitorStore.prefs(ctx)
        val now = System.currentTimeMillis()
        if (now - prefs.getLong("cd_$key", 0L) < COOLDOWN_MS) return false

        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(CH, ctx.getString(R.string.monitor_channel), NotificationManager.IMPORTANCE_HIGH))
        val b = Notification.Builder(ctx, CH)
        b.setSmallIcon(android.R.drawable.stat_sys_warning)
            .setContentTitle(ctx.getString(titleRes))
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setAutoCancel(true)
        // النقر يفتح التطبيق
        val launch = ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)
        if (launch != null) {
            b.setContentIntent(android.app.PendingIntent.getActivity(
                ctx, 0, launch, android.app.PendingIntent.FLAG_IMMUTABLE))
        }
        nm.notify(Math.abs(key.hashCode()), b.build())
        prefs.edit().putLong("cd_$key", now).apply()
        return true
    }
}

class MonitorWorker(c: Context, p: WorkerParameters) : CoroutineWorker(c, p) {

    override suspend fun doWork(): Result {
        val ctx = applicationContext
        val cur = Collector.snapshot(ctx)
        MonitorStore.append(ctx, cur)
        val history = MonitorStore.samples(ctx).dropLast(1)

        // حدود مخصصة من المستخدم، وإلا حدود خط الأساس، وإلا القيم الافتراضية.
        val def = Baseline.thresholds(history)
        val tempLimit = MonitorStore.tempLimit(ctx) ?: def.first
        val rateLimit = MonitorStore.rateLimit(ctx) ?: def.second

        val temp = cur.tempC
        if (temp != null && temp >= tempLimit) {
            Alerts.notify(ctx, "temp", R.string.alert_temp_title,
                ctx.getString(R.string.alert_temp_body, DiagnosisEngine.fmt1(temp)))
        }
        val rate = DiagnosisEngine.drainRatePerHour(cur, history)
        if (rate != null && !cur.charging && rate >= rateLimit) {
            Alerts.notify(ctx, "drain", R.string.alert_drain_title,
                ctx.getString(R.string.alert_drain_body, DiagnosisEngine.fmt0(rate)))
        }
        val badHealth = cur.health in setOf("dead", "overheat", "over_voltage", "failure")
        if (badHealth) {
            Alerts.notify(ctx, "health", R.string.alert_health_title,
                ctx.getString(R.string.alert_health_body, ctx.getString(BatteryHealth.wordRes(cur.health))))
        }
        if (cur.storageFreePct < 10) {
            Alerts.notify(ctx, "low_storage", R.string.alert_storage_title,
                ctx.getString(R.string.alert_storage_body, DiagnosisEngine.fmt1(cur.storageFreePct)))
        }

        return Result.success()
    }
}

/** جدولة المراقبة (يُستخدم من واجهة Compose ومن قناة Flutter). */
object Monitor {
    private const val WORK = "pd_monitor"
    private const val WORK_INITIAL = "pd_monitor_initial"

    fun start(ctx: Context) {
        val wm = WorkManager.getInstance(ctx)
        wm.enqueueUniquePeriodicWork(
            WORK, ExistingPeriodicWorkPolicy.UPDATE,
            PeriodicWorkRequestBuilder<MonitorWorker>(1, TimeUnit.HOURS).build())
        wm.enqueueUniqueWork(
            WORK_INITIAL, ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<MonitorWorker>().build())
        MonitorStore.prefs(ctx).edit().putBoolean("on", true).apply()
    }

    fun stop(ctx: Context) {
        WorkManager.getInstance(ctx).cancelUniqueWork(WORK)
        MonitorStore.prefs(ctx).edit().putBoolean("on", false).apply()
    }

    fun isOn(ctx: Context): Boolean = MonitorStore.prefs(ctx).getBoolean("on", false)
}
