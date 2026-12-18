# MCT Kotlin

[English](README.md) · [简体中文](README.zh-CN.md) · [繁體中文](README.zh-TW.md)

MCT Kotlin 是一款离线 Android 工具，用于读取和分析 MIFARE Classic 卡片、管理转储文件。你可以把每次读取保存为快照，随时查看两个版本之间的变化。

**[下载 APK · v1.5.0](https://github.com/ljj13/MCT-Kotlin-Rebuild/releases/download/v1.5.0/MCT-Kotlin-v1.5.0.apk)** · [发布说明](https://github.com/ljj13/MCT-Kotlin-Rebuild/releases/tag/v1.5.0) · [校验文件](https://github.com/ljj13/MCT-Kotlin-Rebuild/releases/download/v1.5.0/SHA256SUMS.txt)

支持 Android 5.0 及以上。没有 NFC 也可使用文件工具。读写实体卡需要设备支持 MIFARE Classic，请仅操作自有或获授权的卡片。

> 从其他版本切换前，请将资料库备份到应用目录外。若签名证书不同，Android 可能拒绝覆盖安装，卸载前请确认备份可用。

<img src="docs/evidence/p24/ui/debug-zh-home.png" width="30%" alt="首页工作台">
<img src="docs/evidence/p24/ui/api36-final-library.png" width="30%" alt="资料库">
<img src="docs/evidence/p24/ui/debug-zh-analysis-result.png" width="30%" alt="分析结果">

## 从文件到报告

- **卡片资料库** 批量导入、查重，用标签整理资料。历史快照始终只读。
- **专业编辑器** 查看 HEX 和 ASCII，搜索字节、恢复草稿，将修改保存为新版本。
- **差异对比** 比较本地文件、资料库快照或尚未保存的编辑内容。未读数据标为未知。
- **分析中心** 检查文件结构和完整性，预览脱敏报告，导出 TXT、HTML、PDF、Markdown 或 JSON。

密码保护适用于导出的 `.mctbackup` 备份。资料库存放在应用私有目录中，分享报告前请核对内容。

## 从源码构建

使用 JDK 17 和 Android SDK 35，在仓库根目录执行以下命令。macOS 和 Linux 用户可在工程目录中使用 `./gradlew`。

```powershell
Set-Location "Mifare Classic Tool"
.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug
```

[文档索引](docs/README.md) · [签名指南](docs/build/BUILD_SIGNING_GUIDE.md) · [设备兼容性](docs/COMPATIBLE_DEVICES.md) · [隐私政策](docs/PRIVACY_POLICY.md) · [更新日志](CHANGELOG.md)

---

本项目独立维护，基于 Gerhard Klostermeier 的 [MIFARE Classic Tool 4.3.1](https://github.com/ikarus23/MifareClassicTool) 开发，使用 Kotlin 和 Jetpack Compose Material 3。 [GPLv3](LICENSE.txt)
