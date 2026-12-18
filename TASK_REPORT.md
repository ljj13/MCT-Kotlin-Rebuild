# MCT Kotlin v1.5.0（4.3.1）— Unified Experience 正式发布报告

## 1. 结论摘要

**状态：`V1_5_0_RELEASED`（GitHub Latest 正式稳定版已发布，下载附件与签名回验通过）**

- 分支：`master`；开发分支 `feature/unified-experience` 已安全合并；开发基线 `9cbfafa`（v1.4.0）。
- 版本：`versionName 1.5.0`、`versionCode 83`、`applicationId de.syss.MifareClassicTool`。
- P24.0–P24.9 已完成统一编辑器、Diff 2.0、分析中心、资料管理联动、UI 3.0、三语补齐、数据兼容与候选构建验证。
- 最终自动化：JVM **31 suites / 252 tests 全通过**；API 36 **91/91**；API 23 **91/91**；Lint **0 errors / 94 warnings**。
- 正式产物：已核验候选与合并后源码树一致，候选 APK 字节不变复制为 `dist/release/MCT-Kotlin-v1.5.0.apk`；哈希、签名、Manifest 与历史正式密钥一致。
- 已合并并推送 `master`；已创建并推送 annotated Tag `v1.5.0`；GitHub Release 为 Latest、非草稿、非预发行，APK 与 `SHA256SUMS.txt` 已上传；未修改历史正式 Tag/附件。
- 未修改 NFC 读写核心、写卡状态机、凭据复制/卡模拟、访问控制；未新增应用锁、数据库静态加密或安全中心；R8 仍关闭。
- 全部设备侧验收均使用合成数据与 Android 模拟器，不包含实体设备/真实标签结果。

## 2. P24 完成情况

| 项目 | 状态 | 结果 |
|---|---|---|
| P24.0 产品与架构审计 | 完成 | 梳理 Activity/Compose/导航/模型/文件/资料库/分析与测试，以渐进整合和兼容优先实施 |
| P24.1 统一专业编辑器 | 完成 | 共享入口、只读预览、搜索跳转、结构导航、数据解释、有界撤销/重做、草稿恢复、新版本保存、旧版兼容入口 |
| P24.2 统一 Diff 2.0 | 完成 | SAF/快照/编辑器缓冲三来源、共享解码、证据筛选、前后变化、扇区筛选、默认脱敏、TXT/HTML/PDF/MD/JSON、旧版兼容 |
| P24.3 统一分析中心 | 完成 | M1 语义、结构、完整性、证据统计、快照趋势、批量分析、脱敏报告共享模型与只读界面；来源可从资料库/编辑器/Diff 打开 |
| P24.4 资料管理联动 | 完成 | 资料库→详情→编辑器/分析、快照→只读/Diff、文件→完整性→报告、草稿恢复→新版本、批量管理→统计→导出 |
| P24.5 全局导航/UI 3.0 | 完成 | 首页工作台/继续工作、统一顶栏/卡片/底栏/状态与确认组件、深浅色/横屏/小屏/1.3×大字体适配与语义/触控优化 |
| P24.6 架构治理/三语 | 完成 | 提取 `EditorPolicies`、`DiffSourceLoader`、`AnalysisCenter`、`AnalysisCenterIntents`、`AnalysisUiText`、`LocalizedContext`、`MctDesign`、`MctStateComponents`；补齐三语且清理遗留中文泄漏 |
| P24.7 数据与稳定性 | 完成 | 草稿原子保存/冲突、后台 I/O 与状态恢复、默认遮蔽/脱敏、v1.4.0→v1.5.0 覆盖升级保持库与快照 |
| P24.8 全量验收 | 完成 | 见第 4–6 节 |
| P24.9 版本收口 | 完成 | 83/1.5.0、README 三语、CHANGELOG、本报告、候选 APK/签名/哈希与证据 |

## 3. 主要实现与架构变化

### 3.1 统一分析中心

