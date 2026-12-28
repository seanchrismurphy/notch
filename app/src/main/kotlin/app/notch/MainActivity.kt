package app.notch

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

class MainActivity : Activity() {
    private lateinit var store: Store
    private val library by lazy { Library(this) }
    private lateinit var root: LinearLayout
    private lateinit var body: LinearLayout
    private lateinit var tabs: LinearLayout
    private lateinit var scroll: ScrollView
    /** Stays above the tabs while a workout is open: the Start button, then the clock and the rest timer. */
    private lateinit var bar: LinearLayout
    private var clock: TextView? = null
    private var rest: TextView? = null
    private val ticker = Handler(Looper.getMainLooper())
    private var tab = 0
    private var draft: Draft? = null
    private var justFinished: String? = null
    /** Set while the exercise search is open: what to do with the choice. */
    private var picking: ((String) -> Unit)? = null

    private val dark get() = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
    private fun c(light: String, night: String) = Color.parseColor(if (dark) night else light)
    private val bg get() = c("#F3F4F7", "#101217")
    private val card get() = c("#FFFFFF", "#1B1E26")
    private val field get() = c("#ECEEF4", "#282C37")
    private val ink get() = c("#171A21", "#EEF0F5")
    private val soft get() = c("#596070", "#A5ACBC")
    /** Last time's numbers, before you confirm them. */
    private val ghost get() = c("#757C8C", "#8A92A4")
    private val accent get() = c("#2F4BC7", "#8FA5FF")
    private val onAccent get() = c("#FFFFFF", "#10152B")
    private val bad get() = c("#B3261E", "#FFB4AB")
    private fun px(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        store = Store.get(this)
        draft = store.loadDraft()
        tab = b?.getInt("tab") ?: 0
        root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(bg); isFocusableInTouchMode = true }
        tabs = LinearLayout(this).apply { setPadding(px(8), px(6), px(8), px(6)); setBackgroundColor(card) }
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(px(16), px(12), px(16), px(32)) }
        scroll = ScrollView(this).apply { addView(body); isFillViewport = true }
        bar = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(px(16), px(8), px(8), px(4)); setBackgroundColor(card) }
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f)); root.addView(bar); root.addView(tabs)
        root.setOnApplyWindowInsetsListener { v, i ->
            val s = i.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.ime() or WindowInsets.Type.displayCutout())
            v.setPadding(s.left, s.top, s.right, s.bottom)
            tabs.visibility = if (i.isVisible(WindowInsets.Type.ime())) View.GONE else View.VISIBLE
            WindowInsets.CONSUMED
        }
        setContentView(root)
        val lightBars = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
        window.insetsController?.setSystemBarsAppearance(if (dark) 0 else lightBars, lightBars)
        onBackInvokedDispatcher.registerOnBackInvokedCallback(0) {
            when { picking != null -> { picking = null; dropEmpty(); draw() }; tab != 0 -> { tab = 0; draw() }; else -> finish() }
        }
        draw(b?.getInt("scroll") ?: 0)
        if (store.unsaved && store.driveUri != null) Drive.sync(this) { refreshSoon() }
    }
    override fun onSaveInstanceState(o: Bundle) { super.onSaveInstanceState(o); o.putInt("tab", tab); o.putInt("scroll", scroll.scrollY) }

    override fun onResume() {
        super.onResume()
        Timers.onScreen = true; Timers.clearNotice(this)
        Timers.closeIfIdle(this)
        // It may also have closed while the app was in the background.
        if (draft != null && !store.hasDraft) { draft = null; picking = null; draw() }
        everySecond()
    }
    override fun onPause() {
        super.onPause()
        Timers.onScreen = false; ticker.removeCallbacksAndMessages(null)
        if (draft != null) Timers.closeLater(this)
    }
    override fun onUserInteraction() {
        super.onUserInteraction()
        val now = System.currentTimeMillis()
        if (draft != null && now - store.activeAt in 10_000 until Timers.IDLE) store.activeAt = now
    }
    private fun everySecond() {
        if (draft != null && Timers.closeIfIdle(this)) { draft = null; picking = null; draw(); if (store.unsaved && store.driveUri != null) Drive.sync(this) { refreshSoon() } }
        paintBar()
        ticker.postDelayed({ everySecond() }, 1000 - System.currentTimeMillis() % 1000)
    }

    private fun refreshSoon() = runOnUiThread { if (!isDestroyed && picking == null && !(tab == 0 && draft != null)) draw(true) }

    private fun draw(keepPlace: Boolean) = draw(if (keepPlace) scroll.scrollY else 0)
    private fun draw(y: Int = 0) {
        hideKeyboard(); tabs.removeAllViews(); body.removeAllViews()
        listOf("Workout", "History", "Progress", "Setup").forEachIndexed { i, t ->
            val on = i == tab
            tabs.addView(text(t, 14, if (on) accent else soft, on).apply {
                gravity = Gravity.CENTER; isSelected = on; background = ripple(Color.TRANSPARENT); tap { picking = null; dropEmpty(); tab = i; draw() }
            }, LinearLayout.LayoutParams(0, px(48), 1f))
        }
        val d = draft
        when { picking != null -> picker(); tab == 0 && d != null -> workout(d); tab == 0 -> home(); tab == 1 -> history(); tab == 2 -> progress(); else -> setup() }
        drawBar()
        scroll.post { scroll.scrollTo(0, y) }
    }

    // --- Clock and rest timer ---
    private fun drawBar() {
        bar.removeAllViews(); clock = null; rest = null
        val d = draft
        bar.visibility = if (d == null || d.fixed || picking != null) View.GONE else View.VISIBLE
        if (d == null || d.fixed) return
        if (!d.started) { bar.addView(button("Start workout", true) { startClock(d); draw(true) }, LinearLayout.LayoutParams(-1, px(56)).apply { marginEnd = px(8) }); return }
        val resting = store.restEnd > System.currentTimeMillis(); val over = store.restEnd > 0 && !resting
        /** A rounded box with a small label over a time. */
        fun timer(label: String, back: Int, front: Int, faint: Int): Pair<LinearLayout, TextView> {
            val time = text("", 19, front, true).apply { fontFeatureSettings = "tnum"; isSingleLine = true }
            val words = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_VERTICAL; addView(text(label, 12, faint)); addView(time) }
            val box = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; background = ripple(back); setPadding(px(14), px(6), px(4), px(6)); addView(words, LinearLayout.LayoutParams(0, -2, 1f)) }
            return box to time
        }
        val (clockBox, clockTime) = timer("Workout", field, ink, soft); clock = clockTime
        clockBox.tap { picking = null; tab = 0; draw(true) }
        bar.addView(clockBox, LinearLayout.LayoutParams(0, px(60), 1f).apply { marginEnd = px(8) })
        if (resting || over) {
            val front = if (over) onAccent else accent
            val (restBox, restTime) = timer("Rest", if (over) accent else c("#E0E6FD", "#2A3357"), front, if (over) onAccent else soft); rest = restTime
            // Pushed down by the height of the label, which centres them on the time and not on the whole box.
            val drop = (restBox.getChildAt(0) as ViewGroup).getChildAt(0).run { measure(0, 0); measuredHeight }
            fun small(s: String, about: String, f: () -> Unit) = restBox.addView(link(s, front) { f() }.apply { gravity = Gravity.CENTER; minWidth = px(44); setPadding(px(4), drop, px(4), 0); contentDescription = about }, LinearLayout.LayoutParams(-2, -1))
            if (resting) { small("−30", "30 seconds less rest") { moveRest(-30) }; small("+30", "30 seconds more rest") { moveRest(30) } }
            small(if (resting) "Skip" else "OK", "Stop the rest timer") { Timers.stopRest(this); drawBar() }
            bar.addView(restBox, LinearLayout.LayoutParams(0, px(60), 2f).apply { marginEnd = px(8) })
        }
        paintBar()
    }
    private var restWasOn = false
    private fun paintBar() {
        val now = System.currentTimeMillis(); val d = draft
        // Not forever, so that a phone left lying with the app open can still go to sleep.
        if (d != null && d.running && now - store.activeAt < 15 * 60_000) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (d == null || !d.running) return
        clock?.text = Timers.clock(now - Timers.millis(d.start))
        val left = store.restEnd - now; val on = left > 0
        if (on != restWasOn) { restWasOn = on; if (rest != null) { drawBar(); return } }
        rest?.text = if (on) Timers.clock(left + 999) else "Over"
    }
    private fun moveRest(seconds: Int) {
        val end = store.restEnd + seconds * 1000L
        if (end > System.currentTimeMillis()) Timers.rest(this, end) else Timers.stopRest(this)
        drawBar()
    }
    private fun startClock(d: Draft) {
        d.started = true; d.start = LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS); store.saveDraft(d)
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 3)
    }
    /** After a set is ticked or unticked. */
    private fun ticked(d: Draft, done: Boolean) {
        if (d.fixed) return
        if (!done) { Timers.stopRest(this); drawBar(); return }
        val first = !d.started
        if (first) startClock(d)
        d.lastTick = LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS); store.saveDraft(d)
        val more = d.items.any { i -> i.sets.any { !it.done } }
        if (store.restSeconds > 0 && more) Timers.rest(this, System.currentTimeMillis() + store.restSeconds * 1000L) else Timers.stopRest(this)
        if (first) draw(true) else drawBar()
    }
    /** Backing out of "Start a different workout" without choosing anything leaves nothing behind. */
    private fun dropEmpty() { val d = draft; if (d != null && !d.weekly && !d.started && d.items.isEmpty()) { draft = null; store.saveDraft(null) } }

    // --- Workout tab, nothing in progress ---
    private fun home() {
        title("Workout")
        store.closed?.let { closedCard(it) }
        store.workouts.firstOrNull { it.id == justFinished }?.let { w ->
            val box = card()
            box.addView(text("Workout saved", 20, bold = true))
            val n = w.entries.sumOf { it.sets.size }
            box.addView(text("${plural(n, "set")} across ${plural(w.entries.size, "exercise")}${length(w)}.", 15, soft))
            val left = if (w.weekly) store.plan.filter { p -> w.entries.none { it.exercise.equals(p.name, true) } } else emptyList()
            if (left.isNotEmpty()) box.addView(text("Left blank: ${left.joinToString(", ") { it.name }}.", 15, soft))
            driveLine(box)
            box.addView(button("Edit this workout", false) { reopen(w) }, wide(12))
        }
        val box = card()
        box.addView(text("Weekly workout", 20, bold = true))
        for (p in store.plan) {
            val last = Logic.last(store.workouts, p.name, true)?.second
            box.addView(text(p.name, 16).apply { setPadding(0, px(10), 0, 0) })
            box.addView(text(range(p) + (last?.let { ", last ${Logic.showSets(it.sets)}" } ?: ""), 14, soft))
        }
        box.addView(button("Open weekly workout", true) { begin(true) }, wide(16, 56))
        body.addView(button("Open a different workout", false) { begin(false) }, wide(12))
        if (justFinished == null && store.driveUri != null && store.driveError != null) driveLine(card())
    }
    /** What happened to a workout that was left open. */
    private fun closedCard(d: Draft) {
        val box = card(); val w = store.workouts.firstOrNull { it.id == d.id }
        box.addView(text("Workout closed after 6 hours", 20, bold = true))
        box.addView(text(if (w == null) "Nothing was ticked, so nothing from ${day(d.start.toLocalDate())} was saved." else "${plural(w.entries.sumOf { it.sets.size }, "set")} saved to ${day(w.start.toLocalDate())}${length(w)}.", 15, soft))
        val missed = Logic.showUnticked(d)
        if (missed.isNotEmpty()) box.addView(text("Not ticked, so not saved:\n$missed", 15, soft).apply { setPadding(0, px(6), 0, 0) })
        box.addView(button("Open it again", false) {
            if (draft != null) toast("Finish the workout in progress first.")
            else { d.started = true; draft = d; store.saveDraft(d); store.closed = null; draw() }
        }, wide(12))
        box.addView(button("Dismiss", false) { store.closed = null; draw(true) }, wide(8))
    }
    private fun length(w: Workout) = w.minutes?.let { ", " + if (it >= 60) "${it / 60} h ${it % 60} min" else "$it min" } ?: ""
    private fun begin(weekly: Boolean) {
        justFinished = null
        draft = Logic.start(store.plan, store.workouts, weekly, LocalDateTime.now()); store.saveDraft(draft)
        if (weekly) draw() else pickInto()
    }
    private fun reopen(w: Workout) {
        if (draft != null) { toast("Finish the workout in progress first."); return }
        draft = Logic.reopen(w, store.plan, store.workouts); store.saveDraft(draft); justFinished = null; tab = 0; draw()
    }
    private fun range(p: PlanLift) = "${p.sets} × ${p.minReps}–${p.maxReps}" + if (p.note.isEmpty()) "" else " (${p.note})"

    // --- Workout in progress ---
    private fun workout(d: Draft) {
        val saved = store.workouts.any { it.id == d.id }
        title(if (d.weekly) "Weekly workout" else "Other workout")
        val place = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(px(4), 0, 0, 0) }
        val at = d.start.format(DateTimeFormatter.ofPattern("EEE d MMM, h:mm a", Locale.ENGLISH))
        place.addView(text(if (saved) "Editing $at" else if (d.started) "Started $at" else "Not started yet", 14, soft), LinearLayout.LayoutParams(0, -2, 1f))
        place.addView(link("Change date") { changeDate(d) }.apply { setPadding(px(12), 0, px(4), 0) })
        body.addView(place)
        val weigh = card().apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        weigh.addView(text("Bodyweight, kg (optional)", 15), LinearLayout.LayoutParams(0, -2, 1f))
        weigh.addView(number(d.bodyweight, true, "Bodyweight in kilograms") { d.bodyweight = it; store.saveDraft(d) }, LinearLayout.LayoutParams(px(96), px(48)))
        for (item in d.items) { val box = card(); exercise(d, item, box) }
        if (d.items.isEmpty()) card().addView(text("Add an exercise to begin.", 16, soft))
        body.addView(button("Add exercise", false) { pickInto() }, wide(12))
        if (d.started) body.addView(button("Finish workout", true) { finishWorkout(d) }, wide(12, 56))
        body.addView(button(if (saved) "Cancel changes" else "Discard workout", false, bad) {
            confirm(if (saved) "Cancel your changes to this workout?" else "Discard this workout? Nothing in it will be saved.", if (saved) "Cancel changes" else "Discard", "Keep going") { draft = null; store.saveDraft(null); Timers.stopRest(this); draw() }
        }, wide(12))
    }
    private fun changeDate(d: Draft) {
        hideKeyboard()
        DatePickerDialog(this, { _, y, m, day ->
            TimePickerDialog(this, { _, h, min ->
                val to = LocalDateTime.of(y, m + 1, day, h, min); val now = LocalDateTime.now()
                if (to > now) toast("That's in the future, so the date hasn't changed.")
                else { Logic.move(d, to, now); store.saveDraft(d); if (d.fixed) Timers.stopRest(this); draw(true) }
            }, d.start.hour, d.start.minute, false).show()
        }, d.start.year, d.start.monthValue - 1, d.start.dayOfMonth).apply { datePicker.maxDate = System.currentTimeMillis() }.show()
    }

    private fun exercise(d: Draft, item: DraftItem, box: LinearLayout) {
        box.removeAllViews()
        val plan = if (item.planned) store.plan.firstOrNull { it.name == item.name } else null
        val info = library.find(item.name)
        val head = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        head.addView(text(item.name, 18, bold = true), LinearLayout.LayoutParams(0, -2, 1f))
        if (info != null) head.addView(link("How to") { howTo(info) }.apply { if (item.planned) setPadding(px(12), 0, 0, 0) })
        if (!item.planned) head.addView(link("Remove", bad) {
            val go = { d.items.remove(item); store.saveDraft(d); draw(true) }
            if (item.sets.any { it.done }) confirm("Remove ${item.name} from this workout?", "Remove", "Keep") { go() } else go()
        })
        box.addView(head)
        val last = Logic.last(store.workouts.filter { it.id != d.id && it.start <= d.start }, item.name, item.planned)
        box.addView(text(listOfNotNull(plan?.let(::range), last?.let { (w, e) -> "${day(w.start.toLocalDate())}: ${Logic.showSets(e.sets)}" }).joinToString("\n").ifEmpty { "First time" }, 14, soft))
        val labels = LinearLayout(this).apply { setPadding(0, px(10), 0, 0) }
        labels.addView(text("Set", 13, soft), LinearLayout.LayoutParams(px(36), -2))
        labels.addView(text(if (info?.equipment == "dumbbell") "kg each" else "kg", 13, soft).apply { gravity = Gravity.CENTER }, cell())
        labels.addView(text("Reps", 13, soft).apply { gravity = Gravity.CENTER }, cell())
        labels.addView(View(this), LinearLayout.LayoutParams(px(56), 1))
        box.addView(labels)

        val rows = mutableListOf<() -> Unit>()
        item.sets.forEachIndexed { i, s ->
            val row = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, px(4), 0, px(4)) }
            row.addView(text("${i + 1}", 16, soft), LinearLayout.LayoutParams(px(36), -2))
            lateinit var weight: EditText; lateinit var reps: EditText
            val tick = TextView(this).apply { gravity = Gravity.CENTER; textSize = 20f; typeface = Typeface.DEFAULT_BOLD }
            fun paint() {
                weight.setTextColor(if (s.done || s.weightEdited) ink else ghost); reps.setTextColor(if (s.done || s.repsEdited) ink else ghost)
                tick.text = "✓"; tick.setTextColor(if (s.done) onAccent else ghost)
                tick.background = ripple(if (s.done) accent else field)
                tick.contentDescription = "${item.name} set ${i + 1}, " + if (s.done) "done" else "not done"
            }
            // Later sets that had the same weight and aren't done yet follow along. They're picked before typing starts,
            // because a half-typed number can match another set's weight by accident.
            var following: List<DraftSet>? = null
            fun followers() = item.sets.drop(i + 1).filter { !it.done && !it.weightEdited && it.weight == s.weight }
            weight = number(s.weight, true, "${item.name} set ${i + 1} weight") { new ->
                val f = following ?: followers().also { following = it }
                s.weight = new; s.weightEdited = true
                for (o in f) if (!o.done && !o.weightEdited) o.weight = new
                rows.forEach { it() }; store.saveDraft(d)
            }
            weight.setOnFocusChangeListener { _, _ -> following = null }
            reps = number(s.reps, false, "${item.name} set ${i + 1} reps") { new ->
                s.reps = new; s.repsEdited = true; paint(); store.saveDraft(d)
            }
            rows += { if (weight.text.toString() != s.weight) weight.quietly(s.weight); paint() }
            tick.tap {
                if (!s.done && s.repCount == null) { reps.requestFocus(); getSystemService(InputMethodManager::class.java).showSoftInput(reps, 0); toast("Enter the reps first.") }
                else { s.done = !s.done; paint(); store.saveDraft(d); hideKeyboard(); ticked(d, s.done) }
            }
            row.addView(weight, cell(px(48))); row.addView(reps, cell(px(48)))
            row.addView(tick, LinearLayout.LayoutParams(px(48), px(48)).apply { marginStart = px(8) })
            paint(); box.addView(row)
        }
        val foot = LinearLayout(this)
        foot.addView(link("Add set") {
            val from = item.sets.lastOrNull(); item.sets += DraftSet(from?.weight ?: "", from?.reps ?: ""); store.saveDraft(d); hideKeyboard(); exercise(d, item, box)
        })
        if (item.sets.size > 1) foot.addView(link("Remove set") {
            // An unticked set goes first, so that this doesn't throw away one you've done.
            val at = item.sets.indexOfLast { !it.done }.let { if (it < 0) item.sets.lastIndex else it }
            item.sets.removeAt(at); store.saveDraft(d); hideKeyboard(); exercise(d, item, box)
        })
        val note = EditText(this).apply {
            setText(item.note); hint = "Seat position, grip, how it felt"; textSize = 15f; setTextColor(ink); setHintTextColor(ghost); background = round(field); setPadding(px(12), px(10), px(12), px(10))
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES; isSingleLine = true; setHorizontallyScrolling(false); maxLines = 4; minHeight = px(48)
            tooltipText = "${item.name} note"; isSaveEnabled = false; visibility = if (item.note.isBlank()) View.GONE else View.VISIBLE
            watch { item.note = it; item.noteEdited = true; store.saveDraft(d) }
        }
        if (item.note.isBlank()) foot.addView(link("Add note") {}.apply { setOnClickListener { visibility = View.GONE; note.visibility = View.VISIBLE; note.requestFocus(); getSystemService(InputMethodManager::class.java).showSoftInput(note, 0) } })
        box.addView(foot); box.addView(note, LinearLayout.LayoutParams(-1, -2))
    }

    private fun finishWorkout(d: Draft) {
        val empty = Logic.noReps(d)
        if (empty.isNotEmpty()) {
            AlertDialog.Builder(this).setTitle("A ticked set has no reps").setMessage("Enter the reps or untick it: ${empty.joinToString(", ")}.").setPositiveButton("Go back", null).show()
            return
        }
        val sets = Logic.showUnticked(d); val notes = Logic.strayNotes(d)
        if (sets.isEmpty() && notes.isEmpty()) { finishNow(d); return }
        val about = listOfNotNull(
            if (sets.isEmpty()) null else "These sets won't be saved unless you tick them:\n\n$sets",
            if (notes.isEmpty()) null else "These notes won't be saved, because nothing is ticked for the lift: ${notes.joinToString(", ")}.")
        val ask = AlertDialog.Builder(this).setTitle(if (sets.isEmpty()) "Some notes won't be saved" else "Some sets aren't ticked").setMessage(about.joinToString("\n\n"))
            .setNegativeButton("Finish without them") { _, _ -> finishNow(d) }.setNeutralButton("Go back", null)
        if (sets.isNotEmpty()) ask.setPositiveButton("Tick them and finish") { _, _ -> Logic.unticked(d).forEach { (i, at) -> at.forEach { i.sets[it].done = true } }; finishNow(d) }
        ask.show()
    }
    private fun finishNow(d: Draft) {
        val w = Logic.finish(d, LocalDateTime.now())
        if (w == null) { toast("Nothing is ticked yet, so there's nothing to save."); return }
        store.save(w); store.saveDraft(null); Timers.stopRest(this); draft = null; justFinished = w.id; draw()
        if (store.driveUri != null) Drive.sync(this) { refreshSoon() }
    }

    // --- Choosing an exercise ---
    private fun pickInto() {
        picking = { name ->
            val d = draft
            if (d != null) {
                if (d.items.any { it.name.equals(name, true) }) toast("$name is already in this workout.")
                else { d.items += Logic.prefill(store.workouts, name, Logic.EXTRA_SETS, false); store.saveDraft(d) }
            }
        }
        draw()
    }
    private fun choose(name: String) { val f = picking; picking = null; f?.invoke(name); draw(); if (tab == 0) scroll.post { scroll.fullScroll(View.FOCUS_DOWN) } }
    private fun picker() {
        title("Choose an exercise")
        val used = store.workouts.sortedByDescending { it.start }.flatMap { w -> w.entries.map { it.exercise } }
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val box = EditText(this).apply {
            hint = "Name, muscle or equipment"; textSize = 17f; setTextColor(ink); setHintTextColor(ghost); background = round(card); setPadding(px(16), 0, px(16), 0)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES; isSingleLine = true
        }
        fun show(q: String) {
            list.removeAllViews()
            val found = library.search(q, used)
            for (e in found.take(40)) {
                val row = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(px(16), px(10), px(16), px(10)); background = ripple(card); tap { choose(e.name) } }
                row.addView(text(e.name, 16))
                val about = listOf(e.equipment, e.muscles.joinToString(", ")).filter { it.isNotEmpty() }.joinToString(" · ")
                if (about.isNotEmpty()) row.addView(text(about, 14, soft))
                list.addView(row, wide(6, -2))
            }
            if (found.size > 40) list.addView(text("${found.size - 40} more. Keep typing to narrow it down.", 14, soft).apply { setPadding(px(4), px(12), 0, 0) })
            val name = q.trim().replace(Regex("\\s+"), " ").replaceFirstChar { it.uppercase() }
            if (name.isNotEmpty() && found.none { it.name.equals(name, true) }) list.addView(button("Add “$name” as a new exercise", false) { choose(name) }, wide(12))
        }
        box.watch { show(it) }
        body.addView(box, wide(4, 52)); body.addView(list); show("")
    }
    private fun howTo(e: Exercise) {
        val about = listOfNotNull(e.equipment.ifEmpty { null }?.let { "Equipment: $it" }, "Main muscles: ${e.muscles.joinToString(", ")}", e.secondary.ifEmpty { null }?.let { "Also works: ${it.joinToString(", ")}" })
        AlertDialog.Builder(this).setTitle(e.name).setMessage((about + "" + e.steps.mapIndexed { i, s -> "${i + 1}. $s\n" }).joinToString("\n")).setPositiveButton("Close", null).show()
    }

    // --- History ---
    private fun history() {
        title("History")
        if (store.workouts.isEmpty()) card().addView(text("Finished workouts will show up here.", 16, soft))
        for (w in store.workouts.sortedByDescending { it.start }) {
            val box = card()
            box.addView(text(day(w.start.toLocalDate()), 18, bold = true))
            box.addView(text((if (w.weekly) "Weekly workout" else "Other workout") + length(w) + (w.bodyweight?.let { ", bodyweight ${showNumber(it)} kg" } ?: ""), 14, soft))
            for (e in w.entries) {
                box.addView(text(e.exercise, 16).apply { setPadding(0, px(8), 0, 0) }); box.addView(text(Logic.showSets(e.sets), 14, soft))
                if (e.note.isNotEmpty()) box.addView(text("“${e.note}”", 14, soft))
            }
            val foot = LinearLayout(this).apply { setPadding(0, px(6), 0, 0) }
            foot.addView(link("Edit") { reopen(w) })
            foot.addView(link("Delete", bad) { confirm("Delete the workout from ${day(w.start.toLocalDate())}? It will be removed from the Drive file too.", "Delete", "Keep") {
                store.delete(w.id); draw(true); if (store.driveUri != null) Drive.sync(this) { refreshSoon() }
            } })
            box.addView(foot)
        }
    }

    // --- Progress ---
    private fun progress() {
        title("Progress")
        val all = store.workouts.sortedBy { it.start }
        val weights = all.mapNotNull { w -> w.bodyweight?.let { Point(w.start.toLocalDate(), it, "") } }
        val lifts = LinkedHashMap<String, MutableList<Point>>()
        store.plan.forEach { lifts[it.name] = mutableListOf() }
        // Lifts never done with a weight are charted by reps instead.
        val byReps = all.flatMap { it.entries }.groupBy { it.exercise }.filterValues { es -> es.all { Logic.strength(it) == null } }.keys
        for (w in all) for (e in w.entries) (if (e.exercise in byReps) e.sets.maxOf { it.reps }.toDouble() else Logic.strength(e))?.let { v -> lifts.getOrPut(e.exercise) { mutableListOf() } += Point(w.start.toLocalDate(), v, Logic.showSets(e.sets)) }
        val shown = lifts.filter { it.value.isNotEmpty() }
        if (shown.isEmpty() && weights.isEmpty()) { card().addView(text("Charts start after your first saved workout, and show a trend from the second.", 16, soft)); return }
        body.addView(text("Each lift shows its estimated one-rep max from your best set that day, so more reps at the same weight counts as progress. Lifts without a weight show your best set's reps. Tap a chart to see a day's sets.", 14, soft).apply { setPadding(px(4), 0, px(4), px(4)) })
        val dates = (shown.values.flatten() + weights).map { it.date }
        val from = dates.min(); val to = dates.max()
        for ((name, points) in shown) chart(name, points, from, to, name in byReps)
        if (weights.isNotEmpty()) chart("Bodyweight", weights, from, to)
    }
    private fun chart(name: String, points: List<Point>, from: LocalDate, to: LocalDate, reps: Boolean = false) {
        val box = card()
        box.addView(text(name, 17, bold = true))
        val read = text("", 14, soft)
        fun amount(v: Double) = if (reps) "${v.toInt()}" else "%.1f".format(v)
        fun say(p: Point) {
            val change = p.value - points.first().value
            read.text = "${day(p.date)}: ${if (reps) plural(p.value.toInt(), "rep") else "%.1f kg".format(p.value)}" + (if (p !== points.first()) ", ${if (change >= 0.05) "up ${amount(change)}" else if (change <= -0.05) "down ${amount(-change)}" else "level"} since ${day(points.first().date)}" else "") + (if (p.about.isEmpty()) "" else "\n${p.about}")
        }
        say(points.last()); box.addView(read)
        if (points.size < 2) { box.addView(text("One session so far.", 14, soft)); return }
        box.addView(LineChart(this, points, from, to, accent, card, soft, c("#E1E4EC", "#323744"), if (reps) 2.0 else 2.5) { say(it) }.apply {
            contentDescription = "$name chart, ${points.size} sessions. The History tab lists every value."
        }, LinearLayout.LayoutParams(-1, px(150)).apply { topMargin = px(10) })
    }

    // --- Setup ---
    private fun setup() {
        title("Setup")
        val box = card()
        box.addView(text("Google Drive", 18, bold = true))
        if (store.driveUri == null) {
            box.addView(text("Workouts are only on this phone until you choose a file. In the next screen, open the ☰ menu and pick Drive.", 15, soft))
            box.addView(button("Create a file in Drive", true) { pickFile(false) }, wide(12))
            box.addView(button("Use a file I already have", false) { pickFile(true) }, wide(8))
        } else {
            box.addView(text(store.driveName, 16).apply { setPadding(0, px(6), 0, 0) })
            driveLine(box)
            if (store.unsaved) box.addView(button("Save now", true) { Drive.sync(this) { refreshSoon() } }, wide(12))
            box.addView(button("Choose a different file", false) {
                AlertDialog.Builder(this).setTitle("Choose a different file").setPositiveButton("Create new") { _, _ -> pickFile(false) }.setNegativeButton("Use existing") { _, _ -> pickFile(true) }.setNeutralButton("Cancel", null).show()
            }, wide(8))
        }
        val timer = card()
        timer.addView(text("Rest timer", 18, bold = true))
        timer.addView(text("Starts each time you tick a set, and buzzes when it's over.", 14, soft))
        val line = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, px(10), 0, 0) }
        val length = text("", 18, bold = true).apply { gravity = Gravity.CENTER }
        fun show() { length.text = if (store.restSeconds == 0) "Off" else Timers.clock(store.restSeconds * 1000L) }
        fun step(by: Int, about: String) = button(if (by < 0) "−15 s" else "+15 s", false) { store.restSeconds = (store.restSeconds + by).coerceIn(0, 600); show() }.apply { contentDescription = about }
        line.addView(step(-15, "Shorter rest"), LinearLayout.LayoutParams(px(88), px(48))); line.addView(length, LinearLayout.LayoutParams(0, -2, 1f)); line.addView(step(15, "Longer rest"), LinearLayout.LayoutParams(px(88), px(48)))
        show(); timer.addView(line)
        val lifts = card()
        lifts.addView(text("Weekly workout", 18, bold = true))
        lifts.addView(text("Tap a lift to change its sets and reps, move it or swap it. A workout already in progress keeps its lifts.", 14, soft))
        store.plan.forEachIndexed { i, p ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, px(10), 0, px(10)); background = ripple(card); tap { editLift(i) } }
            row.addView(text(p.name, 16)); row.addView(text(range(p), 14, soft)); lifts.addView(row)
        }
        lifts.addView(button("Add a lift", false) { pickLift { store.plan += PlanLift(it, 3, 8, 12) } }, wide(8))
        body.addView(text("Exercise library: Free Exercise DB (public domain).", 13, soft).apply { setPadding(px(4), px(16), 0, 0) })
    }
    private fun driveLine(box: LinearLayout) {
        val uri = store.driveUri
        val problem = store.driveError
        val saved = if (store.savedAt > 0) DateTimeFormatter.ofPattern("d MMM, h:mm a", Locale.ENGLISH).format(Instant.ofEpochMilli(store.savedAt).atZone(ZoneId.systemDefault())) else null
        val place = if (uri != null && Drive.isDrive(uri)) "Drive" else "the file you chose"
        box.addView(when {
            uri == null -> text("Saved on this phone. Choose a Drive file in Setup to keep a copy there.", 15, soft)
            store.unsaved && problem != null -> text("Safe on this phone, but not saved to $place yet. $problem It will try again when you're online.", 15, bad)
            store.unsaved -> text("Saving to $place…", 15, soft)
            else -> text("Saved to $place" + (saved?.let { " on $it" } ?: "") + ".", 15, soft)
        }.apply { setPadding(0, px(4), 0, 0) })
        if (uri != null && !Drive.isDrive(uri)) box.addView(text("This file isn't in Google Drive.", 15, bad))
    }
    private fun pickLift(then: (String) -> Unit) {
        picking = { name -> if (store.plan.any { it.name.equals(name, true) }) toast("$name is already in the weekly workout.") else then(name) }; draw()
    }
    private fun editLift(i: Int) {
        val p = store.plan[i]
        val form = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(px(24), px(8), px(24), 0) }
        fun line(label: String, v: Int): EditText {
            val row = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, px(4), 0, px(4)) }
            val e = number("$v", false, label) {}
            row.addView(text(label, 16), LinearLayout.LayoutParams(0, -2, 1f)); row.addView(e, LinearLayout.LayoutParams(px(88), px(48))); form.addView(row); return e
        }
        val sets = line("Sets", p.sets); val min = line("Fewest reps", p.minReps); val max = line("Most reps", p.maxReps)
        lateinit var dialog: AlertDialog
        fun change(f: (MutableList<PlanLift>) -> Unit) { store.plan = store.plan.toMutableList().also(f); dialog.dismiss(); draw(true) }
        if (i > 0) form.addView(link("Move up") { change { it.add(i - 1, it.removeAt(i)) } })
        form.addView(link("Swap for another exercise") { dialog.dismiss(); pickLift { name -> store.plan = store.plan.toMutableList().also { it[i] = p.copy(name = name) } } })
        form.addView(link("Remove from the weekly workout", bad) { change { it.removeAt(i) } })
        dialog = AlertDialog.Builder(this).setTitle(p.name).setView(ScrollView(this).apply { addView(form) }).setNegativeButton("Cancel", null).setPositiveButton("Save") { _, _ ->
            val s = sets.text.toString().toIntOrNull(); val lo = min.text.toString().toIntOrNull(); val hi = max.text.toString().toIntOrNull()
            if (s == null || lo == null || hi == null || s !in 1..20 || lo < 1 || hi < lo) toast("Not changed. Check the numbers.")
            else change { it[i] = p.copy(sets = s, minReps = lo, maxReps = hi) }
        }.show()
    }

    private fun pickFile(existing: Boolean) {
        val i = Intent(if (existing) Intent.ACTION_OPEN_DOCUMENT else Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType(if (existing) "*/*" else "text/csv")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        if (!existing) i.putExtra(Intent.EXTRA_TITLE, "${getString(R.string.app_name).lowercase().replace(' ', '-')}.csv")
        @Suppress("DEPRECATION") startActivityForResult(i, if (existing) 2 else 1)
    }
    @Deprecated("Deprecated in Java") override fun onActivityResult(request: Int, result: Int, data: Intent?) {
        val uri = data?.data
        if (result != RESULT_OK || uri == null) return
        Drive.background {
            val message = try {
                val n = Drive.link(this, uri, request == 2)
                if (request == 2) "Added ${plural(n, "workout")} from the file." else null
            } catch (e: Exception) { "That file can't be used. ${e.message ?: ""}" }
            runOnUiThread { if (message != null) toast(message); refreshSoon() }
            Drive.sync(this) { refreshSoon() }
        }
    }

    // --- Pieces ---
    private fun plural(n: Int, s: String) = "$n $s" + if (n == 1) "" else "s"
    private fun day(d: LocalDate) = d.format(DateTimeFormatter.ofPattern(if (d.year == LocalDate.now().year) "EEE d MMM" else "d MMM yyyy", Locale.ENGLISH))
    private fun title(s: String) = body.addView(text(s, 28, bold = true).apply { setPadding(px(4), px(8), 0, px(4)); isAccessibilityHeading = true })
    private fun text(s: String, size: Int, color: Int = ink, bold: Boolean = false) = TextView(this).apply {
        text = s; textSize = size.toFloat(); setTextColor(color); if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL); setLineSpacing(0f, 1.1f)
    }
    private fun round(color: Int) = GradientDrawable().apply { setColor(color); cornerRadius = px(12).toFloat() }
    private fun ripple(color: Int) = RippleDrawable(ColorStateList.valueOf(accent and 0x33FFFFFF), round(color), round(Color.WHITE))
    private fun card() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; background = round(card); setPadding(px(16), px(14), px(16), px(14)) }.also { body.addView(it, wide(12, -2)) }
    private fun wide(top: Int, height: Int = 48) = LinearLayout.LayoutParams(-1, if (height < 0) height else px(height)).apply { topMargin = px(top) }
    private fun cell(height: Int = -2) = LinearLayout.LayoutParams(0, height, 1f).apply { marginStart = px(4); marginEnd = px(4) }
    private fun View.tap(f: () -> Unit) { isClickable = true; isFocusable = true; setOnClickListener { f() } }
    private fun button(s: String, filled: Boolean, color: Int = accent, f: () -> Unit) = Button(this).apply {
        text = s; isAllCaps = false; textSize = 16f; stateListAnimator = null; setTextColor(if (filled) onAccent else color); background = ripple(if (filled) accent else field); setOnClickListener { f() }
    }
    private fun link(s: String, color: Int = accent, f: () -> Unit) = text(s, 15, color, true).apply { gravity = Gravity.CENTER_VERTICAL; minHeight = px(48); setPadding(0, 0, px(20), 0); tap(f) }

    private var quiet = false
    private fun EditText.quietly(s: String) { quiet = true; setText(s); quiet = false }
    private fun EditText.watch(f: (String) -> Unit) = addTextChangedListener(object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        override fun afterTextChanged(s: Editable) { if (!quiet) f(s.toString()) }
    })
    private fun number(v: String, decimal: Boolean, label: String, f: (String) -> Unit) = EditText(this).apply {
        setText(v); textSize = 18f; gravity = Gravity.CENTER; setTextColor(ink); setHintTextColor(ghost); hint = "–"; background = round(field); setPadding(px(4), 0, px(4), 0)
        inputType = InputType.TYPE_CLASS_NUMBER or if (decimal) InputType.TYPE_NUMBER_FLAG_DECIMAL else 0
        filters = arrayOf(android.text.InputFilter.LengthFilter(if (decimal) 6 else 3)); minHeight = px(48)
        isSingleLine = true; setSelectAllOnFocus(true); tooltipText = label; isSaveEnabled = false
        watch(f)
    }
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()
    private fun confirm(q: String, yes: String, no: String, f: () -> Unit) { AlertDialog.Builder(this).setMessage(q).setPositiveButton(yes) { _, _ -> f() }.setNegativeButton(no, null).show() }
    private fun hideKeyboard() { root.requestFocus(); getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(root.windowToken, 0) }
}
