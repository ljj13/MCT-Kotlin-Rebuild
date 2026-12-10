# P18.1：MCT HCE 实验室功能完善与实机验收准备报告

## 1. 任务概述与当前状态

当前 MCT Kotlin `v1.0.0 (4.3.1)` 正式版本已在 GitHub 发布并完成不可变 Tag 归档。本阶段研发完全以本地 `feature/nfc-emulation` 分支为工作上下文，对 P18 阶段探索的 Android Host-based Card Emulation (HCE) 实验模块完成工程级收口、状态机加固、UI 2.0 完善、自动化测试全量覆盖及双设备实机射频测试准备。

- **研发分支**：`feature/nfc-emulation`
- **基线同步提交**：`fd9c24c`（安全合并 `master` / `v1.0.0` 发布基线）
- **功能收口提交**：`19d27a0`
- **交付判定状态**：**`READY_FOR_HCE_DEVICE_TEST`**
  - *注：严格执行工程规范，软件仿真全绿不代表硬件物理射频通信成功。唯有在真实物理设备间完成端到端 APDU 握手后方可升级为 `HCE_RF_VERIFIED`。*
- **基线保护原则**：坚决保护正式发布成果，不修改、不重新打包、不覆盖已发布的 `v1.0.0`；不合并 `master`，不创建正式 Tag，不发布 Release，不推送远程。

---

## 2. 基线检查与分支关系

经 Git 分支拓扑与合并图谱审计：
1. `v1.0.0` Tag 指向提交 `100fb8cd34a7b830bb1f03b41487c0619c163616`（包含 Kotlin 全量迁移与 Compose UI 2.0 正式发布）；
2. `feature/nfc-emulation` 原先由 `7b6538d` 分支检出，包含早期 P18 实验性提交（`88e9a7a`、`a239b8f`、`5b2b445`）；
3. 本阶段通过显式执行 `git merge master`（生成合并提交 `fd9c24c`），将正式发布的 `1.0.0` 版本号、关于对话框配置、多语言翻译及构建脚本安全同步至 `feature/nfc-emulation`，所有历史提交完全保留，历史未被改写。

---

## 3. HCE 核心功能审计与加固明细

对 `HostApduService`、`ApduDispatcher`、`HceManager` 及 `HceScreen` 完成全调用链深度核查与工程级加固：

| 审计项 | 审计现状与缺陷定位 | 加固与修复实现 | 验证手段 |
| :--- | :--- | :--- | :--- |
| **默认禁用与路由隔离** | Manifest 静态声明 `android:enabled="false"` | 安装及开机后 `NfcService` 不解析该 Service，实验专有 AID `F04D43540001` 不进入系统 NFC 路由表 | Merged Manifest 检查 + 启停测试 |
| **读卡器超时规避** | 停用或未激活时若返回 `null`，会导致外部读卡器 1000ms FWT 保护超时 | 禁用状态下接收到 APDU 立即响应 `6A 82` (FILE_NOT_FOUND)，1ms 内阻断外部挂起 | `testHceManagerHardenedAgainstReaderTimeoutWhenDisabled` |
| **开机重启状态一致性** | 进程被杀或系统重启后，若外部射频直接唤醒 Service，`HceManager` 尚未初始化导致状态错乱 | 在 `HceEmulationService.onCreate()` 中主动调用 `HceManager.init(this)`，对齐 `SharedPreferences` 与 `PackageManager` 真实状态 | 重启初始化逻辑审计 + 单元测试 |
| **状态机完备性** | 重复 SELECT AID、未选择即发送数据、破损报文处理 | 严格遵循 ISO/IEC 7816-4 规范：未选择拦截 `69 82`，错误 CLA 返回 `6E 00`，错误 INS 返回 `6D 00`，长度畸形返回 `67 00`，短帧返回 `6F 00` | 20 项全场景用例覆盖 |
| **失活复位** | 射频断开 (`LINK_LOSS`) 或取消选择 (`DESELECTED`) | `onDeactivated(reason)` 触发 `mDispatcher.resetSession()`，重置 `isSelected = false`，记录失活动作日志 | `testHceManagerDeactivationClearsSessionAndLogs` |
| **多线程与并发安全** | Service Binder 线程与 Compose UI 线程并发操作 `mutableStateListOf` 存在 CME 风险 | `HceManager` 与 `ApduDispatcher` 核心方法全部标记 `@Synchronized`，日志容量严格控制在 50 条上限 | `testHceManagerConcurrentApduProcessing` (8线程并发) |
| **敏感信息零记录** | 确保不泄露真实卡片密钥或私有凭据 | 模拟卡仅处理合成报头与测试块数据，所有日志与诊断信息完全脱敏，严禁记录真实 Mifare Classic Key A/B | 诊断生成测试 + 代码静态审计 |

