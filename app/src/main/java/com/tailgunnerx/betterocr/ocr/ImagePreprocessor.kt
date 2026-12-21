package com.tailgunnerx.betterocr.ocr

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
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

    private const val MAX_OCR_DIMENSION = 2400
    private const val MAX_PREVIEW_DIMENSION = 960

    /**
     * Imports an image URI into app-private storage, normalizing EXIF orientation
     * and capping huge dimensions for fast, sharp Tesseract recognition.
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
        while (maxSide / sampleSize > MAX_OCR_DIMENSION) {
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
            oriented.compress(Bitmap.CompressFormat.JPEG, 94, out)
        }
        oriented.recycle()
        return destFile
    }

    /**
     * Runs native C++ Leptonica preprocessing (deskew, adaptive local contrast normalization,
     * unsharp masking, or tiled Sauvola binarization) and produces both a full-resolution OCR
     * bitmap and a lightweight GPU-friendly preview thumbnail for 120Hz scrolling.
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
                    // 1. Detect page tilt via Sauvola + Leptonica Skew
                    val deskewed = deskewGrayPix(grayPix!!) { detectedSkew = it }
                    // 2. Local contrast normalization handles shadows, glare, and mixed colored boxes
                    val norm = runCatching { AdaptiveMap.pixContrastNorm(deskewed) }.getOrNull()
                    val step2 = if (norm != null) {
                        if (deskewed !== grayPix) deskewed.recycle()
                        norm
                    } else {
                        deskewed
                    }
                    // 3. Unsharp mask crisps up camera softness
                    val sharp = runCatching { Enhance.unsharpMasking(step2, 5, 0.5f) }.getOrNull()
                    if (sharp != null) {
                        if (step2 !== grayPix) step2.recycle()
                        sharp
                    } else {
                        step2
                    }
                }

                ImageFilterMode.HIGH_CONTRAST -> {
                    val deskewed = deskewGrayPix(grayPix!!) { detectedSkew = it }
                    val bgNorm = runCatching { AdaptiveMap.backgroundNormMorph(deskewed) }.getOrNull()
                    val step2 = if (bgNorm != null) {
                        if (deskewed !== grayPix) deskewed.recycle()
                        bgNorm
                    } else {
                        deskewed
                    }
                    val sharp = runCatching { Enhance.unsharpMasking(step2, 5, 0.6f) }.getOrNull()
                    if (sharp != null) {
                        if (step2 !== grayPix) step2.recycle()
                        sharp
                    } else {
                        step2
                    }
                }

                ImageFilterMode.DOCUMENT_BW -> {
                    val deskewed = deskewGrayPix(grayPix!!) { detectedSkew = it }
                    val bin = runCatching { Binarize.sauvolaBinarizeTiled(deskewed) }.getOrNull()
                        ?: runCatching { Binarize.otsuAdaptiveThreshold(deskewed) }.getOrNull()
                    if (bin != null) {
                        if (deskewed !== grayPix) deskewed.recycle()
                        bin
                    } else {
                        deskewed
                    }
                }

                ImageFilterMode.ORIGINAL -> grayPix!!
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

    /**
     * Loads a lightweight preview thumbnail without re-running OCR.
     */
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
     * Produces a Sauvola binarized variant for fallback sparse-text recognition.
     */
    fun createSauvolaVariant(source: Bitmap): Bitmap? {
        var srcPix: Pix? = null
        var grayPix: Pix? = null
        var binPix: Pix? = null
        return try {
            srcPix = ReadFile.readBitmap(source)
            grayPix = Convert.convertTo8(srcPix)
            binPix = Binarize.sauvolaBinarizeTiled(grayPix)
            WriteFile.writeBitmap(binPix)
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { binPix?.recycle() }
            runCatching { grayPix?.recycle() }
            runCatching { srcPix?.recycle() }
        }
    }

    private fun deskewGrayPix(grayPix: Pix, onAngle: (Float) -> Unit): Pix {
        var binForSkew: Pix? = null
        return try {
            binForSkew = Binarize.sauvolaBinarizeTiled(grayPix)
            val angle = Skew.findSkew(binForSkew)
            if (abs(angle) in 0.6f..22f) {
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
