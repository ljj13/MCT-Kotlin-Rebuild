# P18-M1.2 交付报告：M1 诊断语义纠错与真机验收

> **补遗（46e1af7，最终纠错）**：§2.2–2.3 的 B-only 归因规则在最终审查中被推翻并已修复。
> NXP MIFARE Classic EV1 数据手册明确：key B 能否从 trailer 读出 ≠ 读卡器是否持有 key B——
> 可读出的 key B 在标准 Classic 卡上不能用于认证（卡拒绝已读出 key B 的认证）；
> 不可读出的 key B 仍可能被读卡器预持有并认证成功（MCT 自身读 B-only 扇区正是这样工作的）。
> 因此 `CONFIRMED_BY_AC` 现仅要求 never 行（111）；011/101 无论 keyBReadable 真假一律
> `UNKNOWN_CAUSE`。回归测试 `testBOnlyRowWithUnreadableKeyBStaysUnknown`（旧
> `...IsConfirmedByAc`）断言 UNKNOWN_CAUSE 且报告不含 ACCESS-RESTRICTED。
> 92 tests 全绿；APK 14,120,654B SHA256 `3A8A2B0D...E9A50D3`。M1 诊断语义模块自此冻结。
> 下文 §2.2–2.3 保留为修复过程记录（其中"B-only+keyB 不可读→CONFIRMED"已失效）。

分支：`feature/nfc-emulation` @ `29d7ff7`（独立提交，未合并、未推送）。
基线：P18-M1.1（`857eca7`）。日期：2026-10-28。

---

## 1. 结论速览

| Goal 项 | 结果 |
| --- | --- |
| ① BLOCK_NOT_READ ↔ AC_RESTRICTED 证据审计 | **问题真实存在**，已修复（归因模型） |
| ② 4K AC 分组 0–4 / 5–9 / 10–14 / 15 | **问题真实存在**（v1 分析器错归组），已修复 + 回归测试 |
| ③ Include keys 开关 / 分享 / sanitizeDump | 开关原为**摆设**（对 v2 报告无任何效果），已真实化 + 警示 |
| ④ M1Differ 接入 DiffTool | 已接入（折叠卡，复用现有选择与页面） |
| ⑤ Debug APK + 真机冒烟 | APK 已构建；**真机冒烟未执行（无设备接入）→ 待验收** |
| ⑥ 红线 | 全部守住（见 §7） |

单测：**92 tests, 0 failures**（`testDebugUnitTest`，XML 逐 suite 核实）。

---

## 2. Goal ①：审计结论与修复（核心）

### 2.1 发现的误判

M1.1 的判定规则是：

```
accessRestrictedByAc = (trailer 可读 && AC 矩阵有效 && 存在 NO_DATA 数据块)
```

这对"AC 与失败**相容**"成立，但对"AC 与失败**因果**"不成立。反例（真实卡上常见）：

- AC = `FF0780`（全部数据块 c=000，Read=A|B，**完全开放**），某块 NO_DATA。
- 开放的 AC 不禁止任何 key 读取 → 失败必有**其他原因**（断连、时序、卡片被 halt、抗碰撞后 tag 状态异常）。
- 旧实现仍输出 `ACCESS-RESTRICTED (AC forbids reading some blocks...)` —— **把"没读到"错误归因为"AC 挡住了"**。

### 2.2 NXP 官方表核验（MF1S50 datasheet Table 6/7）

数据块 Read 权限按 (C1,C2,C3)：

| c | Read | c | Read |
| --- | --- | --- | --- |
| 000 | A\|B | 011 | **B only** |
| 001 | A\|B | 101 | **B only** |
| 010 | A\|B | 111 | **Never** |
| 100 | A\|B | (trailer: KeyA 永不可读；KeyB 可读 ⇔ c∈{000,010,001}，与 MCT `isKeyBReadable` 一致) |

### 2.3 修复：证据归因模型

新增 `NotReadAttribution { NONE, CONFIRMED_BY_AC, UNKNOWN_CAUSE }`（`M1Semantics.kt`），按扇区判定：

- 全部数据块 READ → `NONE`（无失败）。
- trailer 不可读或 AC 非法 → `null`（**无证据，不得下任何结论**）。
- 有 NO_DATA 块，且存在失败块落在以下 AC 行 → `CONFIRMED_BY_AC`（AC **证明**读不出来）：
  - c=111（never，任何 key 都读不了）；或
  - c∈{011,101}（B-only）且 `keyBReadable == false`（B 不可读出 → 阅读器不可能有 B）。
- 其余情形（含 FF0780 全开放、B-only 但 B 可读）→ `UNKNOWN_CAUSE`：报告明确写
  `NOT READ - cause UNKNOWN (AC would allow reading with a known key)`。

`accessRestrictedByAc` 语义收窄为 `CONFIRMED_BY_AC` 的布尔投影。报告措辞区分
`ACCESS-RESTRICTED (AC proves unread blocks need a key the reader could not have)`
与 `cause UNKNOWN`，图例保留
`UNKNOWN means no evidence - it is NOT a protection verdict.`

### 2.4 顺带修复（v1 分析器）

`M1Diagnostics.describeDataBlockPermissions` 的映射行 011/101/111 与 NXP 表不符
（旧表把 011 写成 R:AB、111 写成 R:AB W:B），已按 Table 8 重写。

---

## 3. Goal ②：4K 大扇区 AC 分组

### 3.1 核实结果

MF1S70 16 块扇区的 access bits 只有 4 组，映射：**blocks 0–4 → AC组0、5–9 → 组1、10–14 → 组2、15(trailer) → 组3**。

### 3.2 发现的错误

