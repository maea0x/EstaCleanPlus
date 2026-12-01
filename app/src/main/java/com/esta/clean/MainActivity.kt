package com.esta.clean

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.StatFs
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class MainViewModel : ViewModel() {
    val scanning get() = ScanState.scanning
    val progress get() = ScanState.progress
    val dir get() = ScanState.dir
    var items by mutableStateOf<List<Item>>(emptyList()); private set
    var selected by mutableStateOf<Set<File>>(emptySet()); private set
    var result by mutableStateOf<DeleteResult?>(null); private set

    init {
        viewModelScope.launch {
            snapshotFlow { ScanState.version }.collect { v ->
                if (v > 0) {
                    items = ScanState.items
                    selected = items.filter { it.category.safe }.map { it.file }.toSet()
                }
            }
        }
    }

    fun scan(ctx: Context, similar: Boolean) {
        result = null
        ContextCompat.startForegroundService(ctx, Intent(ctx, ScanService::class.java).putExtra("similar", similar))
    }
    fun cancel() { ScanState.cancel() }
    fun toggle(f: File) { selected = if (f in selected) selected - f else selected + f }
    fun clean(ctx: Context) {
        viewModelScope.launch {
            val sel = items.filter { it.file in selected }
            val r = Cleaner.delete(sel)
            result = r
            if (!r.dry) {
                Prefs.setLastClean(ctx, System.currentTimeMillis(), r.freed, r.trashed)
                items = items - sel.toSet(); selected = emptySet()
            }
        }
    }
}

class MainActivity : ComponentActivity() {
    private var granted by mutableStateOf(false)
    override fun attachBaseContext(base: Context) { super.attachBaseContext(Lang.wrap(base)) }
    override fun onResume() { super.onResume(); granted = Environment.isExternalStorageManager() }
    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        Cleaner.dryRun = Prefs.dryRun(this)
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 7)
        setContent {
            MaterialTheme(colorScheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()) {
                CompositionLocalProvider(LocalLayoutDirection provides (if (resources.configuration.layoutDirection == android.view.View.LAYOUT_DIRECTION_RTL) LayoutDirection.Rtl else LayoutDirection.Ltr)) {
                    Surface(Modifier.fillMaxSize()) {
                        if (granted) AppScreen() else PermissionScreen {
                            startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName")))
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun PermissionScreen(onGrant: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Text("Esta Clean+", style = MaterialTheme.typography.headlineLarge)
        Spacer(Modifier.height(12.dp))
        Text(stringResource(R.string.perm_body))
        Spacer(Modifier.height(24.dp))
        Button(onClick = onGrant) { Text(stringResource(R.string.perm_grant)) }
    }
}

@Composable
fun AppScreen(vm: MainViewModel = viewModel()) {
    var tab by remember { mutableIntStateOf(0) }
    val tabs = listOf(
        "🏠" to R.string.tab_home, "🧹" to R.string.tab_clean, "🩺" to R.string.tab_diag,
        "🗺️" to R.string.tab_space, "💬" to R.string.tab_chat, "📱" to R.string.tab_apps, "🗑️" to R.string.tab_trash
    )
    Scaffold(topBar = {
        ScrollableTabRow(selectedTabIndex = tab, edgePadding = 8.dp) {
            tabs.forEachIndexed { i, (ic, t) ->
                Tab(selected = tab == i, onClick = { tab = i }, text = { Text("$ic ${stringResource(t)}", maxLines = 1) })
            }
        }
    }) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            when (tab) {
                0 -> UnifiedHomeTab(vm) { tab = 2 }
                1 -> CleanTab(vm)
                2 -> DiagnosticsTab()
                3 -> ExplorerTab()
                4 -> ChatTab()
                5 -> AppsTab()
                else -> TrashTab()
            }
        }
    }
}

@Composable
fun ItemRow(item: Item, checked: Boolean, onToggle: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked = checked, onCheckedChange = { _ -> onToggle() })
        if (item.file.extension.lowercase() in IMG_EXT) {
            AsyncImage(model = item.file, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.size(48.dp))
            Spacer(Modifier.width(8.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(item.file.name, maxLines = 1)
            Text("${fmt(item.size)} • ${item.file.parent}", style = MaterialTheme.typography.bodySmall, maxLines = 1)
        }
    }
}

@Composable
fun CleanTab(vm: MainViewModel) {
    val ctx = LocalContext.current
    var similar by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { vm.scan(ctx, similar) }, enabled = !vm.scanning, modifier = Modifier.weight(1f)) {
                Text(if (vm.scanning) stringResource(R.string.scan_running_n, vm.progress) else stringResource(R.string.scan_start))
            }
            if (vm.scanning) OutlinedButton(onClick = { vm.cancel() }) { Text(stringResource(R.string.cancel)) }
        }
        if (vm.scanning) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
            Text(vm.dir.removePrefix(Environment.getExternalStorageDirectory().path), style = MaterialTheme.typography.bodySmall, maxLines = 1)
            Text(stringResource(R.string.scan_background), style = MaterialTheme.typography.bodySmall)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = similar, onCheckedChange = { similar = it })
            Text(stringResource(R.string.scan_similar))
        }
        vm.result?.let { Text(it.text(), color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(bottom = 8.dp)) }
        val grouped = vm.items.groupBy { it.category }
        LazyColumn(Modifier.weight(1f)) {
            grouped.forEach { (cat, list) ->
                item(key = cat.name) {
                    Text(stringResource(R.string.cat_header, stringResource(cat.titleRes), fmt(list.sumOf { it.size }), list.size),
                        style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 12.dp, bottom = 4.dp))
                }
                items(list.take(200), key = { "${it.category}${it.file.path}" }) { item ->
                    ItemRow(item, item.file in vm.selected) { vm.toggle(item.file) }
                }
            }
        }
        if (vm.items.isNotEmpty()) {
            val total = vm.items.filter { it.file in vm.selected }.sumOf { it.size }
            val selItems = vm.items.filter { it.file in vm.selected }
            Button(onClick = { confirm = true }, enabled = selItems.isNotEmpty(), modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.delete_selected, fmt(total))) }
            if (confirm) ConfirmDialog(stringResource(R.string.confirm_delete_title), summarize(selItems).text(), stringResource(R.string.confirm), { vm.clean(ctx) }) { confirm = false }
        }
    }
}

