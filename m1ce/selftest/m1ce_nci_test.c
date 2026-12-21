/* m1ce_nci_test - NCI layer verification.
 *
 * Three groups:
 *   1. packet codec (header layout, truncation, oversize rejection)
 *   2. framers (raw with parity / short frames, plain byte framer)
 *   3. a full card emulation session driven through the in-memory NCI
 *      backend by the same proxmark3 style reader the card selftest uses
 *      (armsrc/mifareutil.c call sequence), plus a configure + run test.
 */
#include "m1ce_card.h"
#include "m1ce_crypto.h"
#include "m1ce_nci.h"

#include <stdio.h>
#include <string.h>
#include <stdlib.h>

static int g_pass, g_fail;

#define CHECK(cond, ...)                                                       \
    do {                                                                       \
        if (cond) { g_pass++; printf("[ OK ] "); }                             \
        else      { g_fail++; printf("[FAIL] "); }                             \
        printf(__VA_ARGS__);                                                   \
        printf("\n");                                                          \
    } while (0)

static const uint8_t KEY_FF[6] = { 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF };

/* ------------------------------------------------------------------ codec */

static void test_codec(void)
{
    m1ce_nci_pkt_t p, q;
    uint8_t raw[M1CE_NCI_MAX_PKT];
    size_t n;

    memset(&p, 0, sizeof(p));
    p.mt = M1CE_NCI_MT_CMD;
    p.pbf = 1;
    p.gid = M1CE_NCI_GID_RF;
    p.oid = M1CE_NCI_OID_RF_DISCOVER;
    p.plen = 2;
    p.payload[0] = 0x01;
    p.payload[1] = 0x80;

    n = m1ce_nci_encode(&p, raw, sizeof(raw));
    CHECK(n == 5, "control packet is a 3 byte header plus payload");
    CHECK(raw[0] == ((M1CE_NCI_MT_CMD << 5) | 0x10 | M1CE_NCI_GID_RF),
          "control byte0 = MT|PBF|GID");
    CHECK(raw[1] == M1CE_NCI_OID_RF_DISCOVER, "control byte1 = OID");
    CHECK(raw[2] == 2, "control byte2 = payload length");
    CHECK(m1ce_nci_decode(raw, n, &q), "control packet decodes");
    CHECK(q.mt == p.mt && q.gid == p.gid && q.oid == p.oid && q.plen == 2 &&
          q.payload[0] == 0x01 && q.payload[1] == 0x80, "control roundtrip");

    memset(&p, 0, sizeof(p));
    p.mt = M1CE_NCI_MT_DATA;
    p.pbf = 1;
    p.cid = 0x03;
    p.plen = 3;
    p.payload[0] = 0xAA;
    p.payload[1] = 0xBB;
    p.payload[2] = 0xCC;

    n = m1ce_nci_encode(&p, raw, sizeof(raw));
    CHECK(n == 5, "data packet is a 2 byte header plus payload");
    CHECK(raw[0] == ((M1CE_NCI_MT_DATA << 5) | 0x10 | 0x03),
          "data byte0 = MT|PBF|CID");
    CHECK(raw[1] == 3, "data byte1 = payload length");
    CHECK(m1ce_nci_decode(raw, n, &q) && q.cid == 0x03 && q.plen == 3 &&
          q.payload[2] == 0xCC, "data roundtrip");

    CHECK(!m1ce_nci_decode(raw, 1, &q), "truncated header rejected");
    CHECK(!m1ce_nci_decode(raw, 4, &q), "truncated payload rejected");

    raw[0] = (uint8_t)(0x07 << 5);
    CHECK(!m1ce_nci_decode(raw, n, &q), "invalid message type rejected");

    memset(&p, 0, sizeof(p));
    p.mt = M1CE_NCI_MT_DATA;
    p.plen = 200;
    CHECK(m1ce_nci_encode(&p, raw, sizeof(raw)) == 202, "200 byte payload fits");
    CHECK(m1ce_nci_encode(&p, raw, 4) == 0, "output buffer overflow rejected");

    memset(&p, 0, sizeof(p));
    p.mt = M1CE_NCI_MT_NTF;
    p.gid = M1CE_NCI_GID_RF;
    p.oid = M1CE_NCI_OID_RF_ACTIVATE_NTF;
    p.plen = 2;
    p.payload[0] = M1CE_NCI_IF_FRAME;
    p.payload[1] = 0x05;
    n = m1ce_nci_encode(&p, raw, sizeof(raw));
    CHECK(m1ce_nci_decode(raw, n, &q) && q.mt == M1CE_NCI_MT_NTF &&
          q.oid == M1CE_NCI_OID_RF_ACTIVATE_NTF, "notification roundtrip");
}

