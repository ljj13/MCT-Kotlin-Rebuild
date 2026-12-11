# MCT Kotlin 重建版 · 全量代码审计报告

- 日期：2026-12-10
- 基线提交：`50d6f50`（feature/ui-consolidation，工作树干净）
- 审计方式：4 路并行只读审计（Activities / ui Compose / 核心与模拟卡 / 构建资源测试）+ 主控逐条复核关键指控
- 审计范围：`app/src/main` 69 个 Kotlin 文件 21,632 行；`reader` 模块 4 文件；`verifier` 模块；3 个 Gradle 模块的构建配置、Manifest、资源、CI 脚本
- 未覆盖：无设备/模拟器，所有"真机行为"类结论均为静态推断

> **历史说明（2026-12-11 追加）**：本报告是对 `50d6f50` 快照的时间点审计。其中涉及的 P18 HCE 实验线（`app/.../emulation/`、`reader` 模块、`HceManager` / `HceScreen` / `HceReaderScreen` 等问题条目）已于后续提交整体移除，相关代码不再存在于当前代码库；其余条目仍有效。

---

## 0. 总体结论

| 维度 | 评价 |
|---|---|
| 可构建性 | ✅ `assembleDebug` + `testDebugUnitTest`(113/0) + `lintDebug`(0 error) 通过 |
| 架构一致性 | ✅ 24/24 入口统一 `MctTheme`；`MctMessageDialog` 用 `AnnotatedString.fromHtml`，无 HTML 注入面 |
| 迁移回归 | ⚠️ **3 处确认回归**（DumpEditor 追加损坏、KeyEditor 脏标记、state 不入 saveable） |
| 数据完整性 | ⚠️ 2K 卡高段扇区读取错误、保存丢不可读扇区、失败无回滚 |
| 发布链路 | ⚠️ release 可静默未签名、CI 只跑 assemble、版本号与上游冲突 |
| 测试体系 | ⚠️ 单元测试集中在纯逻辑层；NFC/HCE/写卡主链路 0 自动化覆盖 |

一句话：**代码可跑、UI 已收口，但存在 2 个应立即修的 P0（中文崩溃、追加保存损坏 dump）和一组 P1 数据/发布风险；E2E 与 NFC 主链路无自动化保护。**

---

## 1. P0 — 立即修复

### P0-1 中文环境 Diff 页面崩溃（格式串非法）[已核实]
- 位置：`app/src/main/res/values-zh/strings.xml:612` → `<string name="diff_n_changes">%1 个块不同</string>`
- 使用：`ui/diff/DiffToolScreen.kt:419` `stringResource(R.string.diff_n_changes, sector.diffCount)`
- 证据：`%1` 后接空格对 `String.format` 是非法转换，格式化抛 `UnknownFormatConversionException`。默认 `values/strings.xml:318` 是 `%1$d differing blocks`（正确）。lint 已报 `StringFormatCount`。
- 修复：改为 `%1$d 个块不同`；把 `StringFormatCount` 提为 error。

### P0-2 Dump 追加保存写入 `# Append` 注释，文件随即不可用 [已核实的迁移回归]
- 位置：`Activities/DumpEditor.kt:446` `Common.saveFileAppend(file, data, isDump)`
- 语义：`Common.kt:447-459` 第三参 `comment` 为 true 时插入 `# Append #######################`；`Common.isValidDump()` 对非 `+`/`*`/32 位 hex 行返回 2 → 之后无法再打开。
- 结论：迁移时把 `comment` 误传成 `isDump`（原 Java 版经 `Common.checkFileExistenceAndSave` 走 `!isDump` 语义，该函数已在迁移中删除）。
- 修复：`Common.saveFileAppend(file, data, !isDump)`，并补"dump 追加后 `isValidDump==0`"单测。

---

## 2. P1 — 数据正确性与迁移回归

### P1-1 DumpEditor 保存静默丢弃"不可读扇区"（数据丢失）[已核实，上游遗留非本次引入]
- 位置：`Activities/DumpEditor.kt:290-313`（`if (!sector.editable) continue` 后重建 `mLines`）+ `ui/dumpeditor/DumpEditorScreen.kt:77`（`editable = errorText == null`）+ `Activities/ReadTag.kt:178`（读失败扇区写 `*No keys found or dead sector`）
- 证据：`checkDumpAndUpdateLines()` 只重建可编辑扇区 → "读标签→保存"会丢掉所有缺 key 扇区；`isValidDump` 不校验扇区齐全，重开不报错。
- 溯源：迁移前版本同样丢弃（`fbeb527^` 中 error 扇区 TextView 无 `real_header` tag，不被收集）——**属继承缺陷**，非本次回归，但后果是数据损坏。
- 修复：对 `!editable` 扇区写回 `+Sector: N` 与原 `*…` 行；补"16 扇区含 1 个 * 扇区"往返单测。

