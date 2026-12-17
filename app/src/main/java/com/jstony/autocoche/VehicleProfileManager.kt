package com.jstony.autocoche

import android.content.SharedPreferences
import org.json.JSONObject

enum class VehicleId(
    val key: String,
    val displayName: String,
    val shortLabel: String
) {
    DS4(key = "ds4", displayName = "DS4", shortLabel = "DS4"),
    PEUGEOT_3008(key = "peugeot_3008", displayName = "Peugeot 3008", shortLabel = "3008");

    companion object {
        fun fromKey(raw: String?): VehicleId {
            return entries.firstOrNull { it.key.equals(raw, ignoreCase = true) } ?: DS4
        }
    }
}

enum class VehicleConnectionMode(
    val key: String,
    val label: String
) {
    WIFI_ADAPTER(key = "wifi", label = "BT + Wi-Fi"),
    BT_OR_USB(key = "bt_usb", label = "BT / USB (sin Wi-Fi)");

    companion object {
        fun fromKey(raw: String?, defaultMode: VehicleConnectionMode): VehicleConnectionMode {
            return when (raw?.trim()?.lowercase()) {
                "wifi" -> WIFI_ADAPTER
                "bt_usb", "usb" -> BT_OR_USB
                else -> defaultMode
            }
        }
    }
}

data class VehicleProfile(
    val id: VehicleId,
    val btDeviceName: String,
    val btDeviceMac: String,
    val wifiSsid: String,
    val wifiPass: String,
    val wifiSavedSsid: String,
    val wifiSavedPass: String,
    val connectionMode: VehicleConnectionMode = VehicleConnectionMode.WIFI_ADAPTER
) {
    val hasBluetooth: Boolean get() = btDeviceMac.isNotBlank()
    val hasWifi: Boolean get() = wifiSsid.isNotBlank()
    val requiresWifi: Boolean get() = connectionMode == VehicleConnectionMode.WIFI_ADAPTER
    val isConfigured: Boolean get() = if (requiresWifi) (hasBluetooth && hasWifi) else hasBluetooth
}

class VehicleProfileManager(private val prefs: SharedPreferences) {

    companion object {
        private const val KEY_MIGRATED_V1 = "vehicle_profiles_migrated_v1"
        private const val KEY_ACTIVE_VEHICLE = "active_vehicle_id"

        // Claves legacy previas a v1.7.0 (se migran automáticamente a DS4)
        private const val LEGACY_DEVICE_MAC = "device_mac"
        private const val LEGACY_DEVICE_NAME = "device_name"
        private const val LEGACY_WIFI_SSID = "wifi_ssid"
        private const val LEGACY_WIFI_PASS = "wifi_pass"
        private const val LEGACY_WIFI_SAVED_SSID = "wifi_saved_ssid"
        private const val LEGACY_WIFI_SAVED_PASS = "wifi_saved_pass"

        private const val FIELD_BT_NAME = "bt_device_name"
        private const val FIELD_BT_MAC = "bt_device_mac"
        private const val FIELD_WIFI_SSID = "wifi_ssid"
        private const val FIELD_WIFI_PASS = "wifi_pass"
        private const val FIELD_WIFI_SAVED_SSID = "wifi_saved_ssid"
        private const val FIELD_WIFI_SAVED_PASS = "wifi_saved_pass"
        private const val FIELD_CONNECTION_MODE = "connection_mode"

        const val DEFAULT_WIFI_PASS = "66668888"
    }

    private fun keyFor(vehicle: VehicleId, field: String): String = "vehicle_${vehicle.key}_$field"

