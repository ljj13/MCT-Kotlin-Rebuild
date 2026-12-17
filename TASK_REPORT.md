# MCT Kotlin v1.3.0 — 文件管理与专业分析中心汇总报告（P22）

> 分支：`feature/file-management-analytics`（基于 `master` / v1.2.0 提交 `b7677f8`）
> 状态：**V1_3_0_RELEASE_READY**（发布候选，尚未合并、打标签或发布）
> 版本：`versionName 1.3.0` / `versionCode 81`；数据库 Room v2 与备份格式保持兼容

## 0. 最终结论

P22 已完成功能设计、实现、缺陷修复、自动化回归、规模性能基准、v1.2.0 覆盖升级实测、文档同步、签名 Release 候选构建和 APK 清单审计。最终交付为两个独立 APK：已签名 Release 候选与独立 Debug 包。未执行 `push`、`merge`、`tag` 或 GitHub Release。

### 0.1 最终产物

| 产物 | 路径 | 大小 | SHA-256 |
| --- | --- | ---: | --- |
| Release 候选（签名已核验） | `dist/release/MCT-Kotlin-v1.3.0.apk` | 12,107,256 B | `77967F194F50A1F37BD1A8037302D0372BFC371D2428E1EBD142B740ABA985BC` |
| Debug（独立包） | `dist/debug/MCT-Kotlin-debug.apk` | 17,457,730 B | `4DF5D032A4A6EC6EB7B91467615B190F478BA4DA01458C09651E37F8D43708EE` |

- Release 由 `.\build_all.ps1 -Target Release -AllowExperimentalRelease` 构建，`apksigner verify` 严格证书指纹检查通过。
- Debug 由 `.\build_all.ps1 -Target Debug` 构建，未覆盖 Release 包；两者位于各自分目录并各自维护 `SHA256SUMS.txt`。

### 0.2 Release APK 清单与签名审计

| 项目 | 实测结果 |
| --- | --- |
| 包名 / 版本 | `de.syss.MifareClassicTool` · `1.3.0`（81） |
| 应用标签 | `MIFARE Classic Tool` |
| minSdk / targetSdk / compileSdk | 21 / 35 / 35 |
| 权限 | 仅 `android.permission.NFC` 与应用自动生成的 `de.syss.MifareClassicTool.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`；无网络权限 |
| 签名方案 | APK Signature Scheme v1 = true，v2 = true；v3 / v3.1 / v4 = false |
| 签名证书 SHA-256 | `1b5da72b57859771a75175e64d825472075fc6016ae6c18f1ba5cedea4769104` |
| Debug 标志 / HCE 复核 | 二进制 Manifest 中不存在 `debuggable=true`，不存在 `Diag` / HCE 的 Activity、Service 条目 |

## 1. 架构与功能交付

### 1.1 纯 JVM 分析/策略层（Android 无关，可单测）

| 文件（位于 `Mifare Classic Tool/app/src/main/java/de/syss/MifareClassicTool/library/analysis/`） | 职责 |
| --- | --- |
| `FileManagementPolicy.kt` | 批量导入准入、命名去重、标签/回收站策略、安全路径与拒绝原因 |
| `LocalFileAnalysis.kt` | 复用 `DumpDocumentCodec` / `M1Semantics` / `EditorDiffer` 做本地只读分析与批量聚合；格式、结构、健康状态、差异和证据计数；未知不判损坏 |
| `ReportCenter.kt` | 统一报告模型与中心：单文件、完整性、历史快照差异、批量统计；敏感字段过滤与脱敏投影 |
| `ReportRenderer.kt` | HTML / Markdown / JSON 渲染，HTML 采用离线静态样式与 CSP |
| `ReportPdfRenderer.kt` | Android `PdfDocument` A4 报告输出，支持自动换行与分页 |

### 1.2 数据与仓库层

- 扩展 `library/data/LibraryRepository.kt`：组合查询、批量重命名/收藏/备注/标签/回收站、SHA-256 重复组、缺失文件与孤立文件、快照完整性、批量导入与导出、分析任务数据访问、快照差异读取。
- 增强 `domain/LibraryModels.kt` / `SnapshotFormat`：支持二进制 `.mfd` 与文本 dump 的格式识别；二进制 Diff 按标准 MIFARE Classic 容量（320/1024/2048/4096 字节）精确转换块行，不再把字节按 UTF-8 解码。非标准容量明确拒绝，不猜测补齐。
- 数据库仍为 Room `VERSION=2`（`MIGRATION_1_2` 保留），无破坏性迁移；备份格式版本保持 v1。

### 1.3 ViewModel 与 Compose 工作台