- 新增 `library/analysis/AnalysisCenter.kt` 共享只读模型与汇总逻辑，整合格式校验、容量/扇区/块统计、M1 语义证据、异常列表、历史快照趋势、批量任务和报告摘要。
- `library/ui/LibraryAnalysisScreen.kt` / `LibraryAnalysisViewModel.kt` 改为统一只读工作区：当前上下文、来源元信息、空态/错误态、分析结果与报告准备；ViewModel 使用应用级 Context 避免 Activity 泄漏，并持久化关键 UI 状态。
- 新增 `library/ui/AnalysisCenterIntents.kt` 统一资料库、卡片详情、编辑器、Diff 到分析中心的共享导航，减少重复 Intent 与参数漂移。
- 共享 `DiffSourceLoader.decodeSnapshot` 解码快照，遇到不支持的二进制容量明确提示，不再猜测格式；敏感值在界面默认遮蔽，报告只输出脱敏字段。
- 新增 `library/ui/AnalysisUiText.kt` 统一分析状态/证据/健康度/格式等本地化标签；显示规则明确区分已知、未知、未读、变化、单侧与异常，未知不误报为损坏，单侧不误报为变化。

### 3.2 统一专业编辑器

- `editor/ui/ProfessionalEditorScreen.kt` 与 `EditorViewModel.kt`：统一本地文件、资料库草稿、历史快照入口；只读模式隐藏/禁用修改操作并显示只读标识；支持搜索、跳转、结构导航、数据解释、草稿恢复、保存冲突提示与新版本保存。
- 新增 `editor/domain/EditorPolicies.kt` 纯函数，集中有界撤销/重做、只读判定、保存目标和状态规则，便于 JVM 直接测试。
- `EditorSession.kt`、`DataInspector.kt`、`EditorDraftStore.kt` 调整文档/草稿边界、原子落盘、损坏隔离、外部变化检测和编辑状态；`onCleared()` 不在主线程执行磁盘写。
- 新增 `AnalysisCenterIntents.editorBuffer`，编辑器当前缓冲可直接进入 Diff/分析，无需先落盘或重复选文件。
- 旧版 Dump Editor 保留为兼容入口，不删除历史模块；不以破坏旧格式换取新界面。

### 3.3 统一 Diff 2.0

- 新增 `editor/diff/DiffSourceLoader.kt`：MFD 二进制只接受 320/1024/2048/4096 字节容量并复用既有 `LocalFileAnalyzer.binaryDumpLines`；文本 UTF-8 去 BOM；快照加载统一格式判定；非法容量抛出带实际字节数的异常。
- `Diff2ViewModel.kt` / `Diff2Screen.kt`：统一本地 SAF、全部资料库快照（已删卡标注）和编辑器缓冲；异步加载有 generation 防护；扇区筛选重置跳转索引；上一处/下一处基于过滤后的变化序列；敏感值默认遮蔽且不进入报告。
- 报告复用 `ReportCenter`/`ReportRenderer`，支持 TXT（默认）、HTML、PDF、Markdown、JSON，文件名、主题标签与脱敏由共享层负责。
- 导航打通分析中心、只读编辑器和旧版 Diff 兼容入口；旧版 `DiffTool` 未删除。
- `EditorDiffer.kt` 保持既有 `displayRows(onlyDifferences,sectorFilter)` 语义，只修正可空扇区证据筛选，使未知/单侧不被误算为变化。

### 3.4 首页、导航与 UI 3.0

