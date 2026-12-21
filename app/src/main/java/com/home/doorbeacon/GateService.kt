package com.home.doorbeacon

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.bluetooth.BluetoothManager
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.bluetooth.le.BluetoothLeAdvertiser
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper

/**
 * 공동현관 원클릭: 1층·지하 비콘을 동시에 60초 동안 보내고 스스로 꺼집니다.
 * 다시 누르면 60초가 새로 시작됩니다. 실패해도 알림을 따로 띄우지 않습니다.
 */
class GateService : Service() {

    companion object {
        private const val CHANNEL_ID = "gate"
        private const val NOTIF_ID = 2
        private const val ACTION_STOP = "com.home.doorbeacon.GATE_STOP"

        fun start(ctx: Context) {
            ctx.startForegroundService(Intent(ctx, GateService::class.java))
        }
    }

    private val handler = Handler(Looper.getMainLooper())
    private val stopRunnable = Runnable { stopSelf() }
    private var advertiser: BluetoothLeAdvertiser? = null
    private val callbacks = GateConfig.GATES.map { object : AdvertiseCallback() {} }
    private var advertising = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val ch = NotificationChannel(CHANNEL_ID, "공동현관", NotificationManager.IMPORTANCE_LOW).apply {
            description = "공동현관 신호를 보내는 동안만 잠깐 표시됩니다"
            setShowBadge(false)
        }
        getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // startForegroundService로 불릴 때마다 포그라운드 전환을 다시 해 줘야 안전함
        try {
            val n = buildNotification()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
            } else {
                startForeground(NOTIF_ID, n)
            }
        } catch (e: Exception) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        startAdvertising()
        handler.removeCallbacks(stopRunnable)
        handler.postDelayed(stopRunnable, GateConfig.DURATION_MS)
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacks(stopRunnable)
        stopAdvertising()
        super.onDestroy()
    }

    @SuppressLint("MissingPermission")
    private fun startAdvertising() {
        if (advertising) return
        if (!BeaconConfig.hasAdvertisePermission(this)) return
        val adapter = getSystemService(BluetoothManager::class.java)?.adapter ?: return
        if (!adapter.isEnabled) return
        val adv = adapter.bluetoothLeAdvertiser ?: return
        val settings = AdvertiseSettings.Builder()
            .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY) // 약 0.1초 간격
            .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_HIGH)
            .setConnectable(false)
            .setTimeout(0)
            .build()
        advertiser = adv
        GateConfig.GATES.forEachIndexed { i, gate ->
            val data = AdvertiseData.Builder()
                .addManufacturerData(BeaconConfig.APPLE_COMPANY_ID, GateConfig.payload(gate.uuid))
                .setIncludeDeviceName(false)
                .setIncludeTxPowerLevel(false)
                .build()
            try {
                adv.startAdvertising(settings, data, callbacks[i])
            } catch (_: Exception) {
            }
        }
        advertising = true
    }

    @SuppressLint("MissingPermission")
    private fun stopAdvertising() {
        callbacks.forEach {
            try {
                advertiser?.stopAdvertising(it)
            } catch (_: Exception) {
            }
        }
        advertising = false
    }

    private fun buildNotification(): Notification {
        val stop = PendingIntent.getService(
            this, 0, Intent(this, GateService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_gate)
            .setContentTitle("공동현관 신호 보내는 중")
            .setContentText("60초 뒤 자동으로 꺼져요 · 누르면 바로 끄기")
            .setContentIntent(stop)
            .setOngoing(true)
            .build()
    }
}
