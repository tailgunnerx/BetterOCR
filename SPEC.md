# CipherScan — Offline OCR Scanner Utility (Specification & Requirements)

> **Working Name:** `CipherScan` *(placeholder — easily renamable via `strings.xml` and `applicationId` before Play Store release)*  
> **Package ID:** `com.tailgunnerx.cipherscan`  
> **Platform:** Android 7.0+ (`minSdk = 24`, `targetSdk = 36`, `compileSdk = 36`) + **Samsung DeX / Tablet / ChromeOS**

---

## 1. Product Vision & Privacy Guarantee

**CipherScan** is a commercial-grade, **100% offline** Android OCR scanner engineered for users who handle sensitive documents (contracts, receipts, tax records, IDs, medical notes, academic papers) and refuse cloud uploads or recurring subscriptions.

### Non-Negotiable Privacy Rules
1. **Zero Cloud OCR:** All text extraction runs locally via native C++ Tesseract 5 + Leptonica compiled for Android NDK (`arm64-v8a`, `armeabi-v7a`, `x86_64`).
2. **Zero Account / Zero Telemetry:** No login walls, no analytics SDKs, no crash uploaders, no ad trackers.
3. **Airplane-Mode Verified:** Core capture, preprocessing, OCR, search, and export function identically with Wi-Fi and cellular disabled. *(Network permission is only declared in the `play` flavor for Google Play Billing & optional user-triggered `tessdata_best` / extra language pack downloads.)*
4. **Local Private Archive:** Scanned text and document metadata stay strictly in app-private storage, with optional biometric app lock (`BiometricPrompt`).

---

## 2. Commercial Licensing Compliance Matrix (Google Play Safe)

Every bundled dependency uses a **permissive license** (Apache 2.0 or BSD 2-Clause). **Zero GPL / AGPL copyleft libraries** are included, ensuring full commercial rights for closed-source monetization on Google Play.

| Component | Library / Artifact | License | Commercial Compliance Notes |
| :--- | :--- | :--- | :--- |
| **OCR Engine (C++ NDK)** | `cz.adaptech.tesseract4android:tesseract4android-openmp` (Tesseract 5 + OpenMP) | Apache 2.0 | Closed-source monetization permitted; preserve Apache 2.0 notice in-app |
| **Image Processing (Native)** | Leptonica (bundled in Tesseract4Android) | BSD 2-Clause | Preserve BSD 2-Clause copyright notice |
| **OCR Language Data** | `tesseract-ocr/tessdata_fast` & `tessdata_best`, `pdf.ttf` | Apache 2.0 | Permissive commercial bundling allowed |
| **Searchable PDF Engine** | Tesseract native `TessPdfRenderer` + Android `PdfDocument` | Apache 2.0 | Avoids GPL/AGPL PDF libs (Poppler, MuPDF, iText AGPL) |
| **Word Export (`.docx`)** | Custom pure-Kotlin OpenXML generator (`java.util.zip`) | Proprietary / Original | Zero third-party licensing dependencies |
| **Camera Capture** | AndroidX CameraX (`camera-core`, `camera2`, `lifecycle`, `view`) | Apache 2.0 | Official Jetpack library |
| **UI & Adaptive Layout** | Jetpack Compose + Material 3 + `material3-window-size-class` | Apache 2.0 | Supports phone, foldable, tablet, Samsung DeX |
| **Local Storage** | AndroidX DataStore + JSON/File Vault (or Room) | Apache 2.0 | Local-only persistence |
| **Security** | AndroidX Biometric (`androidx.biometric`) | Apache 2.0 | Hardware-backed biometric lock |
| **Monetization (`play` flavor)** | Google Play Billing Library (`com.android.billingclient:billing`) | Android SDK / Google Play Terms | Required for Google Play in-app purchases |

> **Required In-App Disclosure:** Settings includes an **Open Source Licenses** screen displaying full Apache 2.0 and BSD 2-Clause attributions.

---

## 3. Monetization Strategy: Free vs. Pro (One-Time Purchase)

Users looking for offline OCR actively reject subscriptions. CipherScan uses a **generous, ad-free Free tier** to earn trust and high Play Store ratings, paired with **one-time lifetime unlocks** for power workflows, higher accuracy, and desktop productivity.

| Capability | Free Tier (User Acquisition) | Pro Unlock — One-Time (~$7.99–$11.99) |
| :--- | :--- | :--- |
| **Ads & Tracking** | **Zero ads**, zero account | **Zero ads**, zero account |
| **OCR Engine Mode** | **Fast Mode** (`tessdata_fast`, instant extraction) | **High-Accuracy Mode** (`tessdata_best` LSTM neural models) + Fast/Best toggle |
| **Languages** | 1 bundled language (English `eng`) | Unlimited offline language packs (Spanish, French, German, Japanese, etc.) |
| **Capture & Import** | Single-page camera, gallery, file picker, DeX drag-and-drop | **Unlimited multi-page batch scanning** & document merging |
| **Image Preprocessing** | Rotate 90°, basic grayscale & contrast | **Auto-Enhance Suite**: adaptive thresholding, B&W document crisp filter, denoise, sharpen |
| **Exports** | Copy to clipboard, `.txt`, Android Share Sheet | **Searchable PDF** (invisible OCR text layer), **Microsoft Word (`.docx`)**, **Markdown (`.md`)** |
| **Local Vault & Search** | Recent scan history (up to 10 documents) | **Unlimited local archive**, full-text search across all scans, **Biometric Vault Lock** |
| **Samsung DeX / Desktop** | Adaptive layout + basic drag-and-drop | Full split-pane batch workflow + keyboard shortcut suite + bulk export |

