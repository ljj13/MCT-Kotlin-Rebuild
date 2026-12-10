# P18-A 独立 Android HCE 实验模块实施与安全加固报告 (P18_HCE_POC_REPORT.md)

> 分支：`feature/nfc-emulation`（从 v4.0.0 候选基线创建的独立研发分支）
> 性质：P18 卡模拟演进第一阶段——标准 ISO-DEP 独立 HCE 实验室原型 (Proof of Concept)
> 隔离原则：完全隔离于 MCT 核心读写逻辑 (`MCReader`)，不导入真实门禁密钥，默认处于休眠关闭状态。
> 验证状态：**代码 PoC 完成、单元测试全绿、射频通信待验证**（未连接外部实体 ISO-DEP 读卡器进行双设备射频握手）。

---

## 一、已实现的 HCE 能力与加固架构设计

### 1. 模块化工程架构 (`de.syss.MifareClassicTool.emulation`)
```
emulation/
├── protocol/
│   ├── ApduStatus.kt          # ISO/IEC 7816-4 状态字规范 (9000, 6A82, 6D00, 6E00, 6700, 6982, 6F00)
│   ├── CommandApdu.kt         # 命令 APDU 二进制解析器 (Header, Lc, Data, Le)
│   └── ApduDispatcher.kt      # 专有测试 AID 匹配、会话管理、GET DATA、ECHO 指令分发器
├── hce/
│   ├── HceManager.kt          # 单例状态管控（PackageManager 组件启停、环形日志捕获队列）
│   └── HceEmulationService.kt # 继承 HostApduService 的标准 Android 射频监听服务
└── ui/
    ├── HceScreen.kt           # 基于 MctTheme 的 HCE 实验室界面、状态开关与实时 APDU 探针
    └── HceActivity.kt         # 独立实验 Activity (由工具箱安全调起)
```

### 2. 深度安全加固与默认关闭机制
针对 Android `HostApduService` 的底层路由与超时风险，实施双重防护设计：

1. **第一重防护：系统级组件启停 (PackageManager Component Enablement)**：
   - `AndroidManifest.xml` 中服务显式声明 `android:enabled="false"`，应用安装或重启默认处于系统级禁用状态；
   - Android `NfcService` 的 `RegisteredServicesCache` 在组件禁用时，**根本不会将专有测试 AID (`F04D43540001`) 注册进硬件 NFC 控制器的底层路由表 (NCI Routing Table)**；
   - 彻底避免在日常使用或正常读取实体卡时唤醒 HCE 服务，实现零 CPU 唤醒、零异常耗电与零射频干扰；
   - 仅当用户在“HCE 实验室”界面主动打开开关时，调用 `PackageManager.setComponentEnabledSetting` 动态启用组件。
2. **第二重防护：消除返回 null 引发的读卡器超时风险**：
   - **风险原理**：在 AOSP `HostApduService` 规范中，若 `processCommandApdu` 返回 `null`，系统会认为该服务进入异步挂起处理状态并等待后续调用 `sendResponseApdu`，导致底层射频链路不发送任何应答，外部读卡器的 ISO 14443-4 保护定时器（FWT 500ms~1000ms）超时挂起；
   - **加固实现**：在服务未激活或被意外唤醒时，**坚决不返回 null**，而是立即返回 `6A 82` (FILE_NOT_FOUND) 或 `69 82` (SECURITY_NOT_SATISFIED)；
   - 读卡器在 1ms 内收到标准 ISO 7816-4 错误响应，立即干净利落终止或回退，彻底杜绝读卡器端挂起超时。
3. **会话生命周期与异常状态管理**：
   - 建立 `isSelected` 状态机：所有数据交互指令（`GET DATA`、`ECHO`）必须在成功执行 `SELECT AID` 之后方可处理；未选定前发送直接拒绝（`69 82`）；
   - 支持**重复 SELECT AID**：在同一连接内连续发送 SELECT AID 时，优雅重置会话并重新建立连接；
   - 异常指令过滤：支持长度不匹配校验（`67 00` WRONG_LENGTH）、不支持指令（`6D 00` INS_NOT_SUPPORTED）与非法类校验（`6E 00` CLA_NOT_SUPPORTED）；
   - 服务失活处理：`onDeactivated()` 监听连接丢失 (`LINK_LOSS`) 与被其他应用抢占 (`DESELECTED`)，实时重置会话并捕获日志。

---

## 二、测试验证与全量 JVM 统计

