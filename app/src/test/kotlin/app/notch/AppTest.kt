package app.notch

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
    private fun tick(label: String) { views().first { it.contentDescription?.startsWith(label) == true }.performClick() }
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
        launch(); shot("home-first"); tap("Start workout")
        box("Back squat set 1 weight").setText("60")
        assertEquals("60", box("Back squat set 3 weight").text.toString())
        assertFalse(store.loadDraft()!!.items[0].sets[0].done)
        box("Back squat set 1 reps").setText("8")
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
        history(2); launch(); tap("Start workout"); tick("Back squat set 1"); tap("Add exercise")
        val search = views().filterIsInstance<EditText>().single()
        search.setText("face pull"); shot("search"); search.setText("zercher thing"); tap("Add “Zercher thing” as a new exercise")
        box("Zercher thing set 1 weight").setText("30"); box("Zercher thing set 1 reps").setText("10"); tap("Finish workout")
        assertEquals(listOf("Back squat", "Zercher thing"), store.workouts.last().entries.map { it.exercise })
        tap("Start workout"); assertEquals(Logic.defaultPlan.map { it.name }, store.loadDraft()!!.items.map { it.name })
        assertEquals("12", store.loadDraft()!!.items[5].sets[0].weight)
    }

    @Test fun `every screen draws`() {
        history(14); launch(); shot("home"); tap("Start workout"); tick("Back squat set 1"); tick("Back squat set 2"); shot("workout")
        for (t in listOf("History", "Progress", "Setup")) { tap(t); shot(t.lowercase()) }
    }
    @Test @Config(qualifiers = "w400dp-h860dp-night-xhdpi") fun `every screen draws at night`() {
        history(6); launch(); tap("Start workout"); tick("Back squat set 1"); shot("workout-night"); tap("Progress"); shot("progress-night")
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
