package app.intervals.core

import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals

class JournalSearchTest {
    private val zone = ZoneId.of("Europe/Rome")
    private fun set(ex: Long, day: String, order: Int, note: String = "") = GymSet(exerciseId = ex, day = day, order = order, reps = 5, note = note)
    private fun session(name: String, day: String, done: Boolean = true, id: Long? = null, note: String = "") = Session(
        workoutId = id, workoutName = name, startedAt = LocalDate.parse(day).atTime(18, 0).atZone(zone).toInstant().toEpochMilli(),
        durationSec = 60, roundsDone = 1, roundsTotal = 2, completed = done, note = note,
    )

    private val exercises = listOf(Exercise(1, "Barbell Squat", listOf(GymField.REPS)), Exercise(2, "Dips", listOf(GymField.REPS)))
    private val groups = listOf(
        GymGroup(1, "Legs", listOf(GroupItem(1))),
        GymGroup(2, "Monday", listOf(GroupItem(2)), isTag = false),
    )
    private val items = journalItems(
        sets = listOf(
            set(1, "2026-11-02", 0, "Failed · too deep"), set(2, "2026-11-02", 1),
            set(1, "2026-11-09", 0), set(2, "2026-11-09", 1, "Failed"), // Legs and a Failed, but not on the same set
        ),
        sessions = listOf(session("Max hangs", "2026-11-03", done = false, id = 7), session("Core", "2026-11-04", note = "dita FREDDE")),
        exercises, groups, workoutTags = mapOf(7L to setOf("Hangboard")),
        dayNotes = mapOf("2026-11-09" to "mani fredde", "2026-11-20" to "riposo"), zone,
    )

    private fun found(q: String) = findDays(q, items)?.map { it.dayOfMonth }?.sorted()

    @Test
    fun blankFindsNothing() = assertEquals(null, found("  "))

    @Test
    fun namesTagsAndNotes() {
        assertEquals(listOf(2, 9), found("SQUAT"))
        assertEquals(listOf(2, 9), found("leg"))
        assertEquals(listOf(), found("monday")) // a workout group is not a tag
        assertEquals(listOf(3), found("hangboard"))
        assertEquals(listOf(3), found("stopped"))
        assertEquals(listOf(4, 9), found("fredde"))
        assertEquals(listOf(20), found("riposo"))
    }

    @Test
    fun allWordsOnOneItem() {
        assertEquals(listOf(2), found("legs failed"))
        assertEquals(listOf(2), found(" deep  barbell "))
        assertEquals(listOf(9), found("legs fredde")) // the day's note counts for the whole day
        assertEquals(listOf(), found("core stopped"))
    }
}
