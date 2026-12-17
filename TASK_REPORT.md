# MCT Kotlin v1.3.0（4.3.1）正式发布报告

> 最终状态：**V1_3_0_RELEASED**
>
> 发布标题：MCT Kotlin v1.3.0（4.3.1）— File Management & Analytics
>
> 发布类型：正式稳定版 Latest · Tag `v1.3.0` · GitHub Release：<https://github.com/ljj13/MCT-Kotlin-Rebuild/releases/tag/v1.3.0>
>
> 基线：`master` / v1.2.0（`b7677f8`）；P22 功能分支：`feature/file-management-analytics`；最终应用代码合并提交：`eceb5c8`（merge P22.1 final review）。

## 1. 发布前最终审查与修复

审查聚焦 P22 新增的文件管理、批量任务、分析报告工作台，仅修复真实缺陷与测试稳定性，不新增功能、不改 NFC 核心。

| 项目 | 处理结果 |
| --- | --- |
| 新增界面本地化 | 新增 `library/ui/P22Localization.kt`，为资料库列表 / 批量对话框 / 分析报告工作台提供资源解析；`values/strings.xml`、`values-zh/strings.xml`、`values-zh-rTW/strings.xml` 各补齐 380 行 P22 文案；5 个新增 UI/ViewModel 文件审查后无残留用户可见中文字面量 |
| 批量标签写入一致性 | `LibraryRepository` 将 `cards.updateMetadata(...)` 移入与 `crossRefs.deleteForCard/insert` 相同的 Room `db.withTransaction`，元数据与标签关联原子提交 |
| 大字体 / 小屏顶栏可读性 | P22 工具栏、筛选与对话框改为可换行或可滚动布局，避免硬编码尺寸；资源化文案支持英文较长文本 |
| 分析导出 | 保持一次性导出请求消费、取消 / 失败清理与脱敏；报告格式渲染、PDF 换行与 ZIP 导出由 JVM 测试覆盖 |
| 脆弱 UI 测试 | `MainMenuComposeTest` 对首屏外页脚使用 `performScrollTo()`；`PreferencesComposeTest` 改用语义 `OnClick` 动作避免模拟器触摸注入抖动；`LibraryP22WorkspaceTest` 通过 `ApplicationProvider` 按当前资源 locale 取文案，不再硬编码中文 |

已保留 P22 候选中已验证的正确性修复：LAZY 启动与 Job 身份保护、协作式取消保留完成项、批量选择只清 `succeededIds`、导入审阅锁定、未知标签 REMOVE 不创建标签、二进制 `.mfd` 精确块映射、PDF API 21 兼容、临时文件清理等。

### 本地化范围说明

新增 P22 文件管理 / 批量 / 分析报告界面的简体中文、繁体中文、英文资源已补齐，并在模拟器实测 `en-US`、`zh-CN`、`zh-TW` 切换。更早版本已有的资料库详情、备份、回收站页面及离线报告正文的既有中文文案不在本轮 P22.1 新界面范围内扩大重构，保持原有行为。最终发布包不宣称旧界面全部完成三语。

## 2. 最终验收结果

### 2.1 JVM 单元测试

- 最新命令：`gradlew testDebugUnitTest lintDebug`（`Mifare Classic Tool` 目录）
- 结果：**25 suites / 214 tests / 0 failures / 0 errors / 0 skipped**。
- 覆盖：文件管理策略、批量导入准入与重复、二进制镜像转换与 Diff、单文件 / 批量本地分析、统一报告脱敏投影、HTML / Markdown / JSON / PDF、ZIP 导出、备份、编辑器与资料库回归。

### 2.2 Android instrumentation（最终源码）

- 设备：仅 Android 16 模拟器 AVD `test36`（`emulator-5554`）；未触碰实体设备。
- 命令：`gradlew connectedDebugAndroidTest`
- 结果：**84 / 84 通过，0 failures，0 errors，0 skipped**，`BUILD SUCCESSFUL in 4m 41s`。
- 日志：`p221-final-instrumentation.log`；结果 XML `Mifare Classic Tool/app/build/outputs/androidTest-results/connected/debug/TEST-test36(AVD) - 16-_app-.xml`。
- 包含：批量任务取消 / 失败 / 重试与资料库回归、标签、P22 工作台、规模基准。
- 定向稳定性回归：`PreferencesComposeTest`、`MainMenuComposeTest`、`LibraryP22WorkspaceTest` 共 **7 / 7 通过**，日志 `p221-targeted-instrumentation.log`。

### 2.3 Lint

- `lintDebug`：**0 errors，158 warnings**（全部为非阻断 Warning）。
- 报告：`Mifare Classic Tool/app/build/reports/lint-results-debug.html`。

### 2.4 最终规模性能基准

最终完整 instrumentation 运行中的 `LibraryScaleInstrumentedTest.libraryScale_100_500_1000` 已通过；环境为 Android 16 软件渲染模拟器，内存 Room + 应用私有真实文件系统，Debug instrumentation。每组依次：创建资料卡并写 1K 文本 dump / SHA-256 / DB → `observeItems().first()` → 批量重命名全部 → 缺失文件扫描。数据为最终代码单轮观察值，用于趋势与回归，不等同于低端真机 SLA。

