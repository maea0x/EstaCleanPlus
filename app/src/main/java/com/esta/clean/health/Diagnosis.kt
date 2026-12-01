package com.esta.clean.health

import androidx.annotation.StringRes
import com.esta.clean.R
import kotlin.math.max
import kotlin.math.sqrt

/** خطورة النتيجة + خصمها من درجة الصحة (نفس أوزان Phone Doctor). */
enum class Severity(val weight: Int) { OK(0), INFO(3), WARNING(12), CRITICAL(30) }

/**
 * نتيجة قاعدة تشخيصية. النصوص تُحلّ عبر موارد السلاسل (عربي/إنجليزي) عند العرض،
 * لذلك تُخزَّن معرفات الموارد + وسيط واحد اختياري بدل نص جاهز.
 */
data class Finding(
    val severity: Severity,
    @StringRes val titleRes: Int,
    val titleArg: String? = null,
    @StringRes val adviceRes: Int,
    val adviceArg: String? = null,
)

/** انحراف عن خط الأساس (يُنسّق عند العرض). */
enum class AnomalyType { TEMP, DRAIN }
data class Anomaly(val type: AnomalyType, val actual: Double, val usual: Double)

/** لقطة مؤشرات الجهاز في لحظة واحدة. القيم المفقودة = null (لا أصفار صامتة). */
data class DeviceSnapshot(
    val time: Long,              // epoch ms
    val level: Int,              // 0..100
    val charging: Boolean,
    val tempC: Double?,          // null = غير مدعوم على هذا الجهاز
    val health: String?,         // good/overheat/dead/over_voltage/cold/failure/unknown
    val voltageMv: Int?,
    val storageTotal: Long,
    val storageFree: Long,
    val memTotal: Long,
    val memAvail: Long,
    val memLow: Boolean,
) {
    val storageFreePct: Double
        get() = if (storageTotal > 0) storageFree * 100.0 / storageTotal else 0.0
    val memAvailPct: Double
        get() = if (memTotal > 0) memAvail * 100.0 / memTotal else 100.0
}

data class Diagnosis(val score: Int, val findings: List<Finding>)

/** ترجمة كلمات حالة البطارية للعرض. */
object BatteryHealth {
    fun wordRes(key: String?): Int = when (key) {
        "good" -> R.string.bh_good
        "overheat" -> R.string.bh_overheat
        "dead" -> R.string.bh_dead
        "over_voltage" -> R.string.bh_over_voltage
        "cold" -> R.string.bh_cold
        "failure" -> R.string.bh_failure
        else -> R.string.bh_unknown
    }
}

/**
 * محرك قواعد بسيط وشفاف (بدون ذكاء اصطناعي): كل نتيجة لها سبب واضح.
 * منفذ بنفس قواعد وحدة Flutter (phone_doctor/lib/core/diagnosis_engine.dart).
 */
object DiagnosisEngine {

    fun analyze(cur: DeviceSnapshot, history: List<DeviceSnapshot>): Diagnosis {
        val f = mutableListOf<Finding>()
        val temp = cur.tempC
        val hot = temp != null && temp >= 40.0

        if (temp != null && temp >= 45.0) {
            f += Finding(Severity.CRITICAL, R.string.dx_temp_critical, fmt1(temp),
                R.string.dx_temp_critical_advice)
        } else if (hot) {
            f += Finding(Severity.WARNING, R.string.dx_temp_warn, fmt1(temp),
                R.string.dx_temp_warn_advice)
        }

        val h = cur.health
        if (h != null && h != "good" && h != "unknown") {
            val bad = h == "dead" || h == "overheat" || h == "over_voltage" || h == "failure"
            if (bad) f += Finding(Severity.CRITICAL, R.string.dx_health_bad, h, R.string.dx_health_bad_advice)
            else f += Finding(Severity.WARNING, R.string.dx_health_watch, h, R.string.dx_health_watch_advice)
        }

        val sp = cur.storageFreePct
        if (sp < 5) {
            f += Finding(Severity.CRITICAL, R.string.dx_storage_critical, fmt1(sp),
                R.string.dx_storage_critical_advice)
        } else if (sp < 10) {
            f += Finding(Severity.WARNING, R.string.dx_storage_warn, fmt1(sp),
                R.string.dx_storage_warn_advice)
        }

        val lowMem = cur.memLow || cur.memAvailPct < 10
        if (lowMem) {
            f += Finding(Severity.WARNING, R.string.dx_memory_low, null, R.string.dx_memory_low_advice)
        }

        val rate = drainRatePerHour(cur, history)
        if (rate != null && rate > 15) {
            f += Finding(Severity.WARNING, R.string.dx_drain, fmt0(rate), R.string.dx_drain_advice)
        }

        // ربط الأعراض: كل قاعدة تجمع أكثر من مؤشر.
        if (hot && rate != null && rate > 10 && !cur.charging) {
            f += Finding(Severity.CRITICAL, R.string.dx_combo_heat_drain, null, R.string.dx_combo_heat_drain_advice)
        }
        if (sp < 10 && lowMem) {
            f += Finding(Severity.WARNING, R.string.dx_combo_storage_mem, null, R.string.dx_combo_storage_mem_advice)
        }

        for (a in Baseline.anomalies(cur, history)) {
            when (a.type) {
                AnomalyType.TEMP -> f += Finding(Severity.WARNING, R.string.dx_baseline_temp,
                    "${fmt1(a.actual)}|${fmt1(a.usual)}", R.string.dx_baseline_temp_advice)
                AnomalyType.DRAIN -> f += Finding(Severity.WARNING, R.string.dx_baseline_drain,
                    "${fmt0(a.actual)}|${fmt0(a.usual)}", R.string.dx_baseline_drain_advice)
            }
        }

        if (f.isEmpty()) {
            f += Finding(Severity.OK, R.string.dx_all_good, null, R.string.dx_all_good_advice)
        }

        var score = 100
        for (x in f) score -= x.severity.weight
        return Diagnosis(score.coerceIn(0, 100), f)
    }

