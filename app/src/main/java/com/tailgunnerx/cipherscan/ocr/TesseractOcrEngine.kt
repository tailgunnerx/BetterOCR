package com.tailgunnerx.cipherscan.ocr

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.SystemClock
import com.googlecode.leptonica.android.ReadFile
import com.googlecode.tesseract.android.TessBaseAPI
import com.googlecode.tesseract.android.TessPdfRenderer
import com.tailgunnerx.cipherscan.data.OcrQualityMode
import com.tailgunnerx.cipherscan.data.OcrResult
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
     * Copies bundled Apache 2.0 fast traineddata + pdf.ttf from assets to internal storage
     * once on first launch so Tesseract runs 100% offline.
     */
    suspend fun ensureBundledDataReady() = withContext(Dispatchers.IO) {
        val fastDir = tessDataDirFor(OcrQualityMode.FAST)
        copyAssetIfMissing("tessdata_fast/eng.traineddata", File(fastDir, "eng.traineddata"))
        copyAssetIfMissing("tessdata_fast/pdf.ttf", File(fastDir, "pdf.ttf"))

        // Also ensure pdf.ttf exists in best folder for searchable PDF rendering
        val bestDir = tessDataDirFor(OcrQualityMode.BEST)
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

    /**
     * Lets Pro users import offline `.traineddata` packs (e.g., tessdata_best or other languages)
     * directly from device storage without needing internet access.
     */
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
        requestedMode: OcrQualityMode = OcrQualityMode.FAST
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
                tess.pageSegMode = TessBaseAPI.PageSegMode.PSM_AUTO
                tess.setImage(bitmap)
                val text = tess.utF8Text?.trim().orEmpty()
                val confidence = tess.meanConfidence()
                OcrResult(
                    text = text,
                    confidence = confidence,
                    durationMs = SystemClock.elapsedRealtime() - start
                )
            } finally {
                tess.recycle()
            }
        }
    }

    /**
     * Generates a true multi-page Searchable PDF with an invisible selectable text layer
     * using Tesseract's native Apache 2.0 TessPdfRenderer (zero GPL/AGPL libraries).
     */
    suspend fun createSearchablePdf(
        imageFiles: List<File>,
        outputPdfFile: File,
        language: String = "eng",
        requestedMode: OcrQualityMode = OcrQualityMode.FAST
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
