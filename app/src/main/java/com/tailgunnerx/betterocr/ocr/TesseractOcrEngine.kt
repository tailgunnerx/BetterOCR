package com.tailgunnerx.betterocr.ocr

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import android.net.Uri
import android.os.SystemClock
import com.googlecode.leptonica.android.ReadFile
import com.googlecode.tesseract.android.TessBaseAPI
import com.googlecode.tesseract.android.TessPdfRenderer
import com.tailgunnerx.betterocr.data.OcrLayoutMode
import com.tailgunnerx.betterocr.data.OcrQualityMode
import com.tailgunnerx.betterocr.data.OcrResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max
import kotlin.math.min

class TesseractOcrEngine(private val context: Context) {

    private val engineMutex = Mutex()

    private fun rootDirFor(mode: OcrQualityMode): File =
        File(context.filesDir, mode.folderName).apply { mkdirs() }

    private fun tessDataDirFor(mode: OcrQualityMode): File =
        File(rootDirFor(mode), "tessdata").apply { mkdirs() }

    suspend fun ensureBundledDataReady() = withContext(Dispatchers.IO) {
        val fastDir = tessDataDirFor(OcrQualityMode.FAST)
        copyAssetIfMissing("tessdata_fast/eng.traineddata", File(fastDir, "eng.traineddata"))
        copyAssetIfMissing("tessdata_fast/pdf.ttf", File(fastDir, "pdf.ttf"))

        val bestDir = tessDataDirFor(OcrQualityMode.BEST)
        copyAssetIfMissing("tessdata_best/eng.traineddata", File(bestDir, "eng.traineddata"))
        copyAssetIfMissing("tessdata_fast/pdf.ttf", File(bestDir, "pdf.ttf"))
    }

    fun availableLanguages(mode: OcrQualityMode): List<String> {
        val dir = tessDataDirFor(mode)
        return dir.listFiles()
            ?.filter { it.isFile && it.name.endsWith(".traineddata") }
            ?.map { it.name.removeSuffix(".traineddata") }
            ?.sorted()
            ?: emptyList()
    }

