# P18-M1.1 实施报告：M1 语义诊断 / Diff / 脱敏

> 分支 `feature/nfc-emulation` · 2026-10-27 · 前置：P18-M1（d88c63c P18_M1_RESEARCH.md）
> 红线遵守：未合并 master、未推送远程、未动 v1.0.0 Tag、未改 MCReader 核心/写卡状态机/Dump 格式。

## 1. 交付物

| 文件 | 性质 | 说明 |
|---|---|---|
| `M1Semantics.kt` | 新增（主代码） | 语义 v2 诊断：`BlockReadStatus{READ, BLOCK_NOT_READ, SECTOR_NO_KEY}` 三分 + 值块解码（`M1ValueBlock.parse`，值三重/反码 + 地址四重校验）+ `formatReportV2` |
| `M1Differ.kt` | 新增（主代码） | 语义 Diff：`DiffStatus{SAME, CHANGED, UNKNOWN, ONE_SIDED}` 四态；数据块逐块比对、AC 语义比对、值块数值变化、类型翻转标记；`formatDiffReport`（无密钥输出） |
| `M1Sanitizer.kt` | 新增（主代码） | 脱敏：`sanitizeReport`（keyA=/keyB= 行级掩码，兼容旧格式）/`sanitizeDump`（trailer 位置化识别，KeyA/KeyB 掩码，AC+GPB 保留） |
| `ui/m1diagnostics/M1DiagnosticsScreen.kt` | 新增（Compose） | 只读诊断页：摘要卡（READ/NOT READ/UNKNOWN/AC-RESTRICTED）+ 报告（默认脱敏）+ "含密钥"显式开关 + 分享 |
| `M1SemanticsV2Test.kt` | 新增（测试） | 22 用例（SemanticsV2 12 + Differ 10） |
| `DumpEditor.kt` / 菜单 / Manifest / strings | 接线（最小改动） | 菜单项 `menuDumpEditorM1Diagnostics` → `openM1Diagnostics()`（dump 校验失败 toast 后启动诊断 Activity） |

### 验证矩阵（全部实跑）

- `:app:compileDebugKotlin` PASS
- `:app:testDebugUnitTest` **86 tests, 0 failures**（ApduDispatcher 30 + Baseline 18 + LanguageHelper 6 + M1Diagnostics 10 + M1Differ 10 + M1SemanticsV2 12）
- `:reader:testDebugUnitTest` **8 tests, 0 failures**（HceReaderEngineTest，本轮未改动 reader）
- `:app:assembleDebug` PASS → `app\build\outputs\apk\debug\app-debug.apk`（14,120,174 B，SHA256 `373E746C9D97E601D3DE354F54C0B9A42DD31A177084A68219826B644D455B33`，debug 密钥，正式签名体系未触碰）

## 2. 语义模型（对 P18-M1 缺口的修复）

P18-M1 的 `M1Diagnostics` 只能区分"读到了/没读到"。M1.1 引入显式证据分级：

```
READ            块字节在 dump 中存在（证据=hex 行）
BLOCK_NOT_READ  块级 NO_DATA 行（读卡器尝试过该块但失败——典型为 AC 禁读）
SECTOR_NO_KEY   整扇区缺失 / "*No keys found or dead sector"（没有任何证据）
```

**核心规则（来自 goal 约束④）：认证失败 ≠ 加密。**

- 整扇区无 key → 全部 `SECTOR_NO_KEY`，报告写 `UNKNOWN (no key authenticated)`，**不出现任何"加密/加密卡"表述**；
- trailer 可读 + AC 矩阵有效 + 存在数据块未读 → 这是唯一允许的"AC 限制"结论（`accessRestrictedByAc=true`，证据齐备）；
- trailer 不可读 → `accessRestrictedByAc=null`（既不能说受限也不能说不受限）；
- AC 字节反码校验失败 → `acValid=false` 单列计数（不猜测）；
- modeled 占位块（"*No keys" 扇区展开）不进 `totalBlocks` 等任何统计——卡片从未报告过它们。