### 1. JVM 纯单元测试全量通过 (`ApduDispatcherTest.kt`)
针对加固逻辑编写了 14 项全覆盖测试用例：
1. `testSelectAidSuccess`: SELECT 测试 AID 成功返回卡信息并进入选定状态（9000）；
2. `testSelectAidUnknownReturns6A82`: 收到未知/其他 AID 时干净拒绝（6A82）；
3. `testRepeatedSelectAidResetsSessionGracefully`: 重复 SELECT 时优雅重置会话；
4. `testCommandBeforeSelectAidRejectedWithSecurityNotSatisfied`: 未执行 SELECT 前发送指令被安全拒绝（6982）；
5. `testGetDataReturnsSyntheticBlock`: 选定状态下 GET DATA 正确返回 16 字节合成数据块；
6. `testGetDataWrongP1ReturnsWrongLength`: GET DATA 异常 P1 参数正确报错（6700）；
7. `testEchoCommand`: ECHO 指令正确回显二进制测试载荷；
8. `testUnsupportedInsReturns6D00`: 未支持的 INS 正确响应 6D00；
9. `testUnsupportedClaReturns6E00`: 非法 CLA 正确响应 6E00；
10. `testMalformedShortApduReturns6F00`: 长度不足 4 字节的破损包返回 6F00；
11. `testMalformedWrongLcLengthReturns6700`: Lc 长度与实际载荷不匹配返回 6700；
12. `testCommandApduParser`: 验证 ISO 7816-4 命令 APDU 变长二进制解析；
13. `testHceManagerHardenedAgainstReaderTimeoutWhenDisabled`: 验证禁用状态下立即返回 6A82 杜绝超时，开启后正常记录；
14. `testHceManagerDeactivationClearsSessionAndLogs`: 验证 LINK_LOSS 与 DESELECTED 失活时正确清除会话并记录事件。

### 2. 工程全量 JVM 测试统计
- `ApduDispatcherTest` (HCE 协议与加固测试)：**14 项 PASS**
- `BaselineTest` (MCT 核心算法与数据结构保真)：**18 项 PASS**
- `LanguageHelperTest` (多语言与旧版偏好兼容)：**6 项 PASS**
- **全工程 JVM 单元测试总计**：**38/38 全部通过 (0 失败, 0 错误, 0 跳过)**。

### 3. 构建与 AndroidTest 编译验证
- `assembleDebug`：**BUILD SUCCESSFUL**，Debug APK 编译打包完全正常；
- `assembleDebugAndroidTest`：**BUILD SUCCESSFUL**，全量 57 项仪器测试静态编译通过。

---

## 三、与 MIFARE Classic 原生模拟的本质区别

本实验模块的成功加固，再次以代码事实证明了普通 Android 应用无法模拟物理 MIFARE Classic：

| 维度 | 本 HCE 实验模块 (已实现) | MIFARE Classic 物理门禁 (技术限制) |
| :--- | :--- | :--- |
| **射频协议层级** | **ISO/IEC 14443-4 (ISO-DEP)** | **ISO/IEC 14443-3A 专有层** |
| **通信语义** | ISO 7816-4 APDU（基于 SELECT AID 路由） | 专有 Crypto1 三轮相互认证（指令 `0x60 / 0x61`） |
| **控制器行为** | NFC 控制器固件（NCI）将数据包转发至 Host CPU | 芯片在底层射频前端直接拦截并丢弃，无法上传至 Android 系统 |
| **UID 输出** | 强制动态随机 UID（`0x08` 开头） | 门禁系统依赖固定的 4 字节 / 7 字节物理卡号 |
| **刷门禁效果** | 可与兼容的自定义 ISO-DEP 读卡器交互 | **无法刷开任何仅支持 Crypto1 的传统实体门禁读卡器** |

---

## 四、验证状态与结论声明

- **当前验证状态**：**代码 PoC 完成、射频通信待验证**；
  - 逻辑层、协议层、会话状态机、异常防护与组件启闭均通过全量自动化单元测试；
  - 由于当前缺少配套的第二个外部物理 ISO-DEP 读卡器设备，射频端对端交互暂未采集空中抓包数据，保持客观诚实。
- **Git 隔离保障**：
  - 本报告及所有 HCE 代码、资源与测试严格留在 **`feature/nfc-emulation`** 独立分支上；
  - 核心分支 `feature/compose-modernization` 与主干绝对不混入任何实验代码，v4.0.0 发布候选保持 100% 纯净。
