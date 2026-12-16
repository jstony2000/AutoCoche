package com.jstony.autocoche

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

data class UpdateInfo(
    val versionCode: Long,
    val versionName: String,
    val apkUrl: String,
    val notes: String
)

sealed class UpdateCheckResult {
    data class Available(val info: UpdateInfo) : UpdateCheckResult()
    data class UpToDate(val currentVersionName: String, val currentVersionCode: Long) : UpdateCheckResult()
    data class Error(val message: String) : UpdateCheckResult()
}

sealed class UpdateDownloadResult {
    data class Ready(
        val apkFile: File,
        val signatureMatches: Boolean,
        val apkVersionCode: Long
    ) : UpdateDownloadResult()

    data class Error(val message: String) : UpdateDownloadResult()
}

object AppUpdater {
    private const val VERSION_JSON_URL =
        "https://github.com/jstony2000/AutoCoche/releases/latest/download/version.json"
    private const val MIN_VALID_APK_BYTES = 100_000L

    @Suppress("DEPRECATION")
    fun getInstalledVersionCode(context: Context): Long {
        return try {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            PackageInfoCompat.getLongVersionCode(info)
        } catch (_: Exception) {
            1L
        }
    }

    @Suppress("DEPRECATION")
    fun getInstalledVersionName(context: Context): String {
        return try {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "1.5.0"
        } catch (_: Exception) {
            "1.5.0"
        }
    }

    suspend fun checkForUpdate(context: Context): UpdateCheckResult = withContext(Dispatchers.IO) {
        val currentCode = getInstalledVersionCode(context)
        val currentName = getInstalledVersionName(context)
        try {
            val conn = openFollowingRedirects(VERSION_JSON_URL, connectTimeoutMs = 7000, readTimeoutMs = 9000)
            try {
                val status = conn.responseCode
                if (status != HttpURLConnection.HTTP_OK) {
                    return@withContext UpdateCheckResult.Error(
                        if (status == HttpURLConnection.HTTP_NOT_FOUND) {
                            "Aún no hay una release publicada en GitHub."
                        } else {
                            "No se pudo comprobar actualizaciones (HTTP $status)."
                        }
                    )
                }
                val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                val json = JSONObject(body)
                val remoteCode = json.optLong("versionCode", -1L)
                val remoteName = json.optString("versionName", "").trim()
                val apkUrl = json.optString("apkUrl", "").trim()
                val notes = json.optString("notes", "").trim()

                if (remoteCode <= 0L || apkUrl.isBlank()) {
                    return@withContext UpdateCheckResult.Error("Información de actualización incompleta.")
                }

                if (remoteCode > currentCode) {
                    UpdateCheckResult.Available(
                        UpdateInfo(
                            versionCode = remoteCode,
                            versionName = remoteName.ifBlank { "build $remoteCode" },
                            apkUrl = apkUrl,
                            notes = notes
                        )
                    )
                } else {
                    UpdateCheckResult.UpToDate(currentName, currentCode)
                }
            } finally {
                conn.disconnect()
            }
        } catch (e: Exception) {
            UpdateCheckResult.Error("Sin conexión o error comprobando versión: ${e.localizedMessage ?: "desconocido"}")
        }
    }

