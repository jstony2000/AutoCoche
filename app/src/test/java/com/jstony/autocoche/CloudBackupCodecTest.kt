package com.jstony.autocoche

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.Locale

class CloudBackupCodecTest {

    private val validExecUrl = "https://script.google.com/macros/s/AKfycbxTestScript123456789/exec"
    private val validEditUrl = "https://script.google.com/macros/s/AKfycbxTestScript123456789/edit"

    @Test
    fun `sanitizeProfileId normalizes accents spaces emojis uppercase and blank input`() {
        assertEquals("tony", CloudBackupCodec.sanitizeProfileId("  Tony  "))
        assertEquals("vane", CloudBackupCodec.sanitizeProfileId("Vane"))
        assertEquals("jose-angel", CloudBackupCodec.sanitizeProfileId("José Ángel 🚗"))
        assertEquals("mi_coche-2", CloudBackupCodec.sanitizeProfileId("Mi_Coche 2"))
        assertEquals("principal", CloudBackupCodec.sanitizeProfileId("   !!!   "))
        assertEquals("principal", CloudBackupCodec.sanitizeProfileId(""))

        val longName = "NombreMuyLargoParaUnPerfilDeGoogleDrive"
        val sanitized = CloudBackupCodec.sanitizeProfileId(longName)
        assertTrue(sanitized.length <= 24)
        assertFalse(sanitized.endsWith("-"))
    }

    @Test
    fun `validateScriptUrl accepts exec url and rejects edit non-https and blank`() {
        assertNull(CloudBackupCodec.validateScriptUrl(validExecUrl))
        assertNull(CloudBackupCodec.validateScriptUrl("  $validExecUrl  "))

        val blankErr = CloudBackupCodec.validateScriptUrl("   ")
        assertNotNull(blankErr)

        val httpErr = CloudBackupCodec.validateScriptUrl("http://script.google.com/macros/s/abc/exec")
        assertNotNull(httpErr)
        assertTrue(httpErr!!.contains("https://"))

        val editErr = CloudBackupCodec.validateScriptUrl(validEditUrl)
        assertNotNull(editErr)
        assertTrue(editErr!!.contains("/edit"))
        assertTrue(editErr.contains("/exec"))

        val spaceErr = CloudBackupCodec.validateScriptUrl("https://script.google.com/macros/s/a b/exec")
        assertNotNull(spaceErr)
    }

    @Test
    fun `validateSecret checks empty short newline and placeholder`() {
        assertNull(CloudBackupCodec.validateSecret("MiClave2026"))
        assertNull(CloudBackupCodec.validateSecret("  abcd  "))

        assertNotNull(CloudBackupCodec.validateSecret(""))
        assertNotNull(CloudBackupCodec.validateSecret("   "))
        assertNotNull(CloudBackupCodec.validateSecret("123"))
        assertNotNull(CloudBackupCodec.validateSecret("clave\nmal"))
        assertNotNull(CloudBackupCodec.validateSecret("CAMBIA_ESTA_CLAVE_POR_UNA_TUYA"))
    }

    @Test
    fun `encodeInviteLink and decodeInviteLink round trip and extract from WhatsApp share message`() {
        val token = CloudBackupCodec.encodeInviteLink(
            scriptUrl = validExecUrl,
            secret = "Secreta2026!",
            suggestedProfile = "Vane"
        )
        assertTrue(token.startsWith(CloudBackupCodec.INVITE_PREFIX))

        val directDecoded = CloudBackupCodec.decodeInviteLink(token)
        assertNotNull(directDecoded)
        assertEquals(validExecUrl, directDecoded!!.scriptUrl)
        assertEquals("Secreta2026!", directDecoded.secret)
        assertEquals("Vane", directDecoded.suggestedProfile)

        val whatsappMsg = CloudBackupCodec.buildInviteShareMessage(
            scriptUrl = validExecUrl,
            secret = "Secreta2026!",
            suggestedProfile = "Vane"
        )
        val extracted = CloudBackupCodec.decodeInviteLink("Reenviado:\n$whatsappMsg\n¡Un abrazo!")
        assertNotNull(extracted)
        assertEquals(validExecUrl, extracted!!.scriptUrl)
        assertEquals("Secreta2026!", extracted.secret)
        assertEquals("Vane", extracted.suggestedProfile)
    }

