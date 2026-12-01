package com.esta.clean

import android.content.Context
import android.os.Environment
import android.os.StatFs
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.esta.clean.health.Finding
import com.esta.clean.health.FindingText
import com.esta.clean.health.Report
import com.esta.clean.health.Severity
import com.esta.clean.health.UnifiedHealth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/* ================= درجة الصحة الموحّدة ================= */

/** لون حسب الخطورة. */
fun Severity.color(): Color = when (this) {
    Severity.OK -> Color(0xFF2E9E6B)
    Severity.INFO -> Color(0xFF3B82C4)
    Severity.WARNING -> Color(0xFFE0A63A)
    Severity.CRITICAL -> Color(0xFFD94848)
}

@Composable
fun Finding.titleText(): String {
    val ctx = LocalContext.current
    return FindingText.resolve(ctx, titleRes, titleArg)
}

@Composable
fun Finding.adviceText(): String {
    val ctx = LocalContext.current
    return FindingText.resolve(ctx, adviceRes, adviceArg)
}

@Composable
private fun ScoreCard(
    check: UnifiedHealth.Result?,
    checking: Boolean,
    onQuickCheck: () -> Unit,
    onShare: () -> Unit,
    onFullDiagnostics: () -> Unit,
) {
    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(stringResource(R.string.home_score_title), style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(12.dp))
            Box(contentAlignment = Alignment.Center, modifier = Modifier.size(140.dp)) {
                CircularProgressIndicator(
                    progress = { (check?.score ?: 0) / 100f },
                    modifier = Modifier.size(140.dp), strokeWidth = 12.dp,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                )
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    if (checking) {
                        CircularProgressIndicator(Modifier.size(30.dp), strokeWidth = 3.dp)
                    } else {
                        Text("${check?.score ?: "--"}", style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.ExtraBold)
                        Text(stringResource(R.string.home_score_of100), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = false, onClick = onFullDiagnostics,
                    label = { Text(stringResource(R.string.home_score_device, check?.deviceScore ?: "--")) })
                FilterChip(
                    selected = false, onClick = onFullDiagnostics,
                    label = { Text(stringResource(R.string.home_score_storage, check?.storageScore ?: "--")) })
            }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(onClick = onShare, modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.report_share_btn), maxLines = 1)
                }
                Button(onClick = onQuickCheck, enabled = !checking, modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.home_quick_check), maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun FindingsCard(check: UnifiedHealth.Result?) {
    val findings = check?.diagnosis?.findings?.filter { it.severity != Severity.OK }?.take(4)
        ?: check?.diagnosis?.findings?.take(1) ?: emptyList()
    if (check == null || findings.isEmpty()) return
    ElevatedCard(Modifier.fillMaxWidth().padding(top = 12.dp)) {
        Column(Modifier.padding(12.dp)) {
            findings.forEach { f ->
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                    Box(
                        Modifier.padding(top = 6.dp).size(10.dp)
                            .background(f.severity.color(), CircleShape)
                    )
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text(f.titleText(), fontWeight = FontWeight.SemiBold)
                        Text(f.adviceText(), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

/* ================= الشاشة الرئيسية الموحّدة ================= */

@Composable
fun UnifiedHomeTab(vm: MainViewModel, onOpenDiagnostics: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val rootDir = Environment.getExternalStorageDirectory()
    val path = rootDir.path
    val total = remember { StatFs(path).totalBytes }
    var free by remember { mutableLongStateOf(StatFs(path).availableBytes) }
    val prefs = remember { ctx.getSharedPreferences("esta", 0) }
    var auto by remember { mutableStateOf(prefs.getBoolean("auto", false)) }
    var shizuku by remember { mutableStateOf(Shell.available()) }
    var busy by remember { mutableStateOf(false) }
    var out by remember { mutableStateOf<DeleteResult?>(null) }
    var askSmart by remember { mutableStateOf(false) }
    var largeMb by remember { mutableIntStateOf(Prefs.largeMb(ctx)) }
    var trashDays by remember { mutableIntStateOf(Prefs.trashDays(ctx)) }
    var excluded by remember { mutableStateOf(Prefs.excluded(ctx)) }
    var picker by remember { mutableStateOf(false) }
    var dry by remember { mutableStateOf(Prefs.dryRun(ctx)) }
    var showLog by remember { mutableStateOf(false) }
    var lang by remember { mutableStateOf(Lang.get(ctx)) }

    // ---- الفحص الذكي السريع (لقطة فورية — ثوانٍ، بدون مسح كامل للمساحة) ----
    var check by remember { mutableStateOf<UnifiedHealth.Result?>(null) }
    var checking by remember { mutableStateOf(true) }
    fun runCheck() {
        checking = true
        scope.launch {
            check = withContext(Dispatchers.Default) { UnifiedHealth.quickCheck(ctx.applicationContext) }
            checking = false
        }
    }
    LaunchedEffect(Unit) { runCheck() }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // ---------- 1) درجة الصحة الموحّدة ----------
        ScoreCard(
            check = check, checking = checking,
            onQuickCheck = { runCheck() },
            onShare = { ctx.startActivity(Report.share(ctx)) },
            onFullDiagnostics = onOpenDiagnostics,
        )
        FindingsCard(check)
        val cur = check
        if (cur != null && cur.diagnosis.findings.any {
                it.severity == Severity.CRITICAL &&
                    (it.titleRes == R.string.dx_storage_critical || it.titleRes == R.string.dx_storage_warn)
            }) {
            Button(onClick = { askSmart = true }, modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) {
                Text(stringResource(R.string.home_recommended_clean))
            }
        }

        // ---------- 2) المساحة + التنظيف الذكي ----------
        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(top = 20.dp)) {
            CircularProgressIndicator(progress = { (total - free).toFloat() / total }, modifier = Modifier.size(160.dp), strokeWidth = 14.dp)
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("${(total - free) * 100 / total}%", style = MaterialTheme.typography.headlineMedium)
                Text(stringResource(R.string.used), style = MaterialTheme.typography.bodySmall)
            }
        }
        Text(stringResource(R.string.storage_line, fmt(total - free), fmt(total), fmt(free)), modifier = Modifier.padding(top = 8.dp))

        if (dry) Text(stringResource(R.string.dry_banner), color = MaterialTheme.colorScheme.tertiary, modifier = Modifier.padding(top = 8.dp))
        Button(
            enabled = !busy, modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
            onClick = { askSmart = true }
        ) { Text(stringResource(if (busy) R.string.smart_cleaning else R.string.smart_clean)) }
        Text(stringResource(R.string.smart_hint), style = MaterialTheme.typography.bodySmall)
        out?.let { Text(it.text(), color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 8.dp)) }
        if (askSmart) ConfirmDialog(
            stringResource(R.string.smart_title),
            stringResource(R.string.smart_body),
            stringResource(R.string.smart_confirm),
            {
                scope.launch {
                    busy = true
                    val before = StatFs(path).availableBytes
                    val r = Cleaner.delete(Scanner.scan(ctx.applicationContext, false) { }.filter { it.category.safe })
                    if (Shell.available()) withContext(Dispatchers.IO) { Shell.trimCaches() }
                    val after = StatFs(path).availableBytes
                    free = after
                    if (!r.dry) Prefs.setLastClean(ctx, System.currentTimeMillis(), maxOf(r.freed, after - before), r.trashed)
                    out = if (r.dry) r else r.copy(freed = maxOf(r.freed, after - before))
                    busy = false
                    runCheck() // تحديث الدرجة بعد التنظيف
                }
            }
        ) { askSmart = false }

        Row(Modifier.padding(top = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.auto_weekly), Modifier.weight(1f))
            Switch(checked = auto, onCheckedChange = {
                auto = it; prefs.edit().putBoolean("auto", it).apply(); setAuto(ctx, it)
            })
        }

        Text(stringResource(R.string.shizuku_title), style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.fillMaxWidth().padding(top = 24.dp))
        Text(stringResource(if (shizuku) R.string.shizuku_ready else R.string.shizuku_not_ready),
            style = MaterialTheme.typography.bodySmall, modifier = Modifier.fillMaxWidth())
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
            OutlinedButton(onClick = { Shell.requestPermission() }) { Text(stringResource(R.string.shizuku_request)) }
            OutlinedButton(onClick = { shizuku = Shell.available() }) { Text(stringResource(R.string.shizuku_refresh)) }
        }

        // ---------- 3) الإعدادات ----------
        Text(stringResource(R.string.settings), style = MaterialTheme.typography.titleMedium, modifier = Modifier.fillMaxWidth().padding(top = 24.dp))
        Text(stringResource(R.string.language), modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            listOf("system" to R.string.lang_system, "ar" to R.string.lang_ar, "en" to R.string.lang_en).forEach { (code, res) ->
                FilterChip(
                    selected = lang == code,
                    onClick = { if (lang != code) { lang = code; Lang.set(ctx, code); ctx.findActivity()?.recreate() } },
                    label = { Text(stringResource(res)) }
                )
            }
        }
        Text(stringResource(R.string.large_limit), modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            listOf(50, 100, 250, 500).forEach { v ->
                FilterChip(selected = largeMb == v, onClick = { largeMb = v; Prefs.setLargeMb(ctx, v) }, label = { Text("$v MB") })
            }
        }
        Text(stringResource(R.string.trash_keep), modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            listOf(3, 7, 14, 30).forEach { v ->
                FilterChip(selected = trashDays == v, onClick = { trashDays = v; Prefs.setTrashDays(ctx, v) }, label = { Text(stringResource(R.string.days_n, v)) })
            }
        }
        Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.dry_title))
                Text(stringResource(R.string.dry_sub), style = MaterialTheme.typography.bodySmall)
            }
            Switch(checked = dry, onCheckedChange = { dry = it; Prefs.setDryRun(ctx, it); Cleaner.dryRun = it })
        }
        OutlinedButton(onClick = { showLog = true }, modifier = Modifier.padding(top = 4.dp)) { Text(stringResource(R.string.log_btn)) }
        if (showLog) LogDialog { showLog = false }
        Text(stringResource(R.string.excl_title), modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
        excluded.sorted().forEach { p ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(p.removePrefix(rootDir.path), modifier = Modifier.weight(1f), maxLines = 1)
                TextButton(onClick = { excluded = excluded - p; Prefs.setExcluded(ctx, excluded) }) { Text(stringResource(R.string.remove)) }
            }
        }
        OutlinedButton(onClick = { picker = true }, modifier = Modifier.padding(top = 4.dp)) { Text(stringResource(R.string.excl_add)) }
        if (picker) FolderPicker(
            onPick = { excluded = excluded + it.path; Prefs.setExcluded(ctx, excluded) },
            onDismiss = { picker = false }
        )
    }
}
