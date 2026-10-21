# P18-A 独立 Android HCE 实验模块实施与验证报告 (P18_HCE_POC_REPORT.md)

> 分支：`feature/nfc-emulation`（从 v4.0.0 候选基线创建的独立研发分支）
> 性质：P18 卡模拟演进第一阶段——标准 ISO-DEP 独立 HCE 实验室原型 (Proof of Concept)
> 隔离原则：完全隔离于 MCT 核心读写逻辑 (`MCReader`)，不导入真实门禁密钥，默认处于休眠关闭状态。

---

## 一、已实现的 HCE 能力与架构设计

### 1. 模块化工程架构 (`de.syss.MifareClassicTool.emulation`)
```
emulation/
├── protocol/
│   ├── ApduStatus.kt          # ISO/IEC 7816-4 状态字规范 (9000, 6A82, 6D00, 6E00, 6700, 6F00)
│   ├── CommandApdu.kt         # 命令 APDU 二进制解析器 (Header, Lc, Data, Le)
│   └── ApduDispatcher.kt      # 专有测试 AID 匹配、GET DATA、ECHO 指令分发器
├── hce/
│   ├── HceManager.kt          # 单例状态管控（默认休眠开关、50 条环形日志捕获队列）
│   └── HceEmulationService.kt # 继承 HostApduService 的标准 Android 射频监听服务
└── ui/
    ├── HceScreen.kt           # 基于 MctTheme 的 HCE 实验室界面、状态开关与实时 APDU 探针
    └── HceActivity.kt         # 独立实验 Activity (由工具箱安全调起)
```

### 2. 核心技术特性
1. **专有测试 AID (Application Identifier)**：
   采用 `F04D43540001`（`F0` 为 ISO 7816-5 专有未注册类前缀，`4D4354` 为 ASCII "MCT"，`0001` 为测试子应用 v1）。严格规避任何金融银联、交通联合卡或第三方商业门禁的 AID 冲突；
2. **纯函数 APDU 命令分发体系**：
   - `SELECT AID (00 A4 04 00 06 F04D43540001)`：比对 AID，成功时返回合成标签元数据 `"MCT-HCE-TEST-v4.0"` + `90 00`；非本 AID 返回 `6A 82` (FILE_NOT_FOUND)；
   - `GET DATA (00 CA 00 [Block] 10)`：返回 16 字节合成测试数据块 + `90 00`；
   - `ECHO / PING (80 00 00 00 [Lc] [Data])`：原样回传测试载荷 + `90 00`；
   - 异常指令过滤：不支持指令返回 `6D 00`，不支持类返回 `6E 00`，畸形包返回 `6F 00`；
3. **默认休眠与零污染保护**：
   - `HceManager.isEmulationEnabled` 默认为 `false`；
   - 当开关关闭时，`HceEmulationService.processCommandApdu` 立即返回 `null`，完全忽略任何外部读卡器流量，绝不干扰 MCT 既有的标签读取与读写器生命周期；
4. **实时 APDU 探针与通信监视器**：
   - 包含实时日志捕获列表，高亮展示毫秒级延迟、接收指令（`>> HEX`）与回传状态（`<< HEX 9000`），支持一键清空日志。

---

## 二、测试验证与代码质量

### 1. JVM 纯单元测试验证 (`ApduDispatcherTest.kt`)
针对协议解析与分发器编写了 9 项全覆盖单元测试：
- `testSelectAidSuccess`: SELECT 测试 AID 成功返回卡信息与 9000；
- `testSelectAidUnknownReturns6A82`: 模拟收到 Visa/外部 AID 时正确拒绝返回 6A82；
- `testGetDataReturnsSyntheticBlock`: 成功返回 16 字节合成数据块；
- `testEchoCommand`: 成功回显任意二进制测试载荷；
- `testUnsupportedInsReturns6D00`: 遇到未注册 INS 返回 6D00；
- `testUnsupportedClaReturns6E00`: 遇到非法 CLA 返回 6E00；
- `testMalformedShortApduReturns6F00`: 遇到长度不足 4 字节的破损包返回 6F00；
- `testCommandApduParser`: 验证 ISO 7816-4 协议各种 Lc/Le 变长结构解析；
- `testHceManagerDormantWhenDisabled`: 验证休眠状态下绝对返回 null 且不记日志，激活后正常记录。

