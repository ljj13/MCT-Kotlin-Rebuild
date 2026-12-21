#include "m1ce_card.h"

#include <string.h>
#include <stdio.h>
#include <stdlib.h>
#include <time.h>

#if defined(__unix__) || defined(__APPLE__) || defined(__ANDROID__)
#include <fcntl.h>
#include <unistd.h>
#define M1CE_HAVE_URANDOM 1
#endif

/* ------------------------------------------------------------------ utils */

static uint32_t be32(const uint8_t *p)
{
    return ((uint32_t)p[0] << 24) | ((uint32_t)p[1] << 16) | ((uint32_t)p[2] << 8) | (uint32_t)p[3];
}

static void put_be32(uint8_t *p, uint32_t v)
{
    p[0] = (uint8_t)(v >> 24);
    p[1] = (uint8_t)(v >> 16);
    p[2] = (uint8_t)(v >> 8);
    p[3] = (uint8_t)(v);
}

static uint32_t le32(const uint8_t *p)
{
    return (uint32_t)p[0] | ((uint32_t)p[1] << 8) | ((uint32_t)p[2] << 16) | ((uint32_t)p[3] << 24);
}

static uint8_t bcc4(const uint8_t *p)
{
    return (uint8_t)(p[0] ^ p[1] ^ p[2] ^ p[3]);
}

static uint16_t blocks_for_type(m1ce_type_t t)
{
    switch (t) {
    case M1CE_TYPE_MINI: return 20;
    case M1CE_TYPE_1K:   return 64;
    case M1CE_TYPE_2K:   return 128;
    default:             return 256;
    }
}

uint32_t m1ce_default_rand(void *ctx)
{
    (void)ctx;
#ifdef M1CE_HAVE_URANDOM
    {
        static int fd = -1;
        uint32_t v = 0;
        if (fd < 0)
            fd = open("/dev/urandom", O_RDONLY);
        if (fd >= 0 && read(fd, &v, sizeof(v)) == (ssize_t)sizeof(v))
            return v;
    }
#endif
    {
        static uint32_t x = 0;
        if (x == 0)
            x = (uint32_t)time(NULL) ^ 0x9E3779B9u;
        x ^= x << 13;
        x ^= x >> 17;
        x ^= x << 5;
        return x;
    }
}

/* ------------------------------------------------------------- geometry */

uint8_t m1ce_sector_of(uint8_t block)
{
    if (block < 128)
        return (uint8_t)(block >> 2);
    return (uint8_t)(32 + ((block - 128) >> 4));
}

uint8_t m1ce_trailer_of(uint8_t block)
{
    return (block <= 0x7F) ? (uint8_t)(block | 0x03) : (uint8_t)(block | 0x0F);
}

bool m1ce_is_trailer(uint8_t block)
{
    return block == m1ce_trailer_of(block);
}

uint8_t m1ce_first_block_of_sector(uint8_t sector)
{
    return (sector < 32) ? (uint8_t)(sector * 4)
                         : (uint8_t)(128 + (sector - 32) * 16);
}

uint8_t m1ce_sector_count(const m1ce_card_t *c)
{
    switch (c->type) {
    case M1CE_TYPE_MINI: return 5;
    case M1CE_TYPE_1K:   return 16;
    case M1CE_TYPE_2K:   return 32;
    default:             return 40;
    }
}

/* --------------------------------------------------------- access bits */

