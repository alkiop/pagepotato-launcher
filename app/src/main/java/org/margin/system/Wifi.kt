@file:Suppress("DEPRECATION", "NewApi", "MissingPermission")

package org.margin.system

import android.content.Context
import android.net.wifi.SupplicantState
import android.net.wifi.WifiConfiguration
import android.net.wifi.WifiManager
import org.json.JSONArray
import org.json.JSONObject

/**
 * Wi-Fi through the pre-Android 10 WifiManager API. Android only honours it for apps
 * targeting SDK 28 or lower, which is why build.gradle does. See docs/system-access.md, Plan A.
 */
class Wifi(private val context: Context) {
    private val manager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager

    fun isEnabled(): Boolean = manager.isWifiEnabled

    fun setEnabled(on: Boolean): Boolean {
        if (!manager.setWifiEnabled(on)) throw Failure("Android did not allow changing Wi-Fi.")
        return true
    }

    fun startScan(): Boolean {
        requireReady()
        if (!manager.startScan()) throw Failure("Android refused to scan again so soon. Try again in two minutes.")
        return true
    }

    fun results(): JSONArray {
        requireReady()
        val current = currentSsid()
        val saved = manager.configuredNetworks.orEmpty().map { it.SSID }
        val list = JSONArray()
        for (ap in manager.scanResults) {
            list.put(JSONObject()
                .put("ssid", ap.SSID.orEmpty())
                .put("level", WifiManager.calculateSignalLevel(ap.level, 5))
                .put("secured", isSecured(ap.capabilities))
                .put("connected", current != null && ap.SSID == current)
                .put("saved", quote(ap.SSID.orEmpty()) in saved))
        }
        return list
    }

    fun connect(ssid: String, password: String?): Boolean {
        requireReady()
        val existing = find(ssid)
        val id = if (existing != null && password == null) existing.networkId else save(ssid, password, existing)
        if (id == -1) throw Failure(if (existing == null) "Android did not accept this network."
            else "This network was saved outside Potato, so its password can't be changed here.")
        // enableNetwork(id, true) also disconnects from the current network.
        if (!manager.enableNetwork(id, true)) throw Failure("Android refused to connect to this network.")
        manager.reconnect()
        return true
    }

    fun forget(ssid: String): Boolean {
        requirePermission()
        val network = find(ssid) ?: throw Failure("This network is not saved.")
        if (!manager.removeNetwork(network.networkId)) {
            throw Failure("Android only lets Potato forget networks that were added in Potato.")
        }
        return true
    }

    fun current(): String? {
        if (!isEnabled()) return null
        requirePermission()
        return currentSsid()
    }

    private fun save(ssid: String, password: String?, existing: WifiConfiguration?): Int {
        val capabilities = manager.scanResults.filter { it.SSID == ssid }.map { it.capabilities }
        if (password == null && capabilities.any { isSecured(it) }) throw Failure("This network needs a password.")
        val config = existing ?: WifiConfiguration().apply { SSID = quote(ssid) }
        when {
            password == null -> config.allowedKeyManagement.set(WifiConfiguration.KeyMgmt.NONE)
            capabilities.any { "EAP" in it } && capabilities.none { "PSK" in it || "SAE" in it } ->
                throw Failure("Networks that need a user name are not supported.")
            capabilities.any { "WEP" in it } ->
                throw Failure("This network uses old WEP security, which is not supported.")
            capabilities.any { "SAE" in it } && capabilities.none { "PSK" in it } -> {
                config.setSecurityParams(WifiConfiguration.SECURITY_TYPE_SAE)
                config.preSharedKey = quote(password)
            }
            password.matches(Regex("[0-9a-fA-F]{64}")) -> config.preSharedKey = password
            password.length < 8 -> throw Failure("Wi-Fi passwords have at least 8 characters.")
            else -> config.preSharedKey = quote(password)
        }
        return if (existing != null) manager.updateNetwork(config) else manager.addNetwork(config)
    }

    /** Includes networks saved in Android's settings: usable, but not ours to change or remove. */
    private fun find(ssid: String) = manager.configuredNetworks.orEmpty().firstOrNull { it.SSID == quote(ssid) }

    private fun currentSsid(): String? {
        val info = manager.connectionInfo ?: return null
        if (info.supplicantState != SupplicantState.COMPLETED) return null
        // Unquoted means "<unknown ssid>" or a name that is not valid text.
        return info.ssid?.takeIf { it.startsWith("\"") }?.removeSurrounding("\"")
    }

    private fun requirePermission() {
        if (!SystemAccess.hasPermission(context, "location"))
            throw Failure("Android needs the location permission to show Wi-Fi networks.")
        if (!SystemAccess.locationEnabled(context))
            throw Failure("Turn on Location in the device settings to see Wi-Fi networks.")
    }

    private fun requireReady() {
        if (!isEnabled()) throw Failure("Wi-Fi is off.")
        requirePermission()
    }

    private fun isSecured(capabilities: String) =
        listOf("WEP", "PSK", "SAE", "EAP").any { it in capabilities }

    private fun quote(text: String) = "\"$text\""
}
