# P20 — MCT Kotlin v1.1.0 Card Library 实施报告

> 汇总报告（唯一一份）。生成时间：2026-12-13。分支 `feature/card-library`，基线 `master @ ed754d9`（v1.0.2 / versionCode 77）。

---

## 1. 实际开发基线与最终版本

| 项 | 值 |
|---|---|
| 开发基线 | `master` 提交 `ed754d9`（v1.0.2，versionCode 77，工作区干净） |
| 开发分支 | `feature/card-library`（从 `ed754d9` 切出，未合并 master、未推送） |
| 最终版本 | `versionName = 1.1.0`，`versionCode = 78` |
| versionCode 递增依据 | 已发布/已分发最高值为 v1.0.2 的 77（v1.0.1 重发为 73），故取 78，非简单 +1 |

审计确认基线状态与任务预期一致：v1.0.2 已收口（tag `v1.0.2`、Release 已发布），工作区无未提交改动，因此直接在其上建分支开发，未覆盖任何既有成果。

---

## 2. 各阶段完成情况

| 阶段 | 状态 | 主要产出 |
|---|---|---|
| P20.0 架构审计与设计 | ✅ 完成 | 审计 MainMenu/FileChooser/DumpEditor/KeyEditor/ImportExport/DiffTool/M1*/Common 与 Gradle/CI/签名；确定 Room + 私有文件目录 + 版本模型 |
| P20.1 数据层 | ✅ 完成 | 6 张表、DAO、Repository、事务、schema v2 迁移、引用一致性与孤立文件检查 |
| P20.2 资料库 UI | ✅ 完成 | 列表/网格双布局、搜索筛选排序、详情页、收藏、标签、分组 |
| P20.3 历史快照与版本 | ✅ 完成 | 不可变快照、来源/备注/SHA-256/诊断摘要、当前版本选择、恢复即新建版本、任意两快照 Diff |
| P20.4 旧文件迁移 | ✅ 完成 | 扫描、预览、多选、校验、同内容识别、可重复执行、非破坏性 |
| P20.5 文件安全与回收站 | ✅ 完成 | 原子写入、哈希校验、恢复/孤立文件处理、软删除与彻底删除 |
| P20.6 加密备份 | ✅ 完成 | `.mctbackup`、AES-256-GCM、PBKDF2-HMAC-SHA256 210k、受认证 Manifest、进度与取消 |
| P20.7 完整恢复 | ✅ 完成 | 校验→解密→预览→冲突策略→暂存→事务提交，含 ZIP 攻击面防御 |
| P20.8 隐私与应用锁 | ✅ 完成 | 生物识别/设备凭据、超时重锁、界面明示「应用锁 ≠ 静态加密」 |
| P20.9 UI 统一与兼容 | ✅ 完成 | M3 + 大圆角信息卡、深浅主题、三语、Edge-to-Edge、旋转/重建保持 |
| P20.10 测试与回归 | ✅ 完成（7 项环境相关失败已如实记录） | JVM 123 项全绿、instrumentation 74 项、Lint、构建冒烟 |
| P20.11 版本与发布准备 | ✅ 完成 | 版本号、About/CHANGELOG/README、HCE 隔离修复、Debug APK |

---

## 3. 新增功能与页面

**入口**：首页新增两张入口卡（「卡片资料库」「加密备份」），v1.0.2 的 NFC 状态卡与读/写/编辑器/密钥/工具箱/帮助设置入口全部保持原位、可用性判据未变。

| 页面 | 能力 |
|---|---|
| `LibraryActivity` | 列表/网格切换、名称·备注·标签搜索、卡型/分组/收藏筛选、五种排序、清空筛选、空/加载/错误态、长按多选 |
| `CardDetailActivity` | 概览、改名与备注、标签增删、分组、收藏、快照时间线、查看原始文件、M1 诊断、任意两快照 Diff、删除入回收站 |
| `SnapshotCompareActivity` | 复用 `M1Differ`，展示相同/变化/未知/单侧统计与 AC 差异 |
| `LegacyImportActivity` | 扫描旧 dump 目录 → 预览（大小/哈希/已导入）→ 多选导入，可重复执行 |
| `TrashActivity` | 回收站列表、恢复、确认后彻底删除 |
| `BackupActivity` | 创建加密备份（范围/密码/进度/取消）、恢复（密码、预览、冲突策略、结果） |

