package app.notch

import android.content.Context
import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.LocalDateTime

/** Everything on the phone: the workouts (as CSV), the workout in progress, and the plan. */
class Store private constructor(private val app: Context) {
    companion object {
        private var one: Store? = null
        @Synchronized fun get(c: Context) = one ?: Store(c.applicationContext).also { one = it }
    }
    private val prefs = app.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val file = File(app.filesDir, "workouts.csv")
    private val draftFile = File(app.filesDir, "draft.json")
    private val closedFile = File(app.filesDir, "closed.json")

    @get:Synchronized var workouts: List<Workout> = if (file.exists()) Csv.read(String(AtomicFile(file).readFully())) else emptyList()
        private set

    private fun write(f: File, s: String) {
        val a = AtomicFile(f); val o = a.startWrite()
        try { o.write(s.toByteArray()); a.finishWrite(o) } catch (e: Exception) { a.failWrite(o); throw e }
    }
    @Synchronized fun csv() = Csv.write(workouts)
    @Synchronized private fun replaceAll(new: List<Workout>) { write(file, Csv.write(new)); workouts = new.sortedBy { it.start }; unsaved = true }
    @Synchronized fun save(w: Workout) { replaceAll(workouts.filter { it.id != w.id } + w); forgetClosed(w.id) }
    @Synchronized fun delete(id: String) { replaceAll(workouts.filter { it.id != id }); forgetClosed(id) }
    /** Adds workouts this phone doesn't have. Used when linking a file that already has history in it. */
    @Synchronized fun merge(other: List<Workout>): Int {
        val new = other.filter { o -> workouts.none { it.id == o.id } }
        replaceAll(workouts + new); return new.size
    }

    // --- Drive file ---
    var driveUri: String? get() = prefs.getString("driveUri", null); set(v) = prefs.edit().putString("driveUri", v).apply()
    var driveName: String get() = prefs.getString("driveName", "")!!; set(v) = prefs.edit().putString("driveName", v).apply()
    /** True while the Drive file is behind the phone. */
    var unsaved: Boolean get() = prefs.getBoolean("unsaved", false); set(v) = prefs.edit().putBoolean("unsaved", v).apply()
    var savedAt: Long get() = prefs.getLong("savedAt", 0); set(v) = prefs.edit().putLong("savedAt", v).apply()
    var driveError: String? get() = prefs.getString("driveError", null); set(v) = prefs.edit().putString("driveError", v).apply()

    // --- Plan ---
    var plan: List<PlanLift>
        get() = prefs.getString("plan", null)?.let { s -> JSONArray(s).objects().map { PlanLift(it.getString("name"), it.getInt("sets"), it.getInt("min"), it.getInt("max"), it.optString("note")) } } ?: Logic.defaultPlan
        set(v) = prefs.edit().putString("plan", JSONArray(v.map { JSONObject().put("name", it.name).put("sets", it.sets).put("min", it.minReps).put("max", it.maxReps).put("note", it.note) }).toString()).apply()

    // --- Workout in progress ---
    fun saveDraft(d: Draft?) {
        if (d == null) { AtomicFile(draftFile).delete(); restEnd = 0; return }
        activeAt = System.currentTimeMillis(); put(draftFile, d)
    }
    val hasDraft get() = draftFile.exists()
    /** When the workout in progress was last touched. */
    var activeAt: Long get() = prefs.getLong("activeAt", 0).takeIf { it > 0 } ?: draftFile.lastModified(); set(v) = prefs.edit().putLong("activeAt", v).apply()
    fun loadDraft(): Draft? = read(draftFile)

    /** A workout that closed by itself, as it was, so that sets typed but not ticked can still be recovered. */
    var closed: Draft? get() = read(closedFile); set(v) = if (v == null) AtomicFile(closedFile).delete() else put(closedFile, v)
    private fun forgetClosed(id: String) { if (closed?.id == id) closed = null }

