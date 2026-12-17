# MCT Kotlin v1.4.0（4.3.1）— Compatibility & Performance 正式发布报告

> 发布状态：**V1_4_0_RELEASED**（正式发布完成；发布后仅更新本报告记录正式结果与下载回验证据）
>
> 正式版本：`versionName=1.4.0`，`versionCode=82`，Tag `v1.4.0`
>
> 源码：`feature/compatibility-performance`（派生于 v1.3.0 `0e17169`，最终源码提交 `a8fcfd5`），已以 `--no-ff` 合并至 `master`（合并提交 `1012c3f`），发布文档提交 `da91322`，annotated Tag `v1.4.0` 指向 `da91322`
>
> 本报告是 P23 唯一维护的任务报告。正式发布页：<https://github.com/ljj13/MCT-Kotlin-Rebuild/releases/tag/v1.4.0>（Latest 稳定版）。`master`、Tag 与 GitHub Release 已发布，附件已从 GitHub 重下载并完成哈希、签名证书与版本一致性回验。

## 1. 结论摘要

本轮完成了全项目审计、真实缺陷修复、资料库热点优化、编辑器退出写盘治理、核心专业界面与报告正文三语资源化、Manifest 兼容性收紧、Android API 21/23/29/31/35/36 运行检查、启动/内存/列表规模复测、全量自动化回归，以及基于现有 DPAPI + Gradle 流水线的正式签名构建。

**最终验收结果**：最终源码树 JVM **27 suites / 223 tests 全通过**；API 36 **86/86 instrumentation 全通过**；API 23 在基线对照后修复测试视口与 KeyMap 小屏布局问题，修复提交上全量 **86/86 通过**，最终提交 API 23 定向回归 **9/9 通过**；Lint **0 errors / 91 warnings**（v1.3.0 为 158，本轮峰值 171，最终净减少 67）；正式签名 APK 校验通过且证书与 v1.3.0 一致；v1.3.0→正式 v1.4.0 渠道覆盖升级、v1.3 加密备份→v1.4 恢复、v1.4 加密备份 round-trip、编辑器强制停止后的草稿恢复均已实测通过。R8 保持 DEFERRED。

**交付状态（正式发布完成，V1_4_0_RELEASED）**：已产出并发布正式签名 `dist/release/MCT-Kotlin-v1.4.0.apk` 与 `dist/release/SHA256SUMS.txt`；完整开发成果（含验收证据和就绪报告）已通过保留历史的 `--no-ff` 合并提交 `1012c3fa1a0736e77d7b731d9c9e2ec110b505d0` 进入 `master`。已核对最终源码及构建配置自签名构建后未变化，因此直接复用已验收的签名产物，不重复签名。README、CHANGELOG、根 `SHA256SUMS.txt` 与发布报告已同步为正式发布状态；annotated Tag `v1.4.0` 与 `master` 已推送，GitHub Release（id `486580790`）已作为 Latest 正式稳定版发布，两份附件已从 GitHub 重下载并核验通过，证据见第 7.1 节。正式发布后不再改动应用、构建、文档或附件，仅更新本报告记录结果并推送。本地签名校验使用既有生产证书且未读取/打印/复制凭据；低版本运行矩阵只代表已列出的 AVD/操作，不等同真机全部 NFC/写卡路径验收。

## 2. P23 阶段完成情况

