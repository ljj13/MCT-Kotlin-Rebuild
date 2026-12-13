# P18-M1.3 核心语义体系深度审计报告

- 阶段：P18-M1.3（六阶段长周期任务第一阶段）
- 日期：2026-10-28
- 分支：feature/nfc-emulation @ cdbc91c
- 方法：13 个模块全文重读 + NXP MF1S50/70 EV1 数据手册逐行比对 + PowerShell 位级模拟验证
- 状态：**审计完成（AUDIT_COMPLETE）**。发现 7 项候选问题，均不要求在本阶段修码；处置计划见 §5。

---

## 1. 审计范围与模块清单

用户任务书列出的 13 个模块，实际定位结果：

| 模块 | 实际文件 | 存在 | 备注 |
|---|---|---|---|
| MCReader | `app/src/main/java/de/syss/MifareClassicTool/MCReader.kt` | ✔ | 读卡核心（未触碰） |
| Common | `Common.kt` | ✔ | MCT 兼容实现权威源 |
| **MifareClassicUtil** | — | **✘ 不存在** | 全仓库 grep 无 match。用户任务书提及但代码库中无此类；MCT 兼容语义函数（acBytesToACMatrix 等）全部位于 Common.kt。记入清单，不创建 |
| M1Diagnostics | `M1Diagnostics.kt` | ✔ | v1 诊断（含 key 字段格式报告） |
| M1Semantics | `M1Semantics.kt` | ✔ | v2 语义诊断（冻结态 46e1af7） |
| M1Differ | `M1Differ.kt` | ✔ | 语义 Diff |
| M1Sanitizer | `M1Sanitizer.kt` | ✔ | 脱敏 |
| DumpEditor | `Activities/DumpEditor.kt` | ✔ | 编辑器 |
| DiffTool | `Activities/DiffTool.kt` + `ui/diff/DiffToolScreen.kt` | ✔ | 字节 Diff + 语义卡 |
| KeyMap | `Activities/KeyMapCreator.kt`（KeyMap 数据结构在 Common.kt/KeyMapConverter） | ✔ | 认证探测 |
| TagInfoTool | `Activities/TagInfoTool.kt` | ✔ | 识别探测层 |
| AccessConditionDecoder | `Activities/AccessConditionDecoder.kt` | ✔ | AC 解码 UI |
| ValueBlocksToInt | `Activities/ValueBlocksToInt.kt` | ✔ | 值块转换 |

测试基线：`M1DiagnosticsTest.kt`（10 用例）、`M1SemanticsV2Test.kt`（V2 18 + Differ 10 = 28 用例），92 tests 全绿（M1.2 收官态）；androidTest 5 个 Compose 测试文件。

## 2. M1 技术不变量清单（已验证事实）

以下每条均经过源码精读核对，标注代码位置与测试覆盖。

### INV-1 MCT dump 行格式与认证事件证据语义
- **事实**：MCT dump 行 = 32 hex 字符，`[0,12)`=KeyA 字段、`[12,18)`=AC、`[18,20)`=GPB、`[20,32)`=KeyB 字段。KeyA/KeyB 字段内容是**认证事件证据而非卡片存储值**：MCReader.readSector 用 key A 认证成功时 keyA 字段=本次使用的密钥、keyB 不可读时置 NO_KEY 占位；用 key B 认证（useAsKeyB）时 keyB 字段=认证密钥、keyA 置 NO_KEY（`MCReader.kt:166-223` trailer 改写分支）。
- **位置**：MCReader.kt:166-223（源头）；消费方五处一致：DumpEditor.saveKeys(:779-791)、M1Diagnostics.analyzeSector(:138-191)、M1Sanitizer、M1Differ、DiffTool.sparseToRaw。
- **测试**：M1SemanticsV2Test 28 用例全部依赖此格式。
- **推论**：KeyA 字段有值 ≠ 卡片 KeyA 存储（KeyA 本身永不可读，值必然来自认证事件）。M1Diagnostics v1 报告的 keyA=/keyB= 字段因此是"认证证据"而非"泄露存储密钥"——但对外脱敏仍按密钥处理（保守原则）。

