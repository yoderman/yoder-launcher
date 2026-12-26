package io.github.yoderman.yoderlauncher

import android.content.Context
import android.os.Environment
import android.util.Log
import java.io.File

private const val TAG = "YoderUsb"
private val FOLDERS = listOf("", "Documents", "Download", "Downloads")

/**
 * Looks for update files on removable drives, at the top level and in Documents and Downloads:
 * the app's APK, or a catalog.json with the map files it lists beside it.
 */
object UsbDrive {
    private fun folders(context: Context): List<File> {
        // Android 9 has no direct way to ask where a drive is; the app's own folder on it tells.
        val known = context.getExternalFilesDirs(null).filterNotNull()
            .filter { runCatching { Environment.isExternalStorageRemovable(it) }.getOrDefault(false) }
            .map { File(it.path.substringBefore("/Android/")) }
        val others = File("/storage").listFiles().orEmpty().filter { it.name != "emulated" && it.name != "self" }
        return (known + others).distinct().flatMap { drive -> FOLDERS.map { File(drive, it) } }
    }

    private fun files(context: Context) = folders(context).flatMap { it.listFiles().orEmpty().filter(File::isFile) }

    /** The newest APK of this app on a drive. */
    fun app(context: Context): Release? = files(context)
        .filter { it.name.endsWith(".apk", ignoreCase = true) }
        .mapNotNull { file ->
            val info = context.packageManager.getPackageArchiveInfo(file.path, 0) ?: return@mapNotNull null
            if (info.packageName != context.packageName) return@mapNotNull null
            val version = info.longVersionCode
            Release(version, context.getString(R.string.update_from_usb, version), "", file.length(), file)
        }
        .maxByOrNull { it.version }

    /**
     * The newest maps on a drive, with where each pack's file is. A pack that is already installed
     * needn't be there.
     */
    fun maps(context: Context): Pair<MapCatalog, Map<String, File>>? = files(context)
        .filter { it.name.startsWith("catalog") && it.name.endsWith(".json") }
        .mapNotNull { list ->
            val catalog = runCatching { MapCatalog.parse(list.readText()) }
                .onFailure { Log.w(TAG, "Unreadable $list", it) }
                .getOrNull() ?: return@mapNotNull null
            val found = catalog.packs
                .associate { it.id to File(list.parentFile, it.file) }
                .filter { (id, file) -> file.length() == catalog.packs.first { it.id == id }.size }
            if (catalog.packs.any { it.id !in found && !MapStore.has(context, it) }) return@mapNotNull null
            catalog to found
        }
        .maxByOrNull { it.first.version }
}