### Optional Secondary Tier (Future Expansion)
- **Pro Lifetime (`cipherscan_pro_lifetime`)**: One-time unlock for everything above.
- **Accuracy & Multi-Language Pack (`cipherscan_accuracy_pack`)** *(optional lower-priced entry tier, e.g. $3.99)*: Unlocks `tessdata_best` + extra offline languages if you want a two-step price ladder alongside the full Pro unlock.

---

## 4. Samsung DeX, Tablet & ChromeOS Requirements

1. **Manifest Compliance:**
   - `android:resizeableActivity="true"` enabled; **no** `screenOrientation="portrait"` lock.
   - `<uses-feature android:name="android.hardware.camera" android:required="false" />` so camera-less tablets, ChromeOS devices, and docked DeX setups can install and run without crashing.
   - `android:configChanges` / `ViewModel`-backed coroutines ensure active Tesseract OCR jobs survive window resizing and phone-to-DeX display switches without restarting.
2. **Adaptive Responsive UI:**
   - **Compact (<600dp / Phone):** Bottom navigation bar (`Scan`, `History`, `Settings`), vertical capture + review flow.
   - **Medium / Expanded (≥600dp / DeX & Tablet):** Navigation Rail + **Side-by-Side Split Workspace** (document image preview & enhancement controls on the left; live editable OCR text, confidence badge, and export toolbar on the right).
3. **Desktop Input Provisions:**
   - **Drag-and-Drop Import:** Native Compose `dragAndDropTarget` accepting image files (`image/*`) dragged directly from Samsung My Files into the window.
   - **Keyboard Shortcuts:**
     - `Ctrl + O` — Open / Import image(s)
     - `Ctrl + C` — Copy extracted text (when not editing a text selection)
     - `Ctrl + S` — Export document
     - `Ctrl + F` — Jump to local archive search
     - `Ctrl + R` — Rotate current page 90°
   - **Camera-Optional Workflow:** Import Image / Batch Import sits alongside Camera Capture as a first-class primary action.

---

## 5. System Architecture

```
app/src/main/java/com/tailgunnerx/cipherscan/
├── MainActivity.kt              # Edge-to-edge, WindowSizeClass, keyboard shortcuts, Biometric gate
├── billing/
│   └── EntitlementManager.kt    # Free vs Pro state, Play Billing hooks + local dev toggle
├── data/
│   ├── ScanDocument.kt          # Data models (ScanDocument, ScanPage, OcrQualityMode, ExportFormat)
│   └── ScanRepository.kt        # Local-only encrypted/private archive + full-text search
├── ocr/
│   ├── ImagePreprocessor.kt     # Pure-Android/Kotlin grayscale, Otsu/adaptive contrast, sharpen, rotate
│   ├── TesseractOcrEngine.kt    # Thread-safe Tesseract 5 NDK wrapper, asset sync, TessPdfRenderer
│   └── DocumentExporter.kt      # TXT, Markdown, pure-Kotlin DOCX (OpenXML), Searchable PDF
├── ui/
│   ├── MainViewModel.kt         # Survives DeX resize / config changes, manages batch OCR queue
│   ├── theme/Theme.kt           # Clean editorial/utility Material 3 dark & light theme
│   ├── screens/
│   │   ├── ScannerWorkspaceScreen.kt  # Adaptive single-pane (Phone) & split-pane (DeX/Tablet) + Drag&Drop
│   │   ├── CameraCaptureScreen.kt     # CameraX viewfinder with torch, capture, batch counter
│   │   ├── ArchiveScreen.kt           # Local history, full-text search, scan detail reopen
│   │   ├── PaywallScreen.kt           # Free vs Pro comparison + one-time purchase CTA
│   │   └── SettingsScreen.kt          # OCR engine mode, language status, biometric lock, OSS licenses
```

---

## 6. Build Flavors & Release Strategy

- **`play` flavor:** Integrates Google Play Billing (`com.android.billingclient:billing`) for one-time Pro unlock.
- **`foss` flavor:** Zero proprietary Google Play dependencies (ideal for F-Droid / GitHub releases or offline testing).
- **ABI Splitting (AAB):** Enabled in `bundle { abi { enableSplit = true } }` so Play Store users only download native `.so` libraries for their CPU architecture (~10–15 MB download).

---

## 7. App Naming Shortlist (Before Play Store Publish)

1. **CipherScan** *(Current working title)* — Signals strong privacy & offline encryption.
2. **LocalLens OCR** — Clear functional meaning + local-only emphasis.
3. **VaultText** — Appeals to legal/medical/financial users storing sensitive scans.
4. **FolioOCR** — Clean, classic document utility brand.
5. **AirGap OCR** — Bold, memorable pitch for security-conscious users.