---

## 4. HCE 实验室 UI 2.0 完善成果

严格对齐 MCT KernelSU 风格 UI 2.0 规范，对 `HceScreen` 完成现代化重构：

1. **协议边界警示卡片 (`MctInfoCard`)**：
   - 清晰醒目标注：**“ISO-DEP 实验功能，不支持直接模拟 MIFARE Classic”**；
   - 明确解释 Android 官方 HCE 工作在 ISO-DEP (ISO 14443-4) APDU 协议层，受硬件流密码与系统 NFC 芯片限制，无法直接模拟工作在 ISO 14443-3A 的 MIFARE Classic 物理卡片。
2. **状态指示主卡片 (`MctStatusCard`)**：
   - 动态呈现“HCE 服务已激活 (监听中)”与“HCE 服务已休眠 (关闭中)”状态；
   - 联动系统 NFC 开关，当检测到手机系统 NFC 未开启时给出黄色预警。
3. **Android HCE 兼容性与硬件支持 (`MctSettingGroup`)**：
   - 检测并显示设备原生 NFC 芯片支持状态；
   - 检查 `PackageManager.FEATURE_NFC_HOST_CARD_EMULATION` 原生特性声明；
   - 实时检测系统 NFC 开关状态，若关闭则给出启用指引。
4. **服务动态控制 (`MctSettingGroup` + `Switch`)**：
   - 控制 `PackageManager.setComponentEnabledSetting`，触发 Android 广播刷新底层 NCI Routing Table。
5. **协议参数与测试规范展示**：
   - 标注传输层为 `ISO/IEC 14443-4 (ISO-DEP)`；
   - 标注专有测试 AID 为 `F04D43540001` (Category: other)；
   - 列出支持指令集：`SELECT AID`、`GET DATA`、`ECHO`。
6. **最近核心指令执行结果追踪**：
   - **SELECT AID**：实时记录状态字、AID 匹配状态与执行时间；
   - **GET DATA**：实时记录状态字、数据块编号、载荷长度与执行时间；
   - **ECHO**：实时记录回显状态字、载荷字节数与执行时间。
7. **APDU 实时通信日志检查器 (`MctSectionCard`)**：
   - 等宽字体呈现 APDU 收发原始十六进制数据（`>>` 与 `<<`）；
   - 毫秒级耗时监控；成功指令绿色高亮，异常/错误指令红色高亮；
   - 具备“清空日志”快捷操作，容量上限严格设为 50 条。
8. **复制脱敏诊断信息 (`MctActionButton`)**：
   - 一键将包含手机型号、Android 版本、NFC 硬件状态、HCE 组件路由状态、最近指令应答及近期事务的纯文本诊断报告复制至系统剪贴板，方便跨设备测试取证。

---

## 5. 自动化测试执行报告

全量执行本地 JVM 单元测试与 AndroidTest 编译检查：

```powershell
.\gradlew.bat testDebugUnitTest compileDebugAndroidTestKotlin
```

### 5.1 测试结果统计
- **测试套件总数**：3 个套件
- **JVM 单元测试总用例数**：**44/44 PASS**（耗时 8 秒，0 失败，0 跳过）
  1. `BaselineTest.java`：18/18 PASS（核心工具类与底层编解码）
  2. `LanguageHelperTest.kt`：6/6 PASS（多语言环境映射纯函数）
  3. `ApduDispatcherTest.kt`：20/20 PASS（HCE 协议分发器、会话状态机、边界与并发测试）
- **AndroidTest 静态编译**：全量 UI 2.0 测试用例编译通过（`compileDebugAndroidTestKotlin` SUCCESS）。