- `ui/main/MainMenuScreen.kt` 与 `Activities/MainMenu.kt`：首页按工作台/继续工作/NFC/文件对比兼容分组；继续工作恢复受保护草稿或最近资料卡；减少重复入口与层级；离线模式下 NFC 入口保持明确降级/禁用语义。
- `ui/theme/MctDesign.kt`、`ui/theme/Theme.kt`：统一 MCT 颜色/间距/圆角/排版 token 与深浅色兼容。
- 新增 `ui/components/MctStateComponents.kt`：统一 Loading/Empty/Error/Success 状态块与无障碍描述；`MctComponents.kt`、`SaveConflictDialog.kt`、`HomeStatusCards.kt` 收敛顶栏/卡片/底部操作区/确认与冲突对话框。
- 资料库、卡片详情、备份/回收站/迁入等屏幕使用统一顶栏/卡片/间距；卡片详情可直接进入编辑器或分析，不再重复选卡/加载。
- 响应式与可访问性：小屏/大字体可滚动内容、横屏宽度约束、语义标签与触控区域按 MCT 规范统一；未以固定像素强行截断关键按钮。
- 应用内切换语言后，`ui/LocalizedContext.kt` 与 ViewModel 的 `localizedContext` 统一按 AppCompat 当前 Locale 解析资源，修复英文/繁体界面残留中文或反向泄漏；`P22Localization.kt` 和资源文件清理失效文案。

### 3.5 资源与国际化

- 新增 `res/values/strings_p24.xml`、`strings_p24_editor.xml` 及对应 `values-zh`、`values-zh-rTW` 三语资源。
- 清理 `strings.xml`/`strings_p23.xml` 等三语中已确认未使用或已被统一组件取代的重复键；未删除仍被引用的历史键。
- `Preferences.kt` 保持应用内语言切换并恢复/重建界面；`MainMenu.kt` 菜单项与分析/编辑器入口共享本地化标签。
- 最终实际模拟器复核：
  - 英文首页与英文分析结果无中文残留（`docs/evidence/p24/ui/debug-en-home.png`、`debug-en-analysis-result.png`）；
  - 简体中文首页/分析结果完整（`debug-zh-home.png`、`debug-zh-analysis-result.png`）；
  - 繁体中文首页/分析结果完整（`debug-zh-tw-home.png`、`debug-zh-tw-analysis-result.png`）；
  - 最终 Release 中文深色、横屏、1.3× 字体实际截图与检查通过（`final-release-dark-home.png`、`final-release-dark-analysis.png`、`final-release-landscape-analysis.png`、`final-release-font130-analysis.png`；1.3× 标签出现预期省略号，关键内容可滚动且未截断操作）。

## 4. 自动化验收

### 4.1 JVM 单元测试

- 执行：`.\gradlew.bat :app:testDebugUnitTest --offline --console=plain`
- 结果：**31 suites / 252 tests，0 failed / 0 errors / 0 skipped**（基线 223，新增 29）。
- 新增测试：
  - `editor/EditorP24PolicyTest.kt`：只读/保存目标、撤销重做边界与状态规则；
  - `editor/diff/DiffSourceLoaderTest.kt`：四容量 MFD、非法容量拒收、文本 BOM、快照格式、脱敏多格式报告；
  - `editor/diff/Diff2NavigationAndReportTest.kt`：来源选择、筛选跳转、脱敏与导航契约；
  - `library/analysis/AnalysisCenterTest.kt`：分析模型汇总、证据区分与报告摘要。
- 证据：`docs/evidence/p24/jvm-lint-final.log`、`jvm-suites.txt`。

### 4.2 Android instrumentation

| 环境 | 测试数 | 结果 | 证据 |
|---|---:|---|---|
| API 36 模拟器 | 91 | 91 passed / 0 failed / 0 skipped | `docs/evidence/p24/api36-final.txt`、`api36-results.xml` |
| API 23（Android 6.0，小屏） | 91 | 91 passed / 0 failed / 0 skipped | `docs/evidence/p24/api23-final.txt`、`api23-results.xml` |

- 新增/扩展 instrumentation 覆盖 UI 组件、分析中心/编辑器/Diff2 入口与导航、三种语言关键标签、旧版兼容入口和状态组件。
- API 23 曾暴露 Diff2 小屏布局/摘要可见性断言失败；已修正布局与测试等待，未删除断言、未放宽功能验收；修复后全量 91/91 通过。

