# P18_M1_NATIVE_EMULATION_FEASIBILITY — 原生 MIFARE Classic 手机模拟可行性研究

- 阶段：P18-M1.8（六阶段长周期任务第六阶段，纯研究无代码）
- 日期：2026-10-28
- 目标设备：OPPO Find X8s+（ColorOS 16，NXP PN 系列控制器，oplus_nfc 栈）
- 方法：项目内既有证据（P18_M1_RESEARCH.md 证据链 + p15/oppo logcat）+ 官方文档核查 + 公开资料交叉
- **结论前置：无外设条件下，手机完整模拟原生 MIFARE Classic（AUTH+Crypto1+READ/WRITE）当前不可行；UID 级防冲突伪装在受条件约束下有证据；唯一未经证实的软件通路依赖 NFCC 固件行为，且被时序论证强烈压制。本研究不宣称已实现任何 M1 模拟。**

证据等级标记：`[官方文档]` `[双源]`（本项目内两个独立来源交叉） `[单源-反汇编]` `[推断]`（工程论证） `[未证实]`。

---

## 1. 协议层区分（为什么 ISO-DEP HCE 不是原生 M1 模拟）

一次 MIFARE Classic 交互由四层构成，任何一层缺失都不是 M1：

| 层 | 内容 | 原生 M1 要求 |
|---|---|---|
| L1 RF | 13.56MHz TypeA 106kbps 载波/调制 | NFCC 硬件 |
| L2 防冲突 | REQ→ATQA→UID CLn 级联→SAK 选择 | NFCC listen 态固件 |
| L3 认证 | AUTH(0x60 KeyA/0x61 KeyB) 3 轮 challenge-response + **Crypto1 流加密**（48-bit key，专有 LFSR） | 需逐位时序对齐的 Crypto1 引擎 |
| L4 数据 | READ/WRITE/VALUE 原语（16 字节块，明文被 Crypto1 包裹） | 与 L3 会话状态绑定 |

Android 官方 HCE（`HostApduService`）的定义边界 [官方文档]：*"Cards emulated by this class are based on the NFC-Forum ISO-DEP protocol (based on ISO/IEC 14443-4) and support processing command APDUs as defined in ISO/IEC 7816-4."* —— 即官方 HCE 只提供 L1/L2 的 ISO-DEP 形态 + L4 的 APDU 会话，**没有 M1 的 L3 AUTH/Crypto1，甚至不是 14443-3U 帧格式**。读卡器对"手机 HCE"发起 M1 AUTH 时，请求根本不会到达应用层（路由层即不匹配，见 §2）。把 APDU 模拟称作"M1 模拟"是类别错误。

## 2. Android 平台机制（普通应用能碰到什么）

- **公开 API 面** [官方文档]：HCE 只有 `HostApduService`（ISO-DEP/AID 路由）与 `NfcFCardEmulation`（NFC-F/JIS）。公开 API **不存在**任何配置 ATQA/SAK/UID/14443-3 帧应答的入口。
- **NCI listen routing** [官方文档]（NFC Forum NCI 规范 + NXP PN7160 UM11495）：NFCC 保存一张 DH 配置的 Listen Mode Routing 表，按 technology/protocol/AID 把进入 listen 态的流量路由给 DH（HCE）或 NFCEE（eSE）。**MIFARE Classic 不是 NFC Forum 标准类型，标准 NCI 路由表没有它的条目**；新版 NCI 的"NFCC 自主 tag 模拟"由固件决定支持哪些 tag 类型，同样不含私有的 M1 Crypto1。
- **AOSP 专有 NCI 命令** [官方文档]（source.android.com）：`NCI_ANDROID_GET_CAPS_CMD` 等专有命令面向能力探测与标准参数（如 passive listen 超时），不含 ATQA/SAK/UID 配置。
- **结论 [推断]**：普通应用进程对 L2/L3 的可及性为零；一切原生 M1 通路都必然落在 NFCC 固件或厂商私有 binder 上。

## 3. OPPO Find X8s+ / ColorOS 16 厂商接口边界

来自项目内 P18_M1_RESEARCH.md 证据链（详细来源见该文档 §2/§3）：

