# MCT Kotlin v1.2.0 — Professional Editor 汇总报告（P21 / P21.1 / P21.2）

> 分支 `feature/professional-editor` → 已合并 `master` · 2026-12-15 / 2026-12-16 · 基于已发布的 v1.1.0（`master` 基线 `f786398`）
> 本报告是唯一汇总文档，覆盖 P21.0–P21.12、P21.1（Diff 2.0 / Data Inspector / 体验优化）与 P21.2（最终审查、签名、合并与发布）。
> 发布状态：**V1_2_0_RELEASED**（2026-12-16）· 正式提交 `fae1c69` · annotated Tag `v1.2.0`（`c37c7cd` → `fae1c69`）
> Release：https://github.com/ljj13/MCT-Kotlin-Rebuild/releases/tag/v1.2.0（Latest，非预发行）
> 正式 APK：`MCT-Kotlin-v1.2.0.apk` · 11,873,551 B · SHA-256 `BAAE2311D045E83C1A6BE1A6B58F318902518645E5141BAC8917DE8C1FAF6CFB`

## 0. P21.2 正式发布结果（2026-12-16，最终状态）

### 0.1 发布前最后审查

- 敏感信息遮蔽复核通过：`DataInspector.isSensitiveByte/sensitiveMask`（trailer 字节 0–5、10–15；manufacturer 0–4）→ HEX/ASCII/Binary 输出 `**`/`*`，`uint()`/`utf8Field()` 遇遮蔽返回「含已遮蔽字节」；`EditorDiffer.exportReport()` 始终脱敏（`maskedHex`，AC 仅输出 6–9 字节）；`Diff2Screen` 默认遮蔽（`masked.contains(i) && !showSensitive`）。
- 历史快照只读 / 草稿 / 异常保存路径复核：`EditorViewModel.openFromLines`（`readOnly && librarySnapshotId != null`）、`EditorDraftStore`、`AtomicFileStore` 未改动；模拟器实测快照进入编辑器显示「只读」并提示「历史快照以只读模式打开，可另存为新版本」（`docs/screenshots/p21/editor-snapshot-readonly.png`）。
- 升级兼容（实测）：Android 16 模拟器安装 v1.1.0（`versionCode 79`）→ 创建资料库卡片并导入 `demo-1k.dump` 快照（2 KB，SHA 前缀 `f39c321f`）→ `adb install -r` v1.2.0（`versionCode 80`）→ 卡片、快照、哈希完整保留；「在编辑器中打开」以只读模式成功打开（`upgrade-after.png`）。DB 仍为 Room v2（无新迁移），备份格式版本 1 未变。
- 界面状态：深色 / 横屏（自动显示 ASCII 列）/ 大字体 1.3× / 旋转后滚动位置与状态保持均已实测（`main-dark.png`、`editor-dark.png`、`editor-landscape.png`、`editor-largefont.png`）。

### 0.2 最终修复（本轮发现并修复）

| 问题 | 修复 | 提交 |
| --- | --- | --- |
| Android 16 SAF 下编辑器标题显示纯数字（`document:24`） | `ui/main/EditorEntryCard.kt` 改为 `queryDisplayName`（`OpenableColumns.DISPLAY_NAME`） | `784e59f` |
| 从资料库打开快照时标题显示毫秒时间戳 `1797411324842` | `library/ui/CardDetailScreen.kt:262` 使用 `snapshot.createdAt.asReadableTime()` | `fae1c69` |

其余：`README.md` / `README.zh-CN.md` 更新到 v1.2.0（功能、下载表、已知限制、HCE 仅 Debug）；`CHANGELOG.md` v1.2.0 日期 2026-12-16（`784e59f`）。

### 0.3 最终自动化验收

| 项目 | 结果 |
| --- | --- |
| JVM 单测 | 19 suites / 164 tests / 0 failures（`784e59f` 后与 `fae1c69` 后均通过） |
| Android instrumentation（AVD test36 / Android 16） | 79 / 79 passed，0 failed（4m50s，`784e59f`） |
| Lint | 0 errors / 116 warnings |
| 正式签名构建 | `.\build_all.ps1 -Target Release`（master，DPAPI）：全量单测通过、证书指纹严格核验通过、BUILD SUCCESSFUL 2m50s |
| Release 清单审计（签名 APK） | 31 activities；`debuggable=0`；权限仅 NFC（+ 动态接收器权限）；无 `DiagApduService`/`DiagNfcFService`/`HceDiagActivity`/`HceEmulationService`/`HceActivity`；Service 仅 `AppLocalesMetadataHolderService` 与 Room `MultiInstanceInvalidationService` |

