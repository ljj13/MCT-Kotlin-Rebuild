# P18-M1.7 自动化测试体系与离线验收报告

- 阶段：P18-M1.7（六阶段长周期任务第五阶段）
- 日期：2026-10-28
- 分支：feature/nfc-emulation @ feabc68（test(m1.7)）
- 状态：**UNIT_TEST_VERIFIED**（113 app tests + 8 reader tests，全部 0 failures）；构建回归全绿

---

## 1. 测试语料库盘点（7.1）

任务书要求的 14 类语料与现有覆盖对照（**不新建重复 fixtures**）：

| 语料类别 | 覆盖位置 |
|---|---|
| 标准 M1 1K / 4K | M1ReportLeakageAndPerfTest（full1k/full4k 全扇区合成） |
| 开放访问条件 | M1SemanticsV2Test（FF0780 transport 夹具贯穿全套） |
| B-only 访问条件 | M1SemanticsV2Test（testBOnlyRowWith… 两组） |
| Never 访问条件 | M1SemanticsV2Test（testNeverRowBlockIsConfirmedByAc + 4K 组测试） |
| 非法 AC | M1SemanticsV2Test（000000/FF077F/1807F8）+ M1AdversarialInputTest（全零/非 hex） |
| 合法/非法值块 | M1SemanticsV2Test + M1DiagnosticsTest（正反例+地址四重） |
| 缺失块/截断 | M1AdversarialInputTest（截断/4K 缺块/单行） |
| 未知密钥/部分认证 | M1SemanticsV2Test（NO_DATA/NO_KEYS_MARKER 场景） |
| 数据块变化/Trailer 变化 | M1DifferTest（10 用例）+ 泄露测试（changedBlocks） |
| 4K 大扇区各 AC 组变化 | M1SemanticsV2Test（test4K* 三件套） |

所有数据均为合成非真实凭证，来源即测试源码本身（可重复生成）。

## 2. 新增自动化验证（7.2）

`M1ReportLeakageAndPerfTest.kt`（5 用例）：
- **脱敏输出安全测试**：formatReportV2（1K+4K）/formatDiffReport 输出断言不含 key 哨兵（A1A1A1A1A1A1/B2B2B2B2B2B2）与 keyA=/keyB= 字段——将"报告天然无 key"设计钉死为回归防线；sanitizeReport(false) 掩码哨兵密钥。
- **大 dump 性能冒烟**：4K 全扇区（40 扇区 256 块）analyze×2+diff 一次通过，宽松 5s 预算（防 flaky；totalBlocks==256 精确断言，changedBlocks>=2 语义断言）。无 O(n²) 退化迹象。
- 夹具教训：4K 行布局 0..31 扇区各 5 行、32..39 各 17 行——index 5 是扇区头行不是数据块（首轮 1 败根因，修正为 index 6/201）。

## 3. 离线 UI 验收模式（7.3）

- `M1DiagnosticsActivity` 新增 `EXTRA_M1_DIAG_TEST_SAMPLE`（"de.syss.MifareClassicTool.extra_test_sample"）：传入合成 1K dump（transport / B-only / never / 值块四类扇区）即可在无 NFC 硬件下打开完整诊断 UI。
- **不侵入 Release 生产面**：应用内无任何发送方（仅供 adb/am instrument 注入）；extra 排在真实 dump 之后兜底，不影响正常入口。
- 合成数据全部伪造，无真实卡片材料。
- 评估过 instrumentation 隔离方案：当前 Activity 已是独立 shell（不进导航图），extra 兜底方案侵入面最小，采用。

## 4. 构建回归（7.4）

| 任务 | 结果 |
|---|---|
| `:app:testDebugUnitTest` | **113 tests, 0 failures**（30+18+6+16+10+10+5+18） |
| `:app:assembleDebug` | PASS — app-debug.apk **14,138,194 B / SHA256 B1A4DCF10E47C3A3224D0CAE87F6E3F4012A79838693F8489FA8E53ACF3056AF** |
| `:app:assembleDebugAndroidTest` | PASS（instrumentation 测试编译无错误） |
| `:reader:testDebugUnitTest` | **8 tests, 0 failures**（HceReaderEngineTest） |
| Android Lint | 未单独跑（lint 随 assemble 未报错；完整 lint 分析留待真机阶段，环境允许时） |

## 5. 尚未覆盖（诚实边界）

- Compose UI instrumentation 实跑（androidTest 已编译，需设备/模拟器）→ DEVICE_VALIDATION_PENDING。
- 真 GPU/LazyColumn 滚动帧率（需设备）。
- Lint 完整报告（可作为后续独立任务）。

## 6. 下一步

P18-M1.8 原生 MIFARE Classic 手机模拟专项可行性研究（纯研究+文档，无代码）。