隐私：UID 统一遮罩（`DumpInspector.maskedUid`），缺证据时卡型为「未知」，不据不完整 Dump 推断实体卡能力。

---

## 4. 数据库与文件存储架构

**Room 表**（`card-library.db`，schema 版本 2，显式 `MIGRATION_1_2` 增加 `cards.last_backup_at`，导出 schema 到 `app/schemas/`）：

- `cards`：内部稳定 ID、名称、备注、分组、卡型、扇区数、收藏、创建/修改/最近访问、当前快照、软删除时间、UID 摘要、旧文件路径、最近备份时间。
- `snapshots`：独立 ID、所属卡、创建时间、来源、备注、格式、大小、SHA-256、相对路径、诊断摘要、UID 摘要、扇区数、原文件名。
- `tags` / `card_tag`：自定义标签与多对多关联。
- `folders`：分组与排序。
- `meta`：键值元数据（备份标记等）。

身份判定：**不以 UID 判定同一张卡**；相同 SHA-256 只表示内容一致，由 `SnapshotWriteResult.Duplicate` 表达。

**文件布局**（应用私有目录）：`files/library/snapshots/<cardId>/<snapshotId>.<ext>`、`files/library/tmp/`（暂存）、旧文件仍在 `files/MifareClassicTool/dump-files/` 原处不动。

**写入**：`AtomicFileStore` = 写 `tmp/` → `FileDescriptor.sync()` → `ATOMIC_MOVE` 覆盖；启动时清理 `tmp/` 残留。数据库只存路径与哈希，不重复保存卡片内容或密钥。

---

## 5. 数据迁移与兼容策略

- 旧 Dump/Key 文件格式、目录、读写路径均未改动，`Dumps`/`Keys` 全部功能照旧可用。
- 迁移为**只读 + 复制**：`LibraryPaths.legacyDumpDir()` 只读取，导入时复制快照，绝不移动或删除源文件。
- 迁移前预览给出：文件名、大小、SHA-256、已导入标记；同名不同内容不覆盖（各自成为独立快照）。
- 幂等：同路径 + 同哈希已存在时标记 `alreadyImported`，重复执行不产生重复条目。
- 归属清晰：旧文件与资料库快照是两份数据，编辑其一不会同步另一方（详情页与导入页均有说明文案）。

---

## 6. 加密备份格式与安全边界

**格式** `.mctbackup`：

```
magic "MCTBK" | formatVersion u8 | flags u16 | kdfId u8 | cipherId u8
iterations u32 | saltLen u8 | nonceLen u8 | salt(16) | nonce(12) | AES-256-GCM ciphertext
```

- KDF：PBKDF2-HMAC-SHA256（RFC 8018 自实现，Android 全版本可用），默认 210,000 轮，随机 16 字节盐，上限 5,000,000 防 DoS。
- AEAD：AES-256-GCM，12 字节随机 nonce，**头部整体作为 AAD**，被篡改即认证失败。
- 明文：ZIP（STORED）内含 `manifest.json` + `data/*`；Manifest 记录格式版本、应用版本、数据库 schema、卡片/快照/标签/分组/设置与可移植设置。
- 防御：路径越界（`../`、绝对路径、盘符、NUL）、重名条目、条目数 > 20,000、解压总量 > 512 MB、压缩包总长 > 512 MB、未知版本、缺失 Manifest 一律拒绝。
- 不包含：Android Keystore 私钥、生产签名材料、DPAPI、设备唯一标识。
- 跨设备：仅依赖用户密码 + 盐，不绑定本机 Keystore，可在另一台设备恢复。
- 密码只在 `CharArray` 中短暂存在，不落盘、不写日志、不进报告。