> `fae1c69`（1 行字符串格式化修复 + 证据截图）未重跑 instrumentation，已通过 JVM 单测与模拟器手动验收（标题显示为 `未命名卡片 · 2026-12-16 08:55`）。

### 0.4 正式签名与发布

| 项 | 值 |
| --- | --- |
| 版本 | `versionName 1.2.0` / `versionCode 80`；包名 `de.syss.MifareClassicTool`；label `MIFARE Classic Tool` |
| 合并 | `feature/professional-editor` → `master` fast-forward（`f786398` → `784e59f` → `fae1c69`） |
| 提交 | `9fc04ab` P21.1 收口；`784e59f` 发布前审查修正；`fae1c69` 标题时间修复 |
| 推送 | `master` `f786398..fae1c69`；`refs/tags/v1.2.0` 新建（annotated `c37c7cd` → `fae1c69`） |
| APK | `dist/release/MCT-Kotlin-v1.2.0.apk` · 11,873,551 B · SHA-256 `BAAE2311D045E83C1A6BE1A6B58F318902518645E5141BAC8917DE8C1FAF6CFB` |
| SHA256SUMS.txt | 227 B · SHA-256 `945EF76DC5A7AEC8763F7D7A5DC9670BCDC4E1B23A7F470D2D390E66DB2C4A90` |
| 签名证书 | SHA-256 `1b5da72b57859771a75175e64d825472075fc6016ae6c18f1ba5cedea4769104`（与 v1.1.0 / v1.0.x 一致） |
| Release | 名称 `MCT Kotlin v1.2.0（4.3.1）— Professional Editor` · Latest · 非预发行 · https://github.com/ljj13/MCT-Kotlin-Rebuild/releases/tag/v1.2.0 |
| 下载回验 | 从 GitHub 重新下载 APK + SHA256SUMS：哈希一致（`BAAE2311…`），`aapt2` 版本 80/1.2.0，`apksigner` 证书一致 |
| 历史 Tag | `v1.0.0` `fe9746a`、`v1.0.1` `03b7f5a`、`v1.0.2` `bf88ce5`、`v1.1.0` `8c169ec` 均未变动 |

### 0.5 遗留 / 说明

- 应用锁与数据库静态加密仍未实现（后续独立版本），文档已如实说明。
- 未开始 v1.3.0 开发。
- 旧 HCE 帧诊断页面仍仅存在于 Debug 清单（Release 由 `app/src/release/AndroidManifest.xml` 排除）。

## 1. 开发基线与范围

- 开发分支：`feature/professional-editor`（P21.2 已 fast-forward 合并到 `master` 并推送；未改动任何已发布 Tag）。
- 版本：`versionCode 80` / `versionName 1.2.0`（v1.1.0 为 79）。
- 红线遵守：未改 NFC 读写核心与写卡状态机；未改 Dump/Key 文件格式；保留旧 `DiffTool` 与旧 `DumpEditor`；未引入网络；未读取生产签名凭据；未创建 Release；测试只用合成文件。

## 2. 阶段完成情况

