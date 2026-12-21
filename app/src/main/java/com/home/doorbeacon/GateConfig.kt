package com.home.doorbeacon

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

    /** 한 번 누르면 신호를 보내는 시간 */
    const val DURATION_MS = 60_000L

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
