package com.esta.clean

import android.content.Context
import androidx.annotation.StringRes
import android.content.pm.ApplicationInfo
import android.os.Environment
import androidx.work.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/** safe = يُحدَّد تلقائياً ويدخل في التنظيف التلقائي. trash = يُنقل للسلة بدل الحذف النهائي. */
enum class Category(@StringRes val titleRes: Int, val safe: Boolean, val trash: Boolean) {
    CACHE(R.string.cat_cache, true, false),
    TEMP(R.string.cat_temp, true, false),
    THUMBS(R.string.cat_thumbs, true, false),
    EMPTY_DIRS(R.string.cat_empty_dirs, true, false),
    ORPHANS(R.string.cat_orphans, false, true),
    APK(R.string.cat_apk, false, true),
    LARGE(R.string.cat_large, false, true),
    DUPLICATES(R.string.cat_duplicates, false, true),
    SIMILAR(R.string.cat_similar, false, true),
    CHAT(R.string.cat_chat, false, true)
}

val IMG_EXT = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp")

data class Item(val file: File, val size: Long, val category: Category)
data class AppInfo(val label: String, val pkg: String, val size: Long)
data class DeleteResult(val freed: Long, val trashed: Long, val dry: Boolean = false, val simulated: Long = 0)

fun fmt(b: Long): String {
    val u = arrayOf("B", "KB", "MB", "GB", "TB")
    var v = b.toDouble(); var i = 0
    while (v >= 1024 && i < u.lastIndex) { v /= 1024; i++ }
    return String.format(java.util.Locale.US, "%.1f %s", v, u[i])
}

object Scanner {
    private const val DUP_MIN = 100L shl 10
    private const val IMG_MIN = 20L shl 10
    private const val MAX_IMAGES = 4000
    @Volatile var current: String = ""
    private val tempExt = setOf("tmp", "temp", "log", "bak", "old", "crdownload", "part", "dmp")

    suspend fun scan(ctx: Context, withSimilar: Boolean, onProgress: (Int) -> Unit): List<Item> =
        withContext(Dispatchers.IO) {
            val root = Environment.getExternalStorageDirectory()
            val largeMin = Prefs.largeMb(ctx).toLong() shl 20
            val excluded = Prefs.excluded(ctx)
            val androidDir = File(root, "Android")   // يُعالج عبر Orphans / Shizuku
            val out = mutableListOf<Item>()
            val bySize = HashMap<Long, MutableList<File>>()
            val imgs = mutableListOf<File>()
            var n = 0
            root.walkTopDown().onEnter { d -> d != androidDir && excluded.none { e -> d.path == e || d.path.startsWith("$e/") } }.forEach { f ->
                ensureActive()
                if (f.isDirectory) current = f.path
                if (++n % 500 == 0) onProgress(n)
                if (f.isDirectory) {
                    if (f != root && f.list()?.isEmpty() == true) out += Item(f, 0, Category.EMPTY_DIRS)
                    return@forEach
                }
                val path = f.path.lowercase()
                val size = f.length()
                val ext = f.extension.lowercase()
                val cat = when {
                    "/.thumbnails/" in path -> Category.THUMBS
                    "/cache/" in path -> Category.CACHE
                    ext in tempExt -> Category.TEMP
                    ext == "apk" -> Category.APK
                    size >= largeMin -> Category.LARGE
                    else -> null
                }
                if (cat != null) out += Item(f, size, cat)
                else {
                    if (size >= DUP_MIN) bySize.getOrPut(size) { mutableListOf() }.add(f)
                    if (withSimilar && ext in IMG_EXT && size >= IMG_MIN) imgs += f
                }
            }
            // مكررات تامة
            for ((size, files) in bySize) {
                if (files.size < 2) continue
                files.groupBy { fingerprint(it) }.values.filter { it.size > 1 }.forEach { g ->
                    g.drop(1).forEach { out += Item(it, size, Category.DUPLICATES) }
                }
            }
            // صور متشابهة (dHash)
            if (withSimilar) {
                val flagged = out.map { it.file }.toSet()
                out += Similar.find(imgs.filter { it !in flagged }.take(MAX_IMAGES)) { ensureActive(); onProgress(++n) }
            }
            // بيانات التطبيقات المحذوفة
            out += Orphans.scan(ctx)
            onProgress(n)
            out
        }

    private fun fingerprint(f: File): String {
        val md = MessageDigest.getInstance("MD5")
        val buf = ByteArray(1 shl 16)
        try {
            RandomAccessFile(f, "r").use { r ->
                val limit = 8L shl 20
                fun feed(from: Long, len: Long) {
                    r.seek(from); var left = len
                    while (left > 0) {
                        val k = r.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
                        if (k < 0) break
                        md.update(buf, 0, k); left -= k
                    }
                }
                if (r.length() <= 2 * limit) feed(0, r.length())
                else { feed(0, limit); feed(r.length() - limit, limit) }
            }
        } catch (_: Exception) { return f.path }
        return md.digest().joinToString("") { "%02x".format(it) }
    }
}

object Cleaner {
    @Volatile var dryRun = false

