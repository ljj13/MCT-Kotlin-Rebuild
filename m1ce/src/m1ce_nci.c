/* m1ce - NCI transport implementation.
 *
 * Moves one ISO14443A frame at a time between the card core and an NCI
 * capable controller.  Everything that is vendor specific is injected:
 * the frame codec (m1ce_nci_framer_t) and the three RF configuration
 * payloads passed to m1ce_nci_configure().
 */
#include "m1ce_nci.h"

#include <stdarg.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#if !defined(_WIN32)
#include <fcntl.h>
#include <unistd.h>
#endif

/* ------------------------------------------------------------ packet codec */

size_t m1ce_nci_encode(const m1ce_nci_pkt_t *p, uint8_t *out, size_t out_size)
{
    size_t hdr;

    if (!p || !out)                            /* plen is a byte, always <= 255 */
        return 0;

    if (p->mt == M1CE_NCI_MT_DATA) {
        hdr = 2;
        if (out_size < hdr + p->plen)
            return 0;
        out[0] = (uint8_t)(((p->mt & 0x07) << 5) | ((p->pbf & 0x01) << 4) |
                           (p->cid & 0x0F));
        out[1] = p->plen;
    } else {
        hdr = 3;
        if (out_size < hdr + p->plen)
            return 0;
        out[0] = (uint8_t)(((p->mt & 0x07) << 5) | ((p->pbf & 0x01) << 4) |
                           (p->gid & 0x0F));
        out[1] = (uint8_t)(p->oid & 0x3F);
        out[2] = p->plen;
    }
    if (p->plen)
        memcpy(out + hdr, p->payload, p->plen);
    return hdr + p->plen;
}

bool m1ce_nci_decode(const uint8_t *buf, size_t len, m1ce_nci_pkt_t *p)
{
    size_t hdr;

    if (!buf || !p || len < 2)
        return false;

    memset(p, 0, sizeof(*p));
    p->mt = (uint8_t)((buf[0] >> 5) & 0x07);
    p->pbf = (uint8_t)((buf[0] >> 4) & 0x01);
    if (p->mt > M1CE_NCI_MT_NTF)
        return false;

    if (p->mt == M1CE_NCI_MT_DATA) {
        hdr = 2;
        p->cid = (uint8_t)(buf[0] & 0x0F);
        p->plen = buf[1];
    } else {
        if (len < 3)
            return false;
        hdr = 3;
        p->gid = (uint8_t)(buf[0] & 0x0F);
        p->oid = (uint8_t)(buf[1] & 0x3F);
        p->plen = buf[2];
    }
    if (len < hdr + p->plen)
        return false;
    if (p->plen)
        memcpy(p->payload, buf + hdr, p->plen);
    return true;
}

/* ---------------------------------------------------------------- framers */

/* [flags][nbits][len][data][parity bytes]   flags bit0 = parity present.
 * Parity layout matches m1ce_frame_t: bit (7 - j) of par[i] belongs to byte
 * i * 8 + j.  Short frames (7 bit REQA/WUPA, 4 bit ACK/NACK) carry no
 * parity byte. */
static bool raw_decode(const uint8_t *pl, uint8_t plen, m1ce_frame_t *out, void *ctx)
{
    uint8_t flags, nbits, len, need;

    (void)ctx;
    if (!pl || !out || plen < 3)
        return false;

    flags = pl[0];
    nbits = pl[1];
    len = pl[2];
    if (len > M1CE_MAX_FRAME || (uint32_t)3 + len > plen)
        return false;

    m1ce_frame_clear(out);
    memcpy(out->bytes, pl + 3, len);
    out->len = len;
    out->nbits = nbits;
    out->has_par = (flags & 0x01) != 0 && nbits == 0;

    if (out->has_par) {
        need = (uint8_t)((len + 7) / 8);
        if ((uint32_t)3 + len + need > plen)
            return false;
        memcpy(out->par, pl + 3 + len, need);
    }
    return true;
}

