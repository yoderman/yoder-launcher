package io.github.yoderman.yoderlauncher

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.util.Log
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

private const val TAG = "YoderUpdater"
private const val LATEST_RELEASE = "https://api.github.com/repos/yoderman/yoder-launcher/releases/latest"
const val APK_NAME = "yoder.apk"
private const val MAP_CATALOG = "https://github.com/yoderman/yoder-maps/releases/latest/download/catalog.json"
private const val TIMEOUT_MILLIS = 15_000

/** A release of this app: tagged v<version code>, with the APK attached, or a [file] on a USB drive. */
class Release(val version: Long, val notes: String, val apk: String, val size: Long, val file: File? = null)

/** What is newer than what's installed. Either part may be missing. */
class Updates(val app: Release?, val maps: MapCatalog?, val mapFiles: Map<String, File>) {
    fun fromDrive() = app?.file != null || mapFiles.isNotEmpty()

    fun filesMissing() = app?.file?.exists() == false || mapFiles.values.any { !it.exists() }
}

fun openConnection(url: String) = (URL(url).openConnection() as HttpURLConnection).apply {
    connectTimeout = TIMEOUT_MILLIS
    readTimeout = TIMEOUT_MILLIS
    setRequestProperty("User-Agent", "YoderLauncher")
}

/**
 * Looks for newer software in the releases of this repository and of yoder-maps (the only places the app
 * ever contacts) and on a USB drive, and hands an APK
 * to Android's installer. Android only installs one signed with the same key as this copy.
 * Callbacks arrive on a background thread.
 */
object Updater {
    /** How far a download for installing has got, in percent. Called off the main thread. */
    var onProgress: ((Int) -> Unit)? = null

    /** Told when an install that was started did not happen; [cancelled] if the user declined it. */
    @Volatile var onNotInstalled: ((cancelled: Boolean) -> Unit)? = null

    /** Fails only when nothing could be read, online or on a drive. */
    fun check(context: Context, done: (Result<Updates>) -> Unit) {
        thread(name = "update-check") {
            done(runCatching {
                val online = runCatching { latestApp() }.onFailure { Log.w(TAG, "Update check failed", it) }
                val onlineMaps = if (!UpdateSettings.downloadMaps(context)) null else runCatching {
                    MapCatalog.parse(openConnection(MAP_CATALOG).inputStream.bufferedReader().use { it.readText() })
                }.onFailure { Log.w(TAG, "Map check failed", it) }
                val usbApp = runCatching { UsbDrive.app(context) }.onFailure { Log.w(TAG, "USB", it) }.getOrNull()
                val usbMaps = runCatching { UsbDrive.maps(context) }.onFailure { Log.w(TAG, "USB", it) }.getOrNull()
                if (usbApp == null && usbMaps == null) {
                    online.exceptionOrNull()?.let { if (onlineMaps?.isSuccess != true) throw it }
                }

                // The drive comes first in each list, so it wins a tie and saves the download.
                val installed = context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode
                val app = listOfNotNull(usbApp, online.getOrNull())
                    .filter { it.version > installed }
                    .maxByOrNull { it.version }
                val current = MapStore.installed(context)?.version ?: 0L
                val maps = listOfNotNull(usbMaps, onlineMaps?.getOrNull()?.let { it to emptyMap<String, File>() })
                    // The installed version again counts if this app can use more of it than it has.
                    .filter { (maps, _) ->
                        maps.version > current || maps.version == current && maps.packs.any { !MapStore.has(context, it) }
                    }
                    .maxByOrNull { it.first.version }
                Updates(app, maps?.first, maps?.second.orEmpty())
            })
        }
    }

    private fun latestApp(): Release {
        val json = openConnection(LATEST_RELEASE).inputStream.bufferedReader().use { JSONObject(it.readText()) }
        val assets = json.getJSONArray("assets")
        val apk = (0 until assets.length()).map(assets::getJSONObject).first { it.getString("name") == APK_NAME }
        return Release(
            json.getString("tag_name").removePrefix("v").toLong(),
            json.optString("body").trim(),
            apk.getString("browser_download_url"),
            apk.getLong("size"),
        )
    }

    fun install(context: Context, release: Release) {
        thread(name = "update-download") {
            val download = File(context.cacheDir, APK_NAME)
            runCatching {
                if (release.file == null) {
                    openConnection(release.apk).inputStream.use { input ->
                        download.outputStream().use { copy(input, it, release.size) }
                    }
                }
                handToInstaller(context, release.file ?: download)
            }.onFailure {
                Log.e(TAG, "Update failed", it)
                onNotInstalled?.invoke(false)
            }
            download.delete()
        }
    }

    private fun copy(input: InputStream, output: OutputStream, size: Long) {
        val buffer = ByteArray(64 * 1024)
        var done = 0L
        var shown = 0
        while (true) {
            val read = input.read(buffer)
            if (read < 0) return
            output.write(buffer, 0, read)
            done += read
            val percent = (done * 100 / size.coerceAtLeast(1)).toInt().coerceAtMost(100)
            if (percent != shown) {
                shown = percent
                onProgress?.invoke(percent)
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