| 阶段 | 内容 | 状态 |
| --- | --- | --- |
| P21.0 | 基线确认 + 编辑器/M1/Diff/Library 相关模块审计 | 完成 |
| P21.1 | Editor Domain：`EditorDocument`/`EditorBlock`/`EditorSector`/`EditorSelection`/`EditorHistory`/`EditorSession` + `DumpDocumentCodec` 无损解析/序列化 | 完成 |
| P21.2 | Hex Editor 2.0：偏移 / HEX / ASCII 三栏、扇区标题、块索引、修改高亮、字节编辑/复制/粘贴/填充、跳转 | 完成 |
| P21.3 | 有界 Undo/Redo（200 步 / 100k 字节差量）、去重空白操作、保存后重置基线、`revertToOpening` | 完成 |
| P21.4 | 草稿保护：`EditorDraftStore` 私有目录 JSON、脏状态每 ≥8s 自动保存、重开恢复预览、退出确认、源文件 SHA-256 冲突检测 | 完成 |
| P21.5 | 扇区结构总览：复用 `M1Semantics`，扇区网格色块、图例、点击跳转 | 完成 |
| P21.6 | HEX/ASCII 搜索 + 按偏移/扇区/块跳转 + **Data Inspector 数据解释面板（P21.1 补全）** | 完成 |
| P21.7 | **Professional Diff 2.0 独立界面（P21.1 补全）** | 完成 |
| P21.8 | Card Library 联动：当前/历史快照 → 编辑器（历史只读）→ 保存为新快照（备注、SHA-256 去重、失败回滚） | 完成 |
| P21.9 | ViewModel/StateFlow/Coroutines/单向数据流；JVM 性能基准；M3 深浅色、中/繁/英字符串；**P21.1 体验优化** | 完成 |
| P21.10 | 文件安全与隐私：`AtomicFileStore` 原子写入、路径校验、草稿仅私有目录、导出仅用户触发（SAF） | 完成 |
| P21.11 | JVM / instrumentation / Lint / Debug / androidTest / 无签名 Release / 模拟器实跑与截图 | 完成 |
| P21.12 | 版本、README、CHANGELOG、Release 清单核对 | 完成（未签名候选） |

### P21.1 新增交付（本轮）

1. **Diff 2.0**（`editor/diff/`）：`EditorDiffer` 复用 `M1Differ` 语义生成 `EditorDiff`（`DiffSectorRow`/`DiffBlockRow`/`DiffSummary`），支持 SAME/CHANGED/UNKNOWN/ONE_SIDED 四态、未读取块不补零且不判为变化；`Diff2Screen` 提供 HEX/ASCII 对照、差异字节高亮、差异统计、上一处/下一处、仅显示差异、按扇区筛选、敏感信息默认遮蔽（`**`/`*`）、导出脱敏差异报告（SAF）；入口：旧 `DiffTool` 顶栏「专业对比 2.0」按钮 + 首页「专业编辑器」进入后的对比。旧 `DiffTool` 行为不变。
2. **Data Inspector**（`editor/domain/DataInspector.kt`）：对选区实时解释 HEX / ASCII / Binary / UInt8·16·32·64 / Int8·16·32·64（LE 与 BE）/ UTF-8；长度不足显示「不可用（不足 N 字节）」而非补零；符号位、溢出用 `toULong()` 语义处理，非法 UTF-8 明确标注；敏感字节默认遮蔽（`sensitiveMask`），可切换「显示敏感」；新增「复制解释结果」。不推测未知字段业务含义。
3. **编辑器体验优化**：软键盘 `imePadding`；HEX 与 ASCII 行内横向共享滚动（偏移列固定）；选区栏按钮可横向滚动；搜索输入 250ms 防抖并自动取消上一任务；过滤条件变化后列表回顶；源文件外部修改提示条；浅色/深色主题沿用 MCT UI 2.0 配色；中/繁/英字符串补齐。

## 3. 新增与修改代码

**新增（`app/src/main/java/de/syss/MifareClassicTool/`）**

