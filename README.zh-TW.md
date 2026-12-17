# MIFARE Classic Tool — Kotlin 重建版（正體中文）

本倉庫的說明文件以英文與簡體中文為主，正體中文完整內容請參考：

- [README.md](README.md) — English (primary)
- [README.zh-CN.md](README.zh-CN.md) — 简体中文

上游 4.3.1 版的繁體中文說明（含完整功能清單與快速入門）已歸檔至
[docs/legacy/README-upstream.zh-TW.md](docs/legacy/README-upstream.zh-TW.md)。

## 摘要

- **用途**：讀取、寫入、分析 MIFARE Classic（1K / 4K）RFID 標籤。
- **目前版本**：v1.4.0 正式穩定版（versionCode 82，已發布為 Latest），Kotlin + Jetpack Compose
  Material 3 重寫；本版主題為 **Compatibility & Performance（相容性與效能）**。
- **v1.4.0 重點**：批次重新命名與檔案完整性掃描效能最佳化；修復加密備份寫入失敗；改善專業
  編輯器草稿保護；完善舊版 Android 相容性與小螢幕鍵盤配置布局；增強簡體中文、繁體中文與英文
  支援；Lint 警告由 158 項降至 91 項；維持既有資料庫與舊版升級相容，未修改 NFC 核心、未啟用 R8。
- **效能說明**：官方數據來自 Android 16 軟體渲染模擬器上的合成資料 A/B 測試（Debug
  instrumentation），1000 筆資料的批次處理中位總耗時約減少 22%；批次重新命名與完整性掃描亦
  有改善。此為模擬器趨勢，不代表實機或低階裝置 SLA。
- **v1.4.0 發布頁**：[GitHub Release v1.4.0](https://github.com/ljj13/MCT-Kotlin-Rebuild/releases/tag/v1.4.0)。
- **系統需求**：Android 5.0（API 21）以上，NFC 硬體需支援 MIFARE Classic。
- **授權**：GPLv3，基於 [ikarus23/MifareClassicTool](https://github.com/ikarus23/MifareClassicTool)。

建置、目錄結構與完整功能說明見 [README.zh-CN.md](README.zh-CN.md)。