bool m1ce_access_allowed(const m1ce_card_t *c, uint8_t block, uint8_t keytype, m1ce_action_t action)
{
    const uint8_t *t = c->mem + (size_t)m1ce_trailer_of(block) * M1CE_BLOCK_SIZE;
    const bool key_a = (keytype == 0);

    if (m1ce_is_trailer(block)) {
        const uint8_t ac = (uint8_t)(((t[7] >> 5) & 0x04) | ((t[8] >> 2) & 0x02) | ((t[8] >> 7) & 0x01));
        switch (action) {
        case M1CE_AC_KEYA_READ:
            return false;                                  /* key A is never readable */
        case M1CE_AC_KEYA_WRITE:
        case M1CE_AC_KEYB_WRITE:
            return (key_a && (ac == 0x00 || ac == 0x01)) ||
                   (!key_a && (ac == 0x04 || ac == 0x03));
        case M1CE_AC_KEYB_READ:
            return key_a && (ac == 0x00 || ac == 0x02 || ac == 0x01);
        case M1CE_AC_AC_READ:
            return key_a || (!key_a && !(ac == 0x00 || ac == 0x02 || ac == 0x01));
        case M1CE_AC_AC_WRITE:
            return (key_a && ac == 0x01) || (!key_a && (ac == 0x03 || ac == 0x05));
        default:
            return false;
        }
    }

    {
        const uint8_t idx = (block <= 0x7F) ? (uint8_t)(block & 0x03)
                                            : (uint8_t)((block & 0x0F) / 5);
        uint8_t ac;
        switch (idx) {
        case 0:
            ac = (uint8_t)(((t[7] >> 2) & 0x04) | ((t[8] << 1) & 0x02) | ((t[8] >> 4) & 0x01));
            break;
        case 1:
            ac = (uint8_t)(((t[7] >> 3) & 0x04) | ((t[8] >> 0) & 0x02) | ((t[8] >> 5) & 0x01));
            break;
        case 2:
            ac = (uint8_t)(((t[7] >> 4) & 0x04) | ((t[8] >> 1) & 0x02) | ((t[8] >> 6) & 0x01));
            break;
        default:
            return false;
        }

        switch (action) {
        case M1CE_AC_DATA_READ:
            return (key_a && !(ac == 0x03 || ac == 0x05 || ac == 0x07)) ||
                   (!key_a && ac != 0x07);
        case M1CE_AC_DATA_WRITE:
            return (key_a && ac == 0x00) ||
                   (!key_a && (ac == 0x00 || ac == 0x04 || ac == 0x06 || ac == 0x03));
        case M1CE_AC_DATA_INC:
            return (key_a && ac == 0x00) || (!key_a && (ac == 0x00 || ac == 0x06));
        case M1CE_AC_DATA_DEC_TRANS_REST:
            return (ac == 0x00 || ac == 0x06 || ac == 0x01);
        default:
            return false;
        }
    }
}

/* --------------------------------------------------------- value blocks */

bool m1ce_val_bl_parse(const uint8_t *b, uint32_t *value, uint8_t *addr)
{
    const uint32_t v  = le32(b);
    const uint32_t vn = le32(b + 4);
    const uint32_t v2 = le32(b + 8);

    if ((v ^ vn) != 0xFFFFFFFFu || v != v2)
        return false;
    if (b[12] != b[14] || b[13] != (uint8_t)~b[12] || b[15] != (uint8_t)~b[12])
        return false;
    if (value)
        *value = v;
    if (addr)
        *addr = b[12];
    return true;
}

void m1ce_val_bl_build(uint8_t *b, uint32_t value, uint8_t addr)
{
    b[0] = (uint8_t)(value);
    b[1] = (uint8_t)(value >> 8);
    b[2] = (uint8_t)(value >> 16);
    b[3] = (uint8_t)(value >> 24);
    b[4] = (uint8_t)~b[0];
    b[5] = (uint8_t)~b[1];
    b[6] = (uint8_t)~b[2];
    b[7] = (uint8_t)~b[3];
    b[8]  = b[0];
    b[9]  = b[1];
    b[10] = b[2];
    b[11] = b[3];
    b[12] = addr;
    b[13] = (uint8_t)~addr;
    b[14] = addr;
    b[15] = (uint8_t)~addr;
}

/* ------------------------------------------------------------- lifecycle */

static void build_cascade(m1ce_card_t *c)
{
    const uint8_t *u = c->uid;

    memset(c->cl_uid, 0, sizeof(c->cl_uid));
    if (c->uid_len == 4) {
        memcpy(c->cl_uid[0], u, 4);
        c->cl_uid[0][4] = bcc4(c->cl_uid[0]);
        c->cl_levels = 1;
    } else if (c->uid_len == 7) {
        c->cl_uid[0][0] = 0x88;
        memcpy(&c->cl_uid[0][1], u, 3);
        c->cl_uid[0][4] = bcc4(c->cl_uid[0]);
        memcpy(c->cl_uid[1], u + 3, 4);
        c->cl_uid[1][4] = bcc4(c->cl_uid[1]);
        c->cl_levels = 2;
    } else {
        c->cl_uid[0][0] = 0x88;
        memcpy(&c->cl_uid[0][1], u, 3);
        c->cl_uid[0][4] = bcc4(c->cl_uid[0]);
        c->cl_uid[1][0] = 0x88;
        memcpy(&c->cl_uid[1][1], u + 3, 3);
        c->cl_uid[1][4] = bcc4(c->cl_uid[1]);
        memcpy(c->cl_uid[2], u + 6, 4);
        c->cl_uid[2][4] = bcc4(c->cl_uid[2]);
        c->cl_levels = 3;
    }
    c->cl_level = 0;
}

