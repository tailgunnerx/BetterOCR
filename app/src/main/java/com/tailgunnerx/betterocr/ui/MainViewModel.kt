package com.tailgunnerx.betterocr.ui

import android.app.Activity
import android.app.Application
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.tailgunnerx.betterocr.billing.BillingBridgeFactory
import com.tailgunnerx.betterocr.billing.BillingUiState
import com.tailgunnerx.betterocr.data.ExportFormat
import com.tailgunnerx.betterocr.data.FreeTierLimits
import com.tailgunnerx.betterocr.data.ImageFilterMode
import com.tailgunnerx.betterocr.data.OcrLayoutMode
import com.tailgunnerx.betterocr.data.OcrQualityMode
import com.tailgunnerx.betterocr.data.ScanDocument
import com.tailgunnerx.betterocr.data.ScanPage
import com.tailgunnerx.betterocr.data.ScanRepository
import com.tailgunnerx.betterocr.data.UserSettings
import com.tailgunnerx.betterocr.ocr.DocumentExporter
import com.tailgunnerx.betterocr.ocr.ImagePreprocessor
import com.tailgunnerx.betterocr.ocr.TesseractOcrEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

enum class AppDestination {
    SCANNER,
    ARCHIVE,
    SETTINGS,
    CAMERA,
    PAYWALL
}

data class WorkspaceUiState(
    val destination: AppDestination = AppDestination.SCANNER,
    val activeDocument: ScanDocument? = null,
    val selectedPageIndex: Int = 0,
    val previewBitmap: Bitmap? = null,
    val isProcessingOcr: Boolean = false,
    val ocrProgressLabel: String = "",
    val lastOcrDurationMs: Long = 0L,
    val searchQuery: String = "",
    val availableFastLanguages: List<String> = listOf("eng"),
    val availableBestLanguages: List<String> = listOf("eng"),
    val paywallReason: String? = null
)

