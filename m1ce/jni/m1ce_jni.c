/* m1ce - JNI bindings for the Android host.
 *
 * The card core and the NCI transport are plain C; this file only wires them
 * to Java:
 *   - a context owning the card image, the NCI session and the device node
 *   - a session thread that serves frames until the link closes or the host
 *     calls nativeStop() (a pipe makes the blocking read interruptible)
 *   - direct block access so the host can edit the image while it is served
 *
 * Build with the NDK (see CMakeLists.txt) - the resulting libm1ce.so is loaded
 * by com.m1ce.M1ceCard.
 */
#include <jni.h>

#include <errno.h>
#include <fcntl.h>
#include <poll.h>
#include <pthread.h>
#include <stdbool.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>

#include "m1ce_card.h"
#include "m1ce_crypto.h"
#include "m1ce_nci.h"

typedef struct {
    m1ce_card_t     card;
    m1ce_nci_t      n;
    int             dev_fd;
    int             stop_pipe[2];
    pthread_t       thread;
    bool            thread_running;
    bool            last_run_ok;
    pthread_mutex_t lock;
} m1ce_ctx_t;

static m1ce_ctx_t *ctx_of(jlong handle)
{
    return (m1ce_ctx_t *)(intptr_t)handle;
}

/* ------------------------------------------------------------ io backend */

static int jni_read(void *ctx, uint8_t *buf, size_t len)
{
    m1ce_ctx_t *c = (m1ce_ctx_t *)ctx;
    struct pollfd fds[2];

    fds[0].fd = c->dev_fd;
    fds[0].events = POLLIN;
    fds[1].fd = c->stop_pipe[0];
    fds[1].events = POLLIN;

    for (;;) {
        int r = poll(fds, 2, -1);
        if (r < 0) {
            if (errno == EINTR)
                continue;
            return -1;
        }
        if (fds[1].revents & POLLIN)
            return -1;                      /* stop requested by the host */
        if (fds[0].revents & (POLLIN | POLLHUP | POLLERR)) {
            ssize_t n = read(c->dev_fd, buf, len);
            return (int)n;
        }
    }
}

static int jni_write(void *ctx, const uint8_t *buf, size_t len)
{
    m1ce_ctx_t *c = (m1ce_ctx_t *)ctx;
    ssize_t n = write(c->dev_fd, buf, len);
    return (int)n;
}

static void jni_close(void *ctx)
{
    (void)ctx;                              /* fds are owned by the context */
}

static void *run_thread(void *arg)
{
    m1ce_ctx_t *c = (m1ce_ctx_t *)arg;

    c->last_run_ok = m1ce_nci_run(&c->n) ? true : false;
    return NULL;
}

/* -------------------------------------------------------------- helpers */

static bool copy_bytes(JNIEnv *env, jbyteArray arr, uint8_t *dst, size_t cap, size_t *out_len)
{
    jsize n;
    jbyte *p;

    if (!arr)
        return false;
    n = (*env)->GetArrayLength(env, arr);
    if (n < 0 || (size_t)n > cap)
        return false;
    p = (*env)->GetByteArrayElements(env, arr, NULL);
    if (!p)
        return false;
    memcpy(dst, p, (size_t)n);
    (*env)->ReleaseByteArrayElements(env, arr, p, JNI_ABORT);
    if (out_len)
        *out_len = (size_t)n;
    return true;
}

static jbyteArray make_bytes(JNIEnv *env, const uint8_t *src, size_t len)
{
    jbyteArray arr = (*env)->NewByteArray(env, (jsize)len);

    if (!arr)
        return NULL;
    (*env)->SetByteArrayRegion(env, arr, 0, (jsize)len, (const jbyte *)src);
    return arr;
}

static void ctx_teardown(m1ce_ctx_t *c)
{
    if (c->thread_running) {
        char b = 1;
        ssize_t w = write(c->stop_pipe[1], &b, 1);
        (void)w;
        pthread_join(c->thread, NULL);
        c->thread_running = false;
    }
    if (c->dev_fd >= 0) {
        close(c->dev_fd);
        c->dev_fd = -1;
    }
    if (c->stop_pipe[0] >= 0) {
        close(c->stop_pipe[0]);
        c->stop_pipe[0] = -1;
    }
    if (c->stop_pipe[1] >= 0) {
        close(c->stop_pipe[1]);
        c->stop_pipe[1] = -1;
    }
}

/* ------------------------------------------------------------ lifecycle */

