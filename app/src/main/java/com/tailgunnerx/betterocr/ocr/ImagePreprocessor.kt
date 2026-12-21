package com.tailgunnerx.betterocr.ocr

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
import com.googlecode.leptonica.android.AdaptiveMap
import com.googlecode.leptonica.android.Binarize
import com.googlecode.leptonica.android.Convert
import com.googlecode.leptonica.android.Enhance
import com.googlecode.leptonica.android.Pix
import com.googlecode.leptonica.android.ReadFile
import com.googlecode.leptonica.android.Rotate
import com.googlecode.leptonica.android.Skew
import com.googlecode.leptonica.android.WriteFile
import com.tailgunnerx.betterocr.data.ImageFilterMode
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs
import kotlin.math.max

data class ProcessedScanOutput(
    val ocrBitmap: Bitmap,
    val previewBitmap: Bitmap,
    val detectedSkewDegrees: Float
)

object ImagePreprocessor {

    private const val MAX_OCR_DIMENSION = 2200
    private const val MAX_PREVIEW_DIMENSION = 960

    fun importUriToVault(
        context: Context,
        uri: Uri,
        destFile: File,
        centerCropRatio: Float? = null
    ): File {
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
        while (maxSide / sampleSize > MAX_OCR_DIMENSION) {
            sampleSize *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, decodeOpts)
            ?: error("Unsupported or corrupted image format.")

        var working = if (exifRotation != 0) {
            rotateBitmap(decoded, exifRotation).also {
                if (it !== decoded) decoded.recycle()
            }
        } else {
            decoded
        }

        if (centerCropRatio != null && centerCropRatio in 0.35f..0.95f) {
            val cropW = (working.width * centerCropRatio).toInt().coerceAtLeast(100)
            val cropH = (working.height * centerCropRatio).toInt().coerceAtLeast(100)
            val left = ((working.width - cropW) / 2).coerceAtLeast(0)
            val top = ((working.height - cropH) / 2).coerceAtLeast(0)
            val cropped = Bitmap.createBitmap(working, left, top, cropW, cropH)
            if (cropped !== working) working.recycle()
            working = cropped
        }

        FileOutputStream(destFile).use { out ->
            working.compress(Bitmap.CompressFormat.JPEG, 94, out)
        }
        working.recycle()
        return destFile
    }

    /**
     * Runs native C++ Leptonica preprocessing.
     * Note: AUTO_ENHANCE ("Smart Clean") preserves upright orientation (never blindly rotates
     * circular cans, packages, or desk photos). Explicit skew correction runs only in HIGH_CONTRAST ("Deskew Doc").
     */
    fun processForOcrAndPreview(
        imagePath: String,
        rotationDegrees: Int,
        filterMode: ImageFilterMode
    ): ProcessedScanOutput {
        val opts = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 }
        var base = BitmapFactory.decodeFile(imagePath, opts)
            ?: error("Could not decode scan image at $imagePath")

        if (rotationDegrees % 360 != 0) {
            val rotated = rotateBitmap(base, rotationDegrees)
            if (rotated !== base) base.recycle()
            base = rotated
        }

        if (filterMode == ImageFilterMode.ORIGINAL) {
            val preview = createPreviewThumbnail(base)
            return ProcessedScanOutput(ocrBitmap = base, previewBitmap = preview, detectedSkewDegrees = 0f)
        }

        var srcPix: Pix? = null
        var grayPix: Pix? = null
        var resultPix: Pix? = null
        var detectedSkew = 0f