| 文件 | 行数 | 说明 |
| --- | --- | --- |
| `editor/diff/EditorDiffer.kt` | 378 | `EditorDiff`（`displayRows`/`displayIndexOf`/`exportReport`/`maskedHex`）、`EditorDiffer.diff(oldLines, newLines)` |
| `editor/diff/Diff2ViewModel.kt` | 273 | 选本地文件/历史快照（`loadLocalFile`/`loadSnapshot`）、对比、跳转索引、导出状态、脱敏开关 |
| `editor/diff/Diff2Screen.kt` | 849 | `Diff2Activity`、`Diff2Host`、`Diff2Screen`、`DiffBlockCard`、`DiffSectorHeader`、`FilterRow`、`SnapshotPickerDialog`、`exportReportTo(uri)` |
| `editor/domain/DataInspector.kt` | 189 | `DataInspector.inspect(bytes, masked)`、`Field`/`Inspection`、`toText()`、`sensitiveMask(document, start, end)`、`isSensitiveByte` |
| `editor/domain/EditorModel.kt` | 213 | `EditorDocument`/`EditorSector`/`EditorBlock`（`ordinal`、`isRead`、`isManufacturer`、`isTrailer`、`isExtendedSector`）、`EditorPosition`、`EditorSelection` |
| `editor/domain/DumpDocumentCodec.kt` | 206 | Dump 文本无损解析/序列化（`+Sector: N`、`*` 未读行保留、`parseHexOrNull`） |
| `editor/domain/EditorSession.kt` | 226 | `applyBytes`、`undo`/`redo`/`revertToBaseline`/`markSaved`、`editableReason`、`EditorHistory` 上限 200 步 |
| `editor/domain/EditorSearch.kt` | 143 | HEX/ASCII 搜索、环形命中导航 |
| `editor/domain/EditorStructure.kt` | 123 | `EditorStructureBuilder.build`（基于 `M1Semantics.analyze`） |
| `editor/draft/EditorDraftStore.kt` | 152 | `filesDir/editor-drafts/*.json` 草稿读写（id、源路径、源 SHA-256、选区、文本、时间戳） |
| `editor/ui/EditorViewModel.kt` | 660 | 状态与动作：打开、选区、编辑/填充、撤销/重做、恢复初始、只读/Trailer 切换、搜索/跳转、解释面板、草稿、`exportTo(SAF)`、`saveSourceFile`、`saveToLibrary(note)` |
| `editor/ui/ProfessionalEditorScreen.kt` | 1190 | `EditorActivity` + Compose 界面（工具栏、Hex 网格、选区栏、解释面板、搜索/结构/跳转/历史面板、保存/草稿对话框、源文件冲突条） |
| `ui/main/EditorEntryCard.kt` | — | 首页「专业编辑器」卡片（SAF 选取 Dump → `EditorActivity`） |

**修改**

- `ui/main/MainMenuScreen.kt`：首页插入 `ProfessionalEditorEntry()`。
- `library/ui/CardDetailScreen.kt`：快照操作区新增「在编辑器中打开 / 只读查看」。
- `ui/diff/DiffToolScreen.kt` + `Activities/DiffTool.kt`：顶栏新增「专业对比 2.0」入口（`btn_open_diff2`）。
- `app/build.gradle`：`versionCode 80` / `versionName '1.2.0'`。
- `res/values*/strings.xml`（3 语言）：编辑器与 Diff 2.0 字符串。
- `AndroidManifest.xml`：注册 `EditorActivity`、`Diff2Activity`（`exported=false`；`EditorActivity` `windowSoftInputMode=adjustResize`）。
- `CHANGELOG.md`、`README.md`：v1.2.0 条目、功能说明（应用锁如实写为 not implemented）、版本表。

**测试新增**

- `app/src/test/.../editor/EditorCoreTest.kt`（12 用例）
- `app/src/test/.../editor/EditorPerformanceTest.kt`（2 用例：1K/4K 解析·结构·序列化 + 200 次编辑/撤销/重做/搜索基准）
- `app/src/test/.../editor/DataInspectorTest.kt`（9 用例：HEX/ASCII/Binary、整数 LE/BE、符号与溢出、不足长度不补零、非法 UTF-8、敏感遮蔽）
- `app/src/test/.../editor/EditorDifferTest.kt`（6 用例：SAME/CHANGED、UNKNOWN 不判为变化、ONE_SIDED、AC/Key 变化、导出脱敏报告、扇区筛选与仅差异行）
- `app/src/androidTest/.../editor/EditorSmokeTest.kt`（2 用例）
- `app/src/androidTest/.../editor/Diff2AndInspectorTest.kt`（3 用例：合成对比摘要与标签过滤、仅差异开关、编辑器内 Data Inspector + 遮蔽）

## 4. 核心架构

- **文档模型**：`EditorDocument` 保存扇区与全局块列表；每块保留原始文本行与当前 16 字节，未知/未读数据**绝不**填充 0x00；扇区布局（0–31 每扇区 4 块、32–39 每扇区 16 块）与 `M1Semantics` 一致。
- **编辑事务**：`EditorSession.applyBytes(selection, values, label)` → 校验可编辑性 → 差量入 `EditorHistory` → `EditResult.Applied/Rejected(reason)`；无变化不入历史。
- **Undo/Redo**：双栈差量历史（上限 200 步）；`markSaved()` 重置基线并清空历史；保存失败保持脏状态；旋转不丢历史（ViewModel 持有会话）。
- **草稿保护**：脏状态最迟 8s 自动保存，退出/`onCleared` 兜底；重开恢复预览；保存/导出后清理草稿；`sourceSha256` 不一致提示冲突。
- **Diff 2.0**：`EditorDiffer.diff(Array<String>, Array<String>)` → `EditorDiff`；`displayRows(onlyDifferences, sectorFilter)` 为纯函数；未读块 `DiffStatus.UNKNOWN`，`oldBytes`/`newBytes` 为 null 时不强制显示为 0；`maskedHex` 只遮蔽 key/UID 字节。
- **Data Inspector**：`DataInspector.inspect(bytes: ByteArray, masked: BooleanArray?)` → `Inspection(byteLength, hex, spacedHex, ascii, binary, fields, maskedIndices, truncated)`；`sensitiveMask(document, start, end): BooleanArray` 对厂商块 UID 与 trailer Key 字节置 true；`toText()` 用于复制。
- **仅本地**：编辑器与 Diff 2.0 不触发任何 NFC 操作。