### 4.3 Lint、构建与 Manifest

- `.\gradlew.bat :app:lintDebug --offline --console=plain --rerun-tasks`：**0 errors / 94 warnings**。
  - 分类：PluralsCandidate 65、UseKtx 18、DiscouragedApi 4、TypographyDashes 4、AppBundleLocaleChanges 1、AndroidGradlePluginVersion 1、IconDuplicates 1。
  - 相对 v1.4.0 基线 91 warnings 增加 3 条：`ui/LocalizedContext.kt:24` 的 `AppBundleLocaleChanges`（已用 locale-aware context 显式切换语言，APK 内置全部语言且不使用 Play 语言分包，非阻断）与 `res/values/strings_p24.xml:213-214` 两条 `PluralsCandidate`（单复数语法建议，非功能缺陷）；未新增 error，未添加 suppress 掩盖。
- Debug/Release Manifest：包名 `de.syss.MifareClassicTool`、versionCode 83、versionName 1.5.0、minSdk 21、targetSdk/compileSdk 35；NFC 为可选特性；Debug 专属 HCE 诊断未进入 Release；R8 未启用。
- 证据：`lint-final.txt`、`lint-results-debug.xml`、`debug-build-final.log`、`release-build-final.log`、`artifact-verification.txt`。

## 5. 兼容性、升级与性能

### 5.1 v1.4.0 → v1.5.0 覆盖升级

- 官方 v1.4.0（82）在目标 locale 形成稳定 baseline 后，覆盖安装最终签名 v1.5.0（83，与候选包字节一致）并首次冷启动。
- 主数据库 `card-library.db` SHA-256 `bfaef8fac18709034d1b023086575733ab2f5ba0628478989b5e704180ca2513` 保持不变。
- 快照 dump SHA-256 `0bb962af5d4b58c52799000eee455fc8628f5ae614b791603fc1428e253fbfbe` 保持不变。
- 升级前后逻辑 SQLite dump 均为 3502 bytes、SHA-256 `698a26669d4c4731943ed8dcaff4a4cfeaca7e530a97838443885e7c3c697002`，user_version=2，cards=1/snapshots=1，逐字节逻辑一致。
- `-wal/-shm` 为运行时临时文件，状态变化不表示数据丢失；主库、逻辑 dump 与快照载荷一致。
- 冷启动成功并显示原有中文界面与首次警告；证据：`docs/evidence/p24/upgrade-v1.4.0-to-v1.5.0.txt`、`final-release-launch.png`。

### 5.2 数据稳定性边界

- Room schema 仍为 v2，无破坏性迁移；`.mctbackup` v1 与既有 dump 文本/二进制格式不变。
- 编辑器草稿临时文件+原子替换、损坏隔离、保存冲突提示和源文件外部变化检测保留；历史快照不可变。
- 分析/Diff/报告默认脱敏；测试断言敏感字节、完整 UID/密钥不进入导出报告。
- 取消任务、IO 失败与 lifecycle 清理路径有 JVM 测试；未把静态审查当作设备结果。

### 5.3 性能回归

- API 36 模拟器（软件渲染，Debug instrumentation，合成资料，最终代码代表性运行）：
  - n=100：create+file+SHA+DB 2368 ms，list 43 ms，rename 304 ms，missing scan 22 ms，总计 **2903 ms**；
  - n=500：10055 + 65 + 1042 + 88，总计 **11354 ms**；
  - n=1000：19527 + 112 + 2119 + 187，总计 **22076 ms**；列表前后 PSS 约 235 MB、Java heap 约 8.7→10 MB。
- 分项之和分别为 2737 / 11250 / 21945 ms，与 `total_ms` 的差额分别为 166 / 104 / 131 ms。对照 `LibraryScaleInstrumentedTest.kt:56-98`，`total_ms` 从计时开始覆盖到结束，但分项未计入强制 GC、PSS/heap 采样、断言与时钟/调度间隙；差额不是测量篡改，不外推为新增功能耗时。
- 证据：`docs/evidence/p24/perf-regression.txt`。本轮未做新的 v1.4/v1.5 交替 A/B，故不宣称额外百分比提速；既有 SQL 聚合与条件更新优化保留。
- 以上为模拟器趋势，不是真机或低端设备 SLA。

