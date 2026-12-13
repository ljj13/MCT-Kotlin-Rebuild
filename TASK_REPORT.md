# P20.12 任务报告：MCT v1.1.0 正式发布前质量收口

- 阶段：P20.12（v1.1.0-pre.1 之后的正式发布前收口轮）
- 分支：`feature/card-library`，起点 `61a5fcc`（v1.1.0-pre.1）
- 范围：只做数据安全、稳定性与发布准备修复，不新增功能
- 版本：`versionName 1.1.0` / `versionCode 79`（预发行 78 → 正式 79，保证可覆盖升级）
- 日期：2026-12-13

---

## 1. 伪原子替换导致的旧文件丢失风险（已修复）

**实际缺陷**：`AtomicFileStore.write()` 旧实现在改名之前先 `deleteQuietly(target)`。若进程在这两步之间被杀，
目标文件已经消失、新文件尚未就位，原快照即永久丢失。

**修复**（`library/files/LibraryFiles.kt`）：

- 统一为「写临时文件 → `flush` + `fd.sync()` → 原子替换」。
- 原子替换优先 `Files.move(tmp, target, REPLACE_EXISTING, ATOMIC_MOVE)`；文件系统不支持时退化为
  「旧文件改名为 `.bak-<uuid>` → 新文件就位 → 删备份」，任一步失败即回滚恢复旧文件。
- `writeBytes()` 走同一路径；`copyInto()` 改为 64 KB 流式复制，不再整文件读入。

**故障注入测试**（`app/src/test/.../library/AtomicFileStoreTest.kt`，6 用例）：
写入后内容一致、写临时文件失败时旧文件仍存在、替换成功后旧内容不再可见、替换后无临时文件残留、
`writeBytes` 与 `write` 语义一致、并发写入不会产生半文件。

## 2. 恢复事务与 OVERWRITE 策略（已修复）

**实际缺陷**：`BackupEngine.apply()` 中单个快照文件写入失败只记录 `skipped` 并继续，随后 DB 事务提交，
可能留下「数据库指向不存在的文件」；提交成功后清理 `staleFiles` 还会删掉旧文件，属于数据丢失。

**修复**（`library/backup/BackupEngine.kt`）：

- 任何**必要**快照写入失败 → 抛 `IllegalStateException` → 事务 `catch` 中删除本次已写文件、不提交数据库事务。
- 旧文件只在事务提交成功后才删除；OVERWRITE 策略同样遵守该顺序。
- 中断恢复：临时目录仅在提交成功后清理，失败时保留供排查，启动时统一清理残留。

## 3. 备份/恢复的内存占用（已修复）

**实际缺陷**：创建备份时 `File.readBytes()` 把每个 dump 全量读入内存，再在内存中拼 zip；
恢复时把整个 `.mctbackup` 读入内存后解密。卡片多、文件大时存在 OOM 风险。

**修复**（`library/backup/BackupArchive.kt`、`BackupCrypto.kt`、`BackupEngine.kt`）：

- `buildZipToFile(manifest, Map<String, File>, target)`：流式写 zip，条目内容按 64 KB 拷贝。
- `encryptFile()/decryptFile()`：`CipherOutputStream`/`CipherInputStream` 直接落盘，不再整包驻留内存。
- `.mctbackup` 先读文件头（magic、版本、KDF 参数、盐、nonce、长度）再一次流式解密。
- 限制保留：单备份 ≤ 512 MB、条目 ≤ 20 000、解压总量 ≤ 512 MB；越界即拒绝并清理临时文件。

## 4. SAF 与耗时操作线程化（已修复）

- `BackupScreen`：读取所选备份、导出到用户选择的位置全部在 `Dispatchers.IO` 执行。
- `LibraryViewModels`：备份创建、打开、恢复（`createBackup/openBackup/applyRestore`）全部 `withContext(Dispatchers.IO)`。
- **备份成功时间只在导出成功后写入**：`createBackup(..., markBackedUp = false)` → 导出 → `markExportFinished(true)`
  → `BackupEngine.markBackedUp(cardIds)`；用户取消或导出失败时卡片时间戳不变。

