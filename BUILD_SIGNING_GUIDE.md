# MCT-Kotlin-Rebuild 自动化签名与一键构建系统指南 (P1.1 安全收口版)

本工程已建立长期可维护的自动化签名与一键构建流水线。通过 Windows 11 原生 DPAPI（数据保护接口）实现免交互安全解密，杜绝密码明文入库与硬编码，保证正式版、调试版与实验版严格隔离。

---

## 一、架构设计与安全准则

### 1. 默认安全模式 (最小特权原则)
- 运行 `.\build_all.ps1`（无参数）时，默认仅执行 **`-Target P18`** 开发测试构建，只使用 Android Debug 签名；
- 普通 Debug 变体构建、JVM 单元测试、Reader 测试端编译完全不接触、不读取、不解锁 Release 私钥；
- 只有显式指定 **`-Target Release`** 或 **`-Target TestSign`** 时，脚本才会尝试请求签名私钥。

### 2. 正式发布严格安全门禁 (防非生产包外流)
当指定 `-Target Release` 构建正式生产包时，构建系统内置 3 道硬性安全拦截闸门：
1. **分支合法性拦截**：仅允许在正式发布基线（`master` 或 `release/*`、`hotfix/*`）执行；严禁直接从实验/研发分支（如 `feature/nfc-emulation`）签发正式生产包；
2. **实验组件过滤拦截**：自动扫描主应用 Manifest，若检测到未正式收口的实验组件（如 `HceEmulationService`），立即拒绝构建；
3. **包名与版本审计**：严格校验 `applicationId` 为 `de.syss.MifareClassicTool`（无 `.debug` 后缀）且版本号符合发布规范。

### 3. Windows 11 DPAPI 本地凭据方案与真实威胁模型
- **凭据存储位置**：`%LOCALAPPDATA%\MCT-Signing\keystore_secret.dat`；
- **存储机制**：使用 `[System.Security.Cryptography.ProtectedData]::Protect`，作用域为 `CurrentUser`；
- **能够防御的威胁**：
  1. **跨账户越权访问**：同台电脑上的其他 Windows 用户账户无法解密；
  2. **物理磁盘离线窃取**：硬盘被拆卸、脱机克隆镜像或被其他系统读取时，因缺少 Windows 用户主密钥无法解密；
  3. **代码仓库与 CI 泄露**：私钥密码绝不保存在项目目录中，杜绝了误提交至 Git、GitHub 或公开报告的风险；
  4. **进程参数窥探**：密码仅在内存中瞬时传递给构建进程，绝不通过命令行参数（`-P`）传递，避免被任务管理器或系统命令进程列表捕捉。
- **不能防御的威胁（客观安全事实，不夸大宣传）**：
  - **同用户会话恶意代码**：在当前 Windows 用户登录会话下运行的任何脚本或恶意进程均具备同等权限调用 `ProtectedData.Unprotect`。因此开发者需保持操作系统整体安全卫生，避免运行不可信程序。

### 4. Gradle 进程与环境安全加固 (无常驻守护进程)
- **强制 `--no-daemon`**：所有涉及 Release 签名与凭据操作的构建命令强制附加 `--no-daemon`，并在构建结束后主动执行 `gradlew --stop`，杜绝 Gradle Daemon 在后台常驻闲置时残留敏感内存；
- **进程环境变量双层清零**：在 PowerShell 的 `finally` 保护块中，不仅移除环境变量变量项，同时显式调用 `[System.Environment]::SetEnvironmentVariable` 进行底层进程环境块清零，内存变量同步置空与 GC 回收。

### 5. 严禁静默回退
- 若缺少签名凭据或签名证书指纹校验不匹配，构建系统**立即失败中断并报警**，绝对不会错误回退到 Debug 签名伪造正式包。

### 6. 产物分目录物理隔离与基线保护
- 发布版本产物与实验构建产物严格分目录存放：
  - `dist/release/`：官方正式发布包与对应校验文件；
  - `dist/experimental/`：P18 HCE 模拟端与 Reader 读卡端实验包；
  - `dist/debug/`：主应用 Debug 变体包；
  - `dist/test-sign/`：独立签名验证包（使用专用独立模块 `:verifier`，包名 `de.syss.mct.signing.verifier`，严禁使用生产包名）。
- **根目录保护原则**：根目录下的 `SHA256SUMS.txt` 属于已发布的 `v1.0.0` 不可变历史基线，一键构建系统绝对不会覆盖根目录的 `SHA256SUMS.txt` 与不可变 Git Tag。

---

## 二、首次使用：安全初始化签名凭据

> **特别说明**：为保障长期私钥安全，首次录入必须由用户在本地终端亲自输入，严禁由任何 AI 代填或通过聊天对话明文传递。

在工程根目录打开 PowerShell 终端，执行：

```powershell
.\setup_signing_credentials.ps1
```

执行流程：
1. 终端提示输入 Keystore 访问密码（隐式输入，界面不显示明文）；
2. 脚本在内存中尝试解锁 `G:\Environments\Signing\MCT-Kotlin-release.p12`；
3. 校验提取到的证书 SHA-256 指纹是否严格匹配官方发布密钥：
   `1B:5D:A7:2B:57:85:97:71:A7:51:75:E6:4D:82:54:72:07:5F:C6:01:6A:E6:C1:8F:1B:A5:CE:DE:A4:76:91:04`；
4. 校验通过后，使用 Windows DPAPI 加密存入 `%LOCALAPPDATA%\MCT-Signing\keystore_secret.dat`。

**完成一次性录入后，后续构建无需再次输入密码。**

---

## 三、日常一键构建命令速查

统一构建入口为工程根目录下的 `build_all.ps1`：

