package com.tailgunnerx.cipherscan.ocr

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import com.tailgunnerx.cipherscan.data.ImageFilterMode
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max
import kotlin.math.min

object ImagePreprocessor {

    private const val MAX_DIMENSION = 2400

    /**
     * Imports an image URI into app-private storage, normalizing EXIF orientation
     * and capping huge dimensions for fast, high-accuracy Tesseract recognition.
     */
    fun importUriToVault(context: Context, uri: Uri, destFile: File): File {
        val rawBytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: error("Unable to read selected image.")

        val exifRotation = runCatching {
            rawBytes.inputStream().use { stream ->
                when (ExifInterface(stream).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> 90
                    ExifInterface.ORIENTATION_ROTATE_180 -> 180
                    ExifInterface.ORIENTATION_ROTATE_270 -> 270
                    else -> 0
                }
            }
        }.getOrDefault(0)

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, bounds)
        val maxSide = max(bounds.outWidth, bounds.outHeight)
        var sampleSize = 1
        while (maxSide / sampleSize > MAX_DIMENSION) {
            sampleSize *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, decodeOpts)
            ?: error("Unsupported or corrupted image format.")

        val oriented = if (exifRotation != 0) {
            rotateBitmap(decoded, exifRotation).also {
                if (it !== decoded) decoded.recycle()
            }
        } else {
            decoded
        }

        FileOutputStream(destFile).use { out ->
            oriented.compress(Bitmap.CompressFormat.JPEG, 92, out)
        }
        oriented.recycle()
        return destFile
    }

    fun loadProcessedBitmap(
        imagePath: String,
        rotationDegrees: Int,
        filterMode: ImageFilterMode
    ): Bitmap {
        val opts = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 }
        var bmp = BitmapFactory.decodeFile(imagePath, opts)
            ?: error("Could not decode scan image at $imagePath")

        if (rotationDegrees % 360 != 0) {
            val rotated = rotateBitmap(bmp, rotationDegrees)
            if (rotated !== bmp) bmp.recycle()
            bmp = rotated
        }

        return when (filterMode) {
            ImageFilterMode.ORIGINAL -> bmp
            ImageFilterMode.GRAYSCALE -> applyColorMatrix(bmp, grayscaleMatrix()).also { bmp.recycle() }
            ImageFilterMode.HIGH_CONTRAST -> applyColorMatrix(bmp, highContrastGrayMatrix()).also { bmp.recycle() }
            ImageFilterMode.DOCUMENT_BW -> applyOtsuBinarization(bmp).also { bmp.recycle() }
        }
    }

    private fun rotateBitmap(source: Bitmap, degrees: Int): Bitmap {
        val matrix = Matrix().apply { postRotate(degrees.toFloat()) }
        return Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
    }

    private fun grayscaleMatrix(): ColorMatrix = ColorMatrix().apply { setSaturation(0f) }

    private fun highContrastGrayMatrix(): ColorMatrix {
        val contrast = 1.65f
        val translate = (-0.5f * contrast + 0.5f) * 255f
        val contrastMatrix = ColorMatrix(
            floatArrayOf(
                contrast, 0f, 0f, 0f, translate,
                0f, contrast, 0f, 0f, translate,
                0f, 0f, contrast, 0f, translate,
                0f, 0f, 0f, 1f, 0f
            )
        )
        return ColorMatrix().apply {
            setSaturation(0f)
            postConcat(contrastMatrix)
        }
    }

    private fun applyColorMatrix(src: Bitmap, matrix: ColorMatrix): Bitmap {
        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint().apply { colorFilter = ColorMatrixColorFilter(matrix) }
        canvas.drawBitmap(src, 0f, 0f, paint)
        return out
    }

    /**
     * Global Otsu thresholding turns uneven lighting / paper backgrounds into crisp black-on-white
     * document scans that significantly improve Tesseract OCR accuracy.
     */
    private fun applyOtsuBinarization(src: Bitmap): Bitmap {
        val w = src.width
        val h = src.height
        val pixels = IntArray(w * h)
        src.getPixels(pixels, 0, w, 0, 0, w, h)

        val histogram = IntArray(256)
        val grays = IntArray(pixels.size)
        for (i in pixels.indices) {
            val c = pixels[i]
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            val lum = (77 * r + 150 * g + 29 * b) shr 8
            grays[i] = lum
            histogram[lum]++
        }

        val total = pixels.size
        var sum = 0L
        for (t in 0..255) sum += t.toLong() * histogram[t]

        var sumB = 0L
        var wB = 0
        var maxVariance = -1.0
        var threshold = 128

        for (t in 0..255) {
            wB += histogram[t]
            if (wB == 0) continue
            val wF = total - wB
            if (wF == 0) break
            sumB += t.toLong() * histogram[t]
            val mB = sumB.toDouble() / wB
            val mF = (sum - sumB).toDouble() / wF
            val between = wB.toDouble() * wF.toDouble() * (mB - mF) * (mB - mF)
            if (between > maxVariance) {
                maxVariance = between
                threshold = t
            }
        }

        val clamped = min(230, max(45, threshold))
        for (i in pixels.indices) {
            pixels[i] = if (grays[i] >= clamped) 0xFFFFFFFF.toInt() else 0xFF000000.toInt()
        }

        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
            setPixels(pixels, 0, w, 0, 0, w, h)
        }
    }
}
