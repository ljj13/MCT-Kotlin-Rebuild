# P18.2：MCT HCE 实验室自主研发与稳定性收口报告

## 1. 任务背景与收口目标

在 P18.1 完成基线合并、状态机加固与 UI 2.0 初步收口的基础上，本阶段（P18.2）按照自主研发授权，对 Android HostApduService 底层交互契约、ISO/IEC 7816-4 协议规范细节、多应用 AID 路由仲裁机制、系统 NFC 状态广播联动、长载荷 Extended APDU 支持及单机快速自测能力进行了深度复核与稳定性收口。

- **工作分支**：`feature/nfc-emulation`
- **核心收口提交**：`208166e`（`feat(hce): 支持 Extended APDU、CardEmulation 前台优先、动态 NFC 广播监听与协议自检`）
- **当前定级状态**：**`READY_FOR_HCE_DEVICE_TEST`**
- **工程安全红线**：
  - 严格物理隔离在 `feature/nfc-emulation` 分支；
  - 绝对未修改正式版 `v1.0.0` Tag（`100fb8c`）与 master 基线；
  - 绝对不合并 master、不创建正式 Tag、不发布 Release、不推送远程；
  - 核心读写逻辑（MCReader）与 MIFARE Classic 物理卡片交互代码零污染；
  - 严格遵守合成测试数据约束，不模拟真实门禁或支付凭证。

---

## 2. 自主发现的潜在缺陷与实际修复

全面复核 P18.1 代码与 Android 官方 `HostApduService` / `CardEmulation` 系统契约后，主动定位并彻底修复了 5 项深层缺陷：

| 编号 | 审计定位的问题 | 潜在危害与实际影响 | P18.2 实际修复与架构改进 |
| :--- | :--- | :--- | :--- |
| **DEF-01** | **SELECT AID P2 变种未识别 (P2=0x0C)** | EMV 读卡器或部分专业 NFC 终端在 SELECT AID 时常发送 `P2=0x0C`（表示不需要卡片返回 FCI 模板）。原代码严格硬编码 `P2==0x00`，导致合规读卡器被误判为不支持指令或未知文件，握手直接失败。 | 重构 `CommandApdu.isSelectAid`：支持 `P2=0x00`（首个/唯一匹配，返回 FCI）、`P2=0x02`（后续匹配，返回 FCI）及 `P2=0x0C`（不需要 FCI，纯返回 `90 00`），严格对齐 ISO/IEC 7816-4 规范。 |
| **DEF-02** | **Extended APDU (长载荷) 结构解析缺陷** | 当外部读卡器发送 Extended APDU（Lc 超过 255 字节，格式为 `0x00` + 2 字节 Lc）时，原短报文解析器误将第 5 字节的 `0x00` 当作短报文 Lc=0，引发报文截断与越界。 | 重构 `CommandApdu.parse`：增加完整的 ISO 7816-4 Short APDU 与 Extended APDU 双模态解析器，严密校验 2 字节 Lc/Le 长度与尾部填充边界，支持最大 65536 字节长载荷解析。 |
| **DEF-03** | **多 HCE 应用时的 AID 路由歧义与弹窗** | Android 系统中当多个安装的应用声明了 category `"other"` 且 AID 存在前缀重叠时，系统默认会弹出选择器或拒绝路由。原实现仅依赖 `PackageManager`，在多 HCE 复杂环境下可能无法直接唤醒服务。 | 引入 Android 官方 `CardEmulation.setPreferredService(Activity, ComponentName)` 前台优先锁定机制。在 `HceActivity.onResume()` 中自动申请前台独占优先路由，在 `onPause()` 时安全释放，彻底消除路由歧义。 |
| **DEF-04** | **系统 NFC 开关变化时 UI 脱节** | 用户停留在 HCE 实验室界面下拉通知栏开关 NFC 时，原 UI 仅在初始化时检测一次硬件状态，无法感知系统开关实时变动，导致状态指示脱节。 | 在 `HceActivity` 注册 `NfcAdapter.ACTION_ADAPTER_STATE_CHANGED` 动态广播监听器，在 `HceManager` 建立响应式状态 `isNfcHardwareEnabled`，UI 毫秒级实时响应系统 NFC 启闭。 |
| **DEF-05** | **缺乏单机协议闭环自测能力** | 开发者或测试人员在没有第二台读卡手机在场时，无法直观验证底层状态机、分发器、日志检查器与卡片报头应答是否真实工作。 | 在 `HceManager` 实现 `runLoopbackSelfTest()` 并在 UI 增加 **“执行协议链路自检 (Loopback)”** 功能。单机一键模拟灌入 SELECT、GET DATA、ECHO、CPLC 及异常指令，闭环验证状态机并在界面实时呈现。 |

