package com.jstony.autocoche

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class CloudConfig(
    val scriptUrl: String,
    val secret: String,
    val profileName: String,
    val autoBackup: Boolean
) {
    val profileId: String
        get() = CloudBackupCodec.sanitizeProfileId(profileName)

    val isConfigured: Boolean
        get() = CloudBackupCodec.validateScriptUrl(scriptUrl) == null &&
            CloudBackupCodec.validateSecret(secret) == null &&
            profileName.isNotBlank()
}

data class CloudProfileSummary(
    val profileId: String,
    val profileName: String,
    val updatedAt: String,
    val updatedAtMs: Long,
    val deviceName: String,
    val appVersion: String,
    val vehiclesConfigured: Int,
    val playlistsCount: Int,
    val appsCount: Int
)

data class CloudDownloadResult(
    val summary: CloudProfileSummary,
    val backupJsonString: String
)

sealed class CloudResult<out T> {
    data class Success<T>(val data: T) : CloudResult<T>()
    data class Error(val message: String) : CloudResult<Nothing>()
}

object CloudBackupClient {
    private const val CONNECT_TIMEOUT_MS = 10_000
    private const val READ_TIMEOUT_MS = 15_000
    private const val MAX_REDIRECTS = 6

    suspend fun ping(config: CloudConfig): CloudResult<Int> {
        val payload = JSONObject().apply {
            put("action", "ping")
            put("secret", config.secret.trim())
        }
        return when (val res = postJson(config.scriptUrl.trim(), payload)) {
            is CloudResult.Error -> res
            is CloudResult.Success -> CloudResult.Success(res.data.optInt("profiles_count", 0))
        }
    }

    suspend fun upload(
        config: CloudConfig,
        backupJson: JSONObject,
        deviceName: String,
        appVersion: String,
        vehiclesConfigured: Int,
        playlistsCount: Int,
        appsCount: Int
    ): CloudResult<CloudProfileSummary> {
        val cleanName = CloudBackupCodec.sanitizeDisplayName(config.profileName)
        val payload = JSONObject().apply {
            put("action", "upload")
            put("secret", config.secret.trim())
            put("profile_id", CloudBackupCodec.sanitizeProfileId(cleanName))
            put("profile_name", cleanName)
            put("device_name", deviceName)
            put("app_version", appVersion)
            put(
                "summary",
                JSONObject().apply {
                    put("vehicles_configured", vehiclesConfigured)
                    put("playlists_count", playlistsCount)
                    put("apps_count", appsCount)
                }
            )
            put("backup", backupJson)
        }
        return when (val res = postJson(config.scriptUrl.trim(), payload)) {
            is CloudResult.Error -> res
            is CloudResult.Success -> {
                val profileObj = res.data.optJSONObject("profile")
                val summary = if (profileObj != null) {
                    parseSummary(profileObj)
                } else {
                    CloudProfileSummary(
                        profileId = config.profileId,
                        profileName = cleanName,
                        updatedAt = "",
                        updatedAtMs = System.currentTimeMillis(),
                        deviceName = deviceName,
                        appVersion = appVersion,
                        vehiclesConfigured = vehiclesConfigured,
                        playlistsCount = playlistsCount,
                        appsCount = appsCount
                    )
                }
                CloudResult.Success(summary)
            }
        }
    }

