package com.esta.clean

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import androidx.annotation.StringRes
import android.content.Intent
import android.os.IBinder
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.os.Environment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku
import java.io.File
import java.util.UUID

/* ============ 1) Shizuku: تنفيذ أوامر shell بصلاحيات ADB بدون root ============ */
object Shell {
    fun q(s: String) = "'" + s.replace("'", "'\\''") + "'"

    fun available(): Boolean = try {
        Shizuku.pingBinder() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    } catch (_: Throwable) { false }

    fun requestPermission() { try { Shizuku.requestPermission(1001) } catch (_: Throwable) { } }

    /** يرجع ناتج الأمر، أو null إذا Shizuku غير جاهز أو فشل التنفيذ. */
    fun run(cmd: String): String? {
        if (!available()) return null
        return try {
            // newProcess خاصة في الإصدارات الحديثة من Shizuku، فنستدعيها بالـ reflection
            val m = Shizuku::class.java.getDeclaredMethod(
                "newProcess", Array<String>::class.java, Array<String>::class.java, String::class.java
            ).apply { isAccessible = true }
            val p = m.invoke(null, arrayOf("sh", "-c", "$cmd 2>&1"), null, null) as Process
            val out = p.inputStream.bufferedReader().readText()
            p.waitFor()
            out
        } catch (_: Throwable) { null }
    }

    fun trimCaches(): String? = run(
        "pm trim-caches 9999999999999; " +
        "rm -rf /storage/emulated/0/Android/data/*/cache/* /storage/emulated/0/Android/data/*/code_cache/*"
    )
}

/* ============ 2) بيانات التطبيقات المحذوفة ============ */
object Orphans {
    fun scan(ctx: Context): List<Item> {
        val pm = ctx.packageManager
        val base = Environment.getExternalStorageDirectory()
        val out = mutableListOf<Item>()
        for (sub in listOf("data", "obb", "media")) {
            val dir = File(base, "Android/$sub")
            val names = dir.list()?.toList()?.takeIf { it.isNotEmpty() }
                ?: Shell.run("ls -1 ${Shell.q(dir.path)}")?.lines()
                    ?.filter { it.isNotBlank() && !it.contains(' ') && !it.startsWith("ls:") }
                ?: emptyList()
            for (n in names) {
                if ('.' !in n || installed(pm, n)) continue
                val f = File(dir, n)
                out += Item(f, sizeOf(f), Category.ORPHANS)
            }
        }
        return out
    }

    private fun installed(pm: PackageManager, pkg: String) =
        try { pm.getPackageInfo(pkg, 0); true } catch (_: PackageManager.NameNotFoundException) { false }

    private fun sizeOf(f: File): Long {
        if ("/Android/data/" in f.path || "/Android/obb/" in f.path) {
            Shell.run("du -sk ${Shell.q(f.path)}")?.trim()?.split(Regex("\\s+"))?.firstOrNull()
                ?.toLongOrNull()?.let { return it * 1024 }
        }
        return f.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }
}

/* ============ 3) الصور المتشابهة (perceptual dHash) ============ */
object Similar {
    private const val MAX_DIST = 5

    fun find(files: List<File>, tick: () -> Unit): List<Item> {
        val hashed = ArrayList<Pair<File, Long>>()
        for (f in files) {
            tick()
            val h = dHash(f) ?: continue
            if (h != 0L) hashed += f to h      // الصور المسطّحة (لون واحد) تعطي 0 ونتجاهلها
        }
        val sizes = hashed.map { it.first.length() }
        val used = BooleanArray(hashed.size)
        val out = mutableListOf<Item>()
        for (i in hashed.indices) {
            if (used[i]) continue
            val grp = mutableListOf(i)
            for (j in i + 1 until hashed.size)
                if (!used[j] && java.lang.Long.bitCount(hashed[i].second xor hashed[j].second) <= MAX_DIST) grp += j
            if (grp.size > 1) {
                grp.forEach { used[it] = true }
                val best = grp.maxBy { sizes[it] }          // نُبقي الأكبر حجماً (غالباً الأعلى جودة)
                grp.filter { it != best }.forEach { out += Item(hashed[it].first, sizes[it], Category.SIMILAR) }
            }
        }
        return out
    }

    private fun gray(p: Int) = (Color.red(p) * 299 + Color.green(p) * 587 + Color.blue(p) * 114) / 1000

    private fun dHash(f: File): Long? = try {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, o)
        if (o.outWidth <= 0 || o.outHeight <= 0) null else {
            var s = 1
            while (o.outWidth / (s * 2) >= 64 && o.outHeight / (s * 2) >= 64) s *= 2
            val bmp = BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = s })
            if (bmp == null) null else {
                val sm = Bitmap.createScaledBitmap(bmp, 9, 8, true)
                if (sm !== bmp) bmp.recycle()
                var h = 0L; var bit = 0
                for (y in 0 until 8) for (x in 0 until 8) {
                    if (gray(sm.getPixel(x, y)) > gray(sm.getPixel(x + 1, y))) h = h or (1L shl bit)
                    bit++
                }
                sm.recycle()
                h
            }
        }
    } catch (_: Throwable) { null }
}

