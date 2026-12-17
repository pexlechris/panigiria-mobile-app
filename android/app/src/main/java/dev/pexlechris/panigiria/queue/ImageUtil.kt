package dev.pexlechris.panigiria.queue

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import kotlin.math.max
import kotlin.math.roundToInt

class InvalidImageException(message: String) : Exception(message)

object ImageUtil {
    const val MAX_SIDE = 1600
    const val QUALITY = 75
    private const val THUMB_SIDE = 320

    fun copyUri(context: Context, uri: Uri, dest: File) {
        dest.parentFile?.mkdirs()
        val input = context.contentResolver.openInputStream(uri) ?: throw IOException("Δεν ήταν δυνατό το άνοιγμα της εικόνας")
        input.use { inp -> FileOutputStream(dest).use { out -> inp.copyTo(out) } }
    }

    /**
     * Decodes [src], fixes rotation, scales the longest side to [MAX_SIDE] and writes
     * a lossy WebP to [outWebp] plus a small thumbnail to [outThumb].
     */
    fun compress(src: File, outWebp: File, outThumb: File?) {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(src.path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            throw InvalidImageException("Το αρχείο δεν είναι αναγνωρίσιμη εικόνα")
        }

        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= MAX_SIDE) sample *= 2

        val decoded = BitmapFactory.decodeFile(src.path, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: throw InvalidImageException("Αποτυχία ανάγνωσης εικόνας")
        val rotated = applyExifRotation(src, decoded)
        val scaled = scaleToMax(rotated, MAX_SIDE)

        write(scaled, outWebp, QUALITY)
        if (outThumb != null) write(scaleToMax(scaled, THUMB_SIDE), outThumb, 70)
    }

    private fun applyExifRotation(src: File, bitmap: Bitmap): Bitmap {
        val degrees = runCatching {
            when (ExifInterface(src.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
        }.getOrDefault(0f)
        if (degrees == 0f) return bitmap
        val matrix = Matrix().apply { postRotate(degrees) }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }

    private fun scaleToMax(bitmap: Bitmap, maxSide: Int): Bitmap {
        val longest = max(bitmap.width, bitmap.height)
        if (longest <= maxSide) return bitmap
        val ratio = maxSide.toFloat() / longest
        return Bitmap.createScaledBitmap(
            bitmap,
            (bitmap.width * ratio).roundToInt().coerceAtLeast(1),
            (bitmap.height * ratio).roundToInt().coerceAtLeast(1),
            true,
        )
    }

    private fun write(bitmap: Bitmap, file: File, quality: Int) {
        file.parentFile?.mkdirs()
        val tmp = File(file.path + ".tmp")
        val format = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Bitmap.CompressFormat.WEBP_LOSSY
        } else {
            @Suppress("DEPRECATION")
            Bitmap.CompressFormat.WEBP
        }
        FileOutputStream(tmp).use { out ->
            if (!bitmap.compress(format, quality, out)) throw IOException("Αποτυχία συμπίεσης εικόνας")
        }
        if (!tmp.renameTo(file)) throw IOException("Αποτυχία αποθήκευσης εικόνας")
    }
}
