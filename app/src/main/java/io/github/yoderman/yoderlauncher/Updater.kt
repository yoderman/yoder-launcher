package io.github.yoderman.yoderlauncher

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.util.Log
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

private const val TAG = "YoderUpdater"
private const val LATEST_RELEASE = "https://api.github.com/repos/yoderman/yoder-launcher/releases/latest"
private const val APK_NAME = "yoder.apk"
private const val TIMEOUT_MILLIS = 15_000

/** A release of this app: tagged v<version code>, with the APK attached. */
class Release(val version: Long, val notes: String, val apk: String, val size: Long)

/**
 * Reads this repository's releases, the only thing the app ever contacts, and hands a downloaded APK
 * to Android's installer. Android only installs one signed with the same key as this copy.
 * Callbacks arrive on a background thread.
 */
object Updater {
    /** Told when an install that was started did not happen; [cancelled] if the user declined it. */
    @Volatile var onNotInstalled: ((cancelled: Boolean) -> Unit)? = null

    fun latest(done: (Result<Release>) -> Unit) {
        thread(name = "update-check") {
            done(runCatching {
                val json = open(LATEST_RELEASE).inputStream.bufferedReader().use { JSONObject(it.readText()) }
                val assets = json.getJSONArray("assets")
                val apk = (0 until assets.length()).map(assets::getJSONObject).first { it.getString("name") == APK_NAME }
                Release(
                    json.getString("tag_name").removePrefix("v").toLong(),
                    json.optString("body").trim(),
                    apk.getString("browser_download_url"),
                    apk.getLong("size"),
                )
            }.onFailure { Log.w(TAG, "Update check failed", it) })
        }
    }

    fun install(context: Context, release: Release) {
        thread(name = "update-download") {
            val file = File(context.cacheDir, APK_NAME)
            runCatching {
                open(release.apk).inputStream.use { input -> file.outputStream().use { input.copyTo(it) } }
                handToInstaller(context, file)
            }.onFailure {
                Log.e(TAG, "Update failed", it)
                onNotInstalled?.invoke(false)
            }
            file.delete()
        }
    }

    private fun open(url: String) = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = TIMEOUT_MILLIS
        readTimeout = TIMEOUT_MILLIS
        setRequestProperty("User-Agent", "YoderLauncher")
    }

    private fun handToInstaller(context: Context, apk: File) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(context.packageName)
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            session.openWrite(APK_NAME, 0, apk.length()).use { output ->
                apk.inputStream().use { it.copyTo(output) }
                session.fsync(output)
            }
            val status = PendingIntent.getBroadcast(
                context,
                id,
                Intent(context, InstallReceiver::class.java),
                // Android fills in the result, so the intent has to stay changeable.
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
            )
            session.commit(status.intentSender)
        }
    }
}

/** Receives the installer's progress: shows its confirmation screen, or reports that nothing happened. */
class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION") // The replacement needs Android 13.
                val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            PackageInstaller.STATUS_SUCCESS -> {}
            else -> {
                Log.e(TAG, "Install failed: $status ${intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)}")
                Updater.onNotInstalled?.invoke(status == PackageInstaller.STATUS_FAILURE_ABORTED)
            }
        }
    }
}
