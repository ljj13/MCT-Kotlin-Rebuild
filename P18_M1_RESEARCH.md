# P18-M1：MCT MIFARE Classic 专项研究与功能规划

> 范围：只关注 MIFARE Classic 1K/4K（M1 卡）相关能力。
> 输入：欢太钱包 5.50.0 静态分析（`D:\Project\qzxy-analysis\`）、OPlus/NXP vendor NFC 公开逆向资料、MCT Kotlin 现有代码审计。
> 交付状态：`feature/nfc-emulation` @ b4ac39f（M1Diagnostics + 10 单测，全套 64 测试绿）。未合并 master，未推送。
> 明确排除（按任务约束）：公交/银行卡/数币/TSM/OMAPI/城市卡数据库/钱包交易事件系统。

## ⚠️ 技术边界与证据等级声明（M1.1 修订）

本文所有结论按证据强度分四级：**[双源]**（本会话反编译产物独立验证）、**[单源-反汇编]**（第三方公开逆向，本会话未独立验证）、**[推断]**（由行为反推，非直接证据）、**[未证实]**（存在线索但无实验数据）。读者引用前必须区分。

1. **纯 Dump 分析的能力边界**：dump 是读卡时刻的快照。它**不能证明**：
   - 真实写入权限（AC 声明"可写"≠ 用手头密钥实际可写；写入验证只能对真实卡片执行，本工具不做）；
   - Magic 卡身份（"AC 声明与可读性矛盾"只是 Magic 卡的**可能信号**，Gen1a/Gen2/CUID 等的确认需要写入探测或 特定后门命令，dump 层面无法判定）；
   - Key A 内容变化（用 Key B 读出的 trailer 中 Key A 永远不可见——14443-3 MIFARE 语义是 Key A 读取必返回 0；dump 里的 Key A 字段是**认证时使用的密钥的回写**，不是从卡上读出的原始值。两份 dump 的 Key A 字段差异只说明"两次认证用了不同密钥"，**不证明卡上密钥被改过**）。
2. **欢太 isEncrypt 语义 [推断]**：`encryptType` 1/2 的语义来自 vendor 栈 `setConfig` extra 的反推 + App 侧字典行为的旁证，**非欢太源码直接证据**。方向上与"字典命中标志"一致，但精确枚举含义可能因版本而异。
3. **HCE-F 帧转发 [未证实]**：传输层机制（超时配置、空响应标记、stub service）是反汇编事实 [单源-反汇编]；但 **M1 AUTH/READ 帧是否真的会送达 App 层没有任何实验数据**。在双机抓帧验证前，不得基于此路线做任何承诺。
4. **OPlus UID 伪装细节**：`setHceTypeAConfig` 存在性与参数为 [单源-反汇编]（本会话仅交叉验证了 `setABFListenTechMask`/feature 探测的存在）；region_CN 硬拦行为为 [单源-反汇编]。
5. **NCI `RF_SET_CONFIG` 模板**：字节序列来自 [单源-反汇编]，可复核（libnq330nfc_nci.so 是公开固件组件）但本会话未独立反汇编。

---

## 1. MCT 现有 M1 读卡和数据模型还缺少什么？

### 1.1 现状盘点（代码审计结论）

| 能力 | MCT 现状 | 位置 |
|---|---|---|
| 扇区读取/认证 | ✅ 完整（A/B key、autoReconnect、retry auth） | `MCReader.kt:166` readSector、`:316` buildNextKeyMapPart |
| KeyMap 构建 | ✅ 完整（字典逐 key 尝试、已找到 key 置前优化、全零 key 检测） | `MCReader.kt:316-436` |
| 合并读取（A/B 双 key 并集） | ✅ mergeSectorData | `MCReader.kt:441` |
| 访问条件解码 | ✅ acBytesToACMatrix / acMatrixToACBytes / isKeyBReadable | `Common.kt:1033-1128` |
| 值块识别 | ✅ isValueBlock（含反码校验） | `Common.kt:1164` |
| 卡型识别 | ✅ ATQA+SAK(+ATS) 查字符串表，isTagTypeGuessed 标注 | `TagInfoTool.kt:218` getTagIdentifier |
| Dump/Key 文件校验 | ✅ isValidDump/isValidKeyFile/isValidBlock0 | `Common.kt:1181-1294` |
| 写卡/Gen3/值块操作 | ✅（本轮不动） | `MCReader.kt:228-315, 669` |
| HCE 实验（ISO-DEP） | ✅ P18 已有（与 M1 原生模拟无关，见 §3） | `emulation/` |

**结论：MCT 的 M1"引擎层"非常完整，真正缺的是"结果层"——读完之后的结构化诊断与差异分析。**

### 1.2 缺口清单（按优先级）

1. **G1 · 只读诊断报告**（✅ 本轮已补）：现有流程是 读卡→dump 文件→人工看 hex。缺一个把 AC 矩阵/KeyB 可读性/值块/传输格式自动总结的结构化报告。已实现 `M1Diagnostics.kt`（纯函数、零 NFC 依赖）。
2. **G2 · "未读出"语义分层**：`MCReader.NO_DATA` 把三种情况混在一起——①无密钥（auth 失败）②有密钥但 AC 禁读 ③读超时。诊断报告应区分三者。本轮在 dump 层面只能区分 ①（trailer 不可读）与 ②/③（trailer 可读但数据块 NO_DATA），②与③的区分需要读卡时的返回码，**需在 ReadTag 流程传回额外状态**（下阶段，见 §5）。
3. **G3 · 双 dump Diff 的 M1 语义**：现有 DiffTool 是通用行对比。M1 专用 diff 应按"块"对齐并标注：trailer 变化（换 key/换 AC）、值块余额变化、UID 块变化（Magic 卡标记）。MCDiffUtils 已有基础，缺 M1 语义标注层。
4. **G4 · AC 一致性审计**：可检测"AC 声称只读但数据实际可写"（读出数据与 AC 声明矛盾 = 卡可能是 Magic/特殊卡）等高价值信号。纯 dump 层可做。
5. **G5 · KeyMap 质量统计**：key map 构建完只知"哪些扇区有 key"，缺"哪个 key 命中最多（默认卡特征）""命中率随字典大小的边际收益"等统计。

### 1.3 与欢太钱包模型的逐字段对比

| `NfcMifareCardBean`/`SectorInfo` 字段 | 欢太语义 | MCT 对应物 | 判定 |
|---|---|---|---|
| id / sak / atqa | String，识别用 | `TagInfoTool` uid/atqa/sak + 字符串表 | MCT 更强（有卡型库） |
| sectorCount / type | int | `MifareClassic.size/sectorCount` | 等价 |
| isMifareClassic | bool | `MCReader.get()` 返回 null 判定 | 等价 |
| isCpuCard | bool（IsoDep 存在？） | Tag tech list 判定 | 等价 |
| **isEncrypt**（卡级） | **"至少一个已知 key 认证成功"**（见下文语义澄清） | 无直接对应 | **不建议引入此命名**，见 §2 |
| originalInformation | 原始识别串 | 无（dump 文件即原始信息） | 不需要 |
| SectorInfo.key / keyType(1=A,2=B) | 每扇区命中的 key | `MCReader.mKeyMap`（SparseArray<[A,B]>） | **MCT 更强**：同时记录 A 和 B |
| SectorInfo.blockInfos | SparseArray<块 hex> | dump 行数组 | 等价 |
| SectorInfo.isEncrypt | 扇区级布尔 | 无（但可从 keyMap+AC 推导） | 借鉴诊断输出，不搬模型 |
| tag（持有 Tag 对象） | 继续操作卡 | MCReader 持 mfc | 等价 |

**数据结构结论（任务约束③的正面回答）：MCT 现有模型是超集，不引入任何欢太数据类。** 唯一值得借鉴的是它的**输出语义**（诊断布尔），而非它的存储结构。

---

## 2. 欢太钱包的 M1 模型有哪些真正值得借鉴？

### 2.1 `isEncrypt` 的真实语义（重要澄清，回应任务约束④）

从 vendor 栈资料（OPlus `setConfig` 的 `encryptType` extra，§gist 2.5/§8）反推：

- `encryptType=1` = **没有任何已知密钥认证成功**
- `encryptType=2` = **至少一个已知密钥认证成功**

即欢太的 `isEncrypt` **不是**"这张卡被加密了"，而是"**我们的字典没打开它**"。这是一个字典命中标志，不是安全状态判断。任务约束④（不得把默认密钥认证失败直接等同于加密状态）与该事实完全一致——**欢太自己的语义就是"未命中"，只是命名误导**。

MCT 的处理（`M1Diagnostics`）：无 key 扇区输出 `UNKNOWN (no key authenticated - not necessarily encrypted)`，永不用 "encrypted" 描述未知扇区。**借鉴点：保留"字典命中率"统计，拒绝误导性命名。**

### 2.2 值得吸收的三个设计点

1. **扇区级 key 命中缓存 + 卡级汇总**：`SectorInfo.key/keyType` 让业务层不用重新认证就能知道"哪个 key 开了哪个扇区"。MCT 的 keyMap 已有此信息但仅在内存，未沉淀为可导出的诊断格式。→ 已在 `M1Diagnostics.formatReport` 中输出 keyA/keyB 命中。
2. **卡型识别 = UID+ATQA+SAK 查表，且显式标注"猜测"**：欢太用 140+ 城市卡表（本任务明确不引入）。MCT 的 `getTagIdentifier` 已有同构机制和 `isTagTypeGuessed` 标注。**无需改动**，但记录一条经验：任何基于 UID/卡名的"卡型"都是猜测，不可作为安全判断（任务约束④）。
3. **`originalInformation` 保留原始识别证据**：诊断输出应保留原始 hex 行，让用户能复核自动结论。`formatReport` 目前只输出结论，**下阶段把原始 dump 附在报告尾部**。

### 2.3 明确不借鉴的部分

- 城市交通卡名称表（约束⑦）
- 钱包交易事件监听（约束⑦）
- OMAPI/eSE 通道（约束⑦，且与 M1 模拟无关，见 §3.4）
- `isCpuCard` 单布尔（MCT 的 tech list 判定更准确）

---

## 3. OPPO Find X8s+ 上普通第三方应用是否有证据支持原生 M1 模拟？

### 3.1 结论

**UID 级"伪装"：有证据支持（但仅限特定条件）。数据级"M1 模拟"（AUTH/READ 应答）：普通第三方应用目前没有可用的公开通路；存在一条未证实的 HCE-F 传输层线索。**

### 3.2 证据链（来自 OPlus/NXP vendor NFC 公开逆向 gist + 欢太 APK 交叉验证）

Find X8s+ 属 ColorOS 16/OPlus（gist 的取证机型即 OnePlus ColorOS 16 + NXP NQ330 系芯片）：

| # | 事实 | 来源 | 置信度 |
|---|---|---|---|
| 1 | 门禁功能 = `IVendorNfcAdapter.setHceTypeAConfig(enabled, atqa, sak, uid)`（txn 16），NFCC 在防冲突层直接应答伪造 UID | gist §2.3/§6.2；欢太 `NfcAdapterUtils` 的 `setABFListenTechMask`/`ACCESSCARD_TUNNING` 探测（wallet-out 交叉验证吻合） | 高（双源） |
| 2 | 该方法**不在白名单**（无签名门槛），但被**区域门禁**硬拦：`region_CN` 设备 `doSetHceTypeAConfig` 直接拒绝 | gist §4.3/§4.4 | 高 |
| 3 | 底层是标准 NCI 2.0 `RF_SET_CONFIG (20 02)` + NXP 私有参数 0x30(ATQA)/0x31/0x32(SAK)/0x33(UID)，关模板 `20 02 0c 04 30 01 04 31 01 00 32 01 20 33 00` | gist §6.2（libnq330nfc_nci.so 反汇编） | 高 |
| 4 | 只改 UID/ATQA/SAK ≠ M1 模拟：M1 读卡器认证走 14443-3 AUTH(0x60/0x61)+Crypto1，UID 应答后即失败 | gist §7.3 | 高 |
| 5 | 存在"HCE-F"帧转发机制（`NXP_HCEF_CMD_RSP_TIMEOUT_VALUE`、`gIsEmptyRspSentByHceFApk`、欢太 stub `HostApduService` 返回 `new byte[1]`），**可能**把 M1 协议帧送到 App | gist §6.3/§7.4 | 中（传输层存在，M1 帧是否送达**未证实**） |
| 6 | 真·数据级 M1 = eSE 里的 MIFARE applet（路由 `MifareCLTRouteSet(route=1/eSE)`），但 **applet 安装需要卡管密钥/白名单 OTA**，第三方不可安装 | gist §7.1 | 高 |
| 7 | NXP T4T NFCEE（`doWriteT4tData`，AID D2760000850101）可在 NFCC 内部服务 ISO-DEP 读——但那是 Type 4 Tag（14443-4），**不是 M1 协议** | gist §3.5 | 高 |

**关于"欢太钱包能不能模拟 M1"的直接回答**：不能。欢太门禁（odoor）的"加密卡"分支走的正是 `setConfig(accesscard, encryptType, parameter_index)`——RF 参数调优 + UID 级伪装，`encryptType` 只是字典命中标志供 RF 优化选 profile；其 `HostApduService` 是 stub。eSE 里的 M1 applet 是**厂商/TSM 预制**，App 只能路由不能安装。

### 3.3 普通第三方应用在 Find X8s+ 上的真实能力边界

| 能力 | 可用性 | 通路 |
|---|---|---|
| 读物理 M1 卡 | ✅ 公开 API | `android.nfc.tech.MifareClassic` |
| HCE（ISO-DEP/AID） | ✅ 公开 API | `HostApduService`（P18 已做） |
| UID 伪装（防冲突层） | ⚠️ CN 区域被硬拦 | `setHceTypeAConfig`（无签名门槛但 region_CN 拒绝）→ **Find X8s+ 国行不可用**；底层 NCI `RF_SET_CONFIG` 需 root |
| M1 数据级模拟（AUTH/READ/Crypto1） | ❌ 无公开通路 | HCE-F 传输层存在但未证实 M1 帧可达 App；eSE applet 不可安装 |
| 修改 CLT 路由（M1→DH/eSE） | ⚠️ 可调用但预期无效/受白名单限制 | `MifareCLTRouteSet`（NFC 权限即可调，DH 无 M1 处理器） |

### 3.4 任务约束⑥的显式声明

**eSE OffHost APDU ≠ M1 模拟。** OffHost 是把 APDU 路由到安全元件（ISO-DEP/AID 世界）；M1 是 14443-3A + MIFARE 专有 AUTH + Crypto1。二者协议层都不同。欢太钱包的 eSE 交通卡（Thales applet）能过地铁闸机，是因为**闸机本身就是 M1 读卡器且 eSE 里有 MIFARE applet 在应答**——不是手机 App 在模拟 M1。

---

## 4. 未来让手机直接模拟 M1 卡的实际技术障碍（可行性矩阵）

| 路线 | 需要的硬件 | 需要的权限 | 技术障碍 | 现状判定 |
|---|---|---|---|---|
| A. 公开 HCE（HostApduService） | 无 | 无 | **协议不兼容**：HCE 只走 ISO-DEP，M1 读卡器发 14443-3 AUTH 根本不会路由到 App | ❌ 死路（P18 HCE 适合 ISO-DEP 卡，不适合 M1） |
| B. OPlus `setHceTypeAConfig` UID 伪装 | Find X8s+（海外/非 CN 固件） | 无（方法无门槛） | ① region_CN 硬拦国行 ② 仅 UID/ATQA/SAK，AUTH 仍失败 ③ RUS 可远程关 | ⚠️ 仅 UID 级，国行不可用 |
| C. NCI `RF_SET_CONFIG` 直发（路线 B 的底层） | root + NCI 注入通路 | root | 与 B 同样只解决防冲突层，AUTH/数据仍无引擎 | ⚠️ 仅 UID 级，研究价值 |
| D. HCE-F 帧转发 + 软件 Crypto1 | ColorOS+NXP 设备 | NFC + 默认支付应用 | **未证实** M1 AUTH/READ 帧会送达 App；软件 Crypto1 时序窗口（~ms 级）在 ART 上极难满足；超时 `NXP_HCEF_CMD_RSP_TIMEOUT_VALUE` 未知 | 🔬 待实验验证（先抓帧再定） |
| E. eSE MIFARE applet（欢太真路线） | 带 eSE 的设备 | 卡管密钥/厂商白名单 OTA | 第三方无 applet 安装通道；需要 TSM 角色 | ❌ 公开 API 死路 |
| F. 外置硬件（Chameleon Ultra/Proxmark/魔改卡） | 硬件 | 无 | 非手机方案；CU 完整支持 Crypto1 时序 | ✅ 工程上唯一成熟的"手机模拟 M1"（手机作 UI/控制器） |

**矩阵回答核心问题**：手机要"直接"模拟 M1，卡在三层——①防冲突层 UID 可伪造（B/C）但 ②AUTH 层需要 Crypto1 引擎（硬件或满足时序的软件实现）且 ③数据层需要 NFCC 在 listen 态按 M1 时序应答 READ。AOSP 的 HCE 框架只覆盖 ISO-DEP，M1 的 listen 态协议处理在 NFC 控制器固件里，普通应用无法注入。**在不动固件的前提下，路线 D 是唯一可能的公开设备通路，且未证实。**

---

## 5. 下一阶段优先开发清单（全部与 M1 直接相关）

| 优先 | 功能 | 依据 | 说明 |
|---|---|---|---|
| P1 | **G2：读卡流程"未读出"语义分层**（无 key / AC 禁读 / 超时三分） | §1.2 | 改 ReadTag 结果回传（不动 MCReader 核心 API，新增旁路状态），M1Diagnostics 增加三态显示 |
| P2 | **G3：M1 语义 Diff**（trailer/值块/UID 块分类对比） | §1.2 | 复用 MCDiffUtils，新增 M1 标注层；对"哪些块变了"给出人话（"sector 3 的 keyA 变了"） |
| P3 | **G4：AC 一致性审计**（AC 声明 vs 实际可读性矛盾 → Magic 卡信号） | §1.2 | 纯 dump 层，M1Diagnostics 直接扩展，成本极低 |
| P4 | **G5：KeyMap 质量统计**（命中分布/默认卡特征） | §1.2 | keyMap 沉淀为可导出诊断格式 |
| P5 | **诊断报告入口 UI**（从 DumpEditor/ReadTag 调 M1Diagnostics.formatReport） | 已有引擎 | Compose 简单页面 + 分享 |
| 观察 | 路线 D 抓帧实验（需实机+读卡器，严格只读） | §3.3 | 有双设备条件时再启动；先验证 HCE-F 是否送 M1 帧，不承诺实现 |

**不做**（约束⑦重申）：公交卡数据库、钱包事件监听、TSM/OMAPI、eSE、OffHost。

---

## 6. 本轮实施记录

- 新增 `M1Diagnostics.kt`（约 250 行，纯函数）：dump 解析 → 扇区/卡级诊断（AC 矩阵、KeyB 可读性、值块、传输格式、无效 AC 检测、4K 16 块扇区规范处理）+ 文本报告输出。**零 NFC 依赖、复用 `Common.acBytesToACMatrix`/`isKeyBReadable`/`isValueBlock`/`MCReader.NO_*` 常量，未新建平行数据结构（约束③）。**
- 新增 `M1DiagnosticsTest.kt`：10 用例（transport 扇区、UNKNOWN≠encrypted、值块正/反例、无效 AC、KeyB 可读性 011 编码、4K 16 块、混合 dump 汇总、非法输入、报告格式）。
- 测试结果：`ApduDispatcherTest 30` + `BaselineTest 18` + `LanguageHelperTest 6` + `M1DiagnosticsTest 10` = **64 全绿**。
- 提交：`b4ac39f`（feature/nfc-emulation，仅 2 个新文件 +411 行，未触碰 MCReader/Common/写卡状态机/Dump 格式）。
- 红线核查：未合并 master、未 push、未动 v1.0.0 Tag、未发版。工作区未跟踪截图保持原样（约束 4）。

## 7. 附：本轮验证过的技术事实（供后续引用）

1. MCT `isKeyBReadable` 语义：000/001/010 → readable；011 及以上 → 不可读（`Common.kt:1033`）。测试用 "全扇区 011" 的 AC 字节编码是 `0F 00 FF`（探针验证）。
2. MCT AC 矩阵固定 3×4；4K 的 16 块扇区规范上复用 block3 的访问位（`M1Diagnostics.kt` 已按此处理）。
3. 值块地址域必须是 `addr ~addr addr ~addr`（`00 FF 00 FF`），反码不成立即非值块。
4. 欢太 `isEncrypt`/`encryptType` = 字典命中标志（1=全未命中，2=至少一个命中），非安全状态（gist §2.5/§8 与 APK 双源）。
5. OPlus UID 伪装三件套：`setABFListenTechMask(0)` → `setHceTypeAConfig(true, atqa, sak, uid)` → 200ms → `setABFListenTechMask(4)`；region_CN 设备硬拦（gist §2.7/§4.4）。