JNIEXPORT jlong JNICALL
Java_com_m1ce_M1ceCard_nativeNew(JNIEnv *env, jclass cls, jint type, jbyteArray uid)
{
    m1ce_ctx_t *c;
    uint8_t u[10];
    size_t ulen = 0;

    (void)cls;
    if (!copy_bytes(env, uid, u, sizeof(u), &ulen))
        return 0;
    if (ulen != 4 && ulen != 7 && ulen != 10)
        return 0;

    c = (m1ce_ctx_t *)calloc(1, sizeof(*c));
    if (!c)
        return 0;

    m1ce_card_init(&c->card, (m1ce_type_t)type, u, (uint8_t)ulen);
    m1ce_card_format_defaults(&c->card);
    c->dev_fd = -1;
    c->stop_pipe[0] = -1;
    c->stop_pipe[1] = -1;
    pthread_mutex_init(&c->lock, NULL);
    return (jlong)(intptr_t)c;
}

JNIEXPORT void JNICALL
Java_com_m1ce_M1ceCard_nativeFree(JNIEnv *env, jclass cls, jlong handle)
{
    m1ce_ctx_t *c = ctx_of(handle);

    (void)env;
    (void)cls;
    if (!c)
        return;
    ctx_teardown(c);
    pthread_mutex_destroy(&c->lock);
    free(c);
}

JNIEXPORT jboolean JNICALL
Java_com_m1ce_M1ceCard_nativeOpen(JNIEnv *env, jclass cls, jlong handle, jstring path)
{
    m1ce_ctx_t *c = ctx_of(handle);
    m1ce_nci_io_t io;
    const char *p;

    (void)cls;
    if (!c || !path)
        return JNI_FALSE;
    if (c->dev_fd >= 0)
        return JNI_TRUE;

    p = (*env)->GetStringUTFChars(env, path, NULL);
    if (!p)
        return JNI_FALSE;
    c->dev_fd = open(p, O_RDWR);
    (*env)->ReleaseStringUTFChars(env, path, p);
    if (c->dev_fd < 0)
        return JNI_FALSE;

    if (pipe(c->stop_pipe) != 0) {
        close(c->dev_fd);
        c->dev_fd = -1;
        return JNI_FALSE;
    }

    io.ctx = c;
    io.read = jni_read;
    io.write = jni_write;
    io.close = jni_close;
    m1ce_nci_init(&c->n, &c->card, &io);
    c->n.auto_configure = true;
    return JNI_TRUE;
}

JNIEXPORT void JNICALL
Java_com_m1ce_M1ceCard_nativeClose(JNIEnv *env, jclass cls, jlong handle)
{
    m1ce_ctx_t *c = ctx_of(handle);

    (void)env;
    (void)cls;
    if (!c)
        return;
    ctx_teardown(c);
}

/* ---------------------------------------------------------------- session */

