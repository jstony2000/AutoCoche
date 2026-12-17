package com.jstony.autocoche

import java.text.Normalizer
import java.text.SimpleDateFormat
import java.util.Base64
import java.util.Calendar
import java.util.Date
import java.util.Locale

data class CloudInvite(
    val scriptUrl: String,
    val secret: String,
    val suggestedProfile: String
)

object CloudBackupCodec {
    const val INVITE_PREFIX = "autocoche-cloud://v1/"

    private val COMBINING_MARKS_REGEX = Regex("\\p{InCombiningDiacriticalMarks}+")
    private val NON_PROFILE_ID_REGEX = Regex("[^a-z0-9_-]+")
    private val MULTI_DASH_REGEX = Regex("-+")
    private val CONTROL_CHARS_REGEX = Regex("[\\u0000-\\u001F\\u007F]+")
    private val MULTI_SPACE_REGEX = Regex("\\s+")
    private val INVITE_EXTRACT_REGEX =
        Regex("""autocoche-cloud://v1/([A-Za-z0-9_-]+)""", RegexOption.IGNORE_CASE)

    fun sanitizeDisplayName(raw: String): String {
        val cleaned = CONTROL_CHARS_REGEX.replace(raw, " ")
            .let { MULTI_SPACE_REGEX.replace(it, " ") }
            .trim()
            .take(24)
            .trim()
        return if (cleaned.isNotEmpty()) cleaned else "Principal"
    }

    fun sanitizeProfileId(displayName: String): String {
        val decomposed = Normalizer.normalize(displayName.trim(), Normalizer.Form.NFD)
        val ascii = COMBINING_MARKS_REGEX.replace(decomposed, "")
        val slug = NON_PROFILE_ID_REGEX.replace(ascii.lowercase(Locale.ROOT), "-")
            .let { MULTI_DASH_REGEX.replace(it, "-") }
            .trim('-')
            .take(24)
            .trimEnd('-')
        return if (slug.isNotEmpty()) slug else "principal"
    }

    fun validateScriptUrl(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) {
            return "Pega la URL de tu Google Apps Script (/exec)."
        }
        if (trimmed.any { it.isWhitespace() }) {
            return "La URL no puede contener espacios."
        }
        if (!trimmed.startsWith("https://", ignoreCase = true)) {
            return "La URL debe empezar por https://"
        }

        val afterScheme = trimmed.substring(8)
        val host = afterScheme.substringBefore('/').substringBefore('?').substringBefore('#')
        if (host.isEmpty() || !host.contains('.')) {
            return "La URL no tiene un dominio válido."
        }

