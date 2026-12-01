package com.esta.clean.health

import android.content.Context

/**
 * تحويل نتيجة قاعدة تشخيصية إلى نص بلغة الجهاز (عربي/إنجليزي).
 * الوسائط المتعددة مفصولة بـ "|" عند الإنشاء، وكلمات حالة البطارية
 * ("dead" مثلاً) تُترجَم من مفاتيحها تلقائياً.
 */
object FindingText {
    private val healthKeys = setOf("good", "overheat", "dead", "over_voltage", "cold", "failure", "unknown")

    fun resolve(ctx: Context, res: Int, arg: String?): String {
        val parts = arg?.split("|")?.toTypedArray() ?: return ctx.getString(res)
        val translated = parts.map { p ->
            if (p in healthKeys) ctx.getString(BatteryHealth.wordRes(p)) else p
        }
        return ctx.getString(res, *translated.toTypedArray())
    }
}
