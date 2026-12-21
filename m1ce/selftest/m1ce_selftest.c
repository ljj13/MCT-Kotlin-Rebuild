/* m1ce_selftest - card core verification against a proxmark3-style reader.
 *
 * The reader half mirrors armsrc/mifareutil.c (mifare_classic_authex_cmd,
 * mifare_classic_readblock, mifare_classic_writeblock, value block ops):
 * same crypto1 call sequence, same parity generation, same nonce handling.
 * If this test passes, the card core speaks the same protocol as
 * `hf mf sim` and as real MIFARE Classic silicon.
 */
#include "m1ce_card.h"
#include "m1ce_crypto.h"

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

/* ------------------------------------------------------------- reader */

typedef struct {
    m1ce_card_t      *card;
    struct Crypto1State cs;
    bool              enc;
    uint32_t          cuid;
} reader_t;

static uint32_t be32(const uint8_t *p)
{
    return ((uint32_t)p[0] << 24) | ((uint32_t)p[1] << 16) |
           ((uint32_t)p[2] << 8) | (uint32_t)p[3];
}

static void xfer(reader_t *r, const m1ce_frame_t *in, m1ce_frame_t *out)
{
    if (!m1ce_card_handle(r->card, in, out))
        m1ce_frame_clear(out);
}

static void send_plain(reader_t *r, const uint8_t *b, uint8_t len, m1ce_frame_t *out)
{
    m1ce_frame_t in;
    m1ce_frame_set(&in, b, len);
    m1ce_parity_plain(in.bytes, len, in.par);
    in.has_par = true;
    xfer(r, &in, out);
}

static void send_short(reader_t *r, uint8_t bits, uint8_t nbits, m1ce_frame_t *out)
{
    m1ce_frame_t in;
    m1ce_frame_set_bits(&in, bits, nbits);
    xfer(r, &in, out);
}

/* encrypted data-phase frame, reader -> card (parity included) */
static void send_enc(reader_t *r, const uint8_t *plain, uint8_t len, m1ce_frame_t *out)
{
    m1ce_frame_t in;
    m1ce_frame_set(&in, plain, len);
    m1ce_crypt(&r->cs, in.bytes, len, in.par);
    in.has_par = true;
    xfer(r, &in, out);
}

/* decrypt a card answer in place (4 bit ACK/NACK or byte frame) */
static void recv_dec(reader_t *r, m1ce_frame_t *f)
{
    if (f->nbits == 4) {
        f->bytes[0] = m1ce_crypt4bit(&r->cs, f->bytes[0]);
        return;
    }
    m1ce_crypt(&r->cs, f->bytes, f->len, NULL);
}

static bool rd_reqa(reader_t *r, uint8_t cmd, m1ce_frame_t *out)
{
    send_short(r, cmd, 7, out);
    return out->len == 2 && out->nbits == 0;
}

/* anticollision + select for one cascade level */
static bool rd_select_level(reader_t *r, uint8_t sel_cmd, uint8_t *sak_out, m1ce_frame_t *out)
{
    uint8_t cl[2] = { sel_cmd, 0x20 };
    uint8_t sel[9];

    send_plain(r, cl, 2, out);
    if (out->len != 5)
        return false;

    sel[0] = sel_cmd;
    sel[1] = 0x70;
    memcpy(&sel[2], out->bytes, 5);
    m1ce_crc_a_append(sel, 7);
    send_plain(r, sel, 9, out);
    if (out->len != 3 || !m1ce_crc_a_ok(out->bytes, 3))
        return false;
    if (sak_out)
        *sak_out = out->bytes[0];
    return true;
}

