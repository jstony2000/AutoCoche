package com.jstony.autocoche

import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VehicleProfileManagerTest {

    private class InMemorySharedPreferences : SharedPreferences {
        private val data = mutableMapOf<String, Any?>()

        override fun getAll(): MutableMap<String, *> = data.toMutableMap()
        override fun getString(key: String?, defValue: String?): String? =
            (data[key] as? String) ?: defValue
        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
            (data[key] as? MutableSet<String>) ?: defValues
        override fun getInt(key: String?, defValue: Int): Int = (data[key] as? Int) ?: defValue
        override fun getLong(key: String?, defValue: Long): Long = (data[key] as? Long) ?: defValue
        override fun getFloat(key: String?, defValue: Float): Float = (data[key] as? Float) ?: defValue
        override fun getBoolean(key: String?, defValue: Boolean): Boolean = (data[key] as? Boolean) ?: defValue
        override fun contains(key: String?): Boolean = data.containsKey(key)
        override fun edit(): SharedPreferences.Editor = EditorImpl(data)
        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}

        private class EditorImpl(private val target: MutableMap<String, Any?>) : SharedPreferences.Editor {
            private val pending = mutableMapOf<String, Any?>()
            private var clearAll = false

            override fun putString(key: String?, value: String?) = apply { if (key != null) pending[key] = value }
            override fun putStringSet(key: String?, values: MutableSet<String>?) = apply { if (key != null) pending[key] = values }
            override fun putInt(key: String?, value: Int) = apply { if (key != null) pending[key] = value }
            override fun putLong(key: String?, value: Long) = apply { if (key != null) pending[key] = value }
            override fun putFloat(key: String?, value: Float) = apply { if (key != null) pending[key] = value }
            override fun putBoolean(key: String?, value: Boolean) = apply { if (key != null) pending[key] = value }
            override fun remove(key: String?) = apply { if (key != null) pending[key] = null }
            override fun clear() = apply { clearAll = true }
            override fun commit(): Boolean {
                if (clearAll) target.clear()
                pending.forEach { (k, v) -> if (v == null) target.remove(k) else target[k] = v }
                return true
            }
            override fun apply() {
                commit()
            }
        }
    }

    @Test
    fun `matchByBluetooth prioritizes MAC and falls back to name`() {
        val prefs = InMemorySharedPreferences()
        val manager = VehicleProfileManager(prefs)
        manager.saveBluetooth(VehicleId.DS4, "AA:BB:CC:DD:EE:01", "CarLink-DS4")
        manager.saveBluetooth(VehicleId.PEUGEOT_3008, "AA:BB:CC:DD:EE:02", "CarLink-3008")

        assertEquals(VehicleId.PEUGEOT_3008, manager.matchByBluetooth("aa:bb:cc:dd:ee:02", "Otro"))
        assertEquals(VehicleId.DS4, manager.matchByBluetooth("00:00:00:00:00:00", "carlink-ds4"))
        assertNull(manager.matchByBluetooth("11:22:33:44:55:66", "Desconocido"))
    }

    @Test
    fun `matchByWifi and saved system status work per vehicle`() {
        val prefs = InMemorySharedPreferences()
        val manager = VehicleProfileManager(prefs)

        manager.saveBluetooth(VehicleId.DS4, "AA:BB:CC:DD:EE:01", "DS4-BT")
        manager.saveWifi(VehicleId.DS4, "car-WiFi-DS4", "12345678", sync = true)
        manager.markWifiSavedInSystem(VehicleId.DS4, "car-WiFi-DS4", "12345678")

        val ds4 = manager.getProfile(VehicleId.DS4)
        assertTrue(ds4.isConfigured)
        assertEquals(VehicleId.DS4, manager.matchByWifi("CAR-WIFI-DS4"))
        assertTrue(manager.isWifiSavedInSystem(VehicleId.DS4, "car-WiFi-DS4", "12345678"))
        assertFalse(manager.isWifiSavedInSystem(VehicleId.DS4, "car-WiFi-DS4", "otra"))
        assertNull(manager.matchByWifi("OtraRed"))
    }

    @Test
    fun `matchBestNearbyWifi selects matching vehicle and prefers strongest signal`() {
        val prefs = InMemorySharedPreferences()
        val manager = VehicleProfileManager(prefs)
        manager.saveWifi(VehicleId.DS4, "CAR-5e52", "66668888", sync = true)
        manager.saveWifi(VehicleId.PEUGEOT_3008, "CAR-3008", "66668888", sync = true)

        val only3008 = manager.matchBestNearbyWifi(
            listOf("MiFibra-1234" to -40, "car-3008" to -62)
        )
        assertEquals(VehicleId.PEUGEOT_3008, only3008?.first)
        assertEquals("car-3008", only3008?.second)

        val bothStrongerDs4 = manager.matchBestNearbyWifi(
            listOf("CAR-3008" to -78, "CAR-5e52" to -49, "Casa" to -35)
        )
        assertEquals(VehicleId.DS4, bothStrongerDs4?.first)
        assertEquals("CAR-5e52", bothStrongerDs4?.second)

        val none = manager.matchBestNearbyWifi(
            listOf("Casa" to -35, "Vecino" to -70)
        )
        assertNull(none)
        assertTrue(manager.hasAnyConfiguredIdentifier())
    }

    @Test
    fun `DS4 defaults to WIFI_ADAPTER while Peugeot 3008 without Wi-Fi defaults to BT_OR_USB and isConfigured with Bluetooth alone`() {
        val prefs = InMemorySharedPreferences()
        val manager = VehicleProfileManager(prefs)

        assertEquals(VehicleConnectionMode.WIFI_ADAPTER, manager.getConnectionMode(VehicleId.DS4))
        assertEquals(VehicleConnectionMode.BT_OR_USB, manager.getConnectionMode(VehicleId.PEUGEOT_3008))

        manager.saveBluetooth(VehicleId.DS4, "AA:BB:CC:DD:EE:01", "CarLink-DS4")
        val ds4OnlyBt = manager.getProfile(VehicleId.DS4)
        assertTrue(ds4OnlyBt.requiresWifi)
        assertFalse(ds4OnlyBt.isConfigured)

        manager.saveBluetooth(VehicleId.PEUGEOT_3008, "AA:BB:CC:DD:EE:02", "Peugeot-BT")
        val p3008OnlyBt = manager.getProfile(VehicleId.PEUGEOT_3008)
        assertFalse(p3008OnlyBt.requiresWifi)
        assertTrue(p3008OnlyBt.isConfigured)
    }

    @Test
    fun `Switching Peugeot 3008 to WIFI_ADAPTER requires Wi-Fi again and switching to BT_OR_USB excludes vehicle from Wi-Fi matching`() {
        val prefs = InMemorySharedPreferences()
        val manager = VehicleProfileManager(prefs)

        manager.saveBluetooth(VehicleId.PEUGEOT_3008, "AA:BB:CC:DD:EE:02", "Peugeot-BT")
        assertTrue(manager.getProfile(VehicleId.PEUGEOT_3008).isConfigured)

        manager.saveConnectionMode(VehicleId.PEUGEOT_3008, VehicleConnectionMode.WIFI_ADAPTER)
        val pWifiMode = manager.getProfile(VehicleId.PEUGEOT_3008)
        assertTrue(pWifiMode.requiresWifi)
        assertFalse(pWifiMode.isConfigured)

        manager.saveWifi(VehicleId.PEUGEOT_3008, "CAR-3008", "66668888", sync = true)
        assertTrue(manager.getProfile(VehicleId.PEUGEOT_3008).isConfigured)
        assertEquals(VehicleId.PEUGEOT_3008, manager.matchByWifi("CAR-3008"))
        assertEquals(VehicleId.PEUGEOT_3008, manager.matchBestNearbyWifi(listOf("CAR-3008" to -55))?.first)

        manager.saveConnectionMode(VehicleId.PEUGEOT_3008, VehicleConnectionMode.BT_OR_USB)
        val backToBtUsb = manager.getProfile(VehicleId.PEUGEOT_3008)
        assertFalse(backToBtUsb.requiresWifi)
        assertTrue(backToBtUsb.isConfigured)
        assertNull(manager.matchByWifi("CAR-3008"))
        assertNull(manager.matchBestNearbyWifi(listOf("CAR-3008" to -55)))
    }

    @Test
    fun `Legacy Peugeot 3008 with saved Wi-Fi SSID defaults to WIFI_ADAPTER unless explicitly set to BT_OR_USB`() {
        val prefs = InMemorySharedPreferences()
        val manager = VehicleProfileManager(prefs)

        manager.saveWifi(VehicleId.PEUGEOT_3008, "CAR-3008", "66668888", sync = true)
        assertEquals(VehicleConnectionMode.WIFI_ADAPTER, manager.getConnectionMode(VehicleId.PEUGEOT_3008))

        manager.saveConnectionMode(VehicleId.PEUGEOT_3008, VehicleConnectionMode.BT_OR_USB)
        assertEquals(VehicleConnectionMode.BT_OR_USB, manager.getConnectionMode(VehicleId.PEUGEOT_3008))
    }

    @Test
    fun `matchByBluetooth ignores null blank and unrelated Bluetooth devices`() {
        val prefs = InMemorySharedPreferences()
        val manager = VehicleProfileManager(prefs)

        assertNull(manager.matchByBluetooth(null, null))
        assertNull(manager.matchByBluetooth("", ""))
        assertNull(manager.matchByBluetooth("AA:BB:CC:DD:EE:02", "Peugeot-BT"))

        manager.saveBluetooth(VehicleId.DS4, "AA:BB:CC:DD:EE:01", "CAR-1efd")
        manager.saveBluetooth(VehicleId.PEUGEOT_3008, "AA:BB:CC:DD:EE:02", "Peugeot-3008")

        assertNull(manager.matchByBluetooth(null, null))
        assertNull(manager.matchByBluetooth("   ", "   "))
        assertNull(manager.matchByBluetooth("11:22:33:44:55:66", "Auriculares"))
        assertEquals(VehicleId.PEUGEOT_3008, manager.matchByBluetooth("AA:BB:CC:DD:EE:02", null))
    }
}