@Composable
fun ChatTab() {
    val apps = remember { Chats.apps() }
    if (apps.isEmpty()) {
        Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
            Text(stringResource(R.string.chat_none))
        }
    } else ChatContent(apps)
}

@Composable
fun ChatContent(apps: List<ChatApp>) {
    val scope = rememberCoroutineScope()
    var app by remember { mutableIntStateOf(0) }
    var buckets by remember { mutableStateOf<List<Bucket>>(emptyList()) }
    var bucket by remember { mutableStateOf<Bucket?>(null) }
    var age by remember { mutableIntStateOf(0) }
    var files by remember { mutableStateOf<List<Item>>(emptyList()) }
    var sel by remember { mutableStateOf<Set<File>>(emptySet()) }
    var msg by remember { mutableStateOf<DeleteResult?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var askDelete by remember { mutableStateOf(false) }
    LaunchedEffect(app, reload) { buckets = Chats.buckets(apps[app]) }
    LaunchedEffect(bucket, age, reload) { sel = emptySet(); files = bucket?.let { Chats.files(it, age) } ?: emptyList() }

    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            apps.forEachIndexed { i, a -> FilterChip(selected = app == i, onClick = { app = i; bucket = null }, label = { Text(stringResource(a.nameRes)) }) }
        }
        Row(Modifier.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(0, 30, 90, 180).forEach { d ->
                FilterChip(selected = age == d, onClick = { age = d }, label = { Text(if (d == 0) stringResource(R.string.age_all) else stringResource(R.string.age_days, d)) })
            }
        }
        msg?.let { Text(it.text(), color = MaterialTheme.colorScheme.primary) }
        if (askDelete) ConfirmDialog(
            stringResource(R.string.confirm_delete_title), summarize(files.filter { it.file in sel }).text(), stringResource(R.string.confirm),
            { scope.launch { msg = Cleaner.delete(files.filter { it.file in sel }); reload++ } }
        ) { askDelete = false }
        LazyColumn(Modifier.weight(1f)) {
            items(buckets, key = { it.dir.path }) { b ->
                Row(Modifier.fillMaxWidth().clickable { bucket = b }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = bucket?.dir == b.dir, onClick = { bucket = b })
                    Column {
                        Text(b.name.removePrefix("WhatsApp ").removePrefix("Telegram "))
                        Text(stringResource(R.string.chat_bucket_line, fmt(b.size), b.count), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            if (files.isNotEmpty()) {
                item { Text(stringResource(R.string.chat_files, files.size), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 12.dp)) }
                items(files.take(500), key = { it.file.path }) { f ->
                    ItemRow(f, f.file in sel) { sel = if (f.file in sel) sel - f.file else sel + f.file }
                }
            }
        }
        if (files.isNotEmpty()) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { sel = files.map { it.file }.toSet() }, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.select_all)) }
                Button(
                    onClick = { askDelete = true },
                    enabled = sel.isNotEmpty(), modifier = Modifier.weight(1f)
                ) { Text(stringResource(R.string.delete_n, fmt(files.filter { it.file in sel }.sumOf { it.size }))) }
            }
        }
    }
}