| 阶段 | 状态 | 说明 |
| --- | --- | --- |
| P23.0 深度审计 | 完成 | 审查源码、Gradle、资源、Manifest、测试、Lint、依赖与历史 R8 风险 |
| P23.1 专业工具统一 | 局部完成 | 共享草稿存储重构、格式/生命周期缺陷修复；未重写稳定旧工具，保留历史兼容入口 |
| P23.2 UI 与生命周期 | 完成必要治理 | 去 Activity Context 长持有、草稿原子写与重建恢复、PendingIntent 安全构造；未做全应用视觉重写 |
| P23.3 国际化 | 核心范围完成 | 新增 288 键 × 3 语言，报告正文三语；默认英文误置中文修正；旧页面/领域提示仍可能残余，不为追求数量强行机翻 |
| P23.4 性能 | 实测并针对性优化 | 库规模 A/B 有收益；启动在模拟器波动内基本持平，未宣称显著提速；PSS/帧耗时数据已记录并注明限制 |
| P23.5 Android 兼容性 | 完成代表性矩阵 | API 21/23/29/31/35/36 启动与指定路径实测；API 23 四项旧 Compose 显示断言已用 v1.3/v1.4 同环境基线定位并修复，KeyMap 小屏布局真实缺陷已修，见第 6 节 |
| P23.6 依赖、Lint、R8 | 清理完成评估 | Lint 91 warnings，无 suppress/降级；删除确认未引用资源；依赖未盲目升版；R8 保持 DEFERRED |
| P23.7 数据完整性 | 完成回归与设备端实演 | 含草稿强制停止恢复、加密备份创建/恢复、v1.3 备份→v1.4 恢复、正式签名渠道覆盖升级；另有写出失败/取消、损坏输入、升级事务测试 |
| P23.8 全量回归 | 完成 | 最终 JVM 223、API 36 instrumentation 86、API 23 全量 86（修复提交）及最终定向 9、Lint、Manifest、性能/内存复测 |
| P23.9 发布收口 | 完成至 RELEASE_READY | `1.4.0/82`、正式签名 APK、证书与哈希核验、正式渠道升级验证；随后在获得授权后进入正式发布执行 |
| P23.10 正式发布 | 完成 | 已保留历史合并至 `master`；发布文档提交 `da91322`，annotated Tag `v1.4.0`（tag object `730022a`，指向 `da91322`）与 `master` 已推送；GitHub Release id `486580790` 正式 Latest 稳定版发布，APK 与 `SHA256SUMS.txt` 下载回验通过；最终状态 `V1_4_0_RELEASED` |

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

### 3.4 P23.2 最终收口修复

- **API 23 Compose 基线定位**：在同一 `test23` 模拟器分别安装 v1.3.0 基线 Debug 与 v1.4.0 候选 Debug，`DiffToolComposeTest`、两项 `MainMenuComposeTest`、`WriteTagComposeTest` 呈现相同 `Assert failed: The component is not displayed!`，确认为既有小屏测试视口假设，不是 P23 引入回归。修复仅让测试像用户一样滚动或等待目标可见，并保留原 `assertIsDisplayed()` 断言；未删除断言、未改 NFC/写卡状态机（提交 `95cb30a`）。
- **KeyMap 小屏真实布局缺陷**：全量 API 23 回归追加暴露 `KeyMapCreatorComposeTest` 勾选未触发；根因是 `KeyMapCreatorScreen.kt` 固定列配合 `weight(1f)` 把列表压缩到近似零高度。改为整页可滚动、列表保留 `72.dp..240.dp` 可视高度后点击与长列表滚动均正常，未改业务逻辑（提交 `95cb30a`）。
- **加密备份可靠性**：`BackupArchive.kt` 在 `ZipOutputStream.close()` 已关闭底层流后调用旧 `fileOut.fd.sync()`，Android 实际抛出 `SyncFailedException`（v1.3.0 正式包创建设备端备份时复现）；修复为关闭后以新文件描述符 `FileOutputStream(target,true).use { it.fd.sync() }`，同时 `BackupEngine.kt` 保留取消传播并把其他失败转为 `Result.failure`，新增 JVM 回归测试（提交 `a8fcfd5`）。

## 4. 自动化验收

### 4.1 JVM

最终命令：`gradlew.bat :app:testDebugUnitTest`（目录 `Mifare Classic Tool`）。最终结果 **27 suites / 223 tests / 0 failures / 0 errors / 0 skipped**（日志 `docs/evidence/p23.2/p232-final-jvm.log`）。包含新增 `EditorDraftStoreTest` 5 项、`BackupArchiveTest` 回归与既有备份/加密/格式/资料库/报告本地化测试；所有既有测试保留。

### 4.2 Android instrumentation（最终重建 APK）

环境：AVD `test36`，Android 16 / API 36。安装最终 `app-debug.apk` 与 `app-debug-androidTest.apk` 后执行：

`adb -s emulator-5554 shell am instrument -w -r -e package de.syss.MifareClassicTool de.syss.MifareClassicTool.debug.test/androidx.test.runner.AndroidJUnitRunner`

最终重建安装后结果：**OK (86 tests)**，Time 216.038 s（`docs/evidence/p23.2/p232-api36-final.txt`）。覆盖资料库 Repository/规模/P22 工作台/编辑器/Diff 2.0/Inspector；未删测试。API 23 矩阵与最终定向回归见第 6 节。

### 4.3 Lint