void m1ce_card_format_defaults(m1ce_card_t *c)
{
    uint8_t sectors;

    memset(c->mem, 0, sizeof(c->mem));

    /* manufacturer block: UID | BCC | SAK | ATQA | vendor data */
    if (c->uid_len == 4) {
        memcpy(c->mem, c->uid, 4);
        c->mem[4] = bcc4(c->uid);
    } else {
        c->mem[0] = 0x88;
        memcpy(c->mem + 1, c->uid, 3);
        c->mem[4] = bcc4(c->mem);
    }
    c->mem[5] = c->sak;
    c->mem[6] = c->atqa[0];
    c->mem[7] = c->atqa[1];

    sectors = m1ce_sector_count(c);
    for (uint8_t s = 0; s < sectors; s++) {
        uint8_t *p = c->mem + (size_t)m1ce_trailer_of(m1ce_first_block_of_sector(s)) * M1CE_BLOCK_SIZE;
        memset(p, 0xFF, 6);                 /* key A */
        p[6] = 0xFF;                        /* transport access bits */
        p[7] = 0x07;
        p[8] = 0x80;
        p[9] = 0x69;
        memset(p + 10, 0xFF, 6);            /* key B */
    }
}

void m1ce_card_init(m1ce_card_t *c, m1ce_type_t type, const uint8_t *uid, uint8_t uid_len)
{
    memset(c, 0, sizeof(*c));
    c->type = type;
    c->num_blocks = blocks_for_type(type);
    if (uid_len > 10)
        uid_len = 10;
    memcpy(c->uid, uid, uid_len);
    c->uid_len = uid_len;

    switch (type) {
    case M1CE_TYPE_MINI: c->atqa[0] = 0x04; c->atqa[1] = 0x00; c->sak = 0x09; break;
    case M1CE_TYPE_1K:   c->atqa[0] = 0x04; c->atqa[1] = 0x00; c->sak = 0x08; break;
    case M1CE_TYPE_2K:   c->atqa[0] = 0x04; c->atqa[1] = 0x00; c->sak = 0x08; break;
    default:             c->atqa[0] = 0x02; c->atqa[1] = 0x00; c->sak = 0x18; break;
    }

    c->cuid = be32(c->uid + uid_len - 4);
    c->harden_nonce = true;
    c->enforce_sector = true;
    c->rand_fn = m1ce_default_rand;
    c->rand_ctx = NULL;
    c->prng = 0x12345678u;
    c->auth_sector = 0xFF;

    build_cascade(c);
    m1ce_card_format_defaults(c);
    c->state = M1CE_STATE_IDLE;
}

void m1ce_card_reset_session(m1ce_card_t *c)
{
    crypto1_deinit(&c->cs);
    c->encrypted = false;
    c->nested = false;
    c->auth_sector = 0xFF;
    c->auth_keytype = 0;
    c->pending_key = 0;
    c->nt = 0;
    c->intreg_valid = false;
    c->state = c->selected ? M1CE_STATE_READY : M1CE_STATE_IDLE;
}

void m1ce_card_set_rng(m1ce_card_t *c, m1ce_rand_fn fn, void *ctx)
{
    c->rand_fn = fn;
    c->rand_ctx = ctx;
}

void m1ce_card_set_ident(m1ce_card_t *c, const uint8_t atqa[2], uint8_t sak)
{
    c->atqa[0] = atqa[0];
    c->atqa[1] = atqa[1];
    c->sak = sak;
}

/* ------------------------------------------------------------ memory I/O */

