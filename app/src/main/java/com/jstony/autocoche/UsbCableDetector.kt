package com.jstony.autocoche

import android.content.res.Configuration
import android.os.BatteryManager

/**
 * Estado actual de la conexión por cable USB del teléfono.
 *
 * Distingue entre:
 * - Cargador de pared (AC) sin datos USB -> desconectado de cable de coche.
 * - Cable USB conectado (`BATTERY_PLUGGED_USB` o `USB_STATE connected=true`).
 * - Cable USB con transferencia/enlace de datos activo (`configured=true`).
 * - Android Auto por cable (AOA `accessory=true`, o cable USB + modo coche del sistema).
 */
data class UsbConnectionState(
    val isUsbPlugged: Boolean = false,
    val isUsbDataActive: Boolean = false,
    val isUsbAccessoryActive: Boolean = false,
    val isCarUiModeActive: Boolean = false
) {
    val isCableConnected: Boolean
        get() = isUsbPlugged || isUsbDataActive || isUsbAccessoryActive

    val isAndroidAutoCable: Boolean
        get() = isUsbAccessoryActive || (isCableConnected && isCarUiModeActive)

    val shortPillLabel: String
        get() = when {
            isAndroidAutoCable -> "🔌 Android Auto ✓"
            isUsbDataActive -> "🔌 USB datos ✓"
            isUsbPlugged -> "🔌 USB conectado"
            else -> "BT / USB"
        }

    val statusDescription: String
        get() = when {
            isAndroidAutoCable -> "Android Auto por cable USB"
            isUsbDataActive -> "Cable USB (datos)"
            isUsbPlugged -> "Cable USB"
            else -> "Sin cable USB"
        }
}

object UsbCableDetector {
    const val ACTION_USB_STATE = "android.hardware.usb.action.USB_STATE"
    const val EXTRA_USB_CONNECTED = "connected"
    const val EXTRA_USB_CONFIGURED = "configured"
    const val EXTRA_USB_ACCESSORY = "accessory"

    /**
     * Evalúa el estado de conexión por cable USB a partir de señales del sistema.
     *
     * Función pura (sin dependencias de Context) para facilitar pruebas unitarias.
     */
    fun evaluate(
        batteryPlugged: Int,
        usbStateConnected: Boolean,
        usbStateConfigured: Boolean,
        usbStateAccessory: Boolean,
        uiModeType: Int
    ): UsbConnectionState {
        val pluggedUsb = batteryPlugged == BatteryManager.BATTERY_PLUGGED_USB
        val isCarMode = uiModeType == Configuration.UI_MODE_TYPE_CAR
        val isUsbPlugged = pluggedUsb || usbStateConnected
        val isUsbData = usbStateConnected && usbStateConfigured
        val isAccessory = usbStateAccessory && (usbStateConnected || pluggedUsb || isCarMode)
        return UsbConnectionState(
            isUsbPlugged = isUsbPlugged,
            isUsbDataActive = isUsbData || isAccessory,
            isUsbAccessoryActive = isAccessory,
            isCarUiModeActive = isCarMode
        )
    }
}