最终 `lintDebug`：**0 errors / 91 warnings**（`docs/evidence/p23.2/lint-results-debug.txt` 与 `docs/evidence/p23.2/p232-final-lint.log`）。相对 v1.3.0 的 158 warnings 净减少 67。剩余类别：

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
| 23 Android 6 | 启动、SAF、全量 instrumentation、定向最终回归 | v1.3/v1.4 基线均复现相同 4 项旧 Compose 显示断言失败；修复视口测试与 KeyMap 布局后全量 **86/86 通过**（`docs/evidence/p23.2/p232-api23-full-fixed.txt`，修复提交上）；最终 `a8fcfd5` 定向回归 **9/9 通过**（`docs/evidence/p23.2/p232-api23-final-targeted.txt`） |
| 29 Android 10 | 启动、资料库/编辑器等核心 subset | 11/11 通过；备份/报告/SAF 等子路径见后续矩阵仅为代表覆盖 |
| 31 Android 12 | 同上 | 11/11 通过 |
| 35 Android 15 | 同上 + Release benchmark 启动、内存、滑动、规模测试 | 11/11；性能数据见第 5 节 |
| 36 Android 16 | 最终 Debug 全量回归、正式签名渠道升级、备份/恢复/草稿实演 | 86/86 通过；正式 v1.3.0→签名 v1.4.0 数据一致；其余见数据兼容性 |

API 23 的四项既有失败为 `DiffToolComposeTest.testDiffToolWithDumpsAndToggle:126`、`MainMenuComposeTest.testToolsDialogOpensAndCloses:103`、`MainMenuComposeTest.testAllMainMenuEntriesDisplayed:59`、`WriteTagComposeTest.testModeSwitchRevealsOnlyTargetContent:58`；v1.3.0 与 v1.4.0 的失败行完全一致，原因是小视口下测试未滚动到目标而非业务回归。修复测试滚动/可见性等待并保留原断言后，全量 API 23 达到 86/86；同时修复由此暴露的 KeyMap 小屏列表压缩真实 UI 缺陷。最终备份修复提交不影响这些界面，定向 9 项再次全过。API 29/31 的完整 86 项未跑，不宣称全功能通过；无 API 25–28、30、32–34 实测，标为未覆盖，不伪造结论。

- 构建：`compileSdk=35`、`targetSdk=35`、`minSdk=21`；APK native-code `arm64-v8a / armeabi-v7a / x86 / x86_64`；未提升 minSdk/targetSdk。
- Release 清单：包名 `de.syss.MifareClassicTool`；权限仅 `android.permission.NFC` 与 AndroidX `DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`；ProfileInstallReceiver 为 AndroidX 导出项；HCE 诊断仅 Debug。
- **正式签名渠道覆盖升级**：API 36 全新安装正式签名 v1.3.0（81），导入合成 `p232-synthetic-1k.dump`；随后 `adb install -r dist/release/MCT-Kotlin-v1.4.0.apk` 成功（同包名、versionCode 82、同生产证书）。升级前后 `databases/card-library.db*` 整体 SHA-256 均为 `BFAEF8FAC18709034D1B023086575733AB2F5BA0628478989B5E704180CA2513`，资料库 schema v2 与 cards/snapshots 行逐字段一致，快照实际文件 SHA-256 均为 `0BB962AF5D4B58C52799000EEE455FC8628F5AE614B791603FC1428E253FBFBE`，UI 显示 `1 cards · 1 snapshots` 与 `p232-synthetic-1k`。此前同 debug key v1.3→v1.4 的 `demo-1k` 覆盖升级也保留一致哈希。
- **v1.3 加密备份→v1.4 恢复**：先尝试用正式 v1.3.0 创建设备端加密备份，复现 `SyncFailedException`（已在 v1.4 修复）；为生成真实 v1.3 格式合成夹具，使用 v1.3.0 源码仅补同一 `fd.sync()` 修复构建测试 `.debug` APK，写入一个合成卡/快照/标签加密备份。清除应用数据后在未改动的 v1.4.0 `.debug` 上输入口令预览并恢复成功：恢复后数据库逻辑内容与源一致，快照文件实际 SHA-256 与导入合成 dump 一致；还原出的文件已另存并核验 SHA-256（临时夹具在交付清理时移除）。夹具构建来源已如实注明，未修改历史正式 APK 或附件。
- **v1.4 加密备份 round-trip**：API 36 `.debug` 创建 v1.4 加密备份（1,239 B，SHA-256 `036419163B1FD5F2AE5646AF17CC504810A96815B8E2FE0FCFB202BD3BC0E484`），`pm clear` 后选择该备份、口令解密、预览 `v1.4.0 / schema v2 / 1 cards / 1 snapshots / 1 tags`，恢复后快照实际 SHA-256 为 `0bb962af…fbfbe` 与原文件相同。正式签名 v1.4.0 APK 上再次通过 UI 创建加密备份，输出 `/sdcard/Download/mct-backup-20261217-1344.mctbackup` 为 1,169 B 且无崩溃。
- **编辑器草稿恢复回归**：合成可编辑 dump，S0B1 首字节 `00→AB` 后退出，`EditorViewModel.onCleared` 异步原子写入草稿；确认草稿 JSON 为 `version=1,dirty=true,selection=16..16,line[2]=AB…` 且无临时残留。`am force-stop` 杀进程后用 `editor_draft_id` 重开，界面恢复首字节 `AB`（`docs/screenshots/p232-editor-draft-recovered.png`）；原始磁盘文件未被覆盖。另验证直接按原路径重开不自动载入草稿，草稿应走 Drafts/EXTRA_DRAFT_ID 入口。

