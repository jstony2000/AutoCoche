package com.jstony.autocoche

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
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
    private val pulseAnimators = mutableMapOf<View, ObjectAnimator>()

    fun render(
        activeVehicle: VehicleId,
        connectedVehicle: VehicleId?,
        connectingVehicle: VehicleId? = null,
        connectingLabel: String? = null,
        detectedNearbyVehicle: VehicleId? = null
    ) {
        renderSingle(
            vehicle = VehicleId.DS4,
            button = btnDs4,
            label = tvDs4State,
            isActive = activeVehicle == VehicleId.DS4,
            isConnected = connectedVehicle == VehicleId.DS4,
            isConnecting = connectingVehicle == VehicleId.DS4,
            connectingLabel = connectingLabel,
            isDetectedNearby = detectedNearbyVehicle == VehicleId.DS4
        )
        renderSingle(
            vehicle = VehicleId.PEUGEOT_3008,
            button = btn3008,
            label = tv3008State,
            isActive = activeVehicle == VehicleId.PEUGEOT_3008,
            isConnected = connectedVehicle == VehicleId.PEUGEOT_3008,
            isConnecting = connectingVehicle == VehicleId.PEUGEOT_3008,
            connectingLabel = connectingLabel,
            isDetectedNearby = detectedNearbyVehicle == VehicleId.PEUGEOT_3008
        )
    }

    private fun renderSingle(
        vehicle: VehicleId,
        button: View,
        label: TextView,
        isActive: Boolean,
        isConnected: Boolean,
        isConnecting: Boolean,
        connectingLabel: String?,
        isDetectedNearby: Boolean
    ) {
        val density = context.resources.displayMetrics.density
        when {
            isConnected -> {
                stopPulse(button)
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
                button.setBackgroundResource(R.drawable.bg_vehicle_ring_connecting)
                button.elevation = 12f * density
                startPulse(button)
                label.text = connectingLabel?.takeIf { it.isNotBlank() } ?: "${vehicle.shortLabel} · ..."
                label.setTextColor(ContextCompat.getColor(context, R.color.accent_cyan))
            }
            isDetectedNearby && isActive -> {
                stopPulse(button)
                button.setBackgroundResource(R.drawable.bg_vehicle_ring_active)
                button.alpha = 1.0f
                button.elevation = 12f * density
                label.text = "${vehicle.shortLabel} · Detectado"
                label.setTextColor(ContextCompat.getColor(context, R.color.accent_cyan))
            }
            isActive -> {
                stopPulse(button)
                button.setBackgroundResource(R.drawable.bg_vehicle_ring_active)
                button.alpha = 1.0f
                button.elevation = 10f * density
                label.text = "${vehicle.shortLabel} · Activo"
                label.setTextColor(android.graphics.Color.parseColor("#93C5FD"))
            }
            else -> {
                stopPulse(button)
                button.setBackgroundResource(R.drawable.bg_vehicle_ring_idle)
                button.alpha = 0.72f
                button.elevation = 4f * density
                label.text = vehicle.shortLabel
                label.setTextColor(ContextCompat.getColor(context, R.color.text_muted))
            }
        }
    }

    private fun startPulse(button: View) {
        if (pulseAnimators[button]?.isRunning == true) return
        val anim = ObjectAnimator.ofFloat(button, View.ALPHA, 1.0f, 0.72f).apply {
            duration = 750L
            repeatMode = ValueAnimator.REVERSE
            repeatCount = ValueAnimator.INFINITE
            start()
        }
        pulseAnimators[button] = anim
    }

    private fun stopPulse(button: View) {
        pulseAnimators.remove(button)?.cancel()
    }
}
