package com.rakshadrive.ai

import android.Manifest
import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.telephony.SmsManager
import android.webkit.GeolocationPermissions
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import org.json.JSONObject

class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView

    private val crashReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val action = intent?.action ?: return
            if (action == SafetyForegroundService.ACTION_CRASH_IMPACT) {
                val gForce = intent.getDoubleExtra(SafetyForegroundService.EXTRA_G_FORCE, 0.0)
                runOnUiThread {
                    webView.evaluateJavascript("window.onNativeCrashImpact && window.onNativeCrashImpact($gForce);", null)
                }
            } else if (action == SafetyForegroundService.ACTION_ACCEL_TELEMETRY) {
                val gForce = intent.getDoubleExtra(SafetyForegroundService.EXTRA_G_FORCE, 0.0)
                val ax = intent.getDoubleExtra(SafetyForegroundService.EXTRA_AX, 0.0)
                val ay = intent.getDoubleExtra(SafetyForegroundService.EXTRA_AY, 0.0)
                val az = intent.getDoubleExtra(SafetyForegroundService.EXTRA_AZ, 0.0)
                runOnUiThread {
                    webView.evaluateJavascript("window.onNativeAccelSample && window.onNativeAccelSample($gForce,$ax,$ay,$az);", null)
                }
            }
        }
    }

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        notifyPermissionsChanged()
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        requestSafetyPermissions()

        webView = WebView(this)
        webView.setLayerType(android.view.View.LAYER_TYPE_HARDWARE, null)
        setContentView(webView)

        val settings: WebSettings = webView.settings
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.allowFileAccess = true
        settings.allowContentAccess = true
        @Suppress("DEPRECATION")
        settings.allowFileAccessFromFileURLs = true
        @Suppress("DEPRECATION")
        settings.allowUniversalAccessFromFileURLs = true
        settings.mediaPlaybackRequiresUserGesture = false
        settings.setGeolocationEnabled(true)

        webView.addJavascriptInterface(AndroidSafetyBridge(), "AndroidSafetyBridge")

        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?
            ): Boolean {
                val url = request?.url?.toString() ?: return false
                if (url.startsWith("tel:") || url.startsWith("sms:") || url.startsWith("https://wa.me/") || url.startsWith("https://maps.google.com") || url.startsWith("https://www.google.com/maps") || url.startsWith("https://github.com/")) {
                    return try {
                        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                        true
                    } catch (_: Exception) {
                        false
                    }
                }
                return false
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                notifyPermissionsChanged()
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onPermissionRequest(request: PermissionRequest?) {
                runOnUiThread {
                    request?.grant(request.resources)
                }
            }

            override fun onGeolocationPermissionsShowPrompt(
                origin: String?,
                callback: GeolocationPermissions.Callback?
            ) {
                callback?.invoke(origin, true, false)
            }
        }

        webView.loadUrl("file:///android_asset/www/index.html")
    }

    override fun onResume() {
        super.onResume()
        val filter = IntentFilter().apply {
            addAction(SafetyForegroundService.ACTION_CRASH_IMPACT)
            addAction(SafetyForegroundService.ACTION_ACCEL_TELEMETRY)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(crashReceiver, filter, RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            registerReceiver(crashReceiver, filter)
        }
        notifyPermissionsChanged()
    }

    override fun onPause() {
        try {
            unregisterReceiver(crashReceiver)
        } catch (_: Exception) {
        }
        super.onPause()
    }

    private fun requiredPermissions(): Array<String> {
        val list = mutableListOf(
            Manifest.permission.CAMERA,
            Manifest.permission.RECORD_AUDIO,
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.CALL_PHONE,
            Manifest.permission.SEND_SMS
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            list.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        return list.toTypedArray()
    }

    private fun requestSafetyPermissions() {
        val missing = requiredPermissions().filter { !hasPermission(it) }
        if (missing.isNotEmpty()) {
            permissionLauncher.launch(missing.toTypedArray())
        }
    }

    private fun notifyPermissionsChanged() {
        if (!::webView.isInitialized) return
        runOnUiThread {
            webView.evaluateJavascript("window.onNativePermissions && window.onNativePermissions();", null)
        }
    }

    inner class AndroidSafetyBridge {

        @JavascriptInterface
        fun getAppVersion(): String = BuildConfig.VERSION_NAME

        @JavascriptInterface
        fun getPermissionStatus(): String {
            val canInstall = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                packageManager.canRequestPackageInstalls()
            } else {
                true
            }
            val notifOk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                hasPermission(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                true
            }
            return JSONObject().apply {
                put("version", BuildConfig.VERSION_NAME)
                put("camera", hasPermission(Manifest.permission.CAMERA))
                put("location", hasPermission(Manifest.permission.ACCESS_FINE_LOCATION) || hasPermission(Manifest.permission.ACCESS_COARSE_LOCATION))
                put("call", hasPermission(Manifest.permission.CALL_PHONE))
                put("sms", hasPermission(Manifest.permission.SEND_SMS))
                put("notifications", notifOk)
                put("installPackages", canInstall)
            }.toString()
        }

        @JavascriptInterface
        fun requestAllPermissions() {
            runOnUiThread {
                requestSafetyPermissions()
            }
        }

        @JavascriptInterface
        fun setMonitoringActive(active: Boolean) {
            val svcIntent = Intent(this@MainActivity, SafetyForegroundService::class.java)
            if (active) {
                ContextCompat.startForegroundService(this@MainActivity, svcIntent)
            } else {
                stopService(svcIntent)
            }
        }

        @JavascriptInterface
        fun boostAlarmVolume() {
            try {
                val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
                val maxVol = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                am.setStreamVolume(AudioManager.STREAM_MUSIC, (maxVol * 0.92).toInt().coerceAtLeast(1), 0)
            } catch (_: Exception) {
            }
        }

        @JavascriptInterface
        fun checkForUpdates(manual: Boolean) {
            UpdateManager.checkLatestRelease(manual) { info ->
                runOnUiThread {
                    val escaped = JSONObject.quote(info.toString())
                    webView.evaluateJavascript("window.onNativeUpdateInfo && window.onNativeUpdateInfo($escaped);", null)
                }
            }
        }

        @JavascriptInterface
        fun downloadAndInstallUpdate(downloadUrl: String, versionTag: String) {
            UpdateManager.downloadAndInstallApk(this@MainActivity, downloadUrl, versionTag) { statusMsg ->
                runOnUiThread {
                    Toast.makeText(this@MainActivity, statusMsg, Toast.LENGTH_LONG).show()
                }
            }
        }

        @JavascriptInterface
        fun dispatchEmergency(jsonPayload: String): String {
            return try {
                val root = JSONObject(jsonPayload)
                val actions = root.optJSONArray("actions") ?: return """{"ok":false}"""
                var smsSent = 0
                var callStarted = false

                for (i in 0 until actions.length()) {
                    val act = actions.getJSONObject(i)
                    val channel = act.optString("channel")
                    val phone = act.optString("phone")
                    val message = act.optString("message")
                    val url = act.optString("url")

                    if (channel == "sms" && phone.isNotEmpty() && hasPermission(Manifest.permission.SEND_SMS)) {
                        val smsManager = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            applicationContext.getSystemService(SmsManager::class.java)
                        } else {
                            @Suppress("DEPRECATION")
                            SmsManager.getDefault()
                        }
                        val parts = smsManager.divideMessage(message)
                        smsManager.sendMultipartTextMessage(phone, null, parts, null, null)
                        smsSent++
                    } else if (channel == "call" && phone.isNotEmpty() && !callStarted) {
                        val intentAction = if (hasPermission(Manifest.permission.CALL_PHONE)) {
                            Intent.ACTION_CALL
                        } else {
                            Intent.ACTION_DIAL
                        }
                        val callIntent = Intent(intentAction, Uri.parse("tel:$phone")).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        startActivity(callIntent)
                        callStarted = true
                    } else if (channel == "whatsapp" && url.isNotEmpty()) {
                        val waIntent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        startActivity(waIntent)
                    }
                }
                """{"ok":true,"smsSent":$smsSent,"callStarted":$callStarted}"""
            } catch (e: Exception) {
                """{"ok":false,"error":"${e.message?.replace("\"", "'")}"}"""
            }
        }
    }

    private fun hasPermission(permission: String): Boolean {
        return ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED
    }
}
