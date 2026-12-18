package io.github.realkhfan.lumen.editor

import android.content.ContentResolver
import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import android.provider.MediaStore
import android.provider.MediaStore.MediaColumns
import android.provider.OpenableColumns
import io.github.realkhfan.lumen.data.MediaRepo
import java.io.IOException

/** Saves the photo with the drawing on it as a new picture next to the original. The original is never changed. */
object SaveCopy {
    /** Runs on a background thread. Returns the new picture. */
    @Throws(IOException::class)
    fun save(resolver: ContentResolver, source: Uri, mime: String, marks: List<Mark>): Uri {
        val (name, path) = describe(resolver, source)
        // Full size; a photo too big for memory is saved at half size rather than not at all.
        val bitmap = try {
            decode(resolver, source, 1)
        } catch (e: OutOfMemoryError) {
            decode(resolver, source, 2)
        }
        try {
            drawMarks(Canvas(bitmap), marks, RectF(0f, 0f, bitmap.width.toFloat(), bitmap.height.toFloat()), Paint())
            // Screenshots stay sharp as PNG; photos become JPEG. The copy carries no camera details or location.
            val png = mime == "image/png"
            val values = ContentValues().apply {
                put(MediaColumns.DISPLAY_NAME, Copy.name(name, png))
                put(MediaColumns.MIME_TYPE, if (png) "image/png" else "image/jpeg")
                put(MediaColumns.RELATIVE_PATH, Copy.folder(path))
                put(MediaColumns.IS_PENDING, 1)
            }
            val out = resolver.insert(MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values)
                ?: throw IOException("Android didn't create the copy")
            try {
                val stream = resolver.openOutputStream(out) ?: throw IOException("Can't write the copy")
                stream.use {
                    if (!bitmap.compress(if (png) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, 95, it)) {
                        throw IOException("Can't encode the copy")
                    }
                }
                resolver.update(out, ContentValues().apply { put(MediaColumns.IS_PENDING, 0) }, null, null)
            } catch (e: Exception) {
                // No half-written copy left behind.
                resolver.delete(out, null, null)
                throw e
            }
            return out
        } finally {
            bitmap.recycle()
        }
    }

    private fun decode(resolver: ContentResolver, uri: Uri, sample: Int): Bitmap =
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { decoder, _, _ ->
            decoder.isMutableRequired = true
            decoder.setTargetSampleSize(sample)
        }

    /** The original's file name and folder, when Android tells. */
    private fun describe(resolver: ContentResolver, uri: Uri): Pair<String?, String?> {
        val media = MediaRepo.isMediaUri(uri)
        val columns = if (media) arrayOf(MediaColumns.DISPLAY_NAME, MediaColumns.RELATIVE_PATH) else arrayOf(OpenableColumns.DISPLAY_NAME)
        return try {
            resolver.query(uri, columns, null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) to (if (media) c.getString(1) else null) else null
            } ?: (null to null)
        } catch (e: RuntimeException) {
            null to null
        }
    }
}
