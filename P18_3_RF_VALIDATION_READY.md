# P18.3：MCT HCE 双设备射频测试工具开发与验收准备报告

## 1. 任务背景与核心目标

在 P18.1 与 P18.2 完成 HCE 原型加固、UI 2.0 规范化与状态机收口后，项目面临一个关键工程瓶颈：**缺乏专用的、能精准验证 MCT HCE 专有测试协议的读卡端工具**。依赖第三方通用读卡软件（如 NFC Tools）往往需要手动输入多条十六进制 APDU、手动计算 Lc/Le 且缺乏对握手超时、TagLost 及分步耗时的自动化诊断。

本阶段（P18.3）按照自主研发指令，在工程内开发了完全独立的 **NFC Reader 测试工具 (`:reader` 模块)**，产出独立的测试 APK，同时对 HCE 模拟端完成绝对化描述纠偏与系统契约复核，形成完整的双设备实机射频测试解决方案。

- **工作分支**：`feature/nfc-emulation`
- **核心研发提交**：`9cd6b80`（`feat(reader): 独立 NFC Reader 测试端开发与 HCE 模拟端表述精准化收口`）
- **交付判定状态**：**`READY_FOR_DUAL_DEVICE_RF_TEST`**
  - *重要原则声明：本地内存状态机测试全绿仅证明代码纯函数逻辑完备，绝不代表物理射频通信成功。只有用户在真实两台设备间完成 NFC 射频 APDU 交互后，方可升级为 `HCE_RF_VERIFIED`。*
- **基线与安全红线**：
  - 严格隔离在 `feature/nfc-emulation` 分支；
  - 绝对不改写已发布的 `v1.0.0` Tag（`100fb8c`）与 master 分支历史；
  - 核心读写逻辑（MCReader）与 MIFARE Classic 物理卡片交互代码零修改；
  - 测试数据均为测试专有合成数据，禁止接入真实门禁或支付凭证。

---

## 2. 独立 NFC Reader 测试工具工程实现

在项目中建立了独立的子工程模块 `:reader`，配置独立的包名 `de.syss.mct.hce.reader`，构建生成独立的测试安装包，与 MCT 正式版及 HCE 模拟端完全解耦。

### 2.1 底层读卡机制
- **高灵敏度 ReaderMode**：使用 Android 官方推荐的 `NfcAdapter.enableReaderMode()`，声明标志位：
  `NfcAdapter.FLAG_READER_NFC_A or NfcAdapter.FLAG_READER_SKIP_NDEF_CHECK`
  彻底绕过系统默认的 NDEF 分发与声音弹窗，将整个射频通道独占接管给测试引擎。
- **协议甄别与超时保护**：
  - 目标识别：`IsoDep.get(tag)`，若目标不支持 ISO-DEP（如 MIFARE Classic 物理卡片或 NTAG），立即明确报告 `NOT_ISO_DEP`；
  - 建立连接：`isoDep.connect()`，设置通信保护超时为 3000ms (`isoDep.timeout = 3000`)；
  - 链路安全释放：在 `finally` 块中确保 `isoDep.close()`，支持两台手机移开后自动重新就绪。

### 2.2 自动化 4 步 APDU 测试流水线
当检测到有效 HCE 目标贴入射频场时，读卡器引擎 [HceReaderEngine.kt](Mifare%20Classic%20Tool/reader/src/main/java/de/syss/mct/hce/reader/HceReaderEngine.kt) 自动按序发送测试指令：

1. **第 1 步：SELECT AID (`00 A4 04 00 06 F0 4D 43 54 00 01`)**
   - 验证应用选择与握手，校验返回报头 `MCT-HCE-TEST-1.0` 与状态字 `90 00`；
2. **第 2 步：GET DATA Block 2 (`00 CA 00 02 10`)**
   - 验证 16 字节合成数据块读取与状态字 `90 00`；
3. **第 3 步：ECHO / PING (`80 00 00 00 04 DE AD BE EF`)**
   - 验证私有测试指令双向载荷回显 (`DEADBEEF`) 与状态字 `90 00`；
4. **第 4 步：GET DATA CPLC (`00 CA 9F 7F 1C`)**
   - 验证标准 Tag 9F7F 卡片生产周期查询与状态字 `90 00`。

### 2.3 细分 6 类故障精准诊断模型
当实机测试失败时，测试引擎自动捕获异常并精准归类，避免笼统报错：