### 1. 默认构建 (安全模式，日常推荐)
自动构建 P18 HCE 模拟端与 Reader 读卡端双实验包，仅使用 Debug 签名，不触碰正式私钥：
```powershell
.\build_all.ps1
```
- 输出至 `dist/experimental/` 目录。

### 2. 独立验证自动签名流水线 (TestSign 目标)
在当前研发分支下，使用官方 Release 证书签发一个独立的、非正式发布的验证安装包，全流程验证 DPAPI 解密、自动签名与 `apksigner` 指纹匹配：
```powershell
.\build_all.ps1 -Target TestSign
```
- 输出至 `dist/test-sign/MCT-Signing-Verification.apk`；
- 绝不污染正式发布分支，绝不覆盖正式发布文件。

### 3. 正式发布构建并签名 (生产环境，受分支保护)
必须显式指定 `-Target Release`，且仅允许在 `master` 或发布分支上执行：
```powershell
.\build_all.ps1 -Target Release
```
- 输出至 `dist/release/MCT-Kotlin-v1.0.0.apk`；
- 若在 `feature/nfc-emulation` 分支上执行，将被系统安全拦截并终止。

### 4. 仅构建主应用 Debug 变体包
```powershell
.\build_all.ps1 -Target Debug
```
- 输出至 `dist/debug/MCT-Kotlin-debug.apk`。

### 5. 独立校验已有 APK 文件指纹 (不重新编译)
```powershell
.\build_all.ps1 -Target VerifyOnly
```
- 扫描目录中的全部 APK，独立调用 `apksigner` 验证签名类型与证书 SHA-256 指纹，打印摘要清单。

### 常用修饰参数
- `-SkipTests`：跳过构建前的 JVM 单元测试（如 `.\build_all.ps1 -SkipTests`）；
- `-Clean`：构建前执行 Gradle clean 清理构建缓存。

---

## 四、产物包名与变体隔离矩阵

| 目标名称 | 产物文件名 | 存储子目录 | ApplicationId (包名) | 签名类型 | 用途定位 |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **正式发布版** | `MCT-Kotlin-v1.0.0.apk` | `dist/release/` | `de.syss.MifareClassicTool` | PKCS12 正式签名 | 经审计的主干公开发布 |
| **签名验证包** | `MCT-Signing-Verification.apk` | `dist/test-sign/` | `de.syss.mct.signing.verifier` | PKCS12 正式签名 | 验证自动签名流水线闭环 (独立轻量包，严禁包含生产/实验代码) |
| **主应用调试版** | `MCT-Kotlin-debug.apk` | `dist/debug/` | `de.syss.MifareClassicTool.debug` | Android Debug 签名 | 日常基础功能与 UI 调试 |
| **HCE 模拟端** | `MCT-HCE-P18.3-debug.apk` | `dist/experimental/` | `de.syss.MifareClassicTool.debug` | Android Debug 签名 | 作为实验卡片响应 APDU |
| **HCE 读卡端** | `MCT-HCE-Reader-P18.3-debug.apk` | `dist/experimental/` | `de.syss.mct.hce.reader` | Android Debug 签名 | 作为测试读卡器主动发包 |

所有测试与调试版本均配置了独立的 `applicationId`，**绝对不会覆盖或破坏手机上已安装的正式版 MCT**。

---

## 五、维护与应急指南

1. **重置或更新签名密码**：
   ```powershell
   .\setup_signing_credentials.ps1 -Force
   ```
2. **彻底清除本地保存的凭据**：
   ```powershell
   Remove-Item "$env:LOCALAPPDATA\MCT-Signing\keystore_secret.dat" -Force
   ```
3. **临时环境变量签名构建 (无需 DPAPI 文件)**：
   ```powershell
   $env:MCT_KEYSTORE_PASSWORD = "YourPassword"
   .\build_all.ps1 -Target TestSign
   Remove-Item env:MCT_KEYSTORE_PASSWORD
   ```

---

## 六、最终验收状态 (2026-10-25, 自动签名系统研发收口)

以下结论基于实际执行验证，严格区分"已验证"与"待验证"：

**已实测通过 (PASS)：**
- **TestSign 独立签名闭环**：在 master 主干真实执行（非模拟），DPAPI 解密 → `:verifier:assembleRelease --no-daemon` → apksigner V1+V2 签名 → 证书指纹严格匹配 `1B5DA72B...A4769104`（官方 Release 密钥）→ `apksigner verify --print-certs` 独立复核一致。产物 `dist/test-sign/MCT-Signing-Verification.apk`。
- **签名门禁**：分支白名单（feature/nfc-emulation 上 `-Target Release` 双引擎均被拦截 exit 1）；无凭据时 TestSign 正确拒绝，绝不静默回退。
- **PowerShell 双引擎兼容**：Windows PowerShell 5.1 与 PowerShell 7 下，脚本解析、默认构建（P18）、VerifyOnly 独立校验均通过。
- **无凭据 Release 冒烟**（master）：正确产出 unsigned APK，signingConfigs 不挂接。

**待验证 (PENDING，非 FAIL)：**
- **正式 Release 端到端**（master 上 `.\build_all.ps1 -Target Release` 铸出正式签名 v1.0.0 APK）尚未执行——为避免生成新的正式签名产物而有意推迟，留待实际发版时进行。链路各环节（凭据、signingConfigs、门禁、指纹校验）已分别验证。

**兼容性说明**：本分支构建脚本已同步 Windows PowerShell 5.1 兼容修复（`Add-Type -AssemblyName System.Security`、`[PSCustomObject]` 产物记录），与 master 主干 `e6303a2` 保持一致。
