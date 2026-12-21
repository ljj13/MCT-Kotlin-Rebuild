# m1ce — 手机侧 MIFARE Classic 软件仿真

在手机上用软件完整仿真一张 MIFARE Classic 卡：卡状态机 + Crypto1 认证/加密 + NCI 监听传输 + Android JNI 宿主。读卡器（Proxmark、ACR122、另一台手机）看到的是一张真卡。

> 仓库集成状态：本目录是独立的实验性原生组件，尚未接入 `Mifare Classic Tool/` 的 Gradle 工程、APK 打包或界面。宿主自检已通过；JNI 仅完成编译检查，NDK 真机产物与上机验证尚未完成。详见 [`../docs/m1ce/README.md`](../docs/m1ce/README.md)。

```
m1ce/
├── include/            m1ce_card.h  m1ce_crypto.h  m1ce_nci.h
├── src/                m1ce_card.c  m1ce_crypto.c  m1ce_nci.c
├── vendor/crapto1/     crypto1.c / crypto1.h（Proxmark3 crapto1，GPLv3）
├── vendor/ref/         Proxmark3 mifare* 参考源码（仅作语义对照，不参与编译）
├── selftest/           m1ce_selftest.c（卡核心）  m1ce_nci_test.c（NCI 传输）
├── jni/m1ce_jni.c      JNI 绑定（会话线程 + 可中断读）
├── android/com/m1ce/M1ceCard.java   宿主封装
└── CMakeLists.txt      宿主静态库/自检 + ANDROID 分支 libm1ce.so
```

## 已实现

| 层 | 内容 |
|---|---|
| 帧/协议 | REQA/WUPA→ATQA、CL1/CL2 防冲突（CT/UID/BCC）、SELECT→SAK、HALT、CRC-A |
| 认证 | Key A/Key B 三次认证（nonce 交换、嵌套认证、密钥流同步） |
| 数据 | 加密 READ / WRITE、值块 increment/decrement/transfer/restore、4-bit ACK/NAK |
| 访问控制 | 扇区尾块访问位解析；`enforce_sector` 打开后按访问位拒绝 |
| 镜像 | MCT `.mfd` 载入/保存、出厂默认格式化、宿主直接读写块 |
| 传输 | NCI 1.1 编解码、RF_DISCOVER_MAP / LISTEN_ROUTING / RF_DISCOVER、RF_ACTIVATE_NTF、两种 framer |
| 宿主 | JNI（native 线程服务帧、管道可中断 stop、统计、镜像编辑） |

未实现：Ultralight / DESFire / Plus（Crypto1 之外的卡）、ISO-DEP、RF 参数自适应。

## 构建

宿主（x86_64 Linux / macOS / MinGW）：

```sh
cmake -S . -B build -DCMAKE_BUILD_TYPE=Release
cmake --build build -j
ctest --test-dir build --output-on-failure      # core 68 项 + nci 55 项
```

不用 CMake 的直接编译：

```sh
gcc -std=c11 -O2 -Wall -Wextra -Iinclude -Ivendor/crapto1 \
    src/m1ce_card.c src/m1ce_crypto.c src/m1ce_nci.c vendor/crapto1/crypto1.c \
    selftest/m1ce_selftest.c -o m1ce_selftest && ./m1ce_selftest
gcc -std=c11 -O2 -Wall -Wextra -Iinclude -Ivendor/crapto1 \
    src/m1ce_card.c src/m1ce_crypto.c src/m1ce_nci.c vendor/crapto1/crypto1.c \
    selftest/m1ce_nci_test.c -o m1ce_nci_test && ./m1ce_nci_test
```

Android（NDK r21+，产出 `libm1ce.so`）：

```sh
cmake -S . -B build-android \
      -DCMAKE_TOOLCHAIN_FILE=$ANDROID_NDK/build/cmake/android.toolchain.cmake \
      -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-26
cmake --build build-android -j
# 把 build-android/libm1ce.so 放进 app 的 src/main/jniLibs/arm64-v8a/
```

## 运行前置

1. 手机 root，且 NFC 控制器工作在 **NCI** 模式（`/dev/nfc` 或厂商节点，可读写）。
2. 控制器固件允许主机侧下发 LISTEN_ROUTING（多数 NXP/MTK 平台需要关闭厂商 NFC 服务，或用 `nfc` 调试节点接管）。
3. 奇偶校验：若控制器在主机侧终结奇偶（多数 NCI 固件如此），用 **plain framer**；若控制器要求主机送带奇偶的原始比特流，用 **raw framer**（默认）。
4. 监听参数：默认由 `m1ce_nci_run()` 自动下发；控制器不接受默认路由时，用 `configure(discoverMap, listenRouting, discover)` 传入实测抓到的三段 payload。

## 用法（Android）

```java
byte[] uid = {(byte)0x04, (byte)0x11, (byte)0x22, (byte)0x33};

try (M1ceCard card = new M1ceCard(M1ceCard.TYPE_CLASSIC_1K, uid)) {
    card.loadMfd("/sdcard/card.mfd");                 // 或 formatDefaults()
    card.setKey(0, M1ceCard.KEY_A, new byte[]{
            (byte)0xFF,(byte)0xFF,(byte)0xFF,(byte)0xFF,(byte)0xFF,(byte)0xFF});

    if (!card.open("/dev/nfc")) throw new IllegalStateException("open failed");
    card.usePlainFramer(true);                        // 控制器自己终结奇偶时
    card.setStrictParity(false);                      // 数据阶段不校验奇偶
    card.setEnforceSector(true);                      // 按访问位拒绝越权读写

    if (!card.start()) throw new IllegalStateException("start failed");
    // 读卡器交互期间可并发读写镜像、读统计
    long[] st = card.stats();
    byte[] blk0 = card.readBlock(0);
    card.writeBlock(4, new byte[16]);

    card.stop();                                      // 唤醒阻塞读并 join
}                                                     // close() 释放 native 上下文
```

`nativeRunBlocking()` 是阻塞版本（自己管线程时用）；`nativeStop()` 通过管道让 `poll()` 立刻返回，不会卡在设备读上。

## 实现要点

- **Crypto1**：直接 vendor Proxmark3 `crapto1`（GPLv3，与本工程许可兼容），不重写密码学。`m1ce_crypto.c` 负责 nonce 生成、密钥流同步、加密/解密与奇偶校验位的生成；自检用同一份 crapto1 做对拍。
- **认证时序**：与 Proxmark `mifareutil.c` 的 reader 侧序列逐条对齐（`0x60/0x61` → `{n_T}` → `{n_R}{a_R}` → `{a_T}`），因此 Proxmark 侧可直接 `hf mf auth` / `hf mf rdblk`。
- **访问位**：按 NXP 尾块布局解析 C1/C2/C3；出厂 `FF 07 80 69` 解出数据块 AC=0、尾块 AC=1（Key A 不可读、Key B 可读可写）。
- **奇偶**：raw framer 为每个字节附奇校验位，4-bit ACK/NAK 以半字节 + 奇偶形式发送；plain framer 省略奇偶（控制器终结）。数据阶段默认只校验 CRC，`strict_parity` 打开后同时校验奇偶并对错误回 NAK。
- **弱 PRNG**：`setWeakPrng(true, seed)` 让 nonce 可预测，用于离线密钥恢复/回归测试，量产默认关闭。

## 许可

`vendor/crapto1` 来自 Proxmark3（GPLv3）。本工程整体按 GPLv3 分发。
