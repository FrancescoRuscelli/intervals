package app.intervals.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class GymStatsTest {
    private val dl = Exercise(1, "Deadlift", listOf(GymField.WEIGHT, GymField.REPS))
    private fun s(day: String, w: Double?, r: Int?, side: Side? = null, t: Int? = null, order: Int = 0, rest: Int? = null) =
        GymSet(exerciseId = 1, day = day, order = order, side = side, weightKg = w, reps = r, timeSec = t, restSec = rest)

    private val sets = listOf(
        s("2026-10-20", 110.0, 5, order = 0), s("2026-10-20", 120.0, 1, order = 1),
        s("2026-10-28", 120.0, 5, order = 0), s("2026-10-28", 100.0, 5, order = 1),
        s("2026-11-11", 110.0, 5, order = 0),
    )

    @Test
    fun metricsFitTheExercise() {
        assertEquals(listOf(GymMetric.MAX_WEIGHT, GymMetric.VOLUME, GymMetric.MAX_REPS, GymMetric.TOTAL_REPS, GymMetric.REST), metricsFor(dl))
        val hang = Exercise(2, "Hang", listOf(GymField.WEIGHT, GymField.TIME))
        assertEquals(listOf(GymMetric.MAX_WEIGHT, GymMetric.MAX_TIME, GymMetric.REST), metricsFor(hang))
        val hold = Exercise(3, "Handstand", listOf(GymField.TIME))
        assertEquals(listOf(GymMetric.MAX_TIME, GymMetric.REST), metricsFor(hold))
    }

    @Test
    fun seriesWithRecords() {
        val e = metricSeries(GymMetric.MAX_WEIGHT, sets)
        assertEquals(listOf("2026-10-20", "2026-10-28", "2026-11-11"), e.map { it.day })
        assertEquals(listOf(120.0, 120.0, 110.0), e.map { it.value })
        // equalling the best is not a record
        assertEquals(listOf(false, false, false), e.map { it.record })
        val vol = metricSeries(GymMetric.VOLUME, sets)
        assertEquals(listOf(670.0, 1100.0, 550.0), vol.map { it.value })
    }

    @Test
    fun assistRecordsGoDown() {
        // assisted = negative weights: −20 beats −25 as the heaviest
        val a = listOf(s("2026-01-01", -25.0, 3), s("2026-01-05", -20.0, 3), s("2026-01-09", -22.5, 3))
        val pts = metricSeries(GymMetric.MAX_WEIGHT, a)
        assertEquals(listOf(false, true, false), pts.map { it.record })
    }

    @Test
    fun sidesApart() {
        val p = listOf(s("2026-03-10", 47.0, 5, Side.RIGHT), s("2026-03-10", 10.0, 5, Side.LEFT), s("2026-07-07", 50.0, 5, Side.LEFT))
        assertEquals(listOf(10.0, 50.0), metricSeries(GymMetric.MAX_WEIGHT, p, Side.LEFT).map { it.value })
        assertEquals(listOf(47.0), metricSeries(GymMetric.MAX_WEIGHT, p, Side.RIGHT).map { it.value })
    }

    @Test
    fun dayRecordsUseEachSidesBestSetAndExcludeTies() {
        val previous = "2026-11-17"
        val day = "2026-11-18"
        val bestLeft = s(day, 12.0, 5, Side.LEFT, order = 1)
        val history = listOf(
            s(previous, 10.0, 5, Side.LEFT), s(previous, 15.0, 5, Side.RIGHT),
            s(day, 11.0, 5, Side.LEFT), bestLeft, bestLeft.copy(order = 2), s(day, 15.0, 5, Side.RIGHT, order = 3),
        )
        val exercise = dl.copy(perSide = true)
        assertEquals(listOf(bestLeft), recordSets(exercise, day, history))
        assertEquals(emptyList(), recordSets(exercise, previous, history))
        assertEquals(emptyList(), recordSets(dl.copy(fields = listOf(GymField.DISTANCE)), day, history))
    }

    @Test
    fun repMaxes() {
        val rm = repMaxes(sets)
        assertEquals(listOf(1, 5), rm.map { it.reps })
        assertTrue(rm.first { it.reps == 1 }.beaten) // 120 × 5 beats 120 × 1
        assertFalse(rm.first { it.reps == 5 }.beaten)
    }

    @Test
    fun trendAndHistory() {
        val (a, b) = trend(listOf(1.0, 2.0, 3.0))!!
        assertEquals(1.0, a, 0.001)
        assertEquals(3.0, b, 0.001)
        assertEquals(listOf("2026-11-11", "2026-10-28", "2026-10-20"), historyDays(sets).map { it.first })
        val rest = metricSeries(GymMetric.REST, listOf(s("2026-01-01", 1.0, 1, rest = 100), s("2026-01-01", 1.0, 1, rest = 200)))
        assertEquals(150.0, rest.single().value, 0.001)
    }

    @Test
    fun gymOverview() {
        val weeks = gymDaysPerWeek(listOf("2026-11-16", "2026-11-17", "2026-11-04"), 3, java.time.LocalDate.parse("2026-11-18"))
        assertEquals(listOf(1, 0, 2), weeks.map { it.second })
        // records are real ones now: the heaviest weight
        val rec = recentRecords(listOf(dl), sets + s("2026-11-11", 125.0, 1, order = 1), "2026-10-25")
        assertEquals(listOf("2026-11-11"), rec.map { it.day })
        assertEquals(GymMetric.MAX_WEIGHT, rec.single().metric)
        assertEquals(listOf(ExerciseTraining(1, 5, 3, 21, null)), exerciseTraining(sets))
    }

    @Test
    fun trainingTotalsUseDistinctDatesAndKeepRepsAndTimeSeparate() {
        val left = s("2026-11-18", 25.0, 5, Side.LEFT)
        val right = left.copy(side = Side.RIGHT, reps = 4, variant = "half")
        val later = left.copy(day = "2026-11-19", reps = 3, timeSec = 10)
        val hang = s("2026-11-18", null, 0, t = 25).copy(exerciseId = 2)
        val unmeasured = s("2026-11-19", 20.0, null).copy(exerciseId = 3)
        val totals = exerciseTraining(listOf(left, right, later, hang, hang.copy(timeSec = 40), unmeasured))

        assertEquals(listOf(
            ExerciseTraining(1, 3, 2, 12, 10),
            ExerciseTraining(2, 2, 1, 0, 65),
            ExerciseTraining(3, 1, 1, null, null),
        ), totals)
        assertEquals(listOf(12L, 65L, null), totals.map { it.work })
        assertEquals(listOf(false, true, false), totals.map { it.timed })
    }

    @Test
    fun axisHasRoundNumbers() {
        assertEquals(listOf(25.0, 30.0, 35.0, 40.0, 45.0, 50.0), axisTicks(26.0, 46.0, 1.0))
        assertEquals(listOf(7.0, 8.0), axisTicks(7.0, 7.0, 1.0)) // all the same
        assertEquals(listOf(0.3, 0.4, 0.5), axisTicks(0.3, 0.5))
        assertEquals(listOf(-25.0, -20.0, -15.0, -10.0), axisTicks(-22.5, -10.0, 0.5))
        assertEquals(listOf(90.0, 120.0, 150.0), axisTicks(95.0, 150.0, time = true).filter { it % 30 == 0.0 })
        assertEquals(listOf(5000.0, 10000.0, 15000.0), axisTicks(5200.0, 14000.0).filter { it % 5000 == 0.0 })
        for (hi in 1..400) assert(axisTicks(0.0, hi * 7.3).size <= 6) { "$hi" }
    }

    @Test
    fun moreRepsAtTheHeaviestWeightIsARecord() {
        val ohp = Exercise(9, "Overhead Press", listOf(GymField.WEIGHT, GymField.REPS))
        fun x(id: Long, day: String, kg: Double, reps: Int, order: Int = 0, note: String = "") =
            GymSet(id = id, exerciseId = 9, day = day, order = order, weightKg = kg, reps = reps, note = note)
        val all = listOf(
            x(1, "2026-09-01", 35.0, 5), x(2, "2026-09-10", 40.0, 4),
            x(3, "2026-09-26", 30.0, 12), // many reps, fewer kilos
            x(4, "2026-11-13", 40.0, 4), // a tie
            x(5, "2026-11-20", 40.0, 8, note = "Warm-up"),
            x(6, "2026-11-28", 40.0, 3), x(7, "2026-11-28", 40.0, 5, order = 1), x(8, "2026-11-28", 40.0, 5, order = 2),
        )
        val days = all.map { it.day }.distinct()
        assertEquals(listOf(2L, 7L), days.flatMap { recordSets(ohp, it, all) }.map { it.id })
        assertEquals(mapOf(2L to "2026-11-28"), recordMarksOn("2026-09-10", all, listOf(ohp)))
        assertEquals(mapOf(7L to null), recordMarksOn("2026-11-28", all, listOf(ohp)))
        assertEquals(listOf(GymRecord(ohp, GymMetric.MAX_WEIGHT, "2026-11-28", 40.0, 5)), recentRecords(listOf(ohp), all, "2026-11-01"))
        // more kilos beat it, even for one rep
        assertEquals("2026-12-05", recordMarksOn("2026-11-28", all + x(9, "2026-12-05", 42.5, 1), listOf(ohp))[7L])
    }
}