### 5.2 ApduDispatcherTest 20 项专项用例清单
1. `testSelectAidSuccess`：验证测试 AID 选择成功并返回报头 `MCT-HCE-TEST-1.0` 与 `90 00`
2. `testSelectAidUnknownReturns6A82`：验证未知 AID 返回 `6A 82` 并复位选择状态
3. `testRepeatedSelectAidResetsSessionGracefully`：验证重复发送 SELECT AID 会话平滑重置
4. `testCommandBeforeSelectAidRejectedWithSecurityNotSatisfied`：验证未选定即发送数据指令拦截返回 `69 82`
5. `testGetDataReturnsSyntheticBlock`：验证标准读取返回 16 字节合成块数据
6. `testGetDataBlockBoundaries`：验证块 0、块 63 及块 255 边界请求
7. `testGetDataWrongP1ReturnsWrongLength`：验证 GET DATA 异常 P1 返回 `67 00`
8. `testEchoCommand`：验证标准回显指令与载荷返回
9. `testEchoZeroLengthPayload`：验证 0 长度载荷回显返回 `90 00`
10. `testMalformedShortApduReturns6F00`：验证短报文（<4 字节）返回 `6F 00`
11. `testMalformedWrongLcLengthReturns6700`：验证声明 Lc 与实际数据长度不符返回 `67 00`
12. `testExtendedLengthApduHandling`：验证 64 字节大载荷传输
13. `testUnsupportedClaReturns6E00`：验证不支持的 CLA 返回 `6E 00`
14. `testUnsupportedInsReturns6D00`：验证不支持的 INS 返回 `6D 00`
15. `testCommandApduParser`：验证 4 字节、5 字节及带数据 APDU 解析器
16. `testHceManagerHardenedAgainstReaderTimeoutWhenDisabled`：验证休眠状态 1ms 返回 `6A 82` 规避读卡器超时
17. `testHceManagerRecentCommandTracking`：验证最近一次 SELECT/GET DATA/ECHO 状态跟踪
18. `testHceManagerDeactivationClearsSessionAndLogs`：验证 LINK_LOSS 与 DESELECTED 失活事件会话复位
19. `testHceManagerLogCapacityStrictLimit`：验证 60 条指令灌入后严格锁定 50 条上限并测试一键清空
20. `testHceManagerConcurrentApduProcessing`：验证 8 线程并发调用下状态一致性与零崩溃

---

## 6. 实验 APK 交付材料与指纹

为避免覆盖已安装的正式版 MCT，本实验包采用独立 Debug 配置构建：

- **产物文件**：`MCT-HCE-P18.1-debug.apk`
- **保存路径**：`D:\Project\MCT-Kotlin-Rebuild\MCT-HCE-P18.1-debug.apk`
- **文件大小**：`12,999,035 字节`
- **SHA-256 哈希**：`D8C2E2A04B2E8168772049B178B1B9931244F11DD1BEC44ECB38CEC10BAF2CE7`
- **应用包名 (Package)**：`de.syss.MifareClassicTool.debug`（配置 `applicationIdSuffix ".debug"`）
- **FileProvider Authority**：`de.syss.MifareClassicTool.debug.fileprovider`
- **签名类型**：Android Debug 证书（绝对不包含正式 Release 签名密钥）
  - 证书所有者：`CN=Android Debug, O=Android, C=US`
  - 证书 SHA-256：`404ed14700fcba044f43e0b561fb5f0b54960a925b38d2dfb802a8506b1e5772`
- **共存性评估**：
  - 正式版包名为 `de.syss.MifareClassicTool`，实验版为 `de.syss.MifareClassicTool.debug`，可在同一台设备上独立并存安装；
  - 正式发布版不含 HCE Service，二者在 Android AID 路由表中无任何冲突。

---

## 7. 双设备实机射频测试指南 (RF Acceptance Guide)

> **安全红线**：本实验仅允许在用户自有的实验手机、授权读卡器及纯合成测试数据下开展。严禁用于模拟任何第三方门禁卡、金融卡或公共交通卡。

### 7.1 设备角色划分
- **设备 A（HCE 卡模拟端 / 目标手机）**：
  - 硬件要求：支持 NFC 且具备 HCE（ISO-DEP）特性的 Android 手机（如红米 Note 12 Turbo 或 OPPO Find X2）；
  - 软件：安装 `MCT-HCE-P18.1-debug.apk`。
- **设备 B（NFC 读卡器端 / 主控设备）**：
  - 选项 1：另一台支持读写 ISO-DEP 标签的 Android 手机，安装 **NFC Tools** 或 **NFC TagInfo**；
  - 选项 2：PC 连接 ACR122U / PN532 读卡器；
  - 选项 3：便携终端（如 Flipper Zero / ChameleonUltra）。

---

### 7.2 实机测试验证步骤

#### 第一步：启动与环境准备（设备 A）
1. 在设备 A 系统设置中确认 **NFC** 已开启，默认付款应用无需更改；
2. 打开 **MCT HCE (Debug)**，进入主菜单点击工具箱中的 **“HCE 实验室”**；
3. 核对界面顶部：
   - 兼容性提示显示：“系统原生支持 HCE (ISO-DEP)”；
   - 点击 **“启用 HCE 测试服务”** 开关，状态卡片变为绿色的 **“HCE 服务已激活 (监听中)”**；
4. 保持设备 A 屏幕点亮并停留在 HCE 实验室界面。

#### 第二步：射频贴近与 SELECT AID（应用握手）
1. 将设备 B 的 NFC 射频天线靠近设备 A 的 NFC 识别区域（通常位于背面上部或摄像头模组旁）；
2. 设备 B 发送 ISO 7816-4 应用选择指令：
   - **Command APDU**: `00 A4 04 00 06 F0 4D 43 54 00 01`
