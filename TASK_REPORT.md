# MCT Kotlin v1.4.0（4.3.1）— Compatibility & Performance 报告

> 最终状态：**V1_4_0_RELEASE_CANDIDATE（未正式签名，未达到完整的 V1_4_0_RELEASE_READY）**
>
> 候选版本：`versionName=1.4.0`，`versionCode=82`
>
> 分支：`feature/compatibility-performance`（基线 `master` / v1.3.0 `0e17169`）
>
> 本报告替代原 P22/v1.3.0 报告，是 P23 唯一维护的任务报告。未合并 `master`、未推送、未创建 Tag、未发布 GitHub Release。

## 1. 结论摘要

本轮完成了全项目审计基线、若干真实缺陷修复、资料库读取/写入/哈希热点优化、编辑器退出主线程写盘治理、核心专业界面与报告正文三语资源化、Manifest 兼容性收紧、全量 JVM/instrumentation/Lint/Release 候选构建，以及同环境 A/B 性能复测。

**可以交付的成果**：独立的 v1.4.0 Debug APK、无签名 v1.4.0 Release 候选、SHA-256、217 项 JVM 测试与 86 项 API 36 模拟器 instrumentation 全通过、三规模多轮性能数据、v1.3.0(81)→v1.4.0(82) Debug 覆盖升级数据保留验证。

**未完成、不能宣称已完成的事项**：正式签名与正式安装包升级验收（当前环境无签名凭据）；API 21–35 运行矩阵；完整 UI 状态组件统一及全应用所有历史页面/领域提示三语；R8 独立实验（维持 `DEFERRED`）；启动/UI 帧率/内存系统性优化与验证；依赖清理；Lint 未达到零 Warning。因此本候选不应被标记为正式发布完成。

## 2. P23 阶段完成情况

| 阶段 | 状态 | 说明 |
| --- | --- | --- |
| P23.0 全项目深度审计 | 完成基线审计 | 审查源码、Gradle、资源、Manifest、测试、Lint、依赖、历史 R8 风险；按问题分类并按风险推进 |
| P23.1 新旧专业工具统一 | 部分完成 | 修复共享数据/格式/生命周期热点，未做高风险的大规模整合；保留旧工具与历史格式兼容入口 |
| P23.2 UI 架构与生命周期治理 | 部分完成 | 去除 ViewModel 的 Activity Context 字段、草稿收尾移出主线程、保存状态/重建问题局部修复；统一 Loading/Empty/Error 组件未完成 |
| P23.3 全应用国际化 | 部分完成 | 专业编辑器/Diff 2.0/HCE 诊断/资料库详情、备份、回收站、迁入、比对/报告正文三语；旧页面与部分领域错误仍未完全收口 |
| P23.4 性能专项 | 部分完成并实测 | 列表 SQL 聚合投影、条件更新、路径规范化复用、SHA-256 十六进制编码优化；库规模 A/B 有真实收益；启动/UI/内存未全面优化 |
| P23.5 Android 兼容性 | 部分完成 | Manifest/备份/导出/可选 NFC 修复；API 36 模拟器运行验证；其他 API 级别仅静态审查/UNTESTED |
| P23.6 依赖、Lint、R8 | 部分完成 | 0 Error / 171 Warning（诚实记录增长）；未删依赖；R8 维持 `DEFERRED`，未完成新独立实验 |
| P23.7 稳定性与数据完整性 | 部分完成并回归 | 新增投影、重命名元数据保护、升级保留数据测试；既有备份格式/加密/路径安全 JVM 测试通过；未做设备级存储写满/掉电注入 |
| P23.8 自动化与性能回归 | 部分完成 | 全量 JVM 与 API 36 instrumentation 通过；Debug/Release 构建与清单审计通过；低版本矩阵、完整性能/内存矩阵未完成 |
| P23.9 版本收口 | 完成候选收口 | `1.4.0/82`、文档、Debug、无签名 Release 候选、SHA-256、清单审计、分支提交；未合并/推送/正式发布 |

## 3. 审计发现与真实修复

### 3.1 阻断与高优先级处理