## 3. Diff 语义（对 goal 约束③）

双侧都有证据才可比；任一侧缺证据 → `UNKNOWN`（"无法比较"），绝不报 `CHANGED`。
值块双侧均有效且字节不同 → 数值变化（`value: 100@0 -> 300@0`）；单侧是值块 → `VALUE-BLOCK TYPE CHANGED`（不计数值变化）。
trailer 单独走 `trailerStatus`（AC 语义比对），`sameBlocks/changedBlocks` 只统计数据块。

## 4. 脱敏（对 goal 约束⑤）

- 报告默认无密钥（v2 报告格式根本不输出 keyA/B；diff 报告同样）；
- `sanitizeDump`：按扇区头位置定位 trailer（4/16 块规则与 MCT 编辑器一致），KeyA(0..11)/KeyB(20..31) → `XXXXXXXXXXXX`，AC+GPB(12..19) 保留，数据块不动；
- 掩码字符 `X` 在 hex 字母表之外——被掩码的 dump 有意不可再通过 `isValidDump` 导入（给人看，不是给机器吃）；
- Compose 页 "Include key material" 开关默认 OFF，导出/分享走同一默认。

## 5. 调试中固化的技术事实（补充 P18-M1 RESEARCH §7）

1. **AC 解码实测**（PowerShell 移植 MCT 公式逐值验证）：
   - `FF0780`（运输配置）block3 处 c=(0,0,1) → **keyB 可读 = true**（旧文档表述需按此修正理解：运输配置下 keyB 可读是因为 c3=1 且 c1=0）；
   - `787788` block3 c=(0,1,1) → false；`08778F` block3 c=(0,1,1) → false；
   - `000000`、`FF077F` 反码校验失败 → 非法 AC（全零是非法的——常被误认为"开放"）。
2. **值块地址域**：四重 `addr ~addr addr ~addr`，addr=0x0A → `0A F5 0A F5`（不是 0A FF…——初版测试夹具即错在这里）。
3. **M1Diagnostics.analyzeDump 的 16 块扇区**：trailer 用 block3 的 AC 位覆盖 block 3..15（`trailerAcIdx=3` 固定），Differ/Semantics 同规则。
4. **MCT `isValueBlock` 逐字节定义**：`b0==b8 && (b0 xor FF)==b4` 逐字节四组 + 地址域 `b12==b14 && b13==b15 && (b12 xor FF)==b13`。
5. **PS 侧经验**：jadx 单类反编译 20–60s/类；rea search 输出 YAML 需 Out-File 后 Select-String。

## 6. UI 接线说明

入口：DumpEditor 菜单 → "M1 Diagnostics (Semantic)"。
行为：`checkDumpAndUpdateLines()` 失败 → 既有 toast；成功 → `M1DiagnosticsActivity`（`EXTRA_M1_DIAG_DUMP` 顶层常量传 StringArray）。诊断页零 NFC 依赖，纯函数渲染。
Activity 声明 `configChanges="orientation|screenSize"`，无 exported。

## 7. 未做与边界（诚实清单）

- **真机未验证**：本轮全部为 JVM 单测 + 构建，无设备 UI 冒烟（需要用户侧装机点击验证菜单项与页面渲染）。
- Diff 的输入仍来自两个已有 dump 文件（后续可接 DiffTool 的双 dump 入口，本轮只提供引擎+报告，未改 DiffTool 界面）。
- `MCReader`/`WriteTag`/dump 存储格式零改动（红线）。
- HCE 相关（P18 原 HceEmulationService/ApduDispatcher）本轮未触碰，30 个 ApduDispatcherTest 回归通过。

## 8. 下一轮候选（非承诺）

1. 真机冒烟：读一张 M1 → ReadTag → DumpEditor → M1 Diagnostics 菜单 → 截图归档。
2. DiffTool 页面接入 `M1Differ`（UI 层，引擎已就绪）。
3. `sanitizeDump` 输出接"分享脱敏 dump"菜单项。