bool m1ce_card_load_mfd(m1ce_card_t *c, const char *path)
{
    const size_t want = (size_t)c->num_blocks * M1CE_BLOCK_SIZE;
    FILE *f = fopen(path, "rb");
    size_t got;

    if (!f)
        return false;
    got = fread(c->mem, 1, want, f);
    fclose(f);
    if (got != want)
        return false;
    /* keep the identity in sync with the dump */
    if (c->uid_len == 4) {
        memcpy(c->uid, c->mem, 4);
        c->cuid = be32(c->uid);
        c->sak = c->mem[5];
        c->atqa[0] = c->mem[6];
        c->atqa[1] = c->mem[7];
        build_cascade(c);
    }
    return true;
}

bool m1ce_card_save_mfd(const m1ce_card_t *c, const char *path)
{
    const size_t want = (size_t)c->num_blocks * M1CE_BLOCK_SIZE;
    FILE *f = fopen(path, "wb");
    size_t put;

    if (!f)
        return false;
    put = fwrite(c->mem, 1, want, f);
    fclose(f);
    return put == want;
}

bool m1ce_card_set_key(m1ce_card_t *c, uint8_t sector, uint8_t keytype, const uint8_t key[6])
{
    uint8_t *p;

    if (sector >= m1ce_sector_count(c))
        return false;
    p = c->mem + (size_t)m1ce_trailer_of(m1ce_first_block_of_sector(sector)) * M1CE_BLOCK_SIZE;
    memcpy(p + (keytype ? 10 : 0), key, 6);
    return true;
}

bool m1ce_card_get_key(const m1ce_card_t *c, uint8_t sector, uint8_t keytype, uint8_t key[6])
{
    const uint8_t *p;

    if (sector >= m1ce_sector_count(c))
        return false;
    p = c->mem + (size_t)m1ce_trailer_of(m1ce_first_block_of_sector(sector)) * M1CE_BLOCK_SIZE;
    memcpy(key, p + (keytype ? 10 : 0), 6);
    return true;
}

/* ---------------------------------------------------------------- frames */

void m1ce_frame_clear(m1ce_frame_t *f)
{
    memset(f, 0, sizeof(*f));
}

void m1ce_frame_set(m1ce_frame_t *f, const uint8_t *bytes, uint8_t len)
{
    m1ce_frame_clear(f);
    if (len > M1CE_MAX_FRAME)
        len = M1CE_MAX_FRAME;
    memcpy(f->bytes, bytes, len);
    f->len = len;
    f->nbits = 0;
}

void m1ce_frame_set_bits(m1ce_frame_t *f, uint8_t bits, uint8_t nbits)
{
    m1ce_frame_clear(f);
    f->bytes[0] = bits;
    f->len = 1;
    f->nbits = nbits;
}

static void resp_plain(m1ce_frame_t *out, const uint8_t *data, uint8_t len)
{
    memcpy(out->bytes, data, len);
    out->len = len;
    out->nbits = 0;
    m1ce_parity_plain(out->bytes, len, out->par);
    out->has_par = true;
}

static void resp_crypt(m1ce_card_t *c, m1ce_frame_t *out, const uint8_t *data, uint8_t len)
{
    memcpy(out->bytes, data, len);
    out->len = len;
    out->nbits = 0;
    m1ce_crypt(&c->cs, out->bytes, len, out->par);
    out->has_par = true;
}

static void resp_nibble(m1ce_card_t *c, m1ce_frame_t *out, uint8_t nib, bool encrypted)
{
    out->bytes[0] = encrypted ? m1ce_crypt4bit(&c->cs, nib) : nib;
    out->len = 1;
    out->nbits = 4;
    out->has_par = false;
}

static uint32_t next_nonce(m1ce_card_t *c)
{
    uint32_t nt;

    if (c->weak_prng) {
        c->prng = m1ce_nonce_weak(c->prng);
        return c->prng;
    }
    nt = c->rand_fn ? c->rand_fn(c->rand_ctx) : m1ce_default_rand(NULL);
    if (c->harden_nonce) {
        for (int i = 0; i < 64 && validate_prng_nonce(nt); i++)
            nt = c->rand_fn ? c->rand_fn(c->rand_ctx) : m1ce_default_rand(NULL);
    }
    return nt;
}

/* ---------------------------------------------------------- anticollision */

