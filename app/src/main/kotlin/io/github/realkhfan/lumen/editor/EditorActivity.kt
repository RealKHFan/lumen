package io.github.realkhfan.lumen.editor

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.LayerDrawable
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import io.github.realkhfan.lumen.R
import io.github.realkhfan.lumen.compat.BackHandler
import io.github.realkhfan.lumen.lumen
import io.github.realkhfan.lumen.ui.Ui
import io.github.realkhfan.lumen.ui.dp
import io.github.realkhfan.lumen.ui.dpf
import io.github.realkhfan.lumen.ui.onSystemInsets
import java.io.IOException
import kotlin.math.max

/**
 * Draw, add shapes and write text on a photo, then save it as a copy.
 * Opened with the photo as data and its type; returns RESULT_OK once the copy is saved.
 */
class EditorActivity : Activity() {
    private lateinit var markup: MarkupView
    private lateinit var undo: View
    private lateinit var redo: View
    private lateinit var save: TextView
    private lateinit var sizeDot: View
    private lateinit var sizeButton: View
    private lateinit var back: BackHandler
    private val tools = LinkedHashMap<Tool, View>()
    private val swatches = LinkedHashMap<Int, View>()
    private var saving = false

    // shortcut: a drawing isn't kept if Android closes Lumen in the background mid-edit (rotation is fine);
    // keep the marks in onSaveInstanceState if that turns out to happen.
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val uri = intent.data
        if (uri == null || uri.scheme != ContentResolver.SCHEME_CONTENT) {
            finish()
            return
        }
        Ui.setupWindow(this, darkBackground = true)
        back = BackHandler(this) { close() }
        back.enabled = true
        setContentView(buildUi(uri))
        pickTool(Tool.PEN)
        pickColor(COLORS[0].first)
        showSize()
        refresh()
        load(uri)
    }

    private fun buildUi(uri: Uri): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
        }
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(4), dp(8), dp(4))
        }
        top.addView(Ui.iconButton(this, R.drawable.ic_close, Color.WHITE, getString(R.string.editor_close)) { close() })
        top.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        undo = Ui.iconButton(this, R.drawable.ic_undo, Color.WHITE, getString(R.string.undo)) { markup.undo() }
        redo = Ui.iconButton(this, R.drawable.ic_redo, Color.WHITE, getString(R.string.editor_redo)) { markup.redo() }
        save = Ui.filledButton(this, getString(R.string.editor_save), Color.WHITE, Color.BLACK) { save(uri) }
        top.addView(undo)
        top.addView(redo)
        top.addView(save, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(8) })
        root.addView(top)

        markup = MarkupView(this).apply {
            contentDescription = getString(R.string.editor_canvas)
            onChanged = { refresh() }
            askText = { current, done -> promptText(current, done) }
        }
        root.addView(markup, LinearLayout.LayoutParams(-1, 0, 1f))

        val toolRow = mutableListOf<View>()
        for ((tool, icon, label) in TOOLS) {
            toolRow += Ui.iconButton(this, icon, Color.WHITE, getString(label)) { pickTool(tool) }.also { tools[tool] = it }
        }
        sizeDot = View(this)
        sizeButton = FrameLayout(this).apply {
            background = Ui.pressable(null, 0x33FFFFFF, dpf(24f))
            addView(sizeDot)
            setOnClickListener {
                markup.size = Size.entries[(markup.size.ordinal + 1) % Size.entries.size]
                showSize()
            }
        }
        toolRow += sizeButton.apply { layoutParams = LinearLayout.LayoutParams(dp(48), dp(48)) }
        root.addView(row(toolRow))
        root.addView(row(COLORS.map { (color, name) ->
            View(this).apply {
                contentDescription = getString(name)
                layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
                setOnClickListener { pickColor(color) }
            }.also { swatches[color] = it }
        }))

        root.onSystemInsets { ins -> root.setPadding(ins.left, ins.top, ins.right, ins.bottom + dp(8)) }
        return root
    }

    /** A centred row that scrolls sideways when it doesn't fit (large display size). */
    private fun row(views: List<View>) = HorizontalScrollView(this).apply {
        isHorizontalScrollBarEnabled = false
        isFillViewport = true
        addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER
            views.forEach { addView(it) }
        }, FrameLayout.LayoutParams(-1, -2))
    }

    private fun pickTool(tool: Tool) {
        markup.tool = tool
        for ((t, v) in tools) {
            v.isSelected = t == tool
            v.background = Ui.pressable(if (t == tool) Ui.rounded(0x40FFFFFF, dpf(24f)) else null, 0x33FFFFFF, dpf(24f))
        }
    }

    private fun pickColor(color: Int) {
        markup.color = color
        for ((c, v) in swatches) {
            v.isSelected = c == color
            v.background = swatch(c, c == color)
        }
    }

    /** A colour dot; the chosen one gets a white ring with a gap, so it shows on black and on white. */
    private fun swatch(color: Int, chosen: Boolean): Drawable {
        val dot = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(color)
            setStroke(max(1, dp(1)), 0x66FFFFFF)
        }
        if (!chosen) return InsetDrawable(dot, dp(11))
        val ring = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setStroke(dp(2), Color.WHITE)
        }
        return LayerDrawable(arrayOf(InsetDrawable(ring, dp(6)), InsetDrawable(dot, dp(11))))
    }

    private fun showSize() {
        val d = dp(SIZE_DOTS[markup.size.ordinal])
        sizeDot.layoutParams = FrameLayout.LayoutParams(d, d, Gravity.CENTER)
        sizeDot.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.WHITE)
        }
        sizeButton.contentDescription = getString(R.string.editor_size, getString(SIZE_NAMES[markup.size.ordinal]))
        sizeButton.tooltipText = sizeButton.contentDescription
    }

    /** Undo, redo and save show whether they can do anything. */
    private fun refresh() {
        val h = markup.history
        undo.isEnabled = h.canUndo && !saving
        redo.isEnabled = h.canRedo && !saving
        save.isEnabled = h.marks.isNotEmpty() && !saving
        markup.isEnabled = !saving
        for (v in listOf(undo, redo, save)) v.alpha = if (v.isEnabled) 1f else 0.38f
        save.text = getString(if (saving) R.string.editor_saving else R.string.editor_save)
    }

    private fun load(uri: Uri) {
        val app = lumen
        val maxDim = max(resources.displayMetrics.widthPixels, resources.displayMetrics.heightPixels)
        app.decoder.execute {
            val bitmap: Bitmap? = try {
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(contentResolver, uri)) { decoder, info, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    val long = max(info.size.width, info.size.height)
                    if (long > maxDim) {
                        val s = maxDim.toFloat() / long
                        decoder.setTargetSize(max(1, (info.size.width * s).toInt()), max(1, (info.size.height * s).toInt()))
                    }
                }
            } catch (e: IOException) {
                null
            } catch (e: RuntimeException) {
                null
            }
            app.main.post {
                if (isFinishing || isDestroyed) return@post
                if (bitmap == null) {
                    Toast.makeText(this, R.string.editor_open_failed, Toast.LENGTH_LONG).show()
                    finish()
                } else {
                    markup.bitmap = bitmap
                }
            }
        }
    }

    private fun save(uri: Uri) {
        if (saving || markup.history.marks.isEmpty()) return
        saving = true
        refresh()
        val marks = markup.history.marks
        val mime = intent.type ?: "image/jpeg"
        val app = lumen
        app.decoder.execute {
            val copy = try {
                SaveCopy.save(contentResolver, uri, mime, marks)
            } catch (e: Exception) {
                null
            } catch (e: OutOfMemoryError) {
                null
            }
            app.main.post {
                if (copy != null) {
                    app.repo.reloadNow()
                    setResult(RESULT_OK)
                    finish()
                } else if (!isDestroyed) {
                    saving = false
                    refresh()
                    Toast.makeText(this, R.string.editor_save_failed, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun promptText(current: String, done: (String) -> Unit) {
        val field = EditText(this).apply {
            setText(current)
            setSelection(text.length)
            hint = getString(R.string.editor_text_hint)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            imeOptions = EditorInfo.IME_ACTION_DONE
        }
        val box = FrameLayout(this).apply {
            setPadding(dp(24), dp(8), dp(24), 0)
            addView(field)
        }
        val builder = AlertDialog.Builder(this)
            .setTitle(if (current.isEmpty()) R.string.editor_add_text else R.string.editor_change_text)
            .setView(box)
            .setPositiveButton(R.string.editor_done) { _, _ -> done(field.text.toString().trim()) }
            .setNegativeButton(android.R.string.cancel, null)
        if (current.isNotEmpty()) builder.setNeutralButton(R.string.editor_remove_text) { _, _ -> done("") }
        val dialog = builder.create()
        field.setOnEditorActionListener { _, _, _ ->
            dialog.dismiss()
            done(field.text.toString().trim())
            true
        }
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        dialog.show()
        field.requestFocus()
    }

    /** Leaving with a drawing asks first, so a stray back swipe doesn't lose it. */
    private fun close() {
        if (saving) return
        if (markup.history.marks.isEmpty()) {
            finish()
            return
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.editor_discard_title)
            .setPositiveButton(R.string.editor_discard) { _, _ -> finish() }
            .setNegativeButton(R.string.editor_keep_editing, null)
            .show()
    }

    @Deprecated("Android 12 back handling; Android 13+ uses BackHandler")
    @Suppress("DEPRECATION")
    @SuppressLint("GestureBackNavigation") // only reached on Android 12; 13+ uses BackHandler
    override fun onBackPressed() {
        if (!back.handleLegacy()) super.onBackPressed()
    }

    companion object {
        private val TOOLS = listOf(
            Triple(Tool.PEN, R.drawable.ic_draw, R.string.editor_pen),
            Triple(Tool.LINE, R.drawable.ic_line, R.string.editor_line),
            Triple(Tool.ARROW, R.drawable.ic_arrow, R.string.editor_arrow),
            Triple(Tool.RECT, R.drawable.ic_rectangle, R.string.editor_rectangle),
            Triple(Tool.OVAL, R.drawable.ic_oval, R.string.editor_oval),
            Triple(Tool.TEXT, R.drawable.ic_text, R.string.editor_text),
        )

        /** Black first: it's the default. */
        private val COLORS = listOf(
            0xFF000000.toInt() to R.string.color_black,
            0xFFFFFFFF.toInt() to R.string.color_white,
            0xFFE53935.toInt() to R.string.color_red,
            0xFFFB8C00.toInt() to R.string.color_orange,
            0xFFFDD835.toInt() to R.string.color_yellow,
            0xFF43A047.toInt() to R.string.color_green,
            0xFF1E88E5.toInt() to R.string.color_blue,
            0xFF8E24AA.toInt() to R.string.color_purple,
        )

        private val SIZE_DOTS = intArrayOf(6, 11, 17)
        private val SIZE_NAMES = intArrayOf(R.string.editor_size_thin, R.string.editor_size_medium, R.string.editor_size_thick)
    }
}
