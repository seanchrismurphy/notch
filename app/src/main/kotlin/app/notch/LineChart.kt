package app.notch

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.view.MotionEvent
import android.view.View
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor

data class Point(val date: LocalDate, val value: Double, val about: String)

/** One line. Every chart on the page gets the same date range, so they can be read against each other. */
@SuppressLint("ViewConstructor")
class LineChart(c: Context, private val points: List<Point>, private val from: LocalDate, to: LocalDate, private val line: Int, private val surface: Int, private val label: Int, private val grid: Int, private val smallest: Double, private val picked: (Point) -> Unit) : View(c) {
    private val d = resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val days = ChronoUnit.DAYS.between(from, to).coerceAtLeast(1).toFloat()
    private val step: Double; private val low: Double; private val high: Double
    private var chosen = points.last()
    private val dates = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
    private val ends = from.format(dates) to to.format(dates)

    init {
        // At least 5 kg (or 4 reps) tall, so that a small wobble doesn't look like a cliff.
        var a = points.minOf { it.value }; var b = points.maxOf { it.value }
        if (b - a < 2 * smallest) { val mid = (a + b) / 2; a = mid - smallest; b = mid + smallest }
        step = listOf(smallest, 5.0, 10.0, 20.0, 50.0, 100.0).firstOrNull { (b - a) / it <= 3 } ?: 200.0
        low = floor(a / step) * step; high = ceil(b / step) * step
    }
    private val left get() = 44 * d
    private fun x(q: Point) = left + ChronoUnit.DAYS.between(from, q.date) / days * (width - left - 8 * d)
    private fun y(v: Double) = (8 * d + (high - v) / (high - low) * (height - 34 * d)).toFloat()

    override fun onDraw(cv: Canvas) {
        p.textSize = 12 * resources.displayMetrics.scaledDensity
        var v = low
        while (v <= high + 0.01) {
            p.style = Paint.Style.STROKE; p.strokeWidth = d; p.color = grid; cv.drawLine(left, y(v), width.toFloat(), y(v), p)
            p.style = Paint.Style.FILL; p.color = label; p.textAlign = Paint.Align.RIGHT; cv.drawText(showNumber(v), left - 8 * d, y(v) + p.textSize * .35f, p); v += step
        }
        p.textAlign = Paint.Align.LEFT; cv.drawText(ends.first, left, height - 4 * d, p)
        p.textAlign = Paint.Align.RIGHT; cv.drawText(ends.second, width.toFloat(), height - 4 * d, p)
        p.color = grid; p.strokeWidth = 1.5f * d; cv.drawLine(x(chosen), y(high), x(chosen), y(low), p)
        val path = Path(); points.forEachIndexed { i, q -> if (i == 0) path.moveTo(x(q), y(q.value)) else path.lineTo(x(q), y(q.value)) }
        p.style = Paint.Style.STROKE; p.color = line; p.strokeWidth = 2 * d; p.strokeJoin = Paint.Join.ROUND; cv.drawPath(path, p)
        p.style = Paint.Style.FILL
        for (q in if (points.size <= 26) points else listOf(chosen)) {
            val r = (if (q === chosen) 5.5f else 4f) * d
            p.color = surface; cv.drawCircle(x(q), y(q.value), r + 2 * d, p); p.color = line; cv.drawCircle(x(q), y(q.value), r, p)
        }
    }
    @SuppressLint("ClickableViewAccessibility") override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.action == MotionEvent.ACTION_DOWN || e.action == MotionEvent.ACTION_MOVE) {
            val q = points.minBy { abs(x(it) - e.x) }; if (q !== chosen) { chosen = q; picked(q); invalidate() }
        }
        return true
    }
}