/* ---------------------------------------------------------------- framers */

static void test_framers(void)
{
    m1ce_frame_t f, g;
    uint8_t pl[M1CE_NCI_MAX_PAYLOAD];
    uint8_t plen = 0;
    const uint8_t cmd[4] = { 0x30, 0x01, 0x02, 0x03 };
    const uint8_t cl[2] = { 0x93, 0x20 };

    m1ce_frame_clear(&f);
    m1ce_frame_set(&f, cmd, 4);
    m1ce_parity_plain(f.bytes, f.len, f.par);
    f.has_par = true;

    CHECK(m1ce_nci_framer_raw.encode(&f, pl, &plen, NULL), "raw encodes a frame");
    CHECK(plen == 3 + 4 + 1, "raw payload = flags|nbits|len|data|parity");
    CHECK(pl[0] == 0x01 && pl[1] == 0 && pl[2] == 4, "raw header fields");

    m1ce_frame_clear(&g);
    CHECK(m1ce_nci_framer_raw.decode(pl, plen, &g, NULL), "raw decodes");
    CHECK(g.len == 4 && g.nbits == 0 && g.has_par &&
          memcmp(g.bytes, f.bytes, 4) == 0 && g.par[0] == f.par[0],
          "raw roundtrip keeps bytes and parity");

    m1ce_frame_clear(&f);
    m1ce_frame_set_bits(&f, M1CE_ACK, 4);
    CHECK(m1ce_nci_framer_raw.encode(&f, pl, &plen, NULL), "raw encodes a 4 bit ACK");
    CHECK(plen == 4 && pl[0] == 0x00 && pl[1] == 4 && pl[2] == 1,
          "short frame carries no parity byte");
    m1ce_frame_clear(&g);
    CHECK(m1ce_nci_framer_raw.decode(pl, plen, &g, NULL) && g.nbits == 4 &&
          g.len == 1 && g.bytes[0] == M1CE_ACK && !g.has_par,
          "short frame roundtrip");

    CHECK(!m1ce_nci_framer_raw.decode(pl, 2, &g, NULL), "short payload rejected");

    m1ce_frame_clear(&f);
    m1ce_frame_set(&f, cl, 2);
    CHECK(m1ce_nci_framer_plain.encode(&f, pl, &plen, NULL) && plen == 2,
          "plain framer emits raw bytes");
    m1ce_frame_clear(&g);
    CHECK(m1ce_nci_framer_plain.decode(pl, plen, &g, NULL) && g.len == 2 &&
          !g.has_par && g.nbits == 0, "plain decode carries no parity");

    m1ce_frame_clear(&f);
    m1ce_frame_set_bits(&f, M1CE_ACK, 4);
    CHECK(!m1ce_nci_framer_plain.encode(&f, pl, &plen, NULL),
          "plain framer refuses a 4 bit ACK (MIFARE needs the raw framer)");

    pl[0] = M1CE_CMD_REQA;
    m1ce_frame_clear(&g);
    CHECK(m1ce_nci_framer_plain.decode(pl, 1, &g, NULL) && g.nbits == 7,
          "plain framer marks a byte sized REQA as a 7 bit frame");
}

/* ---------------------------------------------------------------- session */

typedef struct {
    m1ce_nci_t         n;
    m1ce_nci_mem_t     mem;
    m1ce_card_t       *card;
    struct Crypto1State cs;
    uint32_t           cuid;
    bool               enc;
} nci_reader_t;

static uint32_t be32(const uint8_t *p)
{
    return ((uint32_t)p[0] << 24) | ((uint32_t)p[1] << 16) |
           ((uint32_t)p[2] << 8) | (uint32_t)p[3];
}

static bool feed_pkt(nci_reader_t *r, const m1ce_nci_pkt_t *p)
{
    uint8_t raw[M1CE_NCI_MAX_PKT];
    size_t n = m1ce_nci_encode(p, raw, sizeof(raw));

    if (n == 0)
        return false;
    m1ce_nci_mem_feed(&r->mem, raw, n);
    return true;
}

