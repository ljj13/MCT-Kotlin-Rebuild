#include "m1ce_crypto.h"
#include "parity.h"   /* proxmark3 vendor header: oddparity8() */

uint8_t m1ce_odd_parity8(uint8_t v)
{
    return (uint8_t)(oddparity8(v) & 1);
}

static uint16_t crc_a_step(uint16_t crc, uint8_t b)
{
    crc ^= b;
    for (int i = 0; i < 8; i++)
        crc = (crc & 1) ? (uint16_t)((crc >> 1) ^ 0x8408) : (uint16_t)(crc >> 1);
    return crc;
}

uint16_t m1ce_crc_a(const uint8_t *data, size_t len)
{
    uint16_t crc = 0x6363;
    for (size_t i = 0; i < len; i++)
        crc = crc_a_step(crc, data[i]);
    return crc;
}

void m1ce_crc_a_append(uint8_t *buf, size_t len)
{
    uint16_t crc = m1ce_crc_a(buf, len);
    buf[len]     = (uint8_t)(crc & 0xFF);
    buf[len + 1] = (uint8_t)(crc >> 8);
}

bool m1ce_crc_a_ok(const uint8_t *buf, size_t len)
{
    if (len < 2)
        return false;
    uint16_t crc = m1ce_crc_a(buf, len - 2);
    return buf[len - 2] == (uint8_t)(crc & 0xFF) &&
           buf[len - 1] == (uint8_t)(crc >> 8);
}

void m1ce_crypt(struct Crypto1State *s, uint8_t *data, uint16_t len, uint8_t *par)
{
    for (uint16_t i = 0; i < len; i++) {
        uint8_t plain = data[i];
        data[i] = (uint8_t)(crypto1_byte(s, 0x00, 0) ^ plain);
        if (par) {
            if ((i & 0x07) == 0)
                par[i >> 3] = 0;
            par[i >> 3] |= (uint8_t)(((filter(s->odd) ^ oddparity8(plain)) & 0x01) << (7 - (i & 0x07)));
        }
    }
}

bool m1ce_crypt_check(struct Crypto1State *s, uint8_t *data, uint16_t len, const uint8_t *par)
{
    bool ok = true;

    for (uint16_t i = 0; i < len; i++) {
        const uint8_t ks    = crypto1_byte(s, 0x00, 0);
        const uint8_t kp    = (uint8_t)(filter(s->odd) & 0x01);
        const uint8_t plain = (uint8_t)(data[i] ^ ks);
        const uint8_t want  = (uint8_t)(kp ^ (oddparity8(plain) & 0x01));
        const uint8_t got   = (uint8_t)((par[i >> 3] >> (7 - (i & 0x07))) & 0x01);

        if (want != got)
            ok = false;
        data[i] = plain;
    }
    return ok;
}

uint8_t m1ce_crypt4bit(struct Crypto1State *s, uint8_t nibble)
{
    uint8_t out = 0;
    out |= (uint8_t)((crypto1_bit(s, 0, 0) ^ ((nibble >> 0) & 1)) << 0);
    out |= (uint8_t)((crypto1_bit(s, 0, 0) ^ ((nibble >> 1) & 1)) << 1);
    out |= (uint8_t)((crypto1_bit(s, 0, 0) ^ ((nibble >> 2) & 1)) << 2);
    out |= (uint8_t)((crypto1_bit(s, 0, 0) ^ ((nibble >> 3) & 1)) << 3);
    return out;
}

void m1ce_parity_plain(const uint8_t *data, uint16_t len, uint8_t *par)
{
    for (uint16_t i = 0; i < len; i++) {
        if ((i & 0x07) == 0)
            par[i >> 3] = 0;
        par[i >> 3] |= (uint8_t)((oddparity8(data[i]) & 0x01) << (7 - (i & 0x07)));
    }
}

bool m1ce_parity_check(const uint8_t *data, uint16_t len, const uint8_t *par)
{
    for (uint16_t i = 0; i < len; i++) {
        uint8_t bit = (uint8_t)((par[i >> 3] >> (7 - (i & 0x07))) & 1);
        if (bit != (uint8_t)(oddparity8(data[i]) & 1))
            return false;
    }
    return true;
}

uint32_t m1ce_nonce_weak(uint32_t seed)
{
    return prng_successor(seed, 32);
}
