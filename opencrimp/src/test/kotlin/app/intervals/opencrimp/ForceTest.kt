package app.intervals.opencrimp

import kotlin.math.roundToLong
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ForceTest {
    private fun csv(name: String) = javaClass.getResource("/$name")!!.readText().lines().drop(1).filter { it.isNotBlank() }.map {
        val (t, kg) = it.split(',')
        ForceSample((t.toDouble() * 1e6).roundToLong(), kg.toFloat())
    }
    private fun List<ForceSample>.between(fromSec: Double, toSec: Double) = filter { it.us in (fromSec * 1e6).toLong()..(toSec * 1e6).toLong() }

    // Two real recordings exported by the Crimpdeq app (BX plate, ESP32-C3, Linux PC), checked by hand.
    @Test
    fun realRecordingAt175() {
        val s = csv("crimpdeq-175sps.csv")
        assertEquals(5248, s.size)
        val q = streamQuality(s)!!
        assertEquals(171.7, q.samplesPerSec, 0.05)
        assertEquals(0, q.gaps)
        val p = pullStats(s.between(17.5, 20.0))!!
        assertEquals(10.462f, p.peakKg)
        assertEquals(1199.9, p.timeToPeakMs, 0.1)
    }

    @Test
    fun realRecordingAt1000() {
        val s = csv("crimpdeq-1000sps.csv")
        assertEquals(32490, s.size)
        val q = streamQuality(s)!!
        assertEquals(980.4, q.samplesPerSec, 0.05)
        assertEquals(0, q.gaps)
        val p = pullStats(s.between(7.5, 8.7))!!
        assertEquals(7.353f, p.peakKg)
        assertEquals(579.3, p.timeToPeakMs, 0.1)
    }

    @Test
    fun pullEndsAfterTheRelease() {
        // 1 ms steps: 0 kg, up to 10 kg, a 0.1 s dip under 2 kg (still the same pull), then off
        val kg = List(100) { 0f } + List(300) { 10f } + List(100) { 1f } + List(300) { 8f } + List(400) { 0f }
        val p = pullStats(kg.mapIndexed { i, v -> ForceSample(i * 1000L, v) })!!
        assertEquals(100_000, p.startUs)
        assertEquals(799_000, p.endUs)
        assertEquals(0.0, p.timeToPeakMs)
        assertNull(pullStats(List(10) { ForceSample(it * 1000L, 1.9f) }))
    }

    @Test
    fun holdAtLoadStartsInTheBandAndNeverEnds() {
        // target 20 kg ± 5 % = 19–21 kg; 10 ms steps
        fun at(i: Int, kg: Float) = ForceSample(i * 10_000L, kg)
        val t = BandTracker(20f)
        // rising through the band and over it does not start the hold
        listOf(10f, 19.5f, 22f, 22f).forEachIndexed { i, kg -> assertEquals(BandTracker.Status.WAITING, t.add(at(i, kg))) }
        // in from i = 4: confirmed after 0.3 s, dated from i = 4
        for (i in 4..34) t.add(at(i, 20f))
        assertEquals(40_000L, t.startUs)
        assertEquals(BandTracker.Status.IN, t.status)
        // a 0.2 s drop is not OUT yet, 0.3 s is; back in the band is IN again
        for (i in 35..55) t.add(at(i, 17f))
        assertEquals(BandTracker.Status.IN, t.status)
        for (i in 56..65) t.add(at(i, 17f))
        assertEquals(BandTracker.Status.OUT, t.status)
        t.add(at(66, 20.5f))
        assertEquals(BandTracker.Status.IN, t.status)
        assertEquals(0.31, t.inBandUs / 1e6, 1e-9)
        assertEquals(0.31, t.outBandUs / 1e6, 1e-9)

        val curve = (0..1000).map { at(it, if (it < 50) it * 0.4f else 20f) }
        val b = bandStats(curve, 20f, holdSec = 7.0)!!
        assertEquals(480_000L, b.startUs) // 19.2 kg at i = 48
        assertEquals(7.0, b.inBandSec, 1e-9)
        assertNull(bandStats(curve.map { it.copy(kg = 15f) }, 20f, 7.0))
    }

    @Test
    fun streamUnwrapsTheClockAndDropsRepeats() {
        fun packet(vararg s: Pair<Float, Long>): ByteArray {
            val b = java.nio.ByteBuffer.allocate(2 + 8 * s.size).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            b.put(1).put((8 * s.size).toByte())
            s.forEach { (kg, us) -> b.putFloat(kg).putInt(us.toInt()) }
            return b.array()
        }
        val st = ForceStream()
        assertEquals(listOf(0xFFFF_FC18L, 0xFFFF_FFF0L), st.add(packet(1f to 0xFFFF_FC18L, 2f to 0xFFFF_FFF0L)).map { it.us })
        assertEquals(listOf(0x1_0000_03ECL), st.add(packet(2f to 0xFFFF_FFF0L, 3f to 1004)).map { it.us })
        assertEquals(1, st.dropped)
        assertEquals(emptyList(), st.add(byteArrayOf(1, 8, 0)))
        assertEquals(1, st.malformed)
        assertEquals(emptyList(), st.add(byteArrayOf(0x07, 2, 0xE8.toByte(), 3)))
    }

    @Test
    fun decodesBatchesAndRejectsBadPackets() {
        val frame = byteArrayOf(0x01, 0x08, 0, 0, 0x20, 0x40, 0xE8.toByte(), 3, 0, 0)
        assertEquals(listOf(ForceSample(1000, 2.5f)), decodeCrimpdeqSamples(frame))
        assertNull(decodeCrimpdeqSamples(frame.copyOf(9)))
        assertNull(decodeCrimpdeqSamples(byteArrayOf(0x01, 0x08, 0, 0, 0xC0.toByte(), 0x7F, 0, 0, 0, 0)))
    }

    @Test
    fun csvKeepsTheCrimpdeqColumns() {
        assertEquals("time_s,force_kg\n0.000000,0.010\n0.001020,2.500\n", forceCsv(listOf(ForceSample(5000, 0.01f), ForceSample(6020, 2.5f))))
    }
}
