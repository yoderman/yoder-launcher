package io.github.yoderman.yoderlauncher

import android.app.Activity
import android.app.AlertDialog
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.util.Log
import android.widget.Toast
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

private const val TAG = "YoderUpdater"
private const val LATEST_RELEASE = "https://api.github.com/repos/yoderman/yoder-launcher/releases/latest"
private const val APK_NAME = "yoder.apk"
private const val TIMEOUT_MILLIS = 15_000

/**
 * Looks for a newer release of this app on GitHub, the only thing the app ever contacts. Releases are
 * tagged v<version code>, and Android only installs one signed with the same key as this copy.
 */
class Updater(private val activity: Activity) {
    private var busy = false

    private class Release(val version: Long, val apk: String)

    /** [asked] is true when the user tapped the button, so they also hear about "nothing new" and failures. */
    fun check(asked: Boolean) {
        if (busy) return
        busy = true
        if (asked) toast(R.string.update_checking)
        val installed = activity.packageManager.getPackageInfo(activity.packageName, 0).longVersionCode
        thread(name = "update-check") {
            val result = runCatching { latestRelease() }
            activity.runOnUiThread {
                busy = false
                if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                val release = result.getOrNull()
                when {
                    release == null -> {
                        Log.w(TAG, "Update check failed", result.exceptionOrNull())
                        if (asked) toast(R.string.update_check_failed)
                    }
                    release.version > installed -> offer(release)
                    asked -> toast(R.string.update_none)
                }
            }
        }
    }

    @Throws(IOException::class, JSONException::class)
    private fun latestRelease(): Release {
        val json = open(LATEST_RELEASE).inputStream.bufferedReader().use { JSONObject(it.readText()) }
        val version = json.getString("tag_name").removePrefix("v").toLong()
        val assets = json.getJSONArray("assets")
        val apk = (0 until assets.length()).map(assets::getJSONObject).first { it.getString("name") == APK_NAME }
        return Release(version, apk.getString("browser_download_url"))
    }

    private fun open(url: String) = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = TIMEOUT_MILLIS
        readTimeout = TIMEOUT_MILLIS
        setRequestProperty("User-Agent", "YoderLauncher")
    }

    private fun offer(release: Release) {
        AlertDialog.Builder(activity)
            .setMessage(activity.getString(R.string.update_available, release.version))
            .setPositiveButton(R.string.update_install) { _, _ -> install(release) }
            .setNegativeButton(R.string.update_later, null)
            .show()
    }

    private fun install(release: Release) {
        if (busy) return
        busy = true
        toast(R.string.update_downloading)
        val context = activity.applicationContext
        thread(name = "update-download") {
            val file = File(context.cacheDir, APK_NAME)
            val result = runCatching {
                open(release.apk).inputStream.use { input -> file.outputStream().use { input.copyTo(it) } }
                handToInstaller(context, file)
            }
            file.delete()
            activity.runOnUiThread {
                busy = false
                result.exceptionOrNull()?.let {
                    Log.e(TAG, "Update failed", it)
                    toast(R.string.update_failed)
                }
            }
        }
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

    private fun toast(message: Int) = Toast.makeText(activity, message, Toast.LENGTH_SHORT).show()
}

/** Receives the installer's progress: shows its confirmation screen, or says why it failed. */
class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION") // The replacement needs Android 13.
                val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            PackageInstaller.STATUS_SUCCESS, PackageInstaller.STATUS_FAILURE_ABORTED -> {}
            else -> {
                Log.e(TAG, "Install failed: $status ${intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)}")
                Toast.makeText(context, R.string.update_failed, Toast.LENGTH_LONG).show()
            }
        }
    }
}