/* ============ 4) سلة المحذوفات ============ */
data class TrashEntry(val id: String, val orig: String, val size: Long, val time: Long)

object Trash {
    private val dir = File(Environment.getExternalStorageDirectory(), "Android/data/com.esta.clean/files/.trash")
    private val index get() = File(dir, "index.tsv")

    @Synchronized fun list(): List<TrashEntry> {
        if (!index.exists()) return emptyList()
        return index.readLines().mapNotNull { l ->
            val p = l.split("\t")
            if (p.size == 4) TrashEntry(p[0], p[1], p[2].toLongOrNull() ?: 0, p[3].toLongOrNull() ?: 0) else null
        }.filter { File(dir, it.id).exists() }
    }

    private fun write(l: List<TrashEntry>) {
        dir.mkdirs()
        index.writeText(l.joinToString("\n") { "${it.id}\t${it.orig}\t${it.size}\t${it.time}" })
    }

    private fun relocate(src: File, dst: File): Boolean =
        src.renameTo(dst) || try { src.copyRecursively(dst, true) && src.deleteRecursively() } catch (_: Exception) { false }

    @Synchronized fun move(f: File, size: Long): Boolean {
        dir.mkdirs()
        val id = UUID.randomUUID().toString()
        val ok = relocate(f, File(dir, id))
        if (ok) write(list() + TrashEntry(id, f.path, size, System.currentTimeMillis()))
        return ok
    }

    @Synchronized fun restore(e: TrashEntry): Boolean {
        val dst = File(e.orig)
        if (dst.exists()) return false
        dst.parentFile?.mkdirs()
        val ok = relocate(File(dir, e.id), dst)
        if (ok) { write(list().filter { it.id != e.id }); OpLog.add("RESTORE", e.orig, e.size) }
        return ok
    }

    @Synchronized fun purge(es: List<TrashEntry>): Long {
        var n = 0L
        es.forEach { if (File(dir, it.id).deleteRecursively()) { n += it.size; OpLog.add("PURGE", it.orig, it.size) } }
        val ids = es.map { it.id }.toSet()
        write(list().filter { it.id !in ids })
        return n
    }

    fun purgeOlderThan(days: Int): Long {
        val limit = System.currentTimeMillis() - days * 86_400_000L
        return purge(list().filter { it.time < limit })
    }
}

/* ============ 5) واتساب وتيليجرام ============ */
data class ChatApp(@StringRes val nameRes: Int, val roots: List<File>)
data class Bucket(val name: String, val dir: File, val size: Long, val count: Int)

object Chats {
    fun apps(): List<ChatApp> {
        val b = Environment.getExternalStorageDirectory()
        fun r(vararg p: String) = p.map { File(b, it) }.filter { it.isDirectory }
        return listOf(
            ChatApp(R.string.chat_whatsapp, r("Android/media/com.whatsapp/WhatsApp/Media", "WhatsApp/Media")),
            ChatApp(R.string.chat_whatsapp_business, r("Android/media/com.whatsapp.w4b/WhatsApp Business/Media", "WhatsApp Business/Media")),
            ChatApp(R.string.chat_telegram, r("Android/media/org.telegram.messenger/Telegram", "Telegram"))
        ).filter { it.roots.isNotEmpty() }
    }

    suspend fun buckets(app: ChatApp): List<Bucket> = withContext(Dispatchers.IO) {
        app.roots.flatMap { r -> r.listFiles { f -> f.isDirectory }?.toList() ?: emptyList() }
            .map { d ->
                val fs = d.walkTopDown().filter { it.isFile && it.name != ".nomedia" }.toList()
                Bucket(d.name, d, fs.sumOf { it.length() }, fs.size)
            }
            .filter { it.count > 0 }
            .sortedByDescending { it.size }
    }

    suspend fun files(b: Bucket, ageDays: Int): List<Item> = withContext(Dispatchers.IO) {
        val limit = System.currentTimeMillis() - ageDays * 86_400_000L
        b.dir.walkTopDown()
            .filter { it.isFile && it.name != ".nomedia" && (ageDays == 0 || it.lastModified() < limit) }
            .map { Item(it, it.length(), Category.CHAT) }
            .sortedByDescending { it.size }
            .toList()
    }
}

/* ============ سجل العمليات ============ */
data class LogEntry(val time: Long, val action: String, val size: Long, val path: String)

object OpLog {
    private val file = File(Environment.getExternalStorageDirectory(), "Android/data/com.esta.clean/files/oplog.tsv")

    @Synchronized fun add(action: String, path: String, size: Long) {
        try {
            file.parentFile?.mkdirs()
            file.appendText("${System.currentTimeMillis()}\t$action\t$size\t${path.replace('\t', ' ').replace('\n', ' ')}\n")
        } catch (_: Exception) { }
    }