## 5. 功能与页面清单

1. **首页**：专业编辑器卡片（副标题「HEX 编辑、结构总览、搜索与差异比较」，现已与功能一致）。
2. **编辑器页面**：顶栏（返回 / 文件名 / 卡型·块数 / 保存），工具栏 chips：撤销、重做、搜索、跳转、结构总览、编辑历史、草稿；Hex 网格（偏移列、扇区标题行、块索引、字节格、修改高亮、范围选区）；底部选区栏（块/字节/偏移/已选字节数 + 编辑 / 复制 / 粘贴 / 填充 / 解释）。
3. **搜索面板**：HEX/ASCII 模式、输入校验、命中计数、上一个/下一个（250ms 防抖）。
4. **跳转面板**：按偏移（十六进制）、按扇区、按块。
5. **结构总览面板**：扇区行 + 色块 + 状态文字，点击定位。
6. **编辑历史面板**：可撤销/可重做步数、只读与 Trailer 状态、撤销/重做/恢复初始/切换只读/Trailer 解锁。
7. **解释面板（Data Inspector）**：HEX/ASCII/Binary、UInt/Int 各宽度 LE/BE、UTF-8、遮蔽提示、显示敏感开关、复制。
8. **Diff 2.0 页面**：两侧来源（本地文件 A/B 或历史快照）、汇总条、扇区标题 + 块卡片（old/new 十六进制与 ASCII、差异高亮、AC/Key/值块语义）、仅显示差异、扇区筛选、上一处/下一处、遮蔽开关、导出脱敏报告。
9. **保存**：保存回源文件（`AtomicFileStore`）/ 另存为（SAF `CreateDocument("text/plain")`）/ 保存到资料库为新快照（备注、去重提示）。
10. **资料库联动**：`CardDetailScreen` 每个快照「在编辑器中打开」（当前）或「只读查看」（历史，`readOnly=true`）。

## 6. Card Library 与数据安全复核（P21.1 第四节）

- 历史快照只读：`EditorViewModel.openFromLines` 中 `readOnly = readOnly`、`librarySnapshotLocked = readOnly && librarySnapshotId != null`。
- 另存为新快照：`saveToLibrary(note)` → `LibraryRepository.addSnapshotFromText(cardId, text, SnapshotSource.SAVE_VERSION, note)`；`Created`/`Duplicate`/`Failed` 分别处理，失败不改动现有快照。
- 哈希去重、文件写入失败回滚（`AtomicFileStore` 先写 `.tmp` 再原子替换）、草稿中断恢复（`EditorDraftStore.loadAll`）由既有 `LibraryRepositoryTest`/`AtomicFileStoreTest`/`EditorCoreTest` 覆盖，本轮全部通过。
- 兼容性：`LibraryDatabase.VERSION = 2`、`DB_NAME = "card-library.db"`、`MIGRATION_1_2` 存在、无 `fallbackToDestructiveMigration`；`BackupArchive.CURRENT_FORMAT = 1`、`BackupHeader.FORMAT_VERSION = 1`、`DEFAULT_ITERATIONS = 210_000`、`MAX_BACKUP_BYTES = 512 MiB` 均未改动 → v1.1.0 数据库与 `.mctbackup` 备份完全兼容。
- 本轮未修改既有数据库 schema、备份格式与 `BackupEngine`/`BackupArchive`/`BackupCrypto`。

## 7. 发现并修复的实际缺陷

