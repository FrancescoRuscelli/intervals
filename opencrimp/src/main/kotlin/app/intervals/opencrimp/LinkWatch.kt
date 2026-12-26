package app.intervals.opencrimp

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Is the connection good? Told by the data: received, lost, late. Same definitions as open-crimp web/connection.js.
 * The sensor stamps every sample: a jump in its clock is lost data, placed when it was measured; the arrival time against
 * that clock is the delay (zero = the fastest packet, the clocks are not synchronised). Not thread safe.
 */
class LinkWatch {
    /** Lost data from [a] to [b] (µs, sensor clock), [n] samples. */
    data class Hole(val a: Double, val b: Double, val n: Int)
    /** [share] of the time covered by data, samples lost, worst delay in ms. */
    data class Window(val share: Double, val lost: Int, val lateMs: Double)
    class Packet(val firstUs: Long, val delayMs: Double, val lostBefore: Int)
    enum class State { IDLE, OK, LATE, LOST }

    val holes = ArrayList<Hole>()
    /** (arrival ms, delay ms), the worst of each 200 ms. */
    val late = ArrayList<Pair<Double, Double>>()
    /** Every packet, for the export. */
    val packetLog = ArrayList<Packet>()
    var received = 0L; private set
    var packets = 0L; private set
    var lost = 0L; private set
    var firstUs = -1L; private set
    var lastUs = -1L; private set
    private var base = 0.0
    private var arrival = 0.0
    private var stoppedAt: Double? = null
    val stopped get() = stoppedAt != null
    val seconds get() = if (lastUs < 0) 0.0 else (lastUs - firstUs) / 1e6

    /** The new samples of one packet, [nowMs] = arrival, [rate] = samples/s set. */
    fun add(s: List<ForceSample>, nowMs: Double, rate: Int) {
        if (s.isEmpty()) return
        val step = if (s.size > 1) (s.last().us - s[0].us).toDouble() / (s.size - 1) else 1e6 / rate
        val first = lastUs < 0
        var gone = 0
        if (first) firstUs = s[0].us
        else {
            val n = ((s[0].us - lastUs) / step).roundToInt() - 1 // the sensor drops whole packets: holes are between packets
            if (n > 0) { gone = n; holes += Hole(lastUs + step, s[0].us.toDouble(), n); lost += n }
        }
        received += s.size
        packets++
        lastUs = s.last().us
        val off = nowMs - lastUs / 1000.0
        base = if (first) off else min(off, base + (nowMs - arrival) * 1e-4) // follows a clock 100 ppm apart
        arrival = nowMs
        val d = off - base
        packetLog += Packet(s[0].us, d, gone)
        val l = late.lastOrNull()
        if (l != null && nowMs - l.first < 200) late[late.lastIndex] = l.first to max(l.second, d) else late += nowMs to d
    }

    fun stop(nowMs: Double) { if (stoppedAt == null) stoppedAt = nowMs }

    /** Sensor time → ms of the phone, as if it had arrived without delay. */
    fun at(us: Double) = us / 1000 + base
    fun behindMs(nowMs: Double) = if (lastUs < 0) 0.0 else max(0.0, (stoppedAt ?: nowMs) - at(lastUs.toDouble()))

    /** The last [seconds]; null before the first packet. */
    fun window(nowMs: Double, seconds: Int): Window? {
        if (lastUs < 0) return null
        val from = max(at(firstUs.toDouble()), nowMs - seconds * 1000)
        val to = at(lastUs.toDouble())
        var lostMs = 0.0
        var n = 0
        for (h in holes.asReversed()) {
            val b = at(h.b)
            if (b <= from) break
            lostMs += b - max(from, at(h.a))
            n += h.n
        }
        var worst = if (stoppedAt == null) behindMs(nowMs) else 0.0
        for ((t, d) in late.asReversed()) { if (t < from) break; worst = max(worst, d) }
        return Window(if (to > from) 1 - lostMs / (to - from) else 1.0, n, worst)
    }

    /** From the last 10 s. */
    fun state(nowMs: Double): State {
        if (lastUs < 0 || stoppedAt != null) return State.IDLE
        val w = window(nowMs, 10)!!
        return when {
            behindMs(nowMs) > SILENT_MS || w.lost > 0 -> State.LOST
            w.lateMs > LATE_MS -> State.LATE
            else -> State.OK
        }
    }

    companion object {
        const val LATE_MS = 400.0    // later than this the radio is struggling
        const val SILENT_MS = 1500.0
        const val MEMORY_S = 2.5     // the sensor keeps about this much data while the radio is stuck, then drops the oldest
    }
}

/** Signal readings (time, dBm) → median of those within ± [halfWidth] of each: single readings jump by several dB from channel to channel. */
fun smoothSignal(points: List<Pair<Double, Int>>, halfWidth: Double): List<Pair<Double, Int>> {
    var a = 0
    var b = 0
    return points.map { (t, _) ->
        while (points[a].first < t - halfWidth) a++
        while (b < points.size && points[b].first <= t + halfWidth) b++
        t to points.subList(a, b).map { it.second }.sorted().let { it[it.size / 2] }
    }
}

/**
 * Everything about a recording in one CSV, same columns as open-crimp web/connection.js. The first two are the usual
 * time_s,force_kg; signal_dbm is the last reading (at most 2 s old) when the sample was measured, delay_ms that of its packet,
 * lost_before the samples missing just before it. [signal]: (phone ms, dBm). No String.format: ten minutes are 600 000 rows.
 */
fun fullCsv(samples: List<ForceSample>, w: LinkWatch, signal: List<Pair<Double, Int>>, out: Appendable) {
    out.append("time_s,force_kg,signal_dbm,delay_ms,lost_before\n")
    val t0 = samples.firstOrNull()?.us ?: return
    var p = -1
    var q = -1
    for (s in samples) {
        while (p + 1 < w.packetLog.size && w.packetLog[p + 1].firstUs <= s.us) p++
        val ms = w.at(s.us.toDouble())
        while (q + 1 < signal.size && signal[q + 1].first <= ms) q++
        val k = w.packetLog.getOrNull(p)
        fixed(out, s.us - t0, 6)
        out.append(',')
        fixed(out, Math.round(s.kg * 1000.0), 3)
        out.append(',')
        if (q >= 0 && ms - signal[q].first <= 2000) out.append(signal[q].second.toString())
        out.append(',')
        if (k != null) out.append(k.delayMs.roundToInt().toString())
        out.append(',').append(if (k != null && k.firstUs == s.us) k.lostBefore.toString() else "0").append('\n')
    }
}

/** [v] / 10^[digits] with all its decimals. */
private fun fixed(out: Appendable, v: Long, digits: Int) {
    if (v < 0) out.append('-')
    val s = kotlin.math.abs(v).toString().padStart(digits + 1, '0')
    out.append(s, 0, s.length - digits).append('.').append(s, s.length - digits, s.length)
}
