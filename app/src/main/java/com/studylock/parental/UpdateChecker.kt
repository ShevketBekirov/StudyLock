package com.studylock.parental

import android.app.Activity
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.content.FileProvider
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

object UpdateChecker {

    private const val GITHUB_VERSION_JSON_URL =
        "https://raw.githubusercontent.com/ShevketBekirov/StudyLock/main/version.json"
    private const val GITHUB_LATEST_RELEASE_API =
        "https://api.github.com/repos/ShevketBekirov/StudyLock/releases/latest"
    private const val DEFAULT_APK_URL =
        "https://github.com/ShevketBekirov/StudyLock/raw/main/releases/StudyLock.apk"

    private const val UPDATE_CHANNEL_ID = "studylock_update_channel"
    private const val UPDATE_NOTIFICATION_ID = 2002

    @Volatile
    private var lastCheckTime = 0L

    @Volatile
    private var isChecking = false

    @Volatile
    private var lastPromptedTag: String? = null

    @Volatile
    var downloadedTag: String? = null
        private set

    @Volatile
    var downloadedApkFile: File? = null
        private set

    fun checkInBackground(context: Context) {
        val now = System.currentTimeMillis()
        if (now - lastCheckTime < 5 * 60_000L) return
        if (isChecking) return
        runUpdateCheck(context.applicationContext, activity = null, silentIfUpToDate = true)
    }

    fun checkForUpdates(
        activity: Activity,
        silentIfUpToDate: Boolean = true
    ) {
        val now = System.currentTimeMillis()
        if (silentIfUpToDate && now - lastCheckTime < 60_000L) return
        if (isChecking) return
        runUpdateCheck(activity.applicationContext, activity = activity, silentIfUpToDate = silentIfUpToDate)
    }

    private fun runUpdateCheck(
        appContext: Context,
        activity: Activity?,
        silentIfUpToDate: Boolean
    ) {
        isChecking = true
        lastCheckTime = System.currentTimeMillis()

        thread {
            try {
                val remoteInfo = fetchFromVersionJson() ?: fetchFromReleasesApi()
                if (remoteInfo == null) {
                    postToast(activity, silentIfUpToDate, "Не удалось проверить обновления")
                    isChecking = false
                    return@thread
                }

                val (tagName, remoteVersionName, remoteVersionCode, apkUrl) = remoteInfo
                val currentVersionName = BuildConfig.VERSION_NAME
                val currentVersionCode = BuildConfig.VERSION_CODE

                val isNewer = if (remoteVersionCode > 0) {
                    remoteVersionCode > currentVersionCode
                } else {
                    isNewerVersion(remoteVersionName, currentVersionName)
                }

                if (!isNewer) {
                    downloadedTag = null
                    postToast(activity, silentIfUpToDate, "У вас установлена последняя версия ($currentVersionName)")
                    isChecking = false
                    return@thread
                }

                val updateDir = File(appContext.cacheDir, "updates").apply { mkdirs() }
                val apkFile = File(updateDir, "StudyLock-update.apk")
                downloadFile(apkUrl, apkFile)

                downloadedTag = tagName
                downloadedApkFile = apkFile
                isChecking = false

                MonitorService.activeInstance?.onUpdateDownloaded()

                Handler(Looper.getMainLooper()).post {
                    showUpdateNotification(appContext, tagName, apkFile)
                    if (activity != null && !activity.isFinishing && !activity.isDestroyed) {
                        if (!silentIfUpToDate || lastPromptedTag != tagName) {
                            lastPromptedTag = tagName
                            promptInstallUpdate(activity, tagName, apkFile)
                        }
                    } else {
                        val overlayShowing = MonitorService.activeInstance != null &&
                            PrefsManager(appContext).isLockedNow()
                        if (!overlayShowing &&
                            lastPromptedTag != tagName &&
                            (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || appContext.packageManager.canRequestPackageInstalls())
                        ) {
                            lastPromptedTag = tagName
                            installApk(appContext, apkFile)
                        }
                    }
                }
            } catch (e: Exception) {
                isChecking = false
                postToast(activity, silentIfUpToDate, "Ошибка проверки обновлений: ${e.message}")
            }
        }
    }

    private data class RemoteReleaseInfo(
        val tagName: String,
        val versionName: String,
        val versionCode: Int,
        val apkUrl: String
    )

