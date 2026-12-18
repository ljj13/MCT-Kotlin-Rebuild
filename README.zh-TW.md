# MCT Kotlin

[English](README.md) · [简体中文](README.zh-CN.md) · [繁體中文](README.zh-TW.md)

MCT Kotlin 是一款離線 Android 工具，用於讀取和分析 MIFARE Classic 卡片、管理傾印檔。每次讀取都能儲存為快照，方便日後比較版本差異。

**[下載 APK · v1.5.0](https://github.com/ljj13/MCT-Kotlin-Rebuild/releases/download/v1.5.0/MCT-Kotlin-v1.5.0.apk)** · [發行說明](https://github.com/ljj13/MCT-Kotlin-Rebuild/releases/tag/v1.5.0) · [校驗檔](https://github.com/ljj13/MCT-Kotlin-Rebuild/releases/download/v1.5.0/SHA256SUMS.txt)

支援 Android 5.0 以上版本。沒有 NFC 也能使用檔案工具。讀寫實體卡需裝置支援 MIFARE Classic，請僅操作自有或已獲授權的卡片。

> 從其他版本切換前，請將資料庫備份至應用程式目錄外。簽署憑證不同時，Android 可能拒絕覆蓋安裝，解除安裝前請確認備份可用。

<img src="docs/evidence/p24/ui/debug-zh-tw-home.png" width="30%" alt="首頁工作區">
<img src="docs/evidence/p24/ui/api36-final-library.png" width="30%" alt="資料庫">
<img src="docs/evidence/p24/ui/debug-zh-tw-analysis-result.png" width="30%" alt="分析結果">

## 從檔案到報告

- **卡片資料庫** 批次匯入、檢查重複檔案，以標籤整理資料。歷史快照維持唯讀。
- **專業編輯器** 檢視 HEX 和 ASCII，搜尋位元組、還原草稿，將變更另存為新版本。
- **差異比較** 比較本機檔案、資料庫快照或尚未儲存的編輯內容。未讀資料標示為未知。
- **分析中心** 檢查檔案結構和完整性，預覽遮蔽敏感資訊的報告，匯出 TXT、HTML、PDF、Markdown 或 JSON。

密碼保護適用於匯出的 `.mctbackup` 備份。資料庫儲存於應用程式私有目錄，分享報告前請核對內容。

## 從原始碼建置

使用 JDK 17 和 Android SDK 35，在儲存庫根目錄執行以下指令。macOS 和 Linux 使用者可在專案目錄中使用 `./gradlew`。

```powershell
Set-Location "Mifare Classic Tool"
.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug
```

[文件索引](docs/README.md) · [簽署指南](docs/build/BUILD_SIGNING_GUIDE.md) · [裝置相容性](docs/COMPATIBLE_DEVICES.md) · [隱私權政策](docs/PRIVACY_POLICY.md) · [更新紀錄](CHANGELOG.md)

---

本專案獨立維護，以 Gerhard Klostermeier 的 [MIFARE Classic Tool 4.3.1](https://github.com/ikarus23/MifareClassicTool) 為基礎，採用 Kotlin 和 Jetpack Compose Material 3。 [GPLv3](LICENSE.txt)