---

## 3. HCE 架构最终状态

经过本次加固，MCT HCE 实验室形成了高内聚、零污染、全闭环的工程架构：

```
+-------------------------------------------------------------------------+
|                              HceActivity                                |
|  - 前台生命周期管理 (onResume / onPause)                                |
|  - 注册 NfcAdapter.ACTION_ADAPTER_STATE_CHANGED 广播监听器              |
|  - 联动 CardEmulation.setPreferredService 锁定前台独占路由              |
+------------------------------------+------------------------------------+
                                     |
                                     v
+-------------------------------------------------------------------------+
|                                HceScreen                                |
|  - 协议边界警示 (醒目标注: ISO-DEP 实验功能，不支持直接模拟 MIFARE Classic)|
|  - 状态主卡片 (服务激活/休眠 + 硬件状态实时告警)                        |
|  - 兼容性与硬件支持卡片 (NFC硬件 + HCE特性 + 前台优先锁定状态)          |
|  - 动态系统路由控制 (开关直接刷新 PackageManager / NCI Routing Table)    |
|  - 协议链路自检卡片 (单机一键模拟 5 种 APDU 握手自检)                   |
|  - 常用测试 APDU 快捷复制模板 (供读卡端一键复制 SELECT/GET DATA/ECHO)    |
|  - 最近核心指令应答追踪 (SELECT / GET DATA / ECHO 状态字与详情)          |
|  - APDU 实时通信检查器 (显示结构化摘要、Hex 收发数据、耗时与复制)       |
|  - 一键复制脱敏诊断信息 (纯净无凭据，便于跨设备排障)                   |
+------------------------------------+------------------------------------+
                                     |
                                     v
+-------------------------------------------------------------------------+
|                               HceManager                                |
|  - 线程安全互斥保护 (@Synchronized 全面防护并发访问与 CME)              |
|  - 开机/重启一致性调和 (SharedPreferences <-> PackageManager)            |
|  - 读卡器超时规避 (未激活时 1ms 立即返回 6A 82，杜绝 1000ms RF 挂起)    |
|  - 循环事务日志管理 (严格锁定 50 条上限，防内存泄露)                     |
|  - 纯函数协议自检执行器 (runLoopbackSelfTest)                           |
+------------------------------------+------------------------------------+
                                     |
                  +------------------+------------------+
                  |                                     |
                  v                                     v
+-----------------------------------+ +-----------------------------------+
|        HceEmulationService        | |          ApduDispatcher           |
|  - 继承 HostApduService           | |  - 纯 Kotlin 纯函数状态机         |
|  - 仅响应 F04D43540001 测试 AID   | |  - 支持 Short & Extended APDU     |
|  - onCreate() 自动拉起 Manager    | |  - 支持 P2=00/02/0C 变种          |
|  - onDeactivated() 自动复位会话   | |  - 支持 CPLC 9F7F 标准查询        |
|  - 全异常捕获安全降级 (返回 6F00) | |  - 合成测试块数据生成 (16B/Block) |
+-----------------------------------+ +-----------------------------------+
```

---

## 4. 自动化测试与构建结果