## 6. 实际界面与兼容性验收

- API 36 最终 Debug：英文/简中/繁中三语首页与分析结果、空态/结果态、大小/换行与状态色正常；应用内切换语言、重启后均保持并即时更新 ViewModel 文本。
- 最终 Release（API 36）：中文首页、深色首页、深色分析结果、横屏分析、1.3× 字体分析均实际启动并截图；无崩溃、无内容遮挡操作按钮、无硬编码中文泄漏到英文/繁体（由最终三语构建复核）。
- API 23 小屏：全量 instrumentation 通过；小屏按钮和列表可滚动，Diff2 摘要/导航正常。
- API 21/29/31/35 等历史环境兼容沿用既有工程配置并保持 minSdk 21；本轮最终全量自动化为 API 36 与 API 23，不将其他版本静态推断冒充实测。
- 实体设备、真实 MIFARE Classic 标签与写卡行为不在本轮验收范围；未采信任何实体设备结果。
- 过程边界说明：一次未显式限定 `ANDROID_SERIAL` 的 connected 任务曾枚举到本机实体设备并显示
  `Starting 0 tests`，未采集到任何实体设备测试结果；此后所有安装、仪器测试与截图操作均显式
  绑定模拟器 `emulator-5554`（API 36）或 `emulator-5556`（API 23）。

## 7. 正式产物与签名校验

| 产物 | 大小 | SHA-256 | 签名 |
|---|---:|---|---|
| `dist/release/MCT-Kotlin-v1.5.0.apk`（正式发布，候选字节复制） | 12,617,878 bytes | `F91280775E666A782BF93C5A800CC07AEB585169D5FA72F2F599F1F9E62AEBE8` | APK v1 + v2 验证通过 |
| `dist/prerelease/v1.5.0-rc1/MCT-Kotlin-v1.5.0-release-candidate.apk`（核验源） | 12,617,878 bytes | `F91280775E666A782BF93C5A800CC07AEB585169D5FA72F2F599F1F9E62AEBE8` | APK v1 + v2 验证通过 |
| `dist/prerelease/v1.5.0-rc1/MCT-Kotlin-v1.5.0-debug.apk` | 19,613,775 bytes | `489C8780C2BAA8E7DE199099ACCDAEA204EC63D0CDEA42614412FF97275E46F8` | v1 + v2 |

- Release 证书：`CN=MCT Kotlin, OU=Open Source Development, O=MCT Kotlin, L=Shenzhen, ST=Guangdong, C=CN`；SHA-256 指纹 `1B:5D:A7:2B:57:85:97:71:A7:51:75:E6:4D:82:54:72:07:5F:C6:01:6A:E6:C1:8F:1B:A5:CE:DE:A4:76:91:04`；与 v1.4.0 正式包签名证书一致。
- 包名/版本：`de.syss.MifareClassicTool` / `83` / `1.5.0` / minSdk 21 / targetSdk 35 / compileSdk 35。
- 根 `SHA256SUMS.txt` 已更新为 v1.5.0 正式附件校验值，并已作为 Release 附件与正式 APK 一并上传；历史 v1.4.0 Release 附件不改动。
- 完整构建、签名、aapt、apksigner 与 Manifest 输出：`docs/evidence/p24/artifact-verification.txt`。

## 8. Git 状态、边界与遗留