**测试结果**：**9/9 PASS**，全工程 JVM 单元测试总数扩充至 **33 项全部通过 (failures=0, errors=0, skipped=0)**。

### 2. 构建与 AndroidTest 编译验证
- `assembleDebug`：**BUILD SUCCESSFUL**，Debug APK 编译打包完全正常；
- `assembleDebugAndroidTest`：**BUILD SUCCESSFUL**，包含主页、设置页与 HCE 声明在内的全量 57 项仪器测试静态编译通过。

---

## 三、与 MIFARE Classic 原生模拟的本质区别

本实验模块的成功实施，进一步以代码事实证实了 Android HCE 与 MIFARE Classic 的不可逾越鸿沟：

| 维度 | 本 HCE 实验模块 (已实现) | MIFARE Classic 物理门禁 (技术限制) |
| :--- | :--- | :--- |
| **射频协议层级** | **ISO/IEC 14443-4 (ISO-DEP)** | **ISO/IEC 14443-3A 专有层** |
| **通信语义** | ISO 7816-4 APDU（基于 SELECT AID 路由） | 专有 Crypto1 三轮相互认证（指令 `0x60 / 0x61`） |
| **控制器行为** | NFC 控制器固件（NCI）将数据包转发至 Host CPU | 芯片在底层射频前端直接拦截并丢弃，无法上传至 Android 系统 |
| **UID 输出** | 强制动态随机 UID（`0x08` 开头） | 门禁系统依赖固定的 4 字节 / 7 字节物理卡号 |
| **刷门禁效果** | 可与兼容的自定义 ISO-DEP 读卡器交互 | **无法刷开任何仅支持 Crypto1 的传统实体门禁读卡器** |

---

## 四、硬件限制与后续投资价值评估

### 1. 硬件时序硬性壁垒
物理卡片在被读卡器场强激活后，必须在微秒级严苛时序内完成 Crypto1 位级状态移位。非实时 Linux/Android 系统上层应用受调度抖动影响，硬件射频前端不开放位级调制控制，**纯软件机身实现 MIFARE Classic 物理卡片模拟在技术层面上已被物理锁死**。

### 2. 投资价值与技术路线决策
- **对原生 HCE 模块的评估**：
  已完成的标准 ISO-DEP HCE 原型（P18-A）已证明了在 Android 上进行安全无害卡模拟实验的可行性。建议保留此 HCE 实验室作为独立技术探索功能，供极客与开发者测试自定义读卡器；
- **对门禁刷卡实际诉求的最佳投资方向**：
  若要真正满足用户“随身携带卡片、直接刷开各类型实体门禁”的诉求，**最优工程投资路线是采纳路线 B（MCT 作为外设模拟器管理前端）**：
  后续大版本通过 BLE 协议对接 **ChameleonUltra (变色龙 Ultra)**，由便携硬件负责射频级 Crypto1 硬件模拟，由手机端 MCT 负责高效率的转储读取、卡包存储与蓝牙下发。既合规安全，又具备极高的现场刷卡成功率。

---

## 五、当前 Git 状态声明

- **当前分支**: `feature/nfc-emulation`
- **基线 Commit**: `7b6538d`（P17-B 候选基线）
- **代码隔离保障**: 所有 HCE 代码、资源与单元测试仅存在于 `feature/nfc-emulation`，未向 `master` 合并，亦未污染 `feature/compose-modernization`，版本边界清晰受控。