sealed interface UiEvent {
    data class ShowMessage(val message: String) : UiEvent
    data class ShareExport(val intent: Intent) : UiEvent
}

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val repository = ScanRepository(appContext)
    private val ocrEngine = TesseractOcrEngine(appContext)
    private val exporter = DocumentExporter(appContext, ocrEngine)
    private val billingBridge = BillingBridgeFactory.create(appContext) {
        viewModelScope.launch { repository.setProUnlocked(true) }
    }

    private val _uiState = MutableStateFlow(WorkspaceUiState())
    val uiState: StateFlow<WorkspaceUiState> = _uiState.asStateFlow()

    val documents: StateFlow<List<ScanDocument>> = repository.documents
    val billingState: StateFlow<BillingUiState> = billingBridge.state

    private val _settings = MutableStateFlow(UserSettings())
    val settings: StateFlow<UserSettings> = _settings.asStateFlow()

    private val _events = MutableSharedFlow<UiEvent>()
    val events: SharedFlow<UiEvent> = _events.asSharedFlow()

    val isPro: Boolean
        get() = _settings.value.isProUnlocked || billingState.value.isPro

    init {
        billingBridge.connect()
        viewModelScope.launch {
            repository.settings.collect { prefs ->
                _settings.value = prefs
            }
        }
        viewModelScope.launch {
            ocrEngine.ensureBundledDataReady()
            refreshLanguageInventory()
            repository.loadDocuments()
        }
    }

    fun navigateTo(dest: AppDestination, paywallReason: String? = null) {
        _uiState.update { it.copy(destination = dest, paywallReason = paywallReason) }
    }

    fun startNewDocument() {
        _uiState.update {
            it.copy(
                activeDocument = null,
                selectedPageIndex = 0,
                previewBitmap = null,
                lastOcrDurationMs = 0L,
                destination = AppDestination.SCANNER
            )
        }
    }

    fun openDocument(doc: ScanDocument) {
        _uiState.update {
            it.copy(
                activeDocument = doc,
                selectedPageIndex = 0,
                destination = AppDestination.SCANNER
            )
        }
        reloadCurrentPreview()
    }

    fun selectPage(index: Int) {
        val doc = _uiState.value.activeDocument ?: return
        if (index in doc.pages.indices) {
            _uiState.update { it.copy(selectedPageIndex = index) }
            reloadCurrentPreview()
        }
    }

    fun importImages(uris: List<Uri>, appendToCurrent: Boolean = false, centerCropRatio: Float? = null) {
        if (uris.isEmpty()) return

        val existingCount = if (appendToCurrent) _uiState.value.activeDocument?.pages?.size ?: 0 else 0
        if (!isPro && (existingCount + uris.size) > FreeTierLimits.MAX_FREE_BATCH_PAGES) {
            navigateTo(
                AppDestination.PAYWALL,
                paywallReason = "Multi-page batch scanning is a BetterOCR Pro feature."
            )
            return
        }

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isProcessingOcr = true,
                    ocrProgressLabel = "Deskewing and enhancing ${uris.size} page(s)…",
                    destination = AppDestination.SCANNER
                )
            }

            try {
                val lang = _settings.value.selectedLanguage
                val quality = if (isPro) _settings.value.preferredQuality else OcrQualityMode.FAST
                val layout = _settings.value.preferredLayout
                val newPages = mutableListOf<ScanPage>()
                var totalDuration = 0L
                var lastPreview: Bitmap? = null

                uris.forEachIndexed { idx, uri ->
                    _uiState.update {
                        it.copy(ocrProgressLabel = "Extracting text (${idx + 1}/${uris.size}) • ${quality.label}")
                    }
                    val destFile = File(repository.imagesDir, "scan_${UUID.randomUUID()}.jpg")
                    withContext(Dispatchers.IO) {
                        ImagePreprocessor.importUriToVault(appContext, uri, destFile, centerCropRatio = centerCropRatio)
                    }
                    val processed = withContext(Dispatchers.Default) {
                        ImagePreprocessor.processForOcrAndPreview(
                            destFile.absolutePath,
                            rotationDegrees = 0,
                            filterMode = ImageFilterMode.AUTO_ENHANCE
                        )
                    }
                    val result = try {
                        ocrEngine.recognizeBitmap(
                            bitmap = processed.ocrBitmap,
                            language = lang,
                            requestedMode = quality,
                            layoutMode = layout,
                            detectedSkewDegrees = processed.detectedSkewDegrees
                        )
                    } finally {
                        processed.ocrBitmap.recycle()
                    }
                    lastPreview?.recycle()
                    lastPreview = processed.previewBitmap

                    totalDuration += result.durationMs
                    newPages += ScanPage(
                        imagePath = destFile.absolutePath,
                        extractedText = result.text,
                        confidence = result.confidence,
                        filterMode = ImageFilterMode.AUTO_ENHANCE,
                        layoutMode = layout,
                        detectedSkewDegrees = result.skewDegrees
                    )
                }

                val current = _uiState.value.activeDocument
                val updatedDoc = if (appendToCurrent && current != null) {
                    val mergedPages = current.pages + newPages
                    current.copy(
                        pages = mergedPages,
                        editedText = mergedPages.joinToString("\n\n") { it.extractedText.trim() }.trim(),
                        updatedAtMillis = System.currentTimeMillis()
                    )
                } else {
                    val stamp = SimpleDateFormat("MMM d, HH:mm", Locale.US).format(Date())
                    ScanDocument(
                        title = "Scan $stamp",
                        language = lang,
                        qualityMode = quality,
                        pages = newPages,
                        editedText = newPages.joinToString("\n\n") { it.extractedText.trim() }.trim()
                    )
                }

                val saved = repository.upsertDocument(updatedDoc, enforceFreeLimit = !isPro)
                _uiState.update {
                    it.copy(
                        activeDocument = updatedDoc,
                        selectedPageIndex = updatedDoc.pages.lastIndex.coerceAtLeast(0),
                        previewBitmap = lastPreview,
                        isProcessingOcr = false,
                        ocrProgressLabel = "",
                        lastOcrDurationMs = totalDuration
                    )
                }

                if (!saved) {
                    _events.emit(
                        UiEvent.ShowMessage(
                            "Scan extracted. Free vault limit (${FreeTierLimits.MAX_FREE_ARCHIVE_DOCS} docs) reached."
                        )
                    )
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(isProcessingOcr = false, ocrProgressLabel = "") }
                _events.emit(UiEvent.ShowMessage("OCR failed: ${e.message ?: "Unknown error"}"))
            }
        }
    }

    fun rotateCurrentPage() {
        val doc = _uiState.value.activeDocument ?: return
        val idx = _uiState.value.selectedPageIndex
        val page = doc.pages.getOrNull(idx) ?: return
        reprocessSinglePage(doc, idx, page.copy(rotationDegrees = (page.rotationDegrees + 90) % 360))
    }

    fun applyFilterToCurrentPage(filter: ImageFilterMode) {
        if (filter.requiresPro && !isPro) {
            navigateTo(
                AppDestination.PAYWALL,
                paywallReason = "${filter.label} filter is included in BetterOCR Pro."
            )
            return
        }
        val doc = _uiState.value.activeDocument ?: return
        val idx = _uiState.value.selectedPageIndex
        val page = doc.pages.getOrNull(idx) ?: return
        reprocessSinglePage(doc, idx, page.copy(filterMode = filter))
    }

    fun applyLayoutToCurrentPage(layout: OcrLayoutMode) {
        val doc = _uiState.value.activeDocument ?: return
        val idx = _uiState.value.selectedPageIndex
        val page = doc.pages.getOrNull(idx) ?: return
        viewModelScope.launch { repository.setPreferredLayout(layout) }
        reprocessSinglePage(doc, idx, page.copy(layoutMode = layout))
    }

    private fun reprocessSinglePage(doc: ScanDocument, idx: Int, updatedPage: ScanPage) {
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isProcessingOcr = true,
                    ocrProgressLabel = "Re-scanning (${updatedPage.filterMode.label} • ${updatedPage.layoutMode.label})…"
                )
            }
            try {
                val processed = withContext(Dispatchers.Default) {
                    ImagePreprocessor.processForOcrAndPreview(
                        updatedPage.imagePath,
                        updatedPage.rotationDegrees,
                        updatedPage.filterMode
                    )
                }
                val quality = if (isPro) _settings.value.preferredQuality else OcrQualityMode.FAST
                val result = try {
                    ocrEngine.recognizeBitmap(
                        bitmap = processed.ocrBitmap,
                        language = doc.language,
                        requestedMode = quality,
                        layoutMode = updatedPage.layoutMode,
                        detectedSkewDegrees = processed.detectedSkewDegrees
                    )
                } finally {
                    processed.ocrBitmap.recycle()
                }
                val finalPage = updatedPage.copy(
                    extractedText = result.text,
                    confidence = result.confidence,
                    detectedSkewDegrees = result.skewDegrees
                )
                val newPages = doc.pages.toMutableList().apply { set(idx, finalPage) }
                val updatedDoc = doc.copy(
                    qualityMode = quality,
                    pages = newPages,
                    editedText = newPages.joinToString("\n\n") { it.extractedText.trim() }.trim(),
                    updatedAtMillis = System.currentTimeMillis()
                )
                repository.upsertDocument(updatedDoc, enforceFreeLimit = false)
                _uiState.update {
                    it.copy(
                        activeDocument = updatedDoc,
                        previewBitmap = processed.previewBitmap,
                        isProcessingOcr = false,
                        ocrProgressLabel = "",
                        lastOcrDurationMs = result.durationMs
                    )
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(isProcessingOcr = false, ocrProgressLabel = "") }
                _events.emit(UiEvent.ShowMessage("Re-scan failed: ${e.message}"))
            }
        }
    }

    fun updateActiveTitle(newTitle: String) {
        val doc = _uiState.value.activeDocument ?: return
        val updated = doc.copy(title = newTitle, updatedAtMillis = System.currentTimeMillis())
        _uiState.update { it.copy(activeDocument = updated) }
        viewModelScope.launch { repository.upsertDocument(updated, enforceFreeLimit = false) }
    }

    fun updateActiveText(newText: String) {
        val doc = _uiState.value.activeDocument ?: return
        val updated = doc.copy(editedText = newText, updatedAtMillis = System.currentTimeMillis())
        _uiState.update { it.copy(activeDocument = updated) }
        viewModelScope.launch { repository.upsertDocument(updated, enforceFreeLimit = false) }
    }

    fun exportActiveDocument(format: ExportFormat) {
        if (format.requiresPro && !isPro) {
            navigateTo(
                AppDestination.PAYWALL,
                paywallReason = "${format.label} export is included in BetterOCR Pro."
            )
            return
        }
        val doc = _uiState.value.activeDocument ?: return
        viewModelScope.launch {
            _uiState.update {
                it.copy(isProcessingOcr = true, ocrProgressLabel = "Building ${format.label}…")
            }
            try {
                val file = exporter.exportToFile(doc, format)
                val intent = exporter.buildShareIntent(file, format)
                _uiState.update { it.copy(isProcessingOcr = false, ocrProgressLabel = "") }
                _events.emit(UiEvent.ShareExport(intent))
            } catch (e: Exception) {
                _uiState.update { it.copy(isProcessingOcr = false, ocrProgressLabel = "") }
                _events.emit(UiEvent.ShowMessage("Export failed: ${e.message}"))
            }
        }
    }

    fun deleteDocument(docId: String) {
        viewModelScope.launch {
            repository.deleteDocument(docId)
            if (_uiState.value.activeDocument?.id == docId) {
                _uiState.update { it.copy(activeDocument = null, previewBitmap = null) }
            }
        }
    }

    fun updateSearchQuery(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
    }

    fun filteredDocuments(): List<ScanDocument> = repository.searchDocuments(_uiState.value.searchQuery)

    fun setQualityMode(mode: OcrQualityMode) {
        if (mode.requiresPro && !isPro) {
            navigateTo(
                AppDestination.PAYWALL,
                paywallReason = "Best (tessdata_best) accuracy mode is included in BetterOCR Pro."
            )
            return
        }
        viewModelScope.launch { repository.setPreferredQuality(mode) }
    }

    fun setBiometricLock(enabled: Boolean) {
        if (enabled && !isPro) {
            navigateTo(
                AppDestination.PAYWALL,
                paywallReason = "Biometric vault lock is included in BetterOCR Pro."
            )
            return
        }
        viewModelScope.launch { repository.setBiometricLockEnabled(enabled) }
    }

    fun setLanguage(lang: String) {
        if (lang != "eng" && !isPro) {
            navigateTo(
                AppDestination.PAYWALL,
                paywallReason = "Additional offline language packs are included in BetterOCR Pro."
            )
            return
        }
        viewModelScope.launch { repository.setSelectedLanguage(lang) }
    }

    fun importTrainedDataPack(uri: Uri, targetMode: OcrQualityMode) {
        if (!isPro) {
            navigateTo(
                AppDestination.PAYWALL,
                paywallReason = "Importing custom .traineddata packs is included in BetterOCR Pro."
            )
            return
        }
        viewModelScope.launch {
            try {
                val fileName = resolveFileName(uri) ?: "custom.traineddata"
                val langCode = ocrEngine.importTrainedData(uri, fileName, targetMode)
                refreshLanguageInventory()
                repository.setSelectedLanguage(langCode)
                _events.emit(UiEvent.ShowMessage("Installed offline language '$langCode' (${targetMode.label})."))
            } catch (e: Exception) {
                _events.emit(UiEvent.ShowMessage("Import failed: ${e.message}"))
            }
        }
    }

    fun setDebugProPreview(enabled: Boolean) {
        viewModelScope.launch {
            repository.setProUnlocked(enabled)
            _events.emit(
                UiEvent.ShowMessage(
                    if (enabled) "Pro mode active." else "Free tier preview active."
                )
            )
        }
    }

    fun launchProPurchase(activity: Activity) = billingBridge.launchPurchase(activity)

    fun restorePurchases() = billingBridge.restorePurchases()

    private fun reloadCurrentPreview() {
        val doc = _uiState.value.activeDocument ?: return
        val page = doc.pages.getOrNull(_uiState.value.selectedPageIndex) ?: return
        viewModelScope.launch {
            val bmp = withContext(Dispatchers.Default) {
                runCatching {
                    ImagePreprocessor.loadPreviewOnly(
                        page.imagePath,
                        page.rotationDegrees,
                        page.filterMode
                    )
                }.getOrNull()
            }
            _uiState.update { it.copy(previewBitmap = bmp) }
        }
    }

    private fun refreshLanguageInventory() {
        _uiState.update {
            it.copy(
                availableFastLanguages = ocrEngine.availableLanguages(OcrQualityMode.FAST).ifEmpty { listOf("eng") },
                availableBestLanguages = ocrEngine.availableLanguages(OcrQualityMode.BEST).ifEmpty { listOf("eng") }
            )
        }
    }

    private fun resolveFileName(uri: Uri): String? {
        appContext.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && cursor.moveToFirst()) return cursor.getString(idx)
        }
        return uri.lastPathSegment
    }

    override fun onCleared() {
        billingBridge.disconnect()
        super.onCleared()
    }
}
