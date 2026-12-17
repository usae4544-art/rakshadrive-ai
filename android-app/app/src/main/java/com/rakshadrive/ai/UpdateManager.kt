package com.rakshadrive.ai

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

object UpdateManager {

    private const val RELEASES_LATEST_API =
        "https://api.github.com/repos/usae4544-art/rakshadrive-ai/releases/latest"

    fun checkLatestRelease(manual: Boolean, callback: (JSONObject) -> Unit) {
        Thread {
            val result = JSONObject()
            result.put("manual", manual)
            result.put("currentVersion", BuildConfig.VERSION_NAME)
            try {
                val conn = (URL(RELEASES_LATEST_API).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 8000
                    readTimeout = 8000
                    setRequestProperty("Accept", "application/vnd.github+json")
                    setRequestProperty("User-Agent", "RakshaDriveAI-Android/${BuildConfig.VERSION_NAME}")
                }

                if (conn.responseCode != 200) {
                    result.put("hasUpdate", false)
                    result.put("message", "No update release found (HTTP ${conn.responseCode}).")
                    callback(result)
                    return@Thread
                }

                val body = conn.inputStream.bufferedReader().use { it.readText() }
                val json = JSONObject(body)
                val tag = json.optString("tag_name", "")
                val notes = json.optString("body", "")
                val assets = json.optJSONArray("assets")

                var apkUrl = json.optString("html_url", "")
                if (assets != null) {
                    for (i in 0 until assets.length()) {
                        val asset = assets.getJSONObject(i)
                        if (asset.optString("name").endsWith(".apk", ignoreCase = true)) {
                            apkUrl = asset.optString("browser_download_url", apkUrl)
                            break
                        }
                    }
                }

                val newer = compareSemver(tag, BuildConfig.VERSION_NAME) > 0
                result.put("hasUpdate", newer)
                result.put("version", tag)
                result.put("notes", notes.take(180))
                result.put("downloadUrl", apkUrl)
                if (!newer) {
                    result.put("message", "Already on latest version v${BuildConfig.VERSION_NAME}.")
                }
                callback(result)
            } catch (e: Exception) {
                result.put("hasUpdate", false)
                result.put("message", "Update check failed: ${e.message}")
                callback(result)
            }
        }.start()
    }

    fun downloadAndInstallApk(activity: Activity, apkUrl: String, versionTag: String, onStatus: (String) -> Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !activity.packageManager.canRequestPackageInstalls()
        ) {
            onStatus("Allow 'Install unknown apps' for RakshaDrive AI, then tap Update Now again.")
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${activity.packageName}")
            )
            activity.startActivity(intent)
            return
        }

        if (!apkUrl.endsWith(".apk", ignoreCase = true) && !apkUrl.contains("/releases/download/")) {
            val browserIntent = Intent(Intent.ACTION_VIEW, Uri.parse(apkUrl))
            activity.startActivity(browserIntent)
            return
        }

        Thread {
            try {
                onStatus("Downloading RakshaDrive AI $versionTag...")
                val outFile = File(activity.cacheDir, "rakshadrive-update.apk")
                if (outFile.exists()) outFile.delete()

                var currentUrl = apkUrl
                var conn: HttpURLConnection
                var redirects = 0
                while (true) {
                    conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                        instanceFollowRedirects = false
                        connectTimeout = 15000
                        readTimeout = 30000
                        setRequestProperty("User-Agent", "RakshaDriveAI-Android/${BuildConfig.VERSION_NAME}")
                    }
                    val code = conn.responseCode
                    if (code in 300..399 && redirects < 6) {
                        val loc = conn.getHeaderField("Location") ?: break
                        conn.disconnect()
                        currentUrl = loc
                        redirects++
                    } else {
                        break
                    }
                }

                conn.inputStream.use { input ->
                    FileOutputStream(outFile).use { output ->
                        input.copyTo(output)
                    }
                }

                val apkUri = FileProvider.getUriForFile(
                    activity,
                    "${activity.packageName}.fileprovider",
                    outFile
                )

                val installIntent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(apkUri, "application/vnd.android.package-archive")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                activity.runOnUiThread {
                    activity.startActivity(installIntent)
                }
            } catch (e: Exception) {
                onStatus("APK download failed: ${e.message}")
            }
        }.start()
    }

    private fun compareSemver(a: String, b: String): Int {
        val pa = a.trim().removePrefix("v").removePrefix("V").split(".").map { it.toIntOrNull() ?: 0 }
        val pb = b.trim().removePrefix("v").removePrefix("V").split(".").map { it.toIntOrNull() ?: 0 }
        for (i in 0 until 3) {
            val va = pa.getOrElse(i) { 0 }
            val vb = pb.getOrElse(i) { 0 }
            if (va > vb) return 1
            if (va < vb) return -1
        }
        return 0
    }
}
