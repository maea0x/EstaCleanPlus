package com.esta.clean

import io.flutter.embedding.android.FlutterActivity
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.plugin.common.MethodChannel

/**
 * شاشات التشخيص الكامل (وحدة Flutter المأخوذة من Phone Doctor):
 * لوحة عامة، بطارية متقدمة، شبكة، أدوات فحص، سجل — داخل نفس APK.
 *
 * تسجّل نفس قناة Phone Doctor حتى تعمل كود Dart كما هو.
 */
class DiagnosticsActivity : FlutterActivity() {

    override fun configureFlutterEngine(flutterEngine: FlutterEngine) {
        super.configureFlutterEngine(flutterEngine)
        MethodChannel(flutterEngine.dartExecutor.binaryMessenger, com.esta.clean.health.HealthChannel.NAME)
            .setMethodCallHandler { call, result ->
                com.esta.clean.health.HealthChannel.handle(call, result, applicationContext)
            }
    }
}
