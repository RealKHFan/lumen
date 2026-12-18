package io.github.realkhfan.lumen.editor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import io.github.realkhfan.lumen.ui.dpf
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/** Draws [marks] on a canvas where the photo fills [photo]. Used for the screen and for the saved copy. */
fun drawMarks(canvas: Canvas, marks: List<Mark>, photo: RectF, paint: Paint) {
    val side = min(photo.width(), photo.height())
    fun x(p: P) = photo.left + p.x * photo.width()
    fun y(p: P) = photo.top + p.y * photo.height()
    for (m in marks) {
        paint.reset()
        paint.isAntiAlias = true
        paint.color = m.color
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = m.size.stroke * side
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeJoin = Paint.Join.ROUND
        when (m) {
            is Ink -> if (m.points.size == 1) {
                paint.style = Paint.Style.FILL
                canvas.drawCircle(x(m.points[0]), y(m.points[0]), paint.strokeWidth / 2, paint)
            } else {
                // Curves through the midpoints, so fast strokes come out smooth instead of jagged.
                val path = Path()
                path.moveTo(x(m.points[0]), y(m.points[0]))
                for (i in 1 until m.points.size) {
                    val a = m.points[i - 1]
                    val b = m.points[i]
                    path.quadTo(x(a), y(a), (x(a) + x(b)) / 2, (y(a) + y(b)) / 2)
                }
                path.lineTo(x(m.points.last()), y(m.points.last()))
                canvas.drawPath(path, paint)
            }
            is Figure -> {
                val l = min(x(m.from), x(m.to))
                val t = min(y(m.from), y(m.to))
                val r = max(x(m.from), x(m.to))
                val b = max(y(m.from), y(m.to))
                when (m.tool) {
                    Tool.RECT -> canvas.drawRect(l, t, r, b, paint)
                    Tool.OVAL -> canvas.drawOval(l, t, r, b, paint)
                    else -> {
                        canvas.drawLine(x(m.from), y(m.from), x(m.to), y(m.to), paint)
                        if (m.tool == Tool.ARROW) {
                            val head = Geometry.arrowHead(x(m.from), y(m.from), x(m.to), y(m.to), max(paint.strokeWidth * 4, side * 0.03f))
                            canvas.drawLine(x(m.to), y(m.to), head[0], head[1], paint)
                            canvas.drawLine(x(m.to), y(m.to), head[2], head[3], paint)
                        }
                    }
                }
            }
            is Label -> {
                textPaint(paint, m, side)
                canvas.drawText(m.text, x(m.at), y(m.at) - (paint.ascent() + paint.descent()) / 2, paint)
            }
        }
    }
}

private fun textPaint(paint: Paint, label: Label, side: Float) {
    paint.style = Paint.Style.FILL
    paint.typeface = Typeface.DEFAULT_BOLD
    paint.textAlign = Paint.Align.CENTER
    paint.textSize = label.size.text * side
}

/** The photo with a drawing on top: draws with the chosen tool, colour and size. */
class MarkupView(context: Context) : View(context) {
    var bitmap: Bitmap? = null
        set(value) {
            field = value
            invalidate()
        }
    val history = History()
    var tool = Tool.PEN
    var color = 0xFF000000.toInt()
    var size = Size.MEDIUM

    /** The drawing changed (for the undo, redo and save buttons). */
    var onChanged: () -> Unit = {}

    /** Asks for text: [current] is empty for new text. Blank text from an existing label removes it. */
    var askText: (current: String, done: (String) -> Unit) -> Unit = { _, _ -> }

    private val paint = Paint()
    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val photo = RectF()
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var drawing: Mark? = null
    private var ink: ArrayList<P>? = null
    private var moving: Pair<Label, Label>? = null
    private var down = P(0f, 0f)
    private var downX = 0f
    private var downY = 0f
    private var dragged = false

    override fun onDraw(canvas: Canvas) {
        val bmp = bitmap ?: return
        fitPhoto(bmp)
        canvas.drawBitmap(bmp, null, photo, bitmapPaint)
        canvas.save()
        canvas.clipRect(photo)
        drawMarks(canvas, shown(), photo, paint)
        canvas.restore()
    }