| 故障代码 | 中文释义 | 典型诱因与排查指引 |
| :--- | :--- | :--- |
| **`NO_TAG_DISCOVERED`** | 未发现 NFC 目标 | 两台手机天线未对准、手机壳过厚、或其中一台手机系统 NFC 未开启。 |
| **`NOT_ISO_DEP`** | 发现目标但不支持 ISO-DEP | 贴近的不是运行 MCT HCE 的手机，而是实体门禁卡（Mifare Classic 1K）或交通卡。 |
| **`CONNECT_FAILED`** | ISO-DEP 连接建立失败 | 手机刚贴近即迅速移开，或底层 NFC-A 激活握手失败。 |
| **`SELECT_AID_FAILED`** | SELECT AID 失败 (返回 6A82/6982 等) | 模拟端手机未开启“启用 HCE 测试服务”开关，或动态 AID 路由未被底层系统加载。 |
| **`GET_DATA_FAILED` / `ECHO_FAILED`** | 后续 APDU 响应异常 | 模拟端服务会话被意外复位，或返回的载荷与预期校验不一致。 |
| **`TIMEOUT_OR_DISCONNECTED`** | 链路超时或断开 (TagLostException) | 通信过程中手机晃动离开射频耦合范围，或外部读卡器 3000ms 保护定时器触发。 |

---

## 3. HCE 模拟端复核与表述精准化收口

针对前期报告与界面中的表述，进行了严格的工程严谨性修正：

1. **纠正“前台独占路由”绝对化表述**：
   - Android `CardEmulation.setPreferredService(Activity, ComponentName)` 是向系统注册前台偏好，但在存在硬件安全元件（eSE）或特定系统默认钱包优先级规则时，并非物理级的绝对“独占”；
   - 修正 UI 与诊断文案为：“前台优先偏好已注册 (CardEmulation.setPreferredService)”，并对返回值进行布尔检测，申请失败时如实报告“未激活前台优先”。
2. **纠正“单机自检证明射频正常”绝对化表述**：
   - 明确单机内存循环测试仅验证了纯函数状态机与解析逻辑，**不产生任何电磁射频信号，不能证明天线耦合或 NFC 控制器通信正常**；
   - 将相关卡片更名为：“内存协议状态机自检 (非射频测试)”，Toast 提示同步修正为：“内存状态机自检完成：5 条测试指令逻辑全部通过 (需双设备测试物理射频)”。
3. **核实 Extended APDU 在真实硬件下的物理限制**：
   - 软件解析器已实现 ISO/IEC 7816-4 规范的完整长报文支持（最大 65536 字节）；
   - 在技术报告与诊断说明中明确指出：商业手机 NFC 控制器（如 NXP PN55x、ST21）的底层射频缓冲区通常限制在 261 字节至 512 字节左右。因此实机射频测试严格以标准短 APDU (<=255B) 为基准。

---

## 4. 自动化测试与构建矩阵

全量执行两模块 JVM 单元测试与 AndroidTest 编译检查：

```powershell
.\gradlew.bat testDebugUnitTest :app:compileDebugAndroidTestKotlin
```

- **JVM 单元测试总数**：**62 项全绿 (62/62 PASS)**
  - **`:reader` 模块**：`HceReaderEngineTest` **8/8 PASS**（覆盖完整成功流水线、6A82 拦截中断、GET DATA 异常中断、ECHO 校验不符中断、TagLost 异常处理、IOException 捕获、报告生成格式与 Hex 转换）；
  - **`:app` 模块**：**54/54 PASS**（`ApduDispatcherTest` 30 项 + `BaselineTest` 18 项 + `LanguageHelperTest` 6 项）。
- **AndroidTest 静态编译**：通过（`BUILD SUCCESSFUL`）。

---

## 5. 双 APK 交付材料与指纹记录

生成两个互不冲突、不覆盖已发布正式版（`de.syss.MifareClassicTool`）的独立调试安装包：

