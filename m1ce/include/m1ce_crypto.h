/* m1ce - Crypto1 / ISO14443A primitives used by the card core.
 *
 * Cipher semantics follow the behaviour validated against real MIFARE Classic
 * cards by proxmark3 (armsrc/mifaresim.c + armsrc/mifareutil.c):
 *
 *   auth word 1 (reader nonce nr)  : LFSR fed with the PLAINTEXT nr bits
 *   auth word 2 (reader answer ar) : LFSR fed with NOTHING (pure keystream)
 *   auth word 3 (tag answer at)    : LFSR fed with NOTHING (pure keystream)
 *   data phase (all frames)        : LFSR fed with NOTHING (pure keystream)
 *   parity bits of encrypted frames: keystream parity XOR odd-parity(plaintext)
 */
#ifndef M1CE_CRYPTO_H
#define M1CE_CRYPTO_H

#include <stdint.h>
#include <stddef.h>
#include <stdbool.h>

#include "crapto1.h"

/* odd parity bit of a byte: 1 when the byte has an odd number of set bits */
uint8_t  m1ce_odd_parity8(uint8_t v);

/* ISO14443A CRC_A: init 0x6363, reflected poly 0x8408, transmitted LSB first */
uint16_t m1ce_crc_a(const uint8_t *data, size_t len);
void     m1ce_crc_a_append(uint8_t *buf, size_t len);          /* writes buf[len], buf[len+1] */
bool     m1ce_crc_a_ok(const uint8_t *buf, size_t len);        /* len includes the 2 CRC bytes */

/* data-phase transform (encrypt == decrypt): XOR with feed-0 keystream.
 * par (optional, one bit per byte, MSB of par[0] = first byte) receives the
 * encrypted parity bits: filter(state after byte) ^ oddparity8(plaintext). */
void     m1ce_crypt(struct Crypto1State *s, uint8_t *data, uint16_t len, uint8_t *par);

/* Receive side of the data phase: decrypt in place (feed-0 keystream, same
 * state advance as m1ce_crypt) and verify the received parity bits against
 * keystream-parity ^ odd-parity(plaintext).  Returns false on a parity error;
 * the buffer still holds the decrypted bytes. */
bool     m1ce_crypt_check(struct Crypto1State *s, uint8_t *data, uint16_t len, const uint8_t *par);

/* 4-bit ACK/NACK transform, feed-0 keystream, bit order LSB first */
uint8_t  m1ce_crypt4bit(struct Crypto1State *s, uint8_t nibble);

/* plaintext (unencrypted) parity bits for a frame */
void     m1ce_parity_plain(const uint8_t *data, uint16_t len, uint8_t *par);
bool     m1ce_parity_check(const uint8_t *data, uint16_t len, const uint8_t *par);

/* deterministic (weak) tag nonce generator, used only when weak_prng is set */
uint32_t m1ce_nonce_weak(uint32_t seed);

#endif /* M1CE_CRYPTO_H */