@Composable
fun AppsTab() {
    val ctx = LocalContext.current
    var apps by remember { mutableStateOf<List<AppInfo>>(emptyList()) }
    LaunchedEffect(Unit) { apps = withContext(Dispatchers.IO) { loadApps(ctx) } }
    LazyColumn(Modifier.fillMaxSize().padding(16.dp)) {
        items(apps, key = { it.pkg }) { a ->
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(a.label, maxLines = 1)
                    Text(fmt(a.size), style = MaterialTheme.typography.bodySmall)
                }
                TextButton(onClick = { ctx.startActivity(Intent(Intent.ACTION_DELETE, Uri.parse("package:${a.pkg}"))) }) { Text(stringResource(R.string.remove)) }
            }
        }
    }
}

@Composable
fun TrashTab() {
    val scope = rememberCoroutineScope()
    var tick by remember { mutableIntStateOf(0) }
    var askEmpty by remember { mutableStateOf(false) }
    var entries by remember { mutableStateOf<List<TrashEntry>>(emptyList()) }
    LaunchedEffect(tick) { entries = withContext(Dispatchers.IO) { Trash.list().sortedByDescending { it.time } } }
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Text(stringResource(R.string.trash_title, fmt(entries.sumOf { it.size }), entries.size), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.trash_auto, Prefs.trashDays(LocalContext.current)), style = MaterialTheme.typography.bodySmall)
        Button(
            enabled = entries.isNotEmpty(),
            onClick = { askEmpty = true },
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)
        ) { Text(stringResource(R.string.trash_empty_btn)) }
        if (askEmpty) ConfirmDialog(
            stringResource(R.string.trash_empty_btn), stringResource(R.string.trash_empty_body, entries.size, fmt(entries.sumOf { it.size })), stringResource(R.string.trash_empty_confirm),
            { scope.launch(Dispatchers.IO) { Trash.purge(entries); tick++ } }
        ) { askEmpty = false }
        LazyColumn(Modifier.weight(1f)) {
            items(entries, key = { it.id }) { e ->
                val f = File(e.orig)
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(f.name, maxLines = 1)
                        Text("${fmt(e.size)} • ${f.parent}", style = MaterialTheme.typography.bodySmall, maxLines = 1)
                    }
                    TextButton(onClick = { scope.launch(Dispatchers.IO) { Trash.restore(e); tick++ } }) { Text(stringResource(R.string.restore)) }
                    TextButton(onClick = { scope.launch(Dispatchers.IO) { Trash.purge(listOf(e)); tick++ } }) { Text(stringResource(R.string.delete)) }
                }
            }
        }
    }
}

@Composable
fun ConfirmDialog(title: String, body: String, confirmText: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(body) },
        confirmButton = { TextButton(onClick = { onConfirm(); onDismiss() }) { Text(confirmText) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } }
    )
}

@Composable
fun FolderPicker(onPick: (File) -> Unit, onDismiss: () -> Unit) {
    val rootDir = Environment.getExternalStorageDirectory()
    var cur by remember { mutableStateOf(rootDir) }
    val subs = remember(cur) { cur.listFiles { f -> f.isDirectory }?.sortedBy { it.name.lowercase() } ?: emptyList() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(cur.path.removePrefix(rootDir.path).ifEmpty { "/" }, maxLines = 1) },
        text = {
            LazyColumn(Modifier.heightIn(max = 360.dp)) {
                if (cur != rootDir) item { TextButton(onClick = { cur = cur.parentFile ?: rootDir }) { Text(stringResource(R.string.picker_up)) } }
                items(subs, key = { it.path }) { d ->
                    TextButton(onClick = { cur = d }, modifier = Modifier.fillMaxWidth()) { Text("📁 ${d.name}", maxLines = 1) }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onPick(cur); onDismiss() }, enabled = cur != rootDir) { Text(stringResource(R.string.picker_exclude)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } }
    )
}

