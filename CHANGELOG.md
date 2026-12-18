# MCT Kotlin Modernization Changelog

本文档记录了 [MCT-Kotlin-Rebuild](https://github.com/ljj13/MCT-Kotlin-Rebuild) 分支自上游原版 `v4.3.1` (commit `50593d9`, tag `v4.3.1-kotlin-migration-baseline`) 起的完整演进与现代化重构历程。

---

## [v1.5.0] - 2026-12-18 (统一体验, versionCode 83)

> 正式稳定版（`V1_5_0_RELEASED`）：**MCT Kotlin v1.5.0（4.3.1）— Unified Experience**，
> 已发布为 GitHub Latest 正式版（非草稿、非预发行）。
> 本轮不叠加独立工具，重点整合专业编辑器、Diff 2.0、分析中心与资料管理流程，并统一 UI 3.0
> 视觉、导航、状态组件和三语文案。Room schema v2、`.mctbackup` v1、既有 dump 格式及 NFC
> 读写核心保持不变；R8 继续关闭。

### 统一工作流与 UI 3.0

- **统一分析中心**：同一只读工作区整合 M1 语义诊断、扇区/块结构与证据统计、文件完整性、历史快照
  统计、本地批量分析和脱敏报告中心；支持本地 SAF 文件、资料库快照和编辑器缓冲来源，明确区分
  已读/未读/未知/单侧/异常，报告默认脱敏并支持 TXT/HTML/PDF/Markdown/JSON。
- **统一专业编辑器**：整合本地文件、资料库草稿与不可变快照入口，支持只读预览、搜索跳转、结构
  导航、数据解释、有界撤销/重做、草稿恢复与新版本保存；旧版 Dump Editor 保留兼容入口，不覆盖
  历史快照或源文件。提取 `EditorPolicies` 等纯函数以收敛保存与导航规则。
- **统一 Diff 2.0**：支持本地 SAF 文件、历史快照（含已删卡标注）和当前编辑器缓冲；共用
  `DiffSourceLoader` 解码，非法二进制容量明确拒收；提供 HEX/ASCII 对照、变化/未知/单侧统计、
  扇区筛选、上一处/下一处、敏感字节默认遮蔽及脱敏 TXT/HTML/PDF/Markdown/JSON 报告；旧版
  `DiffTool` 保留兼容入口。
- **资料管理与首页导航**：首页按主要工作流分组并恢复最近资料/草稿；打通
  资料库→详情→编辑器→分析、快照→只读查看→Diff、文件选择→完整性检查→报告、批量管理→统计→
  导出等路径，减少重复选择与加载。
- **统一组件与响应式适配**：新增 MCT 设计令牌、统一顶栏/卡片/底部操作区及
  Loading/Empty/Error/Success 状态组件，统一搜索、筛选、多选确认与保存冲突交互；改善深浅色、
  横屏、小屏、大字体下的布局、语义与触控区域。
- **三语补齐与持久化视图模型**：补齐英文/简体中文/繁体中文 P24 资源并清理遗留硬编码中文标签；
  修复应用内切换语言后 ViewModel/Application Context 仍使用旧 Locale 的问题，统一使用
  locale-aware context；为分析、编辑器与 Diff 增加可保存 UI 状态，避免旋转/重建丢失关键上下文。

### 兼容性、质量与正式验收

- **最终 JVM**：31 suites / **252 tests** 全部通过（基线 223，新增 29 项 P24 策略、分析模型、
  Diff 解码/导航/报告与 UI 状态测试；未删除既有测试、未弱化断言）。
- **Android instrumentation**：API 36 **91/91**、API 23 **91/91** 全量通过（基线 86，新增 5 项）。
- **Lint**：**0 errors / 94 warnings**（v1.4.0 基线 0 errors / 91 warnings）。新增 3 项为
  `LocalizedContext.kt:24` 的 `AppBundleLocaleChanges`（已显式创建 locale-aware context，APK
  内置全部语言、不使用 Play 语言分包，无功能阻断）及 `strings_p24.xml:213-214` 两条
  `PluralsCandidate`（单复数语法建议）；均为非阻断提示，未新增 error，未以全局 suppress 掩盖。
- **实际模拟器验收（合成数据）**：三语首页与分析结果、深色模式、横屏、1.3× 字体、API 23 小屏
  完成代表性验证；Debug/Release 构建、Manifest（minSdk 21 / targetSdk 35、NFC 可选特性、HCE
  仅 Debug）、签名证书与 SHA-256 均已核对。所有设备侧结果均来自模拟器，不包含实体 NFC/写卡验收。
- **升级兼容**：官方 v1.4.0（82）覆盖升级到最终 v1.5.0（83）后，`card-library.db` 主文件、
  逻辑 SQLite dump（3502 bytes，cards=1/snapshots=1，user_version=2）与 snapshot dump 的
  SHA-256 均保持不变；首次启动成功且无数据丢失。
- **性能回归**：沿用既有资料库 SQL 聚合与条件重命名优化，未新增同环境 A/B 声明；API 36 软件渲染
  模拟器合成资料代表性结果中，n=100/500/1000 的分项和为 2,737 / 11,250 / 21,945 ms，总耗时为
  2,903 / 11,354 / 22,076 ms，差额 166 / 104 / 131 ms 来自 `total_ms` 覆盖但各分项未计入的
  强制 GC、PSS/heap 采样、断言与时钟/调度间隙（非测量误差合并、非新增耗时），不构成真机 SLA。
- **正式产物**：候选包经 SHA-256/大小/签名/包信息与合并后应用源码树复核完全一致，字节不变地复制为
  `dist/release/MCT-Kotlin-v1.5.0.apk`（12,617,878 bytes），SHA-256
  `F91280775E666A782BF93C5A800CC07AEB585169D5FA72F2F599F1F9E62AEBE8`；v1/v2 签名有效，
  证书指纹 `1B:5D:A7:2B:...:76:91:04` 与 v1.4.0 正式密钥一致。根 `SHA256SUMS.txt` 已更新；
  Debug 构建保留于 `dist/prerelease/v1.5.0-rc1/MCT-Kotlin-v1.5.0-debug.apk`（不作为正式附件）。

### 边界与遗留

- 未修改 NFC 读写核心、写卡状态机、凭据复制/卡模拟或访问控制行为；未新增应用锁、数据库静态
  加密或安全中心。
- 旧版 Dump Editor/DiffTool 因个别历史功能尚未完全等价而保留兼容入口，未盲目删除。
- 实体 NFC 标签、真实写卡及跨设备硬件行为不在本轮模拟器验收范围；后续版本研发需另行授权。

---

## [v1.4.0] - 2026-12-17 (兼容性与性能, versionCode 82)

> 正式稳定版（`V1_4_0_RELEASED`）：**MCT Kotlin v1.4.0（4.3.1）— Compatibility & Performance**。
> 本版不新增功能、不修改 NFC 核心、不启用 R8，重点修复数据可靠性问题并降低资料库批量处理开销，
> 同时完善旧 Android / 小屏兼容与简体中文、繁体中文、英文支持。保持既有资料库、备份与历史升级兼容。
> 正式发布页：<https://github.com/ljj13/MCT-Kotlin-Rebuild/releases/tag/v1.4.0>。

### 性能

- **1000 条资料批量处理耗时减少约 22%**：同一 Android 16 软件渲染模拟器、合成资料库、Debug
  instrumentation，v1.3.0 与 v1.4.0 各 3 轮交替 A/B；批量工作流（创建并写入文件 / SHA-256 / DB、
  列表读取、批量重命名全部、缺失文件扫描）中位总耗时 **44,040 → 34,366 ms（-22.0%）**。
  同组批量重命名中位耗时 6,241 → 4,962 ms（-20.5%），文件完整性缺失扫描 166 → 98 ms（-41.0%）。
- n=100 / 500 的合计中位耗时分别减少 18.2% / 21.3%，重命名减少 34.3% / 29.8%；n=500 缺失扫描
  减少 51.6%。列表读取绝对值小、噪声大（n=100 显示回退），不宣称稳定提速；n=100 缺失扫描仅
  31 → 24 ms，样本波动大，不单独宣称收益。**以上均为模拟器 A/B 趋势，不是真机或低端设备 SLA，
  不夸大真机收益；**API 35 启动差异在波动范围内，结论为基本持平，不宣称提速。
- 批量重命名改为 `CardDao.renameActive` 单条条件更新，只改名称与时间，避免整卡读改写覆盖并发修改；
  资料库列表改用 SQL 聚合投影，不再加载全部历史快照；路径规范化结果复用，SHA-256 十六进制编码
  避免逐字节 `String.format` 分配。

### 修复与可靠性

- **修复加密备份写入失败**：`BackupArchive` 在 `ZipOutputStream.close()` 已关闭底层流后仍对旧
  `fileOut.fd` 同步，设备端创建备份时抛出 `SyncFailedException`；现于关闭 ZIP 后通过
  `FileOutputStream(target, true)` 的新文件描述符 `sync()`，并保留取消传播、失败封装及新增 JVM 回归。
- **改善专业编辑器草稿保护**：草稿写盘移出 `EditorViewModel.onCleared()` 主线程路径，交给受控
  应用级协程；草稿以临时文件原子替换，写入中断/失败保留上一份有效草稿，损坏草稿隔离，过期清理
  仅作用于草稿目录，并检测源文件外部修改/缺失；强制停止进程后可从草稿恢复。
- 去除生命周期不受限 ViewModel 对 Activity Context 的长期持有，PendingIntent 使用显式可变性安全
  构造；Diff 2.0 与分析导出请求一次性消费，避免重组/旋转重复触发。

### 兼容性与国际化

- **旧 Android 与小屏布局**：修复 API 23 小屏下旧 Compose 测试视口假设，并修复 KeyMap 创建页真实
  布局缺陷——整页可滚动、列表保留可视高度，勾选与长列表滚动恢复正常；未删除断言、未改 NFC/写卡
  业务逻辑。收紧 Android 12+ 导出规则，NFC 标记为可选，声明 `dataExtractionRules`、
  `fullBackupContent=false`，保留 `allowBackup=false`，补充单色启动图标；HCE 诊断仅保留于 Debug。
- **增强简体中文、繁体中文及英文支持**：新增 **288 个键 × 3 语言 = 864 条**资源，覆盖资料库
  详情/备份/回收站/迁入/比对、专业编辑器、Diff 2.0、HCE 诊断；脱敏报告标题、章节、字段、表头、
  占位符与 HTML/Markdown 正文按 Locale 输出三语；修正默认英文资源误置中文。

### 质量与发布

- **Lint 警告由 158 项降低至 91 项**（0 errors，净减少 67；UnusedResources 清零，未 suppress）。
- 最终 JVM **27 suites / 223 tests** 全通过；API 36 instrumentation **86/86**；API 23 在布局修复
  提交上全量 **86/86**、最终提交 `a8fcfd5` 定向回归 **9/9**；API 21/23/29/31/35/36 完成代表性
  运行检查（合成数据模拟器，不等同实体 NFC/写卡全量验收）。
- **保持兼容**：Room schema v2、`.mctbackup` 格式版本 1 不变；正式 v1.3.0 覆盖升级至正式签名
  v1.4.0 前后资料库数据库与快照哈希一致，v1.3 加密备份在 v1.4 恢复、v1.4 加密备份 round-trip、
  编辑器草稿恢复均实测通过。R8 保持 `minifyEnabled=false` / `shrinkResources=false`（DEFERRED）。
- 正式签名产物 `MCT-Kotlin-v1.4.0.apk`（版 1.4.0 / 82）复用最终源码 `a8fcfd5` 的已验收签名包，
  生产证书与历史正式版一致，V1+V2 签名验证通过；发布与下载回验证据见 `TASK_REPORT.md`。

---

## [v1.3.0] - 2026-12-17 (文件管理与专业分析, versionCode 81)

> 正式稳定版（`V1_3_0_RELEASED`）：在资料库与专业编辑器基础上加入文件管理批量工作流、
> 只读本地分析工作台与统一脱敏报告中心。离线运行，不新增网络能力，不修改 NFC 读写核心。

### 新增

- **资料库工作台**：列表/网格、多选/全选/反选，高级搜索、组合筛选与排序，分组/标签/备注管理，
  批量重命名、导入/导出、删除/回收站恢复/彻底清除，进度与取消反馈。
- **重复与完整性**：SHA-256 重复组检测、文件缺失/不可读/哈希不一致提示；疑似重复仅提示，不自动删除。
- **本地文件分析**：复用 `DumpDocumentCodec` / `M1Semantics` / `EditorDiffer`，提供格式校验、
  容量/扇区/块证据统计、健康与历史趋势、批量分析任务列表及汇总。
- **专业报告中心**：单文件、完整性、历史快照差异与批量报告，支持预览及 HTML / PDF / Markdown / JSON 导出；
  默认脱敏，不输出原始凭据、完整 UID 或密钥。
- **安全导出**：解析后的报告通过 SAF 系统文件选择器保存/分享；导出使用临时文件并通过 FileProvider 提供。

### 修复与加固

- 批量任务改用 `CoroutineStart.LAZY` 启动并按 Job 身份保护状态，取消采用协作式标记，
  避免取消丢失已完成计数；失败或取消时资料库批量操作仅清理 `succeededIds` 对应选择项。
- 导入保存期间锁定回顾状态，取消/失败保留待确认条目，成功后才清空，防止重复保存。
- 重命名预览与实际执行使用同一 UI 顺序及保留名称集合；新资料分组选择不再丢失。
- 二进制 `.mfd` 快照 Diff 通过标准容量精确转换块行，不再按 UTF-8 解码；非标准容量明确拒绝，不猜测补齐。
- 报告 PDF 文本换行移除 API 24 依赖，兼容 minSdk 21。
- ZIP 导出失败/取消清理临时文件；分析导出请求一次性消费，避免重组/旋转重复拉起选择器。
- 资料库批量写入的元数据与标签关联在同一事务内提交；新文件管理、批量与分析界面文案补齐简体中文、繁体中文及英文资源。

### 测试

- JVM 单元测试全量通过，新增二进制镜像转换与 Diff 回归测试。
- Android instrumentation 覆盖资料库批量失败/取消、标签 REMOVE 不创建未知标签与 P22 UI 工作台。
- Debug Lint 0 errors；版本 `1.3.0`（81），JVM 全量单测与 Android 16 模拟器 instrumentation 全部通过，文档同步至正式发布状态。

---

## [v1.2.0] - 2026-12-16 (Professional Editor 大版本, versionCode 80)

> 里程碑版本：在 v1.1.0 Card Library 基础上引入独立的专业编辑器内核，把 Dump 编辑从
> 「整段文本编辑」升级为「有文档模型、可撤销、可恢复、与资料库联动的本地编辑会话」。
> 全部能力离线运行，不新增网络权限、不上传任何数据、不执行真实写卡。

### 新增

- **编辑器文档模型**：`EditorDocument / EditorBlock / EditorSector / EditorSelection / EditorPosition`，
  保留未读块（UNKNOWN）、厂商块、结构异常等状态，渲染与编辑均不把未知数据当作 `0x00`。
- **专业编辑器页面**：偏移 + HEX + ASCII 三栏视图、扇区/块标题、当前选区高亮、修改块标记、
  只读/可编辑切换、按屏宽自适应每行字节数（8/16）。
- **撤销与重做**：有界命令历史（200 步 / 10 万字节差量），支持连续编辑、整段粘贴、
  恢复初始状态，保存后重置脏基准并清空历史。
- **草稿保护**：编辑中每 8 秒自动落盘草稿（`AtomicFileStore` + `fsync`），异常退出后可从
  草稿列表恢复，退出前二次确认，保存成功后自动清理草稿。
- **结构总览**：扇区网格 + 块角色（数据/值块/Trailer/厂商），点击跳转到编辑器对应位置。
- **搜索与定位**：HEX / ASCII 搜索（含匹配计数、上一个/下一个）、偏移跳转、扇区跳转、块跳转。
- **数据解释**：HEX/ASCII/Binary/无符号/有符号/大小端数值与字节长度，仅作通用格式展示。
- **资料库联动**：Card Library 快照可直接在编辑器中打开（当前快照可编辑、历史快照只读），
  另存为新版本时复用 `LibraryRepository.addSnapshotFromText`（SHA-256 去重、事务、不可变历史）。
- **首页入口**：新增「专业编辑器」卡片，可直接打开本地 Dump 文件。

### 修复

- 修复 `EditorViewModel.openFromLines` 忽略调用方 `readOnly` 意图的问题：此前非资料库文档传入
  只读标记会被静默降级为可编辑；同时修正当前快照被误锁为「历史快照必须保持只读」的问题，
  现在仅只读的历史快照会被锁定。

### 测试

- JVM 单元测试 147 项全通过（新增 `EditorCoreTest` 12 项：解析往返、未读保留、trailer 只读、
  撤销重做、搜索、解释、结构构建、脏基准）。
- Android instrumentation 新增 `EditorSmokeTest`（合成 1K dump 打开、HEX 渲染、只读标记）。

### 说明

- 原「本轮未重建 Diff 页面」说明已由下方 P21.1 补全取代：Diff 2.0 基于 `M1Differ / MCDiffUtils` 的
  SAME / CHANGED / UNKNOWN / ONE_SIDED 语义独立实现，旧 DiffTool 保留。
- 未实现应用锁与数据库静态加密，相关文档已同步更正，不再宣称支持。

### P21.1 补全（Diff 2.0 / Data Inspector / 编辑器体验）

- **Diff 2.0**：新增只读 `Diff2Activity`（`editor/diff/`），支持本地文件或资料库历史快照作为 A/B 两侧；
  HEX/ASCII 对照、变化字节高亮、差异统计（相同/变化/未知/单侧、变化字节、值块变化、AC 变化）、
  「仅显示差异」与按扇区筛选、上一处/下一处跳转（列表自动滚动到对应块）；未读取数据保留 UNKNOWN
  而非零值；默认遮蔽 Key A/B 与厂商块 UID（`**`），可手动显示；导出报告始终脱敏。
  旧 DiffTool 保留，入口新增「差异比较 2.0」按钮。
- **Data Inspector**：编辑器解释面板扩展为通用数据解释器（`DataInspector`）：HEX / ASCII / Binary /
  UInt8·16·32·64 / Int8·16·32·64（LE + BE）/ UTF-8（严格解码，非法字节标为不可解释）；
  长度不足或含遮蔽字节时标注原因而不补零；随选区实时刷新、可复制结果；敏感区域（trailer 密钥、
  厂商块 UID）默认以 `**` 遮蔽，可切换显示。
- **编辑器体验**：HEX 列与 ASCII 列共享横向滚动修复对齐；搜索输入 250ms 防抖；草稿记录源文件
  SHA-256，源文件被外部修改时在编辑器顶部提示冲突；`imePadding` 避免软键盘遮挡；
  保存/导出期间以 `busy` 防止重复点击。
- **测试**：JVM 新增 `DataInspectorTest`（9 项）与 `EditorDifferTest`（6 项），JVM 全量 164 项通过；
  instrumentation 新增 `Diff2AndInspectorTest`（3 项：Diff 2.0 汇总/过滤/遮蔽不泄露、仅显示差异开关、
  Data Inspector 数值与遮蔽）。

---

## [v1.1.0] - 2026-12-13 (Card Library 大版本, versionCode 79)

> 里程碑版本：MCT 从「Dump / Key 文件工具」升级为具备本地卡片资料管理、历史版本、加密备份恢复
> 与文件完整性保护的专业工具。所有新能力默认离线运行，不依赖账号、云服务或网络。

### 新增

- **卡片资料库数据层**：Room 2.7.2 + KSP，`cards / snapshots / tags / card_tag / folders / meta`
  六张表，schema 版本 2 带显式迁移（禁止 destructive migration），DB 与文件分离存储。
- **不可变历史快照**：每个快照独立 ID、来源、备注、格式、大小、SHA-256 与诊断摘要；
  编辑保存走「新增版本」，历史版本恢复通过新建当前版本实现，绝不改写旧文件。
- **资料库 UI**：列表（列表/卡片双布局）、搜索（名称/备注/标签）、卡型/分组/收藏筛选、
  五种排序、空/加载/异常状态；详情页含标签、分组、收藏、快照时间线、M1 诊断与任意两快照 Diff。
- **旧文件迁移**：扫描既有 dump 目录、预览、多选导入、完整性校验、同内容识别、同名不去重覆盖，
  可重复执行且非破坏性；旧文件永不自动删除。
- **文件安全**：`AtomicFileStore` 暂存→fsync→原子改名，启动时清理残留临时文件；SHA-256 完整性校验；
  孤立文件 / 丢失文件检测与恢复。
- **回收站**：软删除、删除时间、恢复、确认后彻底删除。
- **加密备份**：`.mctbackup` = magic + 版本头(AAD) + AES-256-GCM 密文，PBKDF2-HMAC-SHA256
  210,000 轮独立随机盐；受认证的 Manifest；密码错误 / 密文篡改一律拒绝；进度、取消与失败清理。
- **备份恢复**：格式/版本/大小校验 → 解密认证 → 预览 → 冲突策略（跳过 / 保留双方 / 去重 / 覆盖）
  → 暂存校验 → 事务提交；路径越界、重复条目、超大解压、伪造 Manifest 全部拦截。
- **应用锁（未包含在 v1.1.0）**：原计划的生物识别 / 设备凭据应用锁在 P20.12 审计中确认**从未落地实现**，
  此前 README 与预发行说明中的相关描述为规划项，已在本版订正；资料库数据依赖应用私有目录与系统沙箱。

### 变更

- 首页新增「卡片资料库」「加密备份」两张入口卡；v1.0.2 的 NFC 状态卡与其余入口保持原样。
- 版本号 `1.0.2 (77)` → `1.1.0 (79)`；About / 首页版本展示仍从 `PackageManager` 运行时读取。

### 修复

- `HomeStatusPresentation.iconRes` 误标 `@StringRes`（实为 drawable），修正为 `@DrawableRes`，lint 归零。

### P20.12 质量收口（数据安全与发布准备）

- **原子替换**：`AtomicFileStore` 不再「先删旧文件再改名」，改为临时文件 + fsync + 原子 rename，
  不支持原子语义时用「旧文件改名备份 → 新文件就位 → 删备份」并支持回滚；新增 6 项故障注入测试。
- **恢复事务**：任何必要快照写入失败即回滚事务并清理已写文件，旧文件只在提交成功后删除。
- **内存占用**：备份 zip 与 AES-GCM 加解密全部改为流式落盘，恢复按条目流式解压，保留 512 MB / 20 000 条目上限。
- **线程化**：SAF 读写与备份/恢复全部移至 `Dispatchers.IO`；备份成功时间只在导出成功后写入。
- **密码学**：PBKDF2 优先平台实现并附 RFC 7914 标准向量、JCE 互操作、篡改/错误密码测试；
  修正"内存清零"的不准确表述。
- **历史 instrumentation**：7 项长期失败用例全部定位并修复（合成测试环境、`startActivitySync` 替代失灵的
  `ActivityScenario` 监视器、Compose 语义节点归属），未删除任何断言；全量 74 用例 0 失败。
- **文档订正**：明确 v1.1.0 **不包含**应用锁；预发行说明中的 SHA-256 占位符替换为真实值。

---

## [v1.0.2] - 2026-12-13 (首页状态卡产品化, versionCode 77)

> 首页顶部「NFC 已就绪」小提示条升级为 GhostLock 风格的大号状态卡。只动首页状态区，读卡、写卡、Dump、M1 诊断与签名流程均未改动。

### 新增

- **统一首页状态模型**：`HomeStatus { Ready, NfcDisabled, Limited, NoHardware }`，由既有 `NfcHardwareState` 映射，UI 不再散落 if-else 拼文案；
- **大号状态卡**：24dp 圆角、状态色底 + 描边、左标题右大图标的"系统概览"样式，就绪绿 / 受限橙 / 不可用红三档语气，浅色与深色主题各一套配色；
- 三支状态图标 `ic_status_check` / `ic_status_alert` / `ic_status_blocked`，受限但硬件存在时复用 NFC 扫描图标。

### 说明

- 设备 / NFC 信息卡按需求取消，首页只表达"NFC 能不能用"，不堆字段；
- MIFARE Classic 没有可靠的静态探测 API，`Ready` 仅表示"NFC 已开且系统声明支持"；
- 读 / 写入口的可用性判据（`nfcState == Ready`）保持不变，既有 testTag（`nfc_status_card`、`btn_*`）全部保留。

### 兼容性

- `versionCode` 77、`versionName` 1.0.2，可直接覆盖 diag.3 安装；About 页仍走运行时版本号读取。

---

## [v1.1.0-diag.3] - 2026-12-12 (预发布：音量键打点, versionCode 76)

> 第二份真机日志（27.4 秒、5 次心跳、0 帧）依旧没有一条打点记录，说明"贴卡时去点屏幕按钮"这个动作在实际操作里不会发生——手在忙。

### 新增

- **音量键打点**：记录期间按音量加/减键即写入一条 `MARK`（`打点（音量键）`），不必去点屏幕；只在记录中拦截，其余时候音量键照常工作；
- 屏幕上的「打点」按钮保留，两种方式等价。

### 说明

- 除诊断页交互外无任何改动；主链路、探针服务、日志格式与 diag.2 完全一致。

### 兼容性

- `versionCode` 76、`versionName` 1.1.0-diag.3，可直接覆盖 diag.2 安装。

---

## [v1.1.0-diag.2] - 2026-12-12 (预发布：让诊断可判读, versionCode 75)

> 基于 diag.1 的首份真机日志（OPPO PLB110 / Android 16，记录窗口仅 8.3 秒、中途没有打点）做的可用性修正。
> 只改诊断页的交互与状态判断，主链路与探针服务行为不变。

### 修复

- **测试 AID 行误报**：`CardEmulation.getAidsForService()` 只是向 NFC 框架索取路由表快照，部分 OEM 栈在服务非当前首选服务、刚安装或刚重启缓存未刷新时返回空，导致「测试 AID 已路由到本应用」显示为不可用，而实际路由是好的。现改为 `AID 已路由 || setPreferredService 注册成功` 两条证据取或，并在行尾区分 `已路由 N` / `服务已注册` / `不可用` 三态。

### 新增

- **「打点」按钮**：每次把手机贴到读卡器前按一下，日志里就留下一条 `MARK` 锚点（附当前累计 RF 帧数），用于区分「贴了但没帧」和「根本没贴」；
- **记录时长选择**：1 分 / 3 分 / 5 分 / 手动（默认 3 分），到点自动结束并保存，避免手动窗口过短导致证据不足。

### 说明

- 上一版日志的判读结论仍然成立但证据偏弱：8.3 秒窗口只覆盖一次心跳，无法排除"期间没有贴卡"。本次建议：选 3 分钟 → 开始记录 → 每次贴卡前按「打点」→ 到点自动保存 → 分享日志。

### 兼容性

- `versionCode` 75、`versionName` 1.1.0-diag.2，可直接覆盖 diag.1 安装。

---

## [v1.1.0-diag.1] - 2026-12-11 (预发布：HCE 帧可达性诊断, versionCode 74)

> 预发布（pre-release），用于在固定安装的 M1 读卡器环境下**留证**：判断读卡器的 14443-3A 帧能否到达 Android 应用层。不承诺任何卡模拟能力，也不改变读卡/写卡/解密主链路。

### 新增

- **HCE 帧诊断页**：主菜单「工具」→「HCE 帧诊断」进入（`ui/hcediag/HceDiagScreen.kt`）。一屏完成「就绪自检 → 开始记录 → 贴卡 → 结束保存 → 分享/另存」，**全程不需要连接电脑**；
- **就绪自检 5 项**：NFC 开关、`android.hardware.nfc.hce` 硬件特性、测试 AID 是否路由到本应用、前台优先服务（`setPreferredService`）是否注册成功、日志目录是否可写；
- **日志落盘**：`filesDir/MifareClassicTool/hce-diag/hce-diag-<时间戳>.log`，逐条记录 `APDU`（到达 HostApduService 的指令）/ `LIFECYCLE`（Service 绑定、链路丢失、取消选择）/ `HEARTBEAT`（记录期间每 5s 一条，用于证明"窗口内确实零帧"）/ `SYSTEM` / `MARK`；
- **纯手机导出**：一键分享（FileProvider，复用既有 `file_provider_paths.xml` 的 `MifareClassicTool/` 目录）或「另存为…」（SAF `CreateDocument`），也可清空屏幕（不影响已保存文件）；
- **探针服务**：`emulation/diag/DiagApduService.kt`（HOST_APDU_SERVICE，AID `F04D4354444941473031` = "MCTDIAG01"，category `other`，不模拟任何卡）；首字节为 `0x60`/`0x61` 时标注为「越过 ISO-DEP 边界的异常帧」，因为那是 M1 认证指令；
- **文案**：`values` / `values-zh` / `values-zh-rTW` 各新增 16 条 `hce_diag_*` 文案。

### 说明

- 诊断页只记录、不模拟：即便收到帧也只回固定 FCI（`6F0C840AF04D43544449414730319000`）以便读卡端不挂死；
- 读卡器固定安装且只有 M1 模式时，**预期结果是长时间窗口内零帧到达**；建议持续记录 3-5 分钟后结束并分享日志，作为"路线 D 不可行"的证据；
- 若日志里真的出现 `APDU` 行，说明有帧越过了 ISO-DEP 边界，属于需要抓 hex 细看的异常发现。

### 兼容性

- `versionCode` 74、`versionName` 1.1.0-diag.1，可直接覆盖安装到 73 之上；除新增诊断页与探针服务外，主链路代码未改动。

---

## [v1.0.1 重发] - 2026-12-11 (移除 P18 HCE 实验线, versionCode 73)

> 本次为 `v1.0.1` 的重发包：`versionName` 保持 `1.0.1`，`versionCode` 由 72 提升至 73，用于替换首发包；首发记录（versionCode 72）保留在下方历史中。

Android HCE 仅承载 ISO-DEP/APDU 契约，无法承载 MIFARE Classic 的 14443-3A 认证帧与卡侧 Crypto1 运算，因此"用已知扇区密钥让手机模拟成可解密门禁卡"在协议层不成立。据此移除整条 P18 HCE 实验链路，保留读卡方向的认证与解密能力（`MCReader`）。

### 移除

- **模拟卡代码**：删除 `app/src/main/java/de/syss/MifareClassicTool/emulation/` 整包（`HceEmulationService`、`HceManager`、`ApduDispatcher`、`CommandApdu`/`ApduStatus`、`HceActivity`、`HceScreen`）及 `res/xml/hce_apdu_service.xml`；
- **清单声明**：主清单不再声明 `HOST_APDU_SERVICE` 卡模拟服务与 HCE 控制页，删除仅用于剔除该组件的 `app/src/release/AndroidManifest.xml` 清单覆盖；
- **读卡端模块**：删除独立 `:reader` 测试读卡端模块及 `settings.gradle` 引用；
- **入口与文案**：主菜单移除 HCE 入口与 `isHceUiAvailable()` 可用性探测；`values` / `values-zh` / `values-zh-rTW` 各移除 30 条 `hce_*` 文案；
- **构建脚本**：`build_all.ps1` 移除 `P18` / `Reader` 目标、`:reader` 构建、`dist/experimental` 产物目录与合并清单 HCE 断言，默认目标改为 `Debug`；
- **测试**：随代码删除 `ApduDispatcherTest`（30 例）与 `VersionDisplayConsistencyTest` 中的 HceManager 版本断言；
- **文档与产物**：删除 `P18_1/2/3`、`P18_M1_NATIVE_EMULATION_FEASIBILITY.md`、`docs/p18/` 与 4 个 HCE 实验 APK；保留记录已上线 M1 诊断/Diff 能力的 `P18_M1_1~7` 与 UI 整合报告。

### 验证

- `:app:testDebugUnitTest` 10 个 suite / 93 例全通过（0 失败 0 错误）；
- `:app:assembleDebug`、`:app:assembleRelease`（未签名冒烟，含 `lintVitalRelease`）均构建成功。

## [v1.0.1] - 2026-12-11 (审计修复与 UI 现代化合流, versionCode 72)

本次为 v1.0.0 之后的首个修复版本，基于全量代码审计（`docs/audit/CODE_AUDIT_2026-12-10.md`）按 P0→P1 顺序修复，并合入 P19 UI 现代化。

### 修复（数据与稳定性）

- **[P0] 密钥文件编辑丢改动**：`KeyEditor` 保存前会调用 `checkDumpAndUpdateLines()`，该函数把 `mKeysChanged`/`hasChanges` 复位为 false，导致未保存提示与离开确认全部失效；现已移除误复位，并以 `mSuppressContentChanged` 隔离程序化文本回填；
- **[P0] 中文环境差异摘要崩溃**：`values-zh/strings.xml` 的 `diff_n_changes` 使用非法格式串 `%1`，中文系统格式化时抛 `UnknownFormatConversionException`；已修正为 `%1$d`；
- **[P1] dump 追加破坏文件**：`DumpEditor` 保存时把 `isDump` 取反传入，追加模式会写入非法空行/注释行；已修正第三个参数语义，并新增 `DumpAppendIoTest` 回归；
- **[P1] 不可读扇区保存后丢失**：编辑并保存含 `*` 行的 dump 时，不可读扇区被整段丢弃；现保留原始行并在保存时按原格式回写；
- **[P1] 2K 卡扇区 32-39 读写错误**：`MCReader.readSector` 用 `SIZE_4K` 判断块数，2K 卡 16 块的扩展扇区被当 4 块读取；改用真实 `getBlockCountInSector`；
- **[P1] 值块恢复失败无回滚**：`valueTransferRestore` 中途失败会留下半改写的标签；现失败时回滚原值；
- **[P1] 内置密钥文件被覆盖**：`MainMenu.copyStdKeysFiles` 每次启动覆盖用户编辑过的 `std.keys`；现仅复制缺失文件；
- **[P1] 批量写卡后界面刷新但不完成**：修正 `WriteTag` 每 2 项刷新的进度语义；
- **[P1] 单块写卡主线程 ANR**：写卡与密钥认证移入后台线程并展示进度。

### 修复（UI/交互）

- About 弹窗状态单一来源（`mShowAboutDialogState` 只写不读）；
- `DiffTool` 旋转后丢失已加载 dump：现保存并恢复；
- 删除死代码：未使用的 `MctDangerButton`/`MctConfirmDialog`、未注册的 `DumpEditorPrototype`（含 debug 清单覆盖与测试）；
- P19 UI 现代化：全量 Compose Material 3 迁移（22 个 Activity 中 21 个），统一 `MctTheme`，移除 19 个遗留布局与 5 个遗留菜单资源。

### 构建与发布链路

- 新增 GitHub Actions CI（单测/lint/assembleDebug + 失败上传报告）；
- `assembleRelease` 缺少签名配置时在打包前直接失败，杜绝静默产出未签名 APK（`MCT_ALLOW_UNSIGNED_RELEASE=true` 可显式放行）；
- `build_all.ps1` 的 Release 产物名改为从 `app/build.gradle` 读取 `versionName`，避免版本号与文件名脱节。
- **正式包剔除 P18 实验室组件**：新增 `app/src/release/AndroidManifest.xml` 清单覆盖，release 变体不包含 `HceEmulationService`（HOST_APDU_SERVICE 卡模拟）与 `HceActivity`；主菜单在组件不存在时自动隐藏 HCE 入口；`build_all.ps1` 增加合并清单后置校验（剥离注释后断言无 `HOST_APDU_SERVICE`/`HceEmulationService`），实验能力仅保留在 Debug/P18 包。

### 测试

- JVM 单测 121 例全通过（v1.0.0 为 113 例）；新增 `McDiffUtilsTest`（差异算法 5 例）、`DumpAppendIoTest`（追加语义 3 例）。
## [v1.0.0] - 2026-10-22 (MCT Kotlin v1.0.0 (4.3.1) 正式发布候选, versionCode 71, based on upstream v4.3.1)

> **版本命名说明**：根据项目独立演进规划，正式确立本 Fork 采用独立的版本序列 `1.0.0`，括号内 `(4.3.1)` 标注对齐的上游基线版本。历史文档中规划的 `4.0.0` 与 `4.3.1-modern.1-preview` 均已正式废弃，统一收口为 `MCT Kotlin v1.0.0（4.3.1）`。

### 1. Kotlin 架构完全重构 (Kotlin Migration)
- **100% Kotlin 代码库迁移**：全量 26 个核心业务类、Activity 与工具算法从遗留 Java 完整迁移至 Kotlin 2.2.10，消除了隐式空指针风险，源码净缩减逾 2,800 行；
- **核心算法保真**：`Common`、`MCDiffUtils`、`MCReader` 核心算法全部配备离线 JVM 单元测试基线（`BaselineTest` 18/18 PASS）；
- **反射与序列化契约保护**：所有 Intent Extra 传递（`Array<String>` 形式 Dump、`HashMap` 序列化等）与 Java 互操作注解严格对齐。

### 2. UI 2.0 现代技术工具体系 (KernelSU Style UI 2.0)
- **设计语言演进**：参考 [KernelSU Manager](https://github.com/tiann/KernelSU) 建立紧凑、高对比、层级鲜明的技术工具视觉体系；
- **深色模式层次突破**：告别大面积平铺灰色，引入深沉底色 `#0D1117`、浮层卡片 `#161B22`、浮动弹窗 `#21262D` 与 1dp 精致边框 `#30363D`；
- **全矢量图标库**：新增 15 个标准 Android VectorDrawable（`<vector>`），彻底淘汰 2013 年原版 32x32 模糊低清 PNG 图标；
- **首页响应式重构 (`MainMenu`)**：
  - NFC 状态 Hero 卡片：实时响应硬件开关与仅编辑器模式；
  - 核心读写区域：重构为 2 列纵向居中卡片（高度 104dp），文字横向空间充沛，彻底杜绝折行；
  - 文件管理区域：由狭窄双列重构为单列分组列表（`MctSettingGroup`），完整展示“编辑 / 分析转储文件”与“编辑 / 新建密钥文件”，彻底消除省略号截断；
  - 工具与帮助区域：紧凑 2 列 58dp 卡片，全屏垂直空白削减逾 100dp，标准手机屏幕一屏完整呈现。
- **设置页紧凑列表 (`Preferences`)**：
  - 划分为“日常使用”、“通信与认证”、“显示与语言”三大分组卡片；
  - 设置行间距缩减至 9dp，行高降至 50dp；
  - 复合长标题拆解为短标题与副说明，Switch 独立垂直居中，彻底消除 360dp 窄屏长标题挤压；
  - UID 显示格式改由垂直单选弹窗呈现，彻底解决单行 RadioButton 折行截断。
- **关于界面现代化 (`About`)**：
  - 全新 Compose Material 3 对话框（`MctAboutDialog`），彻底淘汰旧式平台文本弹窗；
  - 修复自适应图标解析闪退缺陷；
  - 明确划分当前重构 Fork 仓库（`ljj13/MCT-Kotlin-Rebuild`）与上游原版（`ikarus23/v4.3.1`），清晰提供 Release 标签与致敬信息。
- **NFC 未开启提示弹窗现代化**：
  - 废除老旧白色系统弹窗，基于 `MctTheme` 重建 24dp 圆角 `MctNfcEnableDialog`，100% 保持转到设置、离线模式、退出应用原有三种业务语义。

### 3. 国际化与语言系统彻底治理 (Localization)
- **首选项语言脱节根治**：抽离纯函数工具类 `LanguageHelper`，增加“跟随系统 (Follow System)”选项，双向联动 `AppCompatDelegate.getApplicationLocales()`，彻底根除“中文系统下打开设置错误显示为 English”的缺陷；
- **历史偏好向下兼容**：保留对历史 `custom_app_language` 索引（`0..6`）的无缝兼容识别，旧用户升级配置不丢失；
- **离线帮助文档中文化 (`help_zh.html`)**：新增全文 8 个大章节的地道简体中文离线文档，排版现代化，保留全部射频专业术语；
- **网页暗色自适应**：重构 `help.html` 与 `help_zh.html`，引入 CSS `@media (prefers-color-scheme: dark)`，消除进入页面时的白屏刺眼；
- **零硬编码中文清理**：清理 Kotlin 源码中 50 余处硬编码字符串，全量接入 `strings.xml` 资源管理。

### 4. 专业编辑器混合架构与安全边界保护
- **生产 DumpEditor 原生冻结**：完全保留生产版原生 `DumpEditor` 布局与多线程编辑逻辑，绝不盲目替换；
- **实验原型隔离**：将 P14 实验性 `DumpEditorPrototype` 隔离至 `src/debug/AndroidManifest.xml`，实测最终 Release Manifest 绝对不暴露实验入口；
- **WriteTag 写入状态机保护**：
  - 保留原生六模式 XML 表单；
  - 冻结写卡状态机、非统一密钥认证时序（写块恒 B→A，写值块失败 B→A，VTR 目的 A→B，写转储按 write-info 编码）；
  - 顶部挂载轻量 M3 `WriteTagShell`，补齐中文化安全警示。

### 5. 测试与质量工程加固
- **JVM 单元测试**：共计 24 项单元测试全部通过（`BaselineTest` 18 项 + `LanguageHelperTest` 6 项）；
- **AndroidTest 编译**：全量 57 个仪器测试方法静态编译通过；
- **真实硬件读卡验收**：继承 P7 与 P15-A 在 OPPO 实体机上完成的 16 扇区/64 块只读闭环测试，转储哈希与官方原版 100% 一致。

### 6. 已知限制与暂未包含功能 (Known Limitations)
- **实体写卡未在此版本进行专项验收**：写卡流程与逻辑完全继承原版代码，但建议用户首次使用时使用专用测试卡并提前备份；
- **R8 资源收缩保持 DEFERRED**：因实测证明 `shrinkResources` 会误剔除动态引用的 `ac_sector_trailer_*` 权限资源，为保证功能稳定性绝对优先，生产 Release 保持 `minifyEnabled = false`；
- **MIUI 仪器测试阻断**：因红米 MIUI `ActivityStarterImpl` 限制，AndroidTest 仪器测试在 MIUI 设备上仍被拦截，不影响普通 APK 正常安装与手动运行；
- **无原生卡模拟功能**：Android 普通应用受底层 HCE 协议（仅限 ISO-DEP/APDU）及 NFC 控制器硬件限制，无法直接模拟 MIFARE Classic 物理卡片。

---

## 历史基线 (Upstream v4.3.1)
- 对应上游官方 Git 提交：`50593d96e9478a4172488b948cd7bc921e31e8ed` (Tag `v4.3.1-kotlin-migration-baseline`)
- 历史变更详见上游原始 [CHANGELOG-upstream.txt](docs/legacy/CHANGELOG-upstream.txt)。