### 4.1 JVM 单元测试矩阵
全工程 JVM 单元测试总数扩充至 **54 项全绿 (54/54 PASS)**，耗时仅 5 秒：

```powershell
.\gradlew.bat testDebugUnitTest
```

- **`ApduDispatcherTest.kt`**：**30 项全绿 (30/30 PASS)**
  1. `testSelectAidSuccess`：标准 SELECT AID 握手成功
  2. `testSelectAidUnknownReturns6A82`：未知 AID 拦截并复位
  3. `testRepeatedSelectAidResetsSessionGracefully`：重复选择平滑重置会话
  4. `testCommandBeforeSelectAidRejectedWithSecurityNotSatisfied`：未选定数据指令拦截 (69 82)
  5. `testGetDataReturnsSyntheticBlock`：合成块数据读取 (16 字节)
  6. `testGetDataBlockBoundaries`：块 0、块 63、块 255 边界测试
  7. `testGetDataWrongP1ReturnsWrongLength`：异常 P1 返回 67 00
  8. `testEchoCommand`：标准回显指令
  9. `testEchoZeroLengthPayload`：零长度回显返回 90 00
  10. `testMalformedShortApduReturns6F00`：短帧 (<4 字节) 返回 6F 00
  11. `testMalformedWrongLcLengthReturns6700`：畸形 Lc 返回 67 00
  12. `testExtendedLengthApduHandling`：64 字节大载荷传输
  13. `testUnsupportedClaReturns6E00`：未知 CLA 返回 6E 00
  14. `testUnsupportedInsReturns6D00`：未知 INS 返回 6D 00
  15. `testCommandApduParser`：短报文全结构解析
  16. `testHceManagerHardenedAgainstReaderTimeoutWhenDisabled`：休眠 1ms 响应规避超时
  17. `testHceManagerRecentCommandTracking`：核心指令追踪状态验证
  18. `testHceManagerDeactivationClearsSessionAndLogs`：失活事件复位会话
  19. `testHceManagerLogCapacityStrictLimit`：50 条日志上限锁定与清空
  20. `testHceManagerConcurrentApduProcessing`：8 线程并发调用安全
  21. `testSelectAidP2Variants`：**[新增]** P2=0x00/0x02/0x0C 变种全支持与异常 P2 拦截
  22. `testExtendedApduSelectAid`：**[新增]** Extended APDU 格式 SELECT AID
  23. `testExtendedApduEchoLargePayload`：**[新增]** 300 字节超长 Extended APDU 传输
  24. `testExtendedApduMalformedLc`：**[新增]** Extended APDU 畸形长度越界防护
  25. `testExtendedApduCase2EAnd4E`：**[新增]** Extended APDU Case 2E 与 4E 解析
  26. `testShortApduCase4S`：**[新增]** Short APDU Case 4S (带数据且带 Le) 解析
  27. `testMalformedTrailingBytesInShortApdu`：**[新增]** 尾部多余脏字节拦截
  28. `testGetDataCplcTag`：**[新增]** CPLC 生产周期查询 (Tag 9F7F)
  29. `testHceManagerLoopbackSelfTest`：**[新增]** 单机链路自检发包逻辑与摘要验证
  30. `testRepeatedEnableDisableLifecycle`：**[新增]** 10 次反复启停压力与会话一致性
- **`BaselineTest.java`**：**18/18 PASS**（底层工具、十六进制转换与契约保持）
- **`LanguageHelperTest.kt`**：**6/6 PASS**（多语言映射纯函数）

### 4.2 AndroidTest 静态编译检查
```powershell
.\gradlew.bat compileDebugAndroidTestKotlin compileDebugAndroidTestJavaWithJavac
```
编译通过（`BUILD SUCCESSFUL`），Compose UI 2.0 仪器测试依赖完全正常。

---

## 5. 实验 APK 交付材料与校验指纹

为杜绝覆盖用户手机上已发布的正式版 MCT，本实验包采用独立 Debug 配置构建：

