package com.tailgunnerx.betterocr

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.windowsizeclass.ExperimentalMaterial3WindowSizeClassApi
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.material3.windowsizeclass.calculateWindowSizeClass
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.tailgunnerx.betterocr.data.ExportFormat
import com.tailgunnerx.betterocr.data.OcrQualityMode
import com.tailgunnerx.betterocr.ui.AppDestination
import com.tailgunnerx.betterocr.ui.MainViewModel
import com.tailgunnerx.betterocr.ui.UiEvent
import com.tailgunnerx.betterocr.ui.screens.ArchiveScreen
import com.tailgunnerx.betterocr.ui.screens.CameraCaptureScreen
import com.tailgunnerx.betterocr.ui.screens.PaywallScreen
import com.tailgunnerx.betterocr.ui.screens.ScannerWorkspaceScreen
import com.tailgunnerx.betterocr.ui.screens.SettingsScreen
import com.tailgunnerx.betterocr.ui.theme.BetterOcrTheme
import kotlinx.coroutines.launch

class MainActivity : FragmentActivity() {

    private val viewModel: MainViewModel by viewModels()

    @OptIn(ExperimentalMaterial3WindowSizeClassApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIncomingShareIntent(intent)

        val hasCamera = packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)

        setContent {
            BetterOcrTheme {
                val windowSize = calculateWindowSizeClass(this)
                val isExpanded = windowSize.widthSizeClass != WindowWidthSizeClass.Compact

                val uiState by viewModel.uiState.collectAsState()
                val documents by viewModel.documents.collectAsState()
                val settings by viewModel.settings.collectAsState()
                val billingState by viewModel.billingState.collectAsState()
                val isPro = settings.isProUnlocked || billingState.isPro

                val snackbarHostState = remember { SnackbarHostState() }
                val scope = rememberCoroutineScope()

                var appendMode by remember { mutableStateOf(false) }
                var importTrainedDataTarget by remember { mutableStateOf(OcrQualityMode.FAST) }
                var unlockedSession by remember { mutableStateOf(false) }

                val pickImagesLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.GetMultipleContents()
                ) { uris ->
                    if (uris.isNotEmpty()) {
                        viewModel.importImages(uris, appendToCurrent = appendMode)
                    }
                }

                val pickTrainedDataLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.OpenDocument()
                ) { uri ->
                    if (uri != null) {
                        viewModel.importTrainedDataPack(uri, importTrainedDataTarget)
                    }
                }

