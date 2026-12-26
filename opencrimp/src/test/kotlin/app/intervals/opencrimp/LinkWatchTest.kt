package app.intervals.opencrimp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Same cases as open-crimp web/connection.test.mjs. */
class LinkWatchTest {
    /** Packets of 30 samples, 1 ms apart, arriving 10 ms after the last one plus [delay]; [lost] packets never arrive. */
    private fun run(lost: (Int) -> Boolean = { false }, delay: (Int) -> Int = { 0 }) = LinkWatch().apply {
        for (i in 0 until 1000) if (!lost(i)) add(List(30) { ForceSample(1000L * (30 * i + it), 0f) }, 5000.0 + 30 * i + 39 + delay(i), 1000)
    }
    private val now = 5000.0 + 30 * 1000 + 10

    @Test fun cleanLink() {
        val w = run()
        assertEquals(30_000, w.received)
        assertEquals(1.0, w.window(now, 60)!!.share, 0.0)
        assertEquals(LinkWatch.State.OK, w.state(now))
        assertEquals(LinkWatch.State.LOST, w.state(now + 3000)) // silence
        w.stop(now)
        assertEquals(LinkWatch.State.IDLE, w.state(now + 3000))
    }

    @Test fun lostIsPlacedWhenMeasured() {
        val w = run(lost = { it in 900 until 910 })
        assertEquals(300, w.lost)
        assertEquals(1, w.holes.size)
        assertEquals(5000.0 + 27_000 + 10, w.at(w.holes[0].a), 5.0)
        assertEquals(0.97, w.window(now, 10)!!.share, 0.002)
        assertEquals(LinkWatch.State.LOST, w.state(now))
        assertEquals(0, w.window(now, 1)!!.lost)
    }

    @Test fun signalAndLog() {
        val p = List(50) { it / 5.0 to if (it == 25) -95 else -70 }
        assertTrue(smoothSignal(p, 1.0).all { it.second == -70 })
        val log = connectionLog(run(lost = { it in 900 until 910 }), listOf(5100.0 to -60, 5200.0 to -62, 5300.0 to -61)).trim().lines()
        assertEquals("time_s,dbm,delay_ms,lost_samples", log[0])
        assertEquals("0,-61,0,0", log[1])
        assertEquals("27,,0,300", log[28])
        assertEquals(31, log.size) // header + 30 s
    }

    @Test fun lateIsNotLost() {
        val w = run(delay = { if (it in 900 until 930) 30 * (930 - it) else 0 }) // 0.9 s stuck, then all at once
        assertEquals(0, w.lost)
        assertEquals(900.0, w.window(now, 10)!!.lateMs, 5.0)
        assertTrue(w.state(now) == LinkWatch.State.LATE)
    }
}
