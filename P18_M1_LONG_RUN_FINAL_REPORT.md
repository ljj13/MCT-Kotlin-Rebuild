# P18-M1 长周期任务总报告（P18_M1_LONG_RUN_FINAL_REPORT.md）

- 任务：P18-M1.3 → M1.8 六阶段连续自主研发（MIFARE Classic 专业分析体系 + 原生模拟可行性预研）
- 周期：2026-10-28 单会话连续执行
- 分支：feature/nfc-emulation，起点 cdbc91c → 终点 **db9250c**
- 总体状态：**全部可自主完成的阶段已完成**；真机相关验收集中列入 DEVICE_VALIDATION_PENDING

---

## 1. 完成的功能（按阶段）

| 阶段 | Commit | 交付 |
|---|---|---|
| M1.3 核心语义审计 | 6c5aa2a docs(m1.3) | 13 模块全文审计；**12 条 M1 技术不变量**（INV-1~12）；7 项发现分级排期；确认 MifareClassicUtil 不存在、无第三套解析体系、46e1af7 冻结归因完好 |
| M1.4 诊断产品化 | 3212c3d feat(m1.4) | 卡片概览（UID 遮罩/容量推测/8 项统计）；扇区详诊列表（六态 verdict+逐块 NXP Table 8 权限+值块，1K/4K 正确分组）；中英 strings 补齐（此前 m1_* 中文缺失）；ReportMode 死代码清理 |
| M1.5 语义 Diff 完善 | 4660158 feat(m1.5) | SemanticDiffStats 六项统计 chips；复制脱敏导出；11 处硬编码中文 strings 化清零；M1Differ 语义零改动（5.1 要求既有能力全覆盖） |
| M1.6 隐私与鲁棒性 | 23c6835 fix(m1.6) | CloneUidTool UID 明文日志脱敏（唯一敏感项）；38 处 Log 全审计；**14 类异常输入矩阵** 16 测（不崩溃/不篡改/不伪结论）；兼容性审计（重建双兜底/私有目录/FileProvider） |
| M1.7 测试与离线验收 | feabc68 test(m1.7) | 报告无 key 泄露回归防线（哨兵断言）；4K 全扇区 256 块性能冒烟（5s 预算）；EXTRA_M1_DIAG_TEST_SAMPLE 离线入口（无 NFC 硬件可用，不侵入 Release 面） |
| M1.8 原生模拟可行性 | db9250c docs(m1.8) | 见 §6 |

## 2. 关键代码位置

- `app/src/main/java/de/syss/MifareClassicTool/M1Semantics.kt` — v2 语义引擎（**冻结**，本周期零改动）
- `ui/m1diagnostics/M1DiagnosticsScreen.kt` — 诊断 UI（概览/扇区详诊/离线样例入口）
- `M1Diagnostics.kt` — v1 详报+describeDataBlockPermissions（NXP Table 8）
- `M1Differ.kt` / `ui/diff/DiffToolScreen.kt` / `Activities/DiffTool.kt` — 语义 Diff+统计 chips
- `M1Sanitizer.kt` — 脱敏（报告行级+dump 位置法）
- `Activities/CloneUidTool.kt:144-149` — UID 日志脱敏修复点
- `app/src/test/.../M1AdversarialInputTest.kt`（16）、`M1ReportLeakageAndPerfTest.kt`（5）— 本周期新增测试

## 3. 修复的实际 Bug

1. **CloneUidTool.kt:147**：用户输入 UID 明文写 logcat → 改为内容遮蔽（M1.6）。
2. （发现即修，跨周期）M1.4 首编译引用错 `m1_diagnostics_unknown` → `m1_diagnostics_sector_unknown`；M1.7 4K 夹具索引错位（index5=扇区头行）→ 6/201。
3. **未发现语义正确性 bug**——M1.3 审计确认权威函数链与 NXP 手册一致；异常矩阵 16 测无实现缺陷（首轮 3 败全为测试预期错）。

