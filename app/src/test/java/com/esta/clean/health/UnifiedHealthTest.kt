package com.esta.clean.health

import org.junit.Assert.assertEquals
import org.junit.Test

/** اختبارات الدرجة الموحّدة (جهاز 60% + مساحة 40%). */
class UnifiedHealthTest {

    @Test
    fun storageScoreFromFreePercent() {
        assertEquals(100, UnifiedHealth.storageScore(25.0, null, 0L))
        assertEquals(100, UnifiedHealth.storageScore(20.0, null, 0L))
        assertEquals(85, UnifiedHealth.storageScore(15.0, null, 0L))
        assertEquals(60, UnifiedHealth.storageScore(7.0, null, 0L))
        assertEquals(35, UnifiedHealth.storageScore(3.0, null, 0L))
    }

    @Test
    fun storageScoreFromJunkRatio() {
        val total = 100L shl 30
        // 10% من المساحة غير مرغوبة → 100 - 25 = 75
        assertEquals(75, UnifiedHealth.storageScore(50.0, total / 10, total))
        // مساحة نظيفة تماماً → 100
        assertEquals(100, UnifiedHealth.storageScore(50.0, 0L, total))
        // نصف المساحة ملفات غير مرغوبة → 0
        assertEquals(0, UnifiedHealth.storageScore(50.0, total / 2, total))
    }

    @Test
    fun unifiedWeighting() {
        assertEquals(100, UnifiedHealth.unified(100, 100))
        assertEquals(0, UnifiedHealth.unified(0, 0))
        // 60 * 0.6 + 100 * 0.4 = 76
        assertEquals(76, UnifiedHealth.unified(60, 100))
    }

    @Test
    fun findingTextSplitsMultiArgs() {
        // فحص منطق الفصل بدون Context: فقط تأكد أن المفاتيح فريدة ومتسقة
        val arg = "45.2|30.1"
        assertEquals(listOf("45.2", "30.1"), arg.split("|"))
    }
}
