package com.esta.clean.health

import kotlin.math.roundToInt

/**
 * درجة الصحة الموحّدة: تجمع صحة الجهاز (تشخيص قواعد) ونظافة التخزين
 * في نقطة واحدة تظهر في الشاشة الرئيسية وفي التقرير الشامل.
 *
 * الصيغة موثقة في docs/ARCHITECTURE.md وشفافة بالكامل.
 */
object UnifiedHealth {

    /**
     * درجة المساحة:
     *  - بعد فحص فعلي: 100 − نسبة الملفات غير المرغوبة من المساحة الكلية × 2.5
     *    (مثال: 20% من المساحة ملفات غير مرغوبة → 50 نقطة).
     *  - بدون فحص: تعيين مباشر من نسبة المساحة المتاحة.
     */
    fun storageScore(storageFreePct: Double, junkBytes: Long?, storageTotal: Long): Int {
        if (junkBytes != null && storageTotal > 0) {
            val junkPct = junkBytes * 100.0 / storageTotal
            return (100 - junkPct * 2.5).roundToInt().coerceIn(0, 100)
        }
        return when {
            storageFreePct >= 20.0 -> 100
            storageFreePct >= 10.0 -> 85
            storageFreePct >= 5.0 -> 60
            else -> 35
        }
    }

    /** الجهاز 60% + المساحة 40%. */
    fun unified(deviceScore: Int, storageScore: Int): Int =
        (deviceScore * 0.6 + storageScore * 0.4).roundToInt().coerceIn(0, 100)

    data class Result(
        val deviceScore: Int,
        val storageScore: Int,
        val score: Int,
        val diagnosis: Diagnosis,
    )

    /**
     * فحص ذكي سريع: لقطة فورية للجهاز + تشخيص القواعد + درجة موحّدة.
     * لا يمس التخزين بالمسح الكامل (ذلك عمل تبويب التنظيف)، لذلك يستغرق ثوانٍ.
     */
    fun quickCheck(ctx: android.content.Context): Result {
        val cur = Collector.snapshot(ctx)
        val history = MonitorStore.samples(ctx).dropLast(1)
        val d = DiagnosisEngine.analyze(cur, history)
        val ss = storageScore(cur.storageFreePct, junkBytes = null, storageTotal = cur.storageTotal)
        return Result(d.score, ss, unified(d.score, ss), d)
    }
}
