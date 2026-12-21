package com.tailgunnerx.betterocr.ocr

import android.content.Context
import android.graphics.Bitmap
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

class TesseractOcrEngine(private val context: Context) {

    private val engineMutex = Mutex()

    private fun rootDirFor(mode: OcrQualityMode): File =
        File(context.filesDir, mode.folderName).apply { mkdirs() }

    private fun tessDataDirFor(mode: OcrQualityMode): File =
        File(rootDirFor(mode), "tessdata").apply { mkdirs() }

    /**
     * Copies bundled Apache 2.0 traineddata (both Fast and Best English neural models) + pdf.ttf
     * to internal storage once so offline OCR works immediately in Airplane Mode.
     */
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
                // Android Bitmaps omit DPI metadata; explicitly hint 300 DPI for accurate LSTM glyph scaling
                tess.setVariable("user_defined_dpi", "300")
                tess.setVariable("preserve_interword_spaces", "1")

                val bestCandidate = when (layoutMode) {
                    OcrLayoutMode.DOCUMENT -> runPass(tess, bitmap, TessBaseAPI.PageSegMode.PSM_AUTO)
                    OcrLayoutMode.SPARSE_LABELS -> runPass(tess, bitmap, TessBaseAPI.PageSegMode.PSM_SPARSE_TEXT)
                    OcrLayoutMode.SINGLE_BLOCK -> runPass(tess, bitmap, TessBaseAPI.PageSegMode.PSM_SINGLE_BLOCK)
                    OcrLayoutMode.SMART_AUTO -> {
                        val candidates = mutableListOf<PassCandidate>()
                        val docPass = runPass(tess, bitmap, TessBaseAPI.PageSegMode.PSM_AUTO)
                        candidates += docPass

                        // If page layout struggles (tilted labels, packaging, mixed backgrounds),
                        // run sparse-text pass and Sauvola local-binarized pass, then pick cleanest output.
                        val needsFallback = docPass.confidence < 78 || countCleanWords(docPass.text) < 8
                        if (needsFallback) {
                            candidates += runPass(tess, bitmap, TessBaseAPI.PageSegMode.PSM_SPARSE_TEXT)
                            val sauvolaBmp = ImagePreprocessor.createSauvolaVariant(bitmap)
                            if (sauvolaBmp != null) {
                                try {
                                    candidates += runPass(tess, sauvolaBmp, TessBaseAPI.PageSegMode.PSM_SPARSE_TEXT)
                                } finally {
                                    sauvolaBmp.recycle()
                                }
                            }
                        }
                        candidates.maxBy { scoreCandidate(it) }
                    }
                }

                OcrResult(
                    text = cleanOcrOutput(bestCandidate.text),
                    confidence = bestCandidate.confidence,
                    durationMs = SystemClock.elapsedRealtime() - start,
                    skewDegrees = detectedSkewDegrees
                )
            } finally {
                tess.recycle()
            }
        }
    }

    private data class PassCandidate(val text: String, val confidence: Int)

    private fun runPass(tess: TessBaseAPI, bmp: Bitmap, psm: Int): PassCandidate {
        tess.pageSegMode = psm
        tess.setImage(bmp)
        val raw = tess.utF8Text?.trim().orEmpty()
        val conf = tess.meanConfidence()
        return PassCandidate(raw, conf)
    }

    private fun scoreCandidate(candidate: PassCandidate): Double {
        val cleaned = cleanOcrOutput(candidate.text)
        val words = countCleanWords(cleaned)
        val alnumChars = cleaned.count { it.isLetterOrDigit() }
        // Reward both high confidence and meaningful alphanumeric word yield
        return (candidate.confidence * 1.4) + (words * 4.5) + (alnumChars * 0.25)
    }

    private fun countCleanWords(text: String): Int =
        text.split(Regex("\\s+")).count { token ->
            token.length >= 2 && token.count { it.isLetterOrDigit() } >= 2
        }

    private fun cleanOcrOutput(raw: String): String {
        return raw.lines()
            .map { it.trimEnd() }
            .filterNot { line ->
                // Strip single stray punctuation noise lines produced by borders/photos
                val trimmed = line.trim()
                trimmed.length == 1 && !trimmed[0].isLetterOrDigit()
            }
            .joinToString("\n")
            .replace(Regex("\n{3,}"), "\n\n")
            .trim()
    }

    /**
     * Generates a true multi-page Searchable PDF with an invisible selectable text layer
     * using Tesseract's native Apache 2.0 TessPdfRenderer (zero GPL/AGPL libraries).
     */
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