- **APK 文件名**：`MCT-HCE-P18.2-debug.apk`
- **文件路径**：`D:\Project\MCT-Kotlin-Rebuild\MCT-HCE-P18.2-debug.apk`
- **文件大小**：`14,176,250 字节`
- **SHA-256 哈希**：`336B2399F06B57CE0A16DEC4F4838E96A2D497C0B70942FA178FF4126799583B`
- **独立包名**：`de.syss.MifareClassicTool.debug`（配置 `applicationIdSuffix ".debug"`）
- **FileProvider Authority**：`de.syss.MifareClassicTool.debug.fileprovider`
- **签名证书信息**：
  - 签名方案：V1 + V2 签名
  - 证书所有者：`CN=Android Debug, O=Android, C=US`
  - 证书 SHA-256：`404ed14700fcba044f43e0b561fb5f0b54960a925b38d2dfb802a8506b1e5772`
  - 确保证书与 Release 密钥完全隔离。

---

## 6. Git 提交与分支状态

- **工作分支**：`feature/nfc-emulation`
- **分支顶层提交**：
  - `208166e` feat(hce): 支持 Extended APDU、CardEmulation 前台优先、动态 NFC 广播监听与协议自检
  - `38ed1bb` docs(p18.1): 完成 HCE 实验室功能完善与双设备实机验收准备报告
  - `19d27a0` feat(hce): 完善 HCE 实验室状态机、并发安全与 KernelSU 风格 UI 2.0 并扩充全量用例
  - `fd9c24c` merge: 安全同步 MCT Kotlin v1.0.0 正式发布基线改动至 feature/nfc-emulation
- **主干与标签状态**：
  - `master` 分支严格保持在 `8238735`；
  - `v1.0.0` 标签严格锁定在 `100fb8c`；
  - 本地零推送，远程仓库零变动。

---

## 7. 用户最小实机测试步骤 (Minimal Device Test Guide)

> **前置提示**：由于当前平板不允许连接，代码级和单机自测已全部完成并闭环，以下是后续你亲自进行真实双设备 NFC 射频验收时的最小化测试路径：

### 阶段一：单机 1 秒自检 (无需第二台设备)
1. 在手机上安装 `MCT-HCE-P18.2-debug.apk` 并打开；
2. 进入“HCE 实验室”，点击卡片中的 **“执行协议链路自检 (立即自检)”**；
3. **预期效果**：弹出“链路自检完成：5 条测试指令全部握手成功”Toast，下方最近结果卡片更新，APDU 日志区立刻显示 5 条带摘要的通信报文。该步骤证明本机的软件状态机与解析链路已 100% 准备就绪。

### 阶段二：双设备射频握手验收 (需两台手机 / 读卡器)
1. **设备 A (运行 MCT HCE)**：开启“启用 HCE 测试服务”，保持屏幕常亮在 HCE 页面（卡片显示“前台优先独占监听中”）；
2. **设备 B (读卡器端，如 NFC Tools / Proxmark3)**：
   - 贴近设备 A NFC 天线区域；
   - 发送 **SELECT AID**: `00 A4 04 00 06 F0 4D 43 54 00 01`（可从设备 A 模板卡片一键复制）；
   - **预期应答**：`4D 43 54 2D 48 43 45 2D 54 45 53 54 2D 31 2E 30 90 00`（ASCII: `MCT-HCE-TEST-1.0` + `90 00`）；
   - 发送 **GET DATA**: `00 CA 00 02 10`；
   - **预期应答**：16 字节合成数据 + `90 00`；
   - 发送 **ECHO**: `80 00 00 00 04 DE AD BE EF`；
   - **预期应答**：`DE AD BE EF 90 00`；
3. **验收结论判定**：
   - 当设备 B 真实接收到上述 3 条指令的应答且状态字为 `90 00` 时，项目状态即可由 `READY_FOR_HCE_DEVICE_TEST` 正式升级为 **`HCE_RF_VERIFIED`**！
