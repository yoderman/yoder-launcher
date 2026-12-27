package io.github.yoderman.yoderlauncher

import android.content.Context

/** What Setup > General > Software Update Setting holds. Both are off until turned on. */
object UpdateSettings {
    private const val AUTO_CHECK = "auto_check"
    private const val MAPS = "download_maps"

    private fun preferences(context: Context) = context.getSharedPreferences("update", Context.MODE_PRIVATE)

    /** Whether to look for new software when Yoder starts. It never downloads by itself. */
    fun autoCheck(context: Context) = preferences(context).getBoolean(AUTO_CHECK, false)

    fun setAutoCheck(context: Context, on: Boolean) = preferences(context).edit().putBoolean(AUTO_CHECK, on).apply()

    /** Whether navigation maps are offered from the internet. Maps on a USB drive always are. */
    fun downloadMaps(context: Context) = preferences(context).getBoolean(MAPS, false)

    fun setDownloadMaps(context: Context, on: Boolean) = preferences(context).edit().putBoolean(MAPS, on).apply()
}