## 7. 正式签名产物与校验

由最终源码提交 `a8fcfd5` 创建本地 `release/v1.4.0` 分支以满足既有发布分支门禁，执行 `.\build_all.ps1 -Target Release -SkipTests`（此前同源码全量 JVM 已通过）。脚本通过 Windows DPAPI 载入既有凭据并调用 Gradle 自动签名；未使用 `-AllowExperimentalRelease`、未绕过门禁、未输出或复制凭据。`BUILD SUCCESSFUL in 2m 8s`，日志 `docs/evidence/p23.2/p232-final-release-build.log`。

目录：`dist/release/`

| 最终正式发布 APK | 大小 (bytes) | SHA-256 | 签名 |
| --- | ---: | --- | --- |
| `MCT-Kotlin-v1.4.0.apk` | 12,410,634 (11.84 MB) | `536690DF19F52E963131CCD338EE08168B8024153981AE8F6D1084F95D322AFB` | 正式生产密钥 V1+V2 |

- `apksigner verify --verbose --print-certs`：`Verifies`，v1=true、v2=true；DN `CN=MCT Kotlin, OU=Open Source Development, O=MCT Kotlin, L=Shenzhen, ST=Guangdong, C=CN`；证书 SHA-256 `1b5da72b57859771a75175e64d825472075fc6016ae6c18f1ba5cedea4769104`，与历史 `dist/release/MCT-Kotlin-v1.3.0.apk` 完全一致。历史 v1.3.0 文件未改（12,327,898 bytes，`702E2E6C18E3B329399A2F3C5CE1B70EF1BEF2783C26C2940B436A81348CC1CB`）。
- `aapt2 dump badging/permissions`：包名 `de.syss.MifareClassicTool`，versionName `1.4.0`，versionCode `82`，compileSdk/targetSdk 35、minSdk 21；native-code `arm64-v8a / armeabi-v7a / x86 / x86_64`；仅 `android.permission.NFC` 与 AndroidX `DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`。
- `dist/release/SHA256SUMS.txt` 中 `MCT-Kotlin-v1.4.0.apk` 哈希与重新计算完全匹配；该文件同时作为 GitHub Release 的校验资产上传。根目录 `SHA256SUMS.txt` 已从 v1.3.0 基线更新为 v1.4.0 正式校验值（82 / 1.4.0 / 正式包哈希 / 生产证书指纹），与 `dist/release` 清单的 APK 哈希一致。先前在 `dist/prerelease/v1.4.0-rc1/` 留存的 Debug 与未签名 RC 仅为历史候选记录，最终交付以本节正式签名包为准，历史 Release 附件未修改。
- 正式签名 v1.4.0 已通过 API 36 覆盖升级验证（见第 6 节）。最终源码 `a8fcfd5` 之后仅有验收证据与文档提交 `c8162a9`，应用源码、资源、Gradle 构建配置、签名配置及版本号相对签名产物均未变化；因此复用既有正式签名 APK，无需重复构建或重新签名。

### 7.1 正式发布、推送与 GitHub 下载回验证据（2026-12-17）

