package io.github.realkhfan.lumen.editor

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/** A point on the photo, 0..1 across and down, so a drawing fits the photo at any size. */
data class P(val x: Float, val y: Float)

enum class Tool { PEN, LINE, ARROW, RECT, OVAL, TEXT }

/** Line and text sizes, as a share of the photo's shorter side. */
enum class Size(val stroke: Float, val text: Float) {
    THIN(0.005f, 0.04f),
    MEDIUM(0.01f, 0.06f),
    THICK(0.02f, 0.09f),
}

sealed interface Mark {
    val color: Int
    val size: Size
}

/** A freehand pen line; a single point is a dot. */
data class Ink(val points: List<P>, override val color: Int, override val size: Size) : Mark

/** A line, arrow, rectangle or oval dragged from [from] to [to]. */
data class Figure(val tool: Tool, val from: P, val to: P, override val color: Int, override val size: Size) : Mark

/** Text centred on [at]. */
data class Label(val text: String, val at: P, override val color: Int, override val size: Size) : Mark

/** Every state of the drawing, for undo and redo. */
class History {
    private val states = mutableListOf<List<Mark>>(emptyList())
    private var index = 0

    val marks: List<Mark> get() = states[index]
    val canUndo: Boolean get() = index > 0
    val canRedo: Boolean get() = index < states.lastIndex

    /** A new state; anything that was undone can no longer be redone. */
    fun set(marks: List<Mark>) {
        while (states.lastIndex > index) states.removeAt(states.lastIndex)
        states += marks
        index++
    }

    fun undo() {
        if (canUndo) index--
    }

    fun redo() {
        if (canRedo) index++
    }
}

object Geometry {
    /** The two tips of an arrow head at (tx, ty), [length] long, for an arrow coming from (fx, fy). */
    fun arrowHead(fx: Float, fy: Float, tx: Float, ty: Float, length: Float): FloatArray {
        val back = atan2(fy - ty, fx - tx)
        val spread = (PI / 6).toFloat()
        return floatArrayOf(
            tx + length * cos(back + spread), ty + length * sin(back + spread),
            tx + length * cos(back - spread), ty + length * sin(back - spread),
        )
    }
}

/** Where the edited copy goes and what it's called. */
object Copy {
    /** The original's folder when Android allows photos there (DCIM, Pictures), otherwise Pictures. */
    fun folder(relativePath: String?): String =
        relativePath?.takeIf { it.startsWith("DCIM/") || it.startsWith("Pictures/") } ?: "Pictures/"

    /** PXL_1.jpg becomes PXL_1-edited.jpg, also when editing that copy again (Android numbers repeats). */
    fun name(original: String?, png: Boolean): String {
        val base = original?.substringBeforeLast('.')?.removeSuffix("-edited")?.takeIf { it.isNotBlank() } ?: "Lumen"
        return "$base-edited." + if (png) "png" else "jpg"
    }
}
