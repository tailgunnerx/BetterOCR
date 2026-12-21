package com.tailgunnerx.cipherscan.ui

import android.app.Activity
import android.app.Application
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.tailgunnerx.cipherscan.billing.BillingBridgeFactory
import com.tailgunnerx.cipherscan.billing.BillingUiState
import com.tailgunnerx.cipherscan.data.ExportFormat
import com.tailgunnerx.cipherscan.data.FreeTierLimits
import com.tailgunnerx.cipherscan.data.ImageFilterMode
import com.tailgunnerx.cipherscan.data.OcrQualityMode
import com.tailgunnerx.cipherscan.data.ScanDocument
import com.tailgunnerx.cipherscan.data.ScanPage
import com.tailgunnerx.cipherscan.data.ScanRepository
import com.tailgunnerx.cipherscan.data.UserSettings
import com.tailgunnerx.cipherscan.ocr.DocumentExporter
import com.tailgunnerx.cipherscan.ocr.ImagePreprocessor
import com.tailgunnerx.cipherscan.ocr.TesseractOcrEngine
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
    val availableBestLanguages: List<String> = emptyList(),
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

    fun importImages(uris: List<Uri>, appendToCurrent: Boolean = false) {
        if (uris.isEmpty()) return

        val existingCount = if (appendToCurrent) _uiState.value.activeDocument?.pages?.size ?: 0 else 0
        if (!isPro && (existingCount + uris.size) > FreeTierLimits.MAX_FREE_BATCH_PAGES) {
            navigateTo(
                AppDestination.PAYWALL,
                paywallReason = "Multi-page batch scanning is a CipherScan Pro feature. Free tier supports single-page scans."
            )
            return
        }

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isProcessingOcr = true,
                    ocrProgressLabel = "Preparing ${uris.size} page(s) offline…",
                    destination = AppDestination.SCANNER
                )
            }

            try {
                val lang = _settings.value.selectedLanguage
                val quality = if (isPro) _settings.value.preferredQuality else OcrQualityMode.FAST
                val newPages = mutableListOf<ScanPage>()
                var totalDuration = 0L

                uris.forEachIndexed { idx, uri ->
                    _uiState.update {
                        it.copy(ocrProgressLabel = "Running Tesseract 5 OCR (Page ${idx + 1}/${uris.size})…")
                    }
                    val destFile = File(repository.imagesDir, "scan_${UUID.randomUUID()}.jpg")
                    withContext(Dispatchers.IO) {
                        ImagePreprocessor.importUriToVault(appContext, uri, destFile)
                    }
                    val bmp = withContext(Dispatchers.Default) {
                        ImagePreprocessor.loadProcessedBitmap(destFile.absolutePath, 0, ImageFilterMode.ORIGINAL)
                    }
                    val result = try {
                        ocrEngine.recognizeBitmap(bmp, language = lang, requestedMode = quality)
                    } finally {
                        bmp.recycle()
                    }
                    totalDuration += result.durationMs
                    newPages += ScanPage(
                        imagePath = destFile.absolutePath,
                        extractedText = result.text,
                        confidence = result.confidence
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
                        isProcessingOcr = false,
                        ocrProgressLabel = "",
                        lastOcrDurationMs = totalDuration
                    )
                }
                reloadCurrentPreview()

                if (!saved) {
                    _events.emit(
                        UiEvent.ShowMessage(
                            "OCR complete! Archive limit (${FreeTierLimits.MAX_FREE_ARCHIVE_DOCS} docs) reached — upgrade to Pro for unlimited local storage."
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
        val rotated = page.copy(rotationDegrees = (page.rotationDegrees + 90) % 360)
        reprocessSinglePage(doc, idx, rotated)
    }

    fun applyFilterToCurrentPage(filter: ImageFilterMode) {
        if (filter.requiresPro && !isPro) {
            navigateTo(
                AppDestination.PAYWALL,
                paywallReason = "${filter.label} image enhancement is part of CipherScan Pro."
            )
            return
        }
        val doc = _uiState.value.activeDocument ?: return
        val idx = _uiState.value.selectedPageIndex
        val page = doc.pages.getOrNull(idx) ?: return
        reprocessSinglePage(doc, idx, page.copy(filterMode = filter))
    }

    private fun reprocessSinglePage(doc: ScanDocument, idx: Int, updatedPage: ScanPage) {
        viewModelScope.launch {
            _uiState.update {
                it.copy(isProcessingOcr = true, ocrProgressLabel = "Re-running offline OCR…")
            }
            try {
                val bmp = withContext(Dispatchers.Default) {
                    ImagePreprocessor.loadProcessedBitmap(
                        updatedPage.imagePath,
                        updatedPage.rotationDegrees,
                        updatedPage.filterMode
                    )
                }
                val quality = if (isPro) _settings.value.preferredQuality else OcrQualityMode.FAST
                val result = ocrEngine.recognizeBitmap(
                    bitmap = bmp,
                    language = doc.language,
                    requestedMode = quality
                )
                val finalPage = updatedPage.copy(
                    extractedText = result.text,
                    confidence = result.confidence
                )
                val newPages = doc.pages.toMutableList().apply { set(idx, finalPage) }
                val updatedDoc = doc.copy(
                    pages = newPages,
                    editedText = newPages.joinToString("\n\n") { it.extractedText.trim() }.trim(),
                    updatedAtMillis = System.currentTimeMillis()
                )
                repository.upsertDocument(updatedDoc, enforceFreeLimit = false)
                _uiState.update {
                    it.copy(
                        activeDocument = updatedDoc,
                        previewBitmap = bmp,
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
                paywallReason = "${format.label} export unlocks with CipherScan Pro (one-time purchase)."
            )
            return
        }
        val doc = _uiState.value.activeDocument ?: return
        viewModelScope.launch {
            _uiState.update {
                it.copy(isProcessingOcr = true, ocrProgressLabel = "Building ${format.label} offline…")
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
                paywallReason = "High-Accuracy (tessdata_best) mode requires CipherScan Pro."
            )
            return
        }
        viewModelScope.launch { repository.setPreferredQuality(mode) }
    }

    fun setBiometricLock(enabled: Boolean) {
        if (enabled && !isPro) {
            navigateTo(
                AppDestination.PAYWALL,
                paywallReason = "Biometric Vault Lock is a CipherScan Pro privacy feature."
            )
            return
        }
        viewModelScope.launch { repository.setBiometricLockEnabled(enabled) }
    }

    fun setLanguage(lang: String) {
        if (lang != "eng" && !isPro) {
            navigateTo(
                AppDestination.PAYWALL,
                paywallReason = "Multi-language offline OCR packs unlock with CipherScan Pro."
            )
            return
        }
        viewModelScope.launch { repository.setSelectedLanguage(lang) }
    }

    fun importTrainedDataPack(uri: Uri, targetMode: OcrQualityMode) {
        if (!isPro) {
            navigateTo(
                AppDestination.PAYWALL,
                paywallReason = "Importing custom/high-accuracy .traineddata models requires CipherScan Pro."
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
                    if (enabled) "Pro Preview enabled locally." else "Switched back to Free tier."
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
                    ImagePreprocessor.loadProcessedBitmap(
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
                availableBestLanguages = ocrEngine.availableLanguages(OcrQualityMode.BEST)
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
