# MCT Kotlin v1.0.2 任务报告：首页 NFC 状态卡重构

- 版本：`versionCode 77` / `versionName 1.0.2`
- 分支：`master`
- 范围：仅首页顶部状态区（`NFC 已就绪` → 大号状态卡），其余功能与既有行为未改

---

## 1. 目标与范围调整

**初始目标**：把首页顶部「NFC 已就绪」小提示条替换为 GhostLock 风格大号状态卡，并在其下方新增设备 / NFC 信息卡。

**范围调整（用户确认）**：设备 / NFC 信息卡整体取消，只保留状态卡改造。原计划中的设备名、Android 版本、NFC 开关、能力行等字段不再出现在首页，相关代码与 13 条字符串一并移除，避免留下无引用的死代码。

---

## 2. 实际改动点

| 文件 | 性质 | 说明 |
|---|---|---|
| `app/src/main/java/de/syss/MifareClassicTool/ui/main/HomeStatus.kt` | 新增 | `HomeStatus` 状态模型、`HomeStatusPresentation`、`homeStatusOf()`、`rememberHomeStatusPresentation()` |
| `app/src/main/java/de/syss/MifareClassicTool/ui/components/HomeStatusCards.kt` | 新增 | `StatusTone` 语义色调、`MctHeroStatusCard`（主状态卡）、浅/深色配色表 |
| `app/src/main/java/de/syss/MifareClassicTool/ui/main/MainMenuScreen.kt` | 修改 | 顶部状态区替换为新状态卡；移除旧的 `Quadruple` 四元组拼装与 `MctStatusCard` 调用；引入 `NfcAdapter` / `LocalContext` 判断适配器是否存在 |
| `res/drawable/ic_status_check.xml` | 新增 | 就绪状态勾选图标 |
| `res/drawable/ic_status_alert.xml` | 新增 | 警告 / 受限状态图标 |
| `res/drawable/ic_status_blocked.xml` | 新增 | 不可用状态图标（受限但硬件存在时复用 `ic_nfc_scan`）|
| `res/values/strings.xml`、`values-zh`、`values-zh-rTW` | 修改 | 各新增 4 条文案（受限 / 无硬件两态的标题与副标题）|
| `app/build.gradle` | 修改 | `versionCode 76 → 77`，`versionName 1.1.0-diag.3 → 1.0.2` |

**未改动（边界要求）**：`MCReader.kt`、写卡状态机、Dump 格式、M1 诊断语义、签名与发布脚本、`v1.0.0` / `v1.0.1` 历史。

---

## 3. 状态逻辑

### 3.1 模型

```kotlin
enum class HomeStatus { Ready, NfcDisabled, Limited, NoHardware }
```

- **Ready**：NFC 已开启且设备声明支持 MIFARE Classic；
- **NfcDisabled**：有 NFC 硬件但开关关闭（卡片内提供「去开启」）；
- **Limited**：NFC 已开启但能力受限（应用内"仅编辑模式"，或系统未声明 MIFARE Classic 支持）；
- **NoHardware**：设备没有 NFC 适配器。

### 3.2 映射（不改变既有行为）

`MainMenu` 维护的 `NfcHardwareState`（含 NFC 广播监听与 `onResume` 刷新）保持不变，仅展示层映射：

| NfcHardwareState | 额外条件 | HomeStatus | 文案来源 |
|---|---|---|---|
| `Ready` | — | `Ready` | 既有 `nfc_status_ready_*` |
| `Disabled` | — | `NfcDisabled` | 既有 `nfc_status_disabled_*` +「去开启」|
| `EditorOnly` | — | `Limited` | 既有 `nfc_status_editor_*`（沿用"仅编辑器模式"）|
| `Unsupported` | 有适配器 | `Limited` | 新增 `home_status_limited_*` |
| `Unsupported` | 无适配器 | `NoHardware` | 新增 `home_status_nohw_*` |

判定顺序：`adapter == null` → `NoHardware`；`!isEnabled` → `NfcDisabled`；能力受限 → `Limited`；否则 `Ready`。读 / 写入口的可用性判据（`nfcState == Ready`）未放宽。

---

## 4. UI 设计取舍

- **主状态卡**：24dp 圆角、状态色底 + 1dp 同色系描边、内边距 20/22dp；标题 21sp 加粗、副标题 12.5sp（1.44 行高）；右侧 78dp 圆形图标底 + 44dp 图标，接近参考稿的"系统状态面板"观感。
- **状态色**：`Success / Warning / Danger` 三档，浅色与深色各一套（深色用低饱和底 + 提亮前景），文案与图标同步换色。
- **不做信息面板**：按用户要求移除设备 / NFC 信息卡；首页只表达"NFC 能不能用"这一件事，减少一行行小字带来的视觉噪声。
- **可访问性**：保留 `nfc_status_card` testTag 与 `semantics { contentDescription }`（标题 + 副标题），既有 `btn_*` testTag 未变，UI 测试不受影响。

---

## 5. 测试与构建结果

| 项 | 结果 |
|---|---|
| `:app:assembleDebug` | **PASS** |
| `:app:assembleRelease` | **PASS**（含 `lintVitalRelease`，构建 1m58s）|
| `:app:testDebugUnitTest` | **PASS**：10 suite / 93 tests / 0 failures / 0 errors / 0 skipped |
| 签名核验 | 官方证书 `1B5DA72B…769104`，apksigner 严格核验通过 |
| 自检 | 编译期修正一处缺失 import（`LocalContext`）；移除信息卡后确认无残留引用 |

---

## 6. 已知限制

1. MIFARE Classic 没有可靠的静态探测 API，`Ready` 只表示"NFC 已开且系统声明支持"，不代表任何一张卡必然可读。
2. `FEATURE_NFC_HOST_CARD_EMULATION` 类特性只是系统声明，不能当作实际可用性证据。
3. "仅编辑模式"状态下标题沿用旧文案（"仅编辑器模式"），因为它与"受限"语义不同，未强行统一为"NFC 可用"。
4. 真机浅色 / 深色观感尚未逐机型验收；圆角、字号、图标比例需要微调时改 `HomeStatusCards.kt` 顶部常量即可。

---

## 7. APK

| 项 | 值 |
|---|---|
| 路径 | `dist\release\MCT-Kotlin-v1.0.2.apk` |
| 大小 | 11,159,161 字节 |
| SHA-256 | `E5D6CEFC21343F8C136935013AAB9B88208FD09E7DDE96EF8BA4298987DDFAB2` |
| 包名 / 版本 | `de.syss.MifareClassicTool` / `versionCode 77`、`versionName 1.0.2` |

安装：`adb install -r "…\MCT-Kotlin-v1.0.2.apk"`，或直接把 APK 传到手机点击安装（正式签名，可直接覆盖 `v1.0.1`）。