static bool step(nci_reader_t *r)
{
    m1ce_nci_pkt_t q;

    if (!m1ce_nci_read_pkt(&r->n, &q))
        return false;
    m1ce_nci_handle_pkt(&r->n, &q);
    return true;
}

/* next card answer in the captured stream, skipping our own commands */
static bool next_data_answer(nci_reader_t *r, m1ce_frame_t *out)
{
    m1ce_nci_pkt_t q;
    size_t hdr;

    while (r->mem.tx_pos < r->mem.tx_len) {
        if (!m1ce_nci_decode(r->mem.tx + r->mem.tx_pos,
                             r->mem.tx_len - r->mem.tx_pos, &q))
            return false;
        hdr = (size_t)(q.mt == M1CE_NCI_MT_DATA ? 2 : 3) + q.plen;
        r->mem.tx_pos += hdr;
        if (q.mt != M1CE_NCI_MT_DATA)
            continue;
        m1ce_frame_clear(out);
        return r->n.framer.decode(q.payload, q.plen, out, r->n.framer.ctx);
    }
    return false;
}

/* one frame in, one frame out, all through NCI data packets */
static bool xfer(nci_reader_t *r, const m1ce_frame_t *in, m1ce_frame_t *out)
{
    m1ce_nci_pkt_t p;
    uint8_t payload[M1CE_NCI_MAX_PAYLOAD];
    uint8_t plen = 0;

    if (!m1ce_nci_framer_raw.encode(in, payload, &plen, NULL))
        return false;

    memset(&p, 0, sizeof(p));
    p.mt = M1CE_NCI_MT_DATA;
    p.pbf = 1;
    p.cid = r->n.conn_id;
    p.plen = plen;
    memcpy(p.payload, payload, plen);

    if (!feed_pkt(r, &p))
        return false;
    if (!step(r))
        return false;
    return next_data_answer(r, out);
}

static void send_plain(nci_reader_t *r, const uint8_t *b, uint8_t len, m1ce_frame_t *out)
{
    m1ce_frame_t in;

    m1ce_frame_set(&in, b, len);
    m1ce_parity_plain(in.bytes, len, in.par);
    in.has_par = true;
    if (!xfer(r, &in, out))
        m1ce_frame_clear(out);
}

static void send_short(nci_reader_t *r, uint8_t bits, uint8_t nbits, m1ce_frame_t *out)
{
    m1ce_frame_t in;

    m1ce_frame_set_bits(&in, bits, nbits);
    if (!xfer(r, &in, out))
        m1ce_frame_clear(out);
}

static void send_enc(nci_reader_t *r, const uint8_t *plain, uint8_t len, m1ce_frame_t *out)
{
    m1ce_frame_t in;

    m1ce_frame_set(&in, plain, len);
    m1ce_crypt(&r->cs, in.bytes, len, in.par);
    in.has_par = true;
    if (!xfer(r, &in, out))
        m1ce_frame_clear(out);
}

static void recv_dec(nci_reader_t *r, m1ce_frame_t *f)
{
    if (f->nbits == 4) {
        f->bytes[0] = m1ce_crypt4bit(&r->cs, f->bytes[0]);
        return;
    }
    m1ce_crypt(&r->cs, f->bytes, f->len, NULL);
}

static bool rd_select_level(nci_reader_t *r, uint8_t sel_cmd, uint8_t *sak_out)
{
    uint8_t cl[2] = { sel_cmd, 0x20 };
    uint8_t sel[9];
    m1ce_frame_t out;

    send_plain(r, cl, 2, &out);
    if (out.len != 5)
        return false;

    sel[0] = sel_cmd;
    sel[1] = 0x70;
    memcpy(&sel[2], out.bytes, 5);
    m1ce_crc_a_append(sel, 7);
    send_plain(r, sel, 9, &out);
    if (out.len != 3 || !m1ce_crc_a_ok(out.bytes, 3))
        return false;
    if (sak_out)
        *sak_out = out.bytes[0];
    return true;
}