| # | 缺陷 | 位置 | 修复 |
| --- | --- | --- | --- |
| 1 | 只读打开失效：`readOnly = readOnly && librarySnapshotId != null` 忽略显式只读；`librarySnapshotLocked = librarySnapshotId != null` 把当前快照也锁死 | `editor/ui/EditorViewModel.kt:128,141` | 改为 `readOnly = readOnly`、`librarySnapshotLocked = readOnly && librarySnapshotId != null` |
| 2 | `JSONObject.optString(key, null)` 3 条可空实参警告 | `editor/draft/EditorDraftStore.kt` | 新增 `stringOrNull(key)` |
| 3 | Diff 2.0 中 SAME 块被提前 `return` 隐藏，导致「仅显示差异」关闭后无内容 | `editor/diff/Diff2Screen.kt`（原 :616） | 删除提前返回；合成对比默认 `onlyDifferences = true` |
| 4 | 关闭「仅显示差异」后 LazyColumn 保留旧锚点 `sec_2`，列表停在原扇区，用户看不到前面内容 | `editor/diff/Diff2Screen.kt` | `LaunchedEffect(state.onlyDifferences, state.sectorFilter) { listState.scrollToItem(0) }` |
| 5 | `acVerdictChanged` 为 `false` 时也输出「AC 语义判定: keyBReadable 翻转」 | `editor/diff/EditorDiffer.kt:160` | 改成 `if (sector.acVerdictChanged == true)`；同时修复 lint `SuspiciousIndentation` |
| 6 | 导出报告只在有 CHANGED 时列出扇区，存在 UNKNOWN 证据缺失时报告为空 | `editor/diff/EditorDiffer.kt` | 无变化但有 UNKNOWN 时继续输出「无法判定」明细 |
| 7 | 性能/单元测试自身缺陷：`measure` 类型、300 步 vs 上限 200、4K 行数 296、搜索在编辑后执行 | `test/.../EditorPerformanceTest.kt` | `measure<T>` + `timed`；rounds=200；`assertEquals(296, out.size)`；搜索移至编辑之前 |

## 8. 未完成事项与已知限制

1. **应用锁与数据库静态加密未实现**（v1.1.0 亦未实现），README/CHANGELOG 已如实标注。
2. **性能基准仅覆盖纯 JVM 合成数据**（Windows）：未做真机 profile；未对 Compose 帧耗时做测量；长列表滚动性能仅靠 LazyColumn 默认优化。
3. **深色主题 / 旋转 / 大字体未逐一截图取证**：旋转状态保持由 ViewModel 设计保证，未在模拟器上逐项截图。
4. **旧 `DumpEditor` 未替换**：专业编辑器通过首页卡片与资料库快照入口进入，两套入口并存。
5. **模拟器无 NFC 硬件**：Editor/Diff 2.0 为纯离线功能，模拟器验收仅覆盖离线路径；NFC 路径由既有机型测试覆盖。
6. **Data Inspector 敏感遮蔽规则**：按厂商块 UID 字节与 trailer 8 字节 key 位置判断；遇到自定义布局可能偏保守（多遮蔽），不会漏遮蔽。

## 9. 性能测试结果（纯 JVM，Windows，合成 Dump）

| 场景 | 实测（`[perf]` 输出） |
| --- | --- |
| parse 1K（64 块） | 0 ms |
| parse 4K（256 块） | 1 ms |
| structure 4K | 8 ms（热）/ 360 ms（冷） |
| serialize 4K（296 行） | 0 ms |
| 200 次单字节编辑 | 49–159 ms |
| 200 次 undo / 200 次 redo | 16 ms / 13 ms |
| HEX 搜索 4K（16 字节模式，原始文档） | 10 ms |

## 10. 测试与构建结果

