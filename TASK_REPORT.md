# P21 — MCT Kotlin v1.2.0 Professional Editor 汇总报告

> 分支 `feature/professional-editor` · 2026-12-15 · 基于 v1.1.0 正式源码（`v1.1.0` tag → `02887f9`，`master` 基线 `f786398`）
> 本报告是 P21 阶段唯一汇总文档，覆盖 P21.0–P21.12。

## 1. 开发基线与范围

- 开发分支：`feature/professional-editor`（未合并 master、未推送、未改动任何已发布 Tag）。
- 起始版本：`versionCode 79` / `versionName 1.1.0`；目标版本：`versionCode 80` / `versionName 1.2.0`。
- 红线遵守：未改 NFC 读写核心与写卡状态机；未改 Dump/Key 文件格式；保留旧 `DumpEditor`；未引入网络；未读取生产签名凭据；未创建 Release。

## 2. 阶段完成情况

| 阶段 | 内容 | 状态 |
| --- | --- | --- |
| P21.0 | 基线确认 + 编辑器/M1/Diff/Library 相关模块审计 | 完成 |
| P21.1 | Editor Domain：`EditorDocument`/`EditorBlock`/`EditorSector`/`EditorSelection`/`EditorHistory`/`EditorSession` + `DumpDocumentCodec` 无损解析/序列化 | 完成 |
| P21.2 | Hex Editor 2.0：偏移 / HEX / ASCII 三栏、扇区标题、块索引、修改高亮、字节编辑/复制/粘贴/填充、跳转 | 完成 |
| P21.3 | 有界 Undo/Redo（200 步 / 100k 字节差量）、去重空白操作、保存后重置基线、`revertToOpening` | 完成 |
| P21.4 | 草稿保护：`EditorDraftStore` 私有目录 JSON、脏状态每 ≥8s 自动保存、重开恢复预览、退出确认、源文件 SHA-256 冲突检测 | 完成 |
| P21.5 | 扇区结构总览：复用 `M1Semantics`，扇区网格色块（已读/已修改/未读/非法/值块/厂商/Trailer）、图例、点击跳转到编辑器 | 完成 |
| P21.6 | HEX/ASCII 搜索（上一个/下一个、命中计数、非法输入校验）+ 按偏移/扇区/块跳转 | **部分**：数据解释面板未实现（见 §8） |
| P21.7 | Professional Diff 2.0 独立界面 | **未实现**（见 §8） |
| P21.8 | Card Library 联动：资料库当前/历史快照 → 编辑器（历史只读）→ 保存为新快照（备注、SHA-256 去重、失败回滚） | 完成 |
| P21.9 | ViewModel/StateFlow/Coroutines/单向数据流；JVM 性能基准；M3 深浅色、中/繁/英字符串 | 完成（见 §8 限制） |
| P21.10 | 文件安全与隐私：复用 `AtomicFileStore` 原子写入、路径安全由既有存储层校验、草稿仅私有目录、导出仅用户触发（SAF） | 完成 |
| P21.11 | JVM / instrumentation / Lint / Debug / androidTest / 无签名 Release / 模拟器实跑与截图 | 完成 |
| P21.12 | 版本、README、CHANGELOG、Release 清单核对 | 完成（未签名发布） |

## 3. 新增与修改代码

**新增（`app/src/main/java/de/syss/MifareClassicTool/editor/`）**

