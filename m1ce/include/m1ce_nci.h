/* m1ce - NCI transport for phone side MIFARE Classic emulation.
 *
 * The card core (m1ce_card.c) is transport agnostic.  This layer moves one
 * ISO14443A frame at a time between the core and an NCI capable NFC
 * controller (NXP PN553/PN548/PN80T ... exposed as /dev/nfc-nci on Android).
 *
 * Two things are device specific and therefore injectable:
 *   - the byte level framer that turns an NCI payload into an m1ce_frame_t
 *     (standard NCI card emulation cannot carry parity bits or 4 bit ACK
 *     frames, which MIFARE Classic needs; controllers with a raw/proprietary
 *     card emulation path can);
 *   - the RF configuration payloads (discover map, listen mode routing,
 *     discovery) whose exact bytes depend on the NCI version and the vendor.
 */
#ifndef M1CE_NCI_H
#define M1CE_NCI_H

#include <stdint.h>
#include <stdbool.h>
#include <stddef.h>

#include "m1ce_card.h"

#define M1CE_NCI_MAX_PAYLOAD 255
#define M1CE_NCI_MAX_PKT     (M1CE_NCI_MAX_PAYLOAD + 3)

/* ---- NCI header constants (NCI 1.1) --------------------------------- */

#define M1CE_NCI_MT_DATA 0x0
#define M1CE_NCI_MT_CMD  0x1
#define M1CE_NCI_MT_RSP  0x2
#define M1CE_NCI_MT_NTF  0x3

#define M1CE_NCI_GID_CORE  0x0
#define M1CE_NCI_GID_RF    0x1
#define M1CE_NCI_GID_NFCEE 0x2
#define M1CE_NCI_GID_PROP  0xF

#define M1CE_NCI_OID_CORE_RESET       0x00
#define M1CE_NCI_OID_CORE_INIT        0x01
#define M1CE_NCI_OID_CORE_SET_CONFIG  0x02
#define M1CE_NCI_OID_CORE_GET_CONFIG  0x03
#define M1CE_NCI_OID_CORE_CONN_CREATE 0x04
#define M1CE_NCI_OID_CORE_CONN_CLOSE  0x05

#define M1CE_NCI_OID_RF_DISCOVER_MAP            0x00
#define M1CE_NCI_OID_RF_SET_LISTEN_MODE_ROUTING 0x01
#define M1CE_NCI_OID_RF_GET_LISTEN_MODE_ROUTING 0x02
#define M1CE_NCI_OID_RF_DISCOVER                0x03
#define M1CE_NCI_OID_RF_DISCOVER_SELECT         0x04
#define M1CE_NCI_OID_RF_DEACTIVATE              0x05
#define M1CE_NCI_OID_RF_SET_CONFIGURATION       0x06
#define M1CE_NCI_OID_RF_GET_CONFIGURATION       0x07

#define M1CE_NCI_OID_RF_DISCOVER_NTF    0x01
#define M1CE_NCI_OID_RF_ACTIVATE_NTF    0x05
#define M1CE_NCI_OID_RF_DEACTIVATE_NTF  0x06
#define M1CE_NCI_OID_RF_FIELD_INFO_NTF  0x07

/* RF interfaces */
#define M1CE_NCI_IF_FRAME   0x01
#define M1CE_NCI_IF_ISO_DEP 0x02
#define M1CE_NCI_IF_NFC_DEP 0x03

/* RF technologies */
#define M1CE_NCI_TECH_NFC_A_PASSIVE 0x00
#define M1CE_NCI_TECH_NFC_B_PASSIVE 0x01
#define M1CE_NCI_TECH_NFC_F_PASSIVE 0x02

/* NFCEE id used by the default listen mode routing entry.  NCI 1.1 assigns
 * 0x00 to the device host; some vendor stacks expect 0x01.  Override the
 * routing payload when RF_SET_LISTEN_MODE_ROUTING is rejected. */
#define M1CE_NCI_NFCEE_DH 0x00

/* ---- packets --------------------------------------------------------- */

typedef struct {
    uint8_t mt;
    uint8_t pbf;
    uint8_t gid;                          /* control packets */
    uint8_t oid;                          /* control packets */
    uint8_t cid;                          /* data packets */
    uint8_t plen;
    uint8_t payload[M1CE_NCI_MAX_PAYLOAD];
} m1ce_nci_pkt_t;

