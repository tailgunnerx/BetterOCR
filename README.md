# CipherScan — 100% Offline OCR Scanner Utility

Commercial-grade, privacy-first text extraction for **Android** and **Samsung DeX**, powered natively by **Tesseract 5 (C++ via NDK)** with permissive **Apache 2.0 / BSD** licensing.

## Key Features
- **100% Offline On-Device OCR:** Bundles `eng.traineddata` (`tessdata_fast`, Apache 2.0) and runs natively via `tesseract4android-openmp` (Tesseract 5 + Leptonica). Works completely in Airplane Mode.
- **Samsung DeX & Tablet Ready:** Resizable multi-window layout, Compose `WindowSizeClass` split-pane desktop workspace, drag-and-drop image import, and hardware keyboard shortcuts (`Ctrl+O`, `Ctrl+S`, `Ctrl+R`, `Ctrl+F`).
- **Image Preprocessing Pipeline:** Built-in grayscale, high-contrast document enhancement, sharpening, and 90° rotation before OCR.
- **Multi-Format Offline Export:** Plain Text (`.txt`), Markdown (`.md`), Microsoft Word (`.docx` via pure-Kotlin OpenXML), and **Searchable PDF** (via Tesseract's native `TessPdfRenderer`).
- **Private Local Archive:** On-device scan history with full-text search and optional Android Biometric lock.
- **One-Time Monetization Architecture:** Clean Free vs. Pro (`play` flavor with Google Play Billing v8, plus `foss` flavor without Play dependencies).

## Build Locally

```powershell
$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
.\gradlew.bat :app:assembleFossDebug
# or for Play Billing flavor:
.\gradlew.bat :app:assemblePlayDebug
```

## Documentation
- See [SPEC.md](SPEC.md) for full technical architecture, licensing compliance matrix, Samsung DeX checklist, and Free vs. Pro monetization breakdown.
