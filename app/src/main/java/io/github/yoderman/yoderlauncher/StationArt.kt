package io.github.yoderman.yoderlauncher

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Environment
import android.widget.Toast
import java.io.File
import java.io.IOException

/**
 * Pictures for radio stations, from the Yoder/Stations folder of the unit's storage. Each is named for
 * its station's call letters, as in KVUU.png, or for its frequency where it has none, as in
 * "FM 99.9.jpg". Files put there by hand count the same as ones chosen here.
 * Used from the main thread only.
 */
object StationArt {
    private const val PREFS = "station_art"
    private const val PENDING = "pending" // The station a picture is being chosen for.
    private const val SIDE = 512 // Plenty for anywhere a picture shows.
    private val TYPES = setOf("png", "jpg", "jpeg")

    private val folder get() = File(Environment.getExternalStorageDirectory(), "Yoder/Stations")

    // The folder as last listed, by file name without its ending, and the pictures already read.
    private var files = emptyMap<String, File>()
    private var listedAt = -1L
    private val pictures = HashMap<String, Pair<Long, Bitmap?>>()

    private fun allowed(context: Context) = context.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) ==
        PackageManager.PERMISSION_GRANTED

    /** Null where the folder has no picture for the station, or may not be read. */
    fun find(context: Context, am: Boolean, khz: Int): Bitmap? {
        if (context.checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return null
        }
        if (allowed(context)) folder.mkdirs() // So that it is there to copy pictures into.
        val changed = folder.lastModified()
        if (changed != listedAt) {
            listedAt = changed
            files = folder.listFiles().orEmpty()
                .filter { it.extension.lowercase() in TYPES }
                .associateBy { it.nameWithoutExtension.lowercase() }
        }
        val file = listOfNotNull(StationNames.callLetters(context, khz), frequencyName(am, khz))
            .firstNotNullOfOrNull { files[it.lowercase()] } ?: return null
        val written = file.lastModified()
        pictures[file.path]?.let { (then, picture) -> if (then == written) return picture }
        return read(file).also { pictures[file.path] = written to it }
    }

    private fun read(file: File): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        var shrink = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / shrink > SIDE * 2) shrink *= 2
        return BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = shrink })
    }

    private fun frequencyName(am: Boolean, khz: Int) =
        if (am) "AM $khz" else "FM %.1f".format(java.util.Locale.US, khz / 1000f)

    /** Asks Android's file picker for the station's picture; [chosen] takes the answer. */
    fun choose(activity: Activity, am: Boolean, khz: Int) {
        if (!allowed(activity)) {
            activity.requestPermissions(
                arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE),
                REQUEST,
            )
            Toast.makeText(activity, R.string.radio_picture_allow, Toast.LENGTH_LONG).show()
            return
        }
        folder.mkdirs()
        activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(PENDING, "$am:$khz").apply()
        val pick = Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE)
        try {
            activity.startActivityForResult(pick, REQUEST)
        } catch (e: ActivityNotFoundException) {
            val name = StationNames.callLetters(activity, khz) ?: frequencyName(am, khz)
            val words = activity.getString(R.string.radio_picture_no_picker, "$name.png")
            Toast.makeText(activity, words, Toast.LENGTH_LONG).show()
        }
    }

    /** Copies the picture picked into the folder, in place of the station's last one. */
    fun chosen(context: Context, picture: Uri) {
        val (am, khz) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(PENDING, null)?.split(':') ?: return
        val name = StationNames.callLetters(context, khz.toInt()) ?: frequencyName(am.toBoolean(), khz.toInt())
        val ending = if (context.contentResolver.getType(picture) == "image/jpeg") "jpg" else "png"
        try {
            // Written beside it first, so a failure leaves the old picture alone.
            val part = File(folder, "$name.part")
            context.contentResolver.openInputStream(picture)!!.use { from -> part.outputStream().use(from::copyTo) }
            for (old in TYPES) File(folder, "$name.$old").delete()
            if (!part.renameTo(File(folder, "$name.$ending"))) throw IOException()
            listedAt = -1L
        } catch (e: IOException) {
            Toast.makeText(context, R.string.radio_picture_failed, Toast.LENGTH_LONG).show()
        } catch (e: SecurityException) {
            Toast.makeText(context, R.string.radio_picture_failed, Toast.LENGTH_LONG).show()
        }
    }

    const val REQUEST = 41
}
