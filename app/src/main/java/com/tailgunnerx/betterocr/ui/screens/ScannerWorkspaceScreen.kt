package com.tailgunnerx.betterocr.ui.screens

import android.content.ClipDescription
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.NoteAdd
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.IosShare
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.DragAndDropTarget
import androidx.compose.ui.draganddrop.mimeTypes
import androidx.compose.ui.draganddrop.toAndroidDragEvent
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tailgunnerx.betterocr.data.ExportFormat
import com.tailgunnerx.betterocr.data.ImageFilterMode
import com.tailgunnerx.betterocr.data.OcrLayoutMode
import com.tailgunnerx.betterocr.data.ScanDocument
import com.tailgunnerx.betterocr.ui.WorkspaceUiState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

private val BlueprintShape = RoundedCornerShape(6.dp)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ScannerWorkspaceScreen(
    state: WorkspaceUiState,
    recentDocuments: List<ScanDocument>,
    isExpanded: Boolean,
    isPro: Boolean,
    hasCamera: Boolean,
    onOpenCamera: () -> Unit,
    onPickImages: (append: Boolean) -> Unit,
    onDropImages: (List<Uri>) -> Unit,
    onOpenDocument: (ScanDocument) -> Unit,
    onNewDocument: () -> Unit,
    onSelectPage: (Int) -> Unit,
    onRotatePage: () -> Unit,
    onApplyFilter: (ImageFilterMode) -> Unit,
    onApplyLayout: (OcrLayoutMode) -> Unit,
    onUpdateTitle: (String) -> Unit,
    onUpdateText: (String) -> Unit,
    onExport: (ExportFormat) -> Unit,
    onCopiedToast: () -> Unit,
    onUpgradeClick: () -> Unit
) {
    var isDragHovering by remember { mutableStateOf(false) }

    val dropTarget = remember(onDropImages) {
        object : DragAndDropTarget {
            override fun onEntered(event: DragAndDropEvent) {
                isDragHovering = true
            }

            override fun onExited(event: DragAndDropEvent) {
                isDragHovering = false
            }

            override fun onEnded(event: DragAndDropEvent) {
                isDragHovering = false
            }

            override fun onDrop(event: DragAndDropEvent): Boolean {
                isDragHovering = false
                val clipData = event.toAndroidDragEvent().clipData ?: return false
                val uris = buildList {
                    for (i in 0 until clipData.itemCount) {
                        clipData.getItemAt(i).uri?.let { add(it) }
                    }
                }
                if (uris.isNotEmpty()) {
                    onDropImages(uris)
                    return true
                }
                return false
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .dragAndDropTarget(
                shouldStartDragAndDrop = { event ->
                    event.mimeTypes().any { it.startsWith("image/") || it == ClipDescription.MIMETYPE_TEXT_URILIST }
                },
                target = dropTarget
            )
            .then(
                if (isDragHovering) {
                    Modifier.border(2.dp, MaterialTheme.colorScheme.primary)
                } else {
                    Modifier
                }
            )
    ) {
        val doc = state.activeDocument
        if (doc == null) {
            StartWorkspace(
                recentDocuments = recentDocuments,
                isExpanded = isExpanded,
                isPro = isPro,
                hasCamera = hasCamera,
                onOpenCamera = onOpenCamera,
                onPickImages = { onPickImages(false) },
                onOpenDocument = onOpenDocument,
                onUpgradeClick = onUpgradeClick
            )
        } else if (isExpanded) {
            // Palantir Blueprint Split-Pane Desktop Inspector (Samsung DeX / Tablet)
            Column(modifier = Modifier.fillMaxSize()) {
                WorkspaceTopBar(
                    doc = doc,
                    state = state,
                    isPro = isPro,
                    hasCamera = hasCamera,
                    onNewDocument = onNewDocument,
                    onOpenCamera = onOpenCamera,
                    onAddPage = { onPickImages(true) },
                    onRotatePage = onRotatePage,
                    onExport = onExport,
                    onCopiedToast = onCopiedToast
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                Row(modifier = Modifier.fillMaxSize()) {
                    DesktopImageInspector(
                        state = state,
                        doc = doc,
                        isPro = isPro,
                        onSelectPage = onSelectPage,
                        onApplyFilter = onApplyFilter,
                        onApplyLayout = onApplyLayout,
                        modifier = Modifier
                            .weight(0.95f)
                            .fillMaxHeight()
                    )
                    VerticalDivider(color = MaterialTheme.colorScheme.outline)
                    DesktopTextInspector(
                        doc = doc,
                        onUpdateTitle = onUpdateTitle,
                        onUpdateText = onUpdateText,
                        modifier = Modifier
                            .weight(1.05f)
                            .fillMaxHeight()
                    )
                }
            }
        } else {
            // Phone Compact Layout: single LazyColumn (zero nested scroll fighting, locked 120Hz)
            CompactSingleScrollWorkspace(
                state = state,
                doc = doc,
                isPro = isPro,
                hasCamera = hasCamera,
                onNewDocument = onNewDocument,
                onOpenCamera = onOpenCamera,
                onAddPage = { onPickImages(true) },
                onSelectPage = onSelectPage,
                onRotatePage = onRotatePage,
                onApplyFilter = onApplyFilter,
                onApplyLayout = onApplyLayout,
                onUpdateTitle = onUpdateTitle,
                onUpdateText = onUpdateText,
                onExport = onExport,
                onCopiedToast = onCopiedToast
            )
        }

        if (state.isProcessingOcr) {
            Surface(
                color = MaterialTheme.colorScheme.background.copy(alpha = 0.82f),
                modifier = Modifier.fillMaxSize()
            ) {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                    Surface(
                        shape = BlueprintShape,
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.5.dp)
                            Column {
                                Text(
                                    text = state.ocrProgressLabel.ifBlank { "Running offline OCR…" },
                                    style = MaterialTheme.typography.titleSmall
                                )
                                Text(
                                    text = "On-device Tesseract 5 + Leptonica",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StartWorkspace(
    recentDocuments: List<ScanDocument>,
    isExpanded: Boolean,
    isPro: Boolean,
    hasCamera: Boolean,
    onOpenCamera: () -> Unit,
    onPickImages: () -> Unit,
    onOpenDocument: (ScanDocument) -> Unit,
    onUpgradeClick: () -> Unit
) {
    val formatter = remember { SimpleDateFormat("MMM d • HH:mm", Locale.US) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "header") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = if (isPro) "BetterOCR Pro" else "BetterOCR",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = if (isExpanded) {
                            "Offline Tesseract 5 workspace • Drop images or press Ctrl+O"
                        } else {
                            "Offline on-device text extraction"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (!isPro) {
                    OutlinedButton(onClick = onUpgradeClick, shape = BlueprintShape) {
                        Text("Upgrade")
                    }
                }
            }
        }

        item(key = "actions") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (hasCamera) {
                    Button(
                        onClick = onOpenCamera,
                        shape = BlueprintShape,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                    ) {
                        Icon(Icons.Default.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Scan camera")
                    }
                }
                OutlinedButton(
                    onClick = onPickImages,
                    shape = BlueprintShape,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                ) {
                    Icon(Icons.Default.FileOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(if (isExpanded) "Import (Ctrl+O)" else "Import image")
                }
            }
        }

        item(key = "divider") {
            HorizontalDivider(color = MaterialTheme.colorScheme.outline)
        }

        item(key = "recent_header") {
            Text(
                text = "Recent scans",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (recentDocuments.isEmpty()) {
            item(key = "empty_recent") {
                Surface(
                    shape = BlueprintShape,
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "No scans yet",
                            style = MaterialTheme.typography.titleSmall
                        )
                        Text(
                            text = "Capture a page with your camera or import an image from storage. Everything stays locally on this device.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            items(recentDocuments.take(8), key = { it.id }) { doc ->
                Surface(
                    shape = BlueprintShape,
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenDocument(doc) }
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = doc.title,
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = "${doc.averageConfidence}%",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.secondary
                            )
                        }
                        Text(
                            text = "${doc.pages.size} page(s) • ${formatter.format(Date(doc.updatedAtMillis))}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (doc.combinedText.isNotBlank()) {
                            Text(
                                text = doc.combinedText,
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CompactSingleScrollWorkspace(
    state: WorkspaceUiState,
    doc: ScanDocument,
    isPro: Boolean,
    hasCamera: Boolean,
    onNewDocument: () -> Unit,
    onOpenCamera: () -> Unit,
    onAddPage: () -> Unit,
    onSelectPage: (Int) -> Unit,
    onRotatePage: () -> Unit,
    onApplyFilter: (ImageFilterMode) -> Unit,
    onApplyLayout: (OcrLayoutMode) -> Unit,
    onUpdateTitle: (String) -> Unit,
    onUpdateText: (String) -> Unit,
    onExport: (ExportFormat) -> Unit,
    onCopiedToast: () -> Unit
) {
    val activePage = doc.pages.getOrNull(state.selectedPageIndex)
    val cachedPreview = remember(state.previewBitmap) {
        state.previewBitmap?.asImageBitmap()
    }
    var showAdvancedTuning by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxSize()) {
        WorkspaceTopBar(
            doc = doc,
            state = state,
            isPro = isPro,
            hasCamera = hasCamera,
            onNewDocument = onNewDocument,
            onOpenCamera = onOpenCamera,
            onAddPage = onAddPage,
            onRotatePage = onRotatePage,
            onExport = onExport,
            onCopiedToast = onCopiedToast
        )
        HorizontalDivider(color = MaterialTheme.colorScheme.outline)

        // Single flat LazyColumn prevents all nested-scroll jank on phones
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .weight(1f),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (doc.pages.size > 1) {
                item(key = "page_tabs") {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        doc.pages.forEachIndexed { idx, _ ->
                            FilterChip(
                                selected = idx == state.selectedPageIndex,
                                onClick = { onSelectPage(idx) },
                                label = { Text("Page ${idx + 1}") }
                            )
                        }
                    }
                }
            }

            item(key = "image_preview") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(220.dp)
                        .clip(BlueprintShape)
                        .background(MaterialTheme.colorScheme.surface)
                        .border(1.dp, MaterialTheme.colorScheme.outline, BlueprintShape),
                    contentAlignment = Alignment.Center
                ) {
                    if (cachedPreview != null) {
                        Image(
                            bitmap = cachedPreview,
                            contentDescription = "Scanned page preview",
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Fit
                        )
                    } else {
                        Icon(
                            Icons.Default.Description,
                            contentDescription = null,
                            modifier = Modifier.size(40.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            item(key = "advanced_tuning") {
                Surface(
                    shape = BlueprintShape,
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { showAdvancedTuning = !showAdvancedTuning }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(
                                    text = "Advanced OCR tuning",
                                    style = MaterialTheme.typography.labelLarge
                                )
                                Text(
                                    text = "Auto: ${activePage?.filterMode?.label ?: "Smart Clean"} • ${activePage?.layoutMode?.label ?: "Smart Dual"}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Icon(
                                if (showAdvancedTuning) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                contentDescription = if (showAdvancedTuning) "Collapse advanced tuning" else "Expand advanced tuning"
                            )
                        }

                        if (showAdvancedTuning) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "Image filter",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Row(
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    ImageFilterMode.entries.forEach { mode ->
                                        val locked = mode.requiresPro && !isPro
                                        FilterChip(
                                            selected = activePage?.filterMode == mode,
                                            onClick = { onApplyFilter(mode) },
                                            label = { Text(mode.label) },
                                            leadingIcon = if (locked) {
                                                { Icon(Icons.Default.Lock, contentDescription = null, modifier = Modifier.size(14.dp)) }
                                            } else null
                                        )
                                    }
                                }

                                Text(
                                    text = "Layout mode",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Row(
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    OcrLayoutMode.entries.forEach { layout ->
                                        FilterChip(
                                            selected = activePage?.layoutMode == layout,
                                            onClick = { onApplyLayout(layout) },
                                            label = { Text(layout.label) }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item(key = "metrics_row") {
                val skew = activePage?.detectedSkewDegrees ?: 0f
                Text(
                    text = buildString {
                        append("Confidence ${doc.averageConfidence}%")
                        if (state.lastOcrDurationMs > 0) append(" • ${state.lastOcrDurationMs} ms")
                        if (abs(skew) >= 0.6f) append(" • Deskewed ${"%.1f".format(skew)}°")
                        append(" • ${doc.qualityMode.label}")
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.secondary
                )
            }

            item(key = "doc_title") {
                OutlinedTextField(
                    value = doc.title,
                    onValueChange = onUpdateTitle,
                    singleLine = true,
                    label = { Text("Document title") },
                    shape = BlueprintShape,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            item(key = "extracted_text") {
                // Auto-expands with text instead of trapping vertical scroll in a fixed inner box
                OutlinedTextField(
                    value = doc.combinedText,
                    onValueChange = onUpdateText,
                    minLines = 8,
                    label = { Text("Extracted text") },
                    shape = BlueprintShape,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                    placeholder = { Text("Extracted text appears here…") },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
private fun WorkspaceTopBar(
    doc: ScanDocument,
    state: WorkspaceUiState,
    isPro: Boolean,
    hasCamera: Boolean,
    onNewDocument: () -> Unit,
    onOpenCamera: () -> Unit,
    onAddPage: () -> Unit,
    onRotatePage: () -> Unit,
    onExport: (ExportFormat) -> Unit,
    onCopiedToast: () -> Unit
) {
    val clipboard = LocalClipboardManager.current
    var exportMenuOpen by remember { mutableStateOf(false) }

    Surface(color = MaterialTheme.colorScheme.surface) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onNewDocument) {
                    Icon(Icons.AutoMirrored.Filled.NoteAdd, contentDescription = "Back to scans")
                }
                IconButton(onClick = onRotatePage) {
                    Icon(Icons.AutoMirrored.Filled.RotateRight, contentDescription = "Rotate 90°")
                }
                if (hasCamera) {
                    IconButton(onClick = onOpenCamera) {
                        Icon(Icons.Default.CameraAlt, contentDescription = "Capture page")
                    }
                }
                IconButton(onClick = onAddPage) {
                    Icon(
                        if (isPro) Icons.Default.Add else Icons.Default.Lock,
                        contentDescription = "Add page to batch"
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                IconButton(
                    onClick = {
                        clipboard.setText(AnnotatedString(doc.combinedText))
                        onCopiedToast()
                    }
                ) {
                    Icon(Icons.Default.ContentCopy, contentDescription = "Copy text")
                }

                Box {
                    Button(
                        onClick = { exportMenuOpen = true },
                        shape = BlueprintShape,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                    ) {
                        Icon(Icons.Default.IosShare, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Export")
                    }
                    DropdownMenu(
                        expanded = exportMenuOpen,
                        onDismissRequest = { exportMenuOpen = false }
                    ) {
                        ExportFormat.entries.forEach { fmt ->
                            val locked = fmt.requiresPro && !isPro
                            DropdownMenuItem(
                                text = { Text(if (locked) "${fmt.label} (Pro)" else fmt.label) },
                                trailingIcon = if (locked) {
                                    { Icon(Icons.Default.Lock, contentDescription = null, modifier = Modifier.size(16.dp)) }
                                } else null,
                                onClick = {
                                    exportMenuOpen = false
                                    onExport(fmt)
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DesktopImageInspector(
    state: WorkspaceUiState,
    doc: ScanDocument,
    isPro: Boolean,
    onSelectPage: (Int) -> Unit,
    onApplyFilter: (ImageFilterMode) -> Unit,
    onApplyLayout: (OcrLayoutMode) -> Unit,
    modifier: Modifier = Modifier
) {
    val activePage = doc.pages.getOrNull(state.selectedPageIndex)
    val cachedPreview = remember(state.previewBitmap) {
        state.previewBitmap?.asImageBitmap()
    }
    var showAdvancedTuning by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .background(MaterialTheme.colorScheme.background)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (doc.pages.size > 1) {
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                doc.pages.forEachIndexed { idx, _ ->
                    FilterChip(
                        selected = idx == state.selectedPageIndex,
                        onClick = { onSelectPage(idx) },
                        label = { Text("Page ${idx + 1}") }
                    )
                }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clip(BlueprintShape)
                .background(MaterialTheme.colorScheme.surface)
                .border(1.dp, MaterialTheme.colorScheme.outline, BlueprintShape),
            contentAlignment = Alignment.Center
        ) {
            if (cachedPreview != null) {
                Image(
                    bitmap = cachedPreview,
                    contentDescription = "Scanned page preview",
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Fit
                )
            } else {
                Icon(
                    Icons.Default.Description,
                    contentDescription = null,
                    modifier = Modifier.size(48.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            ImageFilterMode.entries.forEach { mode ->
                val locked = mode.requiresPro && !isPro
                FilterChip(
                    selected = activePage?.filterMode == mode,
                    onClick = { onApplyFilter(mode) },
                    label = { Text(mode.label) },
                    leadingIcon = if (locked) {
                        { Icon(Icons.Default.Lock, contentDescription = null, modifier = Modifier.size(14.dp)) }
                    } else null
                )
            }
        }

        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            OcrLayoutMode.entries.forEach { layout ->
                FilterChip(
                    selected = activePage?.layoutMode == layout,
                    onClick = { onApplyLayout(layout) },
                    label = { Text(layout.label) }
                )
            }
        }
    }
}

@Composable
private fun DesktopTextInspector(
    doc: ScanDocument,
    onUpdateTitle: (String) -> Unit,
    onUpdateText: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .background(MaterialTheme.colorScheme.surface)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        OutlinedTextField(
            value = doc.title,
            onValueChange = onUpdateTitle,
            singleLine = true,
            label = { Text("Document title") },
            shape = BlueprintShape,
            modifier = Modifier.fillMaxWidth()
        )
        Text(
            text = "Confidence ${doc.averageConfidence}% • ${doc.qualityMode.label} • ${doc.language.uppercase()}",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.secondary
        )
        OutlinedTextField(
            value = doc.combinedText,
            onValueChange = onUpdateText,
            shape = BlueprintShape,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
            placeholder = { Text("Extracted text appears here…") }
        )
    }
}