    // --- Rest timer ---
    /** Seconds of rest after a ticked set. 0 turns the timer off. */
    var restSeconds: Int get() = prefs.getInt("restSeconds", 120); set(v) = prefs.edit().putInt("restSeconds", v).apply()
    /** When the current rest ends, or 0. */
    var restEnd: Long get() = prefs.getLong("restEnd", 0); set(v) = prefs.edit().putLong("restEnd", v).apply()

    private fun put(f: File, d: Draft) {
        write(f, JSONObject().put("id", d.id).put("start", d.start.toString()).put("weekly", d.weekly).put("body", d.bodyweight)
            .put("started", d.started).put("fixed", d.fixed).putOpt("minutes", d.minutes).putOpt("tick", d.lastTick?.toString())
            .put("items", JSONArray(d.items.map { i -> JSONObject().put("name", i.name).put("planned", i.planned).put("note", i.note).put("noteEdited", i.noteEdited)
                .put("sets", JSONArray(i.sets.map { JSONObject().put("w", it.weight).put("r", it.reps).put("done", it.done).put("edited", it.weightEdited).put("repsEdited", it.repsEdited) })) })).toString())
    }
    private fun read(f: File): Draft? {
        if (!f.exists()) return null
        val j = JSONObject(String(AtomicFile(f).readFully()))
        return Draft(j.getString("id"), LocalDateTime.parse(j.getString("start")), j.getBoolean("weekly"), j.getString("body"),
            j.getJSONArray("items").objects().map { i -> DraftItem(i.getString("name"), i.getBoolean("planned"),
                i.getJSONArray("sets").objects().map { DraftSet(it.getString("w"), it.getString("r"), it.getBoolean("done"), it.optBoolean("edited"), it.optBoolean("repsEdited")) }.toMutableList(), i.optString("note"), i.optBoolean("noteEdited")) }.toMutableList(),
            // Drafts from version 0.1 have none of these. Their clock had started when they were opened.
            j.optBoolean("started", true), j.optBoolean("fixed", workouts.any { it.id == j.getString("id") }), if (j.has("minutes")) j.getInt("minutes") else null, if (j.has("tick")) LocalDateTime.parse(j.getString("tick")) else null)
    }
}

fun JSONArray.objects(): List<JSONObject> = List(length()) { getJSONObject(it) }
fun JSONArray.strings(): List<String> = List(length()) { getString(it) }

data class Exercise(val name: String, val otherName: String, val equipment: String, val muscles: List<String>, val secondary: List<String>, val steps: List<String>)

class Library(c: Context) {
    val all: List<Exercise> = JSONArray(c.assets.open("exercises.json").use { it.readBytes().decodeToString() }).objects().map {
        Exercise(it.getString("n"), it.getString("a"), it.getString("e"), it.getJSONArray("m").strings(), it.getJSONArray("s").strings(), it.getJSONArray("i").strings())
    }
    private val byName = all.associateBy { it.name.lowercase() }
    fun find(name: String) = byName[name.lowercase()]

    /** Every word must appear in the name, equipment or main muscles. Name matches come first, then exercises done before. */
    fun search(q: String, used: List<String>): List<Exercise> {
        val words = q.lowercase().split(' ', '-').filter { it.isNotBlank() }
        val done = used.map { it.lowercase() }.toSet()
        val own = used.distinctBy { it.lowercase() }.filter { find(it) == null }.map { Exercise(it, "", "", emptyList(), emptyList(), emptyList()) }
        fun names(e: Exercise) = "${e.name} ${e.otherName}".lowercase()
        return (own + all).filter { e -> val t = "${names(e)} ${e.equipment} ${e.muscles.joinToString(" ")}"; words.all { it in t } }
            .sortedWith(compareBy({ e -> if (words.all { it in names(e) }) 0 else 1 }, { if (it.name.lowercase() in done) 0 else 1 }, { it.name.length }))
    }
}