static bool handle_anticoll(m1ce_card_t *c, const m1ce_frame_t *in, m1ce_frame_t *out)
{
    const uint8_t cmd = in->bytes[0];
    const uint8_t level = (cmd == M1CE_CMD_CL1) ? 0 : (cmd == M1CE_CMD_CL2) ? 1 : 2;
    const uint8_t *cl;
    uint8_t nvb, known;

    if (level >= c->cl_levels || in->len < 2)
        return false;
    cl = c->cl_uid[level];
    nvb = in->bytes[1];

    if (nvb == 0x70) {                       /* SELECT */
        uint8_t rsp[3];
        uint8_t sak;

        if (in->len < 9)
            return false;
        if (!m1ce_crc_a_ok(in->bytes, 9)) {
            c->stat_crc_err++;
            return false;
        }
        for (uint8_t i = 0; i < 5; i++)
            if (in->bytes[2 + i] != cl[i])
                return false;

        sak = (level + 1 < c->cl_levels) ? 0x04 : c->sak;
        rsp[0] = sak;
        m1ce_crc_a_append(rsp, 1);
        resp_plain(out, rsp, 3);

        if (level + 1 < c->cl_levels) {
            c->cl_level = (uint8_t)(level + 1);
        } else {
            c->selected = true;
            c->state = M1CE_STATE_READY;
        }
        return true;
    }

    if ((nvb >> 4) < 2)
        return false;
    if ((nvb & 0x0F) != 0)                   /* bit level collision not emulated */
        return false;

    known = (uint8_t)((nvb >> 4) - 2);       /* UID bytes the reader already has */
    if (known > 4)
        return false;
    for (uint8_t i = 0; i < known; i++)
        if (in->bytes[2 + i] != cl[i])
            return false;

    {
        const uint8_t n = (uint8_t)(5 - known);
        uint8_t rsp[5];
        memcpy(rsp, cl + known, n);
        resp_plain(out, rsp, n);
    }
    return true;
}

/* -------------------------------------------------------------- auth */

static bool handle_ready(m1ce_card_t *c, const m1ce_frame_t *in, m1ce_frame_t *out)
{
    const uint8_t cmd = in->bytes[0];
    uint8_t block, sector, keytype, key[6], nt_bytes[4];

    if (!c->selected)
        return false;
    if (cmd != M1CE_CMD_AUTH_KEYA && cmd != M1CE_CMD_AUTH_KEYB)
        return false;
    if (in->len != 4)
        return false;
    if (!m1ce_crc_a_ok(in->bytes, 4)) {
        c->stat_crc_err++;
        return false;
    }

    block = in->bytes[1];
    if (block >= c->num_blocks)
        return false;

    sector  = m1ce_sector_of(block);
    keytype = (cmd == M1CE_CMD_AUTH_KEYB) ? 1 : 0;
    if (!m1ce_card_get_key(c, sector, keytype, key))
        return false;

    c->pending_key = 0;
    for (int i = 0; i < 6; i++)
        c->pending_key = (c->pending_key << 8) | key[i];

    c->auth_sector = sector;
    c->auth_keytype = keytype;
    c->nested = false;
    c->nt = next_nonce(c);

    put_be32(nt_bytes, c->nt);
    resp_plain(out, nt_bytes, 4);
    c->state = M1CE_STATE_AUTH0;
    return true;
}

static bool handle_auth1(m1ce_card_t *c, const m1ce_frame_t *in, m1ce_frame_t *out)
{
    uint32_t nr, ar, card_rr, expect, at;
    uint8_t rsp[4];

    if (in->len != 8) {
        m1ce_card_reset_session(c);
        return false;
    }

    if (!c->nested) {
        crypto1_init(&c->cs, c->pending_key);
        crypto1_word(&c->cs, c->cuid ^ c->nt, 0);
    }

    nr = be32(in->bytes);
    ar = be32(in->bytes + 4);

    crypto1_word(&c->cs, nr, 1);                 /* feed plaintext nr, drop keystream */
    card_rr = ar ^ crypto1_word(&c->cs, 0, 0);   /* ar is pure keystream */
    expect  = prng_successor(c->nt, 64);

    if (card_rr != expect) {
        c->stat_auth_fail++;
        m1ce_card_reset_session(c);
        return false;
    }

    at = prng_successor(expect, 32);
    put_be32(rsp, at);
    resp_crypt(c, out, rsp, 4);

    c->encrypted = true;
    c->state = M1CE_STATE_WORK;
    c->stat_auth_ok++;
    return true;
}

