package com.jstony.autocoche

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class FormValidatorTest {

    @Test
    fun `validateWifiSsid rejects blank and quotes and over 32 bytes`() {
        assertNotNull(FormValidator.validateWifiSsid(""))
        assertNotNull(FormValidator.validateWifiSsid("   "))
        assertNotNull(FormValidator.validateWifiSsid("car\"wifi"))
        assertNotNull(FormValidator.validateWifiSsid("a".repeat(33)))
        assertNull(FormValidator.validateWifiSsid("car-WiFi-123"))
        assertNull(FormValidator.validateWifiSsid("a".repeat(32)))
    }

    @Test
    fun `validateWifiPassword allows empty for open network and enforces 8 to 63 chars`() {
        assertNull(FormValidator.validateWifiPassword(""))
        assertNotNull(FormValidator.validateWifiPassword("1234567"))
        assertNull(FormValidator.validateWifiPassword("66668888"))
        assertNull(FormValidator.validateWifiPassword("a".repeat(63)))
        assertNotNull(FormValidator.validateWifiPassword("a".repeat(64)))
        assertNotNull(FormValidator.validateWifiPassword("pass\nword"))
    }

    @Test
    fun `validatePlaylistUrl allows empty and valid urls and deep links and search targets`() {
        assertNull(FormValidator.validatePlaylistUrl(""))
        assertNull(FormValidator.validatePlaylistUrl("https://open.spotify.com/playlist/123"))
        assertNull(FormValidator.validatePlaylistUrl("spotify:playlist:37i9dQZF1DXcBWIGoYBM5M"))
        assertNull(FormValidator.validatePlaylistUrl("search:Descargado"))
        assertNull(FormValidator.validatePlaylistUrl("search:Canciones que me gustan"))
        assertNotNull(FormValidator.validatePlaylistUrl("search:"))
        assertNotNull(FormValidator.validatePlaylistUrl("search:   "))
        assertNotNull(FormValidator.validatePlaylistUrl("not a url"))
        assertNotNull(FormValidator.validatePlaylistUrl("https://example.com/with space"))
    }
}