    suspend fun delete(items: List<Item>): DeleteResult = withContext(Dispatchers.IO) {
        if (dryRun) {
            items.forEach { OpLog.add("DRY", it.file.path, it.size) }
            return@withContext DeleteResult(0, 0, true, items.sumOf { it.size })
        }
        var freed = 0L; var trashed = 0L
        items.forEach { it ->
            val p = it.file.path
            when {
                "/Android/data/" in p || "/Android/obb/" in p ->
                    if (Shell.run("rm -rf ${Shell.q(p)}") != null) { freed += it.size; OpLog.add("DELETE", p, it.size) }
                it.category.trash ->
                    if (Trash.move(it.file, it.size)) { trashed += it.size; OpLog.add("TRASH", p, it.size) }
                else -> {
                    val ok = if (it.file.isDirectory) it.file.deleteRecursively() else it.file.delete()
                    if (ok) { freed += it.size; OpLog.add("DELETE", p, it.size) }
                }
            }
        }
        DeleteResult(freed, trashed)
    }
}

fun loadApps(ctx: Context): List<AppInfo> {
    val pm = ctx.packageManager
    return pm.getInstalledApplications(0)
        .filter { it.flags and ApplicationInfo.FLAG_SYSTEM == 0 }
        .map { AppInfo(pm.getApplicationLabel(it).toString(), it.packageName, File(it.sourceDir).length()) }
        .sortedByDescending { it.size }
}

class AutoCleanWorker(c: Context, p: WorkerParameters) : CoroutineWorker(c, p) {
    override suspend fun doWork(): Result {
        if (!Environment.isExternalStorageManager()) return Result.success()
        Cleaner.dryRun = Prefs.dryRun(applicationContext)
        Cleaner.delete(Scanner.scan(applicationContext, false) { }.filter { it.category.safe })
        if (Shell.available()) Shell.trimCaches()
        Trash.purgeOlderThan(Prefs.trashDays(applicationContext))
        return Result.success()
    }
}

fun setAuto(ctx: Context, on: Boolean) {
    val wm = WorkManager.getInstance(ctx)
    if (on) wm.enqueueUniquePeriodicWork(
        "auto", ExistingPeriodicWorkPolicy.KEEP,
        PeriodicWorkRequestBuilder<AutoCleanWorker>(7, TimeUnit.DAYS).build()
    ) else wm.cancelUniqueWork("auto")
}

/* ============ الإعدادات ============ */
object Prefs {
    private fun p(c: Context) = c.getSharedPreferences("esta", Context.MODE_PRIVATE)
    fun largeMb(c: Context) = p(c).getInt("large_mb", 100)
    fun setLargeMb(c: Context, v: Int) = p(c).edit().putInt("large_mb", v).apply()
    fun trashDays(c: Context) = p(c).getInt("trash_days", 7)
    fun setTrashDays(c: Context, v: Int) = p(c).edit().putInt("trash_days", v).apply()
    fun dryRun(c: Context) = p(c).getBoolean("dry_run", false)
    fun setDryRun(c: Context, v: Boolean) = p(c).edit().putBoolean("dry_run", v).apply()
    fun excluded(c: Context): Set<String> = p(c).getStringSet("excluded", emptySet())?.toSet() ?: emptySet()
    fun setExcluded(c: Context, s: Set<String>) = p(c).edit().putStringSet("excluded", HashSet(s)).apply()

    /** ملخص آخر تنظيف ناجح — يظهر في التقرير الشامل: (الوقت، ما تحرّر، ما نُقل للسلة). */
    fun lastClean(c: Context): Triple<Long, Long, Long>? {
        val ts = p(c).getLong("last_clean_ts", 0L)
        if (ts == 0L) return null
        return Triple(ts, p(c).getLong("last_clean_freed", 0L), p(c).getLong("last_clean_trashed", 0L))
    }
    fun setLastClean(c: Context, ts: Long, freed: Long, trashed: Long) {
        p(c).edit().putLong("last_clean_ts", ts)
            .putLong("last_clean_freed", freed).putLong("last_clean_trashed", trashed).apply()
    }
}

/* ============ ملخص التأكيد قبل الحذف / confirmation summary ============ */
fun isPermanent(i: Item) =
    !i.category.trash || "/Android/data/" in i.file.path || "/Android/obb/" in i.file.path

data class Summary(
    val permCount: Int, val permSize: Long,
    val trashCount: Int, val trashSize: Long,
    val byCategory: List<Pair<Category, Int>>
)

fun summarize(sel: List<Item>): Summary {
    val perm = sel.filter { isPermanent(it) }
    val toTrash = sel.filterNot { isPermanent(it) }
    return Summary(
        perm.size, perm.sumOf { it.size }, toTrash.size, toTrash.sumOf { it.size },
        sel.groupBy { it.category }.map { (c, l) -> c to l.size }
    )
}

/* ============ اللغة / language ============ */
object Lang {
    fun get(c: Context): String = c.getSharedPreferences("esta", Context.MODE_PRIVATE).getString("lang", "system") ?: "system"
    fun set(c: Context, v: String) = c.getSharedPreferences("esta", Context.MODE_PRIVATE).edit().putString("lang", v).apply()

    /** يلفّ الـ Context بلغة التطبيق المختارة (يعمل على كل الإصدارات، وLTR/RTL يتبع اللغة). */
    fun wrap(base: Context): Context {
        val l = get(base)
        if (l == "system") return base
        val loc = java.util.Locale.forLanguageTag(l)
        java.util.Locale.setDefault(loc)
        val cfg = android.content.res.Configuration(base.resources.configuration)
        cfg.setLocale(loc)
        cfg.setLayoutDirection(loc)
        return base.createConfigurationContext(cfg)
    }
}