| 发现 | 风险与处理 |
| --- | --- |
| `EditorViewModel.onCleared()` 在 UI 线程同步写草稿文件 | 大草稿退出会阻塞主线程，且与作用域取消存在尾写竞态。先在内存捕获 `EditorDraft`，取消前台作用域，再交给进程级 IO 单并发 `persistenceScope` 顺序落盘；自动保存/删除复用该作用域 |
| 批量重命名先读整卡再 `updateMetadata` 写回全部字段 | 可能与并发表单/标签操作互相覆盖未改字段。`CardDao.renameActive` 改为单条带条件 `UPDATE name, updated_at ... WHERE id AND deleted_at IS NULL AND name != :name`，只改名称，返回行数判定成功/跳过/失败 |
| `observeItems()` 每次把全部历史 `SnapshotEntity` 载入 Kotlin 再分组求和 | 对大历史资料库为无谓内存与重组成本。Room 新增 `ActiveCardListProjection` / `TrashCardAggregate`：SQLite `COUNT/SUM` 聚合，当前快照仅按 `cur_` 前缀连接一次，列表只消费投影 |
| `Long` 时间格式化使用全局 `SimpleDateFormat` | 非线程安全，且应用内切换语言后缓存旧 Locale。改为每次按当前 `Locale.getDefault()` 创建格式化器 |
| ViewModel 经字段/lazy Repository 长期持有 Activity Context；Lint `StaticFieldLeak` | 改为计算属性/`applicationContext` 初始化，不形成额外 Context 字段；`EditorViewModel`、`Diff2ViewModel`、资料库分析等同步治理 |
| 完整性扫描对每个快照重复 canonicalize 根路径 | 缓存规范化根目录并让 `resolveInside` 复用，仍保留 `..`、绝对路径、盘符、canonical containment 拒绝语义 |
| SHA-256 十六进制使用 `"%02x".format` 每字节分配 | 改为手写查表 `Hashing.toHex` 与 `DumpInspector` 内联编码，降低解析/完整性扫描对象分配 |

### 3.2 兼容性、格式与工程治理

- `AndroidManifest.xml`：NFC 标记为非强制（无 NFC 设备可打开非 NFC 功能）；移除 `activity-alias` 上无效/不合适的 `launchMode`；补充 `dataExtractionRules` 与 `fullBackupContent=false`，维持 `allowBackup=false`；API 36 导出组件清单已审计。
- `M1Diagnostics.kt`：`String.format` 显式使用 `Locale.ROOT`，避免地区数字/格式影响机器可读诊断。
- `ic_launcher.xml`：补充 monochrome 层，适配主题图标；不改变旧图标资源。
- 新增兼容/回归测试：资料库投影与回收站计数/大小/当前快照、批量重命名只改名称保留其他字段；报告三语标题/章节/正文/占位符。
- Android instrumentation 的编辑器/Diff 2.0 测试不再硬编码旧中文，而是按目标资源 Locale 取文案，保留相同行为覆盖，避免 en-US 因本地化而误失败。

### 3.3 国际化范围

- `Mifare Classic Tool/app/src/main/res/values*/strings_p23*.xml` 共新增 **288 个键 × 3 语言 = 864 条**，覆盖资料库详情/备份/回收站/迁入/比对、专业编辑器、Diff 2.0、HCE 诊断。
- `library/analysis/ReportCenter.kt` + 新增 `library/analysis/ReportStrings.kt`：脱敏报告标题、章节、字段、表头、占位符、免责声明与 HTML/Markdown 文本按当前 Locale 输出简体中文/繁体中文/英文；格式渲染与脱敏规则保留。
- **未完全收口**：旧工具/部分历史页面与领域错误字符串（例如部分 Repository 失败原因、领域枚举标签）仍可能为中文硬编码；PDF 固定元信息/页脚（`ReportRenderer.kt:187,198-199`、`ReportPdfRenderer.kt:244-245`）未完成本地化；未对全部界面做三语逐页截图验收。

## 4. 自动化验收

### 4.1 JVM 单元测试

- 最终命令：`gradlew :app:testDebugUnitTest`（工作目录 `Mifare Classic Tool`）。
- 结果：**26 suites / 217 tests / 0 failures / 0 errors / 0 skipped**。
- 新增 `ReportLocalizationTest.kt`，覆盖三语报告文本与动态 Locale；既有备份归档/加密/格式/资料库/编辑器回归全部保留。

### 4.2 Android instrumentation

- 环境：AVD `test36`，Android 16 / API 36，`emulator-5554`；未连接/操作用户实体设备。
- 最终构建的 APK 上执行：`adb -s emulator-5554 shell am instrument -w -r -e package de.syss.MifareClassicTool de.syss.MifareClassicTool.debug.test/androidx.test.runner.AndroidJUnitRunner`。
- 结果：**OK (86 tests)**，耗时 152.577 s；Gradle 全量 `connectedDebugAndroidTest` 同样 86/86、0 failed / 0 skipped、BUILD SUCCESSFUL。
- 覆盖：原有 84 项回归 + 投影/回收站/批量重命名新增断言；含资料库 Repository、规模测试、P22 工作台、专业编辑器、Diff 2.0、Inspector。首次全量曾 5 项因测试硬编码旧中文失败，修复为 Locale 资源断言后全量通过；未删除测试。