| 文件 | 行数 | 说明 |
| --- | --- | --- |
| `domain/EditorModel.kt` | 213 | `EditorDocument`/`EditorSector`/`EditorBlock`（`ordinal`、扇区/块内索引、`isRead`、`isManufacturer`、`isTrailer`、`isExtendedSector`、原始行）、`EditorPosition`（pack/unpack）、`EditorSelection` |
| `domain/DumpDocumentCodec.kt` | 206 | 现有 MCT Dump 文本格式无损解析/序列化（`+Sector: N`、未读/无效 `*` 行保留、`parseHexOrNull`） |
| `domain/EditorSession.kt` | 226 | `applyBytes`（逐字节校验可编辑性）、`undo`/`redo`/`revertToBaseline`/`markSaved`、`editableReason`、`validation`、`EditorHistory` 上限 200 步 |
| `domain/EditorSearch.kt` | 143 | HEX/ASCII 搜索、环形命中导航 |
| `domain/EditorStructure.kt` | 123 | `EditorStructureBuilder.build`：基于 `M1Semantics.analyze` 的扇区/块状态汇总 |
| `draft/EditorDraftStore.kt` | 151 | `filesDir/editor-drafts/*.json` 草稿读写（id、源路径、源 SHA-256、选区、文本、时间戳） |
| `ui/EditorViewModel.kt` | 648 | 状态与动作：打开、选区、编辑/填充、撤销/重做、恢复初始、只读/ Trailer 切换、搜索/跳转、草稿、`exportTo(SAF)`、`saveSourceFile`、`saveToLibrary(note)` |
| `ui/ProfessionalEditorScreen.kt` | 1138 | `EditorActivity`（:83）+ Compose 界面（工具栏、Hex 网格、选区栏、编辑/资料库保存/草稿对话框、搜索/结构/跳转/历史面板） |
| `ui/main/EditorEntryCard.kt` | — | 首页“专业编辑器”卡片 `ProfessionalEditorEntry()`（SAF 选取 Dump → `EditorActivity.intentForLines`） |

**修改**

- `ui/main/MainMenuScreen.kt`：首页插入 `ProfessionalEditorEntry()`（:230）。
- `library/ui/CardDetailScreen.kt`：快照操作区新增“在编辑器中打开 / 只读查看”（:258 `EditorActivity.intentForSnapshot`，`readOnly = !isCurrent`）。
- `app/build.gradle`：`versionCode 80` / `versionName '1.2.0'`。
- `res/values*/strings.xml`（3 语言）：编辑器界面字符串。
- `AndroidManifest.xml`：注册 `EditorActivity`（`exported=false`）。
- `CHANGELOG.md`、`README.md`：v1.2.0 条目与特性说明（应用锁如实写为 not implemented）。

**测试新增**

- `app/src/test/.../editor/EditorCoreTest.kt`（12 用例：解析/序列化往返、未读保留、选区映射、编辑校验、撤销重做、草稿存取等）。
- `app/src/test/.../editor/EditorPerformanceTest.kt`（2 用例：1K/4K 解析·结构·序列化 + 200 次编辑/撤销/重做/搜索基准）。
- `app/src/androidTest/.../editor/EditorSmokeTest.kt`（2 用例：可编辑打开、只读快照打开）。

## 4. 核心架构

- **文档模型**：`EditorDocument` 保存扇区列表与全局块列表；每块保留原始文本行与当前 16 字节，未知/未读数据**绝不**填充 0x00；扇区布局（0–31 每扇区 4 块、32–39 每扇区 16 块）与 `M1Semantics` 一致。
- **编辑事务**：`EditorSession.applyBytes(selection, values, label)` → 校验可编辑性（厂商块/Trailer/只读/未读块拒绝）→ 差量入 `EditorHistory`（不整体复制文档）→ `EditResult.Applied/Rejected(reason)`；无变化不入历史。
- **Undo/Redo**：双栈差量历史（上限 200 步）；`markSaved()` 重置基线并清空历史；保存失败保持脏状态；页面重建由 `EditorViewModel` 持有会话（旋转不丢历史）。
- **草稿保护**：脏状态最迟 8s 自动保存（`autosaveIfNeeded`），退出/`onCleared` 兜底；重开时 `DraftPickerDialog` 预览；保存/导成后清理草稿；`sourceSha256` 不一致提示冲突。
- **结构总览**：`EditorStructureBuilder` 复用 `M1Semantics.analyze`（4K 大扇区分组、AC 反码校验、值块识别、UNKNOWN 语义不变）。
- **仅本地**：编辑器不触发任何 NFC 操作。

## 5. 功能与页面清单