static bool rd_auth(nci_reader_t *r, uint8_t block, uint8_t keytype, const uint8_t key[6])
{
    uint8_t cmd[4] = { (uint8_t)(0x60 + keytype), block, 0, 0 };
    const uint8_t nr[4] = { 0xA1, 0xB2, 0xC3, 0xD4 };
    uint8_t frame[8];
    uint8_t par = 0;
    uint32_t nt, t;
    uint64_t k = 0;
    m1ce_frame_t in, out;

    m1ce_crc_a_append(cmd, 2);
    send_plain(r, cmd, 4, &out);
    if (out.len != 4 || out.nbits != 0)
        return false;

    for (int i = 0; i < 6; i++)
        k = (k << 8) | key[i];
    crypto1_init(&r->cs, k);

    nt = be32(out.bytes);
    crypto1_word(&r->cs, nt ^ r->cuid, 0);

    for (int pos = 0; pos < 4; pos++) {
        frame[pos] = (uint8_t)(crypto1_byte(&r->cs, nr[pos], 0) ^ nr[pos]);
        par |= (uint8_t)(((filter(r->cs.odd) ^ m1ce_odd_parity8(nr[pos])) & 0x01)
                         << (7 - pos));
    }

    t = prng_successor(nt, 32);
    for (int pos = 4; pos < 8; pos++) {
        t = prng_successor(t, 8);
        frame[pos] = (uint8_t)(crypto1_byte(&r->cs, 0x00, 0) ^ (uint8_t)(t & 0xFF));
        par |= (uint8_t)(((filter(r->cs.odd) ^
                          m1ce_odd_parity8((uint8_t)(t & 0xFF))) & 0x01)
                         << (7 - pos));
    }

    m1ce_frame_set(&in, frame, 8);
    in.par[0] = par;
    in.has_par = true;
    if (!xfer(r, &in, &out) || out.len != 4)
        return false;

    if ((prng_successor(t, 32) ^ crypto1_word(&r->cs, 0, 0)) != be32(out.bytes))
        return false;

    r->enc = true;
    return true;
}

static bool rd_read(nci_reader_t *r, uint8_t block, uint8_t data[16])
{
    uint8_t cmd[4] = { M1CE_CMD_READ, block, 0, 0 };
    m1ce_frame_t out;

    m1ce_crc_a_append(cmd, 2);
    send_enc(r, cmd, 4, &out);
    if (out.len != 18 || out.nbits != 0)
        return false;
    recv_dec(r, &out);
    if (!m1ce_crc_a_ok(out.bytes, 18))
        return false;
    memcpy(data, out.bytes, 16);
    return true;
}

static bool rd_write(nci_reader_t *r, uint8_t block, const uint8_t data[16])
{
    uint8_t cmd[4] = { M1CE_CMD_WRITE, block, 0, 0 };
    uint8_t frame[18];
    m1ce_frame_t out;

    m1ce_crc_a_append(cmd, 2);
    send_enc(r, cmd, 4, &out);
    if (out.len != 1 || out.nbits != 4)
        return false;
    recv_dec(r, &out);
    if (out.bytes[0] != M1CE_ACK)
        return false;

    memcpy(frame, data, 16);
    m1ce_crc_a_append(frame, 16);
    send_enc(r, frame, 18, &out);
    if (out.len != 1 || out.nbits != 4)
        return false;
    recv_dec(r, &out);
    return out.bytes[0] == M1CE_ACK;
}

static void reader_init(nci_reader_t *r, m1ce_card_t *card)
{
    m1ce_nci_io_t io;

    memset(r, 0, sizeof(*r));
    r->card = card;
    r->cuid = card->cuid;
    m1ce_nci_mem_init(&r->mem);
    m1ce_nci_io_mem(&io, &r->mem);
    m1ce_nci_init(&r->n, card, &io);
    r->n.auto_configure = false;
}

static bool activate(nci_reader_t *r, uint8_t conn_id)
{
    m1ce_nci_pkt_t p;

    memset(&p, 0, sizeof(p));
    p.mt = M1CE_NCI_MT_NTF;
    p.pbf = 1;
    p.gid = M1CE_NCI_GID_RF;
    p.oid = M1CE_NCI_OID_RF_ACTIVATE_NTF;
    p.plen = 2;
    p.payload[0] = M1CE_NCI_IF_FRAME;
    p.payload[1] = conn_id;

    if (!feed_pkt(r, &p))
        return false;
    return step(r);
}

static void feed_raw_data(nci_reader_t *r, const uint8_t *payload, uint8_t plen)
{
    m1ce_nci_pkt_t p;

    memset(&p, 0, sizeof(p));
    p.mt = M1CE_NCI_MT_DATA;
    p.pbf = 1;
    p.cid = r->n.conn_id;
    p.plen = plen;
    memcpy(p.payload, payload, plen);
    feed_pkt(r, &p);
    step(r);
}