### 4.3 Lint

- `lintDebug`：**0 errors / 171 warnings**。
- 相对 v1.3.0 的 158 warnings 增加 13 项，主要是新三语资源后的 `PluralsCandidate`（63）与资源使用类提示；另修复了 3 处 `StaticFieldLeak` 真实生命周期告警。
- 主要剩余：`UnusedResources=61`、`PluralsCandidate=63`、`UseKtx=18`、`TypographyDashes=16`、`DiscouragedApi=4`、`TextConcatSpace=4`、`UnsafeIntentLaunch=2`，以及 AGP 版本/图标等单条提示。
- 未添加全局 suppress、未排除检查、未删除测试；也不宣称零 Warning。

## 5. 性能数据

### 5.1 资料库规模 A/B（主打优化验证）

环境：同一 API 36 软件渲染模拟器，Debug instrumentation，Room + 应用私有真实文件；baseline 为 v1.3.0 `0e17169` 干净临时 worktree 重建的 Debug/Test APK，optimized 为本轮 Debug/Test APK；交替安装并各跑 3 轮，日志均为 `OK`。表内为**中位数 [范围] ms**。

| 规模 | 实现 | 创建+文件+哈希+DB | 观察列表 | 批量重命名全部 | 缺失扫描 | 合计 |
| ---: | --- | ---: | ---: | ---: | ---: | ---: |
| 100 | baseline | 4699 [3020–4928] | 212 [132–224] | 795 [457–855] | 31 [15–44] | 5738 [3624–6054] |
| 100 | optimized | 3755 [3028–4498] | 390 [247–486] | 522 [323–607] | 24 [12–27] | 4693 [3610–5620] |
| 500 | baseline | 19175 [19162–19945] | 71 [67–86] | 3456 [3177–3475] | 161 [153–202] | 22901 [22563–23667] |
| 500 | optimized | 15457 [11426–18440] | 63 [51–111] | 2427 [1480–2607] | 78 [70–85] | 18025 [13029–21244] |
| 1000 | baseline | 37496 [31616–37515] | 116 [104–155] | 6241 [5321–6397] | 166 [147–336] | 44040 [37207–44364] |
| 1000 | optimized | 29168 [20459–37389] | 117 [68–144] | 4962 [2911–5020] | 98 [91–201] | 34366 [23536–42728] |

（原始观测波动由模拟器调度/GC 主导。）

中位变化：n=100 合计 **-18.2%**、重命名 **-34.3%**；n=500 合计 **-21.3%**、重命名 **-29.8%**、缺失扫描 **-51.6%**；n=1000 合计 **-22.0%**、重命名 **-20.5%**、缺失扫描 **-41.0%**。列表读取在 n=100 与 500 绝对值小、噪声大（n=100 显示回退），**不宣称列表或创建耗时单独取得稳定提升**。数据来自 Debug 软件渲染模拟器，只证明该环境趋势，不等同真机 SLA。

### 5.2 启动基线（未做优化后对比）

v1.3.0 Release 在 API 36 模拟器关闭动画，`am start -W` 的 `TotalTime` 5 次观测：冷启（force-stop）中位数 **1366 ms** [1258–2020]；同流程二次启动中位数 **1841 ms** [1789–1861]（环境抖动明显）；热启（Home 后返回）中位数 **203 ms** [169–263]。本轮**未完成优化后的同条件启动复测**，故不对启动性能宣称收益；Application 初始化/数据库初始化改造未实施。

### 5.3 UI 与内存

- 未完成 Compose 重组计数、帧耗时、Diff 2.0 大文件渲染、长列表滚动 FPS 的系统对比。
- 未完成大文件峰值内存/Heap Dump/重复分配/导出资源释放的仪器化对比。
- 仅通过代码减少全快照行加载、每快照根路径 canonicalize、每字节格式化和退出主线程写盘风险，不能把代码改进冒充内存/掉帧实测结论。

## 6. Android 兼容性与数据兼容性