    /**
     * Migra automáticamente las credenciales BT/Wi-Fi preexistentes al perfil DS4
     * en el primer arranque si aún no existen perfiles estructurados.
     */
    fun migrateLegacyIfNeeded(): Boolean {
        if (prefs.getBoolean(KEY_MIGRATED_V1, false)) return false

        val hasStructuredDs4 =
            !prefs.getString(keyFor(VehicleId.DS4, FIELD_BT_MAC), null).isNullOrBlank() ||
                !prefs.getString(keyFor(VehicleId.DS4, FIELD_WIFI_SSID), null).isNullOrBlank()

        val editor = prefs.edit()
        var migratedData = false

        if (!hasStructuredDs4) {
            val legacyMac = prefs.getString(LEGACY_DEVICE_MAC, "")?.trim().orEmpty()
            val legacyName = prefs.getString(LEGACY_DEVICE_NAME, "")?.trim().orEmpty()
            val legacySsid = prefs.getString(LEGACY_WIFI_SSID, "")?.trim().orEmpty()
            val legacyPass = prefs.getString(LEGACY_WIFI_PASS, DEFAULT_WIFI_PASS) ?: DEFAULT_WIFI_PASS
            val legacySavedSsid = prefs.getString(LEGACY_WIFI_SAVED_SSID, "")?.trim().orEmpty()
            val legacySavedPass = prefs.getString(LEGACY_WIFI_SAVED_PASS, "") ?: ""

            if (legacyMac.isNotBlank() || legacyName.isNotBlank() || legacySsid.isNotBlank()) {
                editor.putString(keyFor(VehicleId.DS4, FIELD_BT_MAC), legacyMac)
                editor.putString(keyFor(VehicleId.DS4, FIELD_BT_NAME), legacyName)
                editor.putString(keyFor(VehicleId.DS4, FIELD_WIFI_SSID), legacySsid)
                editor.putString(keyFor(VehicleId.DS4, FIELD_WIFI_PASS), legacyPass)
                editor.putString(keyFor(VehicleId.DS4, FIELD_WIFI_SAVED_SSID), legacySavedSsid)
                editor.putString(keyFor(VehicleId.DS4, FIELD_WIFI_SAVED_PASS), legacySavedPass)
                migratedData = true
            }
        }

        if (prefs.getString(KEY_ACTIVE_VEHICLE, null).isNullOrBlank()) {
            editor.putString(KEY_ACTIVE_VEHICLE, VehicleId.DS4.key)
        }
        editor.putBoolean(KEY_MIGRATED_V1, true)
        editor.commit()
        return migratedData
    }

    fun getActiveVehicle(): VehicleId {
        return VehicleId.fromKey(prefs.getString(KEY_ACTIVE_VEHICLE, VehicleId.DS4.key))
    }

    fun setActiveVehicle(vehicle: VehicleId) {
        prefs.edit().putString(KEY_ACTIVE_VEHICLE, vehicle.key).apply()
    }

    fun getConnectionMode(vehicle: VehicleId): VehicleConnectionMode {
        val saved = prefs.getString(keyFor(vehicle, FIELD_CONNECTION_MODE), null)
        val hasSavedWifi = !prefs.getString(keyFor(vehicle, FIELD_WIFI_SSID), "")?.trim().isNullOrEmpty()
        val defaultMode = when (vehicle) {
            VehicleId.DS4 -> VehicleConnectionMode.WIFI_ADAPTER
            VehicleId.PEUGEOT_3008 -> {
                if (hasSavedWifi) VehicleConnectionMode.WIFI_ADAPTER else VehicleConnectionMode.BT_OR_USB
            }
        }
        return if (!saved.isNullOrBlank()) {
            VehicleConnectionMode.fromKey(saved, defaultMode)
        } else {
            defaultMode
        }
    }

    fun saveConnectionMode(vehicle: VehicleId, mode: VehicleConnectionMode) {
        prefs.edit().putString(keyFor(vehicle, FIELD_CONNECTION_MODE), mode.key).apply()
    }

    fun getProfile(vehicle: VehicleId): VehicleProfile {
        return VehicleProfile(
            id = vehicle,
            btDeviceName = prefs.getString(keyFor(vehicle, FIELD_BT_NAME), "")?.trim().orEmpty(),
            btDeviceMac = prefs.getString(keyFor(vehicle, FIELD_BT_MAC), "")?.trim().orEmpty(),
            wifiSsid = prefs.getString(keyFor(vehicle, FIELD_WIFI_SSID), "")?.trim().orEmpty(),
            wifiPass = prefs.getString(keyFor(vehicle, FIELD_WIFI_PASS), DEFAULT_WIFI_PASS) ?: DEFAULT_WIFI_PASS,
            wifiSavedSsid = prefs.getString(keyFor(vehicle, FIELD_WIFI_SAVED_SSID), "")?.trim().orEmpty(),
            wifiSavedPass = prefs.getString(keyFor(vehicle, FIELD_WIFI_SAVED_PASS), "") ?: "",
            connectionMode = getConnectionMode(vehicle)
        )
    }

