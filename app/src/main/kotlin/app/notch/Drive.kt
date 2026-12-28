package app.notch

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import java.util.concurrent.Executors

/**
 * Keeps one CSV file in Drive the same as the phone's copy. The file is reached through Android's file picker,
 * so the app has access to that file only and needs no Google sign-in of its own. The phone's copy always wins.
 */
object Drive {
    private val worker = Executors.newSingleThreadExecutor()
    private const val DRIVE = "com.google.android.apps.docs"
    fun isDrive(uri: String) = Uri.parse(uri).authority.orEmpty().startsWith(DRIVE)

    fun background(work: () -> Unit) { worker.execute(work) }

    /** Remembers the chosen file. An existing file's workouts are added to the phone first. Returns how many were added. Throws if it's some other kind of file. */
    fun link(c: Context, uri: Uri, existing: Boolean): Int {
        val store = Store.get(c)
        c.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        val added = if (existing) store.merge(Csv.read(read(c, uri).decodeToString())) else 0
        store.driveUri = uri.toString()
        store.driveName = c.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } ?: "workouts.csv"
        store.unsaved = true; store.savedAt = 0; store.driveError = null
        return added
    }

    private fun read(c: Context, uri: Uri) = (c.contentResolver.openInputStream(uri) ?: error("The file didn't open.")).use { it.readBytes() }

    /** Writes the file, then reads it back to check. True when nothing is left to save. */
    @Synchronized fun push(c: Context): Boolean {
        val store = Store.get(c)
        val uri = Uri.parse(store.driveUri ?: return true)
        if (!store.unsaved) return true
        val text = store.csv(); val bytes = text.toByteArray()
        try {
            (c.contentResolver.openOutputStream(uri, "wt") ?: error("The file didn't open.")).use { it.write(bytes) }
            if (!read(c, uri).contentEquals(bytes)) { Thread.sleep(2000); check(read(c, uri).contentEquals(bytes)) { "The file didn't match after saving." } }
            store.savedAt = System.currentTimeMillis(); store.driveError = null
            if (store.csv() == text) store.unsaved = false
            return !store.unsaved
        } catch (e: Exception) {
            store.driveError = if (e is SecurityException || e is java.io.FileNotFoundException) "Couldn't open the file. If this keeps happening when you're online, choose it again." else e.message ?: e.javaClass.simpleName
            return false
        }
    }

    /** Saves now, or when the phone is next online if that fails. */
    fun sync(c: Context, then: () -> Unit = {}) {
        val app = c.applicationContext
        background { if (!push(app)) retryLater(app); then() }
    }

    private fun retryLater(c: Context) {
        c.getSystemService(JobScheduler::class.java).schedule(JobInfo.Builder(1, ComponentName(c, DriveRetryJob::class.java))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setMinimumLatency(60_000).setBackoffCriteria(10 * 60_000, JobInfo.BACKOFF_POLICY_EXPONENTIAL).build())
    }
}

class DriveRetryJob : JobService() {
    override fun onStartJob(p: JobParameters): Boolean { Drive.background { jobFinished(p, !Drive.push(applicationContext)) }; return true }
    override fun onStopJob(p: JobParameters) = true
}