### P1-2 KeyEditor 脏标记在保存对话框弹出前清零，取消即可静默丢弃修改 [已核实的迁移回归]
- 位置：`Activities/KeyEditor.kt:242-251`（`onSave()` 先 `checkDumpAndUpdateLines()`，其末尾 `hasChanges=false`）→ 之后才 `showSaveDialog=true`；`ui/keyeditor/KeyEditorScreen.kt:257-260` 取消分支只关对话框
- 后果：点保存→取消→返回键不再提示，未保存修改丢失；保存冲突选"取消"同样。
- 修复：`mKeysChanged=false` 移到 `onSaveSuccessful()`；`checkDumpAndUpdateLines()` 不改脏标记；`removeDuplicates()` 也走统一 `markDirty()`。

### P1-3 24 个 Compose 屏状态不入 `rememberSaveable`，旋转即丢输入 [已核实]
- 位置：全包仅 `ui/m1diagnostics/M1DiagnosticsScreen.kt` 用 `rememberSaveable`；`ui/accesscondition/AccessConditionScreen.kt:63-76`（`acMatrix` 3×4 字节数组纯 `remember`）、`ui/valueblock/ValueBlockScreen.kt:55-57`、`ui/importexport/ImportExportScreen.kt:87-89`、`ui/diff/DiffToolScreen.kt:121` 等
- 后果：旋转/深色切换/分屏后手工输入与解码结果全丢，且 Activity 侧无镜像可恢复。
- 修复：优先 AC 工具 + ValueBlock + ImportExport + Diff 的输入态；矩阵用 `Saver` 序列化为 12 字节 hex。

### P1-4 MainMenu 每次启动覆盖标准密钥文件 [已核实，待溯源]
- 位置：`Activities/MainMenu.kt:743-759` `copyStdKeysFiles()` 对 assets 中每个文件直接 `FileOutputStream` 覆盖，无 `exists()` 判断；而 KeyEditor 允许用户编辑这些文件。
- 后果：用户对 `std.keys` 的修改每次冷启动被冲掉。
- 修复：`if (!file.exists())` 才复制；升级内置密钥改用新文件名 `std-vN.keys`。

### P1-5 单块写卡在主线程同步执行 NFC I/O（ANR）[已核实]
- 位置：`Activities/WriteTag.kt:332` → `:536-582` `writeBlock()`：`checkForTagAndCreateReader` + 两次 `writeBlock` + `close` + Toast + finish 全在主线程，无进度、无重入保护。
- 对照：同文件批量写 `:965-995` 已是 `Thread` + `WriteProgress`。
- 修复：移入后台线程复用 `WriteProgress`；结束回主线程。

### P1-6 WriteTag 两处必现崩溃 [已核实]
- `Activities/WriteTag.kt:1137` `MifareClassic.get(currentTag).sectorCount` 未判 null（外接/非 MFC 标签必崩）。
- `Activities/WriteTag.kt:1086-1087` VTR 值 `toLong()` 无 `toLongOrNull()` 守卫，输入非数字即崩。

### P1-7 导入同名文件无确认直接覆盖 [已核实]
- 位置：`Activities/ImportExportTool.kt:351-352` 直接 `Common.saveFile(destination, …)`（截断写），无冲突对话框；批量导入同名互相覆盖。

### P1-8 读卡器测试 CPLC 失败仍报 PASS [已核实]
- 位置：`reader/.../HceReaderEngine.kt:154`（`isCplcSuccess` 只记录）、`:170-178`（无条件 SUCCESS）
- 后果：RF 验收核心结论失真。修复：任一步骤失败即 FAILED 并记录首因。

### P1-9 Mifare Classic 2K 卡 32-39 扇区只读 4/16 块 [已核实]
- 位置：`MCReader.kt:174-182`（只有 `SIZE_4K && sector>31` 才 16 块）、`:212-219`（trailer 取"最后读到的块"→2K 高段写成 block 3）
- 后果：2K 卡高段 dump 缺 12 块、`isKeyBReadable` 读错块。修复：用 `mfc.getBlockCountInSector(sectorIndex)`。