| # | 事实 | 等级 |
|---|---|---|
| 3.1 | 欢太钱包门禁功能走 `IVendorNfcAdapter.setHceTypeAConfig(enabled, atqa, sak, uid)`（txn 16）：NFCC 在**防冲突层**直接应答伪造的 ATQA/SAK/UID | [双源] |
| 3.2 | 该方法本身无签名白名单，但 `region_CN` 固件硬拦（国行 Find X8s+ 默认不可用）；RUS 可远程变更 | [单源-反汇编] |
| 3.3 | 底层机制 = NCI 2.0 `RF_SET_CONFIG`（20 02）+ NXP 私有参数 0x30/0x31(ATQA)、0x32(SAK)、0x33(UID)，**无需 OPlus 包装 API 即可复现**（binder 直达 INxpNfcAdapter）；应用自身 HostApduService 是刻意 stub | [双源]（项目内反汇编 + PeronGH gist 公开吻合） |
| 3.4 | **UID/ATQA/SAK 伪装 ≠ M1 模拟**：防冲突层过了之后，读卡器发 AUTH(0x60/0x61)，NFCC 无 Crypto1 引擎参与、host 无 14443-3U 帧通路 → 认证必然失败 | [推断]（协议论证） |
| 3.5 | HCE-F 帧转发基建存在（`NXP_HCEF_CMD_RSP_TIMEOUT_VALUE` / `gIsEmptyRspSentByHceFApk` / 欢太 stub HostApduService）——这是 NFC-F(JIS) 转发的配置线索，**M1 帧能否借此送达 host 未证实** | [单源-反汇编] + [未证实] |
| 3.6 | 真正的数据级 M1 模拟 = eSE 内 MIFARE applet（`MifareCLTRouteSet route=eSE`）：applet 由厂商/TSM 卡管预制，安装需卡管密钥与白名单 OTA | [单源-反汇编]，机制论证 [推断] |
| 3.7 | NXP T4T NFCEE（`doWriteT4tData`，AID D2760000850101）是 Type 4 Tag 模拟，与 M1 无关 | [双源] |
| 3.8 | 项目内 logcat（docs/p15/oppo/fixed-read-logcat.txt）证实 oplus_nfc 栈存在 `NFA_DM_API_RAW_FRAME_EVT`/`HalWrite` 原始帧通路（reader 态），listen 态 M1 帧上行无同类证据 | [单源-实测日志] |

OPlus UID 伪装三件套（若在非 CN 固件验证）：`setABFListenTechMask(0)` → `setHceTypeAConfig(true, atqa, sak, uid)` → 延时 ~200ms → `setABFListenTechMask(4)`。[单源-反汇编]

## 4. 路线证伪清单

| 路线 | 状态 | 依据 |
|---|---|---|
| A. 公开 API HCE 模拟 M1 | **被协议机制否定** | HostApduService=ISO-DEP/14443-4 [官方文档]；M1 是 14443-3U+Crypto1，路由层不匹配 |
| B. OPlus `setHceTypeAConfig` | **仅 UID 级**，国行被 region_CN 硬拦 | §3.1/3.2/3.4 |
| C. Root 后直发 NCI `RF_SET_CONFIG` | **仍仅 UID 级**（0x30-0x33 参数集只覆盖防冲突层），且需 root+固件私有参数 | §3.3/3.4 |
| D. HCE-F 帧转发 + host 软件 Crypto1 | **未证实且时序上极弱**：Crypto1 嵌套状态机需在 ~100µs 级窗内逐位应答，ART/Java/JNI 软件实现无 JIT 实时性保证；Proxmark3 的工程实践同样把 Crypto1/实时通信放在 MCU 固件而非宿主 [第三方佐证] | §3.5 + Proxmark3 架构 |
| E. eSE MIFARE applet | **公开 API 死路**（卡管密钥/白名单 OTA），且属 SE 模拟而非"手机原生" | §3.6 |
| F. 外置可模拟硬件（Proxmark3/Chameleon Ultra 蓝牙桥） | **工程上唯一成熟方案**（非"手机原生"） | RRG RFID Tools 实践 |

