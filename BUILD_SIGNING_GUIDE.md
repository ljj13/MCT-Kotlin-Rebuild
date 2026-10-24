# MCT-Kotlin-Rebuild 自动化签名与一键构建系统指南 (master 主干版, P1.3 最小安全移植)

本工程主干 (master) 已具备长期可维护的自动化签名与一键构建流水线（自 feature/nfc-emulation 最小安全移植，剥离全部 P18 HCE / Reader 未发布实验代码）。通过 Windows 11 原生 DPAPI（数据保护接口）实现免交互安全解密，杜绝密码明文入库与硬编码，保证正式版、调试版与签名验证包严格隔离。

> P18 HCE 模拟、Reader 读卡端等实验性构建仍保留在 `feature/nfc-emulation` 分支，绝不在主干执行。

---

## 一、架构设计与安全准则

### 1. 默认安全模式 (最小特权原则)
- 运行 `.\build_all.ps1`（无参数）时，默认仅执行 **`-Target Debug`** 主应用调试构建，只使用 Android Debug 签名，完全不接触、不读取、不解锁 Release 私钥；
- 只有显式指定 **`-Target Release`** 或 **`-Target TestSign`** 时，脚本才会尝试请求签名私钥。

### 2. 正式发布严格安全门禁 (防非生产包外流)
当指定 `-Target Release` 构建正式生产包时，构建系统内置 2 道硬性安全拦截闸门：
1. **分支合法性拦截**：仅允许在正式发布基线（`master` 或 `release/*`、`hotfix/*`）执行；严禁直接从实验/研发分支（如 `feature/nfc-emulation`）签发正式生产包；
2. **实验组件过滤拦截**：自动扫描主应用 Manifest，若检测到未正式收口的实验组件（如 `HceEmulationService`），立即拒绝构建。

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

### 4. Gradle 进程与环境加固的真实边界 (客观表述，不夸大)
本系统做了以下**尽力而为**的加固，但其边界必须如实说明：
- **`--no-daemon`**：签名构建进程不再复用常驻 Gradle Daemon，构建结束后该 JVM 进程即退出，避免了"Daemon 常驻闲置时凭据残留内存可被后续任务读取"的长期暴露面；
- **`gradlew --stop`**：构建后主动停止可能遗留的 Daemon；
- **进程环境变量清理**：在 `finally` 块中移除 `MCT_KEYSTORE_PASSWORD` / `MCT_SIGNING_PASS` 等进程环境变量，并在构建进程内清空 PowerShell 变量与解密字节数组（`[Array]::Clear`）；
- **[客观边界] 以上措施不能保证 JVM/OS 内存被"彻底清零"**：Java `String` 不可变且 GC 不保证擦除，进程环境块由 OS 在进程退出时回收，页面文件/内存换出等 OS 行为不受本脚本控制。`--no-daemon` + `--stop` 的实际收益是**缩短凭据在内存中的暴露窗口并消除 Daemon 常驻复用风险**，而非"内存彻底清零"。

### 5. 严禁静默回退
- 若缺少签名凭据或签名证书指纹校验不匹配，构建系统**立即失败中断并报警**，绝对不会错误回退到 Debug 签名伪造正式包。

### 6. 产物分目录物理隔离与基线保护
- 发布版本产物与调试构建产物严格分目录存放：
  - `dist/release/`：官方正式发布包与对应校验文件；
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
仅构建主应用 Debug 变体包，使用 Android Debug 签名，不触碰正式私钥：
```powershell
.\build_all.ps1
```
- 输出至 `dist/debug/` 目录。

### 2. 独立验证自动签名流水线 (TestSign 目标)
使用官方 Release 证书签发一个独立的、非正式发布的验证安装包，全流程验证 DPAPI 解密、自动签名与 `apksigner` 指纹匹配：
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
- 若在 `feature/*` 分支上执行，将被系统安全拦截并终止。

### 4. 独立校验已有 APK 文件指纹 (不重新编译)
```powershell
.\build_all.ps1 -Target VerifyOnly
```
- 扫描目录中的全部 APK，独立调用 `apksigner` 验证签名类型与证书 SHA-256 指纹，打印摘要清单。

### 常用修饰参数
- `-SkipTests`：跳过构建前的 JVM 单元测试（如 `.\build_all.ps1 -SkipTests`）；
- `-Clean`：构建前执行 Gradle clean 清理构建缓存。

---

## 四、产物包名与变体隔离矩阵 (master 主干)

| 目标名称 | 产物文件名 | 存储子目录 | ApplicationId (包名) | 签名类型 | 用途定位 |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **正式发布版** | `MCT-Kotlin-v1.0.0.apk` | `dist/release/` | `de.syss.MifareClassicTool` | PKCS12 正式签名 | 经审计的主干公开发布 |
| **签名验证包** | `MCT-Signing-Verification.apk` | `dist/test-sign/` | `de.syss.mct.signing.verifier` | PKCS12 正式签名 | 验证自动签名流水线闭环 (独立轻量包，严禁包含生产/实验代码) |
| **主应用调试版** | `MCT-Kotlin-debug.apk` | `dist/debug/` | `de.syss.MifareClassicTool` | Android Debug 签名 | 日常基础功能与 UI 调试 |

调试版本使用 Android Debug 密钥签名，包名与正式版一致（安装会相互覆盖），请勿在保留正式版的设备上安装调试包。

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