### INV-2 NO_KEY / NO_DATA 占位约定
- **事实**：`NO_KEY="------------"`（12 字符，MCReader.kt:50）；`NO_DATA=32个'-'`（MCReader.kt:55）。`"*No keys found or dead sector"` 单行标记整扇区无认证证据（M1Semantics.NO_KEYS_MARKER=:202）。
- **位置**：MCReader.kt:50,55；M1Semantics.kt:202,253-258；M1Diagnostics.kt:25-29,141-144；M1Sanitizer.kt:94；M1Differ.kt:95,291。
- **测试**：M1SemanticsV2Test testAllNoDataSectorIsNotRestricted、testNoKeySectorStaysUnknown 等。

### INV-3 4K 大扇区结构与 AC 组映射
- **事实**：4K 扇区 32..39 为 16 块扇区；AC 组映射 group0→blocks0..4、group1→5..9、group2→10..14、group3→block15(trailer)（NXP MF1S70 datasheet）。
- **位置**：M1Semantics.acGroupIndex(:211-221)；M1Diagnostics.analyzeSector 使用同函数（M1.2 修复版）；MCReader.readSector 的 lastBlock=first+16（mfc.size==SIZE_4K&&sectorIndex>31）。
- **测试**：test4KGroupMapping（9 断言）、test4KRestrictionAttributedPerGroup、test4KUnreadBlocksInOpenGroupsStayUnknown。
- **历史**：M1.2 修复了 v1 analyzeSector 的 `if(b>3)3 else b` 4K 错位 bug（数据块 4..14 全落组 3）。

### INV-4 访问条件反码三校验与矩阵布局
- **事实**：`acBytesToACMatrix`（Common.kt:1045-1076）三反码校验：`(b1>>4)==(b0^FF)&0x0F`、`(b2&0x0F)==(b0^FF)>>4`、`(b2>>4)==(b1^FF)&0x0F`；矩阵布局 `acMatrix[0][i]=(b1>>(4+i))&1`(C1_i)、`acMatrix[1][i]=(b2>>i)&1`(C2_i)、`acMatrix[2][i]=(b2>>(4+i))&1`(C3_i)。非法 AC → null，绝不猜测。
- **位置**：Common.kt:1045-1076；acMatrixToACBytes(:1077-1104) 为精确逆变换。
- **测试**：testInvalidAcBytesCountedButNeverGuessed（"000000" 与 "FF077F" 均反码失败→invalidAc）、testInvalidAcBytesFlagged（"1807F8"）。

### INV-5 KeyB 可读性判定（MCT 既有结论）
- **事实**：`isKeyBReadable(c1,c2,c3) = c1==0 && !((c2==1)&&(c3==1))`，即 trailer AC 行 ∈ {000,010,001} 时 KeyB 可从卡片读出（Common.kt:1033-1038）。
- **NXP 补遗（46e1af7 冻结规则的核心依据）**：KeyB **可读出时不能用于认证**（标准 MIFARE Classic 卡会拒绝已读出的 KeyB 认证）；KeyB **不可读出时仍可能被读卡器预持有并认证成功**。"能否读出"≠"读卡器是否持有"。
- **测试**：testFullReadSectorStatuses（FF0780@block3→true）、testKeyBReadableFromAccessConditions。

### INV-6 AC 归因证据原则（46e1af7 冻结，不可回退）
- **事实**：M1Semantics.analyze(:366-383)：
  - unread 为空 → `NONE`；
  - !acValid → `null`（无 AC 证据则完全不下结论）；
  - 否则 CONFIRMED_BY_AC **仅当**存在 unread 块其 AC 组数据行为 **111（never）**；
  - **011/101（B-only）行无论 keyBReadable 真假一律 UNKNOWN_CAUSE**——keyB 不可读不能证明读卡器没有 keyB（可能预持有）；keyB 可读则该 keyB 反而不能用于认证；
  - `accessRestrictedByAc = (attribution==CONFIRMED_BY_AC)`。