    @Synchronized fun read(limit: Int = 300): List<LogEntry> {
        if (!file.exists()) return emptyList()
        val lines = file.readLines()
        if (lines.size > 2000) file.writeText(lines.takeLast(1000).joinToString("\n") + "\n")
        return lines.takeLast(limit).reversed().mapNotNull { l ->
            val p = l.split("\t", limit = 4)
            if (p.size == 4) LogEntry(p[0].toLongOrNull() ?: 0, p[1], p[2].toLongOrNull() ?: 0, p[3]) else null
        }
    }

    @Synchronized fun clear() { file.delete() }
}

/* ============ فحص في الخلفية (Foreground Service) مع إلغاء ============ */
object ScanState {
    var scanning by mutableStateOf(false); private set
    var progress by mutableIntStateOf(0); private set
    var dir by mutableStateOf(""); private set
    var items: List<Item> = emptyList(); private set
    var version by mutableIntStateOf(0); private set
    private var job: Job? = null

    fun start(ctx: Context, similar: Boolean, scope: CoroutineScope, notify: (Int, String) -> Unit, done: () -> Unit) {
        if (scanning) return
        scanning = true; progress = 0
        job = scope.launch {
            try {
                val r = Scanner.scan(ctx, similar) { n ->
                    progress = n; dir = Scanner.current
                    notify(n, File(Scanner.current).name)
                }
                items = r; version++
            } catch (_: CancellationException) {
            } finally { scanning = false; done() }
        }
    }

    fun cancel() { job?.cancel() }
}

class ScanService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var last = 0L

    override fun attachBaseContext(base: Context) { super.attachBaseContext(Lang.wrap(base)) }

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, flags: Int, startId: Int): Int {
        if (i?.action == ACTION_CANCEL) { ScanState.cancel(); stopSelf(); return START_NOT_STICKY }
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH, getString(R.string.scan_channel), NotificationManager.IMPORTANCE_LOW))
        startForeground(1, build(getString(R.string.scan_running)))
        ScanState.start(
            applicationContext, i?.getBooleanExtra("similar", false) ?: false, scope,
            notify = { n, name ->
                val now = System.currentTimeMillis()
                if (now - last > 1000) { last = now; nm.notify(1, build(getString(R.string.scan_notif, n, name))) }
            },
            done = { stopSelf() }
        )
        return START_NOT_STICKY
    }

    private fun build(text: String): Notification {
        val cancel = PendingIntent.getService(
            this, 0, Intent(this, ScanService::class.java).setAction(ACTION_CANCEL), PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CH)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle("Esta Clean+").setContentText(text)
            .setOngoing(true).addAction(0, getString(R.string.cancel), cancel).build()
    }

    override fun onDestroy() { scope.cancel(); super.onDestroy() }

    companion object { const val CH = "scan"; const val ACTION_CANCEL = "cancel" }
}

/* ============ مستكشف المساحة (Treemap) ============ */
data class Node(val file: File, val size: Long)
data class Cell(val node: Node, val x: Float, val y: Float, val w: Float, val h: Float)

object Explorer {
    suspend fun children(dir: File): List<Node> = withContext(Dispatchers.IO) {
        (dir.listFiles()?.toList() ?: emptyList()).map { f ->
            ensureActive()
            Node(f, if (f.isDirectory) f.walkTopDown().takeWhile { isActive }.filter { it.isFile }.sumOf { it.length() } else f.length())
        }.filter { it.size > 0 }.sortedByDescending { it.size }
    }
}

/** Squarified treemap: يوزّع العقد (مرتبة تنازلياً) على مستطيل w×h. */
fun layoutTreemap(nodes: List<Node>, w0: Float, h0: Float): List<Cell> {
    val items = nodes.filter { it.size > 0 }.sortedByDescending { it.size }
    if (items.isEmpty() || w0 <= 0f || h0 <= 0f) return emptyList()
    val total = items.sumOf { it.size }.toFloat()
    val area = w0 * h0
    val scaled = items.map { it to it.size / total * area }
    val out = ArrayList<Cell>()
    var x = 0f; var y = 0f; var w = w0; var h = h0
    var i = 0
    while (i < scaled.size) {
        val side = minOf(w, h)
        var j = i; var rowSum = 0f; var best = Float.MAX_VALUE
        while (j < scaled.size) {
            val s = rowSum + scaled[j].second
            val seg = scaled.subList(i, j + 1)
            val mx = seg.maxOf { it.second }; val mn = seg.minOf { it.second }
            val worst = maxOf(side * side * mx / (s * s), s * s / (side * side * mn))
            if (worst > best) break
            best = worst; rowSum = s; j++
        }
        if (j == i) { rowSum = scaled[i].second; j = i + 1 }
        val thick = rowSum / side
        var off = 0f
        for (k in i until j) {
            val len = scaled[k].second / thick
            out += if (w >= h) Cell(scaled[k].first, x, y + off, thick, len) else Cell(scaled[k].first, x + off, y, len, thick)
            off += len
        }
        if (w >= h) { x += thick; w -= thick } else { y += thick; h -= thick }
        i = j
    }
    return out
}