static bool handle_nested_auth(m1ce_card_t *c, uint8_t block, uint8_t cmd, m1ce_frame_t *out)
{
    const uint8_t sector = m1ce_sector_of(block);
    const uint8_t keytype = (cmd == M1CE_CMD_AUTH_KEYB) ? 1 : 0;
    uint8_t key[6];
    uint64_t k = 0;
    uint32_t nt, feed;
    uint8_t plain[4], enc[4], par = 0;

    if (block >= c->num_blocks)
        return false;
    if (!m1ce_card_get_key(c, sector, keytype, key))
        return false;
    for (int i = 0; i < 6; i++)
        k = (k << 8) | key[i];

    nt = next_nonce(c);
    feed = c->cuid ^ nt;
    put_be32(plain, nt);

    crypto1_init(&c->cs, k);
    for (int i = 0; i < 4; i++) {
        const uint8_t fb = (uint8_t)((feed >> (24 - 8 * i)) & 0xFF);
        const uint8_t ks = crypto1_byte(&c->cs, fb, 0);
        enc[i] = (uint8_t)(plain[i] ^ ks);
        par |= (uint8_t)(((filter(c->cs.odd) ^ m1ce_odd_parity8(plain[i])) & 1) << (7 - i));
    }

    memcpy(out->bytes, enc, 4);
    out->len = 4;
    out->nbits = 0;
    out->par[0] = par;
    out->has_par = true;

    c->nt = nt;
    c->nested = true;
    c->auth_sector = sector;
    c->auth_keytype = keytype;
    c->pending_key = k;
    c->encrypted = false;
    c->state = M1CE_STATE_AUTH0;
    return true;
}

/* --------------------------------------------------------- data phase */

static void build_read_response(const m1ce_card_t *c, uint8_t block, uint8_t *rsp)
{
    memcpy(rsp, c->mem + (size_t)block * M1CE_BLOCK_SIZE, M1CE_BLOCK_SIZE);

    if (m1ce_is_trailer(block)) {
        if (!m1ce_access_allowed(c, block, c->auth_keytype, M1CE_AC_KEYA_READ))
            memset(rsp, 0x00, 6);
        if (!m1ce_access_allowed(c, block, c->auth_keytype, M1CE_AC_KEYB_READ))
            memset(rsp + 10, 0x00, 6);
        if (!m1ce_access_allowed(c, block, c->auth_keytype, M1CE_AC_AC_READ))
            memset(rsp + 6, 0x00, 4);
    } else {
        if (!m1ce_access_allowed(c, block, c->auth_keytype, M1CE_AC_DATA_READ))
            memset(rsp, 0x00, M1CE_BLOCK_SIZE);
    }
    m1ce_crc_a_append(rsp, M1CE_BLOCK_SIZE);
}

