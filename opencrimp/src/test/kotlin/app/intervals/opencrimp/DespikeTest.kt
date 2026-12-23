package app.intervals.opencrimp

import kotlin.math.roundToLong
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

// Same numbers as open-crimp/web/despike.js on the same recordings (checked with node).
class DespikeTest {
    private fun csv(name: String) = javaClass.getResource("/$name")!!.readText().lines().drop(1).filter { it.isNotBlank() }.map {
        val (t, kg) = it.split(',')
        ForceSample((t.toDouble() * 1e6).roundToLong(), kg.toFloat())
    }

    @Test
    fun window() { assertEquals(7, spikeWindow(1000)); assertEquals(3, spikeWindow(175)) }

    @Test
    fun sameAsTheWebApp() {
        for ((name, rate, repaired, sum) in listOf(
            Quad("spikes-1000sps.csv", 1000, 973, -156.596),
            Quad("crimpdeq-1000sps.csv", 1000, 1, 58065.544),
            Quad("crimpdeq-175sps.csv", 175, 0, 7361.263),
        )) {
            val d = despike(csv(name), rate)
            assertEquals(repaired, d.repaired.count { it }, name)
            assertEquals(sum, d.clean.sumOf { it.kg.toDouble() }, 0.01, name)
        }
    }

    @Test
    fun cleanPullUntouched() {
        val s = csv("crimpdeq-1000sps.csv").filter { it.us in 7_500_000..8_700_000 }
        assertEquals(pullStats(s), pullStats(despike(s, 1000).clean))
    }

    @Test
    fun liveEqualsOffline() {
        val s = csv("spikes-1000sps.csv").take(6000)
        val off = despike(s, 1000)
        val live = Despiker(1000)
        val out = ArrayList<FilteredSample>()
        var i = 0
        var seed = 3L
        while (i < s.size) {
            seed = seed * 48271 % 2147483647
            val n = 1 + (seed % 40).toInt()
            out += live.push(s.subList(i, minOf(s.size, i + n)))
            i += n
        }
        out += live.flush()
        assertEquals(s.size, out.size)
        out.forEachIndexed { k, x ->
            assertEquals(off.clean[k].kg, x.kg)
            assertEquals(off.repaired[k], x.repaired)
            assertEquals(s[k].kg, x.raw)
        }
        assertTrue(out.count { it.repaired } > 100)
    }

    private data class Quad(val name: String, val rate: Int, val repaired: Int, val sum: Double)
}