        val lower = trimmed.lowercase(Locale.ROOT)
        val pathWithoutQuery = lower.substringBefore('?').substringBefore('#')
        if (host.equals("script.google.com", ignoreCase = true)) {
            if (pathWithoutQuery.endsWith("/edit") || pathWithoutQuery.contains("/edit/")) {
                return "Has pegado la URL del editor (/edit). En Apps Script pulsa Implementar y copia la URL de la aplicación web que termina en /exec."
            }
            if (!pathWithoutQuery.endsWith("/exec")) {
                return "Usa la URL de implementación de Google Apps Script que termina en /exec."
            }
        }
        return null
    }

    fun validateSecret(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) {
            return "Escribe la clave secreta del script."
        }
        if (trimmed.contains('\n') || trimmed.contains('\r')) {
            return "La clave secreta no puede tener saltos de línea."
        }
        if (trimmed.length < 4) {
            return "La clave secreta debe tener al menos 4 caracteres."
        }
        if (trimmed == "CAMBIA_ESTA_CLAVE_POR_UNA_TUYA") {
            return "Cambia primero SECRET_KEY dentro del script por una clave tuya."
        }
        return null
    }

    fun encodeInviteLink(
        scriptUrl: String,
        secret: String,
        suggestedProfile: String
    ): String {
        val cleanUrl = scriptUrl.trim()
        val cleanSecret = secret.trim()
        val cleanProfile = sanitizeDisplayName(suggestedProfile)
        val payload = "url=$cleanUrl\nsecret=$cleanSecret\nprofile=$cleanProfile"
        val encoded = Base64.getUrlEncoder()
            .withoutPadding()
            .encodeToString(payload.toByteArray(Charsets.UTF_8))
        return "$INVITE_PREFIX$encoded"
    }

    fun decodeInviteLink(rawText: String?): CloudInvite? {
        if (rawText.isNullOrBlank()) return null
        val match = INVITE_EXTRACT_REGEX.find(rawText) ?: return null
        val token = match.groupValues.getOrNull(1)?.takeIf { it.isNotBlank() } ?: return null

        val decodedText = try {
            val bytes = Base64.getUrlDecoder().decode(token)
            String(bytes, Charsets.UTF_8)
        } catch (_: IllegalArgumentException) {
            return null
        }

        var url = ""
        var secret = ""
        var profile = ""

        decodedText.lineSequence().forEach { rawLine ->
            val line = rawLine.trimEnd('\r')
            val idx = line.indexOf('=')
            if (idx <= 0) return@forEach
            val key = line.substring(0, idx).trim().lowercase(Locale.ROOT)
            val value = line.substring(idx + 1).trim()
            when (key) {
                "url" -> url = value
                "secret" -> secret = value
                "profile" -> profile = value
            }
        }

        if (validateScriptUrl(url) != null || validateSecret(secret) != null) {
            return null
        }
        val cleanProfile = if (profile.isBlank()) "Vane" else sanitizeDisplayName(profile)
        return CloudInvite(
            scriptUrl = url,
            secret = secret,
            suggestedProfile = cleanProfile
        )
    }

    fun buildInviteShareMessage(
        scriptUrl: String,
        secret: String,
        suggestedProfile: String
    ): String {
        val cleanProfile = sanitizeDisplayName(suggestedProfile)
        val link = encodeInviteLink(scriptUrl, secret, cleanProfile)
        return buildString {
            appendLine("🚗 Invitación AutoCoche · Backup en Google Drive")
            appendLine("Perfil sugerido: $cleanProfile")
            appendLine()
            appendLine("Toca este enlace con AutoCoche o copia este mensaje y pulsa \"Pegar invitación\" dentro de Copia de seguridad:")
            append(link)
        }
    }

    fun maskScriptUrl(url: String): String {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return ""
        val withoutScheme = trimmed.removePrefix("https://").removePrefix("http://")
        val host = withoutScheme.substringBefore('/')
        val lastSeg = withoutScheme.substringBefore('?').substringAfterLast('/', "")
        return if (lastSeg.isNotEmpty() && lastSeg != host) {
            "$host/…/$lastSeg"
        } else {
            host
        }
    }

    fun isCloudSyncablePreferenceKey(key: String?): Boolean {
        if (key.isNullOrBlank()) return false
        if (key.startsWith("cloud_")) return false
        if (key == "last_bg_bt_trigger_at") return false
        if (key == "vehicle_profiles_migrated_v1") return false
        if (key.startsWith("wifi_saved_") || key.contains("_wifi_saved_")) return false
        return true
    }

    fun formatSyncTimestamp(
        timestampMs: Long,
        nowMs: Long = System.currentTimeMillis()
    ): String {
        if (timestampMs <= 0L) return "Sin copias aún"
        val diffMs = (nowMs - timestampMs).coerceAtLeast(0L)
        if (diffMs < 60_000L) return "Hace un momento"
        if (diffMs < 3_600_000L) {
            val mins = (diffMs / 60_000L).coerceAtLeast(1L)
            return "Hace $mins min"
        }

        val locale = Locale("es", "ES")
        val timeFmt = SimpleDateFormat("HH:mm", locale)
        val dateFmt = SimpleDateFormat("dd/MM HH:mm", locale)

        val tsCal = Calendar.getInstance().apply { timeInMillis = timestampMs }
        val nowCal = Calendar.getInstance().apply { timeInMillis = nowMs }
        val timeStr = timeFmt.format(Date(timestampMs))

        if (tsCal.get(Calendar.YEAR) == nowCal.get(Calendar.YEAR) &&
            tsCal.get(Calendar.DAY_OF_YEAR) == nowCal.get(Calendar.DAY_OF_YEAR)
        ) {
            return "Hoy $timeStr"
        }

        val yesterdayCal = Calendar.getInstance().apply {
            timeInMillis = nowMs
            add(Calendar.DAY_OF_YEAR, -1)
        }
        if (tsCal.get(Calendar.YEAR) == yesterdayCal.get(Calendar.YEAR) &&
            tsCal.get(Calendar.DAY_OF_YEAR) == yesterdayCal.get(Calendar.DAY_OF_YEAR)
        ) {
            return "Ayer $timeStr"
        }

        return dateFmt.format(Date(timestampMs))
    }
}
