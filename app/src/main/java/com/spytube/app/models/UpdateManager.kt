package com.spytube.app.models

import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.core.content.FileProvider
import com.google.firebase.remoteconfig.FirebaseRemoteConfig
import com.google.firebase.remoteconfig.FirebaseRemoteConfigSettings
import com.google.gson.JsonParser
import com.spytube.app.api.DohTunnel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File

object UpdateManager {
    private const val TAG = "UpdateManager"

    // ── Firebase Remote Config keys ──
    private const val KEY_LATEST_VERSION = "latest_version_code"
    private const val KEY_LATEST_VERSION_NAME = "latest_version_name"
    private const val KEY_UPDATE_URL = "update_url"
    private const val KEY_UPDATE_MESSAGE = "update_message"
    private const val KEY_IS_FORCE_UPDATE = "is_force_update"

    // ── Fallback: spytube.in version API ──
    private const val SPYTUBE_VERSION_API = "https://spytube.in/api/version"

    // ── Download / website URLs ──
    private const val DEFAULT_URL = "https://spytube.in/api/download"
    const val WEBSITE_URL = "https://spytube.in"

    enum class UpdateState {
        NO_UPDATE,
        OPTIONAL_UPDATE,
        FORCE_UPDATE
    }

    data class UpdateInfo(
        val state: UpdateState,
        val updateUrl: String = DEFAULT_URL,
        val forceMessage: String = "A new version of SPYTube is available with important improvements and bug fixes.",
        val latestVersionName: String = ""
    )

