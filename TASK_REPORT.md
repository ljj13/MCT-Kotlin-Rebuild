# MCT Kotlin v1.4.0（4.3.1）— Compatibility & Performance 报告

> 最终状态：**V1_4_0_RELEASE_CANDIDATE**
>
> 候选版本：`versionName=1.4.0`，`versionCode=82`
>
> 分支：`feature/compatibility-performance`（派生于 v1.3.0 `0e17169`）
>
> 本报告是 P23 唯一维护的任务报告。未合并 `master`、未推送、未创建 Tag、未发布 GitHub Release。

## 1. 结论摘要

本轮完成了全项目审计、真实缺陷修复、资料库热点优化、编辑器退出写盘治理、核心专业界面与报告正文三语资源化、Manifest 兼容性收紧、Android API 21/23/29/31/35/36 运行检查、启动/内存/列表规模复测、全量自动化回归与本地无签名候选构建。

**最终验收结果**：最终源码树 JVM **27 suites / 222 tests 全通过**；最终 Debug APK 在 API 36 上 **86/86 instrumentation 全通过**；Lint **0 errors / 91 warnings**（v1.3.0 为 158，本轮峰值 171，最终净减少 67）；Debug 与 API 35、API 36 运行验证通过；资料库 n=100/500/1000 A/B、API 35 启动与内存、API 36 启动对照均已留真实数据。

**交付状态**：独立 Debug APK 与无签名 Release 候选已生成并核对 SHA-256。当前环境缺少正式签名凭据，按任务边界保持候选状态；正式生产签名、正式渠道安装包升级与发布由用户 Windows 11 本地签名环境完成。低版本运行矩阵只代表已列出的 AVD/操作，不等同真机或全部功能逐项实机验收。

## 2. P23 阶段完成情况

| 阶段 | 状态 | 说明 |
| --- | --- | --- |
| P23.0 深度审计 | 完成 | 审查源码、Gradle、资源、Manifest、测试、Lint、依赖与历史 R8 风险 |
| P23.1 专业工具统一 | 局部完成 | 共享草稿存储重构、格式/生命周期缺陷修复；未重写稳定旧工具，保留历史兼容入口 |
| P23.2 UI 与生命周期 | 完成必要治理 | 去 Activity Context 长持有、草稿原子写与重建恢复、PendingIntent 安全构造；未做全应用视觉重写 |
| P23.3 国际化 | 核心范围完成 | 新增 288 键 × 3 语言，报告正文三语；默认英文误置中文修正；旧页面/领域提示仍可能残余，不为追求数量强行机翻 |
| P23.4 性能 | 实测并针对性优化 | 库规模 A/B 有收益；启动在模拟器波动内基本持平，未宣称显著提速；PSS/帧耗时数据已记录并注明限制 |
| P23.5 Android 兼容性 | 完成代表性矩阵 | API 21/23/29/31/35/36 启动与指定路径实测，见第 6 节；API 23 的 4 项旧 Compose 断言失败不隐瞒 |
| P23.6 依赖、Lint、R8 | 清理完成评估 | Lint 91 warnings，无 suppress/降级；删除确认未引用资源；依赖未盲目升版；R8 保持 DEFERRED |
| P23.7 数据完整性 | 完成回归与可控故障注入 | 草稿中断写保留旧版本、损坏草稿跳过、源文件外改/缺失、过期清理；投影/条件更新/升级数据保留测试 |
| P23.8 全量回归 | 完成 | 最终 JVM 222、API 36 instrumentation 86、Lint、Debug/Release、Manifest、API 矩阵、性能/内存复测 |
| P23.9 候选收口 | 完成候选收口 | `1.4.0/82`、文档、候选 APK、SHA-256、本地提交；正式签名与发布待用户环境完成 |

## 3. 主要修复与工程治理

### 3.1 正确性、数据与生命周期