### 5.1 HCE 模拟端 APK
- **产物文件**：`MCT-HCE-P18.3-debug.apk`
- **保存路径**：`D:\Project\MCT-Kotlin-Rebuild\MCT-HCE-P18.3-debug.apk`
- **文件大小**：`14,117,838 字节`
- **SHA-256 哈希**：`BB1D62A8719F4A742472387D71A996CC47C9E7BE20CC6A0C12675432D694A5B0`
- **应用包名**：`de.syss.MifareClassicTool.debug`
- **签名证书**：`CN=Android Debug, O=Android, C=US` (SHA-256: `404ed14700fcba044f43e0b561fb5f0b54960a925b38d2dfb802a8506b1e5772`)

### 5.2 NFC Reader 读卡测试端 APK
- **产物文件**：`MCT-HCE-Reader-P18.3-debug.apk`
- **保存路径**：`D:\Project\MCT-Kotlin-Rebuild\MCT-HCE-Reader-P18.3-debug.apk`
- **文件大小**：`10,667,290 字节`
- **SHA-256 哈希**：`EA2875A8A27E34DEE5637FB5C62B51ECABD0F4E4319C1A4FB327D3481E034438`
- **应用包名**：`de.syss.mct.hce.reader`
- **签名证书**：`CN=Android Debug, O=Android, C=US` (SHA-256: `404ed14700fcba044f43e0b561fb5f0b54960a925b38d2dfb802a8506b1e5772`)

---

## 6. 用户简明双机射频实机测试指引

后续你在有两台可用 Android 手机时，按照以下 5 步即可完成闭环验证：

### 第一步：准备设备
- **设备 A (卡模拟端)**：安装 `MCT-HCE-P18.3-debug.apk`；
- **设备 B (读卡测试端)**：安装 `MCT-HCE-Reader-P18.3-debug.apk`。

### 第二步：开启服务与监听
1. 在两台手机的系统设置中均开启 **NFC**；
2. **设备 A** 打开应用，进入“HCE 实验室”，打开 **“启用 HCE 测试服务”** 开关，保持屏幕常亮停留在此页面；
3. **设备 B** 打开应用“MCT HCE 射频测试端”，确认顶部开关处于开启状态，界面显示黄色 **“等待贴近 HCE 手机天线...”**。

### 第三步：天线贴合并自动测试
- 将设备 B 的背面 NFC 区域贴近设备 A 的 NFC 区域；
- **设备 B 将自动执行 4 步测试**：
  1. `SELECT AID`
  2. `GET DATA (Block 2)`
  3. `ECHO (PING)`
  4. `GET DATA (CPLC 9F7F)`

### 第四步：观察与判定结果
- **成功通过 (PASS)**：
  - 设备 B 顶部主卡片变为绿色 **“射频验证通过：全套 APDU 均返回 90 00”**；
  - 界面列出每一步发送的 `>>` 指令、接收的 `<<` 响应、往返耗时（通常在 10~50ms 之间）及目标设备的动态 UID；
  - 设备 A 的 APDU 实时日志区同步滚动记录 4 条交互记录。
- **失败或中断 (FAIL)**：
  - 设备 B 顶部卡片显示红色并明确标出原因（如 `NOT_ISO_DEP`、`SELECT_AID_FAILED`、`TIMEOUT_OR_DISCONNECTED`）。

### 第五步：报告复制与恢复
- 在设备 B 点击 **“复制完整射频测试诊断报告”** 即可获得 Markdown 格式完整日志，可直接粘贴保存；
- 测试完毕后，在设备 A 关闭测试开关即可恢复系统默认 NFC 路由，两款测试应用均可随时安全卸载。

---

## 7. 交付结论与状态声明

```
================================================================================
  MCT HCE RF VALIDATION ENGINEERING CLOSEOUT (P18.3)
  Current Branch : feature/nfc-emulation
  Target Commit  : 9cd6b80
  Delivered APKs :
    1. MCT-HCE-P18.3-debug.apk        (SHA256: BB1D62A8719F4A742472387D71A996CC47C9E7BE20CC6A0C12675432D694A5B0)
    2. MCT-HCE-Reader-P18.3-debug.apk (SHA256: EA2875A8A27E34DEE5637FB5C62B51ECABD0F4E4319C1A4FB327D3481E034438)
  JVM Unit Tests : 62 / 62 PASS (100%)
  AndroidTest    : COMPILED SUCCESSFULLY
  Final State    : READY_FOR_DUAL_DEVICE_RF_TEST
================================================================================
```

当前研发分支已具备完整的双机实机射频测试支持，所有代码、测试与产物均已交付，静待用户亲自进行物理射频通信验收。