## 5. 密码派生与 AES-GCM 复核（已修复/已验证）

- PBKDF2-HMAC-SHA256 优先使用平台 `SecretKeyFactory`，不可用时回退到自实现；两者结果必须一致。
- **标准测试向量**：RFC 7914 §11（passphrase `passwd`、salt `salt`、迭代 1/2/4096）逐字节一致。
- 互操作测试：用标准 JCE 解开本应用产出的密文，确认没有私有格式依赖。
- 错误密码返回失败且不产生部分输出；密文篡改/截断返回 `tampered = true`。
- 迭代次数下限 10 000、上限 5 000 000，默认 210 000，盐 16 字节、nonce 12 字节，文件头作为 AAD 参与认证。
- **表述修正**：备份密码框提示改为「密码不写入磁盘、不记日志；输入框基于 String，进程内存中无法保证彻底擦除」，
  不再声称"用完即清零"。

## 6. 数据库、引用、去重、冲突与"应用锁"核实

- **迁移**：`LibraryDatabase` 版本 2，`MIGRATION_1_2` 仅新增 `cards.last_backup_at`；未启用
  `fallbackToDestructiveMigration`，schema 已导出（`app/schemas/.../2.json`）。git 历史中不存在
  `VERSION = 1`，即 v2 是首个对外 schema，迁移路径对用户数据是安全的。
- **快照引用**：`snapshots.card_id` 外键 `ON DELETE CASCADE`；`cards.folder_id` → `SET NULL`；
  `card_tag` 级联删除；`current_snapshot_id` 不设外键以避免双写环。
- **去重**：同一卡片内按 SHA-256 判重，跨卡片不误判。
- **恢复冲突策略**：SKIP / KEEP_BOTH / DEDUPE / OVERWRITE 在预览阶段逐卡计算，执行阶段与预览一致。
- **应用锁**：全仓库检索 `BiometricPrompt`、`KeyguardManager`、`USE_BIOMETRIC`、`setShowWhenLocked`
  均无实现——此前 README、CHANGELOG 与 v1.1.0-pre.1 说明中的"应用锁"属于**不实描述**，已在
  README「Known limitations」、CHANGELOG 与预发行说明中订正为"规划项、未落地"。

## 7. 七项历史 instrumentation 失败（全部修复，未删断言）

| 用例 | 根因 | 处置 |
|---|---|---|
| `DeviceAcceptanceTest.test01_AppDataInitialization` | 断言 `keys/` 目录存在，依赖设备既有状态 | 测试内自建合成 keys/dump 目录，断言口径不变 |
| `DeviceAcceptanceTest.test14/15/19` | `ActivityScenario` 生命周期监视器回调抛异常，45 s 超时（logcat 实证 Activity 已 `Displayed`） | 改用 `Instrumentation.startActivitySync`，仍断言"启动成功且未自行结束"，并强制 `finish()` |
| `CloneUidToolComposeTest.testCloneUidToolInputAndCalculate` | Checkbox `onCheckedChange = null`，语义动作在整行，`performScrollTo` 找不到可滚动目标 | 行加 `row_sak_atqa` tag，滚动/断言改在整行，Checkbox 用 `useUnmergedTree` 断言存在 |
| `DiffToolComposeTest.testDiffToolWithDumpsAndToggle` | 同上（`cb_hide_identical` 无 OnClick 语义） | 行加 `row_hide_identical` tag，对整行执行 `SemanticsActions.OnClick`，回调断言不变 |
| `KeyEditorComposeTest.testKeyEditorStructureAndContent` | 不可点击的 Card 不合并子语义，`assertTextContains` 取不到子文本 | 改为对两个文本子节点断言（`std.keys`、`共 4 行 · 2 个密钥`） |

## 8. Release 变体是否真正排除 HCE 实验组件（已验证）

- `:app:processReleaseManifest` 合并后的 Release 清单（14 095 B）经去注释检索：
  **不含** `DiagApduService`、`HceDiagActivity`、`HOST_APDU_SERVICE`、`hce_diag_aid`。