static bool rd_auth(reader_t *r, uint8_t block, uint8_t keytype,
                    const uint8_t key[6], bool nested, m1ce_frame_t *out)
{
    uint8_t cmd[4] = { (uint8_t)(0x60 + keytype), block, 0, 0 };
    const uint8_t nr[4] = { 0xA1, 0xB2, 0xC3, 0xD4 };
    uint8_t frame[8];
    uint8_t par = 0;
    uint32_t nt, t;
    uint64_t k = 0;
    m1ce_frame_t in;

    m1ce_crc_a_append(cmd, 2);
    if (nested)
        send_enc(r, cmd, 4, out);
    else
        send_plain(r, cmd, 4, out);

    if (out->len != 4 || out->nbits != 0)
        return false;

    for (int i = 0; i < 6; i++)
        k = (k << 8) | key[i];
    crypto1_init(&r->cs, k);

    if (nested) {
        const uint32_t ntenc = be32(out->bytes);
        nt = crypto1_word(&r->cs, ntenc ^ r->cuid, 1) ^ ntenc;
    } else {
        nt = be32(out->bytes);
        crypto1_word(&r->cs, nt ^ r->cuid, 0);
    }

    for (int pos = 0; pos < 4; pos++) {
        frame[pos] = (uint8_t)(crypto1_byte(&r->cs, nr[pos], 0) ^ nr[pos]);
        par |= (uint8_t)(((filter(r->cs.odd) ^ m1ce_odd_parity8(nr[pos])) & 0x01) << (7 - pos));
    }

    t = prng_successor(nt, 32);
    for (int pos = 4; pos < 8; pos++) {
        t = prng_successor(t, 8);
        frame[pos] = (uint8_t)(crypto1_byte(&r->cs, 0x00, 0) ^ (uint8_t)(t & 0xFF));
        par |= (uint8_t)(((filter(r->cs.odd) ^ m1ce_odd_parity8((uint8_t)(t & 0xFF))) & 0x01)
                         << (7 - pos));
    }

    m1ce_frame_set(&in, frame, 8);
    in.par[0] = par;
    in.has_par = true;
    xfer(r, &in, out);
    if (out->len != 4)
        return false;

    if ((prng_successor(t, 32) ^ crypto1_word(&r->cs, 0, 0)) != be32(out->bytes))
        return false;

    r->enc = true;
    return true;
}

static bool rd_read(reader_t *r, uint8_t block, uint8_t data[16], m1ce_frame_t *out)
{
    uint8_t cmd[4] = { M1CE_CMD_READ, block, 0, 0 };

    m1ce_crc_a_append(cmd, 2);
    send_enc(r, cmd, 4, out);
    if (out->len != 18 || out->nbits != 0)
        return false;
    recv_dec(r, out);
    if (!m1ce_crc_a_ok(out->bytes, 18))
        return false;
    memcpy(data, out->bytes, 16);
    return true;
}

static bool rd_write(reader_t *r, uint8_t block, const uint8_t data[16], m1ce_frame_t *out)
{
    uint8_t cmd[4] = { M1CE_CMD_WRITE, block, 0, 0 };
    uint8_t frame[18];

    m1ce_crc_a_append(cmd, 2);
    send_enc(r, cmd, 4, out);
    if (out->len != 1 || out->nbits != 4)
        return false;
    recv_dec(r, out);
    if (out->bytes[0] != M1CE_ACK)
        return false;

    memcpy(frame, data, 16);
    m1ce_crc_a_append(frame, 16);
    send_enc(r, frame, 18, out);
    if (out->len != 1 || out->nbits != 4)
        return false;
    recv_dec(r, out);
    return out->bytes[0] == M1CE_ACK;
}

/* returns 1 on ACK + no answer frame (as the real card behaves), 0 on NACK */
static int rd_value(reader_t *r, uint8_t cmd, uint8_t block, uint32_t operand, m1ce_frame_t *out)
{
    uint8_t c[4] = { cmd, block, 0, 0 };
    uint8_t frame[6];

    m1ce_crc_a_append(c, 2);
    send_enc(r, c, 4, out);
    if (out->len != 1 || out->nbits != 4)
        return -1;
    recv_dec(r, out);
    if (out->bytes[0] != M1CE_ACK)
        return 0;

    frame[0] = (uint8_t)(operand);
    frame[1] = (uint8_t)(operand >> 8);
    frame[2] = (uint8_t)(operand >> 16);
    frame[3] = (uint8_t)(operand >> 24);
    m1ce_crc_a_append(frame, 4);
    send_enc(r, frame, 6, out);
    return (out->len == 0) ? 1 : -1;
}

