package app.intervals.opencrimp

/** Agreed defaults (mockup intervals-open-crimp.html), all editable. */
const val PULL_START_KG = 2f
const val RELEASE_SEC = 0.2
const val BAND_PERCENT = 5f
const val BAND_CONFIRM_SEC = 0.3

/**
 * One pull: starts at the first sample at or above [startKg], ends when the force stays below it for
 * [releaseSec] (as Frez and the Crimpdeq app). Time to peak is from that start, not from the beep.
 */
data class PullStats(val startUs: Long, val endUs: Long, val peakKg: Float, val peakUs: Long, val averageKg: Double) {
    val timeToPeakMs get() = (peakUs - startUs) / 1000.0
    val heldSec get() = (endUs - startUs) / 1e6
}

fun pullStats(samples: List<ForceSample>, startKg: Float = PULL_START_KG, releaseSec: Double = RELEASE_SEC): PullStats? {
    val first = samples.indexOfFirst { it.kg >= startKg }
    if (first < 0) return null
    val releaseUs = (releaseSec * 1e6).toLong()
    var last = samples.lastIndex
    var belowFrom = -1
    for (i in first..samples.lastIndex) {
        if (samples[i].kg >= startKg) belowFrom = -1
        else {
            if (belowFrom < 0) belowFrom = i
            if (samples[i].us - samples[belowFrom].us >= releaseUs) { last = belowFrom - 1; break }
        }
    }
    val pull = samples.subList(first, last + 1)
    val peak = pull.maxBy { it.kg }
    return PullStats(pull.first().us, pull.last().us, peak.kg, peak.us, pull.sumOf { it.kg.toDouble() } / pull.size)
}

/** Effective rate and gaps: intervals longer than [factor] × the median one. */
data class StreamQuality(val samplesPerSec: Double, val gaps: Int)

fun streamQuality(samples: List<ForceSample>, factor: Double = 2.0): StreamQuality? {
    if (samples.size < 3) return null
    val dt = samples.zipWithNext { a, b -> b.us - a.us }
    val median = dt.sorted()[dt.size / 2]
    return StreamQuality((samples.size - 1) * 1e6 / (samples.last().us - samples.first().us), dt.count { it > factor * median })
}

/**
 * Hold at load, live or on a saved curve. Before the start it waits for the force to stay in the band
 * (target ± [bandPercent]) for [confirmSec]; the start is dated from when it entered. After the start,
 * [Status.OUT] (red, beep + buzz) once it has been out for [confirmSec]; leaving never ends the hold.
 * Time in and out of the band is counted sample by sample.
 */
class BandTracker(
    val targetKg: Float,
    bandPercent: Float = BAND_PERCENT,
    confirmSec: Double = BAND_CONFIRM_SEC,
) {
    enum class Status { WAITING, IN, OUT }

    val lowKg = targetKg * (1 - bandPercent / 100)
    val highKg = targetKg * (1 + bandPercent / 100)
    private val confirmUs = (confirmSec * 1e6).toLong()

    var status = Status.WAITING
        private set
    var startUs: Long? = null
        private set
    var inBandUs = 0L
        private set
    var outBandUs = 0L
        private set
    private var runFrom = -1L
    private var lastUs = -1L

    fun inBand(kg: Float) = kg in lowKg..highKg

    fun add(s: ForceSample): Status {
        val inside = inBand(s.kg)
        if (startUs == null) {
            if (!inside) runFrom = -1
            else {
                if (runFrom < 0) runFrom = s.us
                if (s.us - runFrom >= confirmUs) {
                    startUs = runFrom
                    inBandUs = s.us - runFrom
                    status = Status.IN
                    runFrom = -1
                    lastUs = s.us
                }
            }
            return status
        }
        val dt = s.us - lastUs
        lastUs = s.us
        if (inside) {
            inBandUs += dt
            runFrom = -1
            status = Status.IN
        } else {
            outBandUs += dt
            if (runFrom < 0) runFrom = s.us
            if (s.us - runFrom >= confirmUs) status = Status.OUT
        }
        return status
    }
}

data class BandStats(val startUs: Long, val inBandSec: Double, val outBandSec: Double)

/** [BandTracker] over a saved curve, counting [holdSec] from the band start. Null if the band was never reached. */
fun bandStats(samples: List<ForceSample>, targetKg: Float, holdSec: Double, bandPercent: Float = BAND_PERCENT): BandStats? {
    val t = BandTracker(targetKg, bandPercent)
    for (s in samples) {
        val start = t.startUs
        if (start != null && s.us - start > holdSec * 1e6) break
        t.add(s)
    }
    val start = t.startUs ?: return null
    return BandStats(start, t.inBandUs / 1e6, t.outBandUs / 1e6)
}

/** Same columns as the Crimpdeq app export: time_s,force_kg. */
fun forceCsv(samples: List<ForceSample>): String = buildString {
    append("time_s,force_kg\n")
    val t0 = samples.firstOrNull()?.us ?: 0
    for (s in samples) append("%.6f,%.3f\n".format(java.util.Locale.ROOT, (s.us - t0) / 1e6, s.kg))
}
