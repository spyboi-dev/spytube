package com.spytube.app.models

import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.core.content.FileProvider
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.spytube.app.api.DohTunnel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File

object UpdateManager {
    private const val TAG = "UpdateManager"

    // ── Website update check (spytube.in) ──
    private const val SPYTUBE_VERSION_API = "https://spytube.in/api/version"
    private const val DEFAULT_URL = "https://spytube.in/api/download"
    const val WEBSITE_URL = "https://spytube.in"

    private const val PREFS_NAME = "update_manager"
    private const val KEY_PENDING_DOWNLOAD_ID = "pending_download_id"
    private const val UPDATE_SUB_PATH = "updates/SPYTube-update.apk"

    enum class UpdateState {
        NO_UPDATE,
        OPTIONAL_UPDATE,
        FORCE_UPDATE
    }

    data class UpdateInfo(
        val state: UpdateState,
        val updateUrl: String = DEFAULT_URL,
        val forceMessage: String = "A new version of SPYTube is available.",
        val latestVersionName: String = ""
    )

    // ── spytube.in/api/version JSON ──
    private fun checkSpyTubeApi(currentVersionName: String, currentVersionCode: Int): UpdateInfo? {
        return try {
            val req = Request.Builder()
                .url(SPYTUBE_VERSION_API)
                .header("User-Agent", "SPYTube-Android")
                .build()
            val body = DohTunnel.client.newCall(req).execute().use { res ->
                if (!res.isSuccessful) return null
                res.body?.string() ?: return null
            }
            val json = JsonParser.parseString(body).asJsonObject

            val apiVersionName = json.stringOrNull("latest_version_name")
                ?.trim()?.removePrefix("v")?.removePrefix("V") ?: ""
            val apiVersionCode = json.intOrNull("latest_version_code") ?: 1
            val apiUrl = json.stringOrNull("update_url")?.trim()?.takeIf { it.startsWith("https://") }
                ?: DEFAULT_URL
            val apiMsg = json.stringOrNull("update_message")?.trim() ?: ""
            val apiForce = json.booleanOrNull("is_force_update") ?: false

            val hasSemVerUpdate = apiVersionName.isNotBlank() && isUpdateAvailable(currentVersionName, apiVersionName)
            val hasCodeUpdate = apiVersionCode > currentVersionCode

            if (hasSemVerUpdate || hasCodeUpdate) {
                val bestVersion = apiVersionName.ifBlank { "$apiVersionCode" }
                val bestMsg = apiMsg.ifBlank {
                    "SPYTube v$bestVersion is available with improvements and bug fixes."
                }
                val state = if (apiForce) UpdateState.FORCE_UPDATE else UpdateState.OPTIONAL_UPDATE

                Log.i(TAG, "SpyTube API: update found — current=$currentVersionName, latest=$bestVersion, force=$apiForce")
                UpdateInfo(
                    state = state,
                    updateUrl = apiUrl,
                    forceMessage = bestMsg,
                    latestVersionName = bestVersion
                )
            } else {
                Log.i(TAG, "SpyTube API: no update — current=$currentVersionName, remote=$apiVersionName/$apiVersionCode")
                UpdateInfo(UpdateState.NO_UPDATE)
            }
        } catch (e: Exception) {
            Log.w(TAG, "SpyTube API version check failed: ${e.message}")
            null
        }
    }

    // ── Public entry point ──
    fun checkForUpdate(context: Context, onResult: (UpdateInfo) -> Unit) {
        val currentVersionName = getAppVersionName(context)
        val currentVersionCode = getAppVersionCode(context)

        // Reconcile a download that finished while the process was dead.
        reconcilePendingDownload(context)

        CoroutineScope(Dispatchers.IO).launch {
            val result = checkSpyTubeApi(currentVersionName, currentVersionCode)
            val finalInfo = result ?: UpdateInfo(UpdateState.NO_UPDATE)

            withContext(Dispatchers.Main) {
                onResult(finalInfo)
            }
        }
    }

