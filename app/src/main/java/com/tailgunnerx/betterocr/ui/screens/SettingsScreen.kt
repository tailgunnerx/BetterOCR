package com.tailgunnerx.betterocr.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.tailgunnerx.betterocr.BuildConfig
import com.tailgunnerx.betterocr.data.OcrQualityMode
import com.tailgunnerx.betterocr.data.UserSettings

private val PanelShape = RoundedCornerShape(6.dp)

@Composable
fun SettingsScreen(
    settings: UserSettings,
    isPro: Boolean,
    fastLanguages: List<String>,
    bestLanguages: List<String>,
    onQualityChange: (OcrQualityMode) -> Unit,
    onLanguageSelect: (String) -> Unit,
    onImportTrainedData: (OcrQualityMode) -> Unit,
    onBiometricChange: (Boolean) -> Unit,
    onOpenPaywall: () -> Unit,
    onToggleDebugPro: (Boolean) -> Unit
) {
    var showLicensesDialog by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "title") {
            Text(
                text = "Settings",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold
            )
        }

        item(key = "license") {
            SettingsPanel(title = "License") {
                Text(
                    text = if (isPro) "BetterOCR Pro (Full features unlocked)" else "Free tier (Single-page Fast OCR, 10 vault scans)",
                    style = MaterialTheme.typography.bodyMedium
                )
                if (!isPro) {
                    Button(onClick = onOpenPaywall, shape = PanelShape) {
                        Text("Upgrade to Pro")
                    }
                }
                if (BuildConfig.DEBUG || !BuildConfig.ENABLE_PLAY_BILLING) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Pro mode (dev build)", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "Turn off to preview the Free tier & paywall",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(checked = isPro, onCheckedChange = onToggleDebugPro)
                    }
                }
            }
        }

        item(key = "engine") {
            SettingsPanel(title = "Offline Tesseract 5 engine") {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OcrQualityMode.entries.forEach { mode ->
                        FilterChip(
                            selected = settings.preferredQuality == mode,
                            onClick = { onQualityChange(mode) },
                            label = { Text(if (mode.requiresPro && !isPro) "${mode.label} (Pro)" else mode.label) }
                        )
                    }
                }
                Text(
                    text = "Fast packs: ${fastLanguages.joinToString(", ")}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "Best packs: ${bestLanguages.joinToString(", ")}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(onClick = { onImportTrainedData(OcrQualityMode.FAST) }, shape = PanelShape) {
                        Text("Import Fast pack")
                    }
                    OutlinedButton(onClick = { onImportTrainedData(OcrQualityMode.BEST) }, shape = PanelShape) {
                        Text("Import Best pack")
                    }
                }
                val allLangs = (fastLanguages + bestLanguages).distinct().sorted()
                if (allLangs.size > 1) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        allLangs.forEach { lang ->
                            FilterChip(
                                selected = settings.selectedLanguage == lang,
                                onClick = { onLanguageSelect(lang) },
                                label = { Text(lang.uppercase()) }
                            )
                        }
                    }
                }
            }
        }

        item(key = "security") {
            SettingsPanel(title = "Vault security") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Biometric lock", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "Require fingerprint or face unlock on launch",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(checked = settings.biometricLockEnabled, onCheckedChange = onBiometricChange)
                }
            }
        }

        item(key = "compliance") {
            SettingsPanel(title = "Open source licenses") {
                Text(
                    "Apache 2.0 & BSD 2-Clause commercial-compliant stack. Zero GPL or AGPL dependencies.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedButton(onClick = { showLicensesDialog = true }, shape = PanelShape) {
                    Text("View notices")
                }
            }
        }
    }

    if (showLicensesDialog) {
        AlertDialog(
            onDismissRequest = { showLicensesDialog = false },
            title = { Text("Open source licenses") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("• Tesseract OCR 5, tessdata_fast & tessdata_best — Apache License 2.0", fontWeight = FontWeight.SemiBold)
                    Text("• Tesseract4Android (cz.adaptech) — Apache License 2.0")
                    Text("• Leptonica Image Processing Library — BSD 2-Clause License")
                    Text("• AndroidX Jetpack, Compose, CameraX, Biometric, DataStore — Apache License 2.0")
                }
            },
            confirmButton = {
                TextButton(onClick = { showLicensesDialog = false }) {
                    Text("Close")
                }
            }
        )
    }
}

@Composable
private fun SettingsPanel(
    title: String,
    content: @Composable () -> Unit
) {
    Surface(
        shape = PanelShape,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            content()
        }
    }
}
