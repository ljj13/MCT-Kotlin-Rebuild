# MIFARE Classic Tool — Kotlin 重建版

[![Release](https://img.shields.io/badge/release-v1.0.1-blue.svg)](https://github.com/ljj13/MCT-Kotlin-Rebuild/releases)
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
- Tag Info（SAK/ATQA/ATS 矩阵）、BCC 计算、访问控制矩阵、值块编解码、Hex/ASCII/Dec 转换、UID 日志。

**界面**

- Material 3，深/浅色主题，完整矢量图标。
- 英文 / 简体中文 / 正体中文；应用内离线帮助（WebView）。
- 通过 `AppCompatDelegate` 切换语言，默认跟随系统。

**安全边界（与上游一致，未改动）**

- `WriteTag` 写卡状态机、重试序列与密钥回退逻辑保持冻结。
- `DumpEditor` 保留多线程原生视图内核。
- HCE 相关实验为只读观测，不参与正式发布构建。

---

## 下载与安装

从 [Releases](https://github.com/ljj13/MCT-Kotlin-Rebuild/releases) 下载：

| 版本 | versionCode | 说明 |
|---|---|---|
| **v1.0.1** | 73 | 当前正式版：审计修复 + UI 现代化 |
| v1.0.0 (4.3.1) | 71 | 首个 Kotlin 重建版 |

- 需要 **Android 5.0（API 21）** 及以上。
- NFC 硬件必须支持 MIFARE Classic，仅有 NFC 功能并不够。参见
  [兼容设备](docs/COMPATIBLE_DEVICES.md) / [不兼容设备](docs/INCOMPATIBLE_DEVICES.md)。
- 正式包使用项目签名密钥，安装前请核对 `SHA256SUMS.txt` 与证书指纹 `1B:5D:A7:2B:...`。

`master` 分支另外包含一个实验性的 **HCE 帧诊断**页（`工具 → HCE 帧诊断`，versionCode 76），
用于验证"手机为什么无法模拟 M1 卡"。它不属于任何发布版本，结论见 [docs/experiment](docs/experiment)。

---

## 构建

依赖：JDK 17、Android SDK 35、PowerShell 7（辅助脚本）。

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

## 许可与致谢

- 原项目：[ikarus23/MifareClassicTool](https://github.com/ikarus23/MifareClassicTool) ——
  Gerhard Klostermeier、SySS GmbH / 阿伦应用技术大学（2012–2024），GPLv3。
- Kotlin 重建：[ljj13/MCT-Kotlin-Rebuild](https://github.com/ljj13/MCT-Kotlin-Rebuild)。
- 协议：[GNU General Public License v3.0](LICENSE.txt)。
