# MCT-Kotlin-Rebuild 自动化签名与一键构建系统指南

本工程已建立长期可维护的自动化签名与一键构建流水线。通过 Windows 11 原生 DPAPI（数据保护接口）实现免交互安全解密，杜绝密码明文入库与硬编码，保证正式版与实验版严格隔离。

---

## 一、架构设计与安全准则

1. **凭据安全隔离 (Windows 11 DPAPI)**：
   - 密码不在任何 Git 源码、Gradle 构建文件、环境变量或配置文件中明文保存；
   - 首次通过 `setup_signing_credentials.ps1` 录入后，使用 `[System.Security.Cryptography.ProtectedData]` 加密存储在当前 Windows 用户的私有目录：
     `%LOCALAPPDATA%\MCT-Signing\keystore_secret.dat`
   - 作用域限定为 `CurrentUser`：仅当前登录的 Windows 用户能在本台物理机上解密，其他账户、网络请求或克隆仓库均无法访问。
2. **严禁静默回退**：
   - 当执行 Release 构建但本地缺少凭据或签名校验不匹配时，构建系统**立即失败中断并报警**，绝对不会错误回退到 Debug 签名签发正式包。
3. **双重签名验证闸门**：
   - Gradle `signingConfig` 负责在构建时自动集成 V1 + V2 签名；
   - 产出后，构建脚本独立调用 Android SDK 原生 `apksigner verify --verbose --print-certs`，二次比对证书 SHA-256 指纹：
     `1B:5D:A7:2B:57:85:97:71:A7:51:75:E6:4D:82:54:72:07:5F:C6:01:6A:E6:C1:8F:1B:A5:CE:DE:A4:76:91:04`
   - 指纹不符立即销毁未验证产物。
4. **构建签名与发布严格解耦**：
   - 一键构建脚本仅负责编译、签名、验证与生成 `SHA256SUMS.txt`；
   - 未经用户显式授权，绝对不执行 `git tag`、`git push` 或 GitHub Release 操作。

---

## 二、首次使用：安全初始化签名凭据

> **特别说明**：为保障长期私钥安全，首次录入必须由用户在本机终端亲自输入，严禁由任何 AI 代填或明文传递。

在工程根目录打开 PowerShell 终端，执行：

```powershell
.\setup_signing_credentials.ps1
```

执行流程：
1. 终端提示输入 Keystore 访问密码（隐式输入，界面不显示明文）；
2. 脚本自动在内存中尝试解锁 `G:\Environments\Signing\MCT-Kotlin-release.p12`；
3. 校验提取到的证书 SHA-256 指纹是否严格匹配官方发布密钥；
4. 校验通过后，使用 Windows DPAPI 加密存入本地私有目录。

**完成上述一次性操作后，今后执行构建无需再次输入密码。**

---

## 三、日常一键构建命令速查

统一构建入口为工程根目录下的 `build_all.ps1`：

### 1. 全量构建并签名所有产物 (默认)
自动构建正式版 Release（自动签名）、主应用 Debug、P18 HCE 模拟端与 Reader 读卡端共 4 个 APK，并更新校验清单：
```powershell
.\build_all.ps1
```

### 2. 仅构建并签名正式版 Release APK
```powershell
.\build_all.ps1 -Target Release
```
- 输出文件：`MCT-Kotlin-v1.0.0.apk`（保存在根目录及 `dist/` 目录）
- 自动完成 V1+V2 官方私钥签名与 apksigner 验证。

### 3. 仅构建 P18 HCE 模拟端与 Reader 读卡端双实验包
```powershell
.\build_all.ps1 -Target P18
```
- 输出文件：
  - `MCT-HCE-P18.3-debug.apk`（HCE 卡模拟端，包名 `de.syss.MifareClassicTool.debug`）
  - `MCT-HCE-Reader-P18.3-debug.apk`（独立 NFC 读卡测试端，包名 `de.syss.mct.hce.reader`）
- 本命令完全不依赖 Release 私钥，在无发布密码的环境下亦可正常构建。

### 4. 仅构建主应用 Debug 变体 APK
```powershell
.\build_all.ps1 -Target Debug
```
- 输出文件：`dist/MCT-Kotlin-debug.apk`

### 5. 独立校验已有 APK 文件指纹 (不重新编译)
```powershell
.\build_all.ps1 -Target VerifyOnly
```
- 扫描目录中的全部 APK，独立调用 apksigner 验证签名类型与证书 SHA-256 指纹，打印摘要清单。

### 常用修饰参数
- `-SkipTests`：跳过构建前的 JVM 单元测试（如 `.\build_all.ps1 -Target Release -SkipTests`）。
- `-Clean`：构建前执行 Gradle clean 清理构建缓存。

---

## 四、产物包名与变体隔离矩阵

| 目标名称 | 产物文件名 | ApplicationId (包名) | 签名方式 | 用途定位 |
| :--- | :--- | :--- | :--- | :--- |
| **正式发布版** | `MCT-Kotlin-v1.0.0.apk` | `de.syss.MifareClassicTool` | PKCS12 正式签名 | 公开发布与日常主力使用 |
| **主应用调试版** | `MCT-Kotlin-debug.apk` | `de.syss.MifareClassicTool.debug` | Android Debug 签名 | 日常 UI 与基础功能调试 |
| **HCE 模拟端** | `MCT-HCE-P18.3-debug.apk` | `de.syss.MifareClassicTool.debug` | Android Debug 签名 | 作为被测卡片响应 APDU |
| **HCE 读卡端** | `MCT-HCE-Reader-P18.3-debug.apk` | `de.syss.mct.hce.reader` | Android Debug 签名 | 作为测试读卡器主动发包 |

所有测试与调试版本均配置了独立的 `applicationId`，**绝对不会覆盖或损坏手机上已安装的正式版 MCT**。

---

## 五、维护与应急指南

1. **重置或更换签名密码**：
   若后续更改了 Keystore 密码，只需带 `-Force` 参数重新运行初始化：
   ```powershell
   .\setup_signing_credentials.ps1 -Force
   ```
2. **彻底清除本地保存的凭据**：
   删除 `%LOCALAPPDATA%\MCT-Signing\keystore_secret.dat` 文件即可：
   ```powershell
   Remove-Item "$env:LOCALAPPDATA\MCT-Signing\keystore_secret.dat" -Force
   ```
3. **临时 CI / 命令行指定密码构建**：
   脚本支持通过临时进程环境变量传递密码（仅在当前命令行会话有效）：
   ```powershell
   $env:MCT_KEYSTORE_PASSWORD = "YourPassword"
   .\build_all.ps1 -Target Release
   Remove-Item env:MCT_KEYSTORE_PASSWORD
   ```
