# MIFARE Classic Tool — Kotlin 重建版

[![Version](https://img.shields.io/badge/version-v1.5.0--rc1-blue.svg)](https://github.com/ljj13/MCT-Kotlin-Rebuild/releases)
[![License: GPL v3](https://img.shields.io/badge/license-GPLv3-blue.svg)](LICENSE.txt)
[![Kotlin](https://img.shields.io/badge/kotlin-2.2.10-purple.svg)](https://kotlinlang.org)
[![Compose Material 3](https://img.shields.io/badge/UI-Compose%20Material%203-4285F4.svg)](https://developer.android.com/jetpack/compose)
[![minSdk](https://img.shields.io/badge/minSdk-21%20(Android%205.0)-orange.svg)](https://developer.android.com)

用 **Kotlin + Jetpack Compose Material 3** 重写的 MIFARE Classic 读写分析工具，基于上游 MCT 4.3.1，
保留全部卡片能力与写卡安全状态机。

> 本项目是 [ikarus23/MifareClassicTool](https://github.com/ikarus23/MifareClassicTool)（作者
> Gerhard Klostermeier）的独立现代化分支，遵循 **GPLv3** 协议。

*English: [README.md](README.md)*

---

## 功能

**卡片操作**

- MIFARE Classic 1K / 4K 读卡，字典攻击式密钥扫描（Key A / Key B）。
- 按块写、整 dump 写、出厂格式写、值块加减与恢复。
- 魔术卡（Gen2 / CUID）写块 0、BCC 处理、UID 克隆流程（不对普通卡写块 0）。
- dump 的保存、编辑、分享、比对；密钥文件与 dump 的导入导出。

**分析与工具**

- **M1 语义诊断**：只读、离线，给出容量、访问控制判定、值块、无密钥扇区与脱敏报告导出
  （详见 [docs/m1](docs/m1)）。
- **语义 Diff**：按扇区对齐的 dump 对比，字节级差异高亮。
- **Diff 2.0**（`v1.2.0`）：本地文件或资料库历史快照作为 A/B 两侧，HEX/ASCII 对照、差异高亮、
  差异统计（相同/变化/未知/单侧）、仅显示差异、按扇区筛选、上一处/下一处、默认遮蔽敏感字节、
  导出脱敏报告；未读取块保留 UNKNOWN，不当作零值。
- Tag Info（SAK/ATQA/ATS 矩阵）、BCC 计算、访问控制矩阵、值块编解码、Hex/ASCII/Dec 转换、UID 日志。

**卡片资料库**（`v1.1.0`）

- 仅本地的卡片记录：名称、备注、分组、自定义标签、收藏、访问时间。
- 每张卡不可变的历史快照（`SHA-256` + 诊断摘要），恢复通过新建当前版本实现。
- 搜索/筛选/排序只针对元数据，不索引 dump 内容或密钥。
- 现有 dump 文件非破坏性导入、预览、重复检测；回收站需确认后彻底删除。
- 密码保护的 `.mctbackup` 归档：AES-256-GCM + PBKDF2-HMAC-SHA256（210,000 轮）、
  受认证的清单、恢复前预览与跳过/保留双方/去重/覆盖策略。
- 资料库数据仅存于应用私有目录（`filesDir/library`），无账号、无云端、无网络。
  **应用锁（生物识别/设备凭据）尚未实现**，详见「已知限制」。

**文件管理与专业分析**（`v1.3.0`）

- 资料库工作台：列表/网格、多选/全选/反选，按名称、容量、日期与文件类型排序，组合筛选与高级搜索，
  以及分组、标签、备注、收藏管理；删除、恢复与彻底清除均需明确确认。
- 批量 SAF 导入/导出与人工确认回顾，批量重命名、标签、备注及回收站操作，提供进度展示、
  协作式取消和逐项失败/成功结果反馈。
- 本地只读分析复用现有 dump、M1 与编辑器语义：格式与结构校验，容量/扇区/块证据统计，
  健康状态、历史趋势与批量健康检查；未知数据不判定为损坏或已变化。
- 专业分析与报告中心：单文件、完整性、历史快照差异与批量统计报告，支持预览及
  HTML / PDF / Markdown / JSON 导出；报告默认脱敏，不包含原始凭据、完整 UID 或密钥，且不上传。
- SHA-256 重复检测仅作提示，绝不自动删除疑似重复文件。

**统一体验**（`v1.5.0`，Release Candidate）

- **统一分析中心**：同一只读工作区整合 M1 语义诊断、扇区/块结构与证据计数、文件完整性、历史快照
  统计、本地批量分析和脱敏报告中心；明确区分已知、未知、未读、单侧与异常状态，报告默认脱敏并支持
  HTML / PDF / Markdown / JSON。
- **统一专业编辑器**：通过共享入口打开本地文件、资料库草稿与不可变快照，支持只读预览、搜索跳转、
  结构导航、数据解释、有界撤销/重做与草稿恢复；保存时生成新的资料库版本，不覆盖历史。旧版编辑与
  差异工具在尚未完全等价的部分保留兼容入口。
- **统一 Diff 2.0**：对比本地 SAF 文件、资料库快照或当前编辑器缓冲；HEX/ASCII 对照、相同/变化/
  未知/单侧统计、按扇区筛选、上一处/下一处、默认遮蔽敏感字节，以及脱敏 TXT/HTML/PDF/Markdown/
  JSON 报告。共享解码器遇到不支持的二进制容量会明确拒绝，不再猜测。
- **连贯导航与 UI 3.0**：首页重排主要工作流并恢复最近工作；资料库、卡片详情、编辑器、Diff 与分析
  统一使用 MCT 顶栏、卡片、加载/空/错误/成功状态、确认对话框和间距规范；补齐英文、简体中文和繁体
  中文，并清理旧组件泄漏到英文界面的中文标签。
- **兼容与边界**：Room schema v2、`.mctbackup` v1 与既有 dump 格式不变；NFC 读写核心、写卡状态机
  与访问控制行为未修改；未新增应用锁、数据库加密、卡模拟或凭据复制。R8 继续关闭。候选版验收仅使用
  合成数据与模拟器。

**兼容性与性能**（`v1.4.0`，最新正式稳定版）

- **批量处理提速**：资料库摘要改用 SQL 聚合，活动快照批量重命名改为带条件的单条直接更新；
  路径规范化结果复用，SHA-256 十六进制编码减少重复分配。同一 Android 16 软件渲染模拟器、
  合成数据、Debug instrumentation 的 A/B 对照中，1000 条资料批量工作流中位总耗时由 44.0 s
  降至 34.4 s（约减少 **22%**）；批量重命名中位耗时约减少 20%，缺失文件扫描约减少 41%。
  以上是模拟器观察结果，不等同真机或低端设备 SLA，也不宣称所有设备统一获得同等收益。
- **修复加密备份写入失败**：关闭 ZIP 后改用新的文件描述符同步归档，不再对已关闭旧流执行同步，
  修复设备端创建加密备份时的 `SyncFailedException`；保留取消传播与错误封装，并新增 JVM 回归测试。
- **改善编辑器草稿保护**：草稿写盘移出 `onCleared` 主线程路径，改由受控应用级协程执行；草稿以
  临时文件原子替换，写入中断或失败时保留上一份有效草稿。测试覆盖中断写入、损坏草稿隔离、过期
  清理与源文件外部修改；模拟器实测强制停止进程后可恢复草稿。
- **旧系统兼容与小屏布局**：收紧 Android 12+ exported 规则，NFC 标记为可选，补充备份提取规则
  与单色启动图标；修复 API 23 的旧 Compose 测试视口假设以及 KeyMap 小屏列表被压缩的真实布局
  缺陷。HCE 诊断继续仅在 Debug 保留，未改动 NFC 核心。
- **增强三语支持**：资料库详情/备份/回收站/迁入/比对、专业编辑器、Diff 2.0、HCE 诊断与脱敏
  报告正文补充简体中文、繁体中文和英文资源（每种语言新增 288 个键，另含报告文案），并修正
  默认英文资源中误置的中文。
- **最终验收**：JVM 27 个套件 / 223 项测试全通过；API 36 instrumentation 86/86；API 23 在
  布局修复提交上全量 86/86，最终提交 `a8fcfd5` 定向回归 9/9；API 21/23/29/31/35/36 代表性
  运行检查通过。Lint 为 0 errors / 91 warnings，较 v1.3.0 的 158 项减少 67 项；Release R8
  维持暂缓（`minifyEnabled=false`）。
- **资料库与升级兼容**：Room schema 仍为 v2，`.mctbackup` 格式版本 1 不变。模拟器实测正式
  v1.3.0 覆盖升级到正式签名 v1.4.0 前后资料库数据库与快照哈希一致；v1.3 加密备份可由 v1.4
  恢复，v1.4 加密备份 round-trip 与强制停止后的编辑器草稿恢复均通过。
- **已发布正式稳定版**：版本 `1.4.0`（`82`），Tag `v1.4.0`，正式签名 APK
  `MCT-Kotlin-v1.4.0.apk`。实测数据、证据与限制详见 `TASK_REPORT.md`。

**专业编辑器**（`v1.2.0`）

- 独立文档模型（`EditorDocument / Block / Sector / Selection / History`）：未读块、厂商块、
  结构异常保持区分，未知数据永远不会被渲染或编辑为 `0x00`。
- 偏移 + HEX + ASCII 编辑界面，带扇区/块标题、当前选区、修改标记、只读切换，按屏宽自适应
  每行 8 或 16 字节。
- 有界撤销/重做（200 步或 100,000 变更字节），「恢复打开时状态」，保存后重置脏基准。
- 草稿保护：每 8 秒自动保存到应用私有目录（原子写入 + fsync），进程被杀后可恢复，
  退出前确认，保存成功后清理。
- 结构总览网格（数据/值块/Trailer/厂商）跳转、HEX/ASCII 搜索与命中导航、偏移/扇区/块跳转。
- **数据解释面板**：HEX / ASCII / Binary / UInt8·16·32·64 / Int8·16·32·64（LE + BE）/ UTF-8，
  随选区实时刷新，长度不足不补零，敏感字节默认遮蔽，可复制解释结果。
- 与资料库联动：当前快照可编辑打开，历史快照只读；保存为新快照（不可变历史、`SHA-256` 去重、事务）。

**界面**

- Material 3，深/浅色主题，完整矢量图标。
- 英文 / 简体中文 / 正体中文；应用内离线帮助（WebView）。
- 通过 `AppCompatDelegate` 切换语言，默认跟随系统。

**安全边界（与上游一致，未改动）**

- `WriteTag` 写卡状态机、重试序列与密钥回退逻辑保持冻结。
- `DumpEditor` 保留多线程原生视图内核。
- HCE 相关代码仅存在于 Debug 变体，正式发布包不包含 HCE 服务/页面。

---

## 下载与安装

从 [Releases](https://github.com/ljj13/MCT-Kotlin-Rebuild/releases) 下载：

| 版本 | versionCode | 说明 |
|---|---|---|
| **v1.5.0-rc1** | 83 | **发布候选版** — 统一体验：统一分析中心、专业编辑器与 Diff 2.0 工作流，UI 3.0 导航与组件，三语文案补齐，升级兼容验证 |
| **v1.4.0** | 82 | 最新已发布稳定版 — 兼容性与性能：批量重命名与完整性扫描优化、加密备份写入修复、编辑器草稿保护、旧 Android 与小屏兼容、三语支持增强 |
| **v1.3.0** | 81 | 上一正式版 — 文件管理与专业分析：批量工作流、重复/完整性检查、本地分析、脱敏报告 |
| v1.2.0 | 80 | 专业编辑器：文档模型、撤销/重做、草稿恢复、Diff 2.0、数据解释、资料库联动 |
| v1.1.0 | 79 | 卡片资料库：本地记录、不可变历史、加密备份 |
| v1.0.2 | 77 | 首页状态卡产品化 |
| v1.0.1 | 73 | 审计修复 + UI 现代化 |
| v1.0.0 (4.3.1) | 71 | 首个 Kotlin 重建版 |

- 需要 **Android 5.0（API 21）** 及以上。
- NFC 硬件必须支持 MIFARE Classic，仅有 NFC 功能并不够。参见
  [兼容设备](docs/COMPATIBLE_DEVICES.md) / [不兼容设备](docs/INCOMPATIBLE_DEVICES.md)。
- 正式包使用项目签名密钥，安装前请核对 `SHA256SUMS.txt` 与证书指纹 `1B:5D:A7:2B:...`。
- v1.4.0 仍是最新已发布版本：[v1.4.0 发布页](https://github.com/ljj13/MCT-Kotlin-Rebuild/releases/tag/v1.4.0)；
  v1.5.0 是本地准备的已签名**发布候选版**，尚未正式发布。

---

## 构建

依赖：JDK 17、Android SDK 35、Windows PowerShell 7（辅助脚本）。

```powershell
cd "Mifare Classic Tool"
.\gradlew.bat :app:testDebugUnitTest    # 单元测试
.\gradlew.bat :app:assembleDebug        # 调试包
```

或在仓库根目录使用统一入口：

```powershell
.\build_all.ps1 -Target Debug      # 调试包 + 单元测试
.\build_all.ps1 -Target Release    # 签名正式包
.\build_all.ps1 -Target VerifyOnly # 校验已有产物
```

签名配置见 [docs/build/BUILD_SIGNING_GUIDE.md](docs/build/BUILD_SIGNING_GUIDE.md)
（密钥口令由 Windows DPAPI 加密保存，仓库内不含任何密钥）。

---

## 仓库结构

```
.
├── Mifare Classic Tool/     Android 工程（Gradle：:app、:verifier）
├── docs/                    文档（见 docs/README.md）
│   ├── m1/                  M1 语义诊断系列
│   ├── ui/                  UI 统一化报告
│   ├── build/               构建与签名指南
│   ├── experiment/          HCE 帧诊断实验
│   ├── history/             长周期任务工作笔记
│   ├── legacy/              上游 changelog
│   └── screenshots/         界面截图
├── metadata/                应用商店素材（上游）
├── tools/                   dump / 密钥转换脚本（上游）
├── build_all.ps1            构建与发布入口
├── CHANGELOG.md             版本变更记录
└── SHA256SUMS.txt           发布产物校验值
```

---

## 文档

| 文档 | 内容 |
|---|---|
| [docs/README.md](docs/README.md) | 文档索引 |
| [docs/m1](docs/m1) | M1 语义诊断的研究、审计与阶段报告 |
| [docs/ui](docs/ui) | UI 统一化整合报告 |
| [docs/build/BUILD_SIGNING_GUIDE.md](docs/build/BUILD_SIGNING_GUIDE.md) | 签名、keystore 与 DPAPI 配置 |
| [docs/experiment/hce-frame-diagnosis.md](docs/experiment/hce-frame-diagnosis.md) | 为什么手机无法模拟 MIFARE Classic |
| [docs/PRIVACY_POLICY.md](docs/PRIVACY_POLICY.md) | 隐私政策 |
| [CHANGELOG.md](CHANGELOG.md) | 变更记录（上游历史见 [docs/legacy](docs/legacy)） |

---

## 已知限制

- **未实现应用锁。** 原计划的生物识别/设备凭据锁至今未实现；资料库依赖系统沙箱与应用私有目录保护。
- 备份导出/恢复与 SAF 路径已由单元测试与模拟器验收覆盖，尚未在真实机型上逐项手工走查。
- Data Inspector 的敏感字节遮蔽基于厂商块 UID 与 trailer key 位置，可能偏保守（多遮蔽），不会漏遮蔽。
- v1.4.0 的性能数据来自软件渲染 Android 16 模拟器上的合成数据 A/B 测试（Debug instrumentation），
  仅代表模拟器趋势，不等同真机或低端设备 SLA；启动基本持平，不宣称显著提速。
- 未穷尽测量 Compose 重组计数、Diff 2.0 大文件渲染、全面帧率对比或大文件导出峰值内存；低版本
  覆盖为代表性矩阵，不宣称每个 Android 版本的全部路径或实体 NFC/写卡矩阵均已验收。

---

## 许可与致谢

- 原项目：[ikarus23/MifareClassicTool](https://github.com/ikarus23/MifareClassicTool) ——
  Gerhard Klostermeier、SySS GmbH / 阿伦应用技术大学（2012–2024），GPLv3。
- Kotlin 重建：[ljj13/MCT-Kotlin-Rebuild](https://github.com/ljj13/MCT-Kotlin-Rebuild)。
- 许可：[GNU General Public License v3.0](LICENSE.txt)。
