package com.jstony.autocoche

import android.content.res.Configuration
import android.os.BatteryManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UsbCableDetectorTest {

    @Test
    fun unpluggedReturnsDisconnected() {
        val state = UsbCableDetector.evaluate(
            batteryPlugged = 0,
            usbStateConnected = false,
            usbStateConfigured = false,
            usbStateAccessory = false,
            uiModeType = Configuration.UI_MODE_TYPE_NORMAL
        )
        assertFalse(state.isCableConnected)
        assertFalse(state.isAndroidAutoCable)
        assertEquals("BT / USB", state.shortPillLabel)
    }

    @Test
    fun wallAcChargerWithoutUsbDataReturnsDisconnected() {
        val state = UsbCableDetector.evaluate(
            batteryPlugged = BatteryManager.BATTERY_PLUGGED_AC,
            usbStateConnected = false,
            usbStateConfigured = false,
            usbStateAccessory = false,
            uiModeType = Configuration.UI_MODE_TYPE_NORMAL
        )
        assertFalse(state.isCableConnected)
        assertFalse(state.isAndroidAutoCable)
        assertEquals("BT / USB", state.shortPillLabel)
    }

    @Test
    fun basicUsbChargingShowsUsbConnectedWithoutFalseAndroidAuto() {
        val state = UsbCableDetector.evaluate(
            batteryPlugged = BatteryManager.BATTERY_PLUGGED_USB,
            usbStateConnected = false,
            usbStateConfigured = false,
            usbStateAccessory = false,
            uiModeType = Configuration.UI_MODE_TYPE_NORMAL
        )
        assertTrue(state.isCableConnected)
        assertFalse(state.isUsbDataActive)
        assertFalse(state.isAndroidAutoCable)
        assertEquals("🔌 USB conectado", state.shortPillLabel)
    }

    @Test
    fun usbDataConnectionShowsUsbDataLabel() {
        val state = UsbCableDetector.evaluate(
            batteryPlugged = BatteryManager.BATTERY_PLUGGED_USB,
            usbStateConnected = true,
            usbStateConfigured = true,
            usbStateAccessory = false,
            uiModeType = Configuration.UI_MODE_TYPE_NORMAL
        )
        assertTrue(state.isCableConnected)
        assertTrue(state.isUsbDataActive)
        assertFalse(state.isAndroidAutoCable)
        assertEquals("🔌 USB datos ✓", state.shortPillLabel)
    }

    @Test
    fun androidOpenAccessoryDetectsAndroidAutoCableEvenOnFastChargePort() {
        val state = UsbCableDetector.evaluate(
            batteryPlugged = BatteryManager.BATTERY_PLUGGED_AC,
            usbStateConnected = true,
            usbStateConfigured = true,
            usbStateAccessory = true,
            uiModeType = Configuration.UI_MODE_TYPE_NORMAL
        )
        assertTrue(state.isCableConnected)
        assertTrue(state.isUsbDataActive)
        assertTrue(state.isAndroidAutoCable)
        assertEquals("🔌 Android Auto ✓", state.shortPillLabel)
    }

    @Test
    fun usbPluggedPlusCarUiModeDetectsAndroidAutoCable() {
        val state = UsbCableDetector.evaluate(
            batteryPlugged = BatteryManager.BATTERY_PLUGGED_USB,
            usbStateConnected = true,
            usbStateConfigured = false,
            usbStateAccessory = false,
            uiModeType = Configuration.UI_MODE_TYPE_CAR
        )
        assertTrue(state.isCableConnected)
        assertTrue(state.isAndroidAutoCable)
        assertEquals("🔌 Android Auto ✓", state.shortPillLabel)
    }
}