- 构建：`compileSdk=35`、`targetSdk=35`、`minSdk=21`；APK 原生库含 `arm64-v8a / armeabi-v7a / x86 / x86_64`。
- 运行时已验证：仅 Android 16（API 36，AVD `test36`）。API 21–35 为静态代码/Lint 审查，**运行时标记 UNTESTED**；未提升 minSdk/targetSdk。
- Manifest：31 Activity、1 activity-alias、2 Service、2 Provider、1 Receiver；`MainMenu` 与 `MainMenuAlias` 导出，其余业务 Activity 非导出；仅 `android.permission.NFC` 与 AndroidX 自动生成的 `DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`；`ProfileInstallReceiver` 为 AndroidX 导出项。HCE 诊断实验组件（`DiagApduService`、`DiagNfcFService`、`HceDiagActivity`）不在 Release 清单，保持 Debug-only。
- 备份：`allowBackup=false`、`fullBackupContent=false` 且声明 `dataExtractionRules`。
- v1.3.0 → v1.4.0 覆盖升级：同一 debug keystore 下实测 **v1.3.0 (81) → 最终 v1.4.0 (82)** 保留合成资料库；升级前后 `card-library.db` SHA-256 与快照文件 SHA-256 完全一致，新版本列表显示 `demo-1k / 1 card / 1 snapshot`。正式签名 v1.3.0 → v1.4.0 覆盖升级因候选未签名，**UNTESTED**。
- 备份格式：既有 Archive round-trip、路径穿越/绝对路径/重复项拒绝、缺失/损坏 manifest、PBKDF2 向量、加密解密、错误密码/篡改/垃圾输入拒绝 JVM 测试全部通过；未做跨版本设备端加密备份恢复演示，标记部分验证。

## 7. 发布候选与校验

目录：`dist/prerelease/v1.4.0-rc1/`

| 产物 | 大小 (bytes) | SHA-256 | 签名 |
| --- | ---: | --- | --- |
| `MCT-Kotlin-v1.4.0-debug.apk` | 17,515,685 | `9b411907a650bc7d43d9776b17ba3c4c1e7475084b8ccd728a4ddbca387a12ae` | 已签名（Android Debug） |
| `MCT-Kotlin-v1.4.0-release-unsigned.apk` | 12,404,532 | `99cc206fe426eb202bf99aa9e1f018a72f7239c725e16ee83cf3b6661a2268df` | **未签名候选** |

- Debug：包名 `de.syss.MifareClassicTool.debug`，版本 `1.4.0/82`，`apksigner verify` 通过。
- Release 候选：包名 `de.syss.MifareClassicTool`，版本 `1.4.0/82`，`apksigner verify` 报 `DOES NOT VERIFY / Missing META-INF/MANIFEST.MF`，符合无签名门禁状态。
- Release 构建使用仓库既有安全编译开关 `MCT_ALLOW_UNSIGNED_RELEASE=true`，未绕过正式签名门禁、未读取/打印任何签名凭据；当前环境 `signing_material_present=False`。
- 候选目录内 `SHA256SUMS.txt` 已重新下载/读取副本逐项复核匹配。未修改历史正式 Tag 或 Release 附件。

## 8. Lint/依赖/R8 与遗留问题

- Kotlin/Compose/Room 等依赖版本保持基线兼容组合；未盲目升级大版本，也未在缺少完整验证时删除可能被反射/历史入口引用的库或资源。重复依赖清理未完成。
- R8 维持 `minifyEnabled=false`、`shrinkResources=false`。历史已证实 `shrinkResources` 会误删通过 `getIdentifier` 动态引用的 `ac_sector_trailer_*` 等资源；本轮静态审计仍发现 `AccessConditionScreen.kt:79` 与 `TagInfoTool.kt:227/231/236` 动态资源，本轮未完成新的独立 R8 全功能/兼容性实验，标记 **DEFERRED，不算已验证通过**。
- 未统一新旧 DumpEditor/Professional Editor、DiffTool/Diff 2.0、M1 Diagnostics/分析报告中心的共享模块；未引入统一 Loading/Empty/Error/Dialog 组件库；未进行全应用视觉重构，避免破坏稳定模块。
- 无障碍语义/焦点顺序/所有触控目标未完成系统验收；大字体/横屏/三语全页面未在 P23 全量逐页截图，仅资源编译、现有模拟器回归与局部页面验证。
- Lint 171 Warning、报告 PDF 固定标签残余、旧页面/领域文案残余、正式签名与正式渠道升级、API 低版本运行、内存/UI 性能矩阵、存储满/写失败/进程终止故障注入均列为后续工作。
- 分支提交与工作树状态以最终 Git 提交记录为准；未合并 `master`、未 push、未创建 v1.4.0 Tag/Release。