static bool rd_transfer(reader_t *r, uint8_t block, m1ce_frame_t *out)
{
    uint8_t c[4] = { M1CE_CMD_TRANSFER, block, 0, 0 };

    m1ce_crc_a_append(c, 2);
    send_enc(r, c, 4, out);
    if (out->len != 1 || out->nbits != 4)
        return false;
    recv_dec(r, out);
    return out->bytes[0] == M1CE_ACK;
}

static void rd_halt(reader_t *r, m1ce_frame_t *out)
{
    uint8_t c[4] = { M1CE_CMD_HALT, 0x00, 0, 0 };

    m1ce_crc_a_append(c, 2);
    send_enc(r, c, 4, out);
}

/* build the 4 access bytes of a trailer from the 4 AC triples the card
 * decoder uses (data blocks 0..2 + trailer).  bit2 -> t[7] bits 4..7,
 * bit1 -> t[8] bits 0..3, bit0 -> t[8] bits 4..7. */
static void ac_build(uint8_t *trailer, const uint8_t ac[4])
{
    uint8_t b7 = 0, b8 = 0;

    for (int i = 0; i < 4; i++) {
        if (ac[i] & 0x04) b7 |= (uint8_t)(1u << (4 + i));
        if (ac[i] & 0x02) b8 |= (uint8_t)(1u << i);
        if (ac[i] & 0x01) b8 |= (uint8_t)(1u << (4 + i));
    }
    trailer[6] = 0xFF;
    trailer[7] = b7;
    trailer[8] = b8;
    trailer[9] = (uint8_t)~b8;
}

static void card_setup(m1ce_card_t *c, m1ce_type_t type, const uint8_t *uid, uint8_t uid_len)
{
    m1ce_card_init(c, type, uid, uid_len);
    c->weak_prng    = true;      /* deterministic nonces keep the test stable */
    c->prng         = 0x12345678u;
    c->strict_parity = true;
}

static void reader_setup(reader_t *r, m1ce_card_t *c)
{
    memset(r, 0, sizeof(*r));
    r->card = c;
    r->cuid = c->cuid;
}

/* --------------------------------------------------------------- tests */

static void test_iso14443a(void)
{
    m1ce_card_t card;
    reader_t rd;
    m1ce_frame_t out;
    uint8_t uid[4] = { 0xDE, 0xAD, 0xBE, 0xEF };
    uint8_t sak = 0;

    card_setup(&card, M1CE_TYPE_1K, uid, 4);
    reader_setup(&rd, &card);

    CHECK(rd_reqa(&rd, M1CE_CMD_REQA, &out) && out.bytes[0] == 0x04 && out.bytes[1] == 0x00,
          "REQA -> ATQA 04 00");
    CHECK(rd_select_level(&rd, M1CE_CMD_CL1, &sak, &out) && sak == 0x08,
          "anticollision CL1 + SELECT -> SAK %02X", sak);
    CHECK(card.selected && card.state == M1CE_STATE_READY, "card is selected and READY");
}

