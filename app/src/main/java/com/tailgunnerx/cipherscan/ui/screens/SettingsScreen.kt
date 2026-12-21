package com.tailgunnerx.cipherscan.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import com.tailgunnerx.cipherscan.BuildConfig
import com.tailgunnerx.cipherscan.data.OcrQualityMode
import com.tailgunnerx.cipherscan.data.UserSettings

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

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(
            text = "Settings & Privacy",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold
        )

        Card {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("License Status", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    text = if (isPro) "CipherScan Pro (Lifetime Unlocked)" else "Free Tier (Single-page Fast OCR, 10 archive scans)",
                    style = MaterialTheme.typography.bodyMedium
                )
                if (!isPro) {
                    Button(onClick = onOpenPaywall) {
                        Text("Upgrade to Pro (One-Time Purchase)")
                    }
                }
                if (BuildConfig.DEBUG || !BuildConfig.ENABLE_PLAY_BILLING) {
                    HorizontalDivider()
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Dev / Preview Pro Mode", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "Toggle Pro gating locally during development",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(checked = isPro, onCheckedChange = onToggleDebugPro)
                    }
                }
            }
        }

        Card {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Offline Tesseract 5 Engine", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OcrQualityMode.entries.forEach { mode ->
                        FilterChip(
                            selected = settings.preferredQuality == mode,
                            onClick = { onQualityChange(mode) },
                            label = { Text(if (mode.requiresPro && !isPro) "${mode.label} (Pro)" else mode.label) }
                        )
                    }
                }
                Text(
                    text = "Installed Fast Packs: ${fastLanguages.joinToString(", ")}",
                    style = MaterialTheme.typography.bodySmall
                )
                Text(
                    text = "Installed Best Packs: ${bestLanguages.ifEmpty { listOf("None imported yet") }.joinToString(", ")}",
                    style = MaterialTheme.typography.bodySmall
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { onImportTrainedData(OcrQualityMode.FAST) }) {
                        Text("Import Fast .traineddata")
                    }
                    OutlinedButton(onClick = { onImportTrainedData(OcrQualityMode.BEST) }) {
                        Text("Import Best .traineddata")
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

        Card {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Biometric Vault Lock", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(
                        "Require fingerprint or face authentication on launch (Pro)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(checked = settings.biometricLockEnabled, onCheckedChange = onBiometricChange)
            }
        }

        Card {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("Compliance & Open Source Licenses", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    "100% permissive Apache 2.0 & BSD 2-Clause commercial-safe stack. Zero GPL/AGPL components.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedButton(onClick = { showLicensesDialog = true }) {
                    Text("View Open Source Notices")
                }
            }
        }

        Spacer(Modifier.height(16.dp))
    }

    if (showLicensesDialog) {
        AlertDialog(
            onDismissRequest = { showLicensesDialog = false },
            title = { Text("Open Source Licenses") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("• Tesseract OCR 5 & tessdata_fast — Apache License 2.0", fontWeight = FontWeight.SemiBold)
                    Text("• Tesseract4Android (cz.adaptech) — Apache License 2.0")
                    Text("• Leptonica Image Processing Library — BSD 2-Clause License")
                    Text("• AndroidX Jetpack, Compose, CameraX, Biometric, DataStore — Apache License 2.0")
                    Text(
                        "\nAll bundled third-party components permit commercial closed-source distribution under their respective Apache 2.0 and BSD 2-Clause licenses.",
                        style = MaterialTheme.typography.bodySmall
                    )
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
