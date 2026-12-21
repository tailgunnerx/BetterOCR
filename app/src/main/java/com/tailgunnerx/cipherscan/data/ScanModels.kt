package com.tailgunnerx.cipherscan.data

import java.util.UUID

enum class OcrQualityMode(val label: String, val folderName: String, val requiresPro: Boolean) {
    FAST("Fast (tessdata_fast)", "tesseract_fast", requiresPro = false),
    BEST("High Accuracy (tessdata_best)", "tesseract_best", requiresPro = true)
}

enum class ImageFilterMode(val label: String, val requiresPro: Boolean) {
    ORIGINAL("Original", requiresPro = false),
    GRAYSCALE("Grayscale", requiresPro = false),
    HIGH_CONTRAST("Crisp Contrast", requiresPro = true),
    DOCUMENT_BW("Document B&W", requiresPro = true)
}

enum class ExportFormat(
    val label: String,
    val extension: String,
    val mimeType: String,
    val requiresPro: Boolean
) {
    TXT("Plain Text (.txt)", "txt", "text/plain", requiresPro = false),
    MARKDOWN("Markdown (.md)", "md", "text/markdown", requiresPro = true),
    DOCX("Microsoft Word (.docx)", "docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document", requiresPro = true),
    SEARCHABLE_PDF("Searchable PDF (.pdf)", "pdf", "application/pdf", requiresPro = true)
}

data class ScanPage(
    val id: String = UUID.randomUUID().toString(),
    val imagePath: String,
    val extractedText: String = "",
    val confidence: Int = 0,
    val rotationDegrees: Int = 0,
    val filterMode: ImageFilterMode = ImageFilterMode.ORIGINAL
)

data class ScanDocument(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val updatedAtMillis: Long = System.currentTimeMillis(),
    val language: String = "eng",
    val qualityMode: OcrQualityMode = OcrQualityMode.FAST,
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
    val durationMs: Long
)

object FreeTierLimits {
    const val MAX_FREE_ARCHIVE_DOCS = 10
    const val MAX_FREE_BATCH_PAGES = 1
}
