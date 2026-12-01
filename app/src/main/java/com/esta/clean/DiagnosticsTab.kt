package com.esta.clean

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.esta.clean.health.Collector
import com.esta.clean.health.Monitor
import com.esta.clean.health.Report
import io.flutter.embedding.android.FlutterActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/* ================= تبويب التشخيص (وحدة Flutter + تنبيهات + تقرير) ================= */

@Composable
fun DiagnosticsTab() {
    val ctx = LocalContext.current
    var monitoring by remember { mutableStateOf(Monitor.isOn(ctx)) }
    var testSent by remember { mutableStateOf(false) }
    var sec by remember { mutableStateOf<Map<String, Any?>?>(null) }

    LaunchedEffect(Unit) {
        sec = withContext(Dispatchers.IO) { Collector.security(ctx.applicationContext) }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)
    ) {
        // ---------- الفحص الكامل (وحدة Flutter) ----------
        ElevatedCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text(stringResource(R.string.diag_full_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
                Text(stringResource(R.string.diag_full_body), style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(12.dp))
                Button(
                    onClick = {
                        val intent = FlutterActivity.NewEngineIntentBuilder(DiagnosticsActivity::class.java)
                            .initialRoute("/")
                            .build(ctx)
                        ctx.startActivity(intent)
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text(stringResource(R.string.diag_open_btn)) }
            }
        }

        // ---------- التقرير الشامل ----------
        ElevatedCard(Modifier.fillMaxWidth().padding(top = 12.dp)) {
            Column(Modifier.padding(16.dp)) {
                Text(stringResource(R.string.diag_report_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
                Text(stringResource(R.string.diag_report_body), style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(12.dp))
                OutlinedButton(onClick = { ctx.startActivity(Report.share(ctx)) }, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.report_share_btn))
                }
            }
        }

        // ---------- تنبيهات الجهاز (المراقبة الخلفية) ----------
        ElevatedCard(Modifier.fillMaxWidth().padding(top = 12.dp)) {
            Column(Modifier.padding(16.dp)) {
                Text(stringResource(R.string.diag_alerts_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
                Text(stringResource(R.string.diag_alerts_body), style = MaterialTheme.typography.bodySmall)
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.diag_monitoring), Modifier.weight(1f))
                    Switch(
                        checked = monitoring,
                        onCheckedChange = {
                            monitoring = it
                            if (it) Monitor.start(ctx.applicationContext) else Monitor.stop(ctx.applicationContext)
                        }
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { testSent = sendTestAlert(ctx) }) {
                        Text(stringResource(R.string.diag_test_alert))
                    }
                }
                if (testSent) Text(stringResource(R.string.diag_alert_test_done),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 6.dp))
            }
        }

        // ---------- الأمان السريع ----------
        ElevatedCard(Modifier.fillMaxWidth().padding(top = 12.dp)) {
            Column(Modifier.padding(16.dp)) {
                Text(stringResource(R.string.diag_security_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(8.dp))
                if (sec == null) {
                    CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                } else {
                    Text(line(sec, "adb", R.string.diag_sec_adb), style = MaterialTheme.typography.bodySmall)
                    Text(line(sec, "dev", R.string.diag_sec_dev), style = MaterialTheme.typography.bodySmall)
                    (sec?.get("patch") as? String)?.let {
                        Text(stringResource(R.string.report_patch, it), style = MaterialTheme.typography.bodySmall)
                    }
                    val a11y = (sec?.get("accessibility") as? List<*>)?.size ?: 0
                    val inst = (sec?.get("installers") as? List<*>)?.size ?: 0
                    Text(stringResource(R.string.report_a11y, a11y), style = MaterialTheme.typography.bodySmall)
                    Text(stringResource(R.string.report_installers, inst), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun line(sec: Map<String, Any?>?, key: String, res: Int): String =
    stringResource(res, if (sec?.get(key) == true) stringResource(R.string.report_on) else stringResource(R.string.report_off))

/** إرسال إشعار تجريبي والتحقق من نجاحه. */
private fun sendTestAlert(ctx: android.content.Context): Boolean =
    com.esta.clean.health.Alerts.notify(
        ctx.applicationContext, "test_${System.currentTimeMillis()}",
        com.esta.clean.R.string.alert_test_title,
        ctx.getString(com.esta.clean.R.string.alert_test_body))
