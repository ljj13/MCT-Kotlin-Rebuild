# P18-M1.6 隐私安全、异常输入与兼容性专项报告

- 阶段：P18-M1.6（六阶段长周期任务第四阶段）
- 日期：2026-10-28
- 分支：feature/nfc-emulation
- 状态：**CODE_COMPLETE + UNIT_TEST_VERIFIED**（新增 16 项异常输入测试全绿；总量 108 tests 0 failures）

---

## 1. 隐私与导出路径审计（6.1）

全项目 38 处 `Log.*` 调用逐条审计：

| 位置 | 内容 | 评估 |
|---|---|---|
| **CloneUidTool.kt:147** | `Log.d(..., "onCalculateBlock0 called with uid: '$uid'")` — **UID 明文入 logcat** | **修复**：改为 `(uid content withheld)`，注释说明 UID 可识别真实卡片 |
| HceEmulationService.kt:16-37 | APDU 字节数/生命周期 | 无卡数据，保留 |
| UidLogTool.kt:88-90 | 日志文件路径与条目数 | 无内容泄露，保留 |
| 其余 33 处 | 状态/错误消息（无 dump/key/UID 内容） | 合格 |

其余外发路径：
- **诊断报告**：v2 报告（formatReportV2）设计上无 key 字段；v1 报告含 keyA=/keyB= 仅当用户显式开启 includeKeys 且有红色警示（M1.2 已实现，本阶段复核）。
- **Diff 报告**：formatDiffReport 无 key 字段，复制/分享即脱敏（M1.5 复核）。
- **Dump 分享**：saveDumpToTemp → 应用私有目录（getExternalFilesDir）→ FileProvider 标准分享，用户主动行为；分享后文件留存私有目录属低风险（scoped storage 下其他应用不可读），不改（避免触碰分享流程）。
- **崩溃/调试输出**：无全局 dump 序列化路径。

诚实边界（任务书 6.1 要求的声明）：普通数据块内容不脱敏——"掩盖 Trailer 密钥"≠完全匿名化；分享 dump/报告时用户须自行承担数据块中个人信息的披露。UI 分享入口的既有文案未宣称匿名化。

## 2. 异常输入矩阵（6.2）

新增 `M1AdversarialInputTest.kt`（纯 JVM）：14 类恶意/畸形输入 × 4 个解析器（M1Semantics.analyze / M1Diagnostics.analyzeDump / M1Differ.diff / Common.isValidDump），16 项断言全绿。

矩阵：空、纯空白、缺 Sector 标记、畸形标记、非法 hex、错误行长、截断扇区、越界扇区号(99)、重复扇区、乱序扇区、非法 AC（非 hex 字符）、全零 AC（反码失败）、坏值块（地址反码断）、4K 大扇区缺块、双 dump 容量不一致。

已验证性质：
1. **不崩溃**：四解析器对全部 14 类输入无异常抛出。
2. **不篡改**：解析后输入数组逐字节不变（×4）。
3. **不伪结论**：
   - 结构性输入 → null（无扇区标记/空白）；
   - 全零 AC → invalidAc 计数 + keyBReadable=null + 不猜测；
   - 坏值块 → 回退普通数据（valueBlocks=0）；
   - 单行截断 → 按 MCT 格式语义解析为 trailer-only 扇区，不虚构 NOT READ 块；
   - 容量不一致 → 单侧扇区 ONE_SIDED，绝不当作"变成全零"；
   - 重复扇区 → 计数恒等式 readBlocks+notReadBlocks==totalBlocks 保持。

审计 4.1（isValidDump 截断扇区 err=0）实测结论：下游解析器对截断输入的容错已验证（不崩/不虚构），isValidDump 本身按红线不改。

首轮 3 个失败均为测试预期/夹具错误（修正：单行=trailer-only 语义、全读→restrictedByAc=false 是 M1.1 设计事实、marker 行必须紧跟扇区头），**无实现 bug**。

## 3. Android 兼容性（6.3，代码审计）

| 项 | 现状 | 评估 |
|---|---|---|
| Activity 重建 | 全部 Activity `configChanges="orientation|screenSize"`（旋转不重建，旧式兼容）+ 7 处 onSaveInstanceState 保存链；M1.4/M1.5 Compose 页 rememberSaveable 兜底 | 双保险，合格 |
| 文件权限 | requestLegacyExternalStorage（Android 10-）+ 私有目录策略（Android 11+ 无需权限） | 合格 |
| 分享 URI | FileProvider + grantUriPermissions，标准实现 | 合格 |
| Dump/Key 格式 | 未改动任何读写格式（红线 11） | 合格 |
| 大小写/编码 | hex 全部 Locale 无关处理（uppercase 用于展示，解析容忍大小写） | 合格 |

未验证项（禁止把静态分析当真机验证）：多厂商 Android 12-16 实机行为 → DEVICE_VALIDATION_PENDING。

## 4. 验证

| 项 | 结果 |
|---|---|
| M1AdversarialInputTest | **16 tests, 0 failures** |
| :app:testDebugUnitTest 全量 | **108 tests, 0 failures**（30+18+6+10+10+18+16） |
| CloneUidTool 日志修复 | 编译通过（功能逻辑零触碰） |

## 5. 下一步

P18-M1.7 自动化测试体系和离线验收工具（合成语料库、离线 UI 验收入口评估、构建回归）。