- **分支关系与合并**：最终应用源码 `a8fcfd5` 位于 `feature/compatibility-performance`（其后仅验收证据/文档提交 `c8162a9`）；`release/v1.4.0` 指向 `a8fcfd5`，仅用于签名门禁与溯源，不推送。`master` 自 v1.3.0 `0e17169` 通过保留历史的 `--no-ff` 合并提交 `1012c3fa1a0736e77d7b731d9c9e2ec110b505d0`（父提交 `0e17169`、`c8162a9`）纳入完整开发成果，合并树与 `c8162a9` 一致；`feature/compatibility-performance` 与 `release/v1.4.0` 均保留且为 `master` 祖先。
- **发布文档提交**：`da91322608ab425ec9a8b6f55f9fb7f4a269e663`（父 `1012c3f`，2026-12-17T23:18:14+08:00）仅修改 `README.md`、`README.zh-CN.md`、`README.zh-TW.md`、`CHANGELOG.md`、根 `SHA256SUMS.txt` 与本报告共 6 个文件。`git diff a8fcfd5..da91322 -- 'Mifare Classic Tool/app/src' 'Mifare Classic Tool/app/build.gradle' 'Mifare Classic Tool/build.gradle' 'Mifare Classic Tool/settings.gradle' 'Mifare Classic Tool/gradle.properties' 'Mifare Classic Tool/gradle' build_all.ps1` 为空，确认发布文档提交未改应用源码或构建配置，继续复用已验收签名 APK。
- **Annotated Tag 与推送**：`v1.4.0` 为 annotated tag，tag object `730022a85eecb27b6349d409634e24a53e9c1e52`（Git 类型 `tag`），tagger `ljj13 <ljj13@users.noreply.github.com>`，tag 时间 2026-12-17T23:18:24+08:00，指向发布提交 `da91322608ab425ec9a8b6f55f9fb7f4a269e663`；GitHub API 的 `refs/tags/v1.4.0` 解引用后一致。`master` 与 `refs/tags/v1.4.0` 通过 `git push --atomic` 推送成功，远端 `refs/tags/v1.4.0^{}` = `da91322`。本次报告回验提交仅在 `da91322` 之后更新 `TASK_REPORT.md` 并推送，Tag 保持指向 `da91322`，不移动、不重打。
- **GitHub Release 元数据**：`gh release create v1.4.0 ... --verify-tag --latest` 成功；`GET /repos/ljj13/MCT-Kotlin-Rebuild/releases/tags/v1.4.0` 返回 id `486580790`、tag `v1.4.0`、标题 `MCT Kotlin v1.4.0（4.3.1）— Compatibility & Performance`、`draft=false`、`prerelease=false`、`target_commitish=master`、`created_at=2026-12-17T15:18:24Z`、`published_at=2026-12-17T15:20:03Z`、`html_url=https://github.com/ljj13/MCT-Kotlin-Rebuild/releases/tag/v1.4.0`；`/releases/latest` 返回同一 id/tag，正式 Release 页面 HEAD 返回 HTTP 200。发布说明已核对包含正式 Release Notes：1000 条批量耗时减少约 22%、重命名/缺失扫描优化、加密备份修复、草稿保护、旧 Android/小屏兼容、三语支持、Lint 158→91、升级兼容，并明确性能数据来自模拟器 A/B，不是真机或低端设备 SLA，不夸大真机收益。
- **附件下载与哈希**：使用 `gh release download v1.4.0 --repo ljj13/MCT-Kotlin-Rebuild --dir <全新临时目录>` 从 GitHub 重新下载两份附件，与 GitHub API `digest`、已上传本地文件逐一比对：

| Release 附件 | Asset id | 大小 (bytes) | GitHub API digest（sha256:） | 重下载文件 SHA-256 | 与本地源文件核对 |
| --- | ---: | ---: | --- | --- | --- |
| `MCT-Kotlin-v1.4.0.apk` | 896422681 | 12,410,634 | `536690df19f52e963131ccd338ee08168b8024153981ae8f6d1084f95d322afb` | `536690DF19F52E963131CCD338EE08168B8024153981AE8F6D1084F95D322AFB` | 与 `dist/release/MCT-Kotlin-v1.4.0.apk` 大小、字节/哈希一致 |
| `SHA256SUMS.txt` | 896422682 | 227 | `cd021e43cae1041610756d5c8aeba132315fb53513b808a1a64960df72b5b9fb` | `CD021E43CAE1041610756D5C8AEBA132315FB53513B808A1A64960DF72B5B9FB` | 与 `dist/release/SHA256SUMS.txt` 哈希一致；内容含 APK 预期 SHA-256 `536690DF...ABF`，state 均为 `uploaded` |