3. **预期结果判断**：
   - 设备 B 接收应答：`4D 43 54 2D 48 43 45 2D 54 45 53 54 2D 31 2E 30 90 00`
   - 设备 B 解析 ASCII 文本：`MCT-HCE-TEST-1.0`，状态字为 `90 00`；
   - 设备 A 界面刷新：最近一次 SELECT 显示 `[9000] AID: F04D43540001 (匹配成功)`，日志新增一条记录。

#### 第三步：GET DATA 验证（合成数据读取）
1. 在保持射频连接状态下，设备 B 发送读取数据块指令（读取 Block 2）：
   - **Command APDU**: `00 CA 00 02 10`
2. **预期结果判断**：
   - 设备 B 接收应答：16 字节合成十六进制数据 + `90 00`；
   - 设备 A 界面刷新：最近一次 GET DATA 显示 `[9000] 块 2 (0x02), 长度: 16B`。

#### 第四步：ECHO / PING 验证（双向回显）
1. 设备 B 发送私有测试回显指令（例如回显 4 字节 `DEADBEEF`）：
   - **Command APDU**: `80 00 00 00 04 DE AD BE EF`
2. **预期结果判断**：
   - 设备 B 接收应答：`DE AD BE EF 90 00`；
   - 设备 A 界面刷新：最近一次 ECHO 显示 `[9000] 回显 4 字节 (DEADBEEF)`。

#### 第五步：异常与超时规避验证
1. **未选择即发送数据**：直接发送 `00 CA 00 02 10`，应立即收到 `69 82`；
2. **错误指令**：发送 `00 B0 00 00 00`，应立即收到 `6D 00`；
3. **停用服务**：在设备 A 关闭“启用 HCE 测试服务”开关，设备 B 再次发送 SELECT AID，应立即在 1ms 内收到 `6A 82`，严禁出现 1000ms 挂起超时。

---

### 7.3 结果判定基准表

| 现象 / 状态字 | 物理含义 | 处理建议 |
| :--- | :--- | :--- |
| **`90 00`** | 通信成功，状态正常 | 记录耗时与回显，验证通过 |
| **`6A 82`** | FILE_NOT_FOUND (未找到应用) | 检查测试 AID 是否拼写为 `F04D43540001`；检查设备 A 开关是否开启 |
| **`69 82`** | SECURITY_NOT_SATISFIED | 必须先发送 SELECT AID，握手成功后才能发送 GET DATA 或 ECHO |
| **`6D 00`** | INS_NOT_SUPPORTED | 该指令未在 HCE 测试沙箱中注册 |
| **`6E 00`** | CLA_NOT_SUPPORTED | 仅支持标准 `0x00` 与测试 `0x80` CLA |
| **`67 00`** | WRONG_LENGTH | 检查 Lc 与实际发送的数据体长度是否一致 |
| **RF 超时 (无响应)** | 物理射频中断或系统睡眠 | 检查设备 A 屏幕是否处于开启状态；微调两台手机贴合位置与角度 |

---

### 7.4 脱敏日志采集与环境复原

1. **采集脱敏诊断报告**：
   - 在设备 A 的 HCE 界面点击 **“复制脱敏诊断信息”** 按钮；
   - 将剪贴板内容直接保存或回传。
2. **通过 PC 抓取 Logcat (可选)**：
   ```bash
   adb logcat -v time -s MctHceService:D HostApduService:D NfcService:D
   ```
3. **环境复原 (恢复原有 NFC 设置)**：
   - 在 HCE 实验室中关闭开关；
   - 或直接执行卸载命令：
     ```bash
     adb uninstall de.syss.MifareClassicTool.debug
     ```
   - 卸载后系统 `NfcService` 自动注销该 AID，不影响手机日常交通卡、门禁卡与银行卡模拟。

---

## 8. 交付结论与状态声明

```
================================================================================
  MCT HCE LAB ENGINEERING CLOSEOUT (P18.1)
  Current Branch : feature/nfc-emulation
  Target Commit  : 19d27a0 (on top of merged v1.0.0 baseline fd9c24c)
  JVM Unit Tests : 44 / 44 PASS (100%)
  AndroidTest    : COMPILED SUCCESSFULLY
  Delivered APK  : MCT-HCE-P18.1-debug.apk
  APK SHA-256    : D8C2E2A04B2E8168772049B178B1B9931244F11DD1BEC44ECB38CEC10BAF2CE7
  Signing Type   : Android Debug Keystore
  Final State    : READY_FOR_HCE_DEVICE_TEST
================================================================================
```

所有代码与材料已完整隔离在 `feature/nfc-emulation` 分支。未修改 master 分支，未改写历史，未创建正式 Tag，未发布 Release，已严格准备就绪，随时供用户进行双设备射频实机通信验收。
