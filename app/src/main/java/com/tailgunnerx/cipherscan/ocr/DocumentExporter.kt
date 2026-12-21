package com.tailgunnerx.cipherscan.ocr

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.tailgunnerx.cipherscan.data.ExportFormat
import com.tailgunnerx.cipherscan.data.ScanDocument
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class DocumentExporter(
    private val context: Context,
    private val ocrEngine: TesseractOcrEngine
) {

    private val exportsDir: File
        get() = File(context.cacheDir, "exports").apply { mkdirs() }

    suspend fun exportToFile(document: ScanDocument, format: ExportFormat): File =
        withContext(Dispatchers.IO) {
            val safeName = document.title
                .replace(Regex("[^a-zA-Z0-9._ -]"), "_")
                .trim()
                .ifBlank { "cipherscan_export" }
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

                ExportFormat.SEARCHABLE_PDF -> {
                    val pageFiles = document.pages.mapNotNull { page ->
                        File(page.imagePath).takeIf { it.exists() }
                    }
                    ocrEngine.createSearchablePdf(
                        imageFiles = pageFiles,
                        outputPdfFile = outFile,
                        language = document.language,
                        requestedMode = document.qualityMode
                    )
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
     * Generates a valid Microsoft Word (.docx) OpenXML archive using pure Kotlin + java.util.zip,
     * keeping APK size minimal and licensing 100% clean.
     */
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
