package app.intervals.opencrimp

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** One force reading: device time in µs since the measurement started, and kg. */
data class ForceSample(val us: Long, val kg: Float)

/**
 * Crimpdeq v4.1 weight notification: type 0x01, payload length, then (f32 kg, u32 µs) pairs, little-endian.
 * Null means malformed; an empty list means another notification type. Times are the raw u32 device clock:
 * [ForceStream] unwraps them.
 */
fun decodeCrimpdeqSamples(packet: ByteArray): List<ForceSample>? {
    if (packet.size < 2) return null
    if (packet[0].toInt() != 0x01) return emptyList()
    val size = packet[1].toInt() and 0xFF
    if (size == 0 || size % 8 != 0 || size != packet.size - 2) return null

    val payload = ByteBuffer.wrap(packet, 2, size).order(ByteOrder.LITTLE_ENDIAN)
    return List(size / 8) {
        val kg = payload.float
        if (!kg.isFinite()) return null
        ForceSample(payload.int.toLong() and 0xFFFF_FFFFL, kg)
    }
}

/**
 * Notifications of one measurement → samples on a continuous µs clock.
 * The u32 device clock wraps every ~71.6 min; repeated or backwards samples are dropped and counted.
 */
class ForceStream {
    private var last = -1L
    private var wraps = 0L
    var dropped = 0
        private set
    var malformed = 0
        private set

    fun add(packet: ByteArray): List<ForceSample> {
        val raw = decodeCrimpdeqSamples(packet) ?: run { malformed++; return emptyList() }
        return raw.mapNotNull { s ->
            val prev = if (last < 0) -1L else last and 0xFFFF_FFFFL
            if (prev >= 0 && s.us < prev && prev - s.us > 1L shl 31) wraps++
            val us = (wraps shl 32) + s.us
            if (us <= last) { dropped++; null } else { last = us; s.copy(us = us) }
        }
    }
}