    private fun fitPhoto(bmp: Bitmap) {
        val pad = dpf(16f)
        val s = min((width - 2 * pad) / bmp.width, (height - 2 * pad) / bmp.height)
        val w = bmp.width * s
        val h = bmp.height * s
        photo.set((width - w) / 2, (height - h) / 2, (width + w) / 2, (height + h) / 2)
    }

    private fun shown(): List<Mark> {
        var marks = history.marks
        moving?.let { (from, to) -> marks = marks.map { if (it === from) to else it } }
        drawing?.let { marks = marks + it }
        return marks
    }

    private fun toPhoto(x: Float, y: Float) =
        P(((x - photo.left) / photo.width()).coerceIn(0f, 1f), ((y - photo.top) / photo.height()).coerceIn(0f, 1f))

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val bmp = bitmap ?: return false
        if (!isEnabled) return false
        fitPhoto(bmp)
        if (photo.isEmpty) return false
        val p = toPhoto(e.x, e.y)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                down = p
                downX = e.x
                downY = e.y
                dragged = false
                when (tool) {
                    Tool.PEN -> ink = arrayListOf(p).also { drawing = Ink(it, color, size) }
                    Tool.TEXT -> moving = labelAt(e.x, e.y)?.let { it to it }
                    else -> drawing = Figure(tool, p, p, color, size)
                }
            }
            MotionEvent.ACTION_MOVE -> {
                if (hypot(e.x - downX, e.y - downY) > slop) dragged = true
                val d = drawing
                when {
                    d is Ink -> ink?.let { points ->
                        // Android batches fast moves; the in-between points keep quick strokes round.
                        for (i in 0 until e.historySize) points += toPhoto(e.getHistoricalX(i), e.getHistoricalY(i))
                        points += p
                    }
                    d is Figure -> drawing = d.copy(to = p)
                    dragged -> moving = moving?.let { (from, _) ->
                        val at = P((from.at.x + p.x - down.x).coerceIn(0f, 1f), (from.at.y + p.y - down.y).coerceIn(0f, 1f))
                        from to from.copy(at = at)
                    }
                }
            }
            MotionEvent.ACTION_UP -> {
                finishTouch()
                if (!dragged) performClick()
            }
            MotionEvent.ACTION_CANCEL -> {
                drawing = null
                moving = null
            }
        }
        invalidate()
        return true
    }

    override fun performClick(): Boolean = super.performClick()

    private fun finishTouch() {
        val d = drawing
        val m = moving
        drawing = null
        moving = null
        ink = null
        val marks = history.marks
        when {
            d is Ink -> change(marks + d)
            d is Figure -> if (dragged) change(marks + d)
            m != null && dragged -> change(marks.map { if (it === m.first) m.second else it })
            m != null -> askText(m.first.text) { text ->
                val now = history.marks
                change(if (text.isBlank()) now.filter { it !== m.first } else now.map { if (it === m.first) m.first.copy(text = text) else it })
            }
            tool == Tool.TEXT && !dragged -> askText("") { text ->
                if (text.isNotBlank()) change(history.marks + Label(text, down, color, size))
            }
        }
    }

    private fun change(marks: List<Mark>) {
        history.set(marks)
        invalidate()
        onChanged()
    }

    fun undo() {
        history.undo()
        invalidate()
        onChanged()
    }

    fun redo() {
        history.redo()
        invalidate()
        onChanged()
    }

    /** The text under a finger at (x, y), with some room around it for fingers. */
    private fun labelAt(x: Float, y: Float): Label? {
        val side = min(photo.width(), photo.height())
        val room = dpf(12f)
        return history.marks.filterIsInstance<Label>().lastOrNull { l ->
            textPaint(paint, l, side)
            val w = paint.measureText(l.text) / 2 + room
            val h = (paint.descent() - paint.ascent()) / 2 + room
            val cx = photo.left + l.at.x * photo.width()
            val cy = photo.top + l.at.y * photo.height()
            x in cx - w..cx + w && y in cy - h..cy + h
        }
    }
}
