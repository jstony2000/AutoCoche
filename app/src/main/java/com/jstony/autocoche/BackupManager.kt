package com.jstony.autocoche

import android.content.SharedPreferences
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
    }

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

    fun importFromJson(jsonString: String) {
        val json = JSONObject(jsonString)
        profileManager.importProfilesJson(json)

        val editor = prefs.edit()
        if (json.has(KEY_DELAY_SECONDS)) {
            editor.putInt(KEY_DELAY_SECONDS, json.optInt(KEY_DELAY_SECONDS, 8))
        }
        if (json.has(KEY_AUTO_PLAY)) {
            editor.putBoolean(KEY_AUTO_PLAY, json.optBoolean(KEY_AUTO_PLAY, true))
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
}
