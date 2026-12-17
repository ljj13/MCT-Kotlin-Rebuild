# MIFARE Classic Tool — Kotlin 重建版

[![Version](https://img.shields.io/badge/version-v1.4.0%20RC-blue.svg)](https://github.com/ljj13/MCT-Kotlin-Rebuild/releases)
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

**兼容性与性能**（`v1.4.0` 发布候选）

- 资料库摘要改用 SQL 聚合，活动快照批量重命名改为带条件的直接更新；路径规范化与十六进制编码
  减少重复分配，规模基准中批量重命名中位耗时下降约 20%–34%。
- 草稿持久化移出 `onCleared` 主线程路径；生命周期不受限的 ViewModel 不再通过 lazy Repository
  持有 Activity Context。草稿改为原子替换，并增加写入中断保留旧版、损坏草稿和源文件外部修改恢复测试。
- 收紧 Android 12+ exported 规则、NFC 硬件标记为可选、补充单色启动图标及备份排除规则；
  HCE 诊断继续仅在 Debug 变体保留。
- 补充专业编辑器、Diff 2.0、HCE 诊断、资料库详情/备份/回收站/迁入/比对对话框及脱敏报告正文的
  简体中文、繁体中文与英文资源。
- 最终候选检查：JVM 222 项、API 36 Android instrumentation 86 项；并在 API 21、23、29、31、35、36
  完成代表性启动、SAF 或工具检查。Lint 为 0 errors / 91 warnings；Release R8 维持暂缓。
- 当前为未发布候选：版本 `1.4.0`（`82`），尚未合并 `master` 或发布 GitHub Release。实测数据、
  回归结果与遗留限制见 `TASK_REPORT.md`；正式签名交接至 Windows 签名环境。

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
| **v1.4.0 RC** | 82 | 兼容性与性能候选（尚未发布） |
| **v1.3.0** | 81 | 文件管理与专业分析：批量工作流、重复/完整性检查、本地分析、脱敏报告（最新正式版） |
| v1.2.0 | 80 | 专业编辑器：文档模型、撤销/重做、草稿恢复、Diff 2.0、数据解释、资料库联动 |
| v1.1.0 | 79 | 卡片资料库：本地记录、不可变历史、加密备份 |
| v1.0.2 | 77 | 首页状态卡产品化 |
| v1.0.1 | 73 | 审计修复 + UI 现代化 |
| v1.0.0 (4.3.1) | 71 | 首个 Kotlin 重建版 |

- 需要 **Android 5.0（API 21）** 及以上。
- NFC 硬件必须支持 MIFARE Classic，仅有 NFC 功能并不够。参见
  [兼容设备](docs/COMPATIBLE_DEVICES.md) / [不兼容设备](docs/INCOMPATIBLE_DEVICES.md)。
- 正式包使用项目签名密钥，安装前请核对 `SHA256SUMS.txt` 与证书指纹 `1B:5D:A7:2B:...`。
- v1.3.0 已发布为 Latest：[v1.3.0 发布页](https://github.com/ljj13/MCT-Kotlin-Rebuild/releases/tag/v1.3.0)。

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
- 性能基准为纯 JVM 合成数据（1K/4K），未做真机 profile 或 Compose 帧耗时测量。

---

## 许可与致谢

- 原项目：[ikarus23/MifareClassicTool](https://github.com/ikarus23/MifareClassicTool) ——
  Gerhard Klostermeier、SySS GmbH / 阿伦应用技术大学（2012–2024），GPLv3。
- Kotlin 重建：[ljj13/MCT-Kotlin-Rebuild](https://github.com/ljj13/MCT-Kotlin-Rebuild)。
- 许可：[GNU General Public License v3.0](LICENSE.txt)。
