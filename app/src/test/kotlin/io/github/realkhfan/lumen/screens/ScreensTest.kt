package io.github.realkhfan.lumen.screens

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ComponentName
import android.content.ContentUris
import android.content.Intent
import android.content.IntentFilter
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Rect
import android.os.Looper
import android.provider.MediaStore
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.realkhfan.lumen.FolderActivity
import io.github.realkhfan.lumen.LumenApp
import io.github.realkhfan.lumen.MainActivity
import io.github.realkhfan.lumen.MediaActions
import io.github.realkhfan.lumen.editor.EditorActivity
import io.github.realkhfan.lumen.editor.MarkupView
import io.github.realkhfan.lumen.viewer.ViewerActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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
import org.robolectric.shadows.ShadowAlertDialog
import org.robolectric.shadows.ShadowPopupMenu
import java.time.Duration

/**
 * Screenshots of Lumen's key screens with a fake photo library, saved to src/test/screenshots by
 * `./gradlew recordRoborazziDebug`. The fake photos are dated relative to today, so dates in the
 * pictures change from day to day: look at them, don't compare them pixel by pixel.
 * A plain `testDebugUnitTest` still runs every screen, so a crash fails the build.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w384dp-h854dp-xxhdpi")
class ScreensTest {
    private val app get() = ApplicationProvider.getApplicationContext<LumenApp>()

    private lateinit var media: FakeMediaProvider

    @Before
    fun setUp() {
        media = Robolectric.setupContentProvider(FakeMediaProvider::class.java, "media")
        shadowOf(app).grantPermissions(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO)
    }

    @Test
    fun photos() = shoot(main(), "photos")

    @Test
    @Config(qualifiers = "+night")
    fun photosDark() = shoot(main(), "photos_dark")

    @Test
    fun photosLargeText() {
        RuntimeEnvironment.setFontScale(2f)
        shoot(main(), "photos_large_text")
    }

    @Test
    fun photosScrolled() {
        val a = main()
        find(a) { it is android.widget.ListView }!!.let { (it as android.widget.ListView).setSelectionFromTop(4, 0) }
        shoot(a, "photos_scrolled")
    }

    @Test
    fun selecting() {
        val a = main()
        val firstPhoto = find(a) { it.contentDescription?.startsWith("Photo,") == true }
        assertNotNull("no thumbnail on screen", firstPhoto)
        firstPhoto!!.performLongClick()
        shoot(a, "selecting")
    }

    @Test
    fun folderFilter() {
        val a = main()
        find(a) { it is ViewGroup && it.hasOnClickListeners() && hasText(it, "All folders") }!!.performClick()
        shoot(a, "folder_filter")
    }

    @Test
    fun menu() {
        val a = main()
        find(a) { it.contentDescription == "Open menu" }!!.performClick()
        shoot(a, "menu")
    }

    @Test
    fun folders() {
        val a = main()
        find(a) { it.contentDescription == "Folders" }!!.performClick()
        shoot(a, "folders")
    }

    @Test
    fun bin() {
        val a = main()
        find(a) { it.contentDescription == "Bin" }!!.performClick()
        shoot(a, "bin")
    }

    @Test
    fun folder() {
        val intent = Intent(app, FolderActivity::class.java)
            .putExtra(FolderActivity.EXTRA_BUCKET, 2L)
            .putExtra(FolderActivity.EXTRA_NAME, "Screenshots")
        shoot(start(Robolectric.buildActivity(FolderActivity::class.java, intent)), "folder")
    }

    @Test
    fun emptyFolder() {
        // A folder whose photos all went to the bin stays open with a message (its Undo stays usable).
        val intent = Intent(app, FolderActivity::class.java)
            .putExtra(FolderActivity.EXTRA_BUCKET, 99L)
            .putExtra(FolderActivity.EXTRA_NAME, "Downloads")
        val a = start(Robolectric.buildActivity(FolderActivity::class.java, intent))
        assertNotNull("empty message missing", find(a) { it is android.widget.TextView && it.text == "This folder is empty" })
        shoot(a, "folder_empty")
    }

    @Test
    fun viewer() = shoot(viewerAt(1), "viewer")

    // Not screenshots: another app's editor on a photo Lumen may not change crashed 1.0.7
    // (Android refused to pass on write access).
    @Test
    @Config(shadows = [NoWriteAccess::class])
    fun editAsksForWriteAccessFirst() {
        addEditor()
        val a = viewerAt(1)
        editInAnotherApp(a)
        assertEquals(MediaActions.REQ_EDIT, shadowOf(a).lastIntentSenderRequest?.requestCode)
        // Android's "Allow Lumen to modify this photo?" screen opens, not an editor.
        assertEquals("create_write_request", shadowOf(a).nextStartedActivity?.action)
        // Declined: the editor still opens, read-only, so it can save a copy.
        @Suppress("DEPRECATION") // the only way to answer a startIntentSenderForResult, which Lumen uses like MediaStore asks
        shadowOf(a).callOnActivityResult(MediaActions.REQ_EDIT, Activity.RESULT_CANCELED, null)
        val edit = editIntent(a)
        assertEquals(Intent.FLAG_GRANT_READ_URI_PERMISSION, edit.flags and READ_WRITE)
    }

    @Test
    fun editPassesOnWriteAccessLumenHas() {
        addEditor()
        val a = viewerAt(1)
        editInAnotherApp(a)
        assertNull("asked Android without need", shadowOf(a).lastIntentSenderRequest)
        assertEquals(READ_WRITE, editIntent(a).flags and READ_WRITE)
    }

    @Test
    fun editOpensLumensEditor() {
        val a = viewerAt(1)
        find(a) { it.contentDescription == "Edit" }!!.performClick()
        val started = shadowOf(a).nextStartedActivity
        assertEquals(EditorActivity::class.java.name, started?.component?.className)
        assertEquals(1L, ContentUris.parseId(started!!.data!!))
    }

    @Test
    fun editor() {
        val a = editorAt(1)
        val canvas = find(a) { it is MarkupView } as MarkupView
        tap(a, "Red")
        drag(canvas, 0.12f to 0.7f, 0.2f to 0.55f, 0.3f to 0.75f, 0.4f to 0.6f, 0.5f to 0.8f)
        tap(a, "Black")
        tap(a, "Arrow")
        drag(canvas, 0.55f to 0.85f, 0.7f to 0.6f, 0.82f to 0.4f)
        tap(a, "Blue")
        tap(a, "Size: Medium")
        tap(a, "Oval")
        drag(canvas, 0.62f to 0.08f, 0.8f to 0.2f, 0.95f to 0.36f)
        tap(a, "White")
        tap(a, "Text")
        drag(canvas, 0.35f to 0.25f)
        val dialog = ShadowAlertDialog.getLatestAlertDialog() as AlertDialog
        (find(dialog.window!!.decorView) { it is EditText } as EditText).setText("Sunset")
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        shadowOf(Looper.getMainLooper()).idle() // dialog buttons answer on the next main-thread turn
        assertEquals(listOf("Ink", "Figure", "Figure", "Label"), canvas.history.marks.map { it.javaClass.simpleName })
        shoot(a, "editor")
    }

    @Test
    fun editorSavesACopy() {
        val a = editorAt(1)
        val canvas = find(a) { it is MarkupView } as MarkupView
        tap(a, "Size: Medium")
        tap(a, "Rectangle")
        drag(canvas, 0.2f to 0.2f, 0.5f to 0.5f, 0.8f to 0.8f)
        find(a) { it is TextView && it.text == "Save copy" }!!.performClick()
        settle()
        assertEquals(Activity.RESULT_OK, shadowOf(a).resultCode)
        val (id, row) = media.saved.entries.single()
        assertEquals("PXL_1-edited.jpg", row.getAsString(MediaStore.MediaColumns.DISPLAY_NAME))
        assertEquals("DCIM/Camera/", row.getAsString(MediaStore.MediaColumns.RELATIVE_PATH))
        assertEquals(0, row.getAsInteger(MediaStore.MediaColumns.IS_PENDING))
        // The copy is the full photo with the black rectangle drawn on it.
        val copy = BitmapFactory.decodeFile(media.savedFile(id).path)
        assertEquals(400 to 300, copy.width to copy.height)
        val edge = copy.getPixel((0.2f * 400).toInt(), 150)
        assertTrue("rectangle missing: ${Integer.toHexString(edge)}", Color.red(edge) < 60 && Color.green(edge) < 60 && Color.blue(edge) < 60)
        val inside = copy.getPixel(200, 150)
        assertTrue("photo missing inside the rectangle", Color.red(inside) + Color.green(inside) + Color.blue(inside) > 200)
    }

    @Test
    fun noAccess() {
        shadowOf(app).denyPermissions(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO)
        shoot(start(Robolectric.buildActivity(MainActivity::class.java)), "no_access")
    }

    // ------------------------------------------------------------------ helpers

    private fun main(): Activity = start(Robolectric.buildActivity(MainActivity::class.java))

    private fun viewerAt(id: Long): Activity {
        val intent = Intent(app, ViewerActivity::class.java)
            .putExtra(ViewerActivity.EXTRA_SOURCE, ViewerActivity.SOURCE_LIBRARY)
            .putExtra(ViewerActivity.EXTRA_START_ID, id)
            .putExtra(ViewerActivity.EXTRA_FROM, Rect(0, 300, 280, 580))
        return start(Robolectric.buildActivity(ViewerActivity::class.java, intent))
    }

    private fun editorAt(id: Long): Activity {
        val photo = ContentUris.withAppendedId(MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL), id)
        return start(Robolectric.buildActivity(EditorActivity::class.java, Intent(app, EditorActivity::class.java).setDataAndType(photo, "image/jpeg")))
    }

    private fun tap(a: Activity, description: String) = find(a) { it.contentDescription == description }!!.performClick()

    /** A finger on the photo, through [points] given as shares of the photo's width and height. */
    private fun drag(canvas: MarkupView, vararg points: Pair<Float, Float>) {
        val bmp = canvas.bitmap!!
        val pad = 16 * canvas.resources.displayMetrics.density
        val s = minOf((canvas.width - 2 * pad) / bmp.width, (canvas.height - 2 * pad) / bmp.height)
        val left = (canvas.width - bmp.width * s) / 2
        val top = (canvas.height - bmp.height * s) / 2
        fun event(action: Int, p: Pair<Float, Float>, t: Long) =
            MotionEvent.obtain(0, t, action, left + p.first * bmp.width * s, top + p.second * bmp.height * s, 0)
        canvas.dispatchTouchEvent(event(MotionEvent.ACTION_DOWN, points.first(), 0))
        points.drop(1).forEachIndexed { i, p -> canvas.dispatchTouchEvent(event(MotionEvent.ACTION_MOVE, p, 16L * (i + 1))) }
        canvas.dispatchTouchEvent(event(MotionEvent.ACTION_UP, points.last(), 16L * points.size))
    }

    /** Another app's editor, from the viewer's ⋮ menu. */
    private fun editInAnotherApp(a: Activity) {
        find(a) { it.contentDescription == "More options" }!!.performClick()
        val menu = ShadowPopupMenu.getLatestPopupMenu().menu
        val item = (0 until menu.size()).map { menu.getItem(it) }.single { it.title == "Edit in another app" }
        menu.performIdentifierAction(item.itemId, 0)
    }

    /** An installed photo editor, so Lumen has somewhere to send the photo. */
    private fun addEditor() {
        val editor = ComponentName("org.example.editor", "org.example.editor.Editor")
        shadowOf(app.packageManager).addActivityIfNotPresent(editor)
        shadowOf(app.packageManager).addIntentFilterForActivity(editor, IntentFilter(Intent.ACTION_EDIT).apply { addDataType("image/*") })
    }

    /** The edit request inside the "Edit with" chooser Lumen just opened. */
    private fun editIntent(a: Activity): Intent {
        val chooser = shadowOf(a).nextStartedActivity
        assertNotNull("no editor opened", chooser)
        return chooser.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)!!.also { assertEquals(Intent.ACTION_EDIT, it.action) }
    }

    private fun <T : Activity> start(controller: ActivityController<T>): T {
        val activity = controller.setup().get()
        settle()
        return activity
    }

    /** Waits until Lumen's loader threads (media list, thumbnails, pictures) are idle and animations end. */
    private fun settle() {
        var quiet = 0
        repeat(400) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
            Thread.sleep(25)
            val busy = Thread.getAllStackTraces().keys.any { it.name.startsWith("lumen-") && it.state == Thread.State.RUNNABLE }
            quiet = if (busy) 0 else quiet + 1
            if (quiet >= 8) return
        }
    }

    private fun shoot(activity: Activity, name: String) {
        settle()
        activity.window.decorView.captureRoboImage("src/test/screenshots/$name.png")
    }

    private fun find(activity: Activity, match: (View) -> Boolean): View? = find(activity.window.decorView, match)

    private fun find(root: View, match: (View) -> Boolean): View? {
        if (root.isShown && match(root)) return root
        if (root is ViewGroup) for (i in 0 until root.childCount) find(root.getChildAt(i), match)?.let { return it }
        return null
    }

    private fun hasText(v: View, text: String): Boolean = when (v) {
        is android.widget.TextView -> v.text?.toString() == text
        is ViewGroup -> (0 until v.childCount).any { hasText(v.getChildAt(it), text) }
        else -> false
    }

    private companion object {
        const val READ_WRITE = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
    }
}