| 项目 | 命令 | 结果 |
| --- | --- | --- |
| JVM 单测 | `.\gradlew.bat :app:testDebugUnitTest` | **19 suites / 164 tests / 0 failures**（P21 基线 149 + DataInspectorTest 9 + EditorDifferTest 6） |
| Android instrumentation | `.\gradlew.bat :app:connectedDebugAndroidTest`（`ANDROID_SERIAL=emulator-5554`，AVD test36，Android 16） | **79 tests / 0 failed**（P21 基线 76 + Diff2AndInspectorTest 3），4m1s |
| Lint | `.\gradlew.bat :app:lintDebug` | **0 errors / 116 warnings**（警告为既有基线类） |
| Debug APK | `.\gradlew.bat :app:assembleDebug` | 成功 |
| 无签名 Release | `$env:MCT_ALLOW_UNSIGNED_RELEASE='true'; .\gradlew.bat :app:assembleRelease` | 成功 |
| Release 清单审计 | 合并清单 `merged_manifests/release/.../AndroidManifest.xml` | 31 个 activity；`debuggable=0`；权限仅 `NFC` + `de.syss.MifareClassicTool.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`；`DiagApduService`/`HceDiagActivity` 仅存于注释（`tools:node="remove"` 生效）；`Diff2Activity`/`EditorActivity`/`DiffTool` 各 1 处；无 `DiagNfcFService`/`HceEmulationService`/`HceActivity` |
| 升级兼容核对 | DB/备份常量检查 | `LibraryDatabase.VERSION=2`（含 `MIGRATION_1_2`，无破坏性迁移）；`BackupArchive.CURRENT_FORMAT=1`；`BackupCrypto.FORMAT_VERSION=1`、`DEFAULT_ITERATIONS=210_000`、`MAX_BACKUP_BYTES=512 MiB` |

> 构建期间一次 Gradle daemon OOM（`hs_err_pid43436.log`：`There is insufficient memory ... malloc failed`），清理崩溃日志并 `gradlew --stop` 后分步构建通过，与代码无关。

### 模拟器验收（AVD test36 / Android 16 / 1080×2400）

- 安装 Debug 包，首页显示新卡片「专业编辑器」（`docs/screenshots/p21/main-menu.png`）。
- 点击进入 SAF 选择器 → 选中 `/sdcard/Download/demo-1k.dump`（合成 16 扇区）→ 编辑器正常渲染：标题 `demo-1k.dump / MIFARE Classic 1K · 64 块`、工具栏、偏移+HEX 网格、扇区标题、修改标记（`editor.png`）。
- 点击「结构总览」弹出 16 扇区网格（`editor-structure.png`）。
- Diff 2.0 / Data Inspector 由 instrumentation 用例 `Diff2AndInspectorTest` 在模拟器上实跑验证（3/3）。
- 截图位置：`docs/screenshots/p21/`。

## 11. APK 交付（候选，未分发）

| 项 | Debug | 无签名 Release |
| --- | --- | --- |
| 路径 | `Mifare Classic Tool/app/build/outputs/apk/debug/app-debug.apk` | `Mifare Classic Tool/app/build/outputs/apk/release/app-release-unsigned.apk` |
| 大小 | 18,199,748 bytes | 11,772,544 bytes |
| 包名 | `de.syss.MifareClassicTool.debug` | `de.syss.MifareClassicTool` |
| version | `versionCode 80` / `versionName 1.2.0` | `versionCode 80` / `versionName 1.2.0` |
| SHA-256 | `B7054DDCDE056C04377AFDB1C87934A96CD946076B92456675DDA38630C9767E` | `812944EAA54EE281B7C8596CEC49FCF6A63B188DE86B8649858F4BAC6136AB32` |

## 12. Git 提交清单（feature/professional-editor）

| 提交 | 说明 |
| --- | --- |
| `932f236` | feat(editor): P21 专业编辑器核心、界面与资料库联动 |
| `8cac390` | chore(release): v1.2.0 收口：版本、文档、测试与模拟器验收证据 |
| 本条提交（HEAD） | feat(editor): P21.1 Diff 2.0、Data Inspector 与发布收口 |

基线：`f786398`（v1.1.0 同步 master 的提交）；截至 P21.1 未推送、未合并 master、未改 Tag（P21.2 已合并并发布，见 §0）。

## 13. 正式发布（已由 P21.2 完成）

1. ~~评审并合并 `feature/professional-editor` 到 `master`~~ → 已完成（fast-forward 到 `fae1c69`）。
2. ~~运行 `.\build_all.ps1 -Target Release` 生成正式签名包，核对证书指纹 `1B5DA72B…`~~ → 已完成（`BAAE2311…`）。
3. ~~创建 `v1.2.0` annotated Tag 并推送；补全 Release Notes~~ → 已完成（tag `c37c7cd`，Release 已发布）。
4. ~~用户明确授权后推送 / 发布~~ → 用户已于 P21.2 正式授权；历史 Tag 未改动。

详见 §0。