    fun getActiveProfile(): VehicleProfile = getProfile(getActiveVehicle())

    fun saveBluetooth(vehicle: VehicleId, mac: String, name: String) {
        prefs.edit()
            .putString(keyFor(vehicle, FIELD_BT_MAC), mac.trim())
            .putString(keyFor(vehicle, FIELD_BT_NAME), name.trim())
            .apply()
    }

    fun saveWifi(vehicle: VehicleId, ssid: String, pass: String, sync: Boolean = false) {
        val editor = prefs.edit()
            .putString(keyFor(vehicle, FIELD_WIFI_SSID), ssid.trim())
            .putString(keyFor(vehicle, FIELD_WIFI_PASS), pass)
        if (sync) editor.commit() else editor.apply()
    }

    fun saveWifiSsid(vehicle: VehicleId, ssid: String) {
        prefs.edit().putString(keyFor(vehicle, FIELD_WIFI_SSID), ssid.trim()).apply()
    }

    fun saveWifiPass(vehicle: VehicleId, pass: String) {
        prefs.edit().putString(keyFor(vehicle, FIELD_WIFI_PASS), pass).apply()
    }

    fun markWifiSavedInSystem(vehicle: VehicleId, ssid: String, pass: String) {
        prefs.edit()
            .putString(keyFor(vehicle, FIELD_WIFI_SAVED_SSID), ssid.trim())
            .putString(keyFor(vehicle, FIELD_WIFI_SAVED_PASS), pass)
            .apply()
    }

    fun isWifiSavedInSystem(vehicle: VehicleId, ssid: String, pass: String): Boolean {
        val p = getProfile(vehicle)
        return ssid.isNotBlank() &&
            p.wifiSavedSsid.equals(ssid.trim(), ignoreCase = true) &&
            p.wifiSavedPass == pass
    }

    /**
     * Identifica qué vehículo coincide con un dispositivo Bluetooth conectado.
     * Prioriza coincidencia exacta por dirección MAC y usa nombre BT como respaldo.
     */
    fun matchByBluetooth(mac: String?, name: String?): VehicleId? {
        val cleanMac = mac?.trim().orEmpty()
        val cleanName = name?.trim().orEmpty()
        val profiles = VehicleId.entries.map { getProfile(it) }

        if (cleanMac.isNotBlank()) {
            profiles.firstOrNull {
                it.btDeviceMac.isNotBlank() && it.btDeviceMac.equals(cleanMac, ignoreCase = true)
            }?.let { return it.id }
        }
        if (cleanName.isNotBlank()) {
            profiles.firstOrNull {
                it.btDeviceName.isNotBlank() && it.btDeviceName.equals(cleanName, ignoreCase = true)
            }?.let { return it.id }
        }
        return null
    }

    /**
     * Identifica qué vehículo coincide con una red Wi-Fi activa.
     * Solo tiene en cuenta vehículos en modo Adaptador Wi-Fi.
     */
    fun matchByWifi(ssid: String?): VehicleId? {
        val cleanSsid = ssid?.trim().orEmpty()
        if (cleanSsid.isBlank()) return null
        return VehicleId.entries
            .map { getProfile(it) }
            .firstOrNull {
                it.requiresWifi &&
                    it.wifiSsid.isNotBlank() &&
                    it.wifiSsid.equals(cleanSsid, ignoreCase = true)
            }?.id
    }

    /**
     * Dada una lista de redes Wi-Fi visibles (par SSID y nivel RSSI en dBm),
     * devuelve el vehículo configurado en modo Wi-Fi cuya red esté visible.
     * Si ambos vehículos son visibles a la vez (ej. garaje), elige el de señal más fuerte.
     */
    fun matchBestNearbyWifi(visibleNetworks: List<Pair<String, Int>>): Pair<VehicleId, String>? {
        if (visibleNetworks.isEmpty()) return null
        val profiles = VehicleId.entries
            .map { getProfile(it) }
            .filter { it.requiresWifi && it.wifiSsid.isNotBlank() }
        if (profiles.isEmpty()) return null

        var bestVehicle: VehicleId? = null
        var bestSsid: String? = null
        var bestLevel = Int.MIN_VALUE

        for ((rawSsid, level) in visibleNetworks) {
            val cleanSsid = rawSsid.trim()
            if (cleanSsid.isBlank()) continue
            val matched = profiles.firstOrNull {
                it.wifiSsid.equals(cleanSsid, ignoreCase = true)
            } ?: continue
            if (bestVehicle == null || level > bestLevel) {
                bestVehicle = matched.id
                bestSsid = cleanSsid
                bestLevel = level
            }
        }
        return if (bestVehicle != null && bestSsid != null) bestVehicle to bestSsid else null
    }