static void test_auth_read_write(void)
{
    m1ce_card_t card;
    reader_t rd;
    m1ce_frame_t out;
    uint8_t uid[4] = { 0x01, 0x02, 0x03, 0x04 };
    uint8_t blk[16], want[16];
    uint8_t badkey[6] = { 0x00, 0x11, 0x22, 0x33, 0x44, 0x55 };
    uint32_t fails_before;

    card_setup(&card, M1CE_TYPE_1K, uid, 4);
    reader_setup(&rd, &card);
    rd_reqa(&rd, M1CE_CMD_REQA, &out);
    rd_select_level(&rd, M1CE_CMD_CL1, NULL, &out);

    fails_before = card.stat_auth_fail;
    CHECK(!rd_auth(&rd, 1, 0, badkey, false, &out), "auth with a wrong key A is rejected");
    CHECK(card.stat_auth_fail == fails_before + 1, "wrong key increments stat_auth_fail");

    /* the failed attempt dropped the session: reselect and retry for real */
    rd_reqa(&rd, M1CE_CMD_WUPA, &out);
    rd_select_level(&rd, M1CE_CMD_CL1, NULL, &out);

    CHECK(rd_auth(&rd, 1, 0, KEY_FF, false, &out), "auth block 1 with key A");
    CHECK(card.state == M1CE_STATE_WORK && card.encrypted, "session is encrypted after auth");

    CHECK(rd_read(&rd, 1, blk, &out), "READ block 1");
    {
        uint8_t zero[16];
        memset(zero, 0, sizeof(zero));
        CHECK(memcmp(blk, zero, 16) == 0, "fresh data block reads as zeros");
    }

    for (int i = 0; i < 16; i++)
        want[i] = (uint8_t)(0x10 + i);
    CHECK(rd_write(&rd, 1, want, &out), "WRITE block 1");
    CHECK(rd_read(&rd, 1, blk, &out) && memcmp(blk, want, 16) == 0, "READ back matches");

    /* trailer read masks key A, keeps AC bytes and key B */
    CHECK(rd_read(&rd, 3, blk, &out), "READ trailer block 3");
    {
        uint8_t zero6[6];
        memset(zero6, 0, sizeof(zero6));
        CHECK(memcmp(blk, zero6, 6) == 0, "key A is never readable");
        CHECK(memcmp(blk + 10, KEY_FF, 6) == 0, "key B is readable with key A (AC=1)");
        CHECK(blk[7] == 0x07 && blk[8] == 0x80, "access bytes are readable");
    }

    /* sector enforcement */
    CHECK(rd_read(&rd, 4, blk, &out) == false && out.len == 1 && out.nbits == 4,
          "READ outside the authenticated sector is NACKed");
    recv_dec(&rd, &out);
    CHECK(out.bytes[0] == M1CE_NACK, "NACK nibble decrypts to 0x0");
}

static void test_value_blocks(void)
{
    m1ce_card_t card;
    reader_t rd;
    m1ce_frame_t out;
    uint8_t uid[4] = { 0x11, 0x22, 0x33, 0x44 };
    uint8_t vblk[16], blk[16];
    uint32_t value = 0;
    uint8_t addr = 0;

    card_setup(&card, M1CE_TYPE_1K, uid, 4);
    reader_setup(&rd, &card);
    rd_reqa(&rd, M1CE_CMD_REQA, &out);
    rd_select_level(&rd, M1CE_CMD_CL1, NULL, &out);
    CHECK(rd_auth(&rd, 2, 0, KEY_FF, false, &out), "auth block 2");

    m1ce_val_bl_build(vblk, 100, 2);
    CHECK(rd_write(&rd, 2, vblk, &out), "write a value block (100, addr 2)");
    CHECK(rd_read(&rd, 2, blk, &out) && m1ce_val_bl_parse(blk, &value, &addr) &&
          value == 100 && addr == 2, "value block round trip");

    CHECK(rd_value(&rd, M1CE_CMD_INCREMENT, 2, 5, &out) == 1, "INCREMENT by 5 (no answer frame)");
    CHECK(rd_transfer(&rd, 2, &out), "TRANSFER to block 2");
    CHECK(rd_read(&rd, 2, blk, &out) && m1ce_val_bl_parse(blk, &value, &addr) && value == 105,
          "value is now 105");

    CHECK(rd_value(&rd, M1CE_CMD_DECREMENT, 2, 5, &out) == 1, "DECREMENT by 5");
    CHECK(rd_transfer(&rd, 2, &out), "TRANSFER to block 2");
    CHECK(rd_read(&rd, 2, blk, &out) && m1ce_val_bl_parse(blk, &value, &addr) && value == 100,
          "value is back to 100");

    CHECK(rd_value(&rd, M1CE_CMD_RESTORE, 2, 0, &out) == 1, "RESTORE");
    CHECK(rd_transfer(&rd, 2, &out), "TRANSFER after RESTORE");
    CHECK(rd_read(&rd, 2, blk, &out) && m1ce_val_bl_parse(blk, &value, &addr) && value == 100,
          "RESTORE keeps the value");

    /* increment without transfer must not touch the block */
    CHECK(rd_value(&rd, M1CE_CMD_INCREMENT, 2, 7, &out) == 1, "INCREMENT without TRANSFER");
    CHECK(rd_read(&rd, 2, blk, &out) && m1ce_val_bl_parse(blk, &value, &addr) && value == 100,
          "block unchanged until TRANSFER");
}