---

## 7. 恢复事务与异常处理

流程：选择文件 → 尺寸/格式/版本校验 → 输入密码 → 认证解密 → 解析 Manifest → 预览（卡片/快照/冲突计数）→ 选择冲突策略 → 写入暂存目录并逐文件校验 SHA-256 → **单个 Room 事务**提交元数据 → 标记 `applied`，清理暂存。

- 冲突策略：跳过 / 保留双方（自动改名）/ 同内容去重（默认）/ 显式确认后覆盖。
- 失败回滚：事务内抛错则整体回滚，已落盘文件按记录删除；任何校验未通过前不触碰现有数据。
- 中断恢复：暂存目录带时间戳，启动时清理未 `applied` 的会话与残留文件。
- 普通 ZIP 备份：可导入，但在 UI 中明确标注「未加密」，不冒充加密备份。

---

## 8. 测试覆盖与实际结果

| 类别 | 结果 |
|---|---|
| JVM 单元测试 | **13 个 suite / 123 tests / 0 failures**（新增 3 个 suite：`LibraryDomainTest` 22、`CryptoAndBackupFormatTest` 9、`BackupArchiveTest` 9） |
| Android instrumentation（emulator-5554，AVD `test36` / Android 16） | **74 tests / 67 passed / 7 failed**（352 s）；新增 `LibraryRepositoryInstrumentedTest` 5/5、`MainMenuComposeTest` 3/3 |
| Android Lint（`:app:lintDebug`） | **0 errors / 114 warnings** |
| Debug APK | 构建通过 |
| Release 冒烟（`MCT_ALLOW_UNSIGNED_RELEASE=true`） | 构建通过，产出 `app-release-unsigned.apk` 11,542,472 B |

**7 项失败用例**（全部为历史用例，与资料库无关，详见 §12）：

```
CloneUidToolComposeTest.testCloneUidToolInputAndCalculate   The component is not displayed
DeviceAcceptanceTest.test01_AppDataInitialization          Keys directory should exist (DeviceAcceptanceTest.kt:56)
DeviceAcceptanceTest.test14_LaunchKeyEditor                同源：依赖真机预置 std.keys
DeviceAcceptanceTest.test15_LaunchDumpEditorWithData       同源：依赖真机预置 dump
DeviceAcceptanceTest.test19_LaunchHexToAscii               同源
DiffToolComposeTest.testDiffToolWithDumpsAndToggle         Failed to inject touch input
KeyEditorComposeTest.testKeyEditorStructureAndContent      Text contains 'std.keys' 断言失败
```

测试数据全部为合成数据（`BT01`…、临时目录、随机密码），不含任何真实凭证。

**发布清单核验**：Release 合并清单中已无 `HOST_APDU_SERVICE`，`service` 仅剩 AppCompat 语言服务与 Room 多实例失效服务，`activity` 计数 29，`DiagApduService` / `HceDiagActivity` 均被剔除。

---

## 9. 发现并修复的问题

