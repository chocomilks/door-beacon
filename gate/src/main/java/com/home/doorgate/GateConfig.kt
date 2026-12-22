package com.home.doorgate

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import java.nio.ByteBuffer
import java.util.UUID

/**
 * 아파트 공동현관(1층·지하) 비콘 값과 설정.
 * 리더기가 '1m 기준 RSSI'로 거리를 판단하는 듯함: -57이면 안 열리고, 0 근처에서 열리며,
 * 아이폰 테스트에서는 7 정도가 가장 빨리 인식됨 → 기본 7, 설정 화면에서 조절 가능.
 */
object GateConfig {
    data class Gate(val label: String, val uuid: String)

    val GATES = listOf(
        Gate("1층", "4ff5a457-a884-0000-0000-a01001090150"),
        Gate("지하", "4ff5a457-a884-0000-0000-a01001090151"),
    )
    const val MAJOR = 13
    const val MINOR = 21
    const val APPLE_COMPANY_ID = 0x004C

    private const val PREFS = "gate"
    private const val KEY_ALWAYS = "always"
    private const val KEY_MINUTES = "minutes"
    private const val KEY_POWER = "measured_power"

    const val DEFAULT_MEASURED_POWER = 7
    val DURATION_CHOICES = listOf(1, 3, 5)

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** 꺼짐 = 아이콘을 누르면 정한 시간만, 켜짐 = 항상 송출(재부팅 후에도 이어짐) */
    fun isAlways(ctx: Context) = prefs(ctx).getBoolean(KEY_ALWAYS, false)
    fun setAlways(ctx: Context, on: Boolean) = prefs(ctx).edit().putBoolean(KEY_ALWAYS, on).apply()

    /** 아이콘을 누르면 보내는 시간(분): 기본 1분, 3·5분 */
    fun minutes(ctx: Context): Int =
        prefs(ctx).getInt(KEY_MINUTES, 1).takeIf { it in DURATION_CHOICES } ?: 1
    fun setMinutes(ctx: Context, m: Int) = prefs(ctx).edit().putInt(KEY_MINUTES, m).apply()
    fun durationMs(ctx: Context) = minutes(ctx) * 60_000L

    /** 1m 기준 RSSI (iBeacon 마지막 바이트) */
    fun measuredPower(ctx: Context) = prefs(ctx).getInt(KEY_POWER, DEFAULT_MEASURED_POWER)
    fun setMeasuredPower(ctx: Context, v: Int) =
        prefs(ctx).edit().putInt(KEY_POWER, v.coerceIn(-100, 20)).apply()

    /** 처음 실행 때 물어볼 권한: 비콘 송출(필수) + 알림(송출 중 표시, 없어도 동작) */
    fun missingPermissions(ctx: Context): Array<String> {
        val list = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !hasAdvertisePermission(ctx)) {
            list += Manifest.permission.BLUETOOTH_ADVERTISE
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) list += Manifest.permission.POST_NOTIFICATIONS
        return list.toTypedArray()
    }

    fun hasAdvertisePermission(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            ctx.checkSelfPermission(Manifest.permission.BLUETOOTH_ADVERTISE) == PackageManager.PERMISSION_GRANTED

    /** iBeacon 광고 데이터 (Apple 제조사 데이터 23바이트) */
    fun payload(uuid: String, measuredPower: Int): ByteArray {
        val u = UUID.fromString(uuid)
        return ByteBuffer.allocate(23).apply {
            put(0x02.toByte())
            put(0x15.toByte())
            putLong(u.mostSignificantBits)
            putLong(u.leastSignificantBits)
            putShort(MAJOR.toShort())
            putShort(MINOR.toShort())
            put(measuredPower.toByte())
        }.array()
    }
}
