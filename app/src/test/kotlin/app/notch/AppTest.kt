package app.notch

import android.app.AlertDialog
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowAlertDialog
import org.robolectric.shadows.ShadowLooper
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.LocalDateTime

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w400dp-h860dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AppTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private lateinit var store: Store
    private lateinit var a: ActivityController<MainActivity>
    private val out = File("build/screens").apply { mkdirs() }

    @Before fun open() { fresh() }
    /** As if the app had been closed and opened again. */
    private fun fresh() { Store::class.java.getDeclaredField("one").apply { isAccessible = true }.set(null, null); store = Store.get(app) }
    private fun launch() { a = Robolectric.buildActivity(MainActivity::class.java).setup(); ShadowLooper.idleMainLooper() }

    private fun views(v: View = a.get().window.decorView): List<View> = listOf(v) + if (v is ViewGroup) (0 until v.childCount).flatMap { views(v.getChildAt(it)) } else emptyList()
    private fun has(s: String) = views().any { it is TextView && it.text.contains(s) }
    private fun tap(s: String, n: Int = 0) { views().filter { it is TextView && it !is EditText && it.text.toString() == s && it.isClickable }[n].performClick(); ShadowLooper.idleMainLooper() }
    private fun box(label: String) = views().first { it is EditText && it.tooltipText == label } as EditText
    private fun tick(label: String) { views().first { it.contentDescription?.startsWith(label) == true }.performClick(); ShadowLooper.idleMainLooper() }
    private fun shot(name: String) {
        val v = (a.get().findViewById<ViewGroup>(android.R.id.content)).getChildAt(0)
        val w = v.width; val h = views(v).filterIsInstance<android.widget.ScrollView>().first().getChildAt(0).let { u -> u.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), 0); u.measuredHeight } + 130
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(maxOf(h, 1720), View.MeasureSpec.EXACTLY)); v.layout(0, 0, w, v.measuredHeight)
        val b = Bitmap.createBitmap(w, v.height, Bitmap.Config.ARGB_8888); v.draw(Canvas(b))
        File(out, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
    private fun history(weeks: Int) {
        val start = LocalDateTime.now().minusWeeks(weeks.toLong())
        val base = mapOf("Back squat" to 60.0, "Romanian deadlift" to 70.0, "Lat pulldown" to 45.0, "Dumbbell incline chest press" to 18.0, "Cable row" to 45.0, "Dumbbell shoulder press" to 12.0)
        for (i in 0 until weeks) store.save(Workout("h$i", start.plusWeeks(i.toLong()), true, 84 - i * .5, Logic.defaultPlan.filter { !(i == weeks - 1 && it.sets == 2) }.map { p ->
            Entry(p.name, List(p.sets) { s -> LoggedSet(base.getValue(p.name) + (i / 3) * 2.5, 8 + i % 3 - s.coerceAtMost(1)) }) }))
    }

    @Test fun `a first workout from start to finish`() {
        launch(); shot("home-first"); tap("Open weekly workout")
        box("Back squat set 1 weight").setText("60")
        assertEquals("60", box("Back squat set 3 weight").text.toString())
        assertFalse(store.loadDraft()!!.items[0].sets[0].done)
        box("Back squat set 1 reps").setText("8")
        assertFalse(store.loadDraft()!!.items[0].sets[0].done); assertFalse(store.loadDraft()!!.started); shot("not-started")
        tap("Start workout"); assertTrue(store.loadDraft()!!.started); tick("Back squat set 1")
        assertTrue(store.loadDraft()!!.items[0].sets[0].done)
        // Closing the app part way through loses nothing.
        a.pause().stop().destroy(); fresh(); launch()
        assertEquals("8", box("Back squat set 1 reps").text.toString())
        tap("Add set"); assertEquals(4, store.loadDraft()!!.items[0].sets.size)
        tap("Remove set"); assertEquals(3, store.loadDraft()!!.items[0].sets.size)
        assertTrue(store.loadDraft()!!.items[0].sets[0].done)
        tap("Finish workout")
        // Set 1's weight is ticked, the others only followed along, so nothing is unclear.
        assertEquals(listOf(Entry("Back squat", listOf(LoggedSet(60.0, 8)))), store.workouts.single().entries)
        assertTrue(has("Left blank: Romanian deadlift")); shot("saved"); assertNull(store.loadDraft())
        tap("Edit this workout"); tick("Back squat set 1"); assertFalse(store.loadDraft()!!.items[0].sets[0].done)
        tap("Finish workout"); assertEquals(1, store.workouts.size)
    }

    @Test fun `extras can be added and leave alone the next weekly workout`() {
        history(2); launch(); tap("Open weekly workout"); tick("Back squat set 1"); tap("Add exercise")
        val search = views().filterIsInstance<EditText>().single()
        search.setText("face pull"); shot("search"); search.setText("zercher thing"); tap("Add “Zercher thing” as a new exercise")
        box("Zercher thing set 1 weight").setText("30"); box("Zercher thing set 1 reps").setText("10"); tick("Zercher thing set 1"); tap("Finish workout"); dialog(AlertDialog.BUTTON_NEGATIVE)
        assertEquals(listOf("Back squat", "Zercher thing"), store.workouts.last().entries.map { it.exercise })
        tap("Open weekly workout"); assertEquals(Logic.defaultPlan.map { it.name }, store.loadDraft()!!.items.map { it.name })
        assertEquals("12", store.loadDraft()!!.items[5].sets[0].weight)
    }

    private fun dialog(which: Int) { (ShadowAlertDialog.getLatestDialog() as AlertDialog).getButton(which).performClick(); ShadowLooper.idleMainLooper() }
    private fun add(name: String) { tap("Add exercise"); views().filterIsInstance<EditText>().single().setText(name); (views().first { it is TextView && it !is EditText && it.text.toString() == name }.parent as View).performClick(); ShadowLooper.idleMainLooper() }
    private fun type(label: String, s: String) { val b = box(label); for (i in 1..s.length) b.setText(s.take(i)) }

    @Test fun `finish asks about pull-ups that were typed but not ticked`() {
        launch(); tap("Open weekly workout"); tap("Start workout"); add("Pullups"); for (i in 1..3) type("Pullups set $i reps", "8")
        tap("Finish workout"); assertTrue(store.workouts.isEmpty()); dialog(AlertDialog.BUTTON_POSITIVE)
        assertEquals(listOf(Entry("Pullups", List(3) { LoggedSet(null, 8) })), store.workouts.single().entries)
        tap("Progress"); assertTrue(has("8 reps"))
    }
    @Test fun `typing a weight doesn't pick up another set on the way`() {
        store.save(Workout("x", LocalDateTime.now().minusDays(7), true, null, listOf(Entry("Back squat", listOf(LoggedSet(24.0, 8), LoggedSet(22.0, 8), LoggedSet(24.0, 8))))))
        launch(); tap("Open weekly workout"); type("Back squat set 1 weight", "22.5")
        assertEquals(listOf("22.5", "22", "22.5"), store.loadDraft()!!.items[0].sets.map { it.weight })
    }
    @Test fun `ticking starts the clock and the rest timer, and keeps the screen on`() {
        history(2); launch(); tap("Open weekly workout"); tick("Back squat set 1"); ShadowLooper.idleMainLooper()
        assertTrue(store.loadDraft()!!.running); assertTrue(store.restEnd > System.currentTimeMillis() + 110_000); assertTrue(has("2:00") || has("1:5")); shot("rest")
        assertTrue(a.get().window.attributes.flags and android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON != 0)
        val alarm = shadowOf(app.getSystemService(android.app.AlarmManager::class.java)).scheduledAlarms.single(); assertEquals(store.restEnd, alarm.triggerAtMs)
        Timers.restOver(app); assertTrue(shadowOf(app.getSystemService(android.os.VibratorManager::class.java).defaultVibrator).isVibrating)
        tap("+30"); assertTrue(store.restEnd > System.currentTimeMillis() + 140_000)
        tap("Skip"); assertEquals(0L, store.restEnd); assertFalse(has("Skip"))
        shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS); tick("Back squat set 2"); a.pause(); Timers.restOver(app)
        assertEquals(1, shadowOf(app.getSystemService(android.app.NotificationManager::class.java)).size())
        a.resume(); assertEquals(0, shadowOf(app.getSystemService(android.app.NotificationManager::class.java)).size())
    }
    private fun timers(name: String) {
        history(2); launch(); tap("Open weekly workout"); tick("Back squat set 1"); a.pause()
        store.loadDraft()!!.let { it.start = it.start.minusMinutes(62); store.saveDraft(it) }; launch(); shot(name)
        fun middle(v: TextView): Float { val at = IntArray(2); v.getLocationInWindow(at); return at[1] + v.totalPaddingTop + v.layout.height / 2f }
        val time = views().filterIsInstance<TextView>().first { it.text.toString() == "2:00" || it.text.startsWith("1:5") }
        for (b in listOf("−30", "+30", "Skip")) assertEquals(b, middle(time), middle(views().filterIsInstance<TextView>().first { it.text.toString() == b }), 2f)
        store.restEnd = System.currentTimeMillis() - 1000; a.pause(); launch(); shot("$name-over")
        // Nothing is squeezed out at the S24's width, even past an hour.
        for (t in views().filterIsInstance<TextView>().filter { it.text.startsWith("1:0") || it.text == "Over" }) assertTrue(t.layout.getLineWidth(0) <= t.width)
    }
    @Test @Config(qualifiers = "w360dp-h780dp-xhdpi") fun `timers fit their boxes`() = timers("timers")
    @Test @Config(qualifiers = "w360dp-h780dp-night-xhdpi") fun `timers fit their boxes at night`() = timers("timers-night")
    private fun leave(tickOne: Boolean) {
        launch(); tap("Open weekly workout"); tap("Start workout"); type("Back squat set 1 weight", "60"); type("Back squat set 1 reps", "8"); type("Back squat set 2 reps", "7")
        if (tickOne) tick("Back squat set 1")
        a.pause()
        val d = store.loadDraft()!!; d.start = d.start.minusDays(2); d.lastTick = d.lastTick?.minusDays(2)?.plusMinutes(40); store.saveDraft(d)
        store.activeAt = System.currentTimeMillis() - Timers.IDLE + 60_000
    }
    @Test fun `a forgotten workout closes after six hours and saves to the day it started`() {
        leave(true); assertFalse(Timers.closeIfIdle(app))
        val alarm = shadowOf(app.getSystemService(android.app.AlarmManager::class.java)).scheduledAlarms; assertTrue(alarm.isNotEmpty())
        store.activeAt -= 120_000; Timers.receive(app, "app.notch.CLOSE")
        val w = store.workouts.single(); assertEquals(java.time.LocalDate.now().minusDays(2), w.start.toLocalDate()); assertEquals(40, w.minutes)
        a.resume(); ShadowLooper.idleMainLooper(); assertTrue(has("Workout closed after 6 hours")); assertTrue(has("Back squat: 60 kg × 7")); shot("closed")
        tap("Open it again"); assertEquals("7", box("Back squat set 2 reps").text.toString()); tick("Back squat set 2"); tap("Finish workout")
        assertEquals(2, store.workouts.single().entries[0].sets.size); assertEquals(40, store.workouts.single().minutes); assertNull(store.closed)
    }
    @Test fun `a forgotten workout with nothing ticked isn't lost`() {
        leave(false); store.activeAt -= 120_000; a.destroy(); fresh(); launch()
        assertTrue(store.workouts.isEmpty()); assertTrue(has("Nothing was ticked")); tap("Open it again"); assertEquals("8", box("Back squat set 1 reps").text.toString())
    }
    @Test fun `notes are saved and come back next time`() {
        history(1); launch(); tap("Open weekly workout"); tap("Add note"); box("Back squat note").setText("Rack at 12"); tick("Back squat set 1"); tick("Back squat set 2"); tick("Back squat set 3"); shot("note"); tap("Finish workout")
        assertEquals("Rack at 12", store.workouts.last().entries[0].note); fresh(); assertEquals("Rack at 12", store.workouts.last().entries[0].note)
        tap("Open weekly workout"); assertEquals("Rack at 12", box("Back squat note").text.toString())
    }
    @Test fun `turning the phone keeps the place, and backing out leaves nothing open`() {
        launch(); tap("Open weekly workout"); val s = views().filterIsInstance<android.widget.ScrollView>().first(); s.scrollTo(0, 900)
        a.recreate(); ShadowLooper.idleMainLooper(); assertEquals(900, views().filterIsInstance<android.widget.ScrollView>().first().scrollY)
        tap("Discard workout"); dialog(AlertDialog.BUTTON_POSITIVE); tap("Open a different workout"); assertNotNull(store.loadDraft()); tap("Workout"); assertNull(store.loadDraft()); assertTrue(has("Open weekly workout"))
    }

    @Test fun `every screen draws`() {
        history(14); launch(); shot("home"); tap("Open weekly workout"); tick("Back squat set 1"); tick("Back squat set 2"); shot("workout")
        for (t in listOf("History", "Progress", "Setup")) { tap(t); shot(t.lowercase()) }
    }
    @Test @Config(qualifiers = "w400dp-h860dp-night-xhdpi") fun `every screen draws at night`() {
        history(6); launch(); tap("Open weekly workout"); tick("Back squat set 1"); shot("workout-night"); tap("Progress"); shot("progress-night")
    }

    @Test fun `every plan lift is in the library once`() {
        val lib = Library(app)
        for (p in Logic.defaultPlan) assertEquals(p.name, 1, lib.all.count { it.name == p.name })
        assertEquals("Back squat", lib.search("barbell squat", emptyList()).first { it.otherName == "Barbell Squat" }.name)
        assertEquals("My lift", lib.search("my li", listOf("My lift")).single().name)
    }

    private val uri = Uri.parse("content://com.google.android.apps.docs.storage/document/1")
    private var remote = ByteArray(0)
    private fun drive(existing: String = "") {
        remote = existing.toByteArray()
        val r = shadowOf(app.contentResolver)
        r.registerInputStreamSupplier(uri) { ByteArrayInputStream(remote) }
        r.registerOutputStreamSupplier(uri) { object : ByteArrayOutputStream() { override fun close() { remote = toByteArray() } } }
    }
    @Test fun `drive gets an exact copy and recovers after a failure`() {
        history(2); drive()
        Drive.link(app, uri, false); assertTrue(Drive.push(app)); assertEquals(store.csv(), String(remote)); assertFalse(store.unsaved)
        shadowOf(app.contentResolver).registerOutputStreamSupplier(uri) { throw java.io.FileNotFoundException("offline") }
        store.delete("h0"); assertFalse(Drive.push(app)); assertTrue(store.unsaved); assertNotNull(store.driveError)
        drive(); assertTrue(Drive.push(app)); assertEquals(1, Csv.read(String(remote)).size); assertNull(store.driveError)
    }
    @Test fun `an existing file is merged, and a wrong one is left alone`() {
        history(2)
        val old = Workout("old", LocalDateTime.of(2026, 1, 1, 9, 0), true, null, listOf(Entry("Back squat", listOf(LoggedSet(50.0, 5)))))
        drive(Csv.write(listOf(old))); assertEquals(1, Drive.link(app, uri, true)); assertTrue(Drive.push(app)); assertEquals(3, Csv.read(String(remote)).size)
        store.driveUri = null; drive("shopping,list\neggs,12\n")
        assertThrows(IllegalArgumentException::class.java) { Drive.link(app, uri, true) }
        assertNull(store.driveUri); assertEquals("shopping,list\neggs,12\n", String(remote))
    }
}
