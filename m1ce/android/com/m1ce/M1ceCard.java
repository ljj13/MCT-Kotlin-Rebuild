package com.m1ce;

/**
 * Java 宿主封装：MIFARE Classic 软件仿真（libm1ce.so 的 JNI 绑定）。
 *
 * <p>典型用法：
 * <pre>{@code
 * M1ceCard card = new M1ceCard(M1ceCard.TYPE_CLASSIC_1K, uid4);
 * card.setKey(0, M1ceCard.KEY_A, new byte[]{0xFF,0xFF,0xFF,0xFF,0xFF,0xFF});
 * if (!card.open("/dev/nfc")) { ... }        // 需要 root + NCI 设备节点
 * card.start();                              // 会话线程开始应答
 * // ... 读卡器交互 ...
 * card.stop();
 * card.close();
 * }</pre>
 *
 * <p>线程约定：{@link #start()} 之后由 native 线程服务 NCI 帧；宿主线程可并发调用
 * 读/写块、设密钥、读统计（内部加锁）。{@link #stop()} 会通过管道唤醒阻塞读并 join。
 */
public final class M1ceCard implements AutoCloseable {

    /** MIFARE Classic 1K：16 扇区 × 4 块。 */
    public static final int TYPE_CLASSIC_1K = 1;
    /** MIFARE Classic 4K：32 扇区 × 4 块 + 8 扇区 × 16 块。 */
    public static final int TYPE_CLASSIC_4K = 4;

    /** Key A（认证用）。 */
    public static final int KEY_A = 0;
    /** Key B（认证用）。 */
    public static final int KEY_B = 1;

    private static final int STAT_FIELDS = 13;

    static {
        System.loadLibrary("m1ce");
    }

    private long handle;

    /**
     * @param type {@link #TYPE_CLASSIC_1K} 或 {@link #TYPE_CLASSIC_4K}
     * @param uid  4 / 7 / 10 字节 UID
     */
    public M1ceCard(int type, byte[] uid) {
        if (uid == null) {
            throw new IllegalArgumentException("uid == null");
        }
        if (uid.length != 4 && uid.length != 7 && uid.length != 10) {
            throw new IllegalArgumentException("uid length must be 4, 7 or 10");
        }
        handle = nativeNew(type, uid);
        if (handle == 0L) {
            throw new IllegalStateException("native card allocation failed");
        }
    }

    private void checkOpen() {
        if (handle == 0L) {
            throw new IllegalStateException("card already closed");
        }
    }

    /* ---------------------------------------------------------- 传输层 */

    /** 打开 NCI 设备节点（需可读写，root 或对应 SELinux 域）。 */
    public boolean open(String devPath) {
        checkOpen();
        return nativeOpen(handle, devPath);
    }

    /** 停止会话并关闭设备节点。 */
    public void closeDevice() {
        checkOpen();
        nativeClose(handle);
    }

    /**
     * 手动下发监听参数；三个参数均可为 null（null 表示该条不下发）。
     * 必须在 {@link #start()} 之前调用；调用后关闭自动配置。
     */
    public boolean configure(byte[] discoverMap, byte[] listenRouting, byte[] discover) {
        checkOpen();
        return nativeConfigure(handle, discoverMap, listenRouting, discover);
    }

    /** 在 native 线程上启动会话，立即返回。 */
    public boolean start() {
        checkOpen();
        return nativeStart(handle);
    }

    /** 在调用线程上阻塞运行会话，直到链路关闭或 {@link #stop()}。 */
    public boolean runBlocking() {
        checkOpen();
        return nativeRunBlocking(handle);
    }

    /** 请求停止并等待会话线程退出。 */
    public void stop() {
        checkOpen();
        nativeStop(handle);
    }

    public boolean isRunning() {
        checkOpen();
        return nativeIsRunning(handle);
    }

    /** true = 不带奇偶校验的 framer（控制器自己终结奇偶时使用）。 */
    public void usePlainFramer(boolean plain) {
        checkOpen();
        nativeUsePlainFramer(handle, plain);
    }