- **校验清单口径**：根目录 `SHA256SUMS.txt` 是带生成时间、版本、证书等上下文的仓库校验清单（SHA-256 `55D9CD8E4F7C3E12F3337ED5F29DB358C68E58C8018E30F8DA2DE17CFEF8C434`），其 APK 校验行与上传的 `dist/release/SHA256SUMS.txt` 完全相同；Release 资产 `SHA256SUMS.txt` 的 API digest 对应上传的 `dist/release` 文件本身（`cd021e...`），不是 APK 哈希。
- **重下载 APK 签名与证书**：对从 GitHub 下载的 APK 执行 SDK build-tools 36.0.0 `apksigner verify --verbose --print-certs`，exit 0：`Verifies`；v1 scheme=true、v2 scheme=true、v3/v3.1/v4=false；Number of signers=1；DN `CN=MCT Kotlin, OU=Open Source Development, O=MCT Kotlin, L=Shenzhen, ST=Guangdong, C=CN`；证书 SHA-256 `1b5da72b57859771a75175e64d825472075fc6016ae6c18f1ba5cedea4769104`；RSA 3072；与本地正式签名产物及历史 v1.3.0 生产证书一致。仅有 `META-INF` 版本/元数据条目的非 JAR 保护提示，不改变 V1/V2 签名验证成功结果。
- **重下载 APK 版本与包名**：`aapt2 dump badging` exit 0：`package: name='de.syss.MifareClassicTool' versionCode='82' versionName='1.4.0'`，`minSdkVersion:'21'`，`targetSdkVersion:'35'`，`compileSdkVersion='35'`，应用标签 `MIFARE Classic Tool`；版本号、包名与正式发布规格（1.4.0 / 82）及 Tag/Release Notes/清单一致。
- **历史资产只读保护**：远端 `v1.0.0`、`v1.0.1`、`v1.0.2`、`v1.1.0`、`v1.2.0`、`v1.3.0` 的 Tag 对象哈希与本地一致；v1.3.0 Release（id `486046391`）及附件未改动：APK id `894811502`、12,327,898 bytes、digest `sha256:702e2e6c18e3b329399a2f3c5ce1b70ef1bef2783c26c2940b436a81348cc1cb`；`SHA256SUMS.txt` id `894811504`、227 bytes、digest `sha256:d2f111e483ba9d6e0998d6bbb2f426a3bac6e04692d6e8195cee031578f4d002`，与发布前读取结果一致，未修改任何历史正式 Tag 或 Release 附件。
- **发布边界与最终状态**：仅复用已验收正式签名 APK 并发布，无新增功能、无 NFC 核心改动、R8 保持关闭、未提前开展 v2.0.0；README、CHANGELOG、发布说明均保留模拟器 A/B 的性能口径。正式发布与下载回验完成后仅更新本报告并推送，最终状态 **V1_4_0_RELEASED**。

## 8. R8、遗留项与边界

- R8 保持 `minifyEnabled=false`、`shrinkResources=false`，**DEFERRED**：`getIdentifier` 动态资源仍存在于 `AccessConditionScreen.kt:79`、`TagInfoTool.kt:227/231/236`，历史 `shrinkResources` 曾误删 `ac_sector_trailer_*`；本轮没有以牺牲兼容性换取体积冒险，未宣称 R8 验证通过。
- 依赖未做无验证大版本升级或激进删除；保留历史兼容入口；重复依赖审计有记录但未以删依赖充当成果。
- 未完成：全应用旧页面文案与 PDF 固定元信息/页脚本地化残余；无障碍焦点/触控全量系统验收；API 25–28/30/32–34 等未列出版本；完整 UI 帧率/Compose 重组/Diff/大文件导出内存矩阵；存储写满/掉电/进程强杀的全链路实机注入；实体 NFC/写卡不要求在模拟器验收。以上为已知边界，不阻断 v1.4.0 正式稳定发布。
- 最终源码提交：`a8fcfd5`（其前 `95cb30a`）；基线 `8c77747`，P23.1 提交 `f5b0f78`。源码/报告工作分支 `feature/compatibility-performance` 指向 `c8162a9`，已通过保留历史的 `--no-ff` 合并进入 `master`（合并提交 `1012c3fa1a0736e77d7b731d9c9e2ec110b505d0`），并未改写既有提交。本地签名门禁分支 `release/v1.4.0` 仅指向 `a8fcfd5`，保留为签名溯源，不推送。正式发布提交 `da91322` 与 annotated Tag `v1.4.0`（tag object `730022a85eecb27b6349d409634e24a53e9c1e52`）已推送；正式发布后仅本报告更新并推送，Tag 与 Release 附件不再变更。Git 工作区临时测试日志与夹具在交付前已清理，保留原有未跟踪文件；本报告为唯一阶段报告。