                val cameraPermissionLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.RequestPermission()
                ) { granted ->
                    if (granted) {
                        viewModel.navigateTo(AppDestination.CAMERA)
                    } else {
                        scope.launch {
                            snackbarHostState.showSnackbar("Camera permission denied — you can still import images offline.")
                        }
                    }
                }

                LaunchedEffect(Unit) {
                    viewModel.events.collect { event ->
                        when (event) {
                            is UiEvent.ShowMessage -> snackbarHostState.showSnackbar(event.message)
                            is UiEvent.ShareExport -> {
                                startActivity(Intent.createChooser(event.intent, "Export Offline OCR Document"))
                            }
                        }
                    }
                }

                // Biometric gate when Pro Biometric Vault Lock is active
                val needsBiometricUnlock = settings.biometricLockEnabled && isPro && !unlockedSession
                LaunchedEffect(needsBiometricUnlock) {
                    if (needsBiometricUnlock) {
                        promptBiometricUnlock(
                            onSuccess = { unlockedSession = true },
                            onUnavailable = { unlockedSession = true }
                        )
                    }
                }

                if (needsBiometricUnlock) {
                    Surface(modifier = Modifier.fillMaxSize()) {
                        Column(
                            modifier = Modifier.fillMaxSize().padding(32.dp),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(Icons.Default.Lock, contentDescription = null)
                            Text("BetterOCR Vault Locked", style = MaterialTheme.typography.headlineSmall)
                            Button(
                                onClick = {
                                    promptBiometricUnlock(
                                        onSuccess = { unlockedSession = true },
                                        onUnavailable = { unlockedSession = true }
                                    )
                                },
                                modifier = Modifier.padding(top = 16.dp)
                            ) {
                                Text("Unlock with Biometrics")
                            }
                        }
                    }
                    return@BetterOcrTheme
                }

                val openCameraAction = {
                    val granted = ContextCompat.checkSelfPermission(
                        this@MainActivity,
                        Manifest.permission.CAMERA
                    ) == PackageManager.PERMISSION_GRANTED
                    if (granted) {
                        viewModel.navigateTo(AppDestination.CAMERA)
                    } else {
                        cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                    }
                }

                val pickImagesAction: (Boolean) -> Unit = { append ->
                    appendMode = append
                    pickImagesLauncher.launch("image/*")
                }

                // Hardware Keyboard Shortcuts for Samsung DeX / Tablets / ChromeOS
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .onPreviewKeyEvent { keyEvent ->
                            if (keyEvent.type == KeyEventType.KeyDown && keyEvent.isCtrlPressed) {
                                when (keyEvent.key) {
                                    Key.O -> {
                                        pickImagesAction(false)
                                        true
                                    }
                                    Key.S -> {
                                        viewModel.exportActiveDocument(
                                            if (isPro) ExportFormat.SEARCHABLE_PDF else ExportFormat.TXT
                                        )
                                        true
                                    }
                                    Key.R -> {
                                        viewModel.rotateCurrentPage()
                                        true
                                    }
                                    Key.F -> {
                                        viewModel.navigateTo(AppDestination.ARCHIVE)
                                        true
                                    }
                                    else -> false
                                }
                            } else {
                                false
                            }
                        }
                ) {
                    if (uiState.destination == AppDestination.CAMERA) {
                        CameraCaptureScreen(
                            onCaptured = { uri, cropToFrame ->
                                viewModel.importImages(
                                    listOf(uri),
                                    appendToCurrent = uiState.activeDocument != null && isPro,
                                    centerCropRatio = if (cropToFrame) 0.72f else null
                                )
                            },
                            onClose = { viewModel.navigateTo(AppDestination.SCANNER) }
                        )
                    } else {
                        val navItems = listOf(
                            Triple(AppDestination.SCANNER, "Scanner", Icons.Default.DocumentScanner),
                            Triple(AppDestination.ARCHIVE, "Vault", Icons.Default.Folder),
                            Triple(AppDestination.SETTINGS, "Settings", Icons.Default.Settings)
                        )

                        Scaffold(
                            snackbarHost = { SnackbarHost(snackbarHostState) },
                            bottomBar = {
                                if (!isExpanded && uiState.destination != AppDestination.PAYWALL) {
                                    NavigationBar {
                                        navItems.forEach { (dest, label, icon) ->
                                            NavigationBarItem(
                                                selected = uiState.destination == dest,
                                                onClick = { viewModel.navigateTo(dest) },
                                                icon = { Icon(icon, contentDescription = label) },
                                                label = { Text(label) }
                                            )
                                        }
                                    }
                                }
                            }
                        ) { innerPadding ->
                            Row(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(innerPadding)
                            ) {
                                if (isExpanded && uiState.destination != AppDestination.PAYWALL) {
                                    NavigationRail {
                                        navItems.forEach { (dest, label, icon) ->
                                            NavigationRailItem(
                                                selected = uiState.destination == dest,
                                                onClick = { viewModel.navigateTo(dest) },
                                                icon = { Icon(icon, contentDescription = label) },
                                                label = { Text(label) }
                                            )
                                        }
                                    }
                                }

                                Box(modifier = Modifier.weight(1f).fillMaxSize()) {
                                    when (uiState.destination) {
                                        AppDestination.SCANNER -> ScannerWorkspaceScreen(
                                            state = uiState,
                                            recentDocuments = documents,
                                            isExpanded = isExpanded,
                                            isPro = isPro,
                                            hasCamera = hasCamera,
                                            onOpenCamera = openCameraAction,
                                            onPickImages = pickImagesAction,
                                            onDropImages = { uris -> viewModel.importImages(uris, appendToCurrent = false) },
                                            onOpenDocument = { viewModel.openDocument(it) },
                                            onNewDocument = { viewModel.startNewDocument() },
                                            onSelectPage = { viewModel.selectPage(it) },
                                            onRotatePage = { viewModel.rotateCurrentPage() },
                                            onApplyFilter = { viewModel.applyFilterToCurrentPage(it) },
                                            onApplyLayout = { viewModel.applyLayoutToCurrentPage(it) },
                                            onUpdateTitle = { viewModel.updateActiveTitle(it) },
                                            onUpdateText = { viewModel.updateActiveText(it) },
                                            onExport = { viewModel.exportActiveDocument(it) },
                                            onCopiedToast = {
                                                scope.launch { snackbarHostState.showSnackbar("Extracted text copied to clipboard.") }
                                            },
                                            onUpgradeClick = { viewModel.navigateTo(AppDestination.PAYWALL) }
                                        )

                                        AppDestination.ARCHIVE -> ArchiveScreen(
                                            documents = viewModel.filteredDocuments(),
                                            totalCount = documents.size,
                                            searchQuery = uiState.searchQuery,
                                            isPro = isPro,
                                            onSearchChange = { viewModel.updateSearchQuery(it) },
                                            onOpenDocument = { viewModel.openDocument(it) },
                                            onDeleteDocument = { viewModel.deleteDocument(it) }
                                        )

                                        AppDestination.SETTINGS -> SettingsScreen(
                                            settings = settings,
                                            isPro = isPro,
                                            fastLanguages = uiState.availableFastLanguages,
                                            bestLanguages = uiState.availableBestLanguages,
                                            onQualityChange = { viewModel.setQualityMode(it) },
                                            onLanguageSelect = { viewModel.setLanguage(it) },
                                            onImportTrainedData = { target ->
                                                importTrainedDataTarget = target
                                                pickTrainedDataLauncher.launch(arrayOf("*/*"))
                                            },
                                            onBiometricChange = { viewModel.setBiometricLock(it) },
                                            onOpenPaywall = { viewModel.navigateTo(AppDestination.PAYWALL) },
                                            onToggleDebugPro = { viewModel.setDebugProPreview(it) }
                                        )

                                        AppDestination.PAYWALL -> PaywallScreen(
                                            billingState = billingState,
                                            isPro = isPro,
                                            reason = uiState.paywallReason,
                                            onPurchaseClick = { viewModel.launchProPurchase(this@MainActivity) },
                                            onRestoreClick = { viewModel.restorePurchases() },
                                            onBack = { viewModel.navigateTo(AppDestination.SCANNER) }
                                        )

                                        AppDestination.CAMERA -> Unit
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingShareIntent(intent)
    }

    private fun handleIncomingShareIntent(intent: Intent?) {
        if (intent == null) return
        when (intent.action) {
            Intent.ACTION_SEND -> {
                val uri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(Intent.EXTRA_STREAM)
                }
                if (uri != null) viewModel.importImages(listOf(uri), appendToCurrent = false)
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                val uris = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM)
                }
                if (!uris.isNullOrEmpty()) viewModel.importImages(uris, appendToCurrent = false)
            }
        }
    }

    private fun promptBiometricUnlock(onSuccess: () -> Unit, onUnavailable: () -> Unit) {
        val manager = BiometricManager.from(this)
        val authenticators = BiometricManager.Authenticators.BIOMETRIC_STRONG or
            BiometricManager.Authenticators.DEVICE_CREDENTIAL
        if (manager.canAuthenticate(authenticators) != BiometricManager.BIOMETRIC_SUCCESS) {
            onUnavailable()
            return
        }
        val prompt = BiometricPrompt(
            this,
            ContextCompat.getMainExecutor(this),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    onSuccess()
                }
            }
        )
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Unlock BetterOCR Vault")
            .setSubtitle("Authenticate to access your offline documents")
            .setAllowedAuthenticators(authenticators)
            .build()
        prompt.authenticate(info)
    }
}
