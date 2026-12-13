# P18-M1.4 诊断系统产品化报告

- 阶段：P18-M1.4（六阶段长周期任务第二阶段）
- 日期：2026-10-28
- 分支：feature/nfc-emulation @ 3212c3d（feat(m1.4)）
- 状态：**CODE_COMPLETE + UNIT_TEST_VERIFIED**（92 tests 0 failures；Debug APK 构建通过）；UI 交互/真机视觉验收 → DEVICE_VALIDATION_PENDING

---

## 1. 交付内容

### 1.1 卡片概览（新增）
`M1DiagnosticsScreen.kt` 顶部 Card overview 区块（`buildOverview` 纯函数派生，不改 M1Semantics）：

| 行 | 内容 | 证据边界 |
|---|---|---|
| UID (masked) | 块 0 前 4 字节，`A1B2…C3D4` 遮罩显示 | KDoc 注明：7/10 字节 UID 仅显示前 4 字节；不据此判断厂商/安全状态 |
| Capacity | 4K / 2K / 1K / <1K (Mini?) | 标注 "guessed from dump"——截断 dump 会误判为小卡，绝不声称事实 |
| Sectors / blocks | 扇区数与块数（noKey 扇区不计入块数） | INV：无证据块不进统计 |
| Read / not read | 块级计数 | 来自 v2 analyze |
| AC-restricted | CONFIRMED_BY_AC 扇区数 | 仅 AC 行 111 |
| Invalid AC | 反码校验失败扇区数 | |
| No-key sectors | `*No keys` 扇区数 | UNKNOWN 语义 |
| Value blocks | 合法值块计数 | 三重+地址四重校验通过才算 |

### 1.2 扇区详细诊断（新增）
按扇区卡片（`LazyColumn` + `items(key = sectorIndex)`）：

- **verdict 行六态**，与冻结的 v2 文本报告语义严格一致：UNKNOWN（无密钥认证）/ PARTIAL（trailer 不可读）/ AC bytes invalid / ACCESS-RESTRICTED（AC 行 111）/ cause UNKNOWN / OK。
- **展开逐块**：每个数据块显示 READ / NOT READ / UNKNOWN 状态 + NXP Table 8 权限解释（复用 `M1Diagnostics.describeDataBlockPermissions`，经 `M1Semantics.acGroupIndex` 取该块的 AC 组——1K/4K 均正确，4K 大扇区按 0-4/5-9/10-14/15 映射）；trailer 行显示 AC bytes 与 keyBReadable 判定（NXP KeyB 认证限制措辞遵循 46e1af7 冻结规则）。
- **值块**：`value=<n> addr=<a>` 三重校验通过才显示，tertiary 色区分。
- **容器色证据分级**：CONFIRMED_BY_AC → errorContainer；无密钥扇区 → surfaceVariant；其余 → surface。未知状态不用危险色。

### 1.3 用户体验
- **中英字符串**：新增 17 条 × 2 语言（此前 m1_* 条目中文完全缺失，本次补齐 values-zh）。
- **主题**：全部颜色取自 MaterialTheme colorScheme（深浅主题自动适配）。
- **状态保持**：`expandedSectors` 用 `rememberSaveable`（旋转/重建后展开状态保持）；`includeKeys` 刻意**不**持久化——重建后回落 false（安全默认，审计 4.5 决议）。
- **性能**：报告卡 `verticalScroll` 保留；扇区列表改 `LazyColumn`（4K 40 扇区仅组合可见项）；解析仍为 `remember(dumpLines)` 单次计算。
- **空/损坏 dump**：保留既有 invalid-dump 空态卡。
- 既有 testTag 全部保留：`m1_diagnostics_screen` / `m1_include_keys_switch` / `m1_include_keys_warning` / `m1_report_text` / `m1_share_button`；新增 `sector_card_N` / `sector_verdict_N`。

### 1.4 清理
- 删除 ReportMode 死代码 enum（审计 4.3）。
- 删除未使用的 `sectorDetailLines` 函数与 `MCReader` import。

## 2. 语义边界（不变量遵从）

- 未修改 M1Semantics.kt（冻结模块零触碰）——UI 全部消费 `M1DiagnosisV2` 数据。
- 权限解释复用 v1 `describeDataBlockPermissions`（NXP Table 8 修正版），无第三套解析。
- keyBReadable 展示措辞为"CARD STORAGE 状态"语义，未推断读卡器持有状态。
- UID 遮罩默认开启；无任何入口在 includeKeys=false 时泄露 key 字段。

## 3. 验证

| 项 | 结果 |
|---|---|
| `:app:compileDebugKotlin` | PASS（首次失败：`m1_diagnostics_unknown` 引用写错 → 修正为 `m1_diagnostics_sector_unknown`） |
| `:app:testDebugUnitTest` | **92 tests, 0 failures**（30+18+6+10+10+18 XML 逐 suite 核实） |
| `:app:assembleDebug` | PASS — app-debug.apk **14,128,914 B / SHA256 A7D331A2E3A869BB7629C23843BD3BE03E9AA4A41B02066D634E3F3317AA8F50** |
| 红线 | v1.0.0=fe9746a 未动；未推送；未合并 master；MCReader/NFC 核心零触碰；未跟踪截图未删 |

## 4. DEVICE_VALIDATION_PENDING（真机待验收）

1. 1K 与 4K 真实 dump 的概览数字与扇区展开渲染（4K 大扇区逐块 AC 组归属肉眼核对）。
2. 深色/浅色主题下容器色分级可读性。
3. 旋转后展开状态保持、includeKeys 回落 false。
4. 中文 locale 全部新条目显示（无 missing resource 回退英文）。

## 5. 下一步

P18-M1.5 专业 M1 语义 Diff 完善（结构化统计 + DiffToolScreen UI 增强 + 硬编码中文修复，审计 4.2）。
