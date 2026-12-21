package com.tailgunnerx.betterocr.ocr

import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.content.FileProvider
import com.tailgunnerx.betterocr.data.ExportFormat
import com.tailgunnerx.betterocr.data.ScanDocument
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.min

class DocumentExporter(
    private val context: Context,
    @Suppress("unused") private val ocrEngine: TesseractOcrEngine
) {

    private val exportsDir: File
        get() = File(context.cacheDir, "exports").apply { mkdirs() }

    suspend fun exportToFile(document: ScanDocument, format: ExportFormat): File =
        withContext(Dispatchers.IO) {
            val safeName = document.title
                .replace(Regex("[^a-zA-Z0-9._ -]"), "_")
                .trim()
                .ifBlank { "betterocr_export" }
            val outFile = File(exportsDir, "$safeName.${format.extension}")

            when (format) {
                ExportFormat.TXT -> {
                    outFile.writeText(document.combinedText)
                    outFile
                }

                ExportFormat.MARKDOWN -> {
                    val md = buildString {
                        appendLine("# ${document.title}")
                        appendLine()
                        if (document.editedText.isNotBlank()) {
                            appendLine(document.editedText.trim())
                        } else {
                            document.pages.forEachIndexed { idx, page ->
                                if (document.pages.size > 1) {
                                    appendLine("## Page ${idx + 1}")
                                    appendLine()
                                }
                                appendLine(page.extractedText.trim())
                                appendLine()
                            }
                        }
                    }
                    outFile.writeText(md)
                    outFile
                }

                ExportFormat.DOCX -> {
                    writePureKotlinDocx(outFile, document.title, document.combinedText)
                    outFile
                }

                ExportFormat.TEXT_PDF -> {
                    writeVectorTextPdf(outFile, document, includeScanImages = false)
                    outFile
                }

                ExportFormat.SCAN_AND_TEXT_PDF -> {
                    writeVectorTextPdf(outFile, document, includeScanImages = true)
                    outFile
                }
            }
        }

    fun buildShareIntent(file: File, format: ExportFormat): Intent {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        return Intent(Intent.ACTION_SEND).apply {
            type = format.mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, file.nameWithoutExtension)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    /**
     * Builds a clean, paginated Letter-size PDF containing real selectable vector text
     * using Android's built-in PdfDocument API (Apache 2.0, zero external PDF libs).
     * Optionally appends the scanned source image(s) after the extracted text pages.
     */
    private fun writeVectorTextPdf(
        outFile: File,
        document: ScanDocument,
        includeScanImages: Boolean
    ) {
        val pageWidth = 612   // 8.5 in * 72 pt
        val pageHeight = 792  // 11.0 in * 72 pt
        val margin = 48f
        val contentWidth = (pageWidth - margin * 2).toInt()

        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(24, 30, 38)
            textSize = 18f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val metaPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(100, 112, 128)
            textSize = 10f
            typeface = Typeface.SANS_SERIF
        }
        val rulePaint = Paint().apply {
            color = Color.rgb(210, 216, 222)
            strokeWidth = 1f
        }
        val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(28, 33, 39)
            textSize = 11.5f
            typeface = Typeface.SANS_SERIF
        }

        val pdf = PdfDocument()
        try {
            var pageNumber = 1
            val bodyText = document.combinedText.ifBlank { "(No extracted text)" }
            val fullLayout = StaticLayout.Builder
                .obtain(bodyText, 0, bodyText.length, bodyPaint, contentWidth)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setLineSpacing(4f, 1.15f)
                .setIncludePad(false)
                .build()

            val dateStr = SimpleDateFormat("MMM d, yyyy • HH:mm", Locale.US).format(Date(document.updatedAtMillis))
            var currentLine = 0

            while (currentLine < fullLayout.lineCount || pageNumber == 1) {
                val pageInfo = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber).create()
                val page = pdf.startPage(pageInfo)
                val canvas = page.canvas

                var y = margin
                if (pageNumber == 1) {
                    canvas.drawText(document.title, margin, y + 16f, titlePaint)
                    y += 24f
                    canvas.drawText(
                        "Extracted offline with BetterOCR • $dateStr • ${document.averageConfidence}% confidence",
                        margin,
                        y + 10f,
                        metaPaint
                    )
                    y += 18f
                    canvas.drawLine(margin, y, pageWidth - margin, y, rulePaint)
                    y += 16f
                }

                val maxY = pageHeight - margin - 20f
                while (currentLine < fullLayout.lineCount) {
                    val lineTop = fullLayout.getLineTop(currentLine)
                    val lineBottom = fullLayout.getLineBottom(currentLine)
                    val lineHeight = (lineBottom - lineTop).toFloat()
                    if (y + lineHeight > maxY && currentLine > 0) break

                    val lineStart = fullLayout.getLineStart(currentLine)
                    val lineEnd = fullLayout.getLineEnd(currentLine)
                    val lineText = bodyText.substring(lineStart, lineEnd).trimEnd('\n')
                    val baselineOffset = (fullLayout.getLineBaseline(currentLine) - lineTop).toFloat()
                    canvas.drawText(lineText, margin, y + baselineOffset, bodyPaint)
                    y += lineHeight
                    currentLine++
                }

                canvas.drawText("Page $pageNumber", pageWidth - margin - 40f, pageHeight - 24f, metaPaint)
                pdf.finishPage(page)
                pageNumber++
                if (currentLine >= fullLayout.lineCount) break
            }

            if (includeScanImages) {
                document.pages.forEachIndexed { idx, scanPage ->
                    val file = File(scanPage.imagePath)
                    if (!file.exists()) return@forEachIndexed
                    val bmp = BitmapFactory.decodeFile(file.absolutePath) ?: return@forEachIndexed
                    try {
                        val pageInfo = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber).create()
                        val page = pdf.startPage(pageInfo)
                        val canvas = page.canvas
                        canvas.drawText("Original Scan — Page ${idx + 1}", margin, margin + 10f, metaPaint)

                        val availW = pageWidth - margin * 2
                        val availH = pageHeight - margin * 2 - 28f
                        val scale = min(availW / bmp.width.toFloat(), availH / bmp.height.toFloat())
                        val drawW = bmp.width * scale
                        val drawH = bmp.height * scale
                        val left = (pageWidth - drawW) / 2f
                        val top = margin + 22f
                        canvas.drawBitmap(bmp, null, RectF(left, top, left + drawW, top + drawH), null)
                        canvas.drawText("Page $pageNumber", pageWidth - margin - 40f, pageHeight - 24f, metaPaint)
                        pdf.finishPage(page)
                        pageNumber++
                    } finally {
                        bmp.recycle()
                    }
                }
            }

            FileOutputStream(outFile).use { out -> pdf.writeTo(out) }
        } finally {
            pdf.close()
        }
    }

    private fun writePureKotlinDocx(outFile: File, title: String, body: String) {
        val escapedParagraphs = body.lines().joinToString("\n") { line ->
            val safe = escapeXml(line)
            """<w:p><w:r><w:t xml:space="preserve">$safe</w:t></w:r></w:p>"""
        }

        val contentTypesXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
  <Default Extension="xml" ContentType="application/xml"/>
  <Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>
</Types>"""

        val relsXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/>
</Relationships>"""

        val documentXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
  <w:body>
    <w:p><w:r><w:rPr><w:b/><w:sz w:val="32"/></w:rPr><w:t>${escapeXml(title)}</w:t></w:r></w:p>
    $escapedParagraphs
    <w:sectPr/>
  </w:body>
</w:document>"""

        ZipOutputStream(FileOutputStream(outFile)).use { zip ->
            zip.addTextEntry("[Content_Types].xml", contentTypesXml)
            zip.addTextEntry("_rels/.rels", relsXml)
            zip.addTextEntry("word/document.xml", documentXml)
        }
    }

    private fun ZipOutputStream.addTextEntry(name: String, content: String) {
        putNextEntry(ZipEntry(name))
        write(content.toByteArray(Charsets.UTF_8))
        closeEntry()
    }

    private fun escapeXml(text: String): String = text
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&apos;")
}
