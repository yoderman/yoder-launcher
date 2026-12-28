package io.github.yoderman.yoderlauncher

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings

/**
 * What Setup > Permissions lists. Android owns every grant: each row mirrors it, and tapping one
 * either asks Android ([runtime], while not granted) or opens the screen that changes it.
 */
class Grant(
    val label: Int,
    val granted: (Context) -> Boolean,
    val screen: (Context) -> Intent,
    val runtime: List<String> = emptyList(),
)

/** Whether pressing Home opens this app. */
fun isHomeApp(context: Context): Boolean {
    val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
    val chosen = context.packageManager.resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY)
    return chosen?.activityInfo?.packageName == context.packageName
}

/** This app's page in Android settings. */
fun appSettings(context: Context) = ownScreen(context, Settings.ACTION_APPLICATION_DETAILS_SETTINGS)

private fun ownScreen(context: Context, action: String) = Intent(action, Uri.parse("package:${context.packageName}"))

private fun runtimeGrant(label: Int, vararg permissions: String) = Grant(
    label,
    // The first is the one that counts.
    { it.checkSelfPermission(permissions[0]) == PackageManager.PERMISSION_GRANTED },
    ::appSettings,
    permissions.toList(),
)

val grants = listOf(
    Grant(R.string.permission_home, ::isHomeApp, { Intent(Settings.ACTION_HOME_SETTINGS) }),
    runtimeGrant(
        R.string.permission_location,
        Manifest.permission.ACCESS_FINE_LOCATION,
        Manifest.permission.ACCESS_COARSE_LOCATION,
    ),
    Grant(
        R.string.permission_install,
        { it.packageManager.canRequestPackageInstalls() },
        { ownScreen(it, Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES) },
    ),
    runtimeGrant(
        R.string.permission_usb,
        Manifest.permission.READ_EXTERNAL_STORAGE,
        Manifest.permission.WRITE_EXTERNAL_STORAGE,
    ),
    Grant(
        R.string.permission_settings,
        { Settings.System.canWrite(it) },
        { ownScreen(it, Settings.ACTION_MANAGE_WRITE_SETTINGS) },
    ),
    // For the audio widget.
    Grant(
        R.string.permission_notifications,
        NowPlaying::allowed,
        { Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS) },
    ),
)