static bool raw_encode(const m1ce_frame_t *in, uint8_t *payload, uint8_t *plen, void *ctx)
{
    uint8_t need = 0;
    uint8_t n = 0;

    (void)ctx;
    if (!in || !payload || !plen || in->len > M1CE_MAX_FRAME)
        return false;

    if (in->has_par && in->nbits == 0)
        need = (uint8_t)((in->len + 7) / 8);
    if ((uint32_t)3 + in->len + need > M1CE_NCI_MAX_PAYLOAD)
        return false;

    payload[n++] = (uint8_t)(in->has_par && in->nbits == 0 ? 0x01 : 0x00);
    payload[n++] = in->nbits;
    payload[n++] = in->len;
    if (in->len) {
        memcpy(payload + n, in->bytes, in->len);
        n = (uint8_t)(n + in->len);
    }
    if (need) {
        memcpy(payload + n, in->par, need);
        n = (uint8_t)(n + need);
    }
    *plen = n;
    return true;
}

const m1ce_nci_framer_t m1ce_nci_framer_raw = { raw_decode, raw_encode, NULL };

/* Plain byte framer: what a stock NCI card emulation path delivers.  No
 * parity, no short frames, so it can only be used for unencrypted
 * ISO14443A exchanges - MIFARE Classic needs the raw framer. */
static bool plain_decode(const uint8_t *pl, uint8_t plen, m1ce_frame_t *out, void *ctx)
{
    (void)ctx;
    if (!pl || !out || plen == 0 || plen > M1CE_MAX_FRAME)
        return false;

    m1ce_frame_clear(out);
    memcpy(out->bytes, pl, plen);
    out->len = plen;
    out->nbits = 0;
    out->has_par = false;
    if (plen == 1 && (pl[0] == M1CE_CMD_REQA || pl[0] == M1CE_CMD_WUPA))
        out->nbits = 7;                    /* the controller already framed it */
    return true;
}

static bool plain_encode(const m1ce_frame_t *in, uint8_t *payload, uint8_t *plen, void *ctx)
{
    (void)ctx;
    if (!in || !payload || !plen || in->len == 0 || in->len > M1CE_MAX_FRAME)
        return false;
    if (in->nbits != 0)
        return false;                      /* 4 bit ACK cannot be expressed */
    memcpy(payload, in->bytes, in->len);
    *plen = in->len;
    return true;
}

const m1ce_nci_framer_t m1ce_nci_framer_plain = { plain_decode, plain_encode, NULL };

/* ------------------------------------------------------------- io backends */

#if !defined(_WIN32)
typedef struct {
    int  rfd;
    int  wfd;
    bool own;
} m1ce_fd_ctx_t;

static int fd_read(void *ctx, uint8_t *buf, size_t len)
{
    m1ce_fd_ctx_t *c = (m1ce_fd_ctx_t *)ctx;
    ssize_t r = read(c->rfd, buf, len);
    return (int)r;
}

static int fd_write(void *ctx, const uint8_t *buf, size_t len)
{
    m1ce_fd_ctx_t *c = (m1ce_fd_ctx_t *)ctx;
    ssize_t r = write(c->wfd, buf, len);
    return (int)r;
}

static void fd_close(void *ctx)
{
    m1ce_fd_ctx_t *c = (m1ce_fd_ctx_t *)ctx;
    if (!c)
        return;
    if (c->own) {
        if (c->rfd >= 0)
            close(c->rfd);
        if (c->wfd >= 0 && c->wfd != c->rfd)
            close(c->wfd);
    }
    free(c);
}

bool m1ce_nci_io_devnode(m1ce_nci_io_t *io, const char *path)
{
    m1ce_fd_ctx_t *c;

    if (!io || !path)
        return false;
    c = (m1ce_fd_ctx_t *)calloc(1, sizeof(*c));
    if (!c)
        return false;
    c->rfd = open(path, O_RDWR);
    if (c->rfd < 0) {
        free(c);
        return false;
    }
    c->wfd = c->rfd;
    c->own = true;
    io->ctx = c;
    io->read = fd_read;
    io->write = fd_write;
    io->close = fd_close;
    return true;
}

bool m1ce_nci_io_fds(m1ce_nci_io_t *io, int rfd, int wfd)
{
    m1ce_fd_ctx_t *c;

    if (!io || rfd < 0 || wfd < 0)
        return false;
    c = (m1ce_fd_ctx_t *)calloc(1, sizeof(*c));
    if (!c)
        return false;
    c->rfd = rfd;
    c->wfd = wfd;
    c->own = false;
    io->ctx = c;
    io->read = fd_read;
    io->write = fd_write;
    io->close = fd_close;
    return true;
}
#else
bool m1ce_nci_io_devnode(m1ce_nci_io_t *io, const char *path)
{
    (void)io;
    (void)path;
    return false;                          /* NCI device nodes are POSIX only */
}