- `library/ui/LibraryBatchViewModel.kt`：批量任务单向状态流，`OperationUi(title, running, done, total, succeeded, skipped, failures, cancelled, summary)`；批量导入回顾、重复组选择、进度、协作式取消、逐项失败反馈。
- `library/ui/LibraryAnalysisViewModel.kt`：四个分析与报告页签的数据编排，包含本地文件分析、资料库健康、历史趋势、完整性检查、报告预览与 SAF 导出/分享、任务列表；导出请求一次性消费。
- `library/ui/LibraryListScreen.kt`：列表/网格、多选/全选/反选、搜索、收藏/分组/卡型/最近修改/高级筛选、批量操作入口和确认。
- `library/ui/LibraryBatchDialogs.kt`：导入保存/回顾、重命名、标签、备注、分组、回收站确认等对话框。
- `library/ui/LibraryAnalysisScreen.kt`：专业分析与报告中心工作台（本地文件、资料库检查、报告中心、任务列表）。
- `res/xml/file_provider_paths.xml`：仅暴露报告分享所需的临时导出目录。

### 1.4 关键正确性修复

| 问题 | 修复结果 |
| --- | --- |
| 取消批量任务可能丢失已完成计数或 UI 继续更新 | 任务改用 `CoroutineStart.LAZY` 启动，按 Job 身份保护状态更新；协作式取消保留已完成项及 `succeededIds` |
| 批量操作失败/取消后多选状态误清 | 只清理实际提交成功的 `succeededIds`；重命名预览与实际执行使用同一 UI 顺序及保留名称集合 |
| 导入保存中可重复点击或 dismissing 造成状态丢失 | 保存期间锁定回顾状态，取消/失败保留待确认条目，全部成功后才清空 |
| 二进制 `.mfd` 快照 Diff 错乱或异常容量被静默处理 | 使用标准容量到块行的精确转换；非标准容量明确拒绝；新增回归测试 |
| 标签 REMOVE 会创建不存在的标签 | 未知标签 REMOVE 不改动资料库；已有标签 ADD/REMOVE 正确回报成功 ID |
| PDF 换行使用 API 24 的 `String.codePoints()` / `IntStream.toArray()` | 改为按 Unicode code point 手动遍历，兼容 minSdk 21；Debug Lint 3→0 errors |
| ZIP 导出取消/失败遗留临时文件；旋转后重复拉起导出选择器 | 取消/失败清理临时文件；导出请求一次性消费 |
| 分组选择、报告脱敏与未知数据语义 | 分组选择不再丢失；报告默认脱敏，不输出完整 UID、密钥或原始凭据；未知/未读不当作 0 或损坏 |

### 1.5 文档与交付记录

- 更新 `README.md`、`README.zh-CN.md`、`README.zh-TW.md`、`CHANGELOG.md`，版本与发布候选边界同步为 v1.3.0（81）。
- 视觉证据：`docs/screenshots/p22/01-library-list.png`（1080×2400），已验证默认中文资料库空态列表的顶栏、搜索/筛选、统计与引导布局。

## 2. 自动化验证结果

### 2.1 JVM 单元测试

- 命令：`.\gradlew.bat :app:testDebugUnitTest`
- 结果：**25 个测试套件、214 项测试、0 failures、0 errors、0 skipped**。
- P22 新增测试覆盖：`FileManagementPolicyTest`、`LocalFileAnalysisTest`、`ReportCenterTest`、`BulkImportAdmissionTest`、`ZipBatchExporterTest`、`BinaryDumpDiffTest`，以及既有 P21/领域回归。
- 其中 `BinaryDumpDiffTest` 验证 320/1024/2048/4096 字节精确映射、0/16/321/1000/1023/2047/4095/4097/8192 非法容量拒绝，以及 1K 镜像单字节修改只命中一个变化块。

### 2.2 Android Instrumentation（真实 AVD：`test36` / Android 16 / `emulator-5554`）

- 全量回归（修复后重新构建并安装 debug + androidTest APK）：
  - 命令：`adb shell am instrument -w de.syss.MifareClassicTool.debug.test/androidx.test.runner.AndroidJUnitRunner`
  - 结果：**OK (83 tests)**，耗时 215.672 s，日志 `p22-instrumentation-final.log`。
- 关键行为覆盖：
  - `LibraryRepositoryInstrumentedTest`（7 项）：快照不可变/去重、回收站恢复/彻底清除、缺失文件、旧 dump 扫描不改源文件、标签 REMOVE 不创建未知标签、重命名取消时精确回报已提交 ID。
  - `LibraryP22WorkspaceTest`（2 项）：真实 Activity + Compose 语义树验证资料库顶栏、网格/列表切换、多选模式、菜单进入专业分析与报告中心及页签状态。
  - 既有 UI/编辑器/导入导出/主题等 instrumented 回归继续通过。
- 规模基准测试 `LibraryScaleInstrumentedTest.libraryScale_100_500_1000` 独立运行：**OK (1 test)**，耗时 63.315 s，日志 `p22-perf-instrumentation.log`。因此 instrumented 测试总计 84 项（83 项全量 + 1 项独立基准）。
- Debug Lint：修复后在 API 21 兼容配置下通过，**0 errors**；仅保留非阻断 warning。

### 2.3 v1.2.0 覆盖升级兼容性实测

