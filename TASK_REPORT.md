# MCT Kotlin v1.0.2 任务报告：首页 NFC 状态卡重构

- 版本：`versionCode 77` / `versionName 1.0.2`
- 分支：`master`（基于 `2841d30`）
- 范围：首页顶部状态区（状态卡 + 设备/NFC 信息卡），其余功能逻辑未动

---

## 1. 本轮目标

1. 把首页顶部原「NFC 已就绪」小提示条替换为大号状态卡（GhostLock 风格：大圆角、左文右图、状态色底）；
2. 状态卡下方新增设备 / NFC 信息展示，至少两行；
3. 主功能入口（读标签、写标签、文件与转储、工具、帮助）逻辑与跳转保持不变；
4. 状态判断从"一条硬编码文案"收敛为统一状态模型；
5. 产出可安装的 Debug APK，并提供本报告。

---

## 2. 实际改动点

| 文件 | 性质 | 说明 |
|---|---|---|
| `app/src/main/java/de/syss/MifareClassicTool/ui/main/HomeStatus.kt` | 新增 | `HomeStatus` 状态模型、`HomeStatusPresentation`、`rememberHomeStatusPresentation()`、`DeviceNfcInfo` 与 `rememberDeviceNfcInfo()`、设备名解析 |
| `app/src/main/java/de/syss/MifareClassicTool/ui/components/HomeStatusCards.kt` | 新增 | `StatusTone` 语义色调、`MctHeroStatusCard`（主状态卡）、`MctDeviceInfoCard`（信息卡）、浅/深色配色表 |
| `app/src/main/java/de/syss/MifareClassicTool/ui/main/MainMenuScreen.kt` | 修改 | 顶部状态区替换为新卡片；移除旧的 `Quadruple` 四元组拼装与 `MctStatusCard` 调用；新增 `NfcAdapter` / `LocalContext` 依赖 |
| `res/drawable/ic_status_check.xml` | 新增 | 就绪状态勾选图标 |
| `res/drawable/ic_status_alert.xml` | 新增 | 警告 / 受限状态图标 |
| `res/drawable/ic_status_blocked.xml` | 新增 | 不可用状态图标（受限但硬件在时复用 `ic_nfc_scan`） |
| `res/values/strings.xml`、`values-zh`、`values-zh-rTW` | 修改 | 各新增 17 条字符串（状态文案 + 信息卡标签 / 取值） |
| `app/build.gradle` | 修改 | `versionCode 76 → 77`，`versionName 1.1.0-diag.3 → 1.0.2` |

**未改动（按边界要求）**：`MCReader.kt`、写卡状态机、Dump 格式、M1 诊断语义、签名与发布脚本、`v1.0.0` / `v1.0.1` 历史。

---

## 3. 状态逻辑说明

### 3.1 模型

```kotlin
enum class HomeStatus { Ready, NfcDisabled, Limited, NoHardware }
```

- **Ready**：NFC 已开启且设备声明支持 MIFARE Classic；
- **NfcDisabled**：有 NFC 硬件但开关关闭；
- **Limited**：NFC 已开启，但能力受限（应用内"仅编辑模式"，或系统未声明 MIFARE Classic 支持）；
- **NoHardware**：设备没有 NFC 适配器。

### 3.2 映射（不改变既有行为）

既有的 `NfcHardwareState`（由 `MainMenu` 维护，含广播监听与 `onResume` 刷新）保持不变，仅在展示层映射：

| NfcHardwareState | 额外条件 | HomeStatus | 文案来源 |
|---|---|---|---|
| `Ready` | — | `Ready` | 既有 `nfc_status_ready_*` |
| `Disabled` | — | `NfcDisabled` | 既有 `nfc_status_disabled_*` + 「去开启」按钮 |
| `EditorOnly` | — | `Limited` | 既有 `nfc_status_editor_*`（沿用"仅编辑器模式"，避免误导） |
| `Unsupported` | 有适配器 | `Limited` | 新增 `home_status_limited_*` |
| `Unsupported` | 无适配器 | `NoHardware` | 新增 `home_status_nohw_*` |

判定顺序：`adapter == null` → `NoHardware`；`!adapter.isEnabled` → `NfcDisabled`；能力受限 → `Limited`；否则 `Ready`。读/写入口的可用性仍沿用原判据（`nfcState == Ready`），本轮未放宽。

### 3.3 保守文案

