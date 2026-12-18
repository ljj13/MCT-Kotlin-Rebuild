# MCT Kotlin

[English](README.md) · [简体中文](README.zh-CN.md) · [繁體中文](README.zh-TW.md)

MCT Kotlin is an offline Android app for working with MIFARE Classic cards and dump files. Read a supported card, keep a history of snapshots and compare changes without sending data to a server.

**[Download APK · v1.5.0](https://github.com/ljj13/MCT-Kotlin-Rebuild/releases/download/v1.5.0/MCT-Kotlin-v1.5.0.apk)** · [Release notes](https://github.com/ljj13/MCT-Kotlin-Rebuild/releases/tag/v1.5.0) · [Checksums](https://github.com/ljj13/MCT-Kotlin-Rebuild/releases/download/v1.5.0/SHA256SUMS.txt)

Android 5.0 or later. File tools work without NFC. Physical cards require a reader with MIFARE Classic support. Use only cards you own or have permission to test.

> Back up your library before switching from another build. Android may reject an upgrade if the signing certificate differs. Keep a copy of your backup outside the app before uninstalling.

<img src="docs/evidence/p24/ui/debug-en-home.png" width="30%" alt="Home">
<img src="docs/evidence/p24/ui/api36-final-library.png" width="30%" alt="Card library">
<img src="docs/evidence/p24/ui/debug-en-analysis-result.png" width="30%" alt="Analysis">

## Working with files

- **Card Library** Import files in batches, check duplicates, organize records with tags and keep earlier snapshots read-only.
- **Professional Editor** Inspect HEX and ASCII, search by byte sequence, recover drafts and save edits as a new version.
- **Diff 2.0** Compare files, snapshots or unsaved edits. Missing data stays marked as unknown.
- **Analysis Center** Review structure and completeness, then export a masked report as TXT, HTML, PDF, Markdown or JSON.

Password protection applies to exported `.mctbackup` archives. The local library uses app-private storage. Review reports before sharing.

## Build from source

From the repository root, use JDK 17 and Android SDK 35. On macOS or Linux use `./gradlew` in the project directory.

```powershell
Set-Location "Mifare Classic Tool"
.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug
```

[Documentation](docs/README.md) · [Signing guide](docs/build/BUILD_SIGNING_GUIDE.md) · [Device compatibility](docs/COMPATIBLE_DEVICES.md) · [Privacy](docs/PRIVACY_POLICY.md) · [Changelog](CHANGELOG.md)

---

Independent fork of [MIFARE Classic Tool 4.3.1](https://github.com/ikarus23/MifareClassicTool) by Gerhard Klostermeier. Built with Kotlin and Jetpack Compose Material 3. [GPLv3](LICENSE.txt)