### P1-10 `valueTransferRestore` 失败无回滚，暂存块被永久改写 [已核实]
- 位置：`MCReader.kt:669-731`：先写 stage 再 restore，失败直接 `return -1`，不恢复 stage 原值。
- 修复：操作前保存 stage 原始 16 字节，所有失败路径先回滚。

### P1-11 release 可静默产出未签名 APK [已核实]
- 位置：`app/build.gradle:35-37`（仅 `MCT_REQUIRE_SIGNING=true` 才抛错）、`:59-61`（`storeFile==null` 即跳过签名）
- 修复：release 默认 fail-fast；`build_all.ps1` 断言产物已签名。

### P1-12 包名/版本号与上游冲突，升级路径自相矛盾 [已核实]
- `applicationId de.syss.MifareClassicTool`（同上游）、`versionCode 71`、`versionName 1.0.0`、release 新密钥 → 既不能覆盖安装上游也不能并存。
- 修复：二选一——改 `applicationId` 以便并存，或复用上游密钥且 `versionCode > 71`。

### P1-13 CI 不跑测试与 lint，action 版本过期 [已核实]
- `.github/workflows/ci.yml:24` 仅 `./gradlew assemble`；`actions/checkout@v3`、`setup-java@v3`、`gradle-build-action@v2` 均已弃用。
- 修复：`testDebugUnitTest lintDebug assembleDebug` + `setup-gradle@v4` + `permissions`/`concurrency`。

### P1-14 About 弹窗状态双源，菜单入口死路径 [已核实]
- `Activities/MainMenu.kt:100` `mShowAboutDialogState` 只写不读；实际弹窗由 `ui/main/MainMenuScreen.kt:107` 本地 `remember` 驱动；`:546-549` 菜单 inflate 后 ActionBar 已 hide → 死代码。`MctAboutDialog.kt:290` 仅 2 个 tag 无测试。

---

## 3. P2 — 中优先级（按域）

### 3.1 线程与资源
- `WriteTag.kt:994-1053` 写卡线程持有 Activity 引用、Handler 不清理，旋转后旧实例继续写卡。
- `WriteTag.kt:811` 主线程 `isWritableOnPositions` 认证全扇区（40 扇区秒级，ANR 风险）。
- `KeyMapCreator.kt:302/315` 主线程连接+解析全部密钥文件；`:316-319` 0 key 静默返回。
- `UidLogTool.kt:89` onResume 主线程读整个 UID 日志。
- `ImportExportTool.kt:306-391` 主线程转换 4K dump。
- `CloneUidTool.kt:241/247/252` 三处 early-return 未 close reader（NFC 资源泄漏）。
- `MCReader.kt:372-381` autoReconnect 无上限无取消、吞 InterruptedException；`:114-117`/`:319` 取消标志被重置且非 Volatile；`:835-870` `join(500)` 后不校验 isConnected 即返回 true。
- `MCReader.kt:258-279` `writeBlock0Gen3` 不校验 SW、异常路径不 close、恒返回 0。
- `Common.kt:338-363` `readUriRaw` IOException 分支不关流；`Common.kt:530-541` `saveFile(Uri)` 用 `"rw"` 不截断且失败不关流。
- `HceManager.kt:168/199-254` Binder 线程写 Compose 快照状态；`getSanitizedDiagnostics` 无同步遍历。

### 3.2 正确性与健壮性
- `Common.kt:1131-1168` `isValidDump` 不校验末扇区块数（截断 dump 放行）。
- `MCDiffUtils.kt:67-68` 行长度不一致直接越界（截断 dump → 崩溃）。
- `Common.kt:471` `saveFile(File)` 无临时文件+rename 原子性。
- `ValueBlocksToInt.kt:73`、`AccessConditionDecoder.kt:67` `EXTRA_*` 数组 `i+1` 越界。
- `M1Semantics.kt:289/328` 截断扇区把末行当 trailer 误判。
- `ApduDispatcher.kt:107-109` ECHO/SELECT 响应无视 Le；`:34-36` 短 APDU 返回 6F00 而非 6700。
- `Common.kt:1447-1457` `ascii2Hex` 对 >0xFF 字符输出超长 hex。
- `DumpEditor.kt:754` 每次保存重复拼 `.keys`；`DumpEditor.kt:736` keys 提取未跳过 `*` 行，产出垃圾 key。
- `ReadTag.kt:185-192` 失败态立刻 finish，失败界面不可见。