bool m1ce_nci_io_fds(m1ce_nci_io_t *io, int rfd, int wfd)
{
    (void)io;
    (void)rfd;
    (void)wfd;
    return false;
}
#endif

static int mem_read(void *ctx, uint8_t *buf, size_t len)
{
    m1ce_nci_mem_t *m = (m1ce_nci_mem_t *)ctx;
    size_t avail = m->rx_len - m->rx_pos;

    if (avail == 0)
        return 0;                          /* EOF: nothing left to serve */
    if (len > avail)
        len = avail;
    memcpy(buf, m->rx + m->rx_pos, len);
    m->rx_pos += len;
    return (int)len;
}

static int mem_write(void *ctx, const uint8_t *buf, size_t len)
{
    m1ce_nci_mem_t *m = (m1ce_nci_mem_t *)ctx;

    if (m->tx_len + len > sizeof(m->tx))
        return -1;
    memcpy(m->tx + m->tx_len, buf, len);
    m->tx_len += len;
    return (int)len;
}

static void mem_close(void *ctx)
{
    (void)ctx;
}

void m1ce_nci_mem_init(m1ce_nci_mem_t *m)
{
    if (m)
        memset(m, 0, sizeof(*m));
}

void m1ce_nci_mem_feed(m1ce_nci_mem_t *m, const uint8_t *pkt, size_t len)
{
    if (!m || !pkt || m->rx_len + len > sizeof(m->rx))
        return;
    memcpy(m->rx + m->rx_len, pkt, len);
    m->rx_len += len;
}

bool m1ce_nci_io_mem(m1ce_nci_io_t *io, m1ce_nci_mem_t *m)
{
    if (!io || !m)
        return false;
    io->ctx = m;
    io->read = mem_read;
    io->write = mem_write;
    io->close = mem_close;
    return true;
}

/* ---------------------------------------------------------------- session */

static void nci_log(m1ce_nci_t *n, const char *fmt, ...)
{
    char buf[256];
    va_list ap;

    if (!n->log)
        return;
    va_start(ap, fmt);
    vsnprintf(buf, sizeof(buf), fmt, ap);
    va_end(ap);
    n->log(n->log_ctx, buf);
}

static bool read_exact(m1ce_nci_t *n, uint8_t *buf, size_t len)
{
    size_t got = 0;

    while (got < len) {
        int r = n->io.read(n->io.ctx, buf + got, len - got);
        if (r == 0) {
            n->eof = true;
            return false;
        }
        if (r < 0) {
            n->stat_err++;
            return false;
        }
        got += (size_t)r;
    }
    return true;
}

void m1ce_nci_init(m1ce_nci_t *n, m1ce_card_t *card, const m1ce_nci_io_t *io)
{
    if (!n)
        return;
    memset(n, 0, sizeof(*n));
    n->card = card;
    if (io)
        n->io = *io;
    n->framer = m1ce_nci_framer_raw;
    n->activate_ntf_oid = M1CE_NCI_OID_RF_ACTIVATE_NTF;
    n->auto_configure = true;
}

bool m1ce_nci_read_pkt(m1ce_nci_t *n, m1ce_nci_pkt_t *p)
{
    uint8_t h[3];

    if (!n || !n->io.read || !p)
        return false;
    if (!read_exact(n, h, 1))
        return false;

    memset(p, 0, sizeof(*p));
    p->mt = (uint8_t)((h[0] >> 5) & 0x07);
    p->pbf = (uint8_t)((h[0] >> 4) & 0x01);
    if (p->mt > M1CE_NCI_MT_NTF) {
        n->stat_err++;
        return false;
    }

    if (p->mt == M1CE_NCI_MT_DATA) {
        if (!read_exact(n, h + 1, 1))
            return false;
        p->cid = (uint8_t)(h[0] & 0x0F);
        p->plen = h[1];
    } else {
        if (!read_exact(n, h + 1, 2))
            return false;
        p->gid = (uint8_t)(h[0] & 0x0F);
        p->oid = (uint8_t)(h[1] & 0x3F);
        p->plen = h[2];
    }

    if (p->plen && !read_exact(n, p->payload, p->plen))
        return false;
    return true;
}