MIFARE Classic 没有可靠的静态探测 API（`hasMifareClassicSupport()` 依赖读卡器特性标志，非绝对结论），因此信息卡一律显示 `M1 需实测`，状态卡副标题也不承诺"必然能读"。

---

## 4. UI 设计取舍

- **主状态卡**：24dp 圆角、状态色底 + 1dp 同色系描边、内边距 20/22dp；标题 21sp 加粗、副标题 12.5sp（1.44 行高）；右侧 78dp 圆形图标底 + 44dp 图标，视觉重心右移，接近参考稿的"系统状态面板"观感。
- **状态色**：`Success / Warning / Danger` 三档，浅色与深色各一套（深色用低饱和底 + 提亮前景），文案与图标同步换色，避免深色模式下"浅绿底刺眼"。
- **信息卡**：18dp 圆角、白底（深色为主题 surface）+ 细描边；左侧 68dp 固定标签列 + 右侧取值自动换行，字号 12/13sp，明显低于主卡，读起来是"概览"而不是设置项。
- **不堆字段**：最终保留 4 行（设备 / Android / NFC / 能力），能力行用 `·` 连接，避免变成调试面板。
- **可访问性**：主卡保留 `nfc_status_card` testTag 与 `semantics { contentDescription }`（标题 + 副标题），信息卡新增 `device_info_card` testTag，原有 `btn_*` testTag 未变，既有 UI 测试不受影响。

---

## 5. 取到的设备 / NFC 信息字段

| 行 | 取值 | 来源 |
|---|---|---|
| 设备 | 系统设备名优先，缺失时退回 `品牌 + 型号`（型号已含品牌则不重复） | `Settings.Global["device_name"]`（失败静默降级）、`Build.MANUFACTURER`、`Build.MODEL` |
| Android | `Android <RELEASE> · API <SDK_INT>` | `Build.VERSION.RELEASE`、`Build.VERSION.SDK_INT` |
| NFC | `已开启` / `已关闭` / `无 NFC 硬件` | `NfcAdapter.getDefaultAdapter(context)?.isEnabled` |
| 能力 | `Reader 可用 · HCE 可用 · M1 需实测`（逐项按实际能力替换） | 适配器是否存在、`PackageManager.FEATURE_NFC_HOST_CARD_EMULATION`、固定提示 |

全部为公开 API，无 root、无危险权限、无私有接口。

---

## 6. 测试与构建结果

| 项 | 结果 |
|---|---|
| `:app:assembleDebug` | **PASS**（exit 0） |
| `:app:testDebugUnitTest` | **PASS**：10 suite / 93 tests / 0 failures / 0 errors / 0 skipped |
| APK 版本 | `versionCode 77`、`versionName 1.0.2`、label `MIFARE Classic Tool`、debug 后缀包名 `de.syss.MifareClassicTool.debug` |
| 自检 | 编译期修正一处缺失 import（`LocalContext`）后通过；无新增警告级别以上问题 |

---

## 7. 已知限制

1. **MIFARE Classic 静态能力不可判定**：只能给出"需实测"的谨慎结论，不做"支持/不支持"的绝对断言。
2. **HCE 特性仅代表系统声明**：`FEATURE_NFC_HOST_CARD_EMULATION` 存在不等于实际可用，信息卡按"可用"展示但不作为读卡依据。
3. **设备名来源不统一**：部分 OEM 不写 `device_name`，此时显示 `品牌 + 型号`（如 `OPPO PLB110`），与营销名可能不同。
4. **"仅编辑模式"沿用旧文案**：该状态下标题仍是"仅编辑器模式"，因它与"受限"语义不同，未强行统一为"NFC 可用"。
5. **真机视觉未验收**：本轮只做构建与单测验证，浅色/深色实际观感需用户在真机上确认；如圆角、字号、图标比例需要微调，改 `HomeStatusCards.kt` 的常量即可。

---

## 8. APK

| 项 | 值 |
|---|---|
| 路径 | `Mifare Classic Tool\app\build\outputs\apk\debug\app-debug.apk` |
| 副本 | `dist\debug\MCT-Kotlin-v1.0.2-debug.apk` |
| 大小 | 15,297,182 字节 |
| SHA-256 | `852FE69CE9E926EE22A31CED1D84C2ACD30EEEFB96A7D589E5ECB7E9C6609F85` |

安装：`adb install -r "…\app-debug.apk"`，或直接把 APK 传到手机点击安装（debug 签名，与正式版可共存）。