static void test_access_bits(void)
{
    m1ce_card_t card;
    reader_t rd;
    m1ce_frame_t out;
    uint8_t uid[4] = { 0x0A, 0x0B, 0x0C, 0x0D };
    uint8_t trailer[16], blk[16];
    const uint8_t ac_locked[4] = { 7, 7, 7, 1 };   /* data blocks locked, trailer AC=1 */

    card_setup(&card, M1CE_TYPE_1K, uid, 4);
    reader_setup(&rd, &card);
    rd_reqa(&rd, M1CE_CMD_REQA, &out);
    rd_select_level(&rd, M1CE_CMD_CL1, NULL, &out);

    CHECK(rd_auth(&rd, 8, 0, KEY_FF, false, &out), "auth sector 2 block 8");

    memset(trailer, 0xFF, sizeof(trailer));
    ac_build(trailer, ac_locked);
    CHECK(rd_write(&rd, 11, trailer, &out), "write trailer with data AC=7");

    CHECK(m1ce_access_allowed(&card, 8, 0, M1CE_AC_DATA_READ) == false,
          "AC=7 forbids data read with key A");
    CHECK(m1ce_access_allowed(&card, 8, 1, M1CE_AC_DATA_READ) == false,
          "AC=7 forbids data read with key B");
    CHECK(m1ce_access_allowed(&card, 11, 0, M1CE_AC_AC_WRITE) == true,
          "trailer AC=1 allows AC write with key A");

    CHECK(rd_read(&rd, 8, blk, &out), "READ locked block answers");
    {
        uint8_t zero[16];
        memset(zero, 0, sizeof(zero));
        CHECK(memcmp(blk, zero, 16) == 0, "locked block returns zeros");
    }

    {
        uint8_t payload[16];
        memset(payload, 0x5A, sizeof(payload));
        CHECK(rd_write(&rd, 8, payload, &out) == false, "WRITE to a locked block is refused");
    }

    /* the new trailer must survive a fresh auth with the same key A */
    rd_halt(&rd, &out);
    rd_reqa(&rd, M1CE_CMD_WUPA, &out);
    rd_select_level(&rd, M1CE_CMD_CL1, NULL, &out);
    CHECK(rd_auth(&rd, 8, 0, KEY_FF, false, &out), "re-auth sector 2 after the trailer write");
    CHECK(rd_read(&rd, 11, blk, &out) && blk[7] == trailer[7] && blk[8] == trailer[8],
          "new access bytes are stored");
}