    /**
     * @return 13 项统计：nci rx/tx/ntf/err、card frames/auth_ok/auth_fail/reads/
     *         writes/nacks/parity_err/crc_err、activated(0/1)
     */
    public long[] stats() {
        checkOpen();
        long[] v = nativeStats(handle);
        return v == null ? new long[STAT_FIELDS] : v;
    }

    /* ---------------------------------------------------------- 卡镜像 */

    /** 载入 MCT .mfd 镜像（自动识别 1K/4K）。 */
    public boolean loadMfd(String path) {
        checkOpen();
        return nativeLoadMfd(handle, path);
    }

    /** 保存为 MCT .mfd 镜像。 */
    public boolean saveMfd(String path) {
        checkOpen();
        return nativeSaveMfd(handle, path);
    }

    /** 设置某扇区的密钥；key 必须是 6 字节。 */
    public boolean setKey(int sector, int keyType, byte[] key) {
        checkOpen();
        if (key == null || key.length != 6) {
            throw new IllegalArgumentException("key must be 6 bytes");
        }
        return nativeSetKey(handle, sector, keyType, key);
    }

    /** 全部扇区恢复出厂默认（Key A/B = FF..FF，访问位 FF 07 80 69）。 */
    public void formatDefaults() {
        checkOpen();
        nativeFormatDefaults(handle);
    }

    public int blockCount() {
        checkOpen();
        return nativeBlockCount(handle);
    }

    /** 读取一个 16 字节块（不受访问位限制，宿主视角）。 */
    public byte[] readBlock(int block) {
        checkOpen();
        return nativeReadBlock(handle, block);
    }

    /** 写入一个 16 字节块（宿主视角直接写内存）。 */
    public boolean writeBlock(int block, byte[] data) {
        checkOpen();
        if (data == null || data.length != 16) {
            throw new IllegalArgumentException("block data must be 16 bytes");
        }
        return nativeWriteBlock(handle, block, data);
    }

    /* ---------------------------------------------------------- 行为开关 */

    /** weak=true 时使用可预测 PRNG（用于离线密钥恢复测试）。 */
    public void setWeakPrng(boolean weak, int seed) {
        checkOpen();
        nativeSetWeakPrng(handle, weak, seed);
    }

    /** strict=true 时数据阶段校验奇偶校验位并对错误回 NAK。 */
    public void setStrictParity(boolean strict) {
        checkOpen();
        nativeSetStrictParity(handle, strict);
    }

    /** enforce=true 时跨扇区读写按访问位拒绝。 */
    public void setEnforceSector(boolean enforce) {
        checkOpen();
        nativeSetEnforceSector(handle, enforce);
    }

    /* ---------------------------------------------------------- 生命周期 */

    @Override
    public void close() {
        if (handle != 0L) {
            nativeFree(handle);
            handle = 0L;
        }
    }

    /* ---------------------------------------------------------- native */

    private static native long nativeNew(int type, byte[] uid);

    private static native void nativeFree(long handle);

    private static native boolean nativeOpen(long handle, String path);

    private static native void nativeClose(long handle);

    private static native boolean nativeConfigure(long handle, byte[] discoverMap,
                                                  byte[] listenRouting, byte[] discover);

    private static native boolean nativeStart(long handle);

    private static native boolean nativeRunBlocking(long handle);

    private static native void nativeStop(long handle);

    private static native boolean nativeIsRunning(long handle);

    private static native void nativeUsePlainFramer(long handle, boolean plain);

    private static native long[] nativeStats(long handle);

    private static native boolean nativeLoadMfd(long handle, String path);

    private static native boolean nativeSaveMfd(long handle, String path);

    private static native boolean nativeSetKey(long handle, int sector, int keyType, byte[] key);

    private static native void nativeFormatDefaults(long handle);

    private static native int nativeBlockCount(long handle);

    private static native byte[] nativeReadBlock(long handle, int block);

    private static native boolean nativeWriteBlock(long handle, int block, byte[] data);

    private static native void nativeSetWeakPrng(long handle, boolean weak, int seed);

    private static native void nativeSetStrictParity(long handle, boolean strict);

    private static native void nativeSetEnforceSector(long handle, boolean enforce);
}