    suspend fun downloadAndVerifyApk(
        context: Context,
        info: UpdateInfo,
        onProgress: (Int) -> Unit
    ): UpdateDownloadResult = withContext(Dispatchers.IO) {
        val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
        updatesDir.listFiles()?.forEach { old ->
            try {
                old.delete()
            } catch (_: Exception) {
            }
        }

        val partFile = File(updatesDir, "AutoCoche-update.apk.part")
        val finalFile = File(updatesDir, "AutoCoche-update.apk")

        try {
            val conn = openFollowingRedirects(info.apkUrl, connectTimeoutMs = 10000, readTimeoutMs = 25000)
            try {
                val status = conn.responseCode
                if (status != HttpURLConnection.HTTP_OK) {
                    return@withContext UpdateDownloadResult.Error("Error descargando el APK (HTTP $status).")
                }

                val totalBytes = conn.contentLengthLong
                var downloaded = 0L
                var lastPct = -1

                conn.inputStream.use { input ->
                    FileOutputStream(partFile).use { output ->
                        val buffer = ByteArray(16 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                            downloaded += read
                            if (totalBytes > 0L) {
                                val pct = ((downloaded * 100L) / totalBytes).toInt().coerceIn(0, 100)
                                if (pct != lastPct) {
                                    lastPct = pct
                                    onProgress(pct)
                                }
                            }
                        }
                        output.flush()
                    }
                }
            } finally {
                conn.disconnect()
            }

            if (!partFile.exists() || partFile.length() < MIN_VALID_APK_BYTES) {
                partFile.delete()
                return@withContext UpdateDownloadResult.Error("El archivo descargado está incompleto o dañado.")
            }

            // Verificar cabecera ZIP ('P', 'K')
            val header = ByteArray(2)
            partFile.inputStream().use { it.read(header) }
            if (header[0] != 'P'.code.toByte() || header[1] != 'K'.code.toByte()) {
                partFile.delete()
                return@withContext UpdateDownloadResult.Error("El archivo descargado no es un APK válido.")
            }

            if (!partFile.renameTo(finalFile)) {
                partFile.copyTo(finalFile, overwrite = true)
                partFile.delete()
            }

            val pm = context.packageManager
            val installedCode = getInstalledVersionCode(context)
            @Suppress("DEPRECATION")
            val archiveInfo = pm.getPackageArchiveInfo(finalFile.absolutePath, 0)
                ?: return@withContext UpdateDownloadResult.Error("Android no pudo leer el paquete APK descargado.")

            if (archiveInfo.packageName != context.packageName) {
                finalFile.delete()
                return@withContext UpdateDownloadResult.Error("El APK descargado pertenece a otra aplicación.")
            }

            val apkCode = PackageInfoCompat.getLongVersionCode(archiveInfo)
            if (apkCode < installedCode) {
                finalFile.delete()
                return@withContext UpdateDownloadResult.Error(
                    "El APK descargado (build $apkCode) es anterior al instalado (build $installedCode)."
                )
            }

            val installedSig = getInstalledSignatureSha256(pm, context.packageName)
            val apkSig = getApkSignatureSha256(pm, finalFile.absolutePath)
            val signatureMatches = if (installedSig == null) {
                true
            } else {
                apkSig != null && installedSig.equals(apkSig, ignoreCase = true)
            }

            UpdateDownloadResult.Ready(
                apkFile = finalFile,
                signatureMatches = signatureMatches,
                apkVersionCode = apkCode
            )
        } catch (e: Exception) {
            partFile.delete()
            UpdateDownloadResult.Error("Error al descargar actualización: ${e.localizedMessage ?: "desconocido"}")
        }
    }

    fun buildInstallIntent(context: Context, apkFile: File): Intent {
        val contentUri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(contentUri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    private fun openFollowingRedirects(
        startUrl: String,
        connectTimeoutMs: Int,
        readTimeoutMs: Int
    ): HttpURLConnection {
        var currentUrl = startUrl
        repeat(6) {
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = connectTimeoutMs
                readTimeout = readTimeoutMs
                setRequestProperty("User-Agent", "AutoCoche-Android")
                setRequestProperty("Cache-Control", "no-cache")
            }
            val code = conn.responseCode
            if (code == HttpURLConnection.HTTP_MOVED_PERM ||
                code == HttpURLConnection.HTTP_MOVED_TEMP ||
                code == HttpURLConnection.HTTP_SEE_OTHER ||
                code == 307 ||
                code == 308
            ) {
                val location = conn.getHeaderField("Location")
                conn.disconnect()
                if (location.isNullOrBlank()) {
                    throw IllegalStateException("Redirección HTTP sin destino")
                }
                currentUrl = URL(URL(currentUrl), location).toString()
            } else {
                return conn
            }
        }
        throw IllegalStateException("Demasiadas redirecciones descargando la actualización")
    }

    @Suppress("DEPRECATION")
    private fun getInstalledSignatureSha256(pm: PackageManager, pkgName: String): String? {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val info = pm.getPackageInfo(pkgName, PackageManager.GET_SIGNING_CERTIFICATES)
                val sig = info.signingInfo?.apkContentsSigners?.firstOrNull()
                    ?: info.signingInfo?.signingCertificateHistory?.firstOrNull()
                sig?.toByteArray()?.let { sha256Hex(it) }
            } else {
                val info = pm.getPackageInfo(pkgName, PackageManager.GET_SIGNATURES)
                info.signatures?.firstOrNull()?.toByteArray()?.let { sha256Hex(it) }
            }
        } catch (_: Exception) {
            null
        }
    }

    @Suppress("DEPRECATION")
    private fun getApkSignatureSha256(pm: PackageManager, apkPath: String): String? {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val info = pm.getPackageArchiveInfo(apkPath, PackageManager.GET_SIGNING_CERTIFICATES)
                val sig = info?.signingInfo?.apkContentsSigners?.firstOrNull()
                    ?: info?.signingInfo?.signingCertificateHistory?.firstOrNull()
                sig?.toByteArray()?.let { sha256Hex(it) }
            } else {
                val info = pm.getPackageArchiveInfo(apkPath, PackageManager.GET_SIGNATURES)
                info?.signatures?.firstOrNull()?.toByteArray()?.let { sha256Hex(it) }
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString(":") { "%02X".format(it) }
    }
}
