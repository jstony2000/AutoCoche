package com.jstony.autocoche

import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

class BackupManager(
    private val prefs: SharedPreferences,
    private val profileManager: VehicleProfileManager
) {
    companion object {
        const val KEY_DEVICE_MAC = "device_mac"
        const val KEY_DEVICE_NAME = "device_name"
        const val KEY_WIFI_SSID = "wifi_ssid"
        const val KEY_WIFI_PASS = "wifi_pass"
        const val KEY_DELAY_SECONDS = "delay_seconds"
        const val KEY_AUTO_PLAY = "auto_play"
        const val KEY_AUTO_CONNECT_DETECTED = "auto_connect_detected"
        const val KEY_AUTO_CONNECT_ON_OPEN = "auto_connect_on_open"
        const val KEY_PLAYLIST_URL = "playlist_url"
        const val KEY_PLAYLIST_NAME = "playlist_name"
        const val KEY_SAVED_PLAYLISTS_JSON = "saved_playlists_json"
        const val KEY_APP_ACTIVE_PLAYLISTS_JSON = "active_playlists_by_app_json"
        const val KEY_MUSIC_MODE = "music_mode"
        const val KEY_MUSIC_APP_PKG = "music_app_pkg"
        const val KEY_MUSIC_APP_NAME = "music_app_name"
        const val KEY_SAVED_APPS_JSON = "saved_music_apps_json"
        const val KEY_FOLDER_URI = "folder_uri"
        const val KEY_FOLDER_NAME = "folder_name"
        const val KEY_SAVED_FOLDERS_JSON = "saved_folders_json"
        const val KEY_SHUFFLE = "folder_shuffle"

        private const val MODE_APP = "app"
        private const val MODE_FOLDER = "folder"
        private const val DEFAULT_MUSIC_PKG = "com.amazon.mp3"
        private const val DEFAULT_MUSIC_NAME = "Amazon Music"
        private const val MAX_SAVED_APPS = 12
        private const val MAX_SAVED_PLAYLISTS = 50
    }

    private data class BackupApp(val pkg: String, val name: String)
    private data class BackupPlaylist(val name: String, val url: String, val appPkg: String)

    fun exportToJson(): JSONObject {
        val activeProfile = profileManager.getActiveProfile()
        return JSONObject().apply {
            put("version", 2)
            put("active_vehicle_id", activeProfile.id.key)
            put("profiles", profileManager.exportProfilesJson())
            put(KEY_DEVICE_MAC, activeProfile.btDeviceMac)
            put(KEY_DEVICE_NAME, activeProfile.btDeviceName)
            put(KEY_WIFI_SSID, activeProfile.wifiSsid)
            put(KEY_WIFI_PASS, activeProfile.wifiPass)
            put(KEY_DELAY_SECONDS, prefs.getInt(KEY_DELAY_SECONDS, 8))
            put(KEY_AUTO_PLAY, prefs.getBoolean(KEY_AUTO_PLAY, true))
            put(KEY_AUTO_CONNECT_DETECTED, prefs.getBoolean(KEY_AUTO_CONNECT_DETECTED, true))
            put(KEY_AUTO_CONNECT_ON_OPEN, prefs.getBoolean(KEY_AUTO_CONNECT_ON_OPEN, true))
            put(KEY_PLAYLIST_URL, prefs.getString(KEY_PLAYLIST_URL, "") ?: "")
            put(KEY_PLAYLIST_NAME, prefs.getString(KEY_PLAYLIST_NAME, "") ?: "")
            put(KEY_SAVED_PLAYLISTS_JSON, prefs.getString(KEY_SAVED_PLAYLISTS_JSON, "") ?: "")
            put(KEY_APP_ACTIVE_PLAYLISTS_JSON, prefs.getString(KEY_APP_ACTIVE_PLAYLISTS_JSON, "") ?: "")
            put(KEY_MUSIC_MODE, prefs.getString(KEY_MUSIC_MODE, MODE_APP) ?: MODE_APP)
            put(KEY_MUSIC_APP_PKG, prefs.getString(KEY_MUSIC_APP_PKG, DEFAULT_MUSIC_PKG) ?: DEFAULT_MUSIC_PKG)
            put(KEY_MUSIC_APP_NAME, prefs.getString(KEY_MUSIC_APP_NAME, DEFAULT_MUSIC_NAME) ?: DEFAULT_MUSIC_NAME)
            put(KEY_SAVED_APPS_JSON, prefs.getString(KEY_SAVED_APPS_JSON, "") ?: "")
            put(KEY_FOLDER_URI, prefs.getString(KEY_FOLDER_URI, "") ?: "")
            put(KEY_FOLDER_NAME, prefs.getString(KEY_FOLDER_NAME, "") ?: "")
            put(KEY_SAVED_FOLDERS_JSON, prefs.getString(KEY_SAVED_FOLDERS_JSON, "") ?: "")
            put(KEY_SHUFFLE, prefs.getBoolean(KEY_SHUFFLE, false))
        }
    }

    fun unwrapBackupJson(jsonString: String): JSONObject {
        val root = JSONObject(jsonString)
        val backup = if (root.has("cloud_schema") && root.optJSONObject("backup") != null) {
            root.getJSONObject("backup")
        } else {
            root
        }
        val recognizedKeys = listOf(
            "profiles",
            KEY_SAVED_PLAYLISTS_JSON,
            KEY_DEVICE_MAC,
            KEY_WIFI_SSID,
            KEY_MUSIC_APP_PKG,
            KEY_SAVED_APPS_JSON,
            KEY_PLAYLIST_URL
        )
        if (recognizedKeys.none { backup.has(it) }) {
            throw IllegalArgumentException("El archivo no es una copia válida de AutoCoche.")
        }
        return backup
    }

    fun importFromJson(jsonString: String) {
        val json = unwrapBackupJson(jsonString)
        profileManager.importProfilesJson(json)

        val editor = prefs.edit()
        if (json.has(KEY_DELAY_SECONDS)) {
            editor.putInt(KEY_DELAY_SECONDS, json.optInt(KEY_DELAY_SECONDS, 8))
        }
        if (json.has(KEY_AUTO_PLAY)) {
            editor.putBoolean(KEY_AUTO_PLAY, json.optBoolean(KEY_AUTO_PLAY, true))
        }
        if (json.has(KEY_AUTO_CONNECT_DETECTED)) {
            editor.putBoolean(KEY_AUTO_CONNECT_DETECTED, json.optBoolean(KEY_AUTO_CONNECT_DETECTED, true))
        }
        if (json.has(KEY_AUTO_CONNECT_ON_OPEN)) {
            editor.putBoolean(KEY_AUTO_CONNECT_ON_OPEN, json.optBoolean(KEY_AUTO_CONNECT_ON_OPEN, true))
        }
        if (json.has(KEY_PLAYLIST_URL)) {
            editor.putString(KEY_PLAYLIST_URL, json.optString(KEY_PLAYLIST_URL, "").trim())
        }
        if (json.has(KEY_PLAYLIST_NAME)) {
            editor.putString(KEY_PLAYLIST_NAME, json.optString(KEY_PLAYLIST_NAME, "").trim())
        }
        json.optString(KEY_SAVED_PLAYLISTS_JSON).takeIf { it.isNotBlank() }?.let {
            editor.putString(KEY_SAVED_PLAYLISTS_JSON, it)
        }
        json.optString(KEY_APP_ACTIVE_PLAYLISTS_JSON).takeIf { it.isNotBlank() }?.let {
            editor.putString(KEY_APP_ACTIVE_PLAYLISTS_JSON, it)
        }
        json.optString(KEY_MUSIC_MODE).takeIf { it == MODE_APP || it == MODE_FOLDER }?.let {
            editor.putString(KEY_MUSIC_MODE, it)
        }
        json.optString(KEY_MUSIC_APP_PKG).takeIf { it.isNotBlank() }?.let {
            editor.putString(KEY_MUSIC_APP_PKG, it)
        }
        json.optString(KEY_MUSIC_APP_NAME).takeIf { it.isNotBlank() }?.let {
            editor.putString(KEY_MUSIC_APP_NAME, it)
        }
        json.optString(KEY_SAVED_APPS_JSON).takeIf { it.isNotBlank() }?.let {
            editor.putString(KEY_SAVED_APPS_JSON, it)
        }
        json.optString(KEY_FOLDER_URI).takeIf { it.isNotBlank() }?.let {
            editor.putString(KEY_FOLDER_URI, it)
        }
        json.optString(KEY_FOLDER_NAME).takeIf { it.isNotBlank() }?.let {
            editor.putString(KEY_FOLDER_NAME, it)
        }
        json.optString(KEY_SAVED_FOLDERS_JSON).takeIf { it.isNotBlank() }?.let {
            editor.putString(KEY_SAVED_FOLDERS_JSON, it)
        }
        if (json.has(KEY_SHUFFLE)) {
            editor.putBoolean(KEY_SHUFFLE, json.optBoolean(KEY_SHUFFLE, false))
        }
        editor.commit()
    }

    fun importVehiclesOnly(jsonString: String) {
        val json = unwrapBackupJson(jsonString)
        profileManager.importProfilesJson(json)
    }

    fun mergePlaylistsAndAppsFromJson(jsonString: String): Pair<Int, Int> {
        val json = unwrapBackupJson(jsonString)

        val existingAppsRaw = prefs.getString(KEY_SAVED_APPS_JSON, null)
        val existingApps = parseAppsJson(existingAppsRaw).toMutableList()
        if (existingAppsRaw == null &&
            prefs.getString(KEY_SAVED_FOLDERS_JSON, null).isNullOrBlank() &&
            existingApps.none { it.pkg == DEFAULT_MUSIC_PKG }
        ) {
            existingApps.add(0, BackupApp(DEFAULT_MUSIC_PKG, DEFAULT_MUSIC_NAME))
        }
        val existingAppPkgs = existingApps.map { it.pkg }.toMutableSet()

        val incomingApps = parseAppsJson(json.optString(KEY_SAVED_APPS_JSON, "")).toMutableList()
        val incomingMainPkg = json.optString(KEY_MUSIC_APP_PKG, "").trim()
        val incomingMainName = json.optString(KEY_MUSIC_APP_NAME, "").trim()
        if (incomingApps.isEmpty() && incomingMainPkg.isNotBlank() && incomingMainName.isNotBlank()) {
            incomingApps.add(BackupApp(incomingMainPkg, incomingMainName))
        }

        var addedApps = 0
        for (app in incomingApps) {
            if (existingApps.size >= MAX_SAVED_APPS) break
            if (existingAppPkgs.add(app.pkg)) {
                existingApps.add(app)
                addedApps++
            }
        }

        val existingPlaylists = parsePlaylistsJson(prefs.getString(KEY_SAVED_PLAYLISTS_JSON, null)).toMutableList()
        val seenPlaylistKeys = existingPlaylists.map { "${it.appPkg}|${it.url}" }.toMutableSet()
        val seenPlaylistUrls = existingPlaylists.map { it.url }.toMutableSet()

        val incomingPlaylists = parsePlaylistsJson(json.optString(KEY_SAVED_PLAYLISTS_JSON, "")).toMutableList()
        val singleUrl = json.optString(KEY_PLAYLIST_URL, "").trim()
        val singleName = json.optString(KEY_PLAYLIST_NAME, "").trim()
        if (singleUrl.isNotBlank() && singleName.isNotBlank()) {
            val singleAppPkg = incomingMainPkg.ifBlank { DEFAULT_MUSIC_PKG }
            if (incomingPlaylists.none { it.url == singleUrl && (it.appPkg == singleAppPkg || it.appPkg.isBlank()) }) {
                incomingPlaylists.add(BackupPlaylist(singleName, singleUrl, singleAppPkg))
            }
        }

        var addedPlaylists = 0
        for (playlist in incomingPlaylists) {
            if (existingPlaylists.size >= MAX_SAVED_PLAYLISTS) break
            val compositeKey = "${playlist.appPkg}|${playlist.url}"
            if (seenPlaylistKeys.contains(compositeKey)) continue
            if (playlist.appPkg.isBlank() && seenPlaylistUrls.contains(playlist.url)) continue
            seenPlaylistKeys.add(compositeKey)
            seenPlaylistUrls.add(playlist.url)
            existingPlaylists.add(playlist)
            addedPlaylists++
        }

        val editor = prefs.edit()
        var changed = false
        if (addedApps > 0) {
            val appsArr = JSONArray()
            existingApps.distinctBy { it.pkg }.take(MAX_SAVED_APPS).forEach { app ->
                appsArr.put(JSONObject().put("pkg", app.pkg).put("name", app.name))
            }
            editor.putString(KEY_SAVED_APPS_JSON, appsArr.toString())
            changed = true
        }
        if (addedPlaylists > 0) {
            val plArr = JSONArray()
            existingPlaylists.distinctBy { "${it.appPkg}|${it.url}" }.take(MAX_SAVED_PLAYLISTS).forEach { pl ->
                plArr.put(
                    JSONObject()
                        .put("name", pl.name)
                        .put("url", pl.url)
                        .put("appPkg", pl.appPkg)
                )
            }
            editor.putString(KEY_SAVED_PLAYLISTS_JSON, plArr.toString())
            changed = true
        }
        if (changed) {
            editor.commit()
        }

        return addedApps to addedPlaylists
    }

    fun importVehiclesAndMergePlaylists(jsonString: String): Pair<Int, Int> {
        importVehiclesOnly(jsonString)
        return mergePlaylistsAndAppsFromJson(jsonString)
    }

    fun getBackupSummary(): Triple<Int, Int, Int> {
        val vehicles = VehicleId.entries.count { id ->
            val p = profileManager.getProfile(id)
            p.hasBluetooth || p.hasWifi
        }
        val playlists = parsePlaylistsJson(prefs.getString(KEY_SAVED_PLAYLISTS_JSON, null))
        val playlistsCount = if (playlists.isNotEmpty()) {
            playlists.size
        } else if (!prefs.getString(KEY_PLAYLIST_URL, "").isNullOrBlank()) {
            1
        } else {
            0
        }

        val appsRaw = prefs.getString(KEY_SAVED_APPS_JSON, null)
        val apps = parseAppsJson(appsRaw)
        val appsCount = when {
            apps.isNotEmpty() -> apps.size
            appsRaw == null && prefs.getString(KEY_SAVED_FOLDERS_JSON, null).isNullOrBlank() -> 1
            else -> 0
        }
        return Triple(vehicles, playlistsCount, appsCount)
    }

    fun summarizeJson(jsonString: String): Triple<Int, Int, Int> {
        val json = unwrapBackupJson(jsonString)
        val profilesObj = json.optJSONObject("profiles")
        val vehicles = if (profilesObj != null) {
            VehicleId.entries.count { vid ->
                val obj = profilesObj.optJSONObject(vid.key)
                obj != null && (
                    obj.optString("bt_device_mac", "").isNotBlank() ||
                        obj.optString("wifi_ssid", "").isNotBlank()
                    )
            }
        } else if (
            json.optString(KEY_DEVICE_MAC, "").isNotBlank() ||
            json.optString(KEY_WIFI_SSID, "").isNotBlank()
        ) {
            1
        } else {
            0
        }

        val playlists = parsePlaylistsJson(json.optString(KEY_SAVED_PLAYLISTS_JSON, ""))
        val playlistsCount = if (playlists.isNotEmpty()) {
            playlists.size
        } else if (json.optString(KEY_PLAYLIST_URL, "").isNotBlank()) {
            1
        } else {
            0
        }

        val apps = parseAppsJson(json.optString(KEY_SAVED_APPS_JSON, ""))
        val appsCount = if (apps.isNotEmpty()) {
            apps.size
        } else if (json.optString(KEY_MUSIC_APP_PKG, "").isNotBlank()) {
            1
        } else {
            0
        }
        return Triple(vehicles, playlistsCount, appsCount)
    }

    private fun parseAppsJson(raw: String?): List<BackupApp> {
        if (raw.isNullOrBlank()) return emptyList()
        val result = mutableListOf<BackupApp>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val pkg = obj.optString("pkg", "").trim()
                val name = obj.optString("name", "").trim()
                if (pkg.isNotBlank() && name.isNotBlank()) {
                    result.add(BackupApp(pkg, name))
                }
            }
        } catch (_: Exception) {
        }
        return result
    }

    private fun parsePlaylistsJson(raw: String?): List<BackupPlaylist> {
        if (raw.isNullOrBlank()) return emptyList()
        val result = mutableListOf<BackupPlaylist>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val name = obj.optString("name", "").trim()
                val url = obj.optString("url", "").trim()
                val appPkg = obj.optString("appPkg", "").trim()
                if (name.isNotBlank() && url.isNotBlank()) {
                    result.add(BackupPlaylist(name, url, appPkg))
                }
            }
        } catch (_: Exception) {
        }
        return result
    }
}