static void test_halt(void)
{
    m1ce_card_t card;
    reader_t rd;
    m1ce_frame_t out;
    uint8_t uid[4] = { 0x21, 0x22, 0x23, 0x24 };

    card_setup(&card, M1CE_TYPE_1K, uid, 4);
    reader_setup(&rd, &card);
    rd_reqa(&rd, M1CE_CMD_REQA, &out);
    rd_select_level(&rd, M1CE_CMD_CL1, NULL, &out);
    CHECK(rd_auth(&rd, 1, 0, KEY_FF, false, &out), "auth before HALT");

    rd_halt(&rd, &out);
    CHECK(card.state == M1CE_STATE_HALTED, "HALT moves the card to HALTED");
    CHECK(!rd_reqa(&rd, M1CE_CMD_REQA, &out), "REQA is ignored while halted");
    CHECK(rd_reqa(&rd, M1CE_CMD_WUPA, &out), "WUPA wakes the card");
}

static void test_nested_auth(void)
{
    m1ce_card_t card;
    reader_t rd;
    m1ce_frame_t out;
    uint8_t uid[4] = { 0x31, 0x32, 0x33, 0x34 };
    uint8_t blk[16];
    uint8_t key2[6] = { 0xA0, 0xA1, 0xA2, 0xA3, 0xA4, 0xA5 };

    card_setup(&card, M1CE_TYPE_1K, uid, 4);
    reader_setup(&rd, &card);
    m1ce_card_set_key(&card, 1, 0, key2);

    rd_reqa(&rd, M1CE_CMD_REQA, &out);
    rd_select_level(&rd, M1CE_CMD_CL1, NULL, &out);
    CHECK(rd_auth(&rd, 1, 0, KEY_FF, false, &out), "first auth on sector 0");
    CHECK(rd_auth(&rd, 4, 0, key2, true, &out), "nested auth on sector 1");
    CHECK(card.auth_sector == 1, "card tracks the new sector after nested auth");
    CHECK(rd_read(&rd, 4, blk, &out), "READ inside the new sector");
}

static void test_cascade_uid7(void)
{
    m1ce_card_t card;
    reader_t rd;
    m1ce_frame_t out;
    uint8_t uid[7] = { 0x04, 0x11, 0x22, 0x33, 0x44, 0x55, 0x66 };
    uint8_t sak = 0;

    card_setup(&card, M1CE_TYPE_1K, uid, 7);
    reader_setup(&rd, &card);

    CHECK(rd_reqa(&rd, M1CE_CMD_REQA, &out), "REQA with a 7 byte UID");
    send_plain(&rd, (const uint8_t[]){ M1CE_CMD_CL1, 0x20 }, 2, &out);
    CHECK(out.len == 5 && out.bytes[0] == 0x88,
          "CL1 answers with the cascade tag 0x88");
    CHECK(rd_select_level(&rd, M1CE_CMD_CL1, &sak, &out) && sak == 0x04,
          "SELECT CL1 -> SAK 0x04 (cascade)");
    CHECK(rd_select_level(&rd, M1CE_CMD_CL2, &sak, &out) && sak == 0x08,
          "SELECT CL2 -> SAK 0x08 (final)");
    CHECK(rd_auth(&rd, 1, 0, KEY_FF, false, &out), "auth after the cascade");
}

static void test_4k_geometry(void)
{
    m1ce_card_t card;
    reader_t rd;
    m1ce_frame_t out;
    uint8_t uid[4] = { 0x41, 0x42, 0x43, 0x44 };
    uint8_t blk[16], want[16];

    card_setup(&card, M1CE_TYPE_4K, uid, 4);
    reader_setup(&rd, &card);

    CHECK(m1ce_sector_of(128) == 32 && m1ce_trailer_of(128) == 143 &&
          m1ce_first_block_of_sector(32) == 128, "4K sector 32 geometry");
    CHECK(m1ce_sector_count(&card) == 40, "4K has 40 sectors");

    rd_reqa(&rd, M1CE_CMD_REQA, &out);
    rd_select_level(&rd, M1CE_CMD_CL1, NULL, &out);
    CHECK(rd_auth(&rd, 128, 0, KEY_FF, false, &out), "auth block 128 (sector 32)");
    for (int i = 0; i < 16; i++)
        want[i] = (uint8_t)(0xC0 + i);
    CHECK(rd_write(&rd, 128, want, &out), "WRITE block 128");
    CHECK(rd_read(&rd, 128, blk, &out) && memcmp(blk, want, 16) == 0, "READ block 128 matches");
    CHECK(rd_read(&rd, 143, blk, &out), "READ 4K trailer block 143");
}