## 4. 自动化测试与结果

- **:app 113 tests, 0 failures**（ApduDispatcher 30 + Baseline 18 + LanguageHelper 6 + **AdversarialInput 16** + M1Diagnostics 10 + M1Differ 10 + **ReportLeakageAndPerf 5** + M1SemanticsV2 18）
- **:reader 8 tests, 0 failures**（HceReaderEngineTest）
- `:app:assembleDebugAndroidTest` 编译 PASS（5 个既有 Compose 测试文件，实跑需设备）

## 5. 构建产物与每阶段 Git Commit

- 最终 Debug APK：`app/build/outputs/apk/debug/app-debug.apk` **14,138,194 B / SHA256 B1A4DCF10E47C3A3224D0CAE87F6E3F4012A79838693F8489FA8E53ACF3056AF**
- 提交链（本周期 9 个，全部本地未推送）：6c5aa2a → 3212c3d → e89f3c6 → 4660158 → 62931f1 → 23c6835 → d7fdfdf → feabc68 → 70e840f → db9250c（10 个）
- 红线终检：v1.0.0 Tag=fe9746add521 未动；master=e6303a2 未动（ahead 2 为 P1.3 遗留，本周期零新增）；origin 无 feature 分支（未推送）；工作树干净（未跟踪截图保留）；MCReader.kt 自 cdbc91c 零 diff；未合并 master；未触碰正式签名流程。

## 6. 原生 M1 手机模拟技术结论（M1.8）

- **协议层定性**：官方文档证实 Android HCE=ISO-DEP/14443-4 APDU 模拟，与 M1（14443-3U+Crypto1 认证）不在一层；公开 API 无 ATQA/SAK/UID 配置能力。
- **Find X8s+ 上限**：`setHceTypeAConfig`/NCI RF_SET_CONFIG(0x30-0x33) 仅防冲突层 UID 级伪装（非 CN 固件或 root；region_CN 硬拦）；AUTH 层必失败（无 Crypto1 引擎参与）。
- **路线证伪**：公开 HCE（A）与 eSE applet（E）被协议/权限否定；NCI 直配（C）仍仅 UID 级；HCE-F 帧转发+软件 Crypto1（D）未证实且被实时时序论证强压制；外置硬件（F）是唯一工程成熟方案。
- **卡点**：NFCC 固件层——M1 listen 态协议处理在消费级手机固件中不可及。三个最小可证伪实验（E1/E2/E3）已设计，全部只读隔离环境。
- **对 MCT 的落点**：不构成可承诺的功能路线；MCT 价值在 reader 态分析工具（已建成）。

## 7. 尚未完成/受外部条件阻断（BLOCKED 或 DEVICE_VALIDATION_PENDING）

| 项 | 类型 |
|---|---|
| M1.4 诊断页真机视觉验收（4K 渲染/主题色/旋转保持/中文 locale） | DEVICE_VALIDATION_PENDING |
| M1.5 语义 chips 渲染/剪贴板无 key/4K 流畅度 | DEVICE_VALIDATION_PENDING |
| Compose UI instrumentation 实跑（androidTest 已编译） | DEVICE_VALIDATION_PENDING |
| M1.8 三个最小可证伪实验 | 需授权测试设备 |
| Android Lint 完整报告 | 可选后续 |
| 真机 P18 HCE 联调（另一会话进行中） | 与本任务无关 |

## 8. 后续真正值得推进的工作

1. 真机验收 M1.4/M1.5 UI（设备可用时半天内可完成）。
2. M1Differ 与 M1Semantics 的历史比较增强（任务书提及"历史比较"——当前为双 dump 快照比较，多时间点轨迹可作为独立后续）。
3. 若 E2 实验证实 listen 帧上行通路存在（低概率），重启路线 D 评估；否则归档 M1.8 结论。