- `M1DiagnosticsActivity` 保留（属于正式产品功能，非 HCE 实验线）。
- `androidTest` 合成测试入口不参与 Release 变异构建。

## 9. 测试与构建结果

| 项目 | 结果 |
|---|---|
| JVM 单元测试 `:app:testDebugUnitTest` | **135 tests / 0 failures**（15 个 suite） |
| Instrumentation `:app:connectedDebugAndroidTest`（AVD test36, Android 16） | **74 tests / 0 skipped / 0 failed**（11m46s，全量一次通过） |
| Lint `:app:lintDebug` | **0 errors**，114 warnings |
| Debug APK | `app-debug.apk` 16 039 757 B，`versionCode 79 / versionName 1.1.0` |
| Release APK（正式签名） | 见 §10 |

## 10. 产物与哈希

| 产物 | 字节数 | SHA-256 |
|---|---|---|
| `dist/release/MCT-Kotlin-v1.1.0.apk`（正式签名） | 11,650,689 | `839A6A37A16670DF587A802C8D960ED03BFA7F421123258F17DD8058DC125844` |
| `Mifare Classic Tool/app/build/outputs/apk/debug/app-debug.apk` | 16,039,757 | `60E32F2357AA57F0A63E6032321E8B6EE705BA7E3943680169672D8E38961E46` |

- Release 包：`package de.syss.MifareClassicTool`，`versionCode 79 / versionName 1.1.0`，minSdk 21，targetSdk 35；
- 签名证书 SHA-256：`1b5da72b57859771a75175e64d825472075fc6016ae6c18f1ba5cedea4769104`（与历史发布同一把正式密钥）。

## 11. 文档与预发行说明修正

- `dist/release-notes-v1.1.0-pre.1.md`：第 29 行占位符 `\$h` 已替换为实际 SHA-256
  `00e7ae53570134775a77f07cec3018013dedc9bdefc9d1fb9965e6b27f7cdd9d`；删除"应用锁已实现"表述。
- `README.md`：新增 `## Known limitations`（明确 v1.1.0 无应用锁）；版本表更新为
  v1.1.0(79) / v1.0.2(77) / v1.0.1(73) / v1.0.0(71)。
- `CHANGELOG.md`：v1.1.0 顶栏版本改为 79，新增 P20.12 修复小节。
- `PRIVACY_POLICY.md`：核对无版本号/应用锁相关不实描述，无需改动。

## 12. 正式发布条件核对

| 条件 | 状态 |
|---|---|
| 无已知 P0/P1 数据安全问题 | ✅ 本轮 4 项数据安全缺陷已修复并有回归测试 |
| JVM + 真机/模拟器自动化全绿 | ✅ 135 + 74 全通过 |
| Lint 0 error | ✅ |
| Release 构建可签名且排除实验组件 | ✅ |
| 文档与说明无夸大/占位符 | ✅ |
| 版本号单调递增 | ✅ 78 → 79 |

**结论**：v1.1.0 具备正式发布条件。剩余风险为 `dist/` 产物未纳入版本库（构建后可复现）与
真机 NFC 读写需用户按 `docs/DEVICE_ACCEPTANCE` 自测，均不阻塞发布。

## 13. 发布结果

- 提交：`d1557e5`（P20.12 修复）、`02887f9`（报告补录哈希），分支 `release/v1.1.0`；
- 标签：`v1.1.0`（附注标签 `8c169ec` → `02887f9`）；
- Release：<https://github.com/ljj13/MCT-Kotlin-Rebuild/releases/tag/v1.1.0>（正式发布，标记 Latest）；
- 资产：`MCT-Kotlin-v1.1.0.apk`（11,650,689 B）+ `SHA256SUMS.txt`，下载回验哈希一致；
- 已删除被取代的预发行 `v1.1.0-pre.1` 及其标签，Release 列表现为 v1.1.0 / v1.0.2 / v1.0.1 / v1.0.0。