- `EditorViewModel.onCleared()` 草稿写盘移出主线程：新增/收敛 `EditorDraftStore`，草稿使用临时文件 + 原子替换；失败时保留上一个有效草稿。新增 `EditorDraftStoreTest` 5 项覆盖：完整保存加载、原子替换中断保留旧草稿、损坏草稿跳过不影响有效草稿、过期清理范围、源文件外部修改/缺失检测。
- 批量重命名改为 `CardDao.renameActive` 单条条件 SQL 更新，只改名称与时间，避免读整卡写回覆盖并发修改；返回影响行数判定成功/跳过/失败。
- 资料库列表改 SQL 聚合投影 `ActiveCardListProjection` / `TrashCardAggregate`，避免加载全部历史快照到 Kotlin；当前快照按 `cur_` 前缀连接。
- 完整性扫描复用规范化根路径，保持路径逃逸拒绝语义；SHA-256 十六进制编码避免逐字节 `String.format` 分配。
- ViewModel/Repository 不长期持有 Activity Context；`SimpleDateFormat` 改为按当前 Locale 每次构造。
- `MainMenu.kt` 启用可由系统调用入口的 PendingIntent 使用 `IntentCompat` 显式可变性/安全构造，消除 `UnsafeIntentLaunch` 风险。
- `Common.kt` 与资源键修正：约 50 个默认 `values/strings.xml` 中误为中文的英文默认值已更正，保证 en-US 真正英文。

### 3.2 兼容性、资源与文档

- `AndroidManifest.xml`：NFC 非强制；移除 alias 无效 launchMode；声明 `dataExtractionRules` 与 `fullBackupContent=false`，保持 `allowBackup=false`；API 36 导出组件清单审计。HCE 诊断仅 Debug。
- 删除经 Lint 与引用审计确认未使用的 drawable（`ic_delete`、`random.png`、`tools.png`、`warning.png` 的各密度变体等），保留被 `AboutDialog` 动态引用的图标；未 suppress。
- `values/strings_p23*.xml`：新增 **288 键 × 3 语言 = 864 条**，覆盖资料库详情/备份/回收站/迁入/比对、编辑器、Diff 2.0、HCE 诊断。
- `ReportCenter.kt` + `ReportStrings.kt`：脱敏报告标题、章节、字段、表头、占位符、免责声明与 HTML/Markdown 按 Locale 输出三语。
- `EditorDraftStoreTest` 的故障注入为可控文件系统层，不破坏任何用户数据；未进行存储写满/掉电整机注入，不冒充实机通过。

### 3.3 未纳入的范围

未统一新旧 DumpEditor/Professional Editor、DiffTool/Diff 2.0、M1 Diagnostics/分析报告中心共享模块；未引入全应用 Loading/Empty/Error 组件库；未进行全应用 UI 重写或 NFC 核心改动。

## 4. 自动化验收

### 4.1 JVM

最终命令：`gradlew.bat :app:testDebugUnitTest`（目录 `Mifare Classic Tool`）。最终结果 **27 suites / 222 tests / 0 failures / 0 errors / 0 skipped**。包含新增 `EditorDraftStoreTest` 5 项与既有备份/加密/格式/资料库/报告本地化测试；所有既有测试保留。

### 4.2 Android instrumentation（最终重建 APK）

环境：AVD `test36`，Android 16 / API 36。安装最终 `app-debug.apk` 与 `app-debug-androidTest.apk` 后执行：

`adb -s emulator-5554 shell am instrument -w -r -e package de.syss.MifareClassicTool de.syss.MifareClassicTool.debug.test/androidx.test.runner.AndroidJUnitRunner`

结果：**OK (86 tests)**，Time 135.393 s。覆盖资料库 Repository/规模/P22 工作台/编辑器/Diff 2.0/Inspector；未删测试。API 矩阵结果见第 6 节。

### 4.3 Lint

最终 `lintDebug`：**0 errors / 91 warnings**。相对 v1.3.0 的 158 warnings 净减少 67。剩余类别：

- `PluralsCandidate` 63：语言资源复数结构建议，非阻断；`UseKtx` 18：API 建议。
- `DiscouragedApi` 4：`AccessConditionScreen.kt:79`、`TagInfoTool.kt:227/231/236` 的 `getIdentifier` 历史动态资源，直接替换与 R8 仍有兼容风险。
- `TypographyDashes` 4、`AndroidGradlePluginVersion` 1、`IconDuplicates` 1。`UnusedResources` 已清零。

## 5. 性能数据（实测与限制）

### 5.1 资料库规模 A/B（v1.3.0 baseline vs v1.4.0）

同一 API 36 软件渲染模拟器、Debug instrumentation、合成资料库；baseline 为 `0e17169` 临时 worktree 重建 APK；各 3 轮交替。中位数 [范围] ms：