    @Test
    fun `decodeInviteLink rejects null malformed or invalid payload tokens`() {
        assertNull(CloudBackupCodec.decodeInviteLink(null))
        assertNull(CloudBackupCodec.decodeInviteLink("Hola, sin enlace"))
        assertNull(CloudBackupCodec.decodeInviteLink("autocoche-cloud://v1/!!!invalidbase64!!!"))

        val tampered = CloudBackupCodec.encodeInviteLink(
            scriptUrl = "http://insecure.example.com/exec",
            secret = "Secreta2026",
            suggestedProfile = "Vane"
        )
        assertNull(CloudBackupCodec.decodeInviteLink(tampered))

        val tooShortSecret = CloudBackupCodec.encodeInviteLink(
            scriptUrl = validExecUrl,
            secret = "12",
            suggestedProfile = "Vane"
        )
        assertNull(CloudBackupCodec.decodeInviteLink(tooShortSecret))
    }

    @Test
    fun `isCloudSyncablePreferenceKey skips cloud internal and transient keys`() {
        assertFalse(CloudBackupCodec.isCloudSyncablePreferenceKey(null))
        assertFalse(CloudBackupCodec.isCloudSyncablePreferenceKey(""))
        assertFalse(CloudBackupCodec.isCloudSyncablePreferenceKey("cloud_script_url"))
        assertFalse(CloudBackupCodec.isCloudSyncablePreferenceKey("cloud_dirty"))
        assertFalse(CloudBackupCodec.isCloudSyncablePreferenceKey("cloud_last_sync_at"))
        assertFalse(CloudBackupCodec.isCloudSyncablePreferenceKey("last_bg_bt_trigger_at"))
        assertFalse(CloudBackupCodec.isCloudSyncablePreferenceKey("vehicle_profiles_migrated_v1"))
        assertFalse(CloudBackupCodec.isCloudSyncablePreferenceKey("wifi_saved_ssid"))
        assertFalse(CloudBackupCodec.isCloudSyncablePreferenceKey("vehicle_ds4_wifi_saved_ssid"))

        assertTrue(CloudBackupCodec.isCloudSyncablePreferenceKey("saved_playlists_json"))
        assertTrue(CloudBackupCodec.isCloudSyncablePreferenceKey("active_playlists_by_app_json"))
        assertTrue(CloudBackupCodec.isCloudSyncablePreferenceKey("saved_music_apps_json"))
        assertTrue(CloudBackupCodec.isCloudSyncablePreferenceKey("vehicle_ds4_wifi_ssid"))
        assertTrue(CloudBackupCodec.isCloudSyncablePreferenceKey("auto_connect_detected"))
        assertTrue(CloudBackupCodec.isCloudSyncablePreferenceKey("auto_connect_on_open"))
    }

    @Test
    fun `formatSyncTimestamp formats recent minutes today yesterday and older dates`() {
        assertEquals("Sin copias aún", CloudBackupCodec.formatSyncTimestamp(0L, 1_000_000L))

        val nowCal = Calendar.getInstance(Locale("es", "ES")).apply {
            set(2026, Calendar.DECEMBER, 17, 15, 30, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val nowMs = nowCal.timeInMillis

        assertEquals("Hace un momento", CloudBackupCodec.formatSyncTimestamp(nowMs - 20_000L, nowMs))
        assertEquals("Hace 12 min", CloudBackupCodec.formatSyncTimestamp(nowMs - 12 * 60_000L, nowMs))

        val todayEarlierMs = nowMs - 3 * 3_600_000L
        assertTrue(CloudBackupCodec.formatSyncTimestamp(todayEarlierMs, nowMs).startsWith("Hoy "))

        val yesterdayMs = nowMs - 24 * 3_600_000L
        assertTrue(CloudBackupCodec.formatSyncTimestamp(yesterdayMs, nowMs).startsWith("Ayer "))

        val olderMs = nowMs - 5L * 24 * 3_600_000L
        val olderFormatted = CloudBackupCodec.formatSyncTimestamp(olderMs, nowMs)
        assertTrue(olderFormatted.contains("/"))
        assertFalse(olderFormatted.startsWith("Hoy"))
        assertFalse(olderFormatted.startsWith("Ayer"))
    }
}
