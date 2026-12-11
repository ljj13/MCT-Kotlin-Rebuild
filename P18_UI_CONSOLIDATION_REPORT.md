# P18 UI 整合报告（MCT Compose 统一化）

日期：2026-12-10
分支：`feature/ui-consolidation`（基于 `feature/nfc-emulation` @ 3dabfff）
范围：仅 UI 层统一，不触碰业务语义、协议层、HCE/Reader 实验代码。

---

## 1. 背景与问题

审计发现 21 个 Activity 已是 Compose，但存在四类"UI 两套并存"问题：

| 问题 | 证据（整合前） |
|---|---|
| 21 份死布局/死菜单（XML 布局早已无人引用） | `activity_*.xml` 21 份、死 menu XML 5 份 |
| 遗留 `AlertDialog.Builder`（原生 Holo 风格）散落在 Compose 页面 | CloneUidTool 5 处、TagInfoTool 1 处、InfoTool、ImportExport、KeyEditor、MainMenu×2、Preferences×2、HceActivity×3、DumpEditor×2、MctDonateDialog |
| 部分 Activity 仍是「XML 根 + ComposeView」混合体 | DumpEditor、WriteTag |
| 色彩分散（`ui/theme/Color.kt` + `Common.kt` 自定色 + XML `colors.xml` 三处各自为政） | `Common.setTheme` 手工 16 色派生 |

## 2. 实施内容（6 个提交）

| 提交 | 内容 |
|---|---|
| `69a2e10` | 删除 21 份死布局/死菜单（`activity_*.xml` 21 份 + menu 5 份）及 ImportExport 失效菜单重载 |
| `580f401` | 新增通用 `ui/components/SaveConflictDialog.kt`（Compose 保存冲突三选一）+ ExportFormatDialog M3 化 + KeyEditor 冲突对话框迁移 |
| `fbeb527` | DumpEditor 全 Compose 化（删除 `activity_dump_editor.xml` 根布局、`mLinearLayout` 外壳、2 个 Builder），`IActivityThatReactsToSave` 接口下线（唯一实现者即 DumpEditor） |
| `52a65e6` | MainMenu（帮助/关于/致谢 3 个 Builder 及嵌套二级对话框）与 Preferences（选项导出/导入/偏好变更 3 个 Builder）全部 M3 化 |
| `4f71edc` | 主题属性化：`colors.xml` 增补 `mct_secondary`，`themes.xml` 两套主题（AppCompat + Overlay）改用 `?attr/colorPrimary/colorSecondary/colorBackground` 引用 Compose 同源色，`Color.kt` 导出 11 个调色板常量供 `MctTheme` 使用；不再依赖 `setTheme` 的 16 色运行时覆盖 |
| `8edc50d` | 收尾：CloneUidTool 5 个信息框改 MctMessageDialog（HTML）+ block0 写保护警告状态化（Danger=`I know what I am doing` 继续写，Secondary=取消恢复 INIT）；TagInfoTool read-more 迁移；删除死资源 `dialog_donate.xml`、死方法 `onShowTools`/`onShowOptions` |

合计：**53 个文件，+2346 / −3582 行**。

## 3. 统一后的单一模式

- **对话框**：只有两种——`M3 AlertDialog`（对话框内容直接内联，如 ExportFormatDialog、CloneFormatDialog、Preferences 的输入框）与 `MctMessageDialog`（通用提示/确认，支持 HTML + 按钮集）。全仓 `android.app.AlertDialog` 引用 **0**。
- **页面根**：22 个屏幕 Activity 全部 `setContent { MctTheme { Surface(...) { Screen() } } }`；`BasicActivity.kt` 为基类无布局。
- **资源**：`res/layout` 目录已删除（0 份 XML 布局）；menu XML 仅保留 2 份（MainMenu 的两个工具菜单）。
- **色彩**：`ui/theme/Color.kt` 为唯一色源，`MctTheme` 与 XML `themes.xml` 均引用同值；`Common` 的 16 色派生不再被 Compose 页面使用。

## 4. 验证

- `:app:assembleDebug` 通过
- `:app:testDebugUnitTest`：**113 用例，0 失败**
- `:app:compileDebugAndroidTestKotlin`：通过（含 24 个 Compose 仪器测试文件）
- `:reader:assembleDebug`：通过
- `:app:lintDebug`：**0 error**（110 issues 全为警告/提示）

## 5. 边界与遗留

- 未合并 master、未推送、未触碰 `v1.0.0` tag（红线共识）。
- 未改动协议/写卡核心逻辑；DumpEditor 仅换渲染层，校验与保存/撤销语义逐行核对保持（块数上限、脏标记、savedValue、撤销树、导入导出格式）。
- 仪器测试实际执行仍需真机（本机无设备，只验证编译）。
- `android.app.AlertDialog` 在全仓 Kotlin **代码**中为 0 处；仅 `ui/components/SaveConflictDialog.kt:29` 的 KDoc 注释提及旧类名（说明性文字，非代码）。
- 保留 2 份 menu XML（`main_menu_functions`、`tools`）：MainMenu 仍走 Android 原生 `onCreateOptionsMenu` / `onCreateContextMenu`（Activity 的 Toolbar 与长按上下文菜单），属于系统菜单而非重复 UI，本次未迁移（迁移需重做 MainMenu 的菜单交互，收益低风险高，留作后续）。
- 未发布的实验代码（HCE/Reader 模拟卡：`emulation/ui/HceScreen` 等）未纳入本分支改动范围，仅确认其无遗留 Builder。