| 规模 | 创建 + 文件/哈希/DB (ms) | 列表读取 (ms) | 批量重命名全部 (ms) | 缺失扫描 (ms) | 合计 (ms) |
| ---: | ---: | ---: | ---: | ---: | ---: |
| 100 | 2,370 | 33 | 401 | 13 | 2,817 |
| 500 | 11,004 | 38 | 1,818 | 66 | 12,926 |
| 1000 | 20,740 | 62 | 3,558 | 124 | 24,484 |

结果随规模近线性增长；1000 条创建均值约 20.7 ms/条，全部重命名 3.56 s，缺失扫描 124 ms。原始 logcat 标签 `P22_PERF`。

### 2.5 模拟器 UI / 操作路径验收（合成数据，Debug 与最终 Release）

- 语言：`en-US`、`zh-CN`、`zh-TW` 实测新增资料库顶栏、搜索筛选、空态与统计；截图 `docs/screenshots/p221-en-library.png`、`p221-zh-tw-library.png`、`p221-dark-zh-library.png`。
- 主题：深色模式下列表背景、文字、按钮与对话框对比正常；恢复浅色验证。
- 大字体（1.3×）与横屏：工具栏 / 筛选横向可滚动，空态文案换行，不遮挡 FAB 与系统导航；截图 `p221-large-font-library.png`、`p221-landscape-library.png`。
- SAF 多文件选择器：通过系统 DocumentsUI 选中合成 `demo-1k.dump`；导入审阅显示格式、大小、SHA-256 前缀与可保存状态；确认后提示「成功保存 1 项」，资料库显示 1 条资料 / 1 快照 / 1 版本；截图 `p221-saf-picker.png`、`p221-batch-review.png`、`p221-library-imported.png`。
- 分析与报告：从资料库菜单进入「专业分析与报告中心」，四个页签渲染正常；对合成 dump 生成单文件只读分析与脱敏报告预览，不显示原始凭据 / 密钥 / 完整 UID；截图 `p221-analysis.png`、`p221-report-preview.png`。
- 自动化覆盖其余导出格式、ZIP 清理、取消 / 失败回滚、回收站恢复、重复执行与数据一致性（JVM + instrumentation 84 项）。
- 最终正式 APK 使用 `adb install -r dist/release/MCT-Kotlin-v1.3.0.apk` 覆盖安装成功，启动资料库显示英文资源、版本 1.3.0 / 81；无崩溃。

## 3. 数据兼容与回归边界

- Room 数据库版本仍为 2，`MIGRATION_1_2` 保留；`.mctbackup` 格式版本仍为 1；未修改 NFC 核心逻辑。
- 批量失败 / 取消仅清实际成功 ID；导入审阅防重复点击；报告默认脱敏；未知 / 未读不被当成零值或损坏。
- 模拟器覆盖安装验证最终 Release APK 可正常启动；P22 候选阶段已执行 v1.2.0 覆盖升级兼容实测，本轮未变更数据库 / 备份格式。

## 4. 正式签名与产物审计

- 构建：在 `master` 上执行现有自动签名流水线 `.\build_all.ps1 -Target Release`，日志 `p221-release-build.log`；自动验证官方证书指纹通过。
- 产物：`dist/release/MCT-Kotlin-v1.3.0.apk`，**12,327,898 字节**，SHA-256 `702E2E6C18E3B329399A2F3C5CE1B70EF1BEF2783C26C2940B436A81348CC1CB`。
- 签名：`apksigner verify` 通过，V1 true / V2 true / V3 false；单签名者；证书 DN `CN=MCT Kotlin, OU=Open Source Development, O=MCT Kotlin, L=Shenzhen, ST=Guangdong, C=CN`；证书 SHA-256 `1B5DA72B57859771A75175E64D825472075FC6016AE6C18F1BA5CEDEA4769104`，与历史正式版一致。
- `aapt2 dump badging`：package `de.syss.MifareClassicTool`，versionCode `81`，versionName `1.3.0`，minSdk 21，targetSdk 35，compileSdk 35。
- 权限仅 `android.permission.NFC` 与应用内部 `DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`；无网络权限。
- 清单审计：`debuggable=true` 不存在；`DiagApduService` / `DiagNfcFService` / `HceDiagActivity` 计数 0；Activity 32 个、Service 2 个。
- 校验文件：`dist/release/SHA256SUMS.txt` 与根目录 `SHA256SUMS.txt` 均已更新为最终 APK 哈希；根文件为本次提交中唯一校验基线变更。
- 签名密码与凭据未写入报告、日志或仓库。

## 5. Git 与发布

- 分支 `feature/file-management-analytics` 已通过 `--no-ff` 合并至 `master`（合并提交 `eceb5c8`）；P22 原有提交历史保留。
- 最终发布文档提交位于 `master`，annotated Tag `v1.3.0` 指向该最终提交；`master` 与 tag 推送至 `origin`。
- GitHub Release：`MCT Kotlin v1.3.0（4.3.1）— File Management & Analytics`，正式稳定版 Latest；assets：`MCT-Kotlin-v1.3.0.apk`、`SHA256SUMS.txt`。
- 发布后从 GitHub Release 重新下载两个 assets，复核 SHA-256、文件大小、包名、versionCode / versionName 及签名证书与本地一致；详情见最终交付记录 / Release 页面。
- 未修改任何历史正式 Tag 或 Release 附件；未开发应用锁、静态加密、安全中心或 v1.4.0。

## 6. 最终结论

审查、修复、三语资源补齐、全量自动化、模拟器合成数据验收、正式签名构建、清单审计及 GitHub Release 发布全部完成。最终目标 **V1_3_0_RELEASED** 已达成。