- 开发分支：`feature/unified-experience`；基线 `9cbfafa7e6e442b5a9a97ef63698aa2add8f10a8`（master/v1.4.0）。
- 已保留的开发提交：
  1. `660c1b7470761f60143df61ce53a1d4322137790` (`feat(p24): unify editor, diff, analysis and navigation`)：P24 源码、资源、测试、版本号；
  2. `ae2cc2f12fa2d7218b4b2d6eac631fce3d725714` (`docs(p24): record v1.5.0 release candidate evidence`)：README 三语、CHANGELOG、本报告与验收证据；
  3. `70d07a5df5e69c24d02c265735537792867f7e7a` (`merge: release MCT Kotlin v1.5.0 unified experience`)：`--no-ff` 合并 `feature/unified-experience` 至 `master`。
- 合并后 `HEAD:Mifare Classic Tool/app` 的 tree 为 `de9becc3258e27c9caf8929ad4ca71386ee30a95`，与候选构建所对应的 `660c1b7` 应用源码、资源和构建配置树一致。
- 清理后仅保留源码、正式文档和 `docs/evidence/p24/` 证据；不含临时 `.p24-*` 目录/日志、误装调试 APK、崩溃回放日志或过程性截图。
- 遗留/不纳入：
  - 实体 NFC/写卡与真实硬件兼容需后续在授权实体设备上验收；
  - 旧版 Dump Editor/DiffTool 保留兼容入口，个别历史功能未完全等价，未盲目删除；
  - 正式发布已按 P24.1 授权执行；发布后仅更新本报告，不移动已经发布的 Tag；
  - 不提前开展 v2.0.0；不新增应用锁/数据库静态加密/安全中心；不修改 NFC 核心或写卡状态机。

## 9. 正式发布与发布后回验

- **发布页**：<https://github.com/ljj13/MCT-Kotlin-Rebuild/releases/tag/v1.5.0>；GitHub Release id `487444487`，标题 `MCT Kotlin v1.5.0（4.3.1）— Unified Experience`，`isDraft=false`、`isPrerelease=false`，已被 `releases/latest` 返回（Latest 正式稳定版）。
- **Git 发布目标**：annotated Tag `v1.5.0` 对象 `a0fbd0c0d411ead68a872cac30e323626508347c`，`target commit` 为 `f28df76ee5d641bb17f32e1e59143bd87f6dad1c`；远程 `refs/heads/master` 与远程 `refs/tags/v1.5.0` 均指向该发布提交。
- **Release 附件（API 元数据）**：
  - `MCT-Kotlin-v1.5.0.apk`：12,617,878 bytes，digest `sha256:f91280775e666a782bf93c5a800cc07aeb585169d5fa72f2f599f1f9e62aebe8`；
  - `SHA256SUMS.txt`：444 bytes，digest `sha256:2478a226b9519968f40760a6af1e588661497e8b73c0ab193e764beed9d43026`。
- **从 GitHub 重新下载回验**：APK 实际 SHA-256 `F91280775E666A782BF93C5A800CC07AEB585169D5FA72F2F599F1F9E62AEBE8`、大小 12,617,878 bytes；校验清单内容与仓库根文件及 APK 匹配；`apksigner` v1/v2 通过、单签名者证书 DN/指纹与 v1.4.0 正式包一致；`aapt2` 包名 `de.syss.MifareClassicTool`、versionCode 83、versionName 1.5.0、minSdk 21、targetSdk 35、compileSdk 35。
- **历史正式版本未变**：v1.4.0 Release id 仍为 `486580790`、tag 对象仍为 `730022a85eecb27b6349d409634e24a53e9c1e52`、目标提交仍为 `da91322608ab425ec9a8b6f55f9fb7f4a269e663`；附件 `MCT-Kotlin-v1.4.0.apk` 仍为 12,410,634 bytes / `sha256:536690df19f52e963131ccd338ee08168b8024153981ae8f6d1084f95d322afb`，`SHA256SUMS.txt` 仍为 227 bytes / `sha256:cd021e43cae1041610756d5c8aeba132315fb53513b808a1a64960df72b5b9fb`。
- **发布后仓库边界**：Tag 未移动，发布附件未重写；发布后唯一版本化变更是更新本 `TASK_REPORT.md` 的最终状态与本回验记录。