    suspend fun listProfiles(config: CloudConfig): CloudResult<List<CloudProfileSummary>> {
        val payload = JSONObject().apply {
            put("action", "list")
            put("secret", config.secret.trim())
        }
        return when (val res = postJson(config.scriptUrl.trim(), payload)) {
            is CloudResult.Error -> res
            is CloudResult.Success -> {
                val arr = res.data.optJSONArray("profiles")
                val items = mutableListOf<CloudProfileSummary>()
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        items.add(parseSummary(obj))
                    }
                }
                items.sortByDescending { it.updatedAtMs }
                CloudResult.Success(items)
            }
        }
    }

    suspend fun downloadProfile(
        config: CloudConfig,
        targetProfileId: String
    ): CloudResult<CloudDownloadResult> {
        val payload = JSONObject().apply {
            put("action", "download")
            put("secret", config.secret.trim())
            put("profile_id", CloudBackupCodec.sanitizeProfileId(targetProfileId))
        }
        return when (val res = postJson(config.scriptUrl.trim(), payload)) {
            is CloudResult.Error -> res
            is CloudResult.Success -> {
                val envelope = res.data.optJSONObject("envelope")
                    ?: res.data.optJSONObject("backup")
                    ?: return CloudResult.Error("La respuesta de Drive no contenía datos de copia.")
                val profileObj = res.data.optJSONObject("profile")
                val summary = if (profileObj != null) {
                    parseSummary(profileObj)
                } else {
                    parseSummary(envelope)
                }
                CloudResult.Success(
                    CloudDownloadResult(
                        summary = summary,
                        backupJsonString = envelope.toString(2)
                    )
                )
            }
        }
    }

    private fun parseSummary(obj: JSONObject): CloudProfileSummary {
        val summaryObj = obj.optJSONObject("summary")
        val rawId = obj.optString("profile_id", "").trim()
        val rawName = obj.optString("profile_name", "").trim()
        val cleanName = CloudBackupCodec.sanitizeDisplayName(rawName.ifBlank { rawId })
        val cleanId = CloudBackupCodec.sanitizeProfileId(rawId.ifBlank { cleanName })
        return CloudProfileSummary(
            profileId = cleanId,
            profileName = cleanName,
            updatedAt = obj.optString("updated_at", "").trim(),
            updatedAtMs = obj.optLong("updated_at_ms", 0L),
            deviceName = obj.optString("device_name", "").trim(),
            appVersion = obj.optString("app_version", "").trim(),
            vehiclesConfigured = summaryObj?.optInt("vehicles_configured", 0) ?: 0,
            playlistsCount = summaryObj?.optInt("playlists_count", 0) ?: 0,
            appsCount = summaryObj?.optInt("apps_count", 0) ?: 0
        )
    }

    private suspend fun postJson(
        scriptUrl: String,
        payload: JSONObject
    ): CloudResult<JSONObject> = withContext(Dispatchers.IO) {
        val bodyBytes = payload.toString().toByteArray(Charsets.UTF_8)
        var currentUrl = scriptUrl
        var usePost = true

        try {
            repeat(MAX_REDIRECTS + 1) {
                val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = false
                    connectTimeout = CONNECT_TIMEOUT_MS
                    readTimeout = READ_TIMEOUT_MS
                    setRequestProperty("Accept", "application/json")
                    setRequestProperty("User-Agent", "AutoCoche-Android")
                    if (usePost) {
                        requestMethod = "POST"
                        doOutput = true
                        setRequestProperty("Content-Type", "application/json; charset=utf-8")
                        setFixedLengthStreamingMode(bodyBytes.size)
                    } else {
                        requestMethod = "GET"
                        doOutput = false
                    }
                }

                try {
                    if (usePost) {
                        conn.outputStream.use { it.write(bodyBytes) }
                    }

                    val code = conn.responseCode
                    if (code == HttpURLConnection.HTTP_MOVED_PERM ||
                        code == HttpURLConnection.HTTP_MOVED_TEMP ||
                        code == HttpURLConnection.HTTP_SEE_OTHER ||
                        code == 307 ||
                        code == 308
                    ) {
                        val location = conn.getHeaderField("Location").orEmpty()
                        if (location.isBlank()) {
                            return@withContext CloudResult.Error("Redirección de Google sin destino.")
                        }
                        if (location.contains("accounts.google.com", ignoreCase = true) ||
                            location.contains("ServiceLogin", ignoreCase = true)
                        ) {
                            return@withContext CloudResult.Error(
                                "Google pidió iniciar sesión. Revisa que el Apps Script esté desplegado con acceso 'Cualquier persona'."
                            )
                        }
                        currentUrl = URL(URL(currentUrl), location).toString()
                        if (code == HttpURLConnection.HTTP_MOVED_PERM ||
                            code == HttpURLConnection.HTTP_MOVED_TEMP ||
                            code == HttpURLConnection.HTTP_SEE_OTHER
                        ) {
                            usePost = false
                        }
                        return@repeat
                    }

                    val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                    val responseBody = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                    val trimmed = responseBody.trim()

                    if (trimmed.startsWith("<")) {
                        return@withContext CloudResult.Error(
                            "Google devolvió una página web en vez de JSON. Revisa que la URL termine en /exec y que el acceso sea 'Cualquier persona'."
                        )
                    }
                    if (trimmed.isEmpty()) {
                        return@withContext CloudResult.Error("Respuesta vacía del servidor (HTTP $code).")
                    }

                    val json = try {
                        JSONObject(trimmed)
                    } catch (_: Exception) {
                        return@withContext CloudResult.Error("Respuesta no válida de Google Drive (HTTP $code).")
                    }

                    if (!json.optBoolean("ok", false)) {
                        val errCode = json.optString("error", "").trim()
                        val serverMsg = json.optString("message", "").trim()
                        val friendly = when (errCode) {
                            "unauthorized" -> "Clave secreta incorrecta. Revisa que coincida con SECRET_KEY en tu script."
                            "secret_not_configured" -> "Falta configurar SECRET_KEY dentro del archivo AutoCocheBackup.gs en Apps Script."
                            "not_found" -> serverMsg.ifBlank { "No existe esa copia en Google Drive." }
                            "invalid_backup" -> "La copia enviada no tiene un formato válido."
                            "payload_too_large" -> "La copia supera el tamaño máximo permitido (512 KB)."
                            "busy" -> "Google Drive está ocupado guardando otra copia. Inténtalo de nuevo."
                            else -> serverMsg.ifBlank {
                                "Error en Google Drive (${errCode.ifBlank { "HTTP $code" }})."
                            }
                        }
                        return@withContext CloudResult.Error(friendly)
                    }

                    return@withContext CloudResult.Success(json)
                } finally {
                    conn.disconnect()
                }
            }
            CloudResult.Error("Demasiadas redirecciones conectando con Google Apps Script.")
        } catch (e: Exception) {
            CloudResult.Error("Sin conexión con Drive: ${e.localizedMessage ?: "error de red"}")
        }
    }
}
