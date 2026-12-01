package com.esta.clean.health

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** اختبارات خط الأساس الإحصائي — نفس منطق phone_doctor/lib/core/baseline.dart. */
class BaselineTest {

    private val GB = 1L shl 30
    private val HOUR = 3_600_000L

    private fun snap(time: Long, level: Int, charging: Boolean = false, tempC: Double? = 30.0) =
        DeviceSnapshot(
            time = time, level = level, charging = charging, tempC = tempC, health = "good",
            voltageMv = null, storageTotal = 128 * GB, storageFree = 64 * GB,
            memTotal = 8 * GB, memAvail = 4 * GB, memLow = false,
        )

    @Test
    fun rateBetweenMath() {
        val prev = snap(0, 80)
        val cur = snap(HOUR, 60)
        assertEquals(20.0, Baseline.rateBetween(prev, cur)!!, 0.01)
    }

    @Test
    fun rateBetweenRejectsChargingAndBadIntervals() {
        assertNull(Baseline.rateBetween(snap(0, 80, charging = true), snap(HOUR, 60)))
        assertNull(Baseline.rateBetween(snap(0, 80), snap(HOUR, 60, charging = true)))
        assertNull(Baseline.rateBetween(snap(0, 80), snap(5 * 60_000L, 60)))      // < 15 دقيقة
        assertNull(Baseline.rateBetween(snap(0, 80), snap(7 * HOUR, 60)))          // > 6 ساعات
        assertNull(Baseline.rateBetween(snap(0, 60), snap(HOUR, 80)))              // الشحن رفع المستوى
    }

    @Test
    fun computeNeedsEnoughSamples() {
        assertNull(Baseline.compute(listOf(snap(0, 80), snap(HOUR, 60))))
    }

    @Test
    fun anomaliesDetectDeviation() {
        // 10 قياسات: استنزاف 5%/س وحرارة 30±1
        val history = mutableListOf<DeviceSnapshot>()
        var t = 0L
        var lvl = 100
        for (i in 0 until 10) {
            history += snap(t, lvl, tempC = 30.0 + (i % 2))
            t += HOUR
            lvl -= 5
        }
        // قراءة حالية متطرفة: 45 درجة واستنزاف 30%/س
        val cur = snap(t, lvl - 30, tempC = 45.0)
        val anomalies = Baseline.anomalies(cur, history)
        assertEquals(2, anomalies.size)
        assertTrue(anomalies.any { it.type == AnomalyType.TEMP && it.actual == 45.0 })
        assertTrue(anomalies.any { it.type == AnomalyType.DRAIN })

        // قراءة عادية → لا انحرافات
        val normal = snap(t, lvl - 5, tempC = 31.0)
        assertTrue(Baseline.anomalies(normal, history).isEmpty())
    }

    @Test
    fun thresholdsFallbackAndClamp() {
        val (t0, r0) = Baseline.thresholds(emptyList())
        assertEquals(45.0, t0, 0.01)
        assertEquals(20.0, r0, 0.01)

        // بيانات مستقرة → حدود من معتاد الجهاز داخل النطاق المسموح
        val history = mutableListOf<DeviceSnapshot>()
        var t = 0L
        var lvl = 100
        for (i in 0 until 10) {
            history += snap(t, lvl, tempC = 32.0)
            t += HOUR
            lvl -= 3
        }
        val (t1, r1) = Baseline.thresholds(history)
        assertTrue(t1 in 40.0..50.0)
        assertTrue(r1 in 12.0..40.0)
    }
}