### 3.3 UI/UX 与一致性
- 7 个文件 35 处硬编码中文未走 `stringResource`（CloneUid/AccessConditionDecoder/KeyEditor/UidLog/ValueBlocksToInt/DumpEditorPrototype 等）。
- `DiffToolScreen.kt:402-420/560-605` 12 个写死浅色 hex，深色主题不自适应；`DumpEditorScreen.kt:121-122` 写死 `0xFF1976D2/0xFFD32F2F`。
- `MctStartupDialogs.kt:65/85-121` 文档称"链接可点"但 `Text` 未接 `withLink`，链接无响应；`:141/169` testTag 用资源 ID 数字（测试脆弱）；`:138/166` 按钮定高 `maxLines=2` 会截断德语/大字体。
- `MainMenuScreen.kt:81/146` 未用 `MctTopAppBar`；`:500-519` 标题 `maxLines=1` 无 ellipsis；`:333-427` 自造工具对话框（单列网格、关闭按钮放 dismiss 位）。
- `HelpAndInfoScreen.kt:52-87` WebView 无 `DisposableEffect{destroy()}`、外链不拦截、`allowFileAccess=true`。
- `ReadTagScreen.kt:8-9` 重复 import；进度条无 current/total。
- `UidLogScreen.kt:154/159` 列表无 key、testTag 用 UID 会重复。
- `WriteTagScreen.kt:231` 写块按钮未传 enabled（组件默认 true）；模式卡 `clickable` 无 `selectable` 语义。
- `WriteTagShell.kt:20-24/48` KDoc 过期（仍称 XML 未迁）、半透明容器破坏对比度契约。
- `components/MctComponents.kt:567/786` `MctDangerButton`/`MctConfirmDialog` 0 调用；6 处空态各写各的。
- `KeyEditorScreen.kt:225` 仍 `AndroidView(AppCompatEditText)`，与 DumpEditor 全 Compose 两套交互。
- `ui/dumpeditor/DumpEditorPrototypeScreen.kt` 827 行死页（Manifest 未注册）。

### 3.4 主题与资源
- styles.xml 只映射 `colorError/colorOnError`，`mct_error_container/mct_on_error_container` 已定义未用（与"全量映射"提交信息不符）。
- `Theme.kt:81` `dynamicColor=true` 但只覆写少数角色 → 壁纸色与品牌 XML 混搭。
- 全工程无 Insets 处理，靠 `values-v35` opt-out 撑着（targetSdk 36 即失效）。
- 52 个未使用资源（48 字符串 + 2 主题色 + 3 drawable）；`values/colors.xml:23-32` 旧调色板残留。
- 翻译缺口：es 缺 207、fr 154、it 135、pt 152、ru 152、zh-rTW 45、zh 6（`m1_diagnostics_*`）；lint `MissingTranslation` 未启用。
- `AndroidManifest.xml:37` `requestLegacyExternalStorage` 在 targetSdk 35 是死配置；`:60` activity-alias 上的 `launchMode` 无效属性；`:26` `uses-feature nfc required=true` 屏蔽无 NFC 设备。

### 3.5 构建与工程
- 依赖滞后且跨模块重复（appcompat 1.6.1/core 1.13.1/activity-compose 1.9.3，BOM 2024.10）；无 version catalog；`rules`/`runner` minor 不齐。
- `minifyEnabled=false` + `shrinkResources=false`，而资源反射 `getIdentifier` 有 4 处（AC/TagInfo），无 `keep.xml` 保护（proguard-rules.pro 注释已警告）。
- Gradle wrapper 无 `distributionSha256Sum`；`.gitignore:48` `*.jar` 会吞 wrapper jar（靠先入库维持）。
- `.gitignore:17-18` 忽略 `sign_release.ps1`/`publish_release.ps1`；`renovate.json` 用废弃 `config:base`。
- `verifier` 模块空壳（无 Activity/源码）却参与签名。
- 5 个 AGP9 兼容开关（`gradle.properties:4-8`）+ `configureondemand=true`。
- 签名路径/别名硬编码在 `app/build.gradle:29-32` 与 `build_all.ps1:45`。

