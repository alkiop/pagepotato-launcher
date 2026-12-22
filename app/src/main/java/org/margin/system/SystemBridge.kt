package org.margin.system

import android.app.Activity
import android.net.Uri
import android.os.Build
import android.util.Log
import org.json.JSONObject

/** A failure whose message is shown to the reader as is. */
class Failure(message: String) : Exception(message)

/**
 * The single entry point for frontend/apps/margin/system.lua.
 *
 * Request: `method&arg&arg`, each argument percent-encoded.
 * Reply: percent-encoded JSON, `{"value": ...}` (no value for null) or `{"error": "sentence"}`.
 */
object SystemBridge {
    /** Set by MainActivity on the UI thread, taken once by Lua. */
    @Volatile var homePressed = false

    fun call(activity: Activity, request: String): String {
        val parts = request.split("&").map { Uri.decode(it) }
        val reply = JSONObject()
        try {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) throw Failure("Android 11 or newer is needed.")
            reply.put("value", dispatch(activity, parts[0], parts.drop(1)))
        } catch (e: Failure) {
            reply.put("error", e.message)
        } catch (e: SecurityException) {
            Log.w("SystemBridge", "${parts[0]}: $e")
            reply.put("error", "Android denied this: a permission is missing.")
        } catch (e: Exception) {
            Log.e("SystemBridge", parts[0], e)
            reply.put("error", "Unexpected system error (${e.javaClass.simpleName}).")
        }
        return Uri.encode(reply.toString())
    }

    private fun dispatch(activity: Activity, method: String, args: List<String>): Any? = when (method) {
        "wifiEnabled" -> Wifi(activity).isEnabled()
        "wifiSetEnabled" -> Wifi(activity).setEnabled(args[0] == "true")
        "wifiScan" -> Wifi(activity).startScan()
        "wifiResults" -> Wifi(activity).results()
        "wifiConnect" -> Wifi(activity).connect(args[0], args.getOrNull(1))
        "wifiForget" -> Wifi(activity).forget(args[0])
        "wifiCurrent" -> Wifi(activity).current()
        "metered" -> SystemAccess.isMetered(activity)
        "secretGet" -> Secrets.get(activity, args[0])
        "secretSet" -> Secrets.set(activity, args[0], args[1])
        "secretDelete" -> Secrets.delete(activity, args[0])
        "isHome" -> SystemAccess.isHome(activity)
        "takeHomePress" -> homePressed.also { homePressed = false }
        "requestHome" -> SystemAccess.requestHome(activity)
        "hasPermission" -> SystemAccess.hasPermission(activity, args[0])
        "requestPermission" -> SystemAccess.requestPermission(activity, args[0])
        "locationEnabled" -> SystemAccess.locationEnabled(activity)
        "openSettings" -> SystemAccess.openSettings(activity, args[0])
        "installApk" -> SystemAccess.installApk(activity, args[0])
        "version" -> activity.packageManager.getPackageInfo(activity.packageName, 0).versionName
        "getTimeout" -> SystemAccess.getTimeout(activity)
        "setTimeout" -> SystemAccess.setTimeout(activity, args[0].toDouble())
        else -> throw Failure("Unknown system call: $method")
    }
}