    /** معدل النزول %/ساعة بين قراءتين غير شاحنتين (فاصل 15 دقيقة إلى 6 ساعات). */
    fun drainRatePerHour(cur: DeviceSnapshot, history: List<DeviceSnapshot>): Double? {
        if (cur.charging) return null
        for (p in history.reversed()) {
            if (p.charging) continue
            val mins = (cur.time - p.time) / 60000.0
            if (mins < 15) continue
            if (mins > 360) return null
            val drop = p.level - cur.level
            if (drop < 0) return null
            return drop * 60 / mins
        }
        return null
    }

    /** "%1$s" مع خانة عشرية واحدة — نفس تنسيق Dart toStringAsFixed(1). */
    fun fmt1(v: Double): String = String.format(java.util.Locale.US, "%.1f", v)
    fun fmt0(v: Double): String = String.format(java.util.Locale.US, "%.0f", v)
}

/** إحصاءات خط الأساس لجهازك: معدل الاستنزاف والحرارة المعتادان. */
data class BaselineStats(
    val samples: Int,
    val meanRate: Double, val stdRate: Double,
    val meanTemp: Double, val stdTemp: Double,
)

object Baseline {
    const val MIN_SAMPLES = 8

    fun rateBetween(prev: DeviceSnapshot, cur: DeviceSnapshot): Double? {
        if (prev.charging || cur.charging) return null
        val mins = (cur.time - prev.time) / 60000.0
        if (mins < 15 || mins > 360) return null
        val drop = prev.level - cur.level
        if (drop < 0) return null
        return drop * 60 / mins
    }

    fun rates(h: List<DeviceSnapshot>): List<Double> {
        val s = h.sortedBy { it.time }
        val out = mutableListOf<Double>()
        for (i in 1 until s.size) {
            val r = rateBetween(s[i - 1], s[i])
            if (r != null) out.add(r)
        }
        return out
    }

    private fun mean(v: List<Double>): Double = v.sum() / v.size
    private fun std(v: List<Double>): Double {
        val m = mean(v)
        return sqrt(v.map { (it - m) * (it - m) }.sum() / v.size)
    }

    fun compute(h: List<DeviceSnapshot>): BaselineStats? {
        val r = rates(h)
        val t = h.mapNotNull { it.tempC }
        if (r.size < MIN_SAMPLES || t.size < MIN_SAMPLES) return null
        return BaselineStats(r.size, mean(r), std(r), mean(t), std(t))
    }

    /** انحرافات القراءة الحالية عن معتاد الجهاز (قائمة فارغة إن لم توجد بيانات كافية). */
    fun anomalies(cur: DeviceSnapshot, history: List<DeviceSnapshot>): List<Anomaly> {
        val st = compute(history) ?: return emptyList()
        val out = mutableListOf<Anomaly>()
        val t = cur.tempC
        if (t != null && t > st.meanTemp + max(2 * st.stdTemp, 4.0)) {
            out += Anomaly(AnomalyType.TEMP, t, st.meanTemp)
        }
        val last = history.maxByOrNull { it.time }
        if (last != null) {
            val r = rateBetween(last, cur)
            if (r != null && r > st.meanRate + max(2 * st.stdRate, 5.0)) {
                out += Anomaly(AnomalyType.DRAIN, r, st.meanRate)
            }
        }
        return out
    }

    /** حدود التنبيه الخلفي: من خط الأساس إن وُجد، وإلا قيم افتراضية آمنة. */
    fun thresholds(h: List<DeviceSnapshot>): Pair<Double, Double> {
        val st = compute(h) ?: return 45.0 to 20.0
        val temp = (st.meanTemp + max(2 * st.stdTemp, 4.0)).coerceIn(40.0, 50.0)
        val rate = (st.meanRate + max(2 * st.stdRate, 5.0)).coerceIn(12.0, 40.0)
        return temp to rate
    }
}
