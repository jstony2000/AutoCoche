package com.jstony.autocoche

import android.content.Context
import android.view.View
import android.widget.TextView
import androidx.core.content.ContextCompat

class VehicleButtonController(
    private val context: Context,
    private val btnDs4: View,
    private val tvDs4State: TextView,
    private val btn3008: View,
    private val tv3008State: TextView
) {

    fun render(
        activeVehicle: VehicleId,
        connectedVehicle: VehicleId?,
        connectingVehicle: VehicleId? = null,
        connectingLabel: String? = null
    ) {
        renderSingle(
            vehicle = VehicleId.DS4,
            button = btnDs4,
            label = tvDs4State,
            isActive = activeVehicle == VehicleId.DS4,
            isConnected = connectedVehicle == VehicleId.DS4,
            isConnecting = connectingVehicle == VehicleId.DS4,
            connectingLabel = connectingLabel
        )
        renderSingle(
            vehicle = VehicleId.PEUGEOT_3008,
            button = btn3008,
            label = tv3008State,
            isActive = activeVehicle == VehicleId.PEUGEOT_3008,
            isConnected = connectedVehicle == VehicleId.PEUGEOT_3008,
            isConnecting = connectingVehicle == VehicleId.PEUGEOT_3008,
            connectingLabel = connectingLabel
        )
    }

    private fun renderSingle(
        vehicle: VehicleId,
        button: View,
        label: TextView,
        isActive: Boolean,
        isConnected: Boolean,
        isConnecting: Boolean,
        connectingLabel: String?
    ) {
        val density = context.resources.displayMetrics.density
        when {
            isConnected -> {
                // Aro perimetral verde (#22C55E, 4dp) exclusivamente en el vehículo conectado
                button.setBackgroundResource(R.drawable.bg_vehicle_ring_connected)
                button.alpha = 1.0f
                button.elevation = 14f * density
                label.text = if (isConnecting && !connectingLabel.isNullOrBlank()) {
                    connectingLabel
                } else {
                    "Conectado"
                }
                label.setTextColor(ContextCompat.getColor(context, R.color.accent_green))
            }
            isConnecting -> {
                button.setBackgroundResource(R.drawable.bg_vehicle_ring_idle)
                button.alpha = 1.0f
                button.elevation = 12f * density
                label.text = connectingLabel?.takeIf { it.isNotBlank() } ?: "${vehicle.shortLabel} · ..."
                label.setTextColor(ContextCompat.getColor(context, R.color.accent_cyan))
            }
            else -> {
                // Desconectado: aro slate (#64748B, 2dp) y rótulo identificador del modelo
                button.setBackgroundResource(R.drawable.bg_vehicle_ring_idle)
                button.alpha = if (isActive) 1.0f else 0.72f
                button.elevation = if (isActive) 10f * density else 4f * density
                label.text = if (isActive) "${vehicle.shortLabel} · Activo" else vehicle.shortLabel
                label.setTextColor(
                    if (isActive) {
                        android.graphics.Color.parseColor("#93C5FD")
                    } else {
                        ContextCompat.getColor(context, R.color.text_muted)
                    }
                )
            }
        }
    }
}
