package com.home.doorgate

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.bluetooth.le.BluetoothLeAdvertiser
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper

/**
 * 공동현관 비콘(1층·지하 동시 송출). 두 가지 방식:
 *  - 누르면 N분(기본 1분, 3·5분 선택): 아이콘을 누르면 N분 보내고 스스로 꺼짐. 다시 누르면 새로 시작.
 *  - 항상 송출: 계속 보냄(폰 재시작·블루투스 재연결 후에도 자동 재개).
 * 실패해도 알림을 따로 띄우지 않습니다.
 */
class GateService : Service() {

    companion object {
        private const val CHANNEL_ID = "gate"
        private const val NOTIF_ID = 2
        private const val ACTION_STOP = "com.home.doorgate.STOP"
        private const val ACTION_RESTART = "com.home.doorgate.RESTART"

        /** 현재 설정(누르면 N분 / 항상)에 맞게 시작하거나 갱신 */
        fun start(ctx: Context) {
            ctx.startForegroundService(Intent(ctx, GateService::class.java))
        }

        /** 설정(1m RSSI 등)이 바뀌었을 때, 송출 중이면 새 값으로 다시 시작 */
        fun restartIfRunning(ctx: Context) {
            if (running) {
                ctx.startForegroundService(Intent(ctx, GateService::class.java).setAction(ACTION_RESTART))
            }
        }

        fun stop(ctx: Context) {
            ctx.stopService(Intent(ctx, GateService::class.java))
        }

        @Volatile
        var running = false
            private set
    }

    private val handler = Handler(Looper.getMainLooper())
    private val stopRunnable = Runnable { stopSelf() }
    private var timerArmed = false
    private var advertiser: BluetoothLeAdvertiser? = null
    private val callbacks = GateConfig.GATES.map { object : AdvertiseCallback() {} }
    private var advertisingAlways: Boolean? = null   // null = 송출 안 함, true/false = 어느 방식으로 송출 중

    private val btReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, -1)) {
                BluetoothAdapter.STATE_ON -> startAdvertising(GateConfig.isAlways(this@GateService))
                BluetoothAdapter.STATE_TURNING_OFF, BluetoothAdapter.STATE_OFF -> {
                    advertisingAlways = null
                    advertiser = null
                }
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val ch = NotificationChannel(CHANNEL_ID, "공동현관", NotificationManager.IMPORTANCE_LOW).apply {
            description = "공동현관 신호를 보내는 동안 표시됩니다"
            setShowBadge(false)
        }
        getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
        val filter = IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(btReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(btReceiver, filter)
        }
        running = true
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val always = GateConfig.isAlways(this)
        // startForegroundService로 불릴 때마다 포그라운드 전환을 다시 해 줘야 안전함
        try {
            val n = buildNotification(always)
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
        if (intent?.action == ACTION_RESTART) {
            stopAdvertising()
            startAdvertising(always)
            // 남은 시간(누르면 N분 모드)은 그대로 둠. 타이머가 없으면(그 사이 꺼졌다 켜짐) 새로 걸기
            if (!always && !timerArmed) {
                handler.postDelayed(stopRunnable, GateConfig.durationMs(this))
                timerArmed = true
            }
            return if (always) START_STICKY else START_NOT_STICKY
        }
        startAdvertising(always)
        handler.removeCallbacks(stopRunnable)
        timerArmed = false
        return if (always) {
            START_STICKY
        } else {
            handler.postDelayed(stopRunnable, GateConfig.durationMs(this))
            timerArmed = true
            START_NOT_STICKY
        }
    }

    override fun onDestroy() {
        handler.removeCallbacks(stopRunnable)
        stopAdvertising()
        try {
            unregisterReceiver(btReceiver)
        } catch (_: Exception) {
        }
        running = false
        super.onDestroy()
    }

    @SuppressLint("MissingPermission")
    private fun startAdvertising(always: Boolean) {
        if (advertisingAlways == always) return
        stopAdvertising()
        if (!GateConfig.hasAdvertisePermission(this)) return
        val adapter = getSystemService(BluetoothManager::class.java)?.adapter ?: return
        if (!adapter.isEnabled) return
        val adv = adapter.bluetoothLeAdvertiser ?: return
        val settings = AdvertiseSettings.Builder()
            // 누르면 N분 모드는 최대한 빠르게(약 0.1초), 항상 모드는 배터리를 위해 약 0.25초 간격
            .setAdvertiseMode(
                if (always) AdvertiseSettings.ADVERTISE_MODE_BALANCED
                else AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY
            )
            .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_HIGH)
            .setConnectable(false)
            .setTimeout(0)
            .build()
        advertiser = adv
        val power = GateConfig.measuredPower(this)
        GateConfig.GATES.forEachIndexed { i, gate ->
            val data = AdvertiseData.Builder()
                .addManufacturerData(GateConfig.APPLE_COMPANY_ID, GateConfig.payload(gate.uuid, power))
                .setIncludeDeviceName(false)
                .setIncludeTxPowerLevel(false)
                .build()
            try {
                adv.startAdvertising(settings, data, callbacks[i])
            } catch (_: Exception) {
            }
        }
        advertisingAlways = always
    }

    @SuppressLint("MissingPermission")
    private fun stopAdvertising() {
        callbacks.forEach {
            try {
                advertiser?.stopAdvertising(it)
            } catch (_: Exception) {
            }
        }
        advertisingAlways = null
    }

    private fun buildNotification(always: Boolean): Notification {
        // 항상 모드: 알림을 누르면 앱 화면(설정) / N분 모드: 알림을 누르면 바로 끄기
        val pi = if (always) {
            PendingIntent.getActivity(
                this, 1, Intent(this, SettingsActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
        } else {
            PendingIntent.getService(
                this, 0, Intent(this, GateService::class.java).setAction(ACTION_STOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
        }
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_gate)
            .setContentTitle(if (always) "공동현관 신호 항상 보내는 중" else "공동현관 신호 보내는 중")
            .setContentText(if (always) "누르면 설정 화면" else "${GateConfig.minutes(this)}분 뒤 자동으로 꺼져요 · 누르면 바로 끄기")
            .setContentIntent(pi)
            .setOngoing(true)
            .build()
    }
}
