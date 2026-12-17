package com.jstony.autocoche

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat

class CarBluetoothReceiver : BroadcastReceiver() {

    companion object {
        const val EXTRA_AUTO_VEHICLE = "extra_auto_vehicle"
        private const val PREFS_NAME = "autocoche_prefs"
        private const val KEY_LAST_BG_TRIGGER_AT = "last_bg_bt_trigger_at"
        private const val CHANNEL_ID = "autocoche_auto_connect"
        private const val NOTIF_ID = 4301
    }

    @SuppressLint("MissingPermission")
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != BluetoothDevice.ACTION_ACL_CONNECTED) return

        val hasBtPerm = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) ==
            PackageManager.PERMISSION_GRANTED
        if (!hasBtPerm) return

        val device: BluetoothDevice = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
            }
        } catch (_: Exception) {
            null
        } ?: return

        val mac = try { device.address } catch (_: SecurityException) { null }
        val name = try { device.name } catch (_: SecurityException) { null }

        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val profileManager = VehicleProfileManager(prefs)
        profileManager.migrateLegacyIfNeeded()

        val matched = profileManager.matchByBluetooth(mac, name) ?: return
        val profile = profileManager.getProfile(matched)
        if (!profile.isConfigured) return

        val now = SystemClock.elapsedRealtime()
        val lastAt = prefs.getLong(KEY_LAST_BG_TRIGGER_AT, 0L)
        if (lastAt > 0L && (now - lastAt) in 0L..20_000L) return
        prefs.edit().putLong(KEY_LAST_BG_TRIGGER_AT, now).apply()

        val launchIntent = Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            putExtra(EXTRA_AUTO_VEHICLE, matched.key)
        }

        // En Android 9 o inferiores (o con permiso de ventana) abrirá directamente;
        // en Android 10+ mostramos además una notificación de acceso directo.
        try {
            context.startActivity(launchIntent)
        } catch (_: Exception) {
        }

        showAutoConnectNotification(context, matched, profile.requiresWifi, launchIntent)
    }

    private fun showAutoConnectNotification(
        context: Context,
        vehicle: VehicleId,
        requiresWifi: Boolean,
        launchIntent: Intent
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Detección automática de coche",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Aviso rápido al detectar el Bluetooth de tu coche"
        }
        nm.createNotificationChannel(channel)

        val pendingIntent = PendingIntent.getActivity(
            context,
            vehicle.ordinal + 100,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val contentText = if (requiresWifi) {
            "Toca para conectar Wi-Fi y lanzar tu música"
        } else {
            "BT conectado · Toca para lanzar tu música"
        }

        val notif = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("${vehicle.displayName} detectado")
            .setContentText(contentText)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        nm.notify(NOTIF_ID, notif)
    }
}
