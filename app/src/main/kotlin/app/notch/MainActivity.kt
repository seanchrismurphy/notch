package app.notch

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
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
import java.util.Locale

class MainActivity : Activity() {
    private lateinit var store: Store
    private val library by lazy { Library(this) }
    private lateinit var root: LinearLayout
    private lateinit var body: LinearLayout
    private lateinit var tabs: LinearLayout
    private lateinit var scroll: ScrollView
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
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f)); root.addView(tabs)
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
            when { picking != null -> { picking = null; draw() }; tab != 0 -> { tab = 0; draw() }; else -> finish() }
        }
        draw()
        if (store.unsaved && store.driveUri != null) Drive.sync(this) { refreshSoon() }
    }
    override fun onSaveInstanceState(o: Bundle) { super.onSaveInstanceState(o); o.putInt("tab", tab) }

    private fun refreshSoon() = runOnUiThread { if (!isDestroyed && picking == null && !(tab == 0 && draft != null)) draw(true) }

    private fun draw(keepPlace: Boolean = false) {
        val y = scroll.scrollY
        hideKeyboard(); tabs.removeAllViews(); body.removeAllViews()
        listOf("Workout", "History", "Progress", "Setup").forEachIndexed { i, t ->
            val on = i == tab
            tabs.addView(text(t, 14, if (on) accent else soft, on).apply {
                gravity = Gravity.CENTER; isSelected = on; background = ripple(Color.TRANSPARENT); tap { picking = null; tab = i; draw() }
            }, LinearLayout.LayoutParams(0, px(48), 1f))
        }
        val d = draft
        when { picking != null -> picker(); tab == 0 && d != null -> workout(d); tab == 0 -> home(); tab == 1 -> history(); tab == 2 -> progress(); else -> setup() }
        scroll.post { scroll.scrollTo(0, if (keepPlace) y else 0) }
    }

    // --- Workout tab, nothing in progress ---
    private fun home() {
        title("Workout")
        store.workouts.firstOrNull { it.id == justFinished }?.let { w ->
            val box = card()
            box.addView(text("Workout saved", 20, bold = true))
            val n = w.entries.sumOf { it.sets.size }
            box.addView(text("${plural(n, "set")} across ${plural(w.entries.size, "exercise")}.", 15, soft))
            val left = if (w.weekly) store.plan.filter { p -> w.entries.none { it.exercise.equals(p.name, true) } } else emptyList()
            if (left.isNotEmpty()) box.addView(text("Left blank: ${left.joinToString(", ") { it.name }}.", 15, soft))
            driveLine(box)
            box.addView(button("Edit this workout", false) { reopen(w) }, wide(12))
        }
        val box = card()
        box.addView(text("Weekly workout", 20, bold = true))
        for (p in store.plan) {
            val last = Logic.last(store.workouts, p.name)?.second
            box.addView(text(p.name, 16).apply { setPadding(0, px(10), 0, 0) })
            box.addView(text(range(p) + (last?.let { ", last ${Logic.showSets(it.sets)}" } ?: ""), 14, soft))
        }
        box.addView(button("Start workout", true) { begin(true) }, wide(16, 56))
        body.addView(button("Start a different workout", false) { begin(false) }, wide(12))
        if (justFinished == null && store.driveUri != null && store.driveError != null) driveLine(card())
    }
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
        body.addView(text((if (saved) "Editing " else "Started ") + d.start.format(DateTimeFormatter.ofPattern("EEE d MMM, h:mm a", Locale.ENGLISH)), 14, soft).apply { setPadding(px(4), 0, 0, px(4)) })
        val weigh = card().apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        weigh.addView(text("Bodyweight, kg (optional)", 15), LinearLayout.LayoutParams(0, -2, 1f))
        weigh.addView(number(d.bodyweight, true, "Bodyweight in kilograms") { d.bodyweight = it; store.saveDraft(d) }, LinearLayout.LayoutParams(px(96), px(48)))
        for (item in d.items) { val box = card(); exercise(d, item, box) }
        if (d.items.isEmpty()) card().addView(text("Add an exercise to begin.", 16, soft))
        body.addView(button("Add exercise", false) { pickInto() }, wide(12))
        body.addView(button("Finish workout", true) { finishWorkout(d) }, wide(12, 56))
        body.addView(button(if (saved) "Cancel changes" else "Discard workout", false, bad) {
            confirm(if (saved) "Cancel your changes to this workout?" else "Discard this workout? Nothing in it will be saved.", if (saved) "Cancel changes" else "Discard", "Keep going") { draft = null; store.saveDraft(null); draw() }
        }, wide(12))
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
        val last = Logic.last(store.workouts.filter { it.id != d.id && it.start <= d.start }, item.name)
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
                weight.setTextColor(if (s.done || s.weightEdited) ink else ghost); reps.setTextColor(if (s.done) ink else ghost)
                tick.text = "✓"; tick.setTextColor(if (s.done) onAccent else ghost)
                tick.background = ripple(if (s.done) accent else field)
                tick.contentDescription = "${item.name} set ${i + 1}, " + if (s.done) "done" else "not done"
            }
            weight = number(s.weight, true, "${item.name} set ${i + 1} weight") { new ->
                val old = s.weight; s.weight = new; s.weightEdited = true
                // Later sets that had the same weight and aren't done yet follow along.
                for (j in i + 1 until item.sets.size) item.sets[j].let { if (!it.done && !it.weightEdited && it.weight == old) { it.weight = new } }
                rows.forEach { it() }; store.saveDraft(d)
            }
            reps = number(s.reps, false, "${item.name} set ${i + 1} reps") { new ->
                s.reps = new; s.done = (new.toIntOrNull() ?: 0) > 0 && (s.done || s.weight.isNotBlank()); rows.forEach { it() }; store.saveDraft(d)
            }
            rows += { if (weight.text.toString() != s.weight) weight.quietly(s.weight); paint() }
            tick.tap {
                if (!s.done && (s.reps.toIntOrNull() ?: 0) <= 0) { reps.requestFocus(); getSystemService(InputMethodManager::class.java).showSoftInput(reps, 0); toast("Enter the reps first.") }
                else { s.done = !s.done; paint(); store.saveDraft(d) }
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
        box.addView(foot)
    }

    private fun finishWorkout(d: Draft) {
        val unclear = Logic.unclear(d)
        if (unclear.isNotEmpty()) {
            AlertDialog.Builder(this).setTitle("Some sets aren't ticked").setMessage("You changed a weight for ${unclear.joinToString(", ")} without ticking the set, so it won't be saved.")
                .setPositiveButton("Finish anyway") { _, _ -> finishNow(d) }.setNegativeButton("Go back", null).show()
        } else finishNow(d)
    }
    private fun finishNow(d: Draft) {
        val w = Logic.finish(d)
        if (w == null) { toast("Nothing is ticked yet, so there's nothing to save."); return }
        store.save(w); store.saveDraft(null); draft = null; justFinished = w.id; draw()
        if (store.driveUri != null) Drive.sync(this) { refreshSoon() }
    }

    // --- Choosing an exercise ---
    private fun pickInto() {
        picking = { name ->
            val d = draft
            if (d != null) {
                if (d.items.any { it.name.equals(name, true) }) toast("$name is already in this workout.")
                else { d.items += DraftItem(name, false, Logic.prefill(store.workouts, name, Logic.EXTRA_SETS)); store.saveDraft(d) }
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
            box.addView(text((if (w.weekly) "Weekly workout" else "Other workout") + (w.bodyweight?.let { ", bodyweight ${showNumber(it)} kg" } ?: ""), 14, soft))
            for (e in w.entries) {
                box.addView(text(e.exercise, 16).apply { setPadding(0, px(8), 0, 0) }); box.addView(text(Logic.showSets(e.sets), 14, soft))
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
        for (w in all) for (e in w.entries) Logic.strength(e)?.let { v -> lifts.getOrPut(e.exercise) { mutableListOf() } += Point(w.start.toLocalDate(), v, Logic.showSets(e.sets)) }
        val shown = lifts.filter { it.value.isNotEmpty() }
        if (shown.isEmpty()) { card().addView(text("Charts start after your first saved workout, and show a trend from the second.", 16, soft)); return }
        body.addView(text("Each lift shows its estimated one-rep max from your best set that day, so more reps at the same weight counts as progress. Tap a chart to see a day's sets.", 14, soft).apply { setPadding(px(4), 0, px(4), px(4)) })
        val dates = (shown.values.flatten() + weights).map { it.date }
        val from = dates.min(); val to = dates.max()
        for ((name, points) in shown) chart(name, points, from, to)
        if (weights.isNotEmpty()) chart("Bodyweight", weights, from, to)
    }
    private fun chart(name: String, points: List<Point>, from: LocalDate, to: LocalDate) {
        val box = card()
        box.addView(text(name, 17, bold = true))
        val read = text("", 14, soft)
        fun say(p: Point) {
            val change = p.value - points.first().value
            read.text = "${day(p.date)}: ${"%.1f".format(p.value)} kg" + (if (p !== points.first()) ", ${if (change >= 0.05) "up %.1f".format(change) else if (change <= -0.05) "down %.1f".format(-change) else "level"} since ${day(points.first().date)}" else "") + (if (p.about.isEmpty()) "" else "\n${p.about}")
        }
        say(points.last()); box.addView(read)
        if (points.size < 2) { box.addView(text("One session so far.", 14, soft)); return }
        box.addView(LineChart(this, points, from, to, accent, card, soft, c("#E1E4EC", "#323744")) { say(it) }.apply {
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
