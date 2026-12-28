package app.notch

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

data class LoggedSet(val weight: Double?, val reps: Int)
data class Entry(val exercise: String, val sets: List<LoggedSet>)
data class Workout(val id: String, val start: LocalDateTime, val weekly: Boolean, val bodyweight: Double?, val entries: List<Entry>)
data class PlanLift(val name: String, val sets: Int, val minReps: Int, val maxReps: Int, val note: String = "")

/** One row on the workout screen. Text is kept as typed. Only sets with [done] are saved. */
data class DraftSet(var weight: String = "", var reps: String = "", var done: Boolean = false, var weightEdited: Boolean = false)
data class DraftItem(val name: String, val planned: Boolean, val sets: MutableList<DraftSet>)
data class Draft(val id: String, val start: LocalDateTime, val weekly: Boolean, var bodyweight: String, val items: MutableList<DraftItem>)

fun parseNumber(s: String): Double? = s.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0 }
fun showNumber(d: Double): String = java.math.BigDecimal(d).setScale(2, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()

object Logic {
    val defaultPlan = listOf(
        PlanLift("Back squat", 3, 6, 10),
        PlanLift("Romanian deadlift", 3, 6, 10),
        PlanLift("Lat pulldown", 3, 6, 12),
        PlanLift("Dumbbell incline chest press", 3, 6, 12),
        PlanLift("Cable row", 3, 8, 12),
        PlanLift("Dumbbell shoulder press", 2, 8, 12, "if time"),
    )
    const val EXTRA_SETS = 3
    private val idFormat = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")

    /** The most recent workout that has [exercise] in it, however long ago and whichever kind of workout it was. */
    fun last(history: List<Workout>, exercise: String): Pair<Workout, Entry>? =
        history.sortedByDescending { it.start }.firstNotNullOfOrNull { w ->
            w.entries.firstOrNull { it.exercise.equals(exercise, true) && it.sets.isNotEmpty() }?.let { w to it }
        }

    /** [count] sets filled from last time. If last time had fewer sets, its final set fills the rest. */
    fun prefill(history: List<Workout>, exercise: String, count: Int): MutableList<DraftSet> {
        val old = last(history, exercise)?.second?.sets
        return MutableList(count) { i ->
            val s = old?.let { it.getOrNull(i) ?: it.last() }
            DraftSet(s?.weight?.let(::showNumber) ?: "", s?.reps?.toString() ?: "")
        }
    }

    /** The weekly workout is always the plan's lifts at the plan's set counts, so extras and skipped lifts last time don't change it. */
    fun start(plan: List<PlanLift>, history: List<Workout>, weekly: Boolean, now: LocalDateTime): Draft {
        val items = if (weekly) plan.map { DraftItem(it.name, true, prefill(history, it.name, it.sets)) } else emptyList()
        return Draft(now.format(idFormat), now.truncatedTo(ChronoUnit.MINUTES), weekly, "", items.toMutableList())
    }

    /** Opens a saved workout again, with the plan's unlogged lifts back in grey. */
    fun reopen(w: Workout, plan: List<PlanLift>, history: List<Workout>): Draft {
        val before = history.filter { it.id != w.id && it.start <= w.start }
        fun logged(e: Entry) = e.sets.map { DraftSet(it.weight?.let(::showNumber) ?: "", it.reps.toString(), done = true) }
        val items = mutableListOf<DraftItem>()
        if (w.weekly) for (p in plan) {
            val sets = prefill(before, p.name, p.sets)
            w.entries.firstOrNull { it.exercise.equals(p.name, true) }?.let { e ->
                val done = logged(e)
                val rest = sets.drop(done.size)
                sets.clear(); sets.addAll(done); sets.addAll(rest)
            }
            items += DraftItem(p.name, true, sets)
        }
        for (e in w.entries) if (items.none { it.name.equals(e.exercise, true) }) items += DraftItem(e.exercise, false, logged(e).toMutableList())
        return Draft(w.id, w.start, w.weekly, w.bodyweight?.let(::showNumber) ?: "", items)
    }

    /** What Finish saves: ticked sets with reps. Null when there are none. */
    fun finish(d: Draft): Workout? {
        val entries = d.items.mapNotNull { item ->
            val sets = item.sets.filter { it.done }.mapNotNull { s -> s.reps.trim().toIntOrNull()?.takeIf { it > 0 }?.let { LoggedSet(parseNumber(s.weight), it) } }
            if (sets.isEmpty()) null else Entry(item.name, sets)
        }
        return if (entries.isEmpty()) null else Workout(d.id, d.start, d.weekly, parseNumber(d.bodyweight)?.takeIf { it > 0 }, entries)
    }

    /** Lifts where a new weight was typed but the set was never ticked: the one case where it's unclear if it was done. */
    fun unclear(d: Draft): List<String> = d.items.filter { i -> i.sets.any { !it.done && it.weightEdited && it.weight.isNotBlank() && it.reps.isNotBlank() } }.map { it.name }

    /** Estimated one-rep max (Epley) of the best set, so that extra reps at the same weight count as progress. */
    fun strength(e: Entry): Double? = e.sets.mapNotNull { s -> s.weight?.takeIf { it > 0 }?.let { if (s.reps == 1) it else it * (1 + s.reps / 30.0) } }.maxOrNull()

    fun showSets(sets: List<LoggedSet>): String {
        val groups = mutableListOf<Pair<Double?, MutableList<Int>>>()
        for (s in sets) if (groups.lastOrNull()?.first == s.weight && groups.isNotEmpty()) groups.last().second += s.reps else groups += s.weight to mutableListOf(s.reps)
        return groups.joinToString("; ") { (w, r) -> (if (w == null) "" else "${showNumber(w)} kg × ") + r.joinToString(", ") + if (w == null) " reps" else "" }
    }
}

/** The one data format: the phone's own copy and the Drive file are the same bytes. One row per set. */
object Csv {
    private val columns = listOf("workout_id", "date", "time", "workout", "bodyweight_kg", "exercise", "set", "weight_kg", "reps")

    fun write(workouts: List<Workout>): String = buildString {
        append(columns.joinToString(",")).append("\n")
        for (w in workouts.sortedBy { it.start }) for (e in w.entries) e.sets.forEachIndexed { i, s ->
            append(listOf(w.id, w.start.toLocalDate(), w.start.toLocalTime().truncatedTo(ChronoUnit.MINUTES), if (w.weekly) "Weekly" else "Other",
                w.bodyweight?.let(::showNumber) ?: "", e.exercise, i + 1, s.weight?.let(::showNumber) ?: "", s.reps).joinToString(",") { quote(it.toString()) }).append("\n")
        }
    }
    private fun quote(s: String) = if (s.any { it in ",\"\n\r" }) "\"" + s.replace("\"", "\"\"") + "\"" else s

    /** Throws if the text isn't a workout file, so that a wrong file is never treated as an empty history. */
    fun read(text: String): List<Workout> {
        val rows = rows(text.removePrefix("\uFEFF")).filter { r -> r.any { it.isNotBlank() } }
        if (rows.isEmpty()) return emptyList()
        val at = columns.map { c -> rows[0].indexOfFirst { it.trim() == c } }
        require(at.none { it < 0 }) { "This isn't a Notch file." }
        val out = LinkedHashMap<String, Workout>()
        rows.drop(1).forEachIndexed { n, r ->
            try {
                val (id, date, time, kind, body) = at.map { r[it].trim() }
                val (name, _, weight, reps) = at.drop(5).map { r[it].trim() }
                val w = out[id] ?: Workout(id, LocalDateTime.of(LocalDate.parse(date), LocalTime.parse(time)), kind == "Weekly", parseNumber(body), emptyList())
                val set = LoggedSet(parseNumber(weight), reps.toInt())
                val old = w.entries.firstOrNull { it.exercise == name }
                out[id] = w.copy(entries = if (old == null) w.entries + Entry(name, listOf(set)) else w.entries.map { if (it === old) old.copy(sets = old.sets + set) else it })
            } catch (e: Exception) { throw IllegalArgumentException("Row ${n + 2} of the file can't be read.", e) }
        }
        return out.values.toList()
    }

    private fun rows(t: String): List<List<String>> {
        val rows = mutableListOf<List<String>>(); var row = mutableListOf<String>(); val cell = StringBuilder(); var quoted = false; var i = 0
        while (i < t.length) {
            val c = t[i]
            when {
                quoted && c == '"' && t.getOrNull(i + 1) == '"' -> { cell.append('"'); i++ }
                c == '"' -> quoted = !quoted
                !quoted && c == ',' -> { row += cell.toString(); cell.clear() }
                !quoted && c == '\n' -> { row += cell.toString(); cell.clear(); rows += row; row = mutableListOf() }
                !quoted && c == '\r' -> {}
                else -> cell.append(c)
            }
            i++
        }
        if (cell.isNotEmpty() || row.isNotEmpty()) { row += cell.toString(); rows += row }
        return rows
    }
}
