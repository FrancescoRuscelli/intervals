package app.intervals.opencrimp

import kotlin.math.ceil

/*
 * Radio spike filter, same algorithm as open-crimp/web/despike.js. The radio adds short *upward* spikes (1–4 samples,
 * +0.2…0.6 kg, every ~15 ms); a real pull rises over ≥ 50 ms. A one-sided top-hat finds only upward stretches narrower
 * than 6 ms; those over 0.2 kg (with their tails over 2σ, at most W samples each side) are replaced by the straight
 * line between their neighbours. Rises, falls, plateaus and the peak are left exactly as they are. Raw samples are
 * always kept and exported.
 */
const val SPIKE_MS = 6
const val SPIKE_MIN_KG = 0.2
const val TAIL_SIGMAS = 2.0

/** Window in samples: 6 ms + 1 (7 at 1000 Hz, 3 at 175 Hz). */
fun spikeWindow(rate: Int) = ceil(SPIKE_MS * rate / 1000.0).toInt() + 1

/** Rest noise expected at [rate] (σ, kg), as noise.js: 0.02 at 175 Hz … 0.03 at 1000 Hz. */
fun expectedNoise(rate: Int) = 0.02 + 0.01 * ((rate - 175) / 825.0).coerceIn(0.0, 1.0)

class Despiked(val clean: List<ForceSample>, val repaired: BooleanArray)

fun despike(samples: List<ForceSample>, rate: Int, sigma: Double = expectedNoise(rate)): Despiked {
    val n = samples.size
    val w = spikeWindow(rate)
    val x = DoubleArray(n) { samples[it].kg.toDouble() }
    // opening = max over windows of (min over W): removes upward bumps narrower than W, keeps the rest
    val ero = DoubleArray(n) { Double.POSITIVE_INFINITY }
    for (j in 0..n - w) { var m = Double.POSITIVE_INFINITY; for (k in j until j + w) if (x[k] < m) m = x[k]; ero[j] = m }
    val r = DoubleArray(n)
    for (i in 0 until n) {
        var m = Double.NEGATIVE_INFINITY
        for (j in maxOf(0, i - w + 1)..i) if (ero[j] != Double.POSITIVE_INFINITY && ero[j] > m) m = ero[j]
        r[i] = if (m == Double.NEGATIVE_INFINITY) 0.0 else x[i] - m // the last W − 1 samples have no full window yet
    }
    val bad = BooleanArray(n)
    val tail = TAIL_SIGMAS * sigma
    for (i in 0 until n) {
        if (bad[i] || r[i] <= SPIKE_MIN_KG) continue
        var a = i
        var b = i
        while (a > maxOf(0, i - w) && r[a - 1] > tail) a--
        while (b < minOf(n - 1, i + w) && r[b + 1] > tail) b++
        for (k in a..b) bad[k] = true
    }
    val clean = samples.toMutableList()
    var i = 0
    while (i < n) {
        if (!bad[i]) { i++; continue }
        var e = i
        while (e < n && bad[e]) e++
        val l = i - 1
        for (k in i until e) {
            val kg = if (l >= 0 && e < n) x[l] + (x[e] - x[l]) * (samples[k].us - samples[l].us) / (samples[e].us - samples[l].us)
            else x[if (l >= 0) l else e]
            clean[k] = ForceSample(samples[k].us, kg.toFloat())
        }
        i = e
    }
    return Despiked(clean, bad)
}

/** A sample after the filter: [kg] for display and maths, [raw] as measured. */
data class FilteredSample(val us: Long, val kg: Float, val raw: Float, val repaired: Boolean)

/**
 * Live: [despike] on a stream. Samples come out 2W late (14 ms at 1000 Hz), each exactly as the offline [despike]
 * of the whole recording gives it: every block is filtered with 3W samples of context around it.
 */
class Despiker(private val rate: Int, private val sigma: Double = expectedNoise(rate)) {
    private val w = spikeWindow(rate)
    private val raw = ArrayList<ForceSample>()
    private var done = 0

    fun push(list: List<ForceSample>): List<FilteredSample> { raw += list; return emit(raw.size - 2 * w) }
    fun flush(): List<FilteredSample> = emit(raw.size)

    private fun emit(upTo: Int): List<FilteredSample> {
        if (upTo <= done) return emptyList()
        val from = maxOf(0, done - 3 * w)
        val d = despike(raw.subList(from, minOf(raw.size, upTo + 3 * w)), rate, sigma)
        val out = List(upTo - done) { j ->
            val i = done + j
            FilteredSample(raw[i].us, d.clean[i - from].kg, raw[i].kg, d.repaired[i - from])
        }
        done = upTo
        return out
    }
}