- **位置**：M1Semantics.kt:39-67（KDoc）、:366-383（判定）、:448-450（报告措辞）。
- **测试**：testBOnlyRowWithUnreadableKeyBStaysUnknown、testBOnlyRowWithReadableKeyBStaysUnknown、testNeverRowBlockIsConfirmedByAc。
- **红线**：本审计确认冻结态未被后续改动破坏；任何阶段不得恢复"011/101+keyB不可读→CONFIRMED"的旧逻辑。

### INV-7 数据块读权限（NXP Table 8 精确映射）
- **事实**：数据行 000/010/100/110/001→KEY_A_OR_B 可读；011/101→仅 KeyB；111→Never。trailer 行 KeyA 永不可读。`getOperationRequirements`（Common.kt:895-1027）与 NXP Table 8 逐行核对**全部一致**（trailer 8 行+数据 8 行）。
- **记录为不变量备注**：011/101 行返回 `2(keyB)` 时不参考 isKeyBReadable 参数——这是 NXP 表的机械读法，对"需要哪个密钥"的 UI 展示准确；"keyB 可读→不能认证"限制在 M1Semantics 归因层处理（INV-6），两层职责分离正确。
- **测试**：M1DiagnosticsTest describeDataBlockPermissions 相关（NXP 修正版 8 行）。

### INV-8 值块三重数值冗余与地址四重反码
- **事实**：`isValueBlock`（Common.kt:1164）：b[0..3]==b[8..11] 且 b[4..7]==b[0..3]^FF 且地址域 b12==b14、b13==b15、b12^FF==b13。`M1ValueBlock.parse`（M1Semantics）解析 value（小端 int）与 addr。addr=0A 的正确四重为 `0AF50AF5`（不是 0AFF05F0）。
- **测试**：testValueBlockDetection/testValueBlockNegativeCase、夹具 value100/value300/valueMinus1AddrA。

### INV-9 MCT keyA 认证探測顺序与默认密钥
- **事实**：DEFAULT_KEY="FFFFFFFFFFFF"；buildNextKeyMapPart 按序探测 key 文件（mHasAllZeroKey 优化）；KeyMapCreator 后台线程循环 buildNextKeyMapPart，-1/取消即停，mWorkerBusy 防重入（KeyMapCreator.kt:240-490）。
- **审计结论**：KeyMap 流程纯认证探测，与 dump 语义无耦合，线程守卫齐全，无 M1 语义问题。

### INV-10 dump 结构校验（isValidDump）
- **事实**：isValidDump（Common.kt:1181-1226）错误码：1=头部/结构、2=非 hex 字符、3=行长≠32、4=扇区号>39、5=重复扇区、6=空。`*` 行 ignoreAsterisk 时重置 is16=false+since=4（标记行后必跟扇区头，PowerShell 位级模拟确认对合法 dump 无害）。
- **发现缺口（见 §4.1）**：无扇区完整性终检。

### INV-11 编辑器结构保持
- **事实**：DumpEditor 一扇区一 EditText，checkDumpAndUpdateLines(:410-439) 强制每 EditText 恰 4 或 16 行 → 编辑器往返不破坏 4K 结构；用户删行的中间态保存时 err1 拦截。
- **备注**：uppercase(Locale.getDefault()) 在土耳其 locale 理论上危险（i→İ），但 hex 字符集 [0-9A-Fa-f-] 不含 i，实际无影响。

