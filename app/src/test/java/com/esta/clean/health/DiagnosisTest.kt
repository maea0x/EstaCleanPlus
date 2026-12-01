package com.esta.clean.health

import com.esta.clean.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * اختبارات محرك التشخيص — نفس سيناريوهات اختبارات وحدة Flutter
 * (phone_doctor/test/diagnosis_engine_test.dart) بمنفذ Kotlin.
 */
class DiagnosisTest {

    private val GB = 1L shl 30

    private fun snap(
        time: Long,
        level: Int = 80,
        charging: Boolean = false,
        tempC: Double? = 30.0,
        health: String? = "good",
        storageTotal: Long = 128 * GB,
        storageFree: Long = 64 * GB,
        memTotal: Long = 8 * GB,
        memAvail: Long = 4 * GB,
        memLow: Boolean = false,
    ) = DeviceSnapshot(
        time = time, level = level, charging = charging, tempC = tempC, health = health,
        voltageMv = 4000, storageTotal = storageTotal, storageFree = storageFree,
        memTotal = memTotal, memAvail = memAvail, memLow = memLow,
    )

    private val MIN = 60_000L

    @Test
    fun allGoodWhenEverythingHealthy() {
        val d = DiagnosisEngine.analyze(snap(0), emptyList())
        assertEquals(100, d.score)
        assertEquals(1, d.findings.size)
        assertEquals(Severity.OK, d.findings[0].severity)
    }

    @Test
    fun tempCriticalAt45AndWarningAt40() {
        val critical = DiagnosisEngine.analyze(snap(0, tempC = 46.0), emptyList())
        assertTrue(critical.findings.any { it.titleRes == R.string.dx_temp_critical && it.severity == Severity.CRITICAL })

        val warn = DiagnosisEngine.analyze(snap(0, tempC = 41.0), emptyList())
        assertTrue(warn.findings.any { it.titleRes == R.string.dx_temp_warn && it.severity == Severity.WARNING })

        val cool = DiagnosisEngine.analyze(snap(0, tempC = 35.0), emptyList())
        assertTrue(cool.findings.none { it.titleRes == R.string.dx_temp_warn || it.titleRes == R.string.dx_temp_critical })
    }

    @Test
    fun badBatteryHealthIsCritical() {
        val d = DiagnosisEngine.analyze(snap(0, health = "dead"), emptyList())
        assertTrue(d.findings.any { it.titleRes == R.string.dx_health_bad && it.severity == Severity.CRITICAL })
        // الكلمة الأصلية تُمرَّر كوسيط وتُترجَم عند العرض
        assertEquals("dead", d.findings.first { it.titleRes == R.string.dx_health_bad }.titleArg)
    }

    @Test
    fun storageRules() {
        val critical = DiagnosisEngine.analyze(snap(0, storageFree = 4 * GB), emptyList()) // ~3%
        assertTrue(critical.findings.any { it.titleRes == R.string.dx_storage_critical && it.severity == Severity.CRITICAL })

        val warn = DiagnosisEngine.analyze(snap(0, storageFree = 9 * GB), emptyList()) // ~7%
        assertTrue(warn.findings.any { it.titleRes == R.string.dx_storage_warn && it.severity == Severity.WARNING })
    }

    @Test
    fun lowMemoryFlags() {
        val d = DiagnosisEngine.analyze(snap(0, memAvail = 1 * GB, memTotal = 16 * GB), emptyList())
        assertTrue(d.findings.any { it.titleRes == R.string.dx_memory_low })

        val d2 = DiagnosisEngine.analyze(snap(0, memLow = true), emptyList())
        assertTrue(d2.findings.any { it.titleRes == R.string.dx_memory_low })
    }

    @Test
    fun drainRateMath() {
        val prev = snap(0, level = 80)
        val cur = snap(60 * MIN, level = 60) // 20% في ساعة
        val rate = DiagnosisEngine.drainRatePerHour(cur, listOf(prev))
        assertEquals(20.0, rate!!, 0.01)
    }

    @Test
    fun drainRateIgnoresChargingAndLongGaps() {
        val cur = snap(0, level = 60, charging = true)
        assertNull(DiagnosisEngine.drainRatePerHour(cur, listOf(snap(-60 * MIN, level = 80))))

        // الجهاز كان يشحن سابقاً → لا معدل
        val cur2 = snap(0, level = 60)
        assertNull(DiagnosisEngine.drainRatePerHour(cur2, listOf(snap(-60 * MIN, level = 80, charging = true))))

        // فاصل أطول من 6 ساعات → null
        val cur3 = snap(0, level = 10)
        assertNull(DiagnosisEngine.drainRatePerHour(cur3, listOf(snap(-7L * 60 * MIN, level = 80))))

        // المستوى ارتفع بين القياسين → null
        val cur4 = snap(0, level = 90)
        assertNull(DiagnosisEngine.drainRatePerHour(cur4, listOf(snap(-60 * MIN, level = 80))))
    }

    @Test
    fun comboHeatPlusDrain() {
        val prev = snap(-60 * MIN, level = 80)
        val cur = snap(0, level = 65, tempC = 42.0) // استنزاف 15%/س + حرارة + غير شاحن
        val d = DiagnosisEngine.analyze(cur, listOf(prev))
        assertTrue(d.findings.any { it.titleRes == R.string.dx_combo_heat_drain && it.severity == Severity.CRITICAL })
    }

    @Test
    fun comboStoragePlusMemory() {
        val cur = snap(0, storageFree = 9 * GB, memAvail = 500L shl 20, memTotal = 8 * GB)
        val d = DiagnosisEngine.analyze(cur, emptyList())
        assertTrue(d.findings.any { it.titleRes == R.string.dx_combo_storage_mem })
    }

    @Test
    fun scoreNeverBelowZero() {
        val cur = snap(0, tempC = 50.0, health = "dead", storageFree = 2 * GB,
            memAvail = 100L shl 20, memTotal = 8 * GB)
        val d = DiagnosisEngine.analyze(cur, emptyList())
        assertTrue(d.score in 0..100)
        assertTrue(d.score < 50)
    }

    @Test
    fun snapshotPercentMath() {
        val s = snap(0, storageTotal = 200 * GB, storageFree = 40 * GB, memTotal = 8 * GB, memAvail = 2 * GB)
        assertEquals(20.0, s.storageFreePct, 0.001)
        assertEquals(25.0, s.memAvailPct, 0.001)
        assertNotNull(s.storageFreePct)
    }
}
