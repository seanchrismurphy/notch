package app.notch

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDateTime

class LogicTest {
    private val t = LocalDateTime.of(2027, 1, 4, 17, 0)
    private val plan = Logic.defaultPlan
    private fun w(week: Long, weekly: Boolean = true, vararg e: Entry) = Workout("w$week$weekly", t.plusWeeks(week), weekly, null, e.toList())
    private fun sets(kg: Double?, vararg reps: Int) = reps.map { LoggedSet(kg, it) }

    @Test fun `first workout has the plan with blanks`() {
        val d = Logic.start(plan, emptyList(), true, t)
        assertEquals(listOf(3, 3, 3, 3, 3, 2), d.items.map { it.sets.size })
        assertTrue(d.items.all { i -> i.sets.all { it.weight == "" && it.reps == "" && !it.done } })
        assertNull(Logic.finish(d, t))
    }
    @Test fun `a skipped lift keeps its older numbers, extras are left out, and set counts stay as planned`() {
        val h = listOf(
            w(0, true, Entry("Back squat", sets(60.0, 8, 8, 8)), Entry("Cable row", sets(45.0, 12, 11, 10))),
            w(1, true, Entry("Back squat", listOf(LoggedSet(62.5, 8), LoggedSet(60.0, 9))), Entry("Face Pull", sets(20.0, 15))),
            w(2, false, Entry("Lat pulldown", sets(50.0, 10, 10, 10, 10, 9))))
        val d = Logic.start(plan, h, true, t.plusWeeks(3))
        assertEquals(plan.map { it.name }, d.items.map { it.name })
        assertEquals(listOf("62.5" to "8", "60" to "9", "60" to "9"), d.items[0].sets.map { it.weight to it.reps })
        assertEquals(listOf("12", "11", "10"), d.items[4].sets.map { it.reps })
        assertEquals(3, d.items[2].sets.size)
        assertTrue(d.items.all { i -> i.sets.none { it.done } })
    }
    @Test fun `finish saves only ticked sets and reopening brings the rest back`() {
        val h = listOf(w(0, true, Entry("Back squat", sets(60.0, 8, 8, 8)), Entry("Cable row", sets(45.0, 12))))
        val d = Logic.start(plan, h, true, t.plusWeeks(1))
        d.items[0].sets[0].apply { weight = "62,5"; done = true }
        d.items[1].sets[0].apply { weight = "70"; reps = "8"; weightEdited = true }
        d.bodyweight = "80.4"
        val saved = Logic.finish(d, t.plusWeeks(1).plusMinutes(62))!!
        assertEquals(listOf(Entry("Back squat", listOf(LoggedSet(62.5, 8)))), saved.entries)
        assertEquals("Back squat: 60 kg × 8, 8\nRomanian deadlift: 70 kg × 8", Logic.showUnticked(d))
        assertEquals(62, saved.minutes)
        val again = Logic.reopen(saved, plan, h + saved)
        assertEquals(6, again.items.size)
        assertEquals(listOf(true, false, false), again.items[0].sets.map { it.done })
        assertEquals("45", again.items[4].sets[0].weight)
        assertEquals(saved, Logic.finish(again, t.plusYears(1)))
    }
    @Test fun `other workouts don't change the weekly weights, unless the lift is new to it`() {
        val h = listOf(w(0, true, Entry("Back squat", sets(80.0, 8))), w(1, false, Entry("Back squat", sets(40.0, 15)), Entry("Cable row", sets(45.0, 12))))
        val d = Logic.start(plan, h, true, t.plusWeeks(2))
        assertEquals("80", d.items[0].sets[0].weight); assertEquals("45", d.items[4].sets[0].weight)
        assertEquals("40", Logic.prefill(h, "Back squat", 3, false).sets[0].weight)
    }
    @Test fun `unticked sets are listed only if something was done or typed there`() {
        val d = Logic.start(plan, listOf(w(0, true, Entry("Back squat", sets(60.0, 8)), Entry("Cable row", sets(45.0, 12)))), true, t)
        assertEquals("", Logic.showUnticked(d))
        d.items += DraftItem("Pullups", false, mutableListOf(DraftSet(reps = "8", repsEdited = true), DraftSet()))
        assertEquals("Pullups: 8 reps", Logic.showUnticked(d))
        d.items[0].sets[0].apply { done = true; reps = "" }; assertEquals(listOf("Back squat"), Logic.noReps(d))
    }
    @Test fun `changing the date stops the clock only when it has to`() {
        fun d() = Logic.start(plan, emptyList(), true, t).apply { started = true }
        assertTrue(d().also { Logic.move(it, t.minusMinutes(20), t) }.running)
        assertFalse(d().also { Logic.move(it, t.minusDays(1), t) }.running)
    }
    @Test fun `files from before notes and lengths still open`() {
        val old = "workout_id,date,time,workout,bodyweight_kg,exercise,set,weight_kg,reps\na,2027-01-04,17:00,Weekly,,Back squat,1,60,8\n"
        assertEquals(listOf(Workout("a", t, true, null, listOf(Entry("Back squat", sets(60.0, 8))))), Csv.read(old))
    }
    @Test fun `csv survives a round trip and refuses other files`() {
        val h = listOf(w(0, true, Entry("Back squat", sets(62.5, 8, 7), "Belt on, \"slow\"")).copy(bodyweight = 80.4, minutes = 55), w(0, false, Entry("Pull-up, \"wide\"", sets(null, 6))))
        assertEquals(h.toSet(), Csv.read(Csv.write(h)).toSet())
        assertEquals(h.toSet(), Csv.read("\uFEFF" + Csv.write(h).replace("\n", "\r\n")).toSet())
        assertTrue(Csv.read("").isEmpty())
        assertThrows(IllegalArgumentException::class.java) { Csv.read("name,age\nA,3\n") }
        assertThrows(IllegalArgumentException::class.java) { Csv.read(Csv.write(h) + "x,not a date,,,,,,,\n") }
    }
    @Test fun `strength and text`() {
        assertEquals(76.0, Logic.strength(Entry("x", sets(60.0, 8, 6)))!!, 0.01)
        assertNull(Logic.strength(Entry("x", sets(null, 8))))
        assertEquals("62.5 kg × 8; 60 kg × 9, 8", Logic.showSets(sets(62.5, 8) + sets(60.0, 9, 8)))
        assertEquals("6, 5 reps", Logic.showSets(sets(null, 6, 5)))
    }
}
