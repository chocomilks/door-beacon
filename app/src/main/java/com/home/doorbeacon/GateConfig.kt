package com.home.doorbeacon

import android.content.Context
import java.nio.ByteBuffer
import java.util.UUID

/**
 * 아파트 공동현관(1층·지하) 비콘 값.
 * 리더기가 '1m 기준 RSSI' 값으로 거리를 판단하는 듯해서 0으로 보냅니다
 * (-57로 보내면 안 열리고, 0·-1·7로 보내면 열리는 것을 확인함).
 */
object GateConfig {
    data class Gate(val label: String, val uuid: String)

    val GATES = listOf(
        Gate("1층", "4ff5a457-a884-0000-0000-a01001090150"),
        Gate("지하", "4ff5a457-a884-0000-0000-a01001090151"),
    )
    const val MAJOR = 13
    const val MINOR = 21
    const val MEASURED_POWER = 0

    /** 한 번 누르면 신호를 보내는 시간(분): 기본 1분, 3분·5분 선택 가능 */
    val DURATION_CHOICES = listOf(1, 3, 5)
    private const val KEY_MINUTES = "minutes"
    fun minutes(ctx: Context): Int =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(KEY_MINUTES, 1)
            .takeIf { it in DURATION_CHOICES } ?: 1
    fun setMinutes(ctx: Context, m: Int) =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt(KEY_MINUTES, m).apply()
    fun durationMs(ctx: Context) = minutes(ctx) * 60_000L

    /**
     * 송출 방식: 꺼짐(false) = 아이콘을 누르면 1·3·5분, 켜짐(true) = 항상 송출.
     * 항상 송출은 폰을 다시 켜도 자동으로 이어집니다.
     */
    private const val PREFS = "gate"
    private const val KEY_ALWAYS = "always"
    fun isAlways(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ALWAYS, false)
    fun setAlways(ctx: Context, on: Boolean) =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_ALWAYS, on).apply()

    /** iBeacon 광고 데이터 (Apple 제조사 데이터 23바이트) */
    fun payload(uuid: String): ByteArray {
        val u = UUID.fromString(uuid)
        return ByteBuffer.allocate(23).apply {
            put(0x02.toByte())
            put(0x15.toByte())
            putLong(u.mostSignificantBits)
            putLong(u.leastSignificantBits)
            putShort(MAJOR.toShort())
            putShort(MINOR.toShort())
            put(MEASURED_POWER.toByte())
        }.array()
    }
}