static void test_error_paths(void)
{
    m1ce_card_t card;
    reader_t rd;
    m1ce_frame_t out;
    m1ce_frame_t in;
    uint8_t uid[4] = { 0x51, 0x52, 0x53, 0x54 };
    uint8_t cmd[4] = { M1CE_CMD_AUTH_KEYA, 1, 0, 0 };
    uint32_t crc_err_before, par_err_before;

    card_setup(&card, M1CE_TYPE_1K, uid, 4);
    reader_setup(&rd, &card);
    rd_reqa(&rd, M1CE_CMD_REQA, &out);
    rd_select_level(&rd, M1CE_CMD_CL1, NULL, &out);

    /* bad CRC on the auth command */
    crc_err_before = card.stat_crc_err;
    m1ce_crc_a_append(cmd, 2);
    cmd[3] ^= 0xFF;
    send_plain(&rd, cmd, 4, &out);
    CHECK(out.len == 0, "auth command with a bad CRC gets no answer");
    CHECK(card.stat_crc_err == crc_err_before + 1, "bad CRC is counted");

    /* bad parity on a plain frame */
    par_err_before = card.stat_parity_err;
    {
        uint8_t good[2] = { M1CE_CMD_CL1, 0x20 };
        m1ce_frame_set(&in, good, 2);
        m1ce_parity_plain(in.bytes, 2, in.par);
        in.par[0] ^= 0x80;
        in.has_par = true;
        xfer(&rd, &in, &out);
    }
    CHECK(out.len == 0, "frame with a bad parity bit is dropped (strict_parity)");
    CHECK(card.stat_parity_err == par_err_before + 1, "parity error is counted");

    /* unknown command in the READY state */
    send_plain(&rd, (const uint8_t[]){ 0x1A, 0x00, 0x00, 0x00 }, 4, &out);
    CHECK(out.len == 0, "unknown command gets no answer");
}

static void test_mfd_roundtrip(void)
{
    m1ce_card_t a, b;
    uint8_t uid[4] = { 0x61, 0x62, 0x63, 0x64 };
    const char *path = "m1ce_selftest_tmp.mfd";

    card_setup(&a, M1CE_TYPE_1K, uid, 4);
    for (int i = 0; i < 16; i++)
        a.mem[16 + i] = (uint8_t)(i * 7);

    CHECK(m1ce_card_save_mfd(&a, path), "save a 1K dump");
    card_setup(&b, M1CE_TYPE_1K, uid, 4);
    CHECK(m1ce_card_load_mfd(&b, path), "load the dump back");
    CHECK(memcmp(a.mem, b.mem, sizeof(a.mem)) == 0, "dump round trip is byte identical");
    remove(path);
}

int main(void)
{
    struct { const char *name; void (*fn)(void); } tests[] = {
        { "iso14443a anticollision", test_iso14443a },
        { "auth / read / write",    test_auth_read_write },
        { "value blocks",           test_value_blocks },
        { "access bits",            test_access_bits },
        { "halt",                   test_halt },
        { "nested auth",            test_nested_auth },
        { "7 byte UID cascade",     test_cascade_uid7 },
        { "4K geometry",            test_4k_geometry },
        { "error paths",            test_error_paths },
        { "mfd round trip",         test_mfd_roundtrip },
    };

    for (size_t i = 0; i < sizeof(tests) / sizeof(tests[0]); i++) {
        printf("\n== %s ==\n", tests[i].name);
        tests[i].fn();
    }

    printf("\n%d passed, %d failed\n", g_pass, g_fail);
    return g_fail ? 1 : 0;
}