    suspend fun importTrainedData(uri: Uri, fileName: String, mode: OcrQualityMode): String =
        withContext(Dispatchers.IO) {
            require(fileName.endsWith(".traineddata")) {
                "Please select a valid Tesseract .traineddata file."
            }
            val target = File(tessDataDirFor(mode), fileName)
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(target).use { output -> input.copyTo(output) }
            } ?: error("Could not read traineddata file.")
            fileName.removeSuffix(".traineddata")
        }

    private data class RecognizedLine(
        val text: String,
        val avgConfidence: Float,
        val rect: Rect
    )

    suspend fun recognizeBitmap(
        bitmap: Bitmap,
        language: String = "eng",
        requestedMode: OcrQualityMode = OcrQualityMode.BEST,
        layoutMode: OcrLayoutMode = OcrLayoutMode.SMART_AUTO,
        detectedSkewDegrees: Float = 0f
    ): OcrResult = engineMutex.withLock {
        withContext(Dispatchers.Default) {
            ensureBundledDataReady()
            val effectiveMode = resolveEffectiveMode(requestedMode, language)
            val dataPath = rootDirFor(effectiveMode).absolutePath

            val start = SystemClock.elapsedRealtime()
            val tess = TessBaseAPI()
            try {
                val initialized = tess.init(dataPath, language, TessBaseAPI.OEM_LSTM_ONLY)
                if (!initialized) {
                    error("Failed to initialize Tesseract engine for '$language' (${effectiveMode.label}).")
                }
                tess.setVariable("user_defined_dpi", "300")
                tess.setVariable("preserve_interword_spaces", "1")
                // Prevent dictionary forcing background texture/glare blobs into phantom words like "Paint"
                tess.setVariable("tessedit_enable_dict_correction", "0")

                val mergedLines = when (layoutMode) {
                    OcrLayoutMode.DOCUMENT -> {
                        extractConfidentLines(tess, bitmap, TessBaseAPI.PageSegMode.PSM_AUTO, strictNoiseFilter = false)
                    }

                    OcrLayoutMode.SINGLE_BLOCK -> {
                        extractConfidentLines(tess, bitmap, TessBaseAPI.PageSegMode.PSM_SINGLE_BLOCK, strictNoiseFilter = false)
                    }

                    OcrLayoutMode.SPARSE_LABELS -> {
                        runDualPolarityExtraction(tess, bitmap, TessBaseAPI.PageSegMode.PSM_SPARSE_TEXT)
                    }

                    OcrLayoutMode.SMART_AUTO -> {
                        // Run dual-polarity (normal + inverted) with strict per-word confidence filtering.
                        // Captures both dark-on-light (e.g. ROGUE / 20 NICOTINE POUCHES) and
                        // light-on-dark (e.g. WARNING: This product contains nicotine...) while
                        // discarding low-confidence desk/wood/mousepad noise.
                        val autoDual = runDualPolarityExtraction(tess, bitmap, TessBaseAPI.PageSegMode.PSM_AUTO)
                        val sparseDual = if (autoDual.size < 3) {
                            runDualPolarityExtraction(tess, bitmap, TessBaseAPI.PageSegMode.PSM_SPARSE_TEXT)
                        } else {
                            emptyList()
                        }
                        mergeLinesGeometrically(autoDual + sparseDual)
                    }
                }

                val finalText = mergedLines.joinToString("\n") { it.text }.trim()
                val avgConf = if (mergedLines.isEmpty()) 0 else mergedLines.map { it.avgConfidence }.average().toInt()

                OcrResult(
                    text = finalText,
                    confidence = avgConf.coerceIn(0, 100),
                    durationMs = SystemClock.elapsedRealtime() - start,
                    skewDegrees = detectedSkewDegrees
                )
            } finally {
                tess.recycle()
            }
        }
    }

    private fun runDualPolarityExtraction(
        tess: TessBaseAPI,
        normalBitmap: Bitmap,
        psm: Int
    ): List<RecognizedLine> {
        val normalLines = extractConfidentLines(tess, normalBitmap, psm, strictNoiseFilter = true)
        val invertedBitmap = ImagePreprocessor.createInvertedBitmap(normalBitmap)
        val invertedLines = try {
            extractConfidentLines(tess, invertedBitmap, psm, strictNoiseFilter = true)
        } finally {
            invertedBitmap.recycle()
        }
        return mergeLinesGeometrically(normalLines + invertedLines)
    }

    /**
     * Reads Tesseract's native ResultIterator word-by-word with bounding boxes and per-word
     * confidence scores, filtering out background hallucinations (desk grain, glare, mousepads).
     */
    private fun extractConfidentLines(
        tess: TessBaseAPI,
        bmp: Bitmap,
        psm: Int,
        strictNoiseFilter: Boolean
    ): List<RecognizedLine> {
        tess.pageSegMode = psm
        tess.setImage(bmp)
        // Trigger recognition before iterating
        tess.utF8Text

        val iter = tess.resultIterator ?: return emptyList()
        val lines = mutableListOf<RecognizedLine>()
        try {
            iter.begin()
            val wordLevel = TessBaseAPI.PageIteratorLevel.RIL_WORD
            val lineLevel = TessBaseAPI.PageIteratorLevel.RIL_TEXTLINE

            var currentWords = mutableListOf<String>()
            var currentConfs = mutableListOf<Float>()
            var currentRect: Rect? = null

            fun flushLine() {
                if (currentWords.isNotEmpty() && currentRect != null) {
                    val text = currentWords.joinToString(" ").trim()
                    val avgConf = currentConfs.average().toFloat()
                    if (isPlausibleLine(text, avgConf, strictNoiseFilter)) {
                        lines += RecognizedLine(text, avgConf, Rect(currentRect))
                    }
                }
                currentWords = mutableListOf()
                currentConfs = mutableListOf()
                currentRect = null
            }

            do {
                if (iter.isAtBeginningOf(lineLevel)) {
                    flushLine()
                }
                val rawWord = iter.getUTF8Text(wordLevel)?.trim().orEmpty()
                val conf = iter.confidence(wordLevel)
                val rect = iter.getBoundingRect(wordLevel)

                if (rect.height() >= 14 && isAcceptedWord(rawWord, conf, strictNoiseFilter)) {
                    currentWords += rawWord
                    currentConfs += conf
                    currentRect = if (currentRect == null) Rect(rect) else Rect(currentRect).apply { union(rect) }
                }
            } while (iter.next(wordLevel))
            flushLine()
        } finally {
            iter.delete()
        }
        return lines
    }

    private fun isAcceptedWord(word: String, confidence: Float, strict: Boolean): Boolean {
        if (word.isBlank()) return false
        val alnumCount = word.count { it.isLetterOrDigit() }
        if (alnumCount == 0) return false

        // Reject symbol-heavy noise like "[~~", "@)\", "~¢"
        val symbolRatio = (word.length - alnumCount).toFloat() / word.length.toFloat()
        if (word.length >= 3 && symbolRatio > 0.45f) return false

        val minConf = when {
            !strict -> when {
                word.length <= 2 -> 55f
                else -> 40f
            }
            word.length == 1 -> if (word[0].isDigit() || word.equals("I", true) || word.equals("a", true)) 78f else 90f
            word.length == 2 -> 70f
            word.length == 3 -> 64f
            else -> 56f
        }
        return confidence >= minConf
    }

    private fun isPlausibleLine(text: String, avgConf: Float, strict: Boolean): Boolean {
        if (text.isBlank()) return false
        val alnum = text.count { it.isLetterOrDigit() }
        if (alnum == 0) return false
        if (!strict) return true
        // Discard stray 1-2 character floating artifacts unless very high confidence (e.g. "6", "MG")
        if (alnum <= 2 && avgConf < 74f) return false
        return avgConf >= 58f
    }

    /**
     * Deduplicates overlapping regions from Normal vs Inverted passes (keeping the higher-confidence
     * read) and sorts surviving text lines in natural top-to-bottom reading order.
     */
    private fun mergeLinesGeometrically(candidates: List<RecognizedLine>): List<RecognizedLine> {
        if (candidates.isEmpty()) return emptyList()
        val kept = mutableListOf<RecognizedLine>()
        val sortedByQuality = candidates.sortedByDescending { it.avgConfidence * (1f + min(it.text.length, 30) * 0.02f) }

        for (candidate in sortedByQuality) {
            val overlapsExisting = kept.any { existing -> rectsSignificantlyOverlap(existing.rect, candidate.rect) }
            if (!overlapsExisting) {
                kept += candidate
            }
        }
        return kept.sortedWith(compareBy<RecognizedLine> { it.rect.top / 24 }.thenBy { it.rect.left })
    }

    private fun rectsSignificantlyOverlap(a: Rect, b: Rect): Boolean {
        val interLeft = max(a.left, b.left)
        val interTop = max(a.top, b.top)
        val interRight = min(a.right, b.right)
        val interBottom = min(a.bottom, b.bottom)
        if (interRight <= interLeft || interBottom <= interTop) return false

        val interW = (interRight - interLeft).toFloat()
        val interH = (interBottom - interTop).toFloat()
        val minW = min(a.width(), b.width()).coerceAtLeast(1).toFloat()
        val minH = min(a.height(), b.height()).coerceAtLeast(1).toFloat()
        return (interW / minW) >= 0.45f && (interH / minH) >= 0.45f
    }

    suspend fun createSearchablePdf(
        imageFiles: List<File>,
        outputPdfFile: File,
        language: String = "eng",
        requestedMode: OcrQualityMode = OcrQualityMode.BEST
    ): File = engineMutex.withLock {
        withContext(Dispatchers.IO) {
            ensureBundledDataReady()
            require(imageFiles.isNotEmpty()) { "No pages to export." }
            val effectiveMode = resolveEffectiveMode(requestedMode, language)
            val dataPath = rootDirFor(effectiveMode).absolutePath
            val basePath = outputPdfFile.absolutePath.removeSuffix(".pdf")

            val tess = TessBaseAPI()
            try {
                if (!tess.init(dataPath, language, TessBaseAPI.OEM_LSTM_ONLY)) {
                    error("Failed to initialize Tesseract PDF renderer.")
                }
                tess.setVariable("user_defined_dpi", "300")
                tess.pageSegMode = TessBaseAPI.PageSegMode.PSM_AUTO
                val renderer = TessPdfRenderer(tess, basePath)
                try {
                    if (!tess.beginDocument(renderer, outputPdfFile.nameWithoutExtension)) {
                        error("Failed to begin searchable PDF document.")
                    }
                    imageFiles.forEach { file ->
                        val pix = ReadFile.readFile(file)
                            ?: error("Could not read page image: ${file.name}")
                        try {
                            if (!tess.addPageToDocument(pix, file.absolutePath, renderer)) {
                                error("Failed to render page ${file.name} into searchable PDF.")
                            }
                        } finally {
                            pix.recycle()
                        }
                    }
                    if (!tess.endDocument(renderer)) {
                        error("Failed to finalize searchable PDF.")
                    }
                } finally {
                    renderer.recycle()
                }
            } finally {
                tess.recycle()
            }

            File("$basePath.pdf")
        }
    }

    private fun resolveEffectiveMode(requested: OcrQualityMode, language: String): OcrQualityMode {
        if (requested == OcrQualityMode.BEST) {
            val bestFile = File(tessDataDirFor(OcrQualityMode.BEST), "$language.traineddata")
            if (bestFile.exists()) return OcrQualityMode.BEST
        }
        return OcrQualityMode.FAST
    }

    private fun copyAssetIfMissing(assetPath: String, destFile: File) {
        if (destFile.exists() && destFile.length() > 0L) return
        context.assets.open(assetPath).use { input ->
            FileOutputStream(destFile).use { output ->
                input.copyTo(output)
            }
        }
    }
}