    private fun fetchFromVersionJson(): RemoteReleaseInfo? {
        return try {
            val url = "$GITHUB_VERSION_JSON_URL?t=${System.currentTimeMillis()}"
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                setRequestProperty("Cache-Control", "no-cache")
                setRequestProperty("User-Agent", "StudyLock-Android")
                connectTimeout = 8_000
                readTimeout = 8_000
            }
            if (conn.responseCode != 200) {
                conn.disconnect()
                return null
            }
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            conn.disconnect()
            val json = JSONObject(body)
            val vName = json.optString("versionName", "").trim()
            val vCode = json.optInt("versionCode", 0)
            val apkUrl = json.optString("apkUrl", DEFAULT_APK_URL).ifBlank { DEFAULT_APK_URL }
            if (vName.isEmpty() && vCode <= 0) return null
            RemoteReleaseInfo("v$vName", vName, vCode, apkUrl)
        } catch (_: Exception) {
            null
        }
    }

    private fun fetchFromReleasesApi(): RemoteReleaseInfo? {
        return try {
            val conn = (URL(GITHUB_LATEST_RELEASE_API).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "StudyLock-Android")
                connectTimeout = 10_000
                readTimeout = 10_000
            }
            if (conn.responseCode != 200) {
                conn.disconnect()
                return null
            }
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            conn.disconnect()
            val json = JSONObject(body)
            val tagName = json.optString("tag_name", "").trim()
            if (tagName.isEmpty()) return null
            val remoteVersion = tagName.removePrefix("v").removePrefix("V")
            val assets = json.optJSONArray("assets")
            var apkUrl: String? = null
            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val asset = assets.getJSONObject(i)
                    val name = asset.optString("name", "")
                    if (name.endsWith(".apk", ignoreCase = true)) {
                        apkUrl = asset.optString("browser_download_url", "")
                        break
                    }
                }
            }
            RemoteReleaseInfo(
                tagName = tagName,
                versionName = remoteVersion,
                versionCode = 0,
                apkUrl = apkUrl?.takeIf { it.isNotBlank() } ?: DEFAULT_APK_URL
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun downloadFile(urlStr: String, dest: File) {
        var currentUrl = urlStr
        var redirects = 0
        while (redirects < 5) {
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", "StudyLock-Android")
                connectTimeout = 15_000
                readTimeout = 30_000
            }
            val code = conn.responseCode
            if (code in 300..399) {
                val loc = conn.getHeaderField("Location")
                conn.disconnect()
                if (loc.isNullOrBlank()) throw IllegalStateException("Empty redirect")
                currentUrl = loc
                redirects++
                continue
            }
            if (code != 200) {
                conn.disconnect()
                throw IllegalStateException("HTTP $code")
            }
            val tmpFile = File(dest.parentFile, "StudyLock-update.tmp")
            conn.inputStream.use { input ->
                FileOutputStream(tmpFile).use { output ->
                    input.copyTo(output)
                }
            }
            conn.disconnect()
            if (tmpFile.length() < 100_000L) {
                tmpFile.delete()
                throw IllegalStateException("Downloaded APK too small")
            }
            tmpFile.renameTo(dest)
            return
        }
        throw IllegalStateException("Too many redirects")
    }

    private fun promptInstallUpdate(activity: Activity, newTag: String, apkFile: File) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !activity.packageManager.canRequestPackageInstalls()
        ) {
            MaterialAlertDialogBuilder(activity)
                .setTitle("Доступно обновление $newTag")
                .setMessage("Обновление скачано с GitHub. Разрешите установку обновлений для StudyLock.")
                .setPositiveButton("Разрешить") { _, _ ->
                    WhitelistHelper.grantParentBypass(60_000L)
                    val intent = Intent(
                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:${activity.packageName}")
                    )
                    activity.startActivity(intent)
                }
                .setNegativeButton("Позже", null)
                .show()
            return
        }

        MaterialAlertDialogBuilder(activity)
            .setTitle("Доступно обновление $newTag")
            .setMessage("Новая версия StudyLock автоматически скачана с GitHub. Нажмите «Обновить».")
            .setPositiveButton("Обновить") { _, _ ->
                installApk(activity, apkFile)
            }
            .setNegativeButton("Позже", null)
            .show()
    }

    private fun showUpdateNotification(context: Context, newTag: String, apkFile: File) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(
                UPDATE_CHANNEL_ID,
                "Обновления StudyLock",
                NotificationManager.IMPORTANCE_HIGH
            )
            nm.createNotificationChannel(ch)
        }

        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        val installIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val pi = PendingIntent.getActivity(
            context,
            0,
            installIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val notif = NotificationCompat.Builder(context, UPDATE_CHANNEL_ID)
            .setContentTitle("Доступно обновление StudyLock $newTag")
            .setContentText("Нажмите, чтобы установить новую версию")
            .setSmallIcon(R.drawable.ic_app_icon)
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()
        nm.notify(UPDATE_NOTIFICATION_ID, notif)
    }

    fun installDownloadedApk(context: Context) {
        val file = downloadedApkFile ?: return
        if (!file.exists()) return
        installApk(context, file)
    }

    private fun installApk(context: Context, apkFile: File) {
        WhitelistHelper.grantSelfUpdateBypass(90_000L)
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        AppLockAccessibilityService.instance?.let { acc ->
            try {
                acc.startActivity(intent)
                return
            } catch (_: Exception) {
            }
        }
        try {
            context.startActivity(intent)
        } catch (_: Exception) {
        }
    }

    private fun isNewerVersion(remote: String, current: String): Boolean {
        val rParts = remote.split(".").mapNotNull { it.toIntOrNull() }
        val cParts = current.split(".").mapNotNull { it.toIntOrNull() }
        val maxLen = maxOf(rParts.size, cParts.size)
        for (i in 0 until maxLen) {
            val r = rParts.getOrElse(i) { 0 }
            val c = cParts.getOrElse(i) { 0 }
            if (r > c) return true
            if (r < c) return false
        }
        return false
    }

    private fun postToast(activity: Activity?, silent: Boolean, msg: String) {
        if (silent || activity == null) return
        Handler(Looper.getMainLooper()).post {
            if (!activity.isFinishing) {
                Toast.makeText(activity, msg, Toast.LENGTH_SHORT).show()
            }
        }
    }
}