| 规模 | 实现 | 创建+文件+哈希+DB | 列表 | 重命名 | 缺失扫描 | 合计 |
| ---: | --- | ---: | ---: | ---: | ---: | ---: |
| 100 | baseline | 4699 [3020–4928] | 212 [132–224] | 795 [457–855] | 31 [15–44] | 5738 [3624–6054] |
| 100 | optimized | 3755 [3028–4498] | 390 [247–486] | 522 [323–607] | 24 [12–27] | 4693 [3610–5620] |
| 500 | baseline | 19175 [19162–19945] | 71 [67–86] | 3456 [3177–3475] | 161 [153–202] | 22901 [22563–23667] |
| 500 | optimized | 15457 [11426–18440] | 63 [51–111] | 2427 [1480–2607] | 78 [70–85] | 18025 [13029–21244] |
| 1000 | baseline | 37496 [31616–37515] | 116 [104–155] | 6241 [5321–6397] | 166 [147–336] | 44040 [37207–44364] |
| 1000 | optimized | 29168 [20459–37389] | 117 [68–144] | 4962 [2911–5020] | 98 [91–201] | 34366 [23536–42728] |

中位变化：n=100 合计 -18.2%、重命名 -34.3%；n=500 合计 -21.3%、重命名 -29.8%、缺失扫描 -51.6%；n=1000 合计 -22.0%、重命名 -20.5%、缺失扫描 -41.0%。列表读取绝对值小且噪声大（n=100 显示回退），不宣称列表/创建单项稳定提升；数据仅代表 Debug 模拟器趋势。

### 5.2 启动性能（API 35 同环境对照）

`am start -W TotalTime` 各 5 轮，单位 ms；v1.3.0 为正式 Release，v1.4.0 为同源码本地 debug key 签名的性能基准副本（仅测量，不是发布签名）。

| 类型 | v1.3.0 中位数 [范围] | v1.4.0 中位数 [范围] | 变化 |
| --- | --- | --- | --- |
| 冷启动 | 1232 [1215–1279] | 1196 [1192–1244] | -36 ms / -2.9% |
| 热启动 | 90 [84–103] | 83 [81–92] | -7 ms / -7.8% |
| 温启动 | 1206 [1191–1314] | 1185 [1176–1198] | -21 ms / -1.7% |

差异在模拟器波动内，结论为**未退化/基本持平**，不宣称显著提速。已定位 MainMenu 启动同步 `initFolders()`/`copyStdKeysFiles()` 成本，但首次启动依赖其就绪，本轮未冒险改启动流程。

### 5.3 内存、UI 与内存规模

- API 35 Debug 资料库 100/500/1000 条，列表前后 PSS 约 109–114 MB；Java heap after list 为 3.6/3.4/4.3 MB，与 v1.3.0 同协议基线 3.6/3.5/4.1 MB 接近，波动范围内。PSS 为 instrumentation 进程总值，不能归因于页面；结论是有界扩展、未见无界增长，不宣称显著降低。
- Home/Resume 5 轮 API 35：PSS 约 42.5 → 44.2 MB，前三轮上升约 1.5 MB 后稳定，未持续增长；仅 MainMenu 进程指标，不等同全页面泄漏验收。API 36 最终规模测试 heap after list 7.9/8.5/9.2 MB，受 instrumentation 基线影响，记录不作跨 API 直接比较。
- API 35 合成滑动 `gfxinfo`：17 frames、janky 6 (35.29%)、p50 18 ms / p90 133 ms / p95 150 ms / p99 150 ms。软件渲染模拟器低帧数，仅留基线，不宣称 UI 帧优化。
- 未做 Compose 重组计数、Diff 2.0 大文件渲染、长列表跨版本逐帧对比、大文件峰值内存/Heap Dump/导出释放仪器化；不把代码分配减少冒充内存/帧率实测收益。

## 6. Android 兼容性与数据兼容性

运行时矩阵（合成数据，emu 无实体 NFC）：

| API / AVD | 实测 | 结果 |
| --- | --- | --- |
| 21 Android 5 | Library 启动/渲染 | 通过（截图 `docs/screenshots/p231-api21-library.png`；窄屏标题略截断，可接受） |
| 23 Android 6 | 启动、SAF 文件选择、全量 instrumentation | 启动/SAF 通过；86 项中 82 通过，4 项旧 Compose 显示断言失败；EditorSmoke + LibraryRepository 11/11 |
| 29 Android 10 | 启动、资料库/编辑器等核心 subset | 11/11 通过；备份/报告/SAF 等子路径见后续矩阵仅为代表覆盖 |
| 31 Android 12 | 同上 | 11/11 通过 |
| 35 Android 15 | 同上 + Release benchmark 启动、内存、滑动、规模测试 | 11/11；性能数据见第 5 节 |
| 36 Android 16 | 最终 Debug 全量回归 | 86/86 通过；启动/规模数据通过 |

