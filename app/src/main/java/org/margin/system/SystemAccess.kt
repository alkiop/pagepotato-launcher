@file:Suppress("NewApi")

package org.margin.system

import android.Manifest
import android.app.Activity
import android.app.role.RoleManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.Uri
import android.os.Environment
import android.provider.Settings
import org.koreader.launcher.ApkUpdater
import java.io.File
import kotlin.math.roundToInt

/** Permissions, home app, system screens, screen timeout and APK installs. */
object SystemAccess {
    private const val REQUEST_LOCATION = 20
    private const val REQUEST_HOME = 21
    private const val MS_PER_MINUTE = 60_000.0

    fun isMetered(context: Context): Boolean =
        (context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager).isActiveNetworkMetered

    fun locationEnabled(context: Context): Boolean =
        (context.getSystemService(Context.LOCATION_SERVICE) as LocationManager).isLocationEnabled

    fun hasPermission(context: Context, kind: String): Boolean = when (kind) {
        "storage" -> Environment.isExternalStorageManager()
        "write_settings" -> Settings.System.canWrite(context)
        "location" -> context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        "install" -> context.packageManager.canRequestPackageInstalls()
        else -> throw Failure("Unknown permission: $kind")
    }

    /** Opens the matching system dialog or screen; the caller checks hasPermission() afterwards. */
    fun requestPermission(activity: Activity, kind: String): Boolean = when (kind) {
        "storage" -> open(activity, Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, own = true)
        "write_settings" -> open(activity, Settings.ACTION_MANAGE_WRITE_SETTINGS, own = true)
        "install" -> open(activity, Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, own = true)
        "location" -> requestLocation(activity)
        else -> throw Failure("Unknown permission: $kind")
    }

    private fun requestLocation(activity: Activity): Boolean {
        val permission = Manifest.permission.ACCESS_FINE_LOCATION
        val prefs = activity.getSharedPreferences("margin", Context.MODE_PRIVATE)
        // Once denied for good, Android ignores requests: only the app's own settings page can grant it.
        if (prefs.getBoolean("asked_location", false) && !hasPermission(activity, "location")
            && !activity.shouldShowRequestPermissionRationale(permission)) {
            return open(activity, Settings.ACTION_APPLICATION_DETAILS_SETTINGS, own = true)
        }
        prefs.edit().putBoolean("asked_location", true).apply()
        activity.runOnUiThread {
            activity.requestPermissions(
                arrayOf(permission, Manifest.permission.ACCESS_COARSE_LOCATION), REQUEST_LOCATION)
        }
        return true
    }

    fun isHome(context: Context): Boolean {
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        return context.packageManager.resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY)
            ?.activityInfo?.packageName == context.packageName
    }

    /** Shows Android's "default home app" dialog, or the settings page on ROMs without it. */
    fun requestHome(activity: Activity): Boolean {
        val roles = activity.getSystemService(RoleManager::class.java)
        if (roles == null || !roles.isRoleAvailable(RoleManager.ROLE_HOME)) return openSettings(activity, "home")
        val intent = roles.createRequestRoleIntent(RoleManager.ROLE_HOME)
        if (intent.resolveActivity(activity.packageManager) == null) return openSettings(activity, "home")
        @Suppress("DEPRECATION")
        activity.startActivityForResult(intent, REQUEST_HOME)
        return true
    }

    fun openSettings(activity: Activity, kind: String): Boolean = open(activity, when (kind) {
        "location" -> Settings.ACTION_LOCATION_SOURCE_SETTINGS
        "home" -> Settings.ACTION_HOME_SETTINGS
        "apps" -> Settings.ACTION_APPLICATION_SETTINGS
        "main" -> Settings.ACTION_SETTINGS
        else -> throw Failure("Unknown settings screen: $kind")
    })

    private fun open(activity: Activity, action: String, own: Boolean = false): Boolean {
        val intent = Intent(action)
        if (own) intent.data = Uri.fromParts("package", activity.packageName, null)
        try {
            activity.startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            throw Failure("This device has no such settings screen.")
        }
        return true
    }

    fun installApk(activity: Activity, path: String): Boolean {
        if (!File(path).isFile) throw Failure("The update file is missing.")
        if (!hasPermission(activity, "install")) throw Failure("Allow Potato to install apps first.")
        ApkUpdater().install(activity, path)
        return true
    }

    fun getTimeout(context: Context): Int =
        (Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_OFF_TIMEOUT) / MS_PER_MINUTE).roundToInt()

    /** Written straight to the system: a home app has no "previous" value to restore when it is left. */
    fun setTimeout(context: Context, minutes: Double): Boolean {
        if (!hasPermission(context, "write_settings")) throw Failure("Allow Potato to change system settings first.")
        if (!Settings.System.putInt(context.contentResolver, Settings.System.SCREEN_OFF_TIMEOUT,
                (minutes * MS_PER_MINUTE).roundToInt())) throw Failure("Android did not change the sleep timeout.")
        return true
    }
}
