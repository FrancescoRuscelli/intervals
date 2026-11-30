package app.intervals.core

import java.time.LocalDate
import java.time.ZoneId

/** Something done on a day, as the Journal search reads it: one gym set, one session, or just the day's note. [text] is lower case. */
data class JournalItem(val day: LocalDate, val text: String)

/** The words of a Journal search; every one of them must be found. */
fun searchWords(query: String): List<String> = query.lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }

/**
 * What the Journal search looks into (mockup intervals-journal-search-tags.html, D): for a set its exercise, the exercise's
 * category tags and the set's note (the quick tags are in it); for a session its workout, the workout's tags as they are now
 * ([workoutTags], by workout id), its note and "stopped" when it was. The day's note counts for everything done that day.
 */
fun journalItems(
    sets: List<GymSet>, sessions: List<Session>, exercises: List<Exercise>, groups: List<GymGroup>,
    workoutTags: Map<Long, Set<String>>, dayNotes: Map<String, String>, zone: ZoneId,
): List<JournalItem> {
    val names = exercises.associate { it.id to it.name }
    val tags = groups.filter { it.isTag }.flatMap { g -> g.items.map { it.exerciseId to g.name } }.groupBy({ it.first }, { it.second })
    fun item(day: LocalDate, parts: List<String>) =
        JournalItem(day, (parts + dayNotes[day.toString()].orEmpty()).filter { it.isNotBlank() }.joinToString("\n").lowercase())
    return buildSet {
        sets.groupBy { it.day }.forEach { (d, daySets) ->
            val day = LocalDate.parse(d)
            daySets.forEach { add(item(day, listOf(names[it.exerciseId].orEmpty()) + tags[it.exerciseId].orEmpty() + it.note)) }
        }
        sessions.forEach { s ->
            add(item(s.day(zone), listOf(s.workoutName) + workoutTags[s.workoutId].orEmpty() + s.note + if (s.completed) "" else "stopped"))
        }
        dayNotes.keys.forEach { add(item(LocalDate.parse(it), emptyList())) }
    }.toList()
}

/** The days with one item where all the words of [query] are; null when the query is blank. */
fun findDays(query: String, items: List<JournalItem>): Set<LocalDate>? {
    val words = searchWords(query).ifEmpty { return null }
    return items.filter { i -> words.all { it in i.text } }.map { it.day }.toSet()
}