**没有一条未证伪的路线能绕开 §1 的 L3**——这是本研究最重要的结构性结论。

## 5. 最小可证伪实验（授权测试设备）

按成本排序，全部只读/隔离环境：

1. **E1（判定路线 B/C 上限）**：非 CN 固件 Find X8s+（或授权测试机）执行三件套伪装 → 用本项目 MCT reader 态或 Proxmark3 侦听：确认 ATQA/SAK/UID 被伪造应答（预期：成立）→ 立即发 AUTH(0x60)：预期无应答/超时 → **一次实验同时证实"UID 级可用"与"L3 缺失"**。
2. **E2（判定路线 D 前提）**：阅卡场景下抓 oplus_nfc logcat（已有 fixed-read-logcat.txt 的抓法），检查 listen 态是否存在 M1 帧（0x60/0x61 密文）上行到 host 的任何 NFA 事件——**若无任何上行通路事件，路线 D 直接证伪**，无需写任何软件。
3. **E3（判定 NFCC 固件能力）**：Root 设备向 PN 控制器发 RF_SET_CONFIG 0x30-0x33 之外的参数探测（仅能力枚举，不写持久配置），确认固件是否暴露任何 14443-3U listen 应答能力——预期：无。

红线对应：E1 仅对自有/授权测试卡与设备；不做门禁系统认证、不复制真实凭证、不改 SELinux/固件持久状态。

## 6. 结论：卡在哪一层，缺什么证据

**可靠证据支持的**：
- 手机（含 Find X8s+）可以在防冲突层伪造 ATQA/SAK/UID（条件：非 CN 固件或 root）——但这只是"卡片身份证复印件"，不是卡。
- Android 官方 HCE 与 M1 模拟处于不同协议层，公开 API 无通路 [官方文档]。

**UID 级模拟与完整 M1 模拟的差距**：L3 Crypto1 认证引擎 + L4 14443-3U 帧会话。前者需要 NFCC 内的硬件/固件 Crypto1（消费级手机固件不暴露），后者需要 NFCC listen 态把 M1 帧路由到 host（无证据存在此通路）。

**被否定的路线**：A（协议层）、E（权限层）。**只是缺少实验证据的路线**：D（依赖 §5-E2 的否定性验证）。**工程可用但非"手机原生"**：F。

**技术上究竟卡在哪**：卡在 NFC 控制器固件层——M1 的 listen 态协议处理（防冲突应答之后的 AUTH 状态机与 Crypto1 数据解密）在 AOSP/HCE/NFCEE 三条标准通路里都没有位置，而消费级 NFCC 固件不为应用暴露它。不修改/不替换固件（红线禁止），这一层就不可及。

**对 MCT 项目的落点**：MCT 的价值路径是 reader 态分析工具（已建成）+ 授权环境下的读卡研究；"无外设原生模拟"不构成可承诺的功能路线，P18 后续不应投入该方向的实现工作。

## 7. 引用

- [Host-based card emulation overview | Android Developers](https://developer.android.com/develop/connectivity/nfc/hce)
- [HostApduService | Android Developers](https://developer.android.com/reference/android/nfc/cardemulation/HostApduService)
- [Android proprietary NCI commands | Android Open Source Project](https://source.android.com/docs/core/connect/android-proprietary-nci-commands)
- [NFC Forum NCI Technical Specification](https://nfc-forum.org/build/specifications/controller-interface-nci-technical-specification/)
- [NXP PN7160 User Manual UM11495](https://www.nxp.com/docs/en/user-manual/UM11495.pdf) / [AN14431 配置文件说明](https://www.nxp.com/docs/en/application-note/AN14431.pdf)
- [OPlus / NXP Vendor NFC API — door card emulation reference (PeronGH gist)](https://gist.github.com/PeronGH/8e272a007edfc192c0aff8d3a6b187da/)
- [MIFARE Classic | Proxmark3 DeepWiki](https://deepwiki.com/RfidResearchGroup/proxmark3/3.2-mifare-classic)
- 项目内：P18_M1_RESEARCH.md（证据链 §2/§3/§4）；Mifare Classic Tool/docs/p15/oppo/fixed-read-logcat.txt
