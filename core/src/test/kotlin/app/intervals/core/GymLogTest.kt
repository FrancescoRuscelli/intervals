package app.intervals.core

import kotlin.test.Test
import kotlin.test.assertEquals

class GymLogTest {
    private fun set(kg: Double) = GymSet(exerciseId = 1, day = "2026-11-17", order = 0, weightKg = kg, reps = 5)

    @Test
    fun startsFromTodayElseLastTime() {
        assertEquals(80.0, startValues(listOf(set(60.0), set(80.0)), listOf(set(40.0)))?.weightKg)
        assertEquals(40.0, startValues(emptyList(), listOf(set(40.0), set(90.0)))?.weightKg)
        assertEquals(null, startValues(emptyList(), emptyList()))
        // 2 sets done today: last time's 3rd is next
        assertEquals(30.0, startValues(listOf(set(20.0), set(25.0)), listOf(set(20.0), set(25.0), set(30.0), set(35.0)))?.weightKg)
    }

    @Test
    fun eachSideStartsFromItsOwnLastSet() {
        val l = set(45.0).copy(side = Side.LEFT); val r = set(50.0).copy(side = Side.RIGHT)
        assertEquals(45.0, startValues(listOf(l, r), emptyList(), Side.LEFT)?.weightKg)
        assertEquals(50.0, startValues(listOf(l, r), emptyList(), Side.RIGHT)?.weightKg)
        // today only R so far: L comes from last time's L
        assertEquals(40.0, startValues(listOf(r), listOf(set(40.0).copy(side = Side.LEFT), r), Side.LEFT)?.weightKg)
        // never done on that side: anything
        assertEquals(50.0, startValues(listOf(r), emptyList(), Side.LEFT)?.weightKg)
    }

    @Test
    fun eachVariantStartsFromItsOwnLastSet() {
        // 17 Nov: deep up to 80, normal 90, then back to deep
        val squat = Exercise(1, "Squat", listOf(GymField.WEIGHT, GymField.REPS), variants = listOf("deep", "half", "normal"))
        val old = set(70.0).copy(day = "2026-11-10", variant = "normal")
        val today = listOf(set(60.0).copy(order = 0, variant = "deep"), set(80.0).copy(order = 1, variant = "deep"), set(90.0).copy(order = 2, variant = "normal"))
        assertEquals(90.0, lastOfVariant(today + old, squat, "normal")?.weightKg)
        assertEquals(80.0, lastOfVariant(listOf(old) + today, squat, "deep")?.weightKg)
        assertEquals(null, lastOfVariant(today, squat, "half"))
        // no variant written = the first one
        assertEquals(40.0, lastOfVariant(listOf(set(40.0)), squat, "deep")?.weightKg)
    }

    @Test
    fun severalSetsChangeOnlyWhatWasChanged() {
        // Muscle Up: three sets logged with the black band were done with the red one
        val mu = Exercise(13, "Muscle Up", listOf(GymField.REPS), specs = listOf(BANDS_SPEC))
        val a = GymSet(id = 1, exerciseId = 13, day = "2026-11-20", order = 5, reps = 1, restSec = 90, note = "ok", specs = mapOf("Bands" to "black"))
        val sets = listOf(a, a.copy(id = 2, reps = 2, restSec = null, note = ""), a.copy(id = 3))
        val before = commonChoices(sets, mu)
        assertEquals(mapOf("Bands" to "black"), before.second)
        val after = applyChoices(sets, before, before.first to mapOf("Bands" to "red"))
        assertEquals(listOf("red", "red", "red"), after.map { it.specs["Bands"] })
        // everything else stays
        assertEquals(sets.map { it.copy(specs = mapOf("Bands" to "red")) }, after)
        // different bands: nothing shared, and an untouched choice keeps each set's own
        val mixed = listOf(a, a.copy(id = 4, specs = mapOf("Bands" to "purple")))
        val m = commonChoices(mixed, mu)
        assertEquals(emptyMap<String, String>(), m.second)
        assertEquals(mixed, applyChoices(mixed, m, m))
        // a variant picked for all
        val squat = Exercise(1, "Squat", listOf(GymField.WEIGHT, GymField.REPS), variants = listOf("deep", "normal"))
        val sq = listOf(set(70.0).copy(variant = "deep"), set(90.0).copy(variant = "normal"))
        val c = commonChoices(sq, squat)
        assertEquals(null, c.first)
        assertEquals(listOf("normal", "normal"), applyChoices(sq, c, "normal" to c.second).map { it.variant })
        assertEquals(listOf(70.0, 90.0), applyChoices(sq, c, "normal" to c.second).map { it.weightKg })
        // numbers: shared reps changed for all, different weights stay each set's own
        val n = commonNumbers(sq)
        assertEquals(null, n.weightKg)
        assertEquals(sq[0].reps, n.reps)
        val more = applyNumbers(sq, n, n.copy(reps = 8))
        assertEquals(listOf(8, 8), more.map { it.reps })
        assertEquals(listOf(70.0, 90.0), more.map { it.weightKg })
    }

    @Test
    fun sidesAlternateAndBothWritesTwo() {
        assertEquals(SideChoice.RIGHT, SideChoice.LEFT.afterSet())
        assertEquals(SideChoice.BOTH, SideChoice.BOTH.afterSet())
        assertEquals(listOf(Side.LEFT, Side.RIGHT), SideChoice.BOTH.sides())
        assertEquals(listOf<Side?>(null), (null as SideChoice?).sides())
    }

    @Test
    fun bandTapTogglesHoldAddsAndKeepsOrder() {
        // a "several" choice: tap = on / off, long press = one more; kept in the choices' order
        val b = BANDS_SPEC
        assertEquals("green+red", b.tap("red", "green"))
        assertEquals(null, b.tap("green", "green"))
        assertEquals("green+purple+purple+red", b.tap("green+purple+red", "purple", more = true))
        assertEquals("green", b.tap(null, "green", more = true))
        // a tap on ×2 takes it off entirely
        assertEquals("green+red", b.tap("green+purple+purple+red", "purple"))
        assertEquals("green+purple×2+red", b.text("green+purple+purple+red"))
    }

    @Test
    fun tagsToggleInTheNote() {
        assertEquals("Max", toggleTag("", "Max"))
        assertEquals("Failed · ring finger", toggleTag("ring finger", "Failed"))
        assertEquals("ring finger", toggleTag("Failed · ring finger", "Failed"))
    }

    @Test
    fun pickListHasEachExerciseOnceInItsSection() {
        fun ex(id: Long, name: String, side: Boolean = false) = Exercise(id, name, listOf(GymField.WEIGHT, GymField.REPS), perSide = side)
        val all = listOf(ex(1, "Squat"), ex(2, "Deadlift"), ex(3, "Block Pulls", true), ex(4, "Pinch", true), ex(5, "Bench"), ex(6, "Curl"))
        val legs = GymGroup(1, "Legs", listOf(GroupItem(1), GroupItem(2), GroupItem(6)))
        val workout = GymGroup(2, "Monday", listOf(GroupItem(5)), isTag = false)
        val used = mapOf(1L to "2026-11-19", 3L to "2026-11-17", 5L to "2026-10-01", 6L to "2026-11-10")
        val s = pickSections(all, setOf(1L), used, listOf(legs, workout), "2026-11-19")
        assertEquals(
            listOf("Done today" to listOf("Squat"), "Recent" to listOf("Block Pulls", "Curl"), "Legs" to listOf("Deadlift"),
                "Everything else A–Z" to listOf("Bench", "Pinch")),
            s.map { it.title to it.exercises.map(Exercise::name) },
        )
    }
}