API 23 四项失败为 `DiffToolComposeTest.testDiffToolWithDumpsAndToggle:126`、`MainMenuComposeTest.testToolsDialogOpensAndCloses:103`、`MainMenuComposeTest.testAllMainMenuEntriesDisplayed:59`、`WriteTagComposeTest.testModeSwitchRevealsOnlyTargetContent:58`，属旧 Compose 显示断言在旧系统环境差异，非数据/崩溃缺陷，未标记为全通过。API 29/31 的完整 86 项未跑，不宣称全功能通过；无 API 25–28、30、32–34 实测，标为未覆盖，不伪造结论。

- 构建：`compileSdk=35`、`targetSdk=35`、`minSdk=21`；APK native-code `arm64-v8a / armeabi-v7a / x86 / x86_64`；未提升 minSdk/targetSdk。
- Release 清单：包名 `de.syss.MifareClassicTool`；权限仅 `android.permission.NFC` 与 AndroidX `DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`；ProfileInstallReceiver 为 AndroidX 导出项；HCE 诊断仅 Debug。
- 覆盖升级：同 debug key，v1.3.0 (81) → v1.4.0 (82) 保留合成资料库；升级前后 `card-library.db` SHA-256 与快照文件 SHA-256 一致，列表 `demo-1k / 1 card / 1 snapshot`。正式签名渠道升级仍需用户签名环境验收，**UNTESTED in this environment**。
- 备份：Archive round-trip、路径穿越/绝对路径/重复拒绝、损坏 manifest、PBKDF2 向量、加密/错误密码/篡改/垃圾输入 JVM 测试通过；未做跨版本设备端加密备份恢复实演，标为部分验证。

## 7. 发布候选与校验

目录：`dist/prerelease/v1.4.0-rc1/`

| 产物 | 大小 (bytes) | SHA-256 | 签名 |
| --- | ---: | --- | --- |
| `MCT-Kotlin-v1.4.0-debug.apk` | 19,376,312 | `4b359be8ecb1159b92696e7be594713b1cbad73a50e2fcadcec67ca9fc5d4eb0` | Android Debug |
| `MCT-Kotlin-v1.4.0-release-unsigned.apk` | 12,310,268 | `6707b457c7d68a81ae312012bbb838a96755d1a7b1a39b309b529bafafb59d5c` | **未签名** |

- Debug：`de.syss.MifareClassicTool.debug`，1.4.0/82，apksigner 校验通过，证书 SHA-256 `404ed14700fcba044f43e0b561fb5f0b54960a925b38d2dfb802a8506b1e5772`。
- Release：`de.syss.MifareClassicTool`，1.4.0/82，compile/target 35；`apksigner verify`：`DOES NOT VERIFY / Missing META-INF/MANIFEST.MF`，符合无签名门禁。
- 本地候选使用既有安全开关 `MCT_ALLOW_UNSIGNED_RELEASE=true` 构建，仅用于未签名 RC；未读取/打印/复制签名凭据。目录 `SHA256SUMS.txt` 与最终产物匹配。
- 正式签名交接：用户 Windows 11 本地环境使用现有 DPAPI + Gradle 自动签名流水线，在最终源码提交重新构建 `MCT-Kotlin-v1.4.0.apk`，校验证书与历史一致；本轮未合并 master/未推送/未建 v1.4 Tag/未发布 Release，未修改历史附件。

## 8. R8、遗留项与边界

- R8 保持 `minifyEnabled=false`、`shrinkResources=false`，**DEFERRED**：`getIdentifier` 动态资源仍存在于 `AccessConditionScreen.kt:79`、`TagInfoTool.kt:227/231/236`，历史 `shrinkResources` 曾误删 `ac_sector_trailer_*`；本轮没有以牺牲兼容性换取体积冒险，未宣称 R8 验证通过。
- 依赖未做无验证大版本升级或激进删除；保留历史兼容入口；重复依赖审计有记录但未以删依赖充当成果。
- 未完成：正式签名 APK/证书比对/正式渠道升级；全应用旧页面文案与 PDF 固定元信息/页脚本地化残余；无障碍焦点/触控全量系统验收；API 未列出版本；完整 UI 帧率/Compose 重组/Diff/大文件导出内存矩阵；存储写满/掉电/进程强杀的全链路实机注入。以上均为已知遗留，不阻断当前本地 RELEASE_CANDIDATE，但不能冒称完成。
- 最终源码提交见后续 Git 记录；工作分支 `feature/compatibility-performance`，基线提交 `8c77747`，本轮补全提交在其后。
