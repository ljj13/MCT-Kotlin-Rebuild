# 文档索引

本目录存放项目文档。代码在 [`Mifare Classic Tool/`](../Mifare%20Classic%20Tool)，构建入口在
[`build_all.ps1`](../build_all.ps1)。

默认分支为 `main`。历史版本请在 [Releases](https://github.com/ljj13/MCT-Kotlin-Rebuild/releases) 中查找。

## 目录

| 目录 | 内容 |
|---|---|
| [`m1/`](m1) | MIFARE Classic 语义诊断体系：专题研究、核心审计、诊断 UI、语义 Diff、异常输入、测试体系与长周期总报告 |
| [`m1ce/`](m1ce/README.md) | 手机侧 M1 软件仿真组件（m1ce）：独立 C 核心 + Crypto1 + NCI 监听传输 + JNI/Java 宿主封装，实验性分支 |
| [`ui/`](ui) | Compose UI 统一化整合报告 |
| [`build/`](build) | [构建与签名指南](build/BUILD_SIGNING_GUIDE.md)、DPAPI 凭据录入脚本 |
| [`experiment/`](experiment) | HCE 帧诊断实验：为什么手机无法模拟 MIFARE Classic |
| [`history/`](history) | 早期长周期任务的原始工作笔记（findings / progress / task_plan，已归档不再维护） |
| [`legacy/`](legacy) | 上游 Java 版 changelog（`CHANGELOG-upstream.txt`） |
| [`screenshots/`](screenshots) | 主要界面截图（Compose 版本） |

## 项目参考

| 文档 | 内容 |
|---|---|
| [`../README.md`](../README.md) | 项目说明（英文） |
| [`../README.zh-CN.md`](../README.zh-CN.md) | 项目说明（简体中文） |
| [繁體中文](../README.zh-TW.md) | 專案說明（繁體中文） |
| [发布验收](../TASK_REPORT.md) | 版本测试、性能数据和已知限制 |
| [SHA256SUMS.txt](../SHA256SUMS.txt) | 正式 APK 校验值 |
| [`../CHANGELOG.md`](../CHANGELOG.md) | 版本变更记录 |
| [`COMPATIBLE_DEVICES.md`](COMPATIBLE_DEVICES.md) | 已知可用的 NFC 设备 |
| [`INCOMPATIBLE_DEVICES.md`](INCOMPATIBLE_DEVICES.md) | 已知无法读取 MIFARE Classic 的设备 |
| [`PRIVACY_POLICY.md`](PRIVACY_POLICY.md) | 隐私政策 |
