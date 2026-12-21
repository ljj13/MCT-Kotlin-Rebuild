# m1ce：手机侧 M1 软件仿真组件

`m1ce/` 是在 **NCI 主机侧**运行的一套实验性 MIFARE Classic 仿真实现：C 语言实现卡状态机、Crypto1 认证/加解密与 NCI 监听传输，再通过 JNI 暴露给 Android。它与 `docs/experiment/hce-frame-diagnosis.md` 记录的 HCE 诊断结论是两条不同路径：

- HCE 路径：普通 App，只能接收 ISO-DEP APDU，收不到 `0x60/0x61` 认证帧，因此无法模拟 M1。
- m1ce 路径：应用直接读写 NFC 控制器设备节点，由主机进程接管监听路由与卡侧应答。

## 集成状态

| 项目 | 状态 |
|---|---|
| 位置 | 仓库根目录 `m1ce/`，独立于现有 `Mifare Classic Tool/` Gradle 工程 |
| 宿主 C 核心 | 已实现并通过自检（68 项） |
| NCI 传输 | 已实现并通过自检（55 项） |
| JNI 层 | `jni/m1ce_jni.c` 已用 JNI 形状头文件完成编译检查 |
| Android 宿主 | `android/com/m1ce/M1ceCard.java`，包名 `com.m1ce` |
| NDK 真机产物 | 未接入当前 APK 构建；`libm1ce.so` 需用 NDK 单独编译后放入 `jniLibs` |
| 真机验证 | 未验证；需要 root 且 NFC 控制器处于 NCI 模式 |

该组件目前是待集成的原生能力，不是现有 APK 已上线的功能，也未修改现有应用的 `AndroidManifest.xml`、Gradle 配置或用户界面。

## 目录

| 路径 | 内容 |
|---|---|
| `m1ce/include/` | `m1ce_card.h`、`m1ce_crypto.h`、`m1ce_nci.h` |
| `m1ce/src/` | 卡状态机、Crypto1 适配、NCI 编解码与传输 |
| `m1ce/vendor/crapto1/` | Proxmark3 `crapto1`（GPLv3，参与编译） |
| `m1ce/vendor/ref/` | Proxmark3 `mifare*` 参考实现，仅作语义对照，不参与编译 |
| `m1ce/selftest/` | 卡核心与 NCI 自检 |
| `m1ce/jni/m1ce_jni.c` | JNI 绑定：会话线程、管道中断、镜像编辑、统计 |
| `m1ce/android/com/m1ce/M1ceCard.java` | Android Java 宿主封装 |
| `m1ce/CMakeLists.txt` | 宿主静态库/自检；`ANDROID` 分支产出 `libm1ce.so` |

## 宿主构建与验证

在 `m1ce/` 目录执行：

```sh
cmake -S . -B build -DCMAKE_BUILD_TYPE=Release
cmake --build build -j
ctest --test-dir build --output-on-failure
```

预期输出：`m1ce_selftest` 68 项通过、`m1ce_nci_test` 55 项通过，`ctest` 2/2 通过。

不依赖 CMake 的单文件编译方式见 [`../../m1ce/README.md`](../../m1ce/README.md)。

## Android 构建（NDK）

```sh
cmake -S m1ce -B m1ce/build-android \
      -DCMAKE_TOOLCHAIN_FILE=$ANDROID_NDK/build/cmake/android.toolchain.cmake \
      -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-26
cmake --build m1ce/build-android -j
```

产物 `m1ce/build-android/libm1ce.so` 复制到应用的 `src/main/jniLibs/arm64-v8a/`。当前仓库只完成 CMake 配置与 JNI 的宿主编译检查，尚未在 NDK 工具链下实际构建，也未接入 Gradle。

## 上机前置

1. 手机已 root，`/dev/nfc` 或厂商 NCI 设备节点可读写。
2. 控制器允许主机下发 `LISTEN_ROUTING`；多数平台需要停用厂商 NFC 服务或通过调试节点接管。
3. 奇偶校验模式：控制器在主机侧终结奇偶时调用 `usePlainFramer(true)`；要求主机送带奇偶原始比特流时保持默认 raw framer。
4. 自动下发的监听参数被控制器拒绝时，通过 `configure(discoverMap, listenRouting, discover)` 传入实测抓取的三段 payload。

## 范围

已实现：REQA/WUPA、防冲突、SELECT、HALT、Key A/B 三次认证、加密 READ/WRITE、值块操作、4-bit ACK/NAK、访问位检查、`.mfd` 载入/保存、NCI 1.1 发现/路由/激活与两种 framer。

未实现：Ultralight、DESFire、Plus、ISO-DEP、RF 参数自适应、应用内 UI 与权限管理。

## 许可

`vendor/crapto1/` 与 `vendor/ref/` 中的 Proxmark3 代码为 GPLv3；本组件与仓库整体一致，按 GPLv3 分发。
