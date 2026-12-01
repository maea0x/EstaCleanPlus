package com.esta.clean.health

import android.app.ActivityManager
import android.app.admin.DevicePolicyManager
import android.content.Context
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.Settings

/**
 * قراءات النظام الفعلية: بطارية، تخزين، ذاكرة، أمان.
 * منقولة من مشروع Phone Doctor — مشتركة بين واجهة Compose (فحص سريع) وMonitorWorker.
 *
 * إذا لم يوفر الجهاز قراءة معينة فسيعود null بدل اختلاق قيمة.
 */
object Collector {

    private const val SUSPICIOUS_PERMISSION = "android.permission.REQUEST_INSTALL_PACKAGES"

    /** أنماط أسماء حزم مثبّتات مجهولة معروفة (فحص بدون QUERY_ALL_PACKAGES). */
    private val suspiciousPatterns = listOf(
        "com.example.installer",
        "com.unknown.installer",
        "com.sideload.app",
        "com.unknown.apkinstaller"
    )

    fun battery(ctx: Context): Map<String, Any?> {
        val i = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = i?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = i?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val temp = i?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE) ?: Int.MIN_VALUE
        val voltage = i?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1) ?: -1
        val status = i?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val health = when (i?.getIntExtra(BatteryManager.EXTRA_HEALTH, -1)) {
            BatteryManager.BATTERY_HEALTH_GOOD -> "good"
            BatteryManager.BATTERY_HEALTH_OVERHEAT -> "overheat"
            BatteryManager.BATTERY_HEALTH_DEAD -> "dead"
            BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> "over_voltage"
            BatteryManager.BATTERY_HEALTH_COLD -> "cold"
            BatteryManager.BATTERY_HEALTH_UNSPECIFIED_FAILURE -> "failure"
            else -> "unknown"
        }
        return mapOf(
            "level" to (if (level >= 0 && scale > 0) (level * 100 / scale).coerceIn(0, 100) else 0),
            "charging" to (status == BatteryManager.BATTERY_STATUS_CHARGING ||
                status == BatteryManager.BATTERY_STATUS_FULL),
            "tempC" to (if (temp == Int.MIN_VALUE) null else temp / 10.0),
            "voltageMv" to (if (voltage < 0) null else voltage),
            "health" to health
        )
    }

    fun storage(): Map<String, Any> {
        val st = StatFs(Environment.getDataDirectory().path)
        return mapOf("total" to st.totalBytes, "free" to st.availableBytes)
    }

    fun memory(ctx: Context): Map<String, Any> {
        val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val mi = ActivityManager.MemoryInfo()
        am.getMemoryInfo(mi)
        return mapOf("total" to mi.totalMem, "avail" to mi.availMem, "low" to mi.lowMemory)
    }

    /** لقطة كاملة للجهاز في لحظة واحدة (تُستخدم للفحص السريع والمراقبة الخلفية). */
    fun snapshot(ctx: Context): DeviceSnapshot {
        val b = battery(ctx)
        val s = storage()
        val m = memory(ctx)
        return DeviceSnapshot(
            time = System.currentTimeMillis(),
            level = (b["level"] as Int),
            charging = b["charging"] == true,
            tempC = b["tempC"] as Double?,
            health = b["health"] as String?,
            voltageMv = b["voltageMv"] as Int?,
            storageTotal = s["total"] as Long,
            storageFree = s["free"] as Long,
            memTotal = m["total"] as Long,
            memAvail = m["avail"] as Long,
            memLow = m["low"] as Boolean
        )
    }

    fun label(ctx: Context, pkg: String): String = try {
        val pm = ctx.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    } catch (e: Exception) { pkg }

    private fun appRef(ctx: Context, pkg: String): Map<String, String> =
        mapOf("pkg" to pkg, "label" to label(ctx, pkg))

    private fun installedPackages(ctx: Context): List<PackageInfo> {
        return try {
            if (Build.VERSION.SDK_INT >= 33)
                ctx.packageManager.getInstalledPackages(
                    PackageManager.PackageInfoFlags.of(PackageManager.GET_PERMISSIONS.toLong()))
            else
                @Suppress("DEPRECATION") ctx.packageManager.getInstalledPackages(PackageManager.GET_PERMISSIONS)
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun isSystem(pi: PackageInfo): Boolean =
        ((pi.applicationInfo?.flags ?: 0) and ApplicationInfo.FLAG_SYSTEM) != 0

    /** خدمات وصولية غير معروفة تُستثنى من التحذير. */
    fun benignA11y(pkg: String): Boolean =
        pkg.startsWith("com.google.android.marvin") ||
            pkg.startsWith("com.google.android.accessibility") ||
            pkg.startsWith("com.android.") ||
            pkg.startsWith("com.samsung.android.accessibility")

    fun benignAdmin(pkg: String): Boolean =
        pkg == "com.google.android.gms" || pkg.startsWith("com.android.")

    fun accessibilityPkgs(ctx: Context): List<String> =
        (Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: "")
            .split(":").filter { it.contains("/") }.map { it.substringBefore("/") }.distinct()

    fun adminPkgs(ctx: Context): List<String> {
        val dpm = ctx.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
        return (dpm.activeAdmins ?: emptyList()).map { it.packageName }.distinct()
    }

    /** تطبيقات غير نظامية تطلب صلاحية تثبيت الحزم. */
    fun installerPkgs(ctx: Context): List<String> {
        return installedPackages(ctx)
            .filter { pi ->
                !isSystem(pi) &&
                    (pi.requestedPermissions ?: emptyArray())
                        .contains(SUSPICIOUS_PERMISSION)
            }
            .map { it.packageName }
    }

    fun suspiciousPatternPkgs(ctx: Context): List<String> {
        val pm = ctx.packageManager
        val found = mutableListOf<String>()
        for (pattern in suspiciousPatterns) {
            try {
                pm.getPackageInfo(pattern, 0)
                found.add(pattern)
            } catch (e: PackageManager.NameNotFoundException) {
                // ليس مثبتًا - تجاوز
            }
        }
        return found
    }

    fun security(ctx: Context): Map<String, Any?> {
        val cr = ctx.contentResolver
        return mapOf(
            "adb" to (Settings.Global.getInt(cr, Settings.Global.ADB_ENABLED, 0) == 1),
            "dev" to (Settings.Global.getInt(cr, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) == 1),
            "patch" to (if (Build.VERSION.SDK_INT >= 23) Build.VERSION.SECURITY_PATCH else null),
            "accessibility" to accessibilityPkgs(ctx).map { appRef(ctx, it) },
            "admins" to adminPkgs(ctx).map { appRef(ctx, it) },
            "installers" to installerPkgs(ctx).map { appRef(ctx, it) },
            "suspiciousPatterns" to suspiciousPatternPkgs(ctx).map { appRef(ctx, it) }
        )
    }
}