在 `test36` 上对真实已安装的 `de.syss.MifareClassicTool` v1.2.0（versionCode 80）执行 `adb -s emulator-5554 install -r dist/release/MCT-Kotlin-v1.3.0.apk`：

| 阶段 | 实测证据 |
| --- | --- |
| 升级前 v1.2.0 资料库 | 共 1 条资料 · 1 个快照 · 回收站 0；卡片「未命名卡片」、MIFARE Classic 1K、更新于 2026-12-16 08:55 |
| 安装 | `Performing Streamed Install` / `Success`，无卸载、无清数据 |
| 升级后版本 | `versionCode=81`、`versionName=1.3.0`；主菜单显示「App 版本: 1.3.0」 |
| 升级后资料库 | 仍为共 1 条资料 · 1 个快照 · 回收站 0；同一卡片/容量/版本数/时间保留，并显示新增「高级筛选」「多选」入口 |

日志：`p22-upgrade.log`。结论：v1.2.0 → v1.3.0 覆盖安装后资料库记录和私有快照可见、未丢失；未更改 Room schema 或备份格式。

## 3. 规模性能基准（100 / 500 / 1000）

测试环境：AVD `test36`（Android 16，软件渲染模拟器，Debug instrumentation），内存 Room + 应用私有真实文件系统。每一规模逐项执行：创建卡片 → 写入 1K 文本 dump 快照（真实临时文件、SHA-256、Room 记录）→ `observeItems().first()` 列表读取 → 批量重命名全部卡片 → 缺失文件完整性扫描。每项只测一轮，数据为单次观察值，用于规模趋势验证，不等同于低端真机 SLA。

| 规模 | 创建卡片+写快照文件/哈希/DB (ms) | 列表读取 (ms) | 批量重命名全部 (ms) | 缺失扫描 (ms) | 合计 (ms) |
| ---: | ---: | ---: | ---: | ---: | ---: |
| 100 | 4,381 | 252 | 663 | 34 | 5,330 |
| 500 | 16,351 | 80 | 2,877 | 160 | 19,469 |
| 1000 | 30,926 | 115 | 5,566 | 342 | 36,949 |

- 观察：创建/写入与批量重命名随规模近线性增长；1000 条全部创建约 30.9 s（均值约 31 ms/条，含文件原子写、哈希与数据库），全部重命名约 5.6 s；缺失扫描 342 ms。
- 列表读取在 100 条首次 252 ms、后续 80–115 ms，存在首次/缓存与调度波动，不应解读为规模越大越快。
- 原始数据：`p22-perf-results.log`；测试源码：`Mifare Classic Tool/app/src/androidTest/java/de/syss/MifareClassicTool/library/LibraryScaleInstrumentedTest.kt`。

## 4. Git 与发布边界

- 分支：`feature/file-management-analytics`；基线 `master` / `origin/master` 保持 v1.2.0 提交 `b7677f8`；既有 `v1.2.0` 标签及发布未改动。
- 功能/加固提交：
  - `1fb3bf1 feat(library): P22 本地文件分析、脱敏报告与批量管理核心`
  - `40ab6dc feat(library): P22 分析与报告中心工作台`
  - `b117968 fix(library): harden P22 batch workflows and binary diff`
  - `c9d140b docs: prepare v1.3.0 release candidate notes`
- 随后提交包含规模 benchmark 与本报告；报告无法记录自身提交哈希，最终哈希见交付回复中的 `git log -1`。
- 严格未执行：`git push`、合并到 `master`、创建 `v1.3.0` tag、GitHub Release、修改既有发布基线 `SHA256SUMS.txt`。

## 5. 剩余问题与已知限制

1. **发布动作未做（按任务边界）**：当前只是签名发布候选；合并、打标签、推送与 GitHub Release 需在获得正式授权后执行。
2. **未在实体 NFC 手机上验证射频流程**：AVD 无 NFC 硬件；本次未改动 NFC 读写核心、写卡状态机或 HCE（HCE 仅 Debug，Release Manifest 已审计无 HCE 条目）。P22 新功能均为离线本地数据路径。
3. **性能数据范围有限**：为 Android 16 软件模拟器上的单轮 Debug 基准，未采集低端物理机、多轮统计或 1000 条以上压力曲线。
4. **UI 验收深度**：已有 Compose 语义自动化与空态列表截图；未对每个新增对话框、SAF 系统文件选择器交互路径、深色/大字体/横屏逐屏截图验收。文件读写、取消、批量失败、报告脱敏与导出格式由 JVM/instrumentation 测试覆盖。
5. **本地化**：新增 P22 界面文案以中文为主，尚未将所有新字符串完整外置到英/简中/繁中三套资源；既有主框架和旧功能多语言未破坏。
6. **模拟人工操作未覆盖的边界**：超大文件、极低存储空间、进程被杀时导出恢复等未做设备级故障注入；现有实现具备临时文件清理、原子写与取消检查，但仍建议正式发布前在物理机做一轮探索性测试。