size_t m1ce_nci_encode(const m1ce_nci_pkt_t *p, uint8_t *out, size_t out_size);
bool   m1ce_nci_decode(const uint8_t *buf, size_t len, m1ce_nci_pkt_t *p);

/* ---- byte level framers --------------------------------------------- */

/* Turns an NCI payload into a card frame and back.  The default "raw"
 * framer carries nbits and the parity bits, which MIFARE Classic needs. */
typedef struct {
    bool (*decode)(const uint8_t *payload, uint8_t plen, m1ce_frame_t *out, void *ctx);
    bool (*encode)(const m1ce_frame_t *in, uint8_t *payload, uint8_t *plen, void *ctx);
    void *ctx;
} m1ce_nci_framer_t;

/* [flags][nbits][len][data][parity bytes]  flags bit0 = parity present */
extern const m1ce_nci_framer_t m1ce_nci_framer_raw;
/* plain bytes only: no parity, no short frames (standard NCI CE) */
extern const m1ce_nci_framer_t m1ce_nci_framer_plain;

/* ---- I/O backends --------------------------------------------------- */

typedef struct {
    void *ctx;
    int  (*read)(void *ctx, uint8_t *buf, size_t len);   /* blocking, <0 error */
    int  (*write)(void *ctx, const uint8_t *buf, size_t len);
    void (*close)(void *ctx);
} m1ce_nci_io_t;

/* POSIX character device, e.g. /dev/nfc-nci */
bool m1ce_nci_io_devnode(m1ce_nci_io_t *io, const char *path);
/* already open descriptors (rfd = controller -> host, wfd = host -> controller) */
bool m1ce_nci_io_fds(m1ce_nci_io_t *io, int rfd, int wfd);

/* in memory backend used by the selftest */
typedef struct {
    uint8_t rx[8192];                     /* controller -> host (injected) */
    size_t  rx_len, rx_pos;
    uint8_t tx[8192];                     /* host -> controller (captured) */
    size_t  tx_len;
    size_t  tx_pos;                       /* read cursor over tx */
} m1ce_nci_mem_t;

void m1ce_nci_mem_init(m1ce_nci_mem_t *m);
void m1ce_nci_mem_feed(m1ce_nci_mem_t *m, const uint8_t *pkt, size_t len);
bool m1ce_nci_io_mem(m1ce_nci_io_t *io, m1ce_nci_mem_t *m);

/* ---- session -------------------------------------------------------- */

typedef struct {
    m1ce_nci_io_t     io;
    m1ce_card_t      *card;
    m1ce_nci_framer_t framer;

    uint8_t conn_id;
    bool    activated;
    bool    running;
    bool    eof;                         /* the reader side closed the link */

    /* vendor knobs */
    uint8_t activate_ntf_oid;             /* default M1CE_NCI_OID_RF_ACTIVATE_NTF */
    bool    auto_configure;               /* run the default RF configuration */

    uint32_t stat_rx_frames;
    uint32_t stat_tx_frames;
    uint32_t stat_ntf;
    uint32_t stat_err;

    void (*log)(void *ctx, const char *msg);
    void *log_ctx;
} m1ce_nci_t;

void m1ce_nci_init(m1ce_nci_t *n, m1ce_card_t *card, const m1ce_nci_io_t *io);

/* send a control command and wait for its response */
bool m1ce_nci_cmd(m1ce_nci_t *n, uint8_t gid, uint8_t oid,
                  const uint8_t *pl, uint8_t plen, m1ce_nci_pkt_t *rsp);

/* CORE_RESET + CORE_INIT + RF_DISCOVER_MAP + RF_SET_LISTEN_MODE_ROUTING +
 * RF_DISCOVER.  Any payload may be NULL to use the built in default. */
bool m1ce_nci_configure(m1ce_nci_t *n,
                        const uint8_t *discover_map, uint8_t discover_map_len,
                        const uint8_t *listen_routing, uint8_t listen_routing_len,
                        const uint8_t *discover, uint8_t discover_len);

bool m1ce_nci_read_pkt(m1ce_nci_t *n, m1ce_nci_pkt_t *p);
/* returns true when the packet produced a card answer that was transmitted */
bool m1ce_nci_handle_pkt(m1ce_nci_t *n, const m1ce_nci_pkt_t *p);
/* session loop: configure (optional), then serve frames until an I/O error */
bool m1ce_nci_run(m1ce_nci_t *n);

#endif /* M1CE_NCI_H */