        try {
            srcPix = ReadFile.readBitmap(base)
            grayPix = Convert.convertTo8(srcPix)

            resultPix = when (filterMode) {
                ImageFilterMode.GRAYSCALE -> grayPix.also { grayPix = null }

                ImageFilterMode.AUTO_ENHANCE -> {
                    // Preserve geometry (no false deskew on packaging/objects), boost local contrast + gentle sharpen
                    val norm = runCatching { AdaptiveMap.pixContrastNorm(grayPix!!) }.getOrNull()
                    val step1 = norm ?: grayPix!!
                    val sharp = runCatching { Enhance.unsharpMasking(step1, 3, 0.35f) }.getOrNull()
                    if (sharp != null) {
                        if (step1 !== grayPix) step1.recycle()
                        sharp
                    } else {
                        if (step1 === grayPix) grayPix = null
                        step1
                    }
                }

                ImageFilterMode.HIGH_CONTRAST -> {
                    // Full-page document mode: conservative deskew + background normalization + sharpen
                    val deskewed = deskewGrayPix(grayPix!!) { detectedSkew = it }
                    val bgNorm = runCatching { AdaptiveMap.backgroundNormMorph(deskewed) }.getOrNull()
                    val step2 = if (bgNorm != null) {
                        if (deskewed !== grayPix) deskewed.recycle()
                        bgNorm
                    } else {
                        deskewed
                    }
                    val sharp = runCatching { Enhance.unsharpMasking(step2, 4, 0.5f) }.getOrNull()
                    if (sharp != null) {
                        if (step2 !== grayPix) step2.recycle()
                        sharp
                    } else {
                        if (step2 === grayPix) grayPix = null
                        step2
                    }
                }

                ImageFilterMode.DOCUMENT_BW -> {
                    val bin = runCatching { Binarize.sauvolaBinarizeTiled(grayPix!!) }.getOrNull()
                        ?: runCatching { Binarize.otsuAdaptiveThreshold(grayPix!!) }.getOrNull()
                    if (bin != null) bin else grayPix.also { grayPix = null }
                }

                ImageFilterMode.ORIGINAL -> grayPix.also { grayPix = null }
            }

            val processedBitmap = WriteFile.writeBitmap(resultPix) ?: base
            if (processedBitmap !== base) base.recycle()
            val preview = createPreviewThumbnail(processedBitmap)
            return ProcessedScanOutput(
                ocrBitmap = processedBitmap,
                previewBitmap = preview,
                detectedSkewDegrees = detectedSkew
            )
        } catch (_: Throwable) {
            val preview = createPreviewThumbnail(base)
            return ProcessedScanOutput(ocrBitmap = base, previewBitmap = preview, detectedSkewDegrees = 0f)
        } finally {
            if (resultPix != null && resultPix !== grayPix && resultPix !== srcPix) {
                runCatching { resultPix.recycle() }
            }
            if (grayPix != null && grayPix !== srcPix) {
                runCatching { grayPix.recycle() }
            }
            runCatching { srcPix?.recycle() }
        }
    }

    fun loadPreviewOnly(
        imagePath: String,
        rotationDegrees: Int,
        filterMode: ImageFilterMode
    ): Bitmap {
        val output = processForOcrAndPreview(imagePath, rotationDegrees, filterMode)
        if (output.ocrBitmap !== output.previewBitmap) {
            output.ocrBitmap.recycle()
        }
        return output.previewBitmap
    }

    /**
     * Inverts luminance so white-on-black / white-on-color packaging labels become
     * crisp black-on-white text for Tesseract 5 LSTM recognition.
     */
    fun createInvertedBitmap(source: Bitmap): Bitmap {
        val invertMatrix = ColorMatrix(
            floatArrayOf(
                -1f, 0f, 0f, 0f, 255f,
                0f, -1f, 0f, 0f, 255f,
                0f, 0f, -1f, 0f, 255f,
                0f, 0f, 0f, 1f, 0f
            )
        )
        val out = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint().apply { colorFilter = ColorMatrixColorFilter(invertMatrix) }
        canvas.drawBitmap(source, 0f, 0f, paint)
        return out
    }

    private fun deskewGrayPix(grayPix: Pix, onAngle: (Float) -> Unit): Pix {
        var binForSkew: Pix? = null
        return try {
            binForSkew = Binarize.sauvolaBinarizeTiled(grayPix)
            val angle = Skew.findSkew(binForSkew)
            // Conservative clamp: only deskew gentle document tilts, never wildly rotate scene photos
            if (abs(angle) in 0.8f..10f) {
                onAngle(angle)
                Rotate.rotate(grayPix, -angle, true) ?: grayPix
            } else {
                grayPix
            }
        } catch (_: Throwable) {
            grayPix
        } finally {
            runCatching { binForSkew?.recycle() }
        }
    }

    private fun createPreviewThumbnail(source: Bitmap): Bitmap {
        val maxSide = max(source.width, source.height)
        if (maxSide <= MAX_PREVIEW_DIMENSION) {
            return source.copy(Bitmap.Config.ARGB_8888, false)
        }
        val scale = MAX_PREVIEW_DIMENSION.toFloat() / maxSide.toFloat()
        val w = (source.width * scale).toInt().coerceAtLeast(1)
        val h = (source.height * scale).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(source, w, h, true)
    }

    private fun rotateBitmap(source: Bitmap, degrees: Int): Bitmap {
        val matrix = Matrix().apply { postRotate(degrees.toFloat()) }
        return Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
    }
}