JNIEXPORT jboolean JNICALL
Java_com_m1ce_M1ceCard_nativeConfigure(JNIEnv *env, jclass cls, jlong handle,
                                       jbyteArray discoverMap, jbyteArray listenRouting,
                                       jbyteArray discover)
{
    m1ce_ctx_t *c = ctx_of(handle);
    uint8_t map[M1CE_NCI_MAX_PAYLOAD], route[M1CE_NCI_MAX_PAYLOAD], disc[M1CE_NCI_MAX_PAYLOAD];
    size_t map_len = 0, route_len = 0, disc_len = 0;
    bool ok;

    (void)cls;
    if (!c || c->dev_fd < 0)
        return JNI_FALSE;

    if (discoverMap && !copy_bytes(env, discoverMap, map, sizeof(map), &map_len))
        return JNI_FALSE;
    if (listenRouting && !copy_bytes(env, listenRouting, route, sizeof(route), &route_len))
        return JNI_FALSE;
    if (discover && !copy_bytes(env, discover, disc, sizeof(disc), &disc_len))
        return JNI_FALSE;

    c->n.auto_configure = false;
    ok = m1ce_nci_configure(&c->n,
                            discoverMap ? map : NULL, (uint8_t)map_len,
                            listenRouting ? route : NULL, (uint8_t)route_len,
                            discover ? disc : NULL, (uint8_t)disc_len);
    return ok ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_m1ce_M1ceCard_nativeStart(JNIEnv *env, jclass cls, jlong handle)
{
    m1ce_ctx_t *c = ctx_of(handle);

    (void)env;
    (void)cls;
    if (!c || c->dev_fd < 0 || c->thread_running)
        return JNI_FALSE;
    if (pthread_create(&c->thread, NULL, run_thread, c) != 0)
        return JNI_FALSE;
    c->thread_running = true;
    return JNI_TRUE;
}

JNIEXPORT jboolean JNICALL
Java_com_m1ce_M1ceCard_nativeRunBlocking(JNIEnv *env, jclass cls, jlong handle)
{
    m1ce_ctx_t *c = ctx_of(handle);

    (void)env;
    (void)cls;
    if (!c || c->dev_fd < 0 || c->thread_running)
        return JNI_FALSE;
    c->last_run_ok = m1ce_nci_run(&c->n) ? true : false;
    return c->last_run_ok ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_m1ce_M1ceCard_nativeStop(JNIEnv *env, jclass cls, jlong handle)
{
    m1ce_ctx_t *c = ctx_of(handle);

    (void)env;
    (void)cls;
    if (!c || !c->thread_running)
        return;
    {
        char b = 1;
        ssize_t w = write(c->stop_pipe[1], &b, 1);
        (void)w;
    }
    pthread_join(c->thread, NULL);
    c->thread_running = false;
}

JNIEXPORT jboolean JNICALL
Java_com_m1ce_M1ceCard_nativeIsRunning(JNIEnv *env, jclass cls, jlong handle)
{
    m1ce_ctx_t *c = ctx_of(handle);

    (void)env;
    (void)cls;
    return (c && c->thread_running) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_m1ce_M1ceCard_nativeUsePlainFramer(JNIEnv *env, jclass cls, jlong handle, jboolean plain)
{
    m1ce_ctx_t *c = ctx_of(handle);

    (void)env;
    (void)cls;
    if (!c)
        return;
    c->n.framer = plain ? m1ce_nci_framer_plain : m1ce_nci_framer_raw;
}

JNIEXPORT jlongArray JNICALL
Java_com_m1ce_M1ceCard_nativeStats(JNIEnv *env, jclass cls, jlong handle)
{
    m1ce_ctx_t *c = ctx_of(handle);
    jlong v[13];
    jlongArray arr;

    (void)cls;
    if (!c)
        return NULL;

    v[0] = (jlong)c->n.stat_rx_frames;
    v[1] = (jlong)c->n.stat_tx_frames;
    v[2] = (jlong)c->n.stat_ntf;
    v[3] = (jlong)c->n.stat_err;
    v[4] = (jlong)c->card.stat_frames;
    v[5] = (jlong)c->card.stat_auth_ok;
    v[6] = (jlong)c->card.stat_auth_fail;
    v[7] = (jlong)c->card.stat_reads;
    v[8] = (jlong)c->card.stat_writes;
    v[9] = (jlong)c->card.stat_nacks;
    v[10] = (jlong)c->card.stat_parity_err;
    v[11] = (jlong)c->card.stat_crc_err;
    v[12] = (jlong)(c->n.activated ? 1 : 0);

    arr = (*env)->NewLongArray(env, 13);
    if (!arr)
        return NULL;
    (*env)->SetLongArrayRegion(env, arr, 0, 13, v);
    return arr;
}

/* ------------------------------------------------------------ card image */

JNIEXPORT jboolean JNICALL
Java_com_m1ce_M1ceCard_nativeLoadMfd(JNIEnv *env, jclass cls, jlong handle, jstring path)
{
    m1ce_ctx_t *c = ctx_of(handle);
    const char *p;
    bool ok;

    (void)cls;
    if (!c || !path)
        return JNI_FALSE;
    p = (*env)->GetStringUTFChars(env, path, NULL);
    if (!p)
        return JNI_FALSE;
    pthread_mutex_lock(&c->lock);
    ok = m1ce_card_load_mfd(&c->card, p);
    pthread_mutex_unlock(&c->lock);
    (*env)->ReleaseStringUTFChars(env, path, p);
    return ok ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_m1ce_M1ceCard_nativeSaveMfd(JNIEnv *env, jclass cls, jlong handle, jstring path)
{
    m1ce_ctx_t *c = ctx_of(handle);
    const char *p;
    bool ok;

    (void)cls;
    if (!c || !path)
        return JNI_FALSE;
    p = (*env)->GetStringUTFChars(env, path, NULL);
    if (!p)
        return JNI_FALSE;
    pthread_mutex_lock(&c->lock);
    ok = m1ce_card_save_mfd(&c->card, p);
    pthread_mutex_unlock(&c->lock);
    (*env)->ReleaseStringUTFChars(env, path, p);
    return ok ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_m1ce_M1ceCard_nativeSetKey(JNIEnv *env, jclass cls, jlong handle,
                                    jint sector, jint keytype, jbyteArray key)
{
    m1ce_ctx_t *c = ctx_of(handle);
    uint8_t k[6];
    size_t klen = 0;
    bool ok;

    (void)cls;
    if (!c || !copy_bytes(env, key, k, sizeof(k), &klen) || klen != 6)
        return JNI_FALSE;
    pthread_mutex_lock(&c->lock);
    ok = m1ce_card_set_key(&c->card, (uint8_t)sector, (uint8_t)keytype, k);
    pthread_mutex_unlock(&c->lock);
    return ok ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_m1ce_M1ceCard_nativeFormatDefaults(JNIEnv *env, jclass cls, jlong handle)
{
    m1ce_ctx_t *c = ctx_of(handle);

    (void)env;
    (void)cls;
    if (!c)
        return;
    pthread_mutex_lock(&c->lock);
    m1ce_card_format_defaults(&c->card);
    pthread_mutex_unlock(&c->lock);
}

JNIEXPORT jint JNICALL
Java_com_m1ce_M1ceCard_nativeBlockCount(JNIEnv *env, jclass cls, jlong handle)
{
    m1ce_ctx_t *c = ctx_of(handle);

    (void)env;
    (void)cls;
    return c ? (jint)c->card.num_blocks : 0;
}

JNIEXPORT jbyteArray JNICALL
Java_com_m1ce_M1ceCard_nativeReadBlock(JNIEnv *env, jclass cls, jlong handle, jint block)
{
    m1ce_ctx_t *c = ctx_of(handle);
    uint8_t buf[M1CE_BLOCK_SIZE];

    (void)cls;
    if (!c || block < 0 || block >= (jint)c->card.num_blocks)
        return NULL;
    pthread_mutex_lock(&c->lock);
    memcpy(buf, c->card.mem + (size_t)block * M1CE_BLOCK_SIZE, M1CE_BLOCK_SIZE);
    pthread_mutex_unlock(&c->lock);
    return make_bytes(env, buf, M1CE_BLOCK_SIZE);
}

JNIEXPORT jboolean JNICALL
Java_com_m1ce_M1ceCard_nativeWriteBlock(JNIEnv *env, jclass cls, jlong handle,
                                        jint block, jbyteArray data)
{
    m1ce_ctx_t *c = ctx_of(handle);
    uint8_t buf[M1CE_BLOCK_SIZE];
    size_t len = 0;

    (void)cls;
    if (!c || block < 0 || block >= (jint)c->card.num_blocks)
        return JNI_FALSE;
    if (!copy_bytes(env, data, buf, sizeof(buf), &len) || len != M1CE_BLOCK_SIZE)
        return JNI_FALSE;
    pthread_mutex_lock(&c->lock);
    memcpy(c->card.mem + (size_t)block * M1CE_BLOCK_SIZE, buf, M1CE_BLOCK_SIZE);
    pthread_mutex_unlock(&c->lock);
    return JNI_TRUE;
}

JNIEXPORT void JNICALL
Java_com_m1ce_M1ceCard_nativeSetWeakPrng(JNIEnv *env, jclass cls, jlong handle,
                                         jboolean weak, jint seed)
{
    m1ce_ctx_t *c = ctx_of(handle);

    (void)env;
    (void)cls;
    if (!c)
        return;
    c->card.weak_prng = weak ? true : false;
    c->card.prng = (uint32_t)seed;
}

JNIEXPORT void JNICALL
Java_com_m1ce_M1ceCard_nativeSetStrictParity(JNIEnv *env, jclass cls, jlong handle, jboolean strict)
{
    m1ce_ctx_t *c = ctx_of(handle);

    (void)env;
    (void)cls;
    if (!c)
        return;
    c->card.strict_parity = strict ? true : false;
}

JNIEXPORT void JNICALL
Java_com_m1ce_M1ceCard_nativeSetEnforceSector(JNIEnv *env, jclass cls, jlong handle, jboolean enforce)
{
    m1ce_ctx_t *c = ctx_of(handle);

    (void)env;
    (void)cls;
    if (!c)
        return;
    c->card.enforce_sector = enforce ? true : false;
}
