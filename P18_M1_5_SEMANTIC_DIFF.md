# P18-M1.5 专业 M1 语义 Diff 报告

- 阶段：P18-M1.5（六阶段长周期任务第三阶段）
- 日期：2026-10-28
- 分支：feature/nfc-emulation @ 4660158（feat(m1.5)）
- 状态：**CODE_COMPLETE + UNIT_TEST_VERIFIED**（92 tests 0 failures；Debug APK 通过）；真机 UI 验收 → DEVICE_VALIDATION_PENDING

---

## 1. 结构化 Diff 能力盘点（5.1 要求逐条对照）

任务书 5.1 的每项要求与实现位置——M1Differ 既有能力已全部覆盖，本阶段验证后**零语义改动**（避免重复逻辑）：

| 5.1 要求 | 实现位置 | 状态 |
|---|---|---|
| 按扇区、块索引对齐 | M1Differ.parseSectors（`+Sector: N` regex + 尾行 trailer + marker 行） | 既有 |
| 统计相同/变化/未知/单侧 | M1Diff{sameBlocks,changedBlocks,unknownBlocks,oneSidedSectors} | 既有；本阶段暴露到 UI |
| trailer 控制字段单独比较 | M1SectorDiff.trailerStatus/oldAc/newAc | 既有 |
| C1/C2/C3 权限变化 | acVerdictChanged（keyBReadable 翻转）+ AC 字符串比对 | 既有 |
| 合法值块数值变化 | M1ValueChange（三重校验通过才数值比较） | 既有 |
| 值块↔普通数据块类型变化 | valueTypeChanged | 既有 |
| 读取状态变化显示 | old:/new: 行（null→"insufficient data"） | 既有 |
| 变化数量/位置/摘要 | formatDiffReport 头部计数+逐块行 | 既有 |

证据红线全部保持：无数据≠全零；UNKNOWN 不计为变化；KeyA 占位不作为密钥变更证据；不推断可写性；Block 0 差异不判 Magic。

## 2. UI 增强（本阶段实施）

### 2.1 结构化统计 chips
- `DiffTool.runDiff` 计算 `M1Differ.diff` 时同时保留结构化结果，映射为 `SemanticDiffStats{changedBlocks, unknownBlocks, sameBlocks, oneSidedSectors, changedValueBlocks, changedAcSectors}` 随 `DiffToolUiState` 传递。
- 语义卡内新增 6 个 `StatChip`（secondaryContainer，横向滚动，testTag `row_semantic_stats`）——打开卡片前即可看到变化规模。
- 数据源与报告文本同源（同一 `M1Diff` 对象），数字与报告永不矛盾。

### 2.2 复制/脱敏导出
- 语义卡新增"复制报告"按钮（`Common.copyToClipboard`，testTag `btn_copy_semantic_diff`）。
- 脱敏属性：`formatDiffReport` 从设计上不含 keyA/keyB 字段（只比对 [12,18) AC 与数据块），复制即脱敏导出，无需运行时清洗。
- UI 文案说明该属性（英文 hint 强调 evidence-based）。

### 2.3 硬编码中文清零（审计 4.2）
DiffToolScreen 11 处硬编码中文字符串全部改为 `stringResource`：
- 全展开/全折叠按钮、语义卡标题、展开/收起切换、空态两分支文案+提示句、SectorBadge 四态（仅在 Dump1/2、完全一致、N 处不同 `%1$d`）。
- strings 新增 `diff_*` 18 条 × en+zh 双语（`diff_n_changes` 使用 `%1$d` 占位符）。
- 其余语言（es/fr/it/pt/ru/zh-rTW）回退英文默认——与 M1.4 处理一致。

### 2.4 字节级 Diff 不退化
- `MCDiffUtils.diffIndices` 字节比较、百分比、扇区展开/折叠、hideIdentical 筛选全部未动。
- `SparseArray→Array<String>` 重建路径（sparseToRaw）未动。

## 3. 性能（5.3）

- `runDiff` 在 Activity 层一次性计算（选择文件/进入时），非 Compose 重组期；`semanticStats` 随 UiState 一次传递，无重复解析。
- 语义卡 chips 为纯渲染；报告文本 `AnimatedVisibility` 折叠时零测量成本。
- 测试语料验证（1K 样例 setupSampleData + 4K 样例）在既有 Compose 测试与合成样例中覆盖；大 dump 主线程解析风险记录到 M1.6 异常矩阵复核清单（截断/混合缺失 dump 的 runDiff 耗时观测，DEVICE_VALIDATION_PENDING）。

## 4. 验证

| 项 | 结果 |
|---|---|
| `:app:compileDebugKotlin` | PASS |
| `:app:testDebugUnitTest` | **92 tests, 0 failures** |
| `:app:assembleDebug` | PASS — app-debug.apk **14,138,194 B / SHA256 A9A056761985129949E5D720464B4BEB5ECD8813E8D0FD5678C82DE14ECEBBC0** |
| 红线 | v1.0.0=fe9746a 未动；未推送；未合并 master；M1Differ 语义零改动 |

## 5. DEVICE_VALIDATION_PENDING

1. 中英 locale 下语义卡 chips/徽章/空态渲染。
2. 复制按钮剪贴板内容核对（无 key 字段）。
3. 4K 大 dump 双文件比较的展开流畅度。

## 6. 下一步

P18-M1.6 隐私安全、异常输入与兼容性专项（审计 4.1 isValidDump 截断下游容错实测、异常输入矩阵、外发路径审计）。