v1 `M1Diagnostics.analyzeSector` 用 `acIdx = if (b > 3) 3 else b`：数据块 4..14 全部落到 trailer 组 —— **分组错误**（例如 4K 扇区 blocks 5–9 的真实 AC 是组1，不是组3）。v2 只判 trailer（固定 idx3），该处本来就正确，未受影响。

### 3.3 修复与回归

- 新增 `M1Semantics.acGroupIndex(sectorIndex, blockIndex)`（<32: `coerceIn(0,3)`；≥32: 0..4→0 / 5..9→1 / 10..14→2 / 15→3），v1、v2 共用。
- 回归测试：`test4KGroupMapping`（映射直测 9 断言）、`test4KRestrictionAttributedPerGroup`（组2=never 时 blocks10-14 unread → CONFIRMED，且同扇区 keyB 可读）、`test4KUnreadBlocksInOpenGroupsStayUnknown`（组0 开放时 blocks0-2 unread → UNKNOWN_CAUSE）。

---

## 4. Goal ③：Include keys 开关审计

### 4.1 审计发现

- `formatReportV2`（语义报告）**结构上就不含 key**（trailer 只取 substring(12,20)，不输出 keyA/keyB）。
- 旧实现 `report = sanitizeReport(formatReportV2(d), includeKeys)` → 开关对 v2 报告**完全无效果**：UI 文案"包含密钥"名不副实（摆设开关）。
- 分享路径分享的是当前 `report`，行为随开关恒定 —— 无泄漏，但表述失实。

### 4.2 修复（开关真实化）

- **OFF（默认）**：语义 v2 报告（`formatReportV2`），天然无 key，可安全外发。
- **ON**：切换为 v1 详版报告（`M1Diagnostics.formatReport`，含 `keyA=`/`keyB=` 字段）+ `sanitizeReport(..., includeKeys = true)` 显式放行 —— 开关现在**真实控制**报告内容。
- ON 时开关下方显示红色警示（`m1_diagnostics_include_keys_warning`）：
  *"Keys are visible in the report and in anything you share while this is ON."*
- `sanitizeDump` 行为复核：位置法判 trailer（4/16 块规则 + 尾 `*` 容忍 + `*No keys` marker 重置），只掩 KeyA/KeyB 12+12 字符，保留 AC/GPB 与数据块；掩码字符 `X` 故意在 hex 字母表外，`isValidDump` 会拒绝 masked dump（防误导入）。测试 `testSanitizeDumpMasksTrailersOnly` / `testSanitizeDump4KAndMarkers` 覆盖。

---

## 5. Goal ④：M1Differ 接入 DiffTool

- `DiffTool.kt`：新增 `sparseToRaw()`（SparseArray → `"+Sector: N"` + hex 行）；`runDiff()` 同时计算 `M1Differ.diff(...)?.let { formatDiffReport(it) }` → `semanticDiffText`（try-catch 保守 null）。
- `DiffToolScreen.kt`：`DiffToolUiState` 增加 `semanticDiffText` 字段；选择面板下新增折叠卡 **"语义对比 (M1 Semantic Diff)"**（默认收起；null 时整卡隐藏；Monospace）。复用现有文件选择、EXTRA_DUMP 入口与页面结构，**未新建平行 UI/Activity**。
- 语义差异口径（与 v1 字节级 diff 互补）：值块按**数值**比较（100@0 → 300@0）；任一侧无证据 → UNKNOWN（不武断报"不同"）；AC 判定翻转单列。

---

## 6. Goal ⑤：构建与真机验收状态

- `:app:testDebugUnitTest`：**92 tests, 0 failures**（ApduDispatcher 30 + Baseline 18 + LanguageHelper 6 + M1Diagnostics 10 + M1Differ 10 + M1SemanticsV2 18；较 M1.1 的 86 净增 6 个归因/分组用例，1 个误判场景用例重写）。
- `:app:assembleDebug`：`app-debug.apk` 14,120,654 B，SHA256 `F968D00B39BE6407E0160A71A5F64B82A88F89640D919D83029A673A90ED4A7D`（debug 签名）。
- **真机只读 UI 冒烟：未执行 —— 当前无已授权测试卡与连接设备。**
  按目标要求列为**待验收**，不以 JVM 单测替代。验收建议（后续设备可用时）：
  1. DumpEditor 打开一个含 NO_DATA 块、AC 开放（FF0780）的 dump → 诊断页应显示 `cause UNKNOWN` 而非 `ACCESS-RESTRICTED`；
  2. 4K 卡（16 块扇区）验证 per-group 归因与 v1 权限描述；
  3. 开关 OFF/ON 对比报告内容与警示显示；
  4. DiffTool 选择两个 dump → 展开语义对比卡。

---

## 7. 红线核查

- `MCReader.kt`、`WriteTag`、Dump 格式：未改动（`git diff` 核实为零触碰）。
- `master`：未动（仍为 `e6303a2`）；`v1.0.0` = `fe9746add521...` 未动。
- 未 push、未发布；生产签名/门禁体系未触碰（本轮仅 Debug 构建）。
- 提交：`29d7ff7 feat(m1.2)` 7 文件 +394/−54（工作树其余为先前未跟踪截图，未纳入）。

## 8. 剩余问题 / 边界

1. 真机 UI 冒烟待验收（见 §6）。
2. `UNKNOWN_CAUSE` 的根因细分（断连 vs halt vs 时序）需要读卡过程事件，dump-only 无法区分 —— 维持 UNKNOWN 是证据原则的正确行为，不是缺陷。
3. 语义 diff 卡为纯文本报告；若后续要结构化高亮（如值块数值列），再评估，本轮不做。
