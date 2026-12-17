# MIFARE Classic Tool — Kotlin 重建版（正體中文）

本倉庫的說明文件以英文與簡體中文為主，正體中文完整內容請參考：

- [README.md](README.md) — English (primary)
- [README.zh-CN.md](README.zh-CN.md) — 简体中文

上游 4.3.1 版的繁體中文說明（含完整功能清單與快速入門）已歸檔至
[docs/legacy/README-upstream.zh-TW.md](docs/legacy/README-upstream.zh-TW.md)。

## 摘要

- **用途**：讀取、寫入、分析 MIFARE Classic（1K / 4K）RFID 標籤。
- **目前版本**：v1.5.0 Release Candidate（versionCode 83，尚未正式發布），Kotlin + Jetpack Compose
  Material 3 重寫；本版主題為 **Unified Experience（統一體驗）**。最新已發布穩定版仍為 v1.4.0。
- **v1.5.0 重點**：統一唯讀分析中心、專業編輯器與 Diff 2.0 工作流；重整首頁與跨頁面導覽；統一
  MCT 頂欄、卡片、狀態與確認元件；補齊英文、簡體中文與繁體中文，並清除舊元件外洩的中文標籤；
  維持資料庫 schema v2、備份 v1 與 dump 格式相容，未修改 NFC 核心、未啟用 R8。
- **v1.4.0 重點**：批次處理與完整性掃描效能改善、修復加密備份寫入、強化編輯器草稿保護，以及舊版
  Android／小螢幕相容性。
- **v1.4.0 發布頁**：[GitHub Release v1.4.0](https://github.com/ljj13/MCT-Kotlin-Rebuild/releases/tag/v1.4.0)。
  v1.5.0 為本地準備的簽名候選版，尚未建立正式 Tag 或發布 Release。
- **系統需求**：Android 5.0（API 21）以上，NFC 硬體需支援 MIFARE Classic。
- **授權**：GPLv3，基於 [ikarus23/MifareClassicTool](https://github.com/ikarus23/MifareClassicTool)。

建置、目錄結構與完整功能說明見 [README.zh-CN.md](README.zh-CN.md)。