### INV-12 识别探测层端序
- **事实**：TagInfoTool ATQA 字节交换（NfcA.atqa 为 little-endian，swap 后为标准展示序，:149-152）；SAK big-endian 双字节（高字节非 0 才显示，:154-163）；ATS=IsoDep.historicalBytes；tag 类型为**资源表查表猜测**（isGuessed 标志如实传达）。
- **红线对应**：不得仅凭 UID/ATQA/SAK 断言卡片安全状态或厂商身份——现有代码未违反（tagType 均带 isGuessed）。

## 3. 三套解析体系的收敛性检查

任务书关注"是否存在第三套平行 M1 解析体系"。结论：

- **AC 解码**：全部模块调用 `Common.acBytesToACMatrix`/`Common.isKeyBReadable`/`Common.getOperationRequirements`。无平行实现。✔
- **4K 组映射**：M1Semantics.acGroupIndex 是唯一实现；M1Diagnostics（v1）在 M1.2 已改为调用它；AccessConditionDecoder 用 `i*4+i` 标签计算（0/5/10/15，与组映射一致）；DumpEditor.showAC 用距离>4 判 4K（一致的标记法）。✔
- **值块**：全部调用 `Common.isValueBlock`。✔
- **保留的局部解析**（非平行体系，评估后确认无需统一）：
  - M1Differ.parseSectors/finishTrailer：diff 只需要"行级对齐+trailer 位置"（acIdx=if(n>3)3 else n-1 与组映射在 trailer 判定上结论一致），不重复 AC 解码。保留理由：独立解析器使 M1Differ 无 DiffTool 外的依赖耦合；统一到 M1Semantics 会引入 analyze 全量开销。**M1.5 处置**：不动。
  - M1Sanitizer.sanitizeDump 的位置法 trailer 判定：纯文本变换，无语义判定。✔ 保留。
  - DumpEditor.checkDumpAndUpdateLines：编辑器行级校验，与语义无关。✔ 保留。

## 4. 发现的问题清单（按处置阶段）

| # | 问题 | 严重度 | 处置 |
|---|---|---|---|
| 4.1 | isValidDump 无扇区完整性终检：截断扇区（如 4K 扇区仅 2 数据行）err=0 通过；非 4/16 整数倍尾扇区不报错 | 中（防御性） | **M1.6** 异常矩阵验证下游容错（M1Semantics/M1Differ 对截断输入的实际行为）。isValidDump 本身不改（兼容红线：不破坏既有格式判定） |
| 4.2 | DiffToolScreen 语义卡等 UI 硬编码中文字符串（未走 strings.xml），违反中英资源规范 | 低（规范） | **M1.5** 修（连同 M1.5 UI 增强） |
| 4.3 | M1DiagnosticsScreen ReportMode 死代码 enum | 低（整洁） | **M1.4** 清理 |
| 4.4 | M1Differ 局部解析与 M1Semantics 结论重复（但一致） | 信息 | 不统一（理由见 §3），报告中说明 |
| 4.5 | includeKeys 开关 Activity 重建后回落 false | 信息（安全方向） | 保留现状；M1.4 状态保持实现时**不得**持久化 true（防止意外开启） |
| 4.6 | DumpEditor uppercase(Locale.getDefault()) 土耳其 locale 理论问题 | 信息 | 不修（hex 无 i）；记为不变量备注 INV-11 |
| 4.7 | TagInfoTool ATQA swap 假定 atqa.length>=2 | 信息 | NfcA.get!=null 保证非空双字节，安全 |

**未发现任何语义正确性 bug**：AC 解码、4K 映射、值块判定、归因冻结规则全部正确。

## 5. 状态与后续

- 本阶段结论：**AUDIT_COMPLETE** — 语义权威链与 NXP 数据手册一致；冻结归因（INV-6）完好；7 项发现均不阻塞后续阶段，已排入 M1.4/M1.5/M1.6。
- 未修改任何代码（纯审计阶段）；无提交。
- 下一步：P18-M1.4 诊断系统完整产品化（卡片概览+扇区详诊+UX），基于本报告不变量清单实施。
