package com.tailgunnerx.betterocr.data

import java.util.UUID

enum class OcrQualityMode(val label: String, val folderName: String, val requiresPro: Boolean) {
    FAST("Fast (tessdata_fast)", "tesseract_fast", requiresPro = false),
    BEST("Best (tessdata_best)", "tesseract_best", requiresPro = true)
}

enum class OcrLayoutMode(val label: String) {
    SMART_AUTO("Smart Dual"),
    DOCUMENT("Document"),
    SPARSE_LABELS("Labels & Packaging"),
    SINGLE_BLOCK("Single Block")
}

enum class ImageFilterMode(val label: String, val requiresPro: Boolean) {
    AUTO_ENHANCE("Smart Clean", requiresPro = false),
    ORIGINAL("Original", requiresPro = false),
    GRAYSCALE("Grayscale", requiresPro = false),
    HIGH_CONTRAST("Deskew Doc", requiresPro = true),
    DOCUMENT_BW("Sauvola B&W", requiresPro = true)
}

enum class ExportFormat(
    val label: String,
    val extension: String,
    val mimeType: String,
    val requiresPro: Boolean
) {
    TXT("Plain Text (.txt)", "txt", "text/plain", requiresPro = false),
    TEXT_PDF("PDF — Extracted Text (.pdf)", "pdf", "application/pdf", requiresPro = true),
    SCAN_AND_TEXT_PDF("PDF — Scan + Text (.pdf)", "pdf", "application/pdf", requiresPro = true),
    DOCX("Microsoft Word (.docx)", "docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document", requiresPro = true),
    MARKDOWN("Markdown (.md)", "md", "text/markdown", requiresPro = true)
}

data class ScanPage(
    val id: String = UUID.randomUUID().toString(),
    val imagePath: String,
    val extractedText: String = "",
    val confidence: Int = 0,
    val rotationDegrees: Int = 0,
    val filterMode: ImageFilterMode = ImageFilterMode.AUTO_ENHANCE,
    val layoutMode: OcrLayoutMode = OcrLayoutMode.SMART_AUTO,
    val detectedSkewDegrees: Float = 0f
)

data class ScanDocument(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val updatedAtMillis: Long = System.currentTimeMillis(),
    val language: String = "eng",
    val qualityMode: OcrQualityMode = OcrQualityMode.BEST,
    val pages: List<ScanPage> = emptyList(),
    val editedText: String = ""
) {
    val combinedText: String
        get() = editedText.ifBlank {
            pages.joinToString("\n\n") { it.extractedText.trim() }.trim()
        }

    val averageConfidence: Int
        get() = if (pages.isEmpty()) 0 else pages.map { it.confidence }.average().toInt()
}

data class OcrResult(
    val text: String,
    val confidence: Int,
    val durationMs: Long,
    val skewDegrees: Float = 0f
)

object FreeTierLimits {
    const val MAX_FREE_ARCHIVE_DOCS = 10
    const val MAX_FREE_BATCH_PAGES = 1
}