@Composable
fun LogDialog(onDismiss: () -> Unit) {
    var tick by remember { mutableIntStateOf(0) }
    var entries by remember { mutableStateOf<List<LogEntry>>(emptyList()) }
    LaunchedEffect(tick) { entries = withContext(Dispatchers.IO) { OpLog.read() } }
    val df = remember { java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.getDefault()) }
    val labels = mapOf("DELETE" to R.string.log_delete, "TRASH" to R.string.log_trash, "DRY" to R.string.log_dry, "RESTORE" to R.string.log_restore, "PURGE" to R.string.log_purge)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.log_title)) },
        text = {
            if (entries.isEmpty()) Text(stringResource(R.string.log_empty))
            else LazyColumn(Modifier.heightIn(max = 400.dp)) {
                items(entries) { e ->
                    Column(Modifier.padding(vertical = 4.dp)) {
                        Text("${labels[e.action]?.let { stringResource(it) } ?: e.action} • ${fmt(e.size)} • ${df.format(e.time)}", style = MaterialTheme.typography.bodySmall)
                        Text(e.path, style = MaterialTheme.typography.bodySmall, maxLines = 2)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) } },
        dismissButton = { TextButton(onClick = { OpLog.clear(); tick++ }) { Text(stringResource(R.string.log_clear)) } }
    )
}

@Composable
fun ExplorerTab() {
    val root = remember { Environment.getExternalStorageDirectory() }
    var cur by remember { mutableStateOf(root) }
    var nodes by remember { mutableStateOf<List<Node>?>(null) }
    LaunchedEffect(cur) { nodes = null; nodes = Explorer.children(cur) }
    Column(Modifier.fillMaxSize().padding(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(enabled = cur != root, onClick = { cur = cur.parentFile ?: root }) { Text("⬆️") }
            Text(cur.path.removePrefix(root.path).ifEmpty { "/" }, Modifier.weight(1f), maxLines = 1)
            nodes?.let { Text(fmt(it.sumOf { n -> n.size })) }
        }
        val list = nodes
        if (list == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator()
                    Text(stringResource(R.string.explorer_calc), modifier = Modifier.padding(top = 8.dp))
                }
            }
        } else if (list.isEmpty()) {
            Text(stringResource(R.string.explorer_empty), modifier = Modifier.padding(16.dp))
        } else {
            BoxWithConstraints(Modifier.fillMaxWidth().weight(1f).padding(top = 8.dp)) {
                val top = list.take(40)
                val cells = remember(top, maxWidth, maxHeight) { layoutTreemap(top, maxWidth.value, maxHeight.value) }
                cells.forEachIndexed { i, c ->
                    Box(
                        Modifier.offset(c.x.dp, c.y.dp).size(c.w.dp, c.h.dp)
                            .background(Color.hsv((i * 47f) % 360f, 0.45f, 0.9f))
                            .border(1.dp, Color.White)
                            .clickable(enabled = c.node.file.isDirectory) { cur = c.node.file }
                            .padding(3.dp)
                    ) {
                        if (c.w > 64 && c.h > 40) Column {
                            Text(c.node.file.name, fontSize = 11.sp, color = Color.Black, maxLines = 1)
                            Text(fmt(c.node.size), fontSize = 10.sp, color = Color.Black)
                        }
                    }
                }
            }
        }
    }
}

fun Context.findActivity(): Activity? {
    var c: Context = this
    while (c is ContextWrapper) { if (c is Activity) return c; c = c.baseContext }
    return null
}

@Composable
fun DeleteResult.text(): String {
    if (dry) return stringResource(R.string.res_dry, fmt(simulated))
    val a = stringResource(R.string.res_freed, fmt(freed))
    return if (trashed > 0) a + " • " + stringResource(R.string.res_trashed, fmt(trashed)) else a
}

@Composable
fun Summary.text(): String {
    val lines = mutableListOf<String>()
    if (permCount > 0) lines += stringResource(R.string.sum_permanent, permCount, fmt(permSize))
    if (trashCount > 0) lines += stringResource(R.string.sum_trash, trashCount, fmt(trashSize))
    lines += ""
    byCategory.forEach { (c, n) -> lines += stringResource(R.string.sum_cat_line, stringResource(c.titleRes), n) }
    return lines.joinToString("\n")
}
