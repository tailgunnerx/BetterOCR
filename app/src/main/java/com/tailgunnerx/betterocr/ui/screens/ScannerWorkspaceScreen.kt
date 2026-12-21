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
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.IosShare
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.automirrored.filled.NoteAdd
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.WorkspacePremium
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.unit.dp
import com.tailgunnerx.betterocr.data.ExportFormat
import com.tailgunnerx.betterocr.data.ImageFilterMode
import com.tailgunnerx.betterocr.data.ScanDocument
import com.tailgunnerx.betterocr.ui.WorkspaceUiState

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ScannerWorkspaceScreen(
    state: WorkspaceUiState,
    isExpanded: Boolean,
    isPro: Boolean,
    hasCamera: Boolean,
    onOpenCamera: () -> Unit,
    onPickImages: (append: Boolean) -> Unit,
    onDropImages: (List<Uri>) -> Unit,
    onNewDocument: () -> Unit,
    onSelectPage: (Int) -> Unit,
    onRotatePage: () -> Unit,
    onApplyFilter: (ImageFilterMode) -> Unit,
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
            .dragAndDropTarget(
                shouldStartDragAndDrop = { event ->
                    event.mimeTypes().any { it.startsWith("image/") || it == ClipDescription.MIMETYPE_TEXT_URILIST }
                },
                target = dropTarget
            )
            .then(
                if (isDragHovering) {
                    Modifier.border(3.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(12.dp))
                } else {
                    Modifier
                }
            )
    ) {
        val doc = state.activeDocument
        if (doc == null) {
            EmptyScannerHero(
                isExpanded = isExpanded,
                isPro = isPro,
                hasCamera = hasCamera,
                onOpenCamera = onOpenCamera,
                onPickImages = { onPickImages(false) },
                onUpgradeClick = onUpgradeClick
            )
        } else if (isExpanded) {
            // Samsung DeX / Tablet Split-Pane Workspace
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                DocumentPreviewPane(
                    state = state,
                    doc = doc,
                    isPro = isPro,
                    hasCamera = hasCamera,
                    onOpenCamera = onOpenCamera,
                    onAddPage = { onPickImages(true) },
                    onSelectPage = onSelectPage,
                    onRotatePage = onRotatePage,
                    onApplyFilter = onApplyFilter,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                )
                ExtractedTextPane(
                    state = state,
                    doc = doc,
                    isPro = isPro,
                    onNewDocument = onNewDocument,
                    onUpdateTitle = onUpdateTitle,
                    onUpdateText = onUpdateText,
                    onExport = onExport,
                    onCopiedToast = onCopiedToast,
                    modifier = Modifier
                        .weight(1.1f)
                        .fillMaxHeight()
                )
            }
        } else {
            // Phone Compact Single-Column Workspace
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                DocumentPreviewPane(
                    state = state,
                    doc = doc,
                    isPro = isPro,
                    hasCamera = hasCamera,
                    onOpenCamera = onOpenCamera,
                    onAddPage = { onPickImages(true) },
                    onSelectPage = onSelectPage,
                    onRotatePage = onRotatePage,
                    onApplyFilter = onApplyFilter,
                    modifier = Modifier.fillMaxWidth()
                )
                ExtractedTextPane(
                    state = state,
                    doc = doc,
                    isPro = isPro,
                    onNewDocument = onNewDocument,
                    onUpdateTitle = onUpdateTitle,
                    onUpdateText = onUpdateText,
                    onExport = onExport,
                    onCopiedToast = onCopiedToast,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(420.dp)
                )
            }
        }

        if (state.isProcessingOcr) {
            Surface(
                color = MaterialTheme.colorScheme.scrim.copy(alpha = 0.65f),
                modifier = Modifier.fillMaxSize()
            ) {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Card(shape = RoundedCornerShape(16.dp)) {
                        Column(
                            modifier = Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            CircularProgressIndicator()
                            Text(
                                text = state.ocrProgressLabel.ifBlank { "Running offline OCR…" },
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                text = "100% On-Device • Tesseract 5 NDK",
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

@Composable
private fun EmptyScannerHero(
    isExpanded: Boolean,
    isPro: Boolean,
    hasCamera: Boolean,
    onOpenCamera: () -> Unit,
    onPickImages: () -> Unit,
    onUpgradeClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Surface(
            color = MaterialTheme.colorScheme.primaryContainer,
            shape = RoundedCornerShape(24.dp)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    Icons.Default.Shield,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.onPrimaryContainer
                )
                Text(
                    text = "100% OFFLINE • AIRPLANE-MODE READY",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
        }

        Spacer(Modifier.height(20.dp))
        Text(
            text = "Private Document OCR",
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = if (isExpanded) {
                "Drop images directly from Samsung DeX My Files, import from storage (Ctrl+O), or capture with camera. Zero cloud uploads."
            } else {
                "Extract text locally with Tesseract 5 C++. No accounts, no cloud uploads, no subscriptions."
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Spacer(Modifier.height(28.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (hasCamera) {
                Button(onClick = onOpenCamera) {
                    Icon(Icons.Default.CameraAlt, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Scan Camera")
                }
            }
            FilledTonalButton(onClick = onPickImages) {
                Icon(Icons.Default.FileOpen, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(if (isExpanded) "Import Images (Ctrl+O)" else "Import Image")
            }
        }

        if (!isPro) {
            Spacer(Modifier.height(24.dp))
            OutlinedButton(onClick = onUpgradeClick) {
                Icon(Icons.Default.WorkspacePremium, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Unlock Pro — Batch, Searchable PDF, DOCX & Best Accuracy")
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DocumentPreviewPane(
    state: WorkspaceUiState,
    doc: ScanDocument,
    isPro: Boolean,
    hasCamera: Boolean,
    onOpenCamera: () -> Unit,
    onAddPage: () -> Unit,
    onSelectPage: (Int) -> Unit,
    onRotatePage: () -> Unit,
    onApplyFilter: (ImageFilterMode) -> Unit,
    modifier: Modifier = Modifier
) {
    val activePage = doc.pages.getOrNull(state.selectedPageIndex)

    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Page ${state.selectedPageIndex + 1} of ${doc.pages.size}",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    IconButton(onClick = onRotatePage) {
                        Icon(Icons.AutoMirrored.Filled.RotateRight, contentDescription = "Rotate 90° (Ctrl+R)")
                    }
                    if (hasCamera) {
                        IconButton(onClick = onOpenCamera) {
                            Icon(Icons.Default.CameraAlt, contentDescription = "Camera Capture")
                        }
                    }
                    AssistChip(
                        onClick = onAddPage,
                        label = { Text(if (isPro) "Add Page" else "Add Page (Pro)") },
                        leadingIcon = {
                            Icon(
                                if (isPro) Icons.Default.Add else Icons.Default.Lock,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    )
                }
            }

            if (doc.pages.size > 1) {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    doc.pages.forEachIndexed { idx, _ ->
                        FilterChip(
                            selected = idx == state.selectedPageIndex,
                            onClick = { onSelectPage(idx) },
                            label = { Text("P${idx + 1}") }
                        )
                    }
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(260.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center
            ) {
                val bmp = state.previewBitmap
                if (bmp != null) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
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

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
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
        }
    }
}

@Composable
private fun ExtractedTextPane(
    state: WorkspaceUiState,
    doc: ScanDocument,
    isPro: Boolean,
    onNewDocument: () -> Unit,
    onUpdateTitle: (String) -> Unit,
    onUpdateText: (String) -> Unit,
    onExport: (ExportFormat) -> Unit,
    onCopiedToast: () -> Unit,
    modifier: Modifier = Modifier
) {
    val clipboard = LocalClipboardManager.current
    var exportMenuOpen by remember { mutableStateOf(false) }

    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = doc.title,
                    onValueChange = onUpdateTitle,
                    singleLine = true,
                    label = { Text("Document Title") },
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                IconButton(onClick = onNewDocument) {
                    Icon(Icons.AutoMirrored.Filled.NoteAdd, contentDescription = "New Scan")
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = buildString {
                        append("Confidence: ${doc.averageConfidence}%")
                        if (state.lastOcrDurationMs > 0) append(" • ${state.lastOcrDurationMs} ms")
                        append(" • ${doc.language.uppercase()}")
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.secondary
                )

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(
                        onClick = {
                            clipboard.setText(AnnotatedString(doc.combinedText))
                            onCopiedToast()
                        }
                    ) {
                        Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Copy")
                    }

                    Box {
                        Button(onClick = { exportMenuOpen = true }) {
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
                                    text = {
                                        Text(if (locked) "${fmt.label} (Pro)" else fmt.label)
                                    },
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

            HorizontalDivider()

            OutlinedTextField(
                value = doc.combinedText,
                onValueChange = onUpdateText,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                placeholder = { Text("Extracted text appears here and is editable before exporting…") }
            )
        }
    }
}
