package com.jstony.autocoche

object FormValidator {

    private val HTTP_OR_SCHEME_URL_REGEX =
        Regex("^[a-zA-Z][a-zA-Z0-9+.-]*://[^\\s/$.?#][^\\s]*$")
    private val APP_DEEP_LINK_REGEX =
        Regex("^(spotify|amznmp3|music):[^\\s]+$", RegexOption.IGNORE_CASE)

    fun validateWifiSsid(rawSsid: String): String? {
        val ssid = rawSsid.trim()
        if (ssid.isBlank()) {
            return "Introduce el nombre exacto de la red Wi-Fi del coche (ej: car-WiFi-XXX)."
        }
        if (ssid.contains('"') || ssid.contains('\n') || ssid.contains('\r') || ssid.contains('\t')) {
            return "El nombre Wi-Fi no puede contener comillas ni saltos de línea."
        }
        val byteLen = ssid.toByteArray(Charsets.UTF_8).size
        if (byteLen > 32) {
            return "El nombre Wi-Fi supera el máximo de 32 bytes ($byteLen/32)."
        }
        return null
    }

    fun validateWifiPassword(rawPassword: String): String? {
        if (rawPassword.isEmpty()) {
            // Permitido para redes Wi-Fi abiertas sin contraseña
            return null
        }
        if (rawPassword.contains('\n') || rawPassword.contains('\r')) {
            return "La clave Wi-Fi contiene caracteres no válidos."
        }
        if (rawPassword.length < 8) {
            return "La clave WPA2 debe tener al menos 8 caracteres (o dejarla vacía si la red es abierta)."
        }
        if (rawPassword.length > 63) {
            return "La clave Wi-Fi no puede superar 63 caracteres (${rawPassword.length}/63)."
        }
        return null
    }

    fun validatePlaylistUrl(rawUrl: String): String? {
        val url = rawUrl.trim()
        if (url.isEmpty()) return null
        if (url.startsWith(PlaylistShareParser.SEARCH_PREFIX, ignoreCase = true)) {
            return if (PlaylistShareParser.isSearchTarget(url)) {
                null
            } else {
                "Escribe el nombre de la playlist después de search:."
            }
        }
        if (url.any { it.isWhitespace() }) {
            return "El enlace no puede contener espacios."
        }
        if (!HTTP_OR_SCHEME_URL_REGEX.matches(url) && !APP_DEEP_LINK_REGEX.matches(url)) {
            return "Enlace no válido. Debe empezar por https:// (o dejarlo vacío)."
        }
        return null
    }

    fun validateBluetooth(profile: VehicleProfile): String? {
        if (!profile.hasBluetooth) {
            return "Elige primero el dispositivo Bluetooth de tu ${profile.id.displayName}."
        }
        return null
    }
}