1. **首页**：新增“专业编辑器”卡片（副标题“HEX 编辑、结构总览、搜索与差异比较”）。
2. **编辑器页面**：顶栏（返回 / 文件名 / 卡型·块数 / 保存），工具栏 chips：撤销、重做、搜索、跳转、结构总览、编辑历史、草稿；Hex 网格（偏移列、扇区标题行、块索引、字节格、修改高亮、范围选区）；底部选区栏（块/字节/偏移/已选字节数 + 编辑 / 复制 / 粘贴 / 填充）。
3. **搜索面板**：HEX/ASCII 模式、输入校验、命中计数、上一个/下一个。
4. **跳转面板**：按偏移（十六进制）、按扇区、按块。
5. **结构总览面板**：扇区行 + 色块 + 状态文字，点击定位到对应块。
6. **编辑历史面板**：可撤销/可重做步数、只读与 Trailer 状态、撤销/重做/恢复初始/切换只读/Trailer 解锁。
7. **保存**：保存回源文件（`AtomicFileStore`）/ 另存为（SAF `CreateDocument("text/plain")`）/ 保存到资料库为新快照（备注、去重提示）。
8. **资料库联动**：`CardDetailScreen` 每个快照“在编辑器中打开”（当前）或“只读查看”（历史，`readOnly=true`）。

> 说明：首页卡片副标题文案为既有字符串 `home_action_editor_desc`，文案中的“差异比较”目前并非编辑器内功能（见 §8）。

## 6. Card Library 联动实现

- 打开：`EditorActivity.intentForSnapshot(context, cardId, snapshotId, title, readOnly)`；历史快照强制只读，界面提示“只读”，可另存为新版本。
- 保存：`EditorViewModel.saveToLibrary(note)` → `LibraryRepository.addSnapshotFromText(cardId, text, SnapshotSource.SAVE_VERSION, note)`：
  - `Created` → `markSaved()` + 清理草稿 + 提示新快照 id 前 8 位；
  - `Duplicate` → `markSaved()` + 提示内容与历史版本相同、未创建重复版本；
  - `Failed` → 报错，原快照与草稿保持可用。
- 历史快照始终不可变（只新增行与文件）；资料库页面经既有 `Flow` 自动刷新。
- 未改数据库 schema（v2）、备份格式与 `BackupEngine`/`BackupArchive`/`BackupCrypto`。

## 7. 发现并修复的实际缺陷

| # | 缺陷 | 位置 | 修复 |
| --- | --- | --- | --- |
| 1 | 只读打开失效：`readOnly = readOnly && librarySnapshotId != null` 让普通只读请求被忽略；`librarySnapshotLocked = librarySnapshotId != null` 把当前可编辑快照也误锁 | `editor/ui/EditorViewModel.kt:128,141` | 改为 `readOnly = readOnly`、`librarySnapshotLocked = readOnly && librarySnapshotId != null`；`EditorSmokeTest` 两用例通过 |
| 2 | `JSONObject.optString(key, null)` 触发 3 条可空实参警告 | `editor/draft/EditorDraftStore.kt` | 新增 `stringOrNull(key)`，`sourcePath`/`sourceSha256` 改用 |
| 3 | 性能测试自身缺陷（测试代码，非产品）：`measure` 返回值类型导致编译错误；300 步 vs 历史上限 200；4K 行数 296 vs `>=297`；搜索在编辑后执行导致 0 命中 | `test/.../EditorPerformanceTest.kt` | 泛型 `measure<T>` + `timed`；rounds=200；`assertEquals(296, out.size)`；搜索移到编辑之前 |

开发期修复的测试/编译问题（非产品缺陷）：`EditorCoreTest` 合成 Trailer 行长度需 32 hex 字符（keyA 12 + AC 6 + GPB 2 + keyB 12）；`EditorSmokeTest` 断言子串 `只读` 时标题也叫“只读示例卡”导致误匹配，改为标题“只读示例卡 A”+ 断言 “· 只读”。

## 8. 未完成事项与已知限制

