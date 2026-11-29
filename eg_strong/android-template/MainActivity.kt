package com.egyshow.egstrong

import android.content.Intent
import android.net.Uri
import io.flutter.embedding.android.FlutterActivity
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.plugin.common.MethodChannel

class MainActivity : FlutterActivity() {
    override fun configureFlutterEngine(flutterEngine: FlutterEngine) {
        super.configureFlutterEngine(flutterEngine)
        MethodChannel(flutterEngine.dartExecutor.binaryMessenger, "com.egyshow.egstrong/player").setMethodCallHandler { call, result ->
            if (call.method != "play") { result.notImplemented(); return@setMethodCallHandler }
            val uri = Uri.parse(call.arguments as? String ?: "")
            if (uri.scheme != "https" || uri.host.isNullOrEmpty() || uri.userInfo != null || uri.fragment != null) {
                result.error("INVALID_URL", "A direct HTTPS media URL is required", null)
                return@setMethodCallHandler
            }
            try {
                startActivity(Intent(Intent.ACTION_VIEW, uri).setPackage("com.egyshow.player"))
                result.success(true)
            } catch (_: android.content.ActivityNotFoundException) {
                result.error("PLAYER_UNAVAILABLE", "Install a compatible EGY Player version", null)
            }
        }
    }
}