bool m1ce_nci_cmd(m1ce_nci_t *n, uint8_t gid, uint8_t oid,
                  const uint8_t *pl, uint8_t plen, m1ce_nci_pkt_t *rsp)
{
    m1ce_nci_pkt_t tx, rx;
    uint8_t raw[M1CE_NCI_MAX_PKT];
    size_t raw_len;
    int w;

    if (!n || !n->io.write)
        return false;

    memset(&tx, 0, sizeof(tx));
    tx.mt = M1CE_NCI_MT_CMD;
    tx.pbf = 1;
    tx.gid = gid;
    tx.oid = oid;
    tx.plen = plen;
    if (plen && pl)
        memcpy(tx.payload, pl, plen);

    raw_len = m1ce_nci_encode(&tx, raw, sizeof(raw));
    if (raw_len == 0)
        return false;

    w = n->io.write(n->io.ctx, raw, raw_len);
    if (w != (int)raw_len) {
        n->stat_err++;
        return false;
    }

    for (;;) {
        if (!m1ce_nci_read_pkt(n, &rx))
            return false;

        if (rx.mt == M1CE_NCI_MT_RSP && rx.gid == gid && rx.oid == oid) {
            if (rsp)
                *rsp = rx;
            if (rx.plen > 0 && rx.payload[0] != 0x00) {   /* NCI status != OK */
                nci_log(n, "nci: cmd gid=%u oid=%02x rejected status=%02x",
                        gid, oid, rx.payload[0]);
                n->stat_err++;
                return false;
            }
            return true;
        }

        /* notifications and data that arrive while we wait are served */
        if (rx.mt == M1CE_NCI_MT_NTF || rx.mt == M1CE_NCI_MT_DATA)
            m1ce_nci_handle_pkt(n, &rx);
    }
}

/* NCI 1.1 typical listen mode configuration for ISO14443A card emulation.
 * Controllers and stacks differ (NFCEE id, extra routing fields, proprietary
 * MIFARE entries); pass your own payloads to override any of the three. */
static const uint8_t k_discover_map[] = {
    0x01,                       /* number of RF interface mappings */
    0x00, 0x02, 0x01            /* ISO14443A, listen mode, Frame RF interface */
};

static const uint8_t k_listen_routing[] = {
    0x01,                       /* number of routing entries */
    0x00,                       /* entry type: technology based */
    M1CE_NCI_TECH_NFC_A_PASSIVE,
    M1CE_NCI_NFCEE_DH           /* route NFC_A listen frames to the host */
};

static const uint8_t k_discover[] = {
    0x01,                       /* number of discovery configurations */
    0x80                        /* NFC_A_PASSIVE + listen mode (bit 7) */
};

bool m1ce_nci_configure(m1ce_nci_t *n,
                        const uint8_t *discover_map, uint8_t discover_map_len,
                        const uint8_t *listen_routing, uint8_t listen_routing_len,
                        const uint8_t *discover, uint8_t discover_len)
{
    static const uint8_t reset_cfg = 0x01;   /* reset and clear configuration */

    if (!n || !n->io.write)
        return false;

    if (!discover_map || discover_map_len == 0) {
        discover_map = k_discover_map;
        discover_map_len = (uint8_t)sizeof(k_discover_map);
    }
    if (!listen_routing || listen_routing_len == 0) {
        listen_routing = k_listen_routing;
        listen_routing_len = (uint8_t)sizeof(k_listen_routing);
    }
    if (!discover || discover_len == 0) {
        discover = k_discover;
        discover_len = (uint8_t)sizeof(k_discover);
    }

    if (!m1ce_nci_cmd(n, M1CE_NCI_GID_CORE, M1CE_NCI_OID_CORE_RESET,
                      &reset_cfg, 1, NULL))
        return false;
    if (!m1ce_nci_cmd(n, M1CE_NCI_GID_CORE, M1CE_NCI_OID_CORE_INIT,
                      NULL, 0, NULL))
        return false;
    if (!m1ce_nci_cmd(n, M1CE_NCI_GID_RF, M1CE_NCI_OID_RF_DISCOVER_MAP,
                      discover_map, discover_map_len, NULL))
        return false;
    if (!m1ce_nci_cmd(n, M1CE_NCI_GID_RF, M1CE_NCI_OID_RF_SET_LISTEN_MODE_ROUTING,
                      listen_routing, listen_routing_len, NULL))
        return false;
    if (!m1ce_nci_cmd(n, M1CE_NCI_GID_RF, M1CE_NCI_OID_RF_DISCOVER,
                      discover, discover_len, NULL))
        return false;

    nci_log(n, "nci: card emulation configured (frame rf, nfc_a listen)");
    return true;
}

