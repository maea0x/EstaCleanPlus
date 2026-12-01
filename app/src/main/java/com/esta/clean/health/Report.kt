package com.esta.clean.health

import android.content.Context
import android.content.Intent
import com.esta.clean.Prefs
import com.esta.clean.R
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * التقرير الشامل: يجمع التشخيص + درجة الصحة الموحّدة + حالة المساحة وآخر تنظيف
 * + الأمان، في نص جاهز للمشاركة (واتساب، بريد…) ويُحفظ نسخة منه محليًا.
 */
object Report {

    /** بناء نص التقرير — كل النصوص عبر موارد السلاسل (عربي/إنجليزي). */
    fun build(ctx: Context): String {
        val cur = Collector.snapshot(ctx)
        val history = MonitorStore.samples(ctx).dropLast(1)
        val diagnosis = DiagnosisEngine.analyze(cur, history)
        val storageScore = UnifiedHealth.storageScore(cur.storageFreePct, null, cur.storageTotal)
        val unified = UnifiedHealth.unified(diagnosis.score, storageScore)

        val sb = StringBuilder()
        sb.appendLine(ctx.getString(R.string.report_title))
        sb.appendLine(ctx.getString(R.string.report_generated, df().format(Date())))
        sb.appendLine()
        sb.appendLine(ctx.getString(R.string.report_section_score))
        sb.appendLine(ctx.getString(R.string.report_unified, unified))
        sb.appendLine(ctx.getString(R.string.report_device_score, diagnosis.score))
        sb.appendLine(ctx.getString(R.string.report_storage_score, storageScore))
        sb.appendLine()

        sb.appendLine(ctx.getString(R.string.report_section_diagnosis))
        for (f in diagnosis.findings) {
            if (f.severity == Severity.OK) continue
            sb.appendLine("- ${FindingText.resolve(ctx, f.titleRes, f.titleArg)}")
            sb.appendLine("  ${FindingText.resolve(ctx, f.adviceRes, f.adviceArg)}")
        }
        if (diagnosis.findings.all { it.severity == Severity.OK }) {
            sb.appendLine("- ${ctx.getString(R.string.dx_all_good)}")
        }
        sb.appendLine()

        sb.appendLine(ctx.getString(R.string.report_section_storage))
        sb.appendLine(ctx.getString(R.string.report_storage_line,
            fmtB(cur.storageTotal - cur.storageFree), fmtB(cur.storageTotal), fmtB(cur.storageFree)))
        Prefs.lastClean(ctx)?.let { (ts, freed, trashed) ->
            sb.appendLine(ctx.getString(R.string.report_last_clean, df().format(Date(ts)), fmtB(freed), fmtB(trashed)))
        }
        sb.appendLine()

        sb.appendLine(ctx.getString(R.string.report_section_battery))
        sb.appendLine(ctx.getString(R.string.report_battery_line, cur.level,
            ctx.getString(BatteryHealth.wordRes(cur.health))))
        cur.tempC?.let { sb.appendLine(ctx.getString(R.string.report_temp_line, DiagnosisEngine.fmt1(it))) }
        cur.voltageMv?.let { sb.appendLine(ctx.getString(R.string.report_voltage_line, it)) }
        sb.appendLine()

        sb.appendLine(ctx.getString(R.string.report_section_security))
        val sec = Collector.security(ctx)
        sb.appendLine(ctx.getString(R.string.report_adb, if (sec["adb"] == true) ctx.getString(R.string.report_on) else ctx.getString(R.string.report_off)))
        sb.appendLine(ctx.getString(R.string.report_dev, if (sec["dev"] == true) ctx.getString(R.string.report_on) else ctx.getString(R.string.report_off)))
        (sec["patch"] as? String)?.let { sb.appendLine(ctx.getString(R.string.report_patch, it)) }
        val a11y = (sec["accessibility"] as? List<*>)?.size ?: 0
        val installers = (sec["installers"] as? List<*>)?.size ?: 0
        sb.appendLine(ctx.getString(R.string.report_a11y, a11y))
        sb.appendLine(ctx.getString(R.string.report_installers, installers))
        sb.appendLine()

        sb.appendLine(ctx.getString(R.string.report_footer))
        return sb.toString()
    }

    /** مشاركة النص عبر أي تطبيق + حفظ نسخة محلية في مجلد التطبيق. */
    fun share(ctx: Context): Intent {
        val text = build(ctx)
        return try {
            val dir = File(ctx.getExternalFilesDir(null), "reports")
            dir.mkdirs()
            File(dir, "estaclean-report.txt").writeText(text)
        } catch (_: Exception) { /* التخزين الخارجي غير متاح — نكتفي بالمشاركة */ }

        val send = Intent(Intent.ACTION_SEND)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_SUBJECT, ctx.getString(R.string.report_title))
            .putExtra(Intent.EXTRA_TEXT, text)
        return Intent.createChooser(send, ctx.getString(R.string.report_share_via))
    }

    /** ملخص تنظيف مخزّن: (الوقت، ما تحرّر، ما نُقل للسلة). */
    private fun df(): SimpleDateFormat = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())

    private fun fmtB(b: Long): String {
        val u = arrayOf("B", "KB", "MB", "GB", "TB")
        var v = b.toDouble(); var i = 0
        while (v >= 1024 && i < u.lastIndex) { v /= 1024; i++ }
        return String.format(Locale.US, "%.1f %s", v, u[i])
    }
}