1. **KSP 与 AGP 9 内置 Kotlin 冲突**：报 `Using kotlin.sourceSets DSL to add Kotlin sources is not allowed with built-in Kotlin`。解决：`gradle.properties` 增加 `android.disallowKotlinSourceSets=false`，Room schema 生成正常。
2. **`HomeStatusPresentation.iconRes` 误标 `@StringRes`**（实为 drawable）：Lint `ResourceType` 6 处 error，改为 `@DrawableRes` 后归零。
3. **迁移测试路径写死**：`legacyScan_doesNotModifySourceFiles` 断言失败，根因是 `Common.DUMPS_DIR = "dump-files"` 且 `Common.getFile` 会拼 `MifareClassicTool/`，测试却写 `Dump`；改用 `LibraryPaths.legacyDumpDir()` 后通过。
4. **工具箱入口挤占可视区**：新增三项后 `tool_bcc` 被挤出可点击范围，历史用例失败 → 入口收敛为首页两张卡 + 资料库页内菜单。
5. **`testAboutDialogOpensAndClosesAndReopens` 长期失效**：固定 `showAboutDialog=false` 却断言弹窗出现，且自 `onHceDiagClick` 参数加入后该 androidTest 无法编译；改为状态驱动后 3/3 通过。
6. **HCE 实验代码未与生产隔离**（P20.11 检查项）：`DiagApduService`（`HOST_APDU_SERVICE`）与 `HceDiagActivity` 仍在 main 源集，会进入正式包 → 新增 `app/src/release/AndroidManifest.xml` 覆盖剔除，并由 `MainMenu.isActivityDeclared()` 探测后隐藏入口；Debug 变体保留诊断能力。
7. **PowerShell 参数解析坑**：`-Pandroid.testInstrumentationRunnerArguments.class=...` 必须整体加引号；`-Pmct.unsignedRelease=true` 被当成 task，改用环境变量 `MCT_ALLOW_UNSIGNED_RELEASE=true`。

---

## 10. Debug APK

| 项 | 值 |
|---|---|
| 路径 | `dist/debug/MCT-Kotlin-v1.1.0-debug.apk` |
| 大小 | 16,246,740 字节 |
| SHA-256 | `00E7AE53570134775A77F07CEC3018013DEDC9BDEFC9D1FB9965E6B27F7CDD9D` |
| 版本 | `versionCode 78` / `versionName 1.1.0`，`applicationId` 带 `.debug` 后缀 |

---

## 11. Git 提交清单

| 提交 | 说明 |
|---|---|
| `4a7f661` | feat(library): 卡片资料库数据层（Room 实体/DAO/仓库/原子文件与完整性检查） |
| `f23158f` | feat(library): 加密备份引擎、资料库页面与全量单测 |
| `a6e5065` | test(library): 补充资料库 instrumentation 测试并修复首页回归 |
| 本次提交 | chore(release): v1.1.0 版本、文档与 HCE 实验代码生产隔离 |

分支 `feature/card-library`，未推送、未合并 master。

---

## 12. 真机待验收事项

1. **应用锁**：生物识别与设备凭据解锁、锁屏/切后台超时重锁（模拟器无生物硬件，仅验证降级路径）。
2. **SAF 交互**：创建/打开 `.mctbackup` 时系统文件选择器的真实行为（含 SD 卡、云盘 provider）。
3. **旧文件迁移**：在真机 `dump-files/` 预置 dump 后的扫描与导入（模拟器已用合成数据覆盖逻辑）。
4. **UI 观感**：大字号、小屏、横竖屏切换、深色主题下的资料库与备份页。
5. **原功能回归**：真机读卡/写卡/DumpEditor 多线程行为（本轮未操作实体卡，逻辑未改动）。

---

## 13. 尚未完成或受到阻断的功能

- 无 BLOCKED 的核心功能；五个核心目标（资料库、历史快照、搜索分类、加密备份恢复、文件安全）均已实现并有测试。
- 受环境限制未验证：生物识别真实流程、真实 NFC 卡操作（本轮明确不操作实体卡）。
- 已知遗留：7 个历史 instrumentation 用例在模拟器上失败（依赖真机预置数据/触摸注入），已记录待真机复核。

---

## 14. 正式发布前剩余工作

1. 在真机完成 §12 的验收项，尤其是应用锁与 SAF 流程。
2. 补齐/修复 7 个历史 instrumentation 用例（建议改造为不依赖 `std.keys` 预置数据）。
3. 处理 114 条 lint warning（多数为历史代码的 `NewApi`/`UnusedResources` 提示）。
4. 正式签名（`.\build_all.ps1 -Target Release`，需要本地正式密钥与密码）并产出签名 APK 的 SHA-256。
5. 撰写 Release Notes、更新 `README` 的版本段落与截图，合并 `feature/card-library` 到 `master`。
6. 决定是否给旧用户提供「首次进入资料库时引导迁移」的一次性提示。