---

## 4. P3 — 低优先级/异味（摘要）
- `MainMenu.kt:326/588/592` 外部 intent 透传（lint UnsafeIntentLaunch）→ 白名单校验 + 显式 Intent。
- `BasicActivity.kt:55-63` `onNewIntent` 未 `setIntent`。
- `WriteTag.kt:441-458` 先 close 后用 `reader.size`；`:1016` 取不到数据计为成功。
- `Common.kt:257-260` `getFile` 无路径规范化；`:387-394` 捕获 OOM；`:427-428` 空 catch。
- `Common.kt:612-620` UID 明文日志无上限无开关。
- `M1Diagnostics.kt:236-241` 旧报告打印明文密钥（仅"包含密钥"开关时）；`M1Sanitizer` 只认 `keyA=/keyB=`。
- `HceManager.kt:327` 版本号硬编码 `" (71)"`；`:328-330/364-375` 报告含设备指纹与完整 APDU 却自称脱敏。
- `HceScreen.kt:203` 自检结果被忽略，无条件提示"成功"。
- `HceReaderScreen.kt:82` `contentDescription="Back"` 英文。
- `MctComponents.kt:528` `MctActionButton.enabled` 默认 true（陷阱）。
- 12 个方法仍留 `(view: View? = null)` 参数（XML 时代残留）；35 处 `@Suppress("UNUSED_PARAMETER")`。
- `KeyEditor.kt:65` `val intent = intent` 遮蔽；`M1DiagnosticsScreen.kt:465` `format` 无 Locale。
- `Difficulty`：`AccessConditionScreen.kt:91-142` 双份映射表；`MainMenuScreen.kt:431` 自制 `Quadruple`。
- 间距三套体系并存（10/14/16dp），无 `MctSpacing`。

---

## 5. 测试体系缺口

1. **NFC 主链路 0 自动化**：`MCReader` 读/写/认证/重连无单测；写卡路径（`WriteTag`）只有表单元素断言。
2. **HCE 服务 0 测试**：`HceEmulationService`/`HceActivity` 无测试；`ApduDispatcherTest` 依赖 `unitTests.returnDefaultValues=true` 伪造 `DEACTIVATION_LINK_LOSS=0`，真实分支从未执行。
3. **解析/保存逻辑无纯 JVM 测试**：`DumpEditor` 解析保存、`MCDiffUtils`、`AccessConditionDecoder` 算法、`Common.isValidDump`。
4. **仪器测试是冒烟级**：22 个文件多为 1-3 个用例的"能渲染"，且必须在真机跑、CI 不跑。
5. **无配置变更测试**（旋转/recreate），与 P1-3 呼应。
6. **无主题双真值一致性校验**（`Color.kt` vs `styles.xml`/`colors.xml`）。

---

## 6. 修复批次建议

| 批次 | 内容 | 预估 |
|---|---|---|
| B1 立即修 | P0-1 格式串；P0-2 append 参数（+2 单测）；P1-6 两处崩溃 | 0.5 天 |
| B2 数据正确性 | P1-1 保存保留不可读扇区；P1-9 2K 扇区；P1-10 回滚；P1-2 脏标记；P1-4 密钥覆盖 | 1.5 天 |
| B3 发布链路 | P1-11 签名 fail-fast；P1-12 包名版本决策；P1-13 CI；LIBS 版本目录 | 1 天 |
| B4 UI/状态 | P1-3 saveable；P1-5 写卡后台化；硬编码中文化；死代码清理；动态取色/Insets | 2 天 |
| B5 测试补强 | MCReader/Common io/MCDiffUtils 纯 JVM 测试；CI 跑 unit+lint | 2-3 天 |

---

## 7. 报告分工与可信度

- 4 份原始审计（Activities 6.0K / ui 8.3K / 核心 6.9K / 构建 7.7K）由并行只读子审计产出，逐条带 file:line。
- 主控复核并修正 3 处：
  1. "DumpEditor 丢不可读扇区"被列为迁移回归 → 实为继承缺陷（错误标注严重性来源，问题本身成立）。
  2. "About 菜单入口失效"成立，但补充：菜单本身在 NoActionBar 下整体不可达，非仅 About。
  3. "zh 格式串崩溃"确认成立并升级为 P0。
- 未经设备验证的推论（真机渲染、签名实测、R8 剥离结果）已在各条标注或列入"未覆盖"。