static bool handle_work(m1ce_card_t *c, const m1ce_frame_t *in, m1ce_frame_t *out)
{
    uint8_t buf[M1CE_MAX_FRAME];
    uint8_t cmd;

    if (in->len > M1CE_MAX_FRAME || in->len < 2) {
        m1ce_card_reset_session(c);
        return false;
    }
    memcpy(buf, in->bytes, in->len);
    if (in->has_par) {
        if (!m1ce_crypt_check(&c->cs, buf, in->len, in->par)) {
            c->stat_parity_err++;
            if (c->strict_parity) {
                m1ce_card_reset_session(c);
                return false;
            }
        }
    } else {
        m1ce_crypt(&c->cs, buf, in->len, NULL);  /* decrypt == encrypt (feed-0) */
    }

    cmd = buf[0];
    if (in->len == 4 && !m1ce_crc_a_ok(buf, 4)) {
        c->stat_crc_err++;
        m1ce_card_reset_session(c);
        return false;
    }

    if (in->len == 4) {
        const uint8_t block = buf[1];
        const bool block_ok = (block < c->num_blocks) &&
                              (!c->enforce_sector || m1ce_sector_of(block) == c->auth_sector);

        switch (cmd) {
        case M1CE_CMD_READ: {
            uint8_t rsp[M1CE_BLOCK_SIZE + 2];
            if (!block_ok) {
                c->stat_nacks++;
                resp_nibble(c, out, M1CE_NACK, true);
                return true;
            }
            build_read_response(c, block, rsp);
            resp_crypt(c, out, rsp, sizeof(rsp));
            c->stat_reads++;
            return true;
        }
        case M1CE_CMD_WRITE:
            if (!block_ok) {
                c->stat_nacks++;
                resp_nibble(c, out, M1CE_NACK, true);
                return true;
            }
            c->pending_block = block;
            c->pending_cmd = cmd;
            c->state = M1CE_STATE_WRITE_DATA;
            resp_nibble(c, out, M1CE_ACK, true);
            return true;

        case M1CE_CMD_INCREMENT:
        case M1CE_CMD_DECREMENT:
        case M1CE_CMD_RESTORE: {
            const m1ce_action_t act = (cmd == M1CE_CMD_INCREMENT)
                                          ? M1CE_AC_DATA_INC
                                          : M1CE_AC_DATA_DEC_TRANS_REST;
            uint32_t v;
            uint8_t a;

            if (!block_ok ||
                !m1ce_val_bl_parse(c->mem + (size_t)block * M1CE_BLOCK_SIZE, &v, &a) ||
                !m1ce_access_allowed(c, block, c->auth_keytype, act)) {
                c->stat_nacks++;
                resp_nibble(c, out, M1CE_NACK, true);
                return true;
            }
            c->pending_block = block;
            c->pending_cmd = cmd;
            c->state = M1CE_STATE_VALUE_DATA;
            resp_nibble(c, out, M1CE_ACK, true);
            return true;
        }
        case M1CE_CMD_TRANSFER:
            if (!block_ok || m1ce_is_trailer(block) || !c->intreg_valid ||
                !m1ce_access_allowed(c, block, c->auth_keytype, M1CE_AC_DATA_DEC_TRANS_REST)) {
                c->stat_nacks++;
                resp_nibble(c, out, M1CE_NACK, true);
                return true;
            }
            m1ce_val_bl_build(c->mem + (size_t)block * M1CE_BLOCK_SIZE, c->intreg, c->intblock);
            c->stat_writes++;
            resp_nibble(c, out, M1CE_ACK, true);
            return true;

        case M1CE_CMD_HALT:
            m1ce_card_reset_session(c);
            c->selected = false;
            c->state = M1CE_STATE_HALTED;
            return false;

        case M1CE_CMD_AUTH_KEYA:
        case M1CE_CMD_AUTH_KEYB:
            if (!handle_nested_auth(c, block, cmd, out)) {
                c->stat_nacks++;
                resp_nibble(c, out, M1CE_NACK, true);
                return true;
            }
            return true;

        default:
            break;
        }
    }

    c->stat_nacks++;
    resp_nibble(c, out, M1CE_NACK, true);
    return true;
}

static bool handle_write_data(m1ce_card_t *c, const m1ce_frame_t *in, m1ce_frame_t *out)
{
    uint8_t buf[M1CE_BLOCK_SIZE + 2];
    const uint8_t block = c->pending_block;
    uint8_t *dst;

    if (in->len != M1CE_BLOCK_SIZE + 2) {
        m1ce_card_reset_session(c);
        return false;
    }
    memcpy(buf, in->bytes, sizeof(buf));
    if (in->has_par) {
        if (!m1ce_crypt_check(&c->cs, buf, sizeof(buf), in->par)) {
            c->stat_parity_err++;
            if (c->strict_parity) {
                m1ce_card_reset_session(c);
                return false;
            }
        }
    } else {
        m1ce_crypt(&c->cs, buf, sizeof(buf), NULL);
    }
    if (!m1ce_crc_a_ok(buf, sizeof(buf))) {
        c->stat_crc_err++;
        m1ce_card_reset_session(c);
        return false;
    }

    dst = c->mem + (size_t)block * M1CE_BLOCK_SIZE;
    if (m1ce_is_trailer(block)) {
        if (!m1ce_access_allowed(c, block, c->auth_keytype, M1CE_AC_KEYA_WRITE))
            memcpy(buf, dst, 6);
        if (!m1ce_access_allowed(c, block, c->auth_keytype, M1CE_AC_KEYB_WRITE))
            memcpy(buf + 10, dst + 10, 6);
        if (!m1ce_access_allowed(c, block, c->auth_keytype, M1CE_AC_AC_WRITE))
            memcpy(buf + 6, dst + 6, 4);
    } else if (!m1ce_access_allowed(c, block, c->auth_keytype, M1CE_AC_DATA_WRITE)) {
        c->stat_nacks++;
        c->state = M1CE_STATE_WORK;
        resp_nibble(c, out, M1CE_NACK, true);
        return true;
    }

    memcpy(dst, buf, M1CE_BLOCK_SIZE);
    c->stat_writes++;
    c->state = M1CE_STATE_WORK;
    resp_nibble(c, out, M1CE_ACK, true);
    return true;
}

