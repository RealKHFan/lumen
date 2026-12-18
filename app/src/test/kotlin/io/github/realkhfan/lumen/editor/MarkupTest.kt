package io.github.realkhfan.lumen.editor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkupTest {
    private fun dot(x: Float) = Ink(listOf(P(x, x)), 0, Size.MEDIUM)

    @Test
    fun undoAndRedoWalkThroughTheDrawing() {
        val h = History()
        assertFalse(h.canUndo)
        h.set(listOf(dot(0.1f)))
        h.set(h.marks + dot(0.2f))
        h.undo()
        assertEquals(listOf(dot(0.1f)), h.marks)
        assertTrue(h.canRedo)
        h.redo()
        assertEquals(2, h.marks.size)
        h.undo()
        h.undo()
        h.undo() // nothing left to undo: stays empty
        assertTrue(h.marks.isEmpty())
    }

    @Test
    fun drawingAfterUndoDropsTheRedo() {
        val h = History()
        h.set(listOf(dot(0.1f)))
        h.undo()
        h.set(listOf(dot(0.3f)))
        assertFalse(h.canRedo)
        h.undo()
        h.redo()
        assertEquals(listOf(dot(0.3f)), h.marks)
    }

    @Test
    fun arrowHeadPointsBackAlongTheLine() {
        // Arrow to the right: both tips sit behind the point, one above and one below.
        val h = Geometry.arrowHead(0f, 0f, 100f, 0f, 10f)
        assertEquals(100 - 10 * Math.cos(Math.PI / 6), h[0].toDouble(), 0.01)
        assertEquals(h[0], h[2], 0.01f)
        assertEquals(5f, kotlin.math.abs(h[1]), 0.01f)
        assertEquals(-h[1], h[3], 0.01f)
    }

    @Test
    fun copyGoesNextToTheOriginalWhenAndroidAllowsIt() {
        assertEquals("DCIM/Camera/", Copy.folder("DCIM/Camera/"))
        assertEquals("Pictures/Screenshots/", Copy.folder("Pictures/Screenshots/"))
        assertEquals("Pictures/", Copy.folder("Download/"))
        assertEquals("Pictures/", Copy.folder(null))
    }

    @Test
    fun copyNames() {
        assertEquals("PXL_20261218-edited.jpg", Copy.name("PXL_20261218.jpg", png = false))
        assertEquals("Screenshot_1-edited.png", Copy.name("Screenshot_1.png", png = true))
        assertEquals("PXL_1-edited.jpg", Copy.name("PXL_1-edited.jpg", png = false))
        assertEquals("Lumen-edited.jpg", Copy.name(null, png = false))
        assertEquals("Lumen-edited.jpg", Copy.name(".jpg", png = false))
    }
}
