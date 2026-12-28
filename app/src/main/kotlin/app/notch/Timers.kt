package app.notch

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.VibratorManager
import java.time.LocalDateTime
import java.time.ZoneId

/** The two things that must happen even when the app isn't open: the end of a rest, and closing a forgotten workout. */
object Timers {
    const val IDLE = 6 * 60 * 60_000L
    private const val REST = "app.notch.REST"
    private const val CLOSE = "app.notch.CLOSE"
    private const val CHANNEL = "rest"
    /** True while the app is on screen, where a buzz is enough. */
    var onScreen = false

    private fun pending(c: Context, action: String) =
        PendingIntent.getBroadcast(c, 0, Intent(c, TimerReceiver::class.java).setAction(action), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    private fun alarms(c: Context) = c.getSystemService(AlarmManager::class.java)
    private fun notes(c: Context) = c.getSystemService(NotificationManager::class.java)

    fun rest(c: Context, end: Long) {
        Store.get(c).restEnd = end; notes(c).cancel(1)
        alarms(c).setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, end, pending(c, REST))
    }
    fun stopRest(c: Context) { Store.get(c).restEnd = 0; alarms(c).cancel(pending(c, REST)); notes(c).cancel(1) }

    /** Called when the app leaves the screen. While it's open, the app checks for itself. */
    fun closeLater(c: Context) = alarms(c).setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, Store.get(c).activeAt + IDLE, pending(c, CLOSE))

    /**
     * Closes the workout in progress if it hasn't been touched for six hours. Ticked sets are saved to the day it started, and
     * its length runs to the last tick. The whole thing is also kept in [Store.closed], so that nothing typed is lost.
     */
    fun closeIfIdle(c: Context, now: Long = System.currentTimeMillis()): Boolean {
        val store = Store.get(c)
        if (!store.hasDraft || now - store.activeAt < IDLE) return false
        val d = store.loadDraft() ?: return false
        if (!d.fixed) { d.minutes = d.lastTick?.let { Logic.minutes(d.start, it) }; d.fixed = true }
        val w = Logic.finish(d, d.start)
        if (w != null) store.save(w)
        if (w != null || Logic.unticked(d).isNotEmpty() || Logic.strayNotes(d).isNotEmpty() || d.bodyweight.isNotBlank()) store.closed = d
        store.saveDraft(null); stopRest(c)
        if (w != null && store.driveUri != null) Drive.retryLater(c)
        return true
    }

    fun restOver(c: Context) {
        if (Store.get(c).restEnd == 0L) return
        if (onScreen || c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            c.getSystemService(VibratorManager::class.java).defaultVibrator.vibrate(
                VibrationEffect.createWaveform(longArrayOf(0, 300, 150, 300), -1), VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM))
            return
        }
        notes(c).createNotificationChannel(NotificationChannel(CHANNEL, "Rest timer", NotificationManager.IMPORTANCE_HIGH).apply { enableVibration(true); vibrationPattern = longArrayOf(0, 300, 150, 300) })
        val open = PendingIntent.getActivity(c, 0, Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)
        notes(c).notify(1, Notification.Builder(c, CHANNEL).setSmallIcon(R.drawable.timer).setContentTitle("Rest over").setContentText("Time for your next set.")
            .setContentIntent(open).setAutoCancel(true).setTimeoutAfter(10 * 60_000).build())
    }
    fun clearNotice(c: Context) = notes(c).cancel(1)

    fun millis(t: LocalDateTime) = t.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    /** 1:05, or 1:02:05 past an hour. */
    fun clock(ms: Long): String { val s = (ms / 1000).coerceAtLeast(0); return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60) }

    fun receive(c: Context, action: String?) { if (action == REST) restOver(c) else if (action == CLOSE && !onScreen && !closeIfIdle(c) && Store.get(c).hasDraft) closeLater(c) }
}

class TimerReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) = Timers.receive(c.applicationContext, i.action)
}