static void test_session(void)
{
    static m1ce_card_t card;
    nci_reader_t r;
    m1ce_frame_t out;
    const uint8_t uid[4] = { 0x04, 0x11, 0x22, 0x33 };
    uint8_t sak = 0;
    uint8_t data[16];
    uint8_t payload[16];

    m1ce_card_init(&card, M1CE_TYPE_1K, uid, 4);
    m1ce_card_format_defaults(&card);
    card.weak_prng = true;
    card.prng = 0x2A3B4C5D;
    reader_init(&r, &card);

    CHECK(activate(&r, 0x03), "RF_ACTIVATE_NTF is served");
    CHECK(r.n.activated && r.n.conn_id == 0x03,
          "connection id comes from the activation NTF");
    CHECK(r.mem.tx_len == 0, "an activation produces no card frame");

    send_short(&r, M1CE_CMD_REQA, 7, &out);
    CHECK(out.len == 2 && out.nbits == 0 && memcmp(out.bytes, card.atqa, 2) == 0,
          "REQA over NCI answers ATQA");

    CHECK(rd_select_level(&r, M1CE_CMD_CL1, &sak), "anticollision + select over NCI");
    CHECK(sak == card.sak, "SAK matches the card identity");

    CHECK(rd_auth(&r, 0, 0, KEY_FF), "three pass authentication over NCI");

    memset(data, 0, sizeof(data));
    CHECK(rd_read(&r, 1, data), "encrypted READ over NCI");
    CHECK(memcmp(data, card.mem + 16, 16) == 0, "READ returns the stored block");

    for (int i = 0; i < 16; i++)
        payload[i] = (uint8_t)(0x50 + i);
    CHECK(rd_write(&r, 1, payload), "encrypted WRITE over NCI (4 bit ACK)");
    CHECK(memcmp(card.mem + 16, payload, 16) == 0, "WRITE landed in the card image");

    CHECK(rd_read(&r, 1, data) && memcmp(data, payload, 16) == 0,
          "READ after WRITE returns the new block");

    CHECK(r.n.stat_rx_frames == 9 && r.n.stat_tx_frames == 9,
          "frame counters: %u rx / %u tx", r.n.stat_rx_frames, r.n.stat_tx_frames);
    CHECK(r.n.stat_err == 0, "no transport errors");

    {
        m1ce_nci_pkt_t bad;
        memset(&bad, 0, sizeof(bad));
        bad.mt = M1CE_NCI_MT_DATA;
        bad.pbf = 1;
        bad.cid = 0x03;
        bad.plen = 1;
        bad.payload[0] = 0x00;             /* too short for the raw framer */
        feed_pkt(&r, &bad);
        step(&r);
        CHECK(r.n.stat_err == 1, "undecodable payload is counted, not served");
    }

    {
        m1ce_nci_pkt_t ntf;
        memset(&ntf, 0, sizeof(ntf));
        ntf.mt = M1CE_NCI_MT_NTF;
        ntf.gid = M1CE_NCI_GID_RF;
        ntf.oid = M1CE_NCI_OID_RF_DEACTIVATE_NTF;
        ntf.plen = 1;
        ntf.payload[0] = 0x00;
        feed_pkt(&r, &ntf);
        step(&r);
        CHECK(!r.n.activated, "RF_DEACTIVATE_NTF drops the activation");
    }
}

static void test_plain_session(void)
{
    static m1ce_card_t card;
    nci_reader_t r;
    m1ce_frame_t out;
    const uint8_t uid[4] = { 0x04, 0xAA, 0xBB, 0xCC };
    const uint8_t reqa[1] = { M1CE_CMD_REQA };
    const uint8_t cl[2] = { M1CE_CMD_CL1, 0x20 };
    uint8_t sel[9];
    uint8_t buf[M1CE_NCI_MAX_PAYLOAD];
    uint8_t plen = 0;
    m1ce_frame_t ack;

    m1ce_card_init(&card, M1CE_TYPE_1K, uid, 4);
    m1ce_card_format_defaults(&card);
    reader_init(&r, &card);
    r.n.framer = m1ce_nci_framer_plain;

    CHECK(activate(&r, 0x01), "activation with the plain framer");

    feed_raw_data(&r, reqa, 1);
    CHECK(next_data_answer(&r, &out) && out.len == 2 &&
          memcmp(out.bytes, card.atqa, 2) == 0, "plain framer answers REQA");

    feed_raw_data(&r, cl, 2);
    CHECK(next_data_answer(&r, &out) && out.len == 5,
          "plain framer serves anticollision");

    sel[0] = M1CE_CMD_CL1;
    sel[1] = 0x70;
    memcpy(&sel[2], out.bytes, 5);
    m1ce_crc_a_append(sel, 7);
    feed_raw_data(&r, sel, 9);
    CHECK(next_data_answer(&r, &out) && out.len == 3 &&
          m1ce_crc_a_ok(out.bytes, 3) && out.bytes[0] == card.sak,
          "plain framer serves SELECT");

    m1ce_frame_clear(&ack);
    m1ce_frame_set_bits(&ack, M1CE_ACK, 4);
    CHECK(!r.n.framer.encode(&ack, buf, &plen, r.n.framer.ctx),
          "plain framer cannot emit the 4 bit ACK an authenticated command needs");
}