    // ── Primary: Firebase Remote Config ──
    private suspend fun checkFirebase(currentVersionName: String, currentVersionCode: Int): UpdateInfo? {
        return try {
            val remoteConfig = FirebaseRemoteConfig.getInstance()
            val configSettings = FirebaseRemoteConfigSettings.Builder()
                .setMinimumFetchIntervalInSeconds(0)
                .build()
            remoteConfig.setConfigSettingsAsync(configSettings).await()

            val defaults = mapOf(
                KEY_LATEST_VERSION to 1L,
                KEY_LATEST_VERSION_NAME to "1.0",
                KEY_UPDATE_URL to DEFAULT_URL,
                KEY_UPDATE_MESSAGE to "A new version of SPYTube is available. Please update to continue watching.",
                KEY_IS_FORCE_UPDATE to false
            )
            remoteConfig.setDefaultsAsync(defaults).await()
            remoteConfig.fetchAndActivate().await()

            val rcCodeRaw = remoteConfig.getString(KEY_LATEST_VERSION).trim().removePrefix("v").removePrefix("V")
            val rcNameRaw = remoteConfig.getString(KEY_LATEST_VERSION_NAME).trim().removePrefix("v").removePrefix("V")
            val rcUrlRaw = remoteConfig.getString(KEY_UPDATE_URL).trim()
            val rcMsgRaw = remoteConfig.getString(KEY_UPDATE_MESSAGE).trim()
            val rcForce = remoteConfig.getBoolean(KEY_IS_FORCE_UPDATE)

            // Determine the candidate version to compare against
            val rcCandidateVer = when {
                rcNameRaw.isNotBlank() && rcNameRaw != "1.0" -> rcNameRaw
                rcCodeRaw.contains(".") -> rcCodeRaw
                else -> ""
            }
            val rcCodeInt = rcCodeRaw.toIntOrNull() ?: 1

            val hasSemVerUpdate = rcCandidateVer.isNotBlank() && isUpdateAvailable(currentVersionName, rcCandidateVer)
            val hasCodeUpdate = !rcCodeRaw.contains(".") && rcCodeInt > currentVersionCode

            if (hasSemVerUpdate || hasCodeUpdate) {
                val bestVersion = if (rcCandidateVer.isNotBlank()) rcCandidateVer else rcCodeRaw
                val bestUrl = if (rcUrlRaw.isNotBlank()) rcUrlRaw else DEFAULT_URL
                val bestMsg = rcMsgRaw.ifBlank {
                    "SPYTube v$bestVersion is available with improvements and bug fixes."
                }
                val state = if (rcForce) UpdateState.FORCE_UPDATE else UpdateState.OPTIONAL_UPDATE

                Log.i(TAG, "Firebase: update found — current=$currentVersionName, latest=$bestVersion, force=$rcForce")
                UpdateInfo(
                    state = state,
                    updateUrl = bestUrl,
                    forceMessage = bestMsg,
                    latestVersionName = bestVersion
                )
            } else {
                Log.i(TAG, "Firebase: no update — current=$currentVersionName, remote=$rcCandidateVer/$rcCodeRaw")
                UpdateInfo(UpdateState.NO_UPDATE)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Firebase Remote Config failed: ${e.message}")
            null // null = Firebase failed, try fallback
        }
    }

    // ── Fallback: spytube.in/api/version JSON ──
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

            val apiVersionName = json.get("latest_version_name")?.asString?.trim()?.removePrefix("v")?.removePrefix("V") ?: ""
            val apiVersionCode = json.get("latest_version_code")?.asInt ?: 1
            val apiUrl = json.get("update_url")?.asString?.trim() ?: DEFAULT_URL
            val apiMsg = json.get("update_message")?.asString?.trim() ?: ""
            val apiForce = json.get("is_force_update")?.asBoolean ?: false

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

        CoroutineScope(Dispatchers.IO).launch {
            // 1. Try Firebase Remote Config (primary)
            var result = checkFirebase(currentVersionName, currentVersionCode)

            // 2. If Firebase failed entirely (null), fallback to spytube.in/api/version
            if (result == null) {
                Log.i(TAG, "Firebase failed — falling back to spytube.in/api/version")
                result = checkSpyTubeApi(currentVersionName, currentVersionCode)
            }

            // 3. If everything failed, assume no update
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
        val safeUrl = if (url.startsWith("http")) url else DEFAULT_URL

        try {
            android.widget.Toast.makeText(context, "Downloading update...", android.widget.Toast.LENGTH_SHORT).show()

            val fileName = "SPYTube-update.apk"
            val subPath = "updates/$fileName"

            val file = File(context.getExternalFilesDir(null), subPath)
            if (file.exists()) file.delete()

            val request = DownloadManager.Request(Uri.parse(safeUrl))
                .setTitle("SPYTube Update")
                .setDescription("Downloading latest version...")
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setDestinationInExternalFilesDir(context, null, subPath)
                .setAllowedOverMetered(true)
                .setAllowedOverRoaming(true)

            val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            val downloadId = manager.enqueue(request)

            val receiver = object : BroadcastReceiver() {
                override fun onReceive(ctx: Context, intent: Intent) {
                    val id = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1)
                    if (id == downloadId) {
                        ctx.unregisterReceiver(this)

                        val query = DownloadManager.Query().setFilterById(downloadId)
                        val cursor = manager.query(query)

                        if (cursor.moveToFirst()) {
                            val statusIndex = cursor.getColumnIndex(DownloadManager.COLUMN_STATUS)
                            val status = cursor.getInt(statusIndex)

                            if (status == DownloadManager.STATUS_SUCCESSFUL) {
                                val downloadFile = File(context.getExternalFilesDir(null), subPath)
                                if (downloadFile.exists()) {
                                    installApk(ctx, downloadFile)
                                    onDownloadFinished(true)
                                } else {
                                    android.widget.Toast.makeText(ctx, "Error: File missing after success", android.widget.Toast.LENGTH_LONG).show()
                                    onDownloadFinished(false)
                                }
                            } else {
                                val reasonIndex = cursor.getColumnIndex(DownloadManager.COLUMN_REASON)
                                val reason = cursor.getInt(reasonIndex)
                                Log.e(TAG, "Download failed. Status: $status, Reason: $reason")
                                android.widget.Toast.makeText(ctx, "Download failed. Error Code: $reason", android.widget.Toast.LENGTH_LONG).show()
                                onDownloadFinished(false)
                            }
                        } else {
                            android.widget.Toast.makeText(ctx, "Download status unknown", android.widget.Toast.LENGTH_SHORT).show()
                            onDownloadFinished(false)
                        }
                        cursor.close()
                    }
                }
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.registerReceiver(
                    receiver,
                    IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE),
                    Context.RECEIVER_EXPORTED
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

    fun openWebsite(context: Context) {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(WEBSITE_URL))
        context.startActivity(intent)
    }

    private fun installApk(context: Context, file: File) {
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
    }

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