    // ── Semver comparison ──
    private fun isUpdateAvailable(current: String, latest: String): Boolean {
        try {
            val cleanCurrent = current.trim().removePrefix("v").removePrefix("V")
            val cleanLatest = latest.trim().removePrefix("v").removePrefix("V")
            val currentParts = cleanCurrent.split(".").map { it.toIntOrNull() ?: 0 }
            val latestParts = cleanLatest.split(".").map { it.toIntOrNull() ?: 0 }
            val length = maxOf(currentParts.size, latestParts.size)

            for (i in 0 until length) {
                val c = if (i < currentParts.size) currentParts[i] else 0
                val l = if (i < latestParts.size) latestParts[i] else 0
                if (l > c) return true
                if (l < c) return false
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error comparing versions: $current vs $latest", e)
        }
        return false
    }

    // ── Download & Install APK ──
    fun downloadAndInstall(context: Context, url: String, onDownloadFinished: (Boolean) -> Unit) {
        val safeUrl = if (url.startsWith("https://")) url else DEFAULT_URL

        try {
            android.widget.Toast.makeText(context, "Downloading update...", android.widget.Toast.LENGTH_SHORT).show()

            val file = File(context.getExternalFilesDir(null), UPDATE_SUB_PATH)
            if (file.exists()) file.delete()

            val request = DownloadManager.Request(Uri.parse(safeUrl))
                .setTitle("SPYTube Update")
                .setDescription("Downloading latest version...")
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setDestinationInExternalFilesDir(context, null, UPDATE_SUB_PATH)
                .setAllowedOverMetered(true)
                .setAllowedOverRoaming(true)

            val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            val downloadId = manager.enqueue(request)
            prefs(context).edit().putLong(KEY_PENDING_DOWNLOAD_ID, downloadId).apply()

            val receiver = object : BroadcastReceiver() {
                override fun onReceive(ctx: Context, intent: Intent) {
                    val id = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1)
                    if (id != downloadId) return
                    ctx.unregisterReceiver(this)
                    prefs(ctx).edit().remove(KEY_PENDING_DOWNLOAD_ID).apply()
                    handleDownloadResult(ctx, manager, downloadId, onDownloadFinished)
                }
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.registerReceiver(
                    receiver,
                    IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE),
                    Context.RECEIVER_NOT_EXPORTED
                )
            } else {
                context.registerReceiver(
                    receiver,
                    IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE)
                )
            }
        } catch (e: Exception) {
            Log.e(TAG, "Download failed", e)
            android.widget.Toast.makeText(context, "Download failed.", android.widget.Toast.LENGTH_LONG).show()
            onDownloadFinished(false)
        }
    }

    private fun reconcilePendingDownload(context: Context) {
        val pendingId = prefs(context).getLong(KEY_PENDING_DOWNLOAD_ID, -1L)
        if (pendingId == -1L) return
        val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        val status = queryStatus(manager, pendingId)
        when (status) {
            DownloadManager.STATUS_SUCCESSFUL -> {
                prefs(context).edit().remove(KEY_PENDING_DOWNLOAD_ID).apply()
                val file = File(context.getExternalFilesDir(null), UPDATE_SUB_PATH)
                if (file.exists()) installApk(context, file)
            }
            DownloadManager.STATUS_FAILED -> {
                prefs(context).edit().remove(KEY_PENDING_DOWNLOAD_ID).apply()
            }
            // Still running or unknown: leave the record for the receiver/next launch.
        }
    }

    private fun handleDownloadResult(
        context: Context,
        manager: DownloadManager,
        downloadId: Long,
        onDownloadFinished: (Boolean) -> Unit
    ) {
        when (queryStatus(manager, downloadId)) {
            DownloadManager.STATUS_SUCCESSFUL -> {
                val downloadFile = File(context.getExternalFilesDir(null), UPDATE_SUB_PATH)
                if (downloadFile.exists()) {
                    installApk(context, downloadFile)
                    onDownloadFinished(true)
                } else {
                    android.widget.Toast.makeText(context, "The update file didn't finish downloading. Tap update to retry.", android.widget.Toast.LENGTH_LONG).show()
                    onDownloadFinished(false)
                }
            }
            DownloadManager.STATUS_FAILED -> {
                Log.e(TAG, "Update download failed")
                android.widget.Toast.makeText(context, "Download failed.", android.widget.Toast.LENGTH_LONG).show()
                onDownloadFinished(false)
            }
            else -> {
                android.widget.Toast.makeText(context, "Couldn't check the download. Tap update to retry.", android.widget.Toast.LENGTH_SHORT).show()
                onDownloadFinished(false)
            }
        }
    }

    private fun queryStatus(manager: DownloadManager, downloadId: Long): Int {
        val query = DownloadManager.Query().setFilterById(downloadId)
        manager.query(query).use { cursor ->
            if (cursor.moveToFirst()) {
                val statusIndex = cursor.getColumnIndex(DownloadManager.COLUMN_STATUS)
                if (statusIndex >= 0) return cursor.getInt(statusIndex)
            }
        }
        return -1
    }

    fun openWebsite(context: Context) {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(WEBSITE_URL))
        context.startActivity(intent)
    }

    private fun installApk(context: Context, file: File) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                !context.packageManager.canRequestPackageInstalls()
            ) {
                android.widget.Toast.makeText(
                    context,
                    "Allow SPYTube to install updates, then tap update again.",
                    android.widget.Toast.LENGTH_LONG
                ).show()
                val settingsIntent = Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${context.packageName}")
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(settingsIntent)
                return
            }
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (e: Exception) {
            Log.e(TAG, "Install failed", e)
            android.widget.Toast.makeText(context, "Could not open the installer.", android.widget.Toast.LENGTH_LONG).show()
        }
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun getAppVersionCode(context: Context): Int {
        return try {
            val pInfo = context.packageManager.getPackageInfo(context.packageName, 0)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                pInfo.longVersionCode.toInt()
            } else {
                @Suppress("DEPRECATION")
                pInfo.versionCode
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to get version code", e)
            1
        }
    }

    private fun getAppVersionName(context: Context): String {
        return try {
            val pInfo = context.packageManager.getPackageInfo(context.packageName, 0)
            pInfo.versionName ?: "1.0"
        } catch (e: Exception) {
            Log.e(TAG, "Failed to get version name", e)
            "1.0"
        }
    }
}

// ── JsonNull-safe accessors ──
private fun JsonObject.stringOrNull(key: String): String? {
    val el = get(key) ?: return null
    return if (el.isJsonPrimitive && el.asJsonPrimitive.isString) el.asString else null
}

private fun JsonObject.intOrNull(key: String): Int? {
    val el = get(key) ?: return null
    return if (el.isJsonPrimitive && el.asJsonPrimitive.isNumber) el.asInt else null
}

private fun JsonObject.booleanOrNull(key: String): Boolean? {
    val el = get(key) ?: return null
    return if (el.isJsonPrimitive && el.asJsonPrimitive.isBoolean) el.asBoolean else null
}