static void handle_ntf(m1ce_nci_t *n, const m1ce_nci_pkt_t *p)
{
    n->stat_ntf++;

    if (p->gid != M1CE_NCI_GID_RF)
        return;

    if (p->oid == n->activate_ntf_oid) {
        /* [RF interface][connection id][technology specific parameters] */
        if (p->plen < 2) {
            nci_log(n, "nci: short RF_ACTIVATE_NTF (%u bytes)", p->plen);
            return;
        }
        n->conn_id = p->payload[1];
        if (p->payload[0] != M1CE_NCI_IF_FRAME) {
            nci_log(n, "nci: activated on interface %02x, MIFARE needs Frame RF",
                    p->payload[0]);
            n->activated = false;
            return;
        }
        n->activated = true;
        m1ce_card_reset_session(n->card);
        nci_log(n, "nci: field activated, conn id %u", n->conn_id);
        return;
    }

    if (p->oid == M1CE_NCI_OID_RF_DEACTIVATE_NTF) {
        n->activated = false;
        m1ce_card_reset_session(n->card);
        nci_log(n, "nci: field deactivated");
        return;
    }

    if (p->oid == M1CE_NCI_OID_RF_FIELD_INFO_NTF)
        nci_log(n, "nci: field info %02x", p->plen ? p->payload[0] : 0);
}

bool m1ce_nci_handle_pkt(m1ce_nci_t *n, const m1ce_nci_pkt_t *p)
{
    m1ce_frame_t in, out;
    m1ce_nci_pkt_t tx;
    uint8_t payload[M1CE_NCI_MAX_PAYLOAD];
    uint8_t plen = 0;
    uint8_t raw[M1CE_NCI_MAX_PKT];
    size_t raw_len;

    if (!n || !p || !n->card)
        return false;

    if (p->mt == M1CE_NCI_MT_NTF) {
        handle_ntf(n, p);
        return false;
    }
    if (p->mt != M1CE_NCI_MT_DATA)
        return false;

    m1ce_frame_clear(&in);
    m1ce_frame_clear(&out);

    if (!n->framer.decode || !n->framer.decode(p->payload, p->plen, &in, n->framer.ctx)) {
        n->stat_err++;
        nci_log(n, "nci: cannot decode %u byte payload", p->plen);
        return false;
    }
    n->stat_rx_frames++;

    if (!m1ce_card_handle(n->card, &in, &out))
        return false;                      /* no response for this frame */
    if (out.len == 0)
        return false;

    if (!n->framer.encode(&out, payload, &plen, n->framer.ctx)) {
        n->stat_err++;
        nci_log(n, "nci: cannot encode response (nbits=%u len=%u)",
                out.nbits, out.len);
        return false;
    }

    memset(&tx, 0, sizeof(tx));
    tx.mt = M1CE_NCI_MT_DATA;
    tx.pbf = 1;
    tx.cid = n->conn_id;
    tx.plen = plen;
    memcpy(tx.payload, payload, plen);

    raw_len = m1ce_nci_encode(&tx, raw, sizeof(raw));
    if (raw_len == 0) {
        n->stat_err++;
        return false;
    }
    if (n->io.write(n->io.ctx, raw, raw_len) != (int)raw_len) {
        n->stat_err++;
        return false;
    }
    n->stat_tx_frames++;
    return true;
}

bool m1ce_nci_run(m1ce_nci_t *n)
{
    if (!n || !n->card || !n->io.read || !n->io.write)
        return false;

    if (n->auto_configure &&
        !m1ce_nci_configure(n, NULL, 0, NULL, 0, NULL, 0))
        return false;

    n->running = true;
    while (n->running) {
        m1ce_nci_pkt_t p;

        if (!m1ce_nci_read_pkt(n, &p)) {
            n->running = false;
            return n->eof;                 /* clean end of link == true */
        }
        m1ce_nci_handle_pkt(n, &p);
    }
    return true;
}