    fun hasAnyConfiguredIdentifier(): Boolean {
        return VehicleId.entries.any { id ->
            val p = getProfile(id)
            p.hasBluetooth || p.hasWifi
        }
    }

    fun exportProfilesJson(): JSONObject {
        val root = JSONObject()
        VehicleId.entries.forEach { vid ->
            val p = getProfile(vid)
            root.put(
                vid.key,
                JSONObject().apply {
                    put(FIELD_BT_MAC, p.btDeviceMac)
                    put(FIELD_BT_NAME, p.btDeviceName)
                    put(FIELD_WIFI_SSID, p.wifiSsid)
                    put(FIELD_WIFI_PASS, p.wifiPass)
                    put(FIELD_CONNECTION_MODE, p.connectionMode.key)
                }
            )
        }
        return root
    }

    fun importProfilesJson(json: JSONObject) {
        val editor = prefs.edit()
        val profilesObj = json.optJSONObject("profiles")
        if (profilesObj != null) {
            VehicleId.entries.forEach { vid ->
                val obj = profilesObj.optJSONObject(vid.key) ?: return@forEach
                obj.optString(FIELD_BT_MAC).takeIf { it.isNotBlank() }?.let {
                    editor.putString(keyFor(vid, FIELD_BT_MAC), it.trim())
                }
                obj.optString(FIELD_BT_NAME).takeIf { it.isNotBlank() }?.let {
                    editor.putString(keyFor(vid, FIELD_BT_NAME), it.trim())
                }
                if (obj.has(FIELD_WIFI_SSID)) {
                    editor.putString(keyFor(vid, FIELD_WIFI_SSID), obj.optString(FIELD_WIFI_SSID, "").trim())
                }
                if (obj.has(FIELD_WIFI_PASS)) {
                    editor.putString(keyFor(vid, FIELD_WIFI_PASS), obj.optString(FIELD_WIFI_PASS, DEFAULT_WIFI_PASS))
                }
                obj.optString(FIELD_CONNECTION_MODE).takeIf { it.isNotBlank() }?.let { rawMode ->
                    val fallback = if (vid == VehicleId.PEUGEOT_3008) {
                        VehicleConnectionMode.BT_OR_USB
                    } else {
                        VehicleConnectionMode.WIFI_ADAPTER
                    }
                    editor.putString(
                        keyFor(vid, FIELD_CONNECTION_MODE),
                        VehicleConnectionMode.fromKey(rawMode, fallback).key
                    )
                }
            }
            json.optString(KEY_ACTIVE_VEHICLE).takeIf { it.isNotBlank() }?.let {
                editor.putString(KEY_ACTIVE_VEHICLE, VehicleId.fromKey(it).key)
            }
        } else {
            // Compatibilidad con copias v1 (un solo coche -> se importa en DS4)
            json.optString(LEGACY_DEVICE_MAC).takeIf { it.isNotBlank() }?.let {
                editor.putString(keyFor(VehicleId.DS4, FIELD_BT_MAC), it.trim())
            }
            json.optString(LEGACY_DEVICE_NAME).takeIf { it.isNotBlank() }?.let {
                editor.putString(keyFor(VehicleId.DS4, FIELD_BT_NAME), it.trim())
            }
            if (json.has(LEGACY_WIFI_SSID)) {
                editor.putString(keyFor(VehicleId.DS4, FIELD_WIFI_SSID), json.optString(LEGACY_WIFI_SSID, "").trim())
            }
            if (json.has(LEGACY_WIFI_PASS)) {
                editor.putString(keyFor(VehicleId.DS4, FIELD_WIFI_PASS), json.optString(LEGACY_WIFI_PASS, DEFAULT_WIFI_PASS))
            }
        }
        editor.putBoolean(KEY_MIGRATED_V1, true)
        editor.commit()
    }
}