static bool handle_value_data(m1ce_card_t *c, const m1ce_frame_t *in, m1ce_frame_t *out)
{
    uint8_t buf[6];
    const uint8_t block = c->pending_block;
    uint32_t operand, v;
    uint8_t a;

    (void)out;
    if (in->len != 6) {
        m1ce_card_reset_session(c);
        return false;
    }
    memcpy(buf, in->bytes, sizeof(buf));
    if (in->has_par) {
        if (!m1ce_crypt_check(&c->cs, buf, sizeof(buf), in->par)) {
            c->stat_parity_err++;
            if (c->strict_parity) {
                m1ce_card_reset_session(c);
                return false;
            }
        }
    } else {
        m1ce_crypt(&c->cs, buf, sizeof(buf), NULL);
    }
    if (!m1ce_crc_a_ok(buf, sizeof(buf))) {
        c->stat_crc_err++;
        m1ce_card_reset_session(c);
        return false;
    }

    operand = le32(buf);
    if (!m1ce_val_bl_parse(c->mem + (size_t)block * M1CE_BLOCK_SIZE, &v, &a)) {
        m1ce_card_reset_session(c);
        return false;
    }

    switch (c->pending_cmd) {
    case M1CE_CMD_INCREMENT: c->intreg = v + operand; break;
    case M1CE_CMD_DECREMENT: c->intreg = v - operand; break;
    default:                 c->intreg = v;           break;   /* RESTORE */
    }
    c->intblock = a;
    c->intreg_valid = true;
    c->state = M1CE_STATE_WORK;
    return false;                                    /* no response frame */
}

/* ------------------------------------------------------------- dispatch */

bool m1ce_card_handle(m1ce_card_t *c, const m1ce_frame_t *in, m1ce_frame_t *out)
{
    uint8_t cmd;

    m1ce_frame_clear(out);
    if (!in || in->len == 0)
        return false;
    c->stat_frames++;

    /* short frames: REQA / WUPA */
    if (in->nbits == 7 ||
        (in->nbits == 0 && in->len == 1 &&
         (in->bytes[0] == M1CE_CMD_REQA || in->bytes[0] == M1CE_CMD_WUPA))) {
        const uint8_t wake = in->bytes[0];

        if (c->state == M1CE_STATE_HALTED && wake != M1CE_CMD_WUPA)
            return false;
        m1ce_card_reset_session(c);
        c->selected = false;
        c->cl_level = 0;
        c->state = M1CE_STATE_IDLE;
        resp_plain(out, c->atqa, 2);
        return true;
    }

    cmd = in->bytes[0];

    if (!c->encrypted && c->state != M1CE_STATE_AUTH0) {
        if (in->has_par && in->nbits == 0) {
            if (!m1ce_parity_check(in->bytes, in->len, in->par)) {
                c->stat_parity_err++;
                if (c->strict_parity)
                    return false;
            }
        }
        if (cmd == M1CE_CMD_CL1 || cmd == M1CE_CMD_CL2 || cmd == M1CE_CMD_CL3)
            return handle_anticoll(c, in, out);
        if (cmd == M1CE_CMD_HALT && in->len == 4 && in->bytes[1] == 0x00 &&
            m1ce_crc_a_ok(in->bytes, 4)) {
            m1ce_card_reset_session(c);
            c->selected = false;
            c->state = M1CE_STATE_HALTED;
            return false;
        }
    }

    switch (c->state) {
    case M1CE_STATE_IDLE:
    case M1CE_STATE_HALTED:
        return false;
    case M1CE_STATE_READY:
        return handle_ready(c, in, out);
    case M1CE_STATE_AUTH0:
        return handle_auth1(c, in, out);
    case M1CE_STATE_WORK:
        return handle_work(c, in, out);
    case M1CE_STATE_WRITE_DATA:
        return handle_write_data(c, in, out);
    case M1CE_STATE_VALUE_DATA:
        return handle_value_data(c, in, out);
    }
    return false;
}
