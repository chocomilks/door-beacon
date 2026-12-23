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
 * 두 비콘은 하나씩 차례로 켭니다(동시에 켜면 일부 갤럭시에서 실패). 실패하면 5초→60초 간격으로 다시 시도하고,
 * 상태는 송출 중 알림과 설정 화면에 표시됩니다. 실패해도 새 알림을 따로 띄우지는 않습니다.
 */
class GateService : Service() {

    companion object {
        private const val CHANNEL_ID = "gate"
        private const val NOTIF_ID = 2
        private const val ACTION_STOP = "com.home.doorgate.STOP"
        private const val ACTION_RESTART = "com.home.doorgate.RESTART"
        private const val RETRY_START_MS = 5_000L
        private const val RETRY_MAX_MS = 60_000L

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

        /** 설정 화면에 보여줄 현재 상태 (예: "1층 ✓ · 지하 ✓") */
        @Volatile
        var statusText = "꺼짐"
            private set
    }

    private val handler = Handler(Looper.getMainLooper())
    private val stopRunnable = Runnable { stopSelf() }
    private var timerArmed = false
    private var advertiser: BluetoothLeAdvertiser? = null
    private var advertisingAlways: Boolean? = null   // null = 송출 안 함, true/false = 어느 방식으로 송출 중
    private val gateStatus = Array(GateConfig.GATES.size) { "대기" }
    private val retryDelay = LongArray(GateConfig.GATES.size) { RETRY_START_MS }
    private val retryRunnables = GateConfig.GATES.indices.map { i -> Runnable { startOne(i, chain = false) } }

    private val callbacks = GateConfig.GATES.indices.map { i ->
        object : AdvertiseCallback() {
            override fun onStartSuccess(settingsInEffect: AdvertiseSettings) {
                onStarted(i, ok = true, code = 0)
            }

            override fun onStartFailure(errorCode: Int) {
                // 이미 켜져 있으면 성공으로 봄
                onStarted(i, ok = errorCode == ADVERTISE_FAILED_ALREADY_STARTED, code = errorCode)
            }
        }
    }

    private val btReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, -1)) {
                BluetoothAdapter.STATE_ON -> startAdvertising(GateConfig.isAlways(this@GateService))
                BluetoothAdapter.STATE_TURNING_OFF, BluetoothAdapter.STATE_OFF -> {
                    stopAdvertising()
                    advertiser = null
                    setAllStatus("블루투스 꺼짐")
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
        statusText = "꺼짐"
        super.onDestroy()
    }

    private fun startAdvertising(always: Boolean) {
        if (advertisingAlways == always) return
        stopAdvertising()
        if (!GateConfig.hasAdvertisePermission(this)) return setAllStatus("권한 없음('근처 기기')")
        val adapter = getSystemService(BluetoothManager::class.java)?.adapter ?: return setAllStatus("블루투스 없음")
        if (!adapter.isEnabled) return setAllStatus("블루투스 꺼짐")
        val adv = adapter.bluetoothLeAdvertiser ?: return setAllStatus("BLE 광고 미지원")
        advertiser = adv
        advertisingAlways = always
        retryDelay.fill(RETRY_START_MS)
        setAllStatus("시작 중")
        startOne(0, chain = true)
    }

    private fun settings(always: Boolean) = AdvertiseSettings.Builder()
        // 누르면 N분 모드는 최대한 빠르게(약 0.1초), 항상 모드는 배터리를 위해 약 0.25초 간격
        .setAdvertiseMode(
            if (always) AdvertiseSettings.ADVERTISE_MODE_BALANCED
            else AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY
        )
        .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_HIGH)
        .setConnectable(false)
        .setTimeout(0)
        .build()

    /** i번째 비콘을 켬. chain=true면 결과가 나온 뒤 다음 비콘을 이어서 켬 */
    private var chaining = false

    @SuppressLint("MissingPermission")
    private fun startOne(i: Int, chain: Boolean) {
        val always = advertisingAlways ?: return
        val adv = advertiser ?: return
        chaining = chain
        val data = AdvertiseData.Builder()
            .addManufacturerData(
                GateConfig.APPLE_COMPANY_ID,
                GateConfig.payload(GateConfig.GATES[i].uuid, GateConfig.measuredPower(this))
            )
            .setIncludeDeviceName(false)
            .setIncludeTxPowerLevel(false)
            .build()
        try {
            adv.startAdvertising(settings(always), data, callbacks[i])
        } catch (e: Exception) {
            onStarted(i, ok = false, code = -1)
        }
    }

    private fun onStarted(i: Int, ok: Boolean, code: Int) {
        handler.post {
            if (advertisingAlways == null) return@post
            if (ok) {
                gateStatus[i] = "✓"
                retryDelay[i] = RETRY_START_MS
            } else {
                gateStatus[i] = "실패(${failName(code)})"
                handler.removeCallbacks(retryRunnables[i])
                handler.postDelayed(retryRunnables[i], retryDelay[i])
                retryDelay[i] = (retryDelay[i] * 2).coerceAtMost(RETRY_MAX_MS)
            }
            publishStatus()
            if (chaining && i + 1 < GateConfig.GATES.size) {
                // 다음 비콘은 잠깐 뒤에 (연달아 켜면 일부 기기에서 실패)
                handler.postDelayed({ startOne(i + 1, chain = true) }, 300)
            } else {
                chaining = false
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun stopAdvertising() {
        retryRunnables.forEach { handler.removeCallbacks(it) }
        callbacks.forEach {
            try {
                advertiser?.stopAdvertising(it)
            } catch (_: Exception) {
            }
        }
        advertisingAlways = null
        chaining = false
    }

    private fun failName(code: Int) = when (code) {
        AdvertiseCallback.ADVERTISE_FAILED_TOO_MANY_ADVERTISERS -> "광고 슬롯 부족"
        AdvertiseCallback.ADVERTISE_FAILED_DATA_TOO_LARGE -> "데이터 큼"
        AdvertiseCallback.ADVERTISE_FAILED_FEATURE_UNSUPPORTED -> "미지원"
        AdvertiseCallback.ADVERTISE_FAILED_INTERNAL_ERROR -> "내부 오류"
        -1 -> "예외"
        else -> "코드 $code"
    }

    private fun setAllStatus(s: String) {
        gateStatus.fill(s)
        publishStatus()
    }

    private fun publishStatus() {
        statusText = GateConfig.GATES.indices.joinToString(" · ") { "${GateConfig.GATES[it].label} ${gateStatus[it]}" }
        try {
            getSystemService(NotificationManager::class.java)
                .notify(NOTIF_ID, buildNotification(GateConfig.isAlways(this)))
        } catch (_: Exception) {
        }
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
            .setContentText(
                statusText + if (always) " · 누르면 설정" else " · ${GateConfig.minutes(this)}분 뒤 꺼짐 · 누르면 끄기"
            )
            .setContentIntent(pi)
            .setOngoing(true)
            .build()
    }
}
