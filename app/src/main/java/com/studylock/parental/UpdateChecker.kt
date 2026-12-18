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

    private const val GITHUB_LATEST_RELEASE_API =
        "https://api.github.com/repos/ShevketBekirov/StudyLock/releases/latest"
    private const val UPDATE_CHANNEL_ID = "studylock_update_channel"
    private const val UPDATE_NOTIFICATION_ID = 2002

    @Volatile
    private var lastCheckTime = 0L

    @Volatile
    private var isChecking = false

    @Volatile
    private var lastPromptedTag: String? = null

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
                val conn = (URL(GITHUB_LATEST_RELEASE_API).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    setRequestProperty("Accept", "application/vnd.github+json")
                    setRequestProperty("User-Agent", "StudyLock-Android")
                    connectTimeout = 10_000
                    readTimeout = 10_000
                }

                if (conn.responseCode != 200) {
                    conn.disconnect()
                    postToast(activity, silentIfUpToDate, "Не удалось проверить обновления (${conn.responseCode})")
                    isChecking = false
                    return@thread
                }

                val body = conn.inputStream.bufferedReader().use { it.readText() }
                conn.disconnect()

                val json = JSONObject(body)
                val tagName = json.optString("tag_name", "").trim()
                val remoteVersion = tagName.removePrefix("v").removePrefix("V")
                val currentVersion = BuildConfig.VERSION_NAME

                if (!isNewerVersion(remoteVersion, currentVersion)) {
                    postToast(activity, silentIfUpToDate, "У вас установлена последняя версия ($currentVersion)")
                    isChecking = false
                    return@thread
                }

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

                if (apkUrl.isNullOrBlank()) {
                    apkUrl = "https://github.com/ShevketBekirov/StudyLock/raw/main/releases/StudyLock.apk"
                }

                val updateDir = File(appContext.cacheDir, "updates").apply { mkdirs() }
                val apkFile = File(updateDir, "StudyLock-update.apk")
                downloadFile(apkUrl, apkFile)

                isChecking = false

                Handler(Looper.getMainLooper()).post {
                    if (activity != null && !activity.isFinishing && !activity.isDestroyed) {
                        if (!silentIfUpToDate || lastPromptedTag != tagName) {
                            lastPromptedTag = tagName
                            promptInstallUpdate(activity, tagName, apkFile)
                        }
                    } else {
                        // Background auto-update: show notification and launch installer if allowed
                        showUpdateNotification(appContext, tagName, apkFile)
                        if (lastPromptedTag != tagName &&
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
            conn.inputStream.use { input ->
                FileOutputStream(dest).use { output ->
                    input.copyTo(output)
                }
            }
            conn.disconnect()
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
                .setMessage("Обновление уже скачано с GitHub! Разрешите StudyLock установку обновлений, чтобы установить новую версию.")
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

        // Launch installer directly or with 1-tap confirmation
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

    private fun installApk(context: Context, apkFile: File) {
        // Allow PackageInstaller through MonitorService for 60s so self-update isn't blocked!
        WhitelistHelper.grantParentBypass(60_000L)
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            context.startActivity(intent)
        } catch (_: Exception) {
            // Notification is already shown as fallback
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