static void test_run(void)
{
    static m1ce_card_t card;
    nci_reader_t r;
    m1ce_nci_pkt_t p;
    const uint8_t uid[4] = { 0x04, 0x01, 0x02, 0x03 };
    m1ce_frame_t out;
    static const uint8_t oid[5] = {
        M1CE_NCI_OID_CORE_RESET,
        M1CE_NCI_OID_CORE_INIT,
        M1CE_NCI_OID_RF_DISCOVER_MAP,
        M1CE_NCI_OID_RF_SET_LISTEN_MODE_ROUTING,
        M1CE_NCI_OID_RF_DISCOVER
    };
    static const uint8_t gid[5] = {
        M1CE_NCI_GID_CORE, M1CE_NCI_GID_CORE,
        M1CE_NCI_GID_RF, M1CE_NCI_GID_RF, M1CE_NCI_GID_RF
    };
    bool ok;

    m1ce_card_init(&card, M1CE_TYPE_1K, uid, 4);
    m1ce_card_format_defaults(&card);
    reader_init(&r, &card);
    r.n.auto_configure = true;

    for (int i = 0; i < 5; i++) {         /* pre-seed the configuration replies */
        memset(&p, 0, sizeof(p));
        p.mt = M1CE_NCI_MT_RSP;
        p.pbf = 1;
        p.gid = gid[i];
        p.oid = oid[i];
        p.plen = 1;
        p.payload[0] = 0x00;               /* STATUS_OK */
        feed_pkt(&r, &p);
    }

    memset(&p, 0, sizeof(p));
    p.mt = M1CE_NCI_MT_NTF;
    p.pbf = 1;
    p.gid = M1CE_NCI_GID_RF;
    p.oid = M1CE_NCI_OID_RF_ACTIVATE_NTF;
    p.plen = 2;
    p.payload[0] = M1CE_NCI_IF_FRAME;
    p.payload[1] = 0x07;
    feed_pkt(&r, &p);

    memset(&p, 0, sizeof(p));
    p.mt = M1CE_NCI_MT_DATA;
    p.pbf = 1;
    p.cid = 0x07;
    p.plen = 4;
    p.payload[0] = 0x00;                   /* flags: no parity */
    p.payload[1] = 7;                      /* nbits: short frame */
    p.payload[2] = 1;                      /* len */
    p.payload[3] = M1CE_CMD_REQA;
    feed_pkt(&r, &p);

    ok = m1ce_nci_run(&r.n);
    CHECK(ok, "run() ends cleanly at end of link");
    CHECK(r.n.eof, "end of link is flagged");
    CHECK(r.n.activated && r.n.conn_id == 0x07, "activation seen during run");
    CHECK(next_data_answer(&r, &out) && out.len == 2 &&
          memcmp(out.bytes, card.atqa, 2) == 0, "REQA answered inside run()");
    CHECK(r.mem.tx_len > 20, "configuration commands were transmitted (%zu bytes)",
          r.mem.tx_len);
}

int main(void)
{
    printf("m1ce NCI layer tests\n");
    printf("-- packet codec --\n");
    test_codec();
    printf("-- framers --\n");
    test_framers();
    printf("-- card emulation session over NCI --\n");
    test_session();
    printf("-- plain framer session --\n");
    test_plain_session();
    printf("-- configure + run --\n");
    test_run();

    printf("\n%d passed, %d failed\n", g_pass, g_fail);
    return g_fail == 0 ? 0 : 1;
}