1. **Diff 2.0（P21.7）未实现**：未新增并排/交替对比 UI，旧 `DiffTool` 保持原样；编辑器内没有“与打开时内容比较”功能。首页卡片副标题中的“差异比较”文案为既有字符串，当前与功能不完全对应。
2. **数据解释面板（P21.6 下半）未实现**：无 HEX/ASCII/Binary/UInt/SInt/LE/BE 选区解释面板。
3. **应用锁与数据库静态加密未实现**（v1.1.0 亦未实现），README/CHANGELOG 已如实标注。
4. **性能基准仅覆盖纯 JVM 合成数据**：`structure 4K` 冷态 360 ms、热态 8 ms，未做真机 profile；未对 Compose 首帧/长列表做帧耗时测量。
5. **深色主题 / 旋转 / 大字体未逐一截图取证**：旋转状态保持由 ViewModel 设计保证，未在模拟器上逐项验证。
6. **旧 `DumpEditor` 未替换**：仍为原文本编辑入口；专业编辑器通过首页卡片与资料库快照入口进入，两套入口并存。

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
| JVM 单测 | `.\gradlew.bat :app:testDebugUnitTest` | **17 suites / 149 tests / 0 failures**（基线 135 + EditorCoreTest 12 + EditorPerformanceTest 2） |
| Android instrumentation | `.\gradlew.bat :app:connectedDebugAndroidTest`（emulator-5554，AVD test36，Android 16） | **76 tests / 0 failed**（74 基线 + EditorSmokeTest 2），3m20s |
| Lint | `.\gradlew.bat :app:lintDebug` | **0 errors / 115 warnings**（基线 114，全部 Warning） |
| Debug APK | `.\gradlew.bat :app:assembleDebug` | 成功 |
| androidTest APK | `.\gradlew.bat :app:assembleDebugAndroidTest` | 成功（1,616,097 B） |
| 无签名 Release 冒烟 | `$env:MCT_ALLOW_UNSIGNED_RELEASE='true'; .\gradlew.bat :app:assembleRelease` | 成功；合并 Release 清单不含 `HceDiagActivity`/`DiagApduService` 等 HCE 组件，无 `debuggable` |

> 构建期间一次 Gradle daemon OOM（`hs_err_pid43436.log`：`There is insufficient memory ... malloc failed`），清理崩溃日志并 `gradlew --stop` 后分步构建通过，与代码无关。

### 模拟器验收（AVD test36 / Android 16 / 1080×2400）

- 安装 Debug 包，首页显示新卡片“专业编辑器”（`docs/screenshots/p21/main-menu.png`）。
- 点击进入 SAF 选择器 → 选中 `/sdcard/Download/demo-1k.dump`（合成 16 扇区）→ 编辑器正常渲染：标题 `demo-1k.dump / MIFARE Classic 1K · 64 块`、工具栏 7 项、偏移+HEX 网格、扇区标题、修改标记（`editor.png`）。
- 点击“结构总览”弹出 16 扇区网格（`editor-structure.png`）。
- 截图位置：`docs/screenshots/p21/`。

## 11. APK 交付

| 项 | 值 |
| --- | --- |
| 路径 | `Mifare Classic Tool/app/build/outputs/apk/debug/app-debug.apk` |
| 大小 | 16,250,232 bytes |
| 包名 | `de.syss.MifareClassicTool.debug` |
| version | `versionCode 80` / `versionName 1.2.0` |
| SHA-256 | `020C34B569B41EA61FCC6291B28B36ED0BF3A3F903D7A55738674D70E5447DA8` |

无签名 Release 冒烟产物（未分发）：`app/build/outputs/apk/release/app-release-unsigned.apk`，11,693,704 B，SHA-256 `8EBE555524037EF6FFAAB0F8FD87D42F8F9C6C99061AEDF3D633747522CDA4B3`。

## 12. Git 提交清单（feature/professional-editor）

| 提交 | 说明 |
| --- | --- |
| `932f236` | feat(editor): P21 专业编辑器核心、界面与资料库联动 |
| 本条提交（HEAD） | chore(release): v1.2.0 收口：版本、文档、测试与模拟器验收证据 |

基线：`f786398`（v1.1.0 同步 master 的提交）；未推送、未合并 master、未改 Tag。

## 13. 正式发布剩余条件

1. 评审并合并 `feature/professional-editor` 到 `master`（或 `release/v1.2.0`）。
2. 运行 `.\build_all.ps1 -Target Release` 生成正式签名包，核对证书指纹 `1B5DA72B…`。
3. 创建 `v1.2.0` annotated Tag 并推送；用真实 SHA-256 与校验文件补全 Release Notes。
4. 如需完整对齐 P21 规格，先补齐 §8 中的 Diff 2.0 独立界面、数据解释面板，再从发布候选转正式。
