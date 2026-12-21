/* m1ce - MIFARE Classic card-side state machine.
 *
 * The card core is transport agnostic: it consumes one ISO14443A frame at a
 * time (bytes + optional parity bits) and produces one response frame.  The
 * NCI/jni layers only move frames; every protocol decision lives here.
 */
#ifndef M1CE_CARD_H
#define M1CE_CARD_H

#include <stdint.h>
#include <stdbool.h>

#include "m1ce_crypto.h"

#define M1CE_BLOCK_SIZE      16
#define M1CE_MAX_BLOCKS      256            /* 4K */
#define M1CE_MAX_FRAME       64
#define M1CE_MAX_PARITY      (M1CE_MAX_FRAME / 8)

/* ISO14443A / MIFARE Classic command bytes */
#define M1CE_CMD_REQA        0x26
#define M1CE_CMD_WUPA        0x52
#define M1CE_CMD_HALT        0x50
#define M1CE_CMD_CL1         0x93
#define M1CE_CMD_CL2         0x95
#define M1CE_CMD_CL3         0x97
#define M1CE_CMD_RATS        0xE0
#define M1CE_CMD_AUTH_KEYA   0x60
#define M1CE_CMD_AUTH_KEYB   0x61
#define M1CE_CMD_READ        0x30
#define M1CE_CMD_WRITE       0xA0
#define M1CE_CMD_INCREMENT   0xC1
#define M1CE_CMD_DECREMENT   0xC0
#define M1CE_CMD_RESTORE     0xC2
#define M1CE_CMD_TRANSFER    0xB1

#define M1CE_ACK             0x0A
#define M1CE_NACK            0x00

typedef enum {
    M1CE_TYPE_MINI = 0,
    M1CE_TYPE_1K,
    M1CE_TYPE_2K,
    M1CE_TYPE_4K
} m1ce_type_t;

typedef enum {
    M1CE_STATE_IDLE = 0,      /* not selected */
    M1CE_STATE_READY,         /* selected, no crypto session */
    M1CE_STATE_AUTH0,         /* nt sent, waiting for {nr}{ar} */
    M1CE_STATE_WORK,          /* authenticated, frames are encrypted */
    M1CE_STATE_WRITE_DATA,    /* waiting for the 18 byte write frame */
    M1CE_STATE_VALUE_DATA,    /* waiting for the 6 byte value operand */
    M1CE_STATE_HALTED
} m1ce_state_t;

typedef enum {
    M1CE_AC_KEYA_READ = 0,
    M1CE_AC_KEYA_WRITE,
    M1CE_AC_KEYB_READ,
    M1CE_AC_KEYB_WRITE,
    M1CE_AC_AC_READ,
    M1CE_AC_AC_WRITE,
    M1CE_AC_DATA_READ,
    M1CE_AC_DATA_WRITE,
    M1CE_AC_DATA_INC,
    M1CE_AC_DATA_DEC_TRANS_REST
} m1ce_action_t;

/* one ISO14443A frame.  nbits != 0 marks a short frame (7 bit REQA/WUPA,
 * 4 bit ACK/NACK); len is then the number of bytes holding the bits. */
typedef struct {
    uint8_t bytes[M1CE_MAX_FRAME];
    uint8_t len;
    uint8_t nbits;                       /* 0 = len * 8 */
    uint8_t par[M1CE_MAX_PARITY];        /* bit 7 of par[0] = parity of byte 0 */
    bool    has_par;
} m1ce_frame_t;

typedef uint32_t (*m1ce_rand_fn)(void *ctx);

typedef struct m1ce_card {
    /* identity */
    uint8_t      uid[10];
    uint8_t      uid_len;                /* 4, 7 or 10 */
    uint8_t      atqa[2];
    uint8_t      sak;
    m1ce_type_t  type;
    uint16_t     num_blocks;
    uint32_t     cuid;                   /* 4 byte UID used by Crypto1 */

    /* memory image (block 0 = manufacturer block) */
    uint8_t      mem[M1CE_MAX_BLOCKS * M1CE_BLOCK_SIZE];

    /* anticollision */
    uint8_t      cl_uid[3][5];           /* per cascade level: 4 bytes + BCC */
    uint8_t      cl_levels;              /* 1..3 */
    uint8_t      cl_level;               /* current level (0 based) */
    bool         selected;

    /* crypto session */
    m1ce_state_t state;
    struct Crypto1State cs;
    bool         encrypted;
    bool         nested;
    uint8_t      auth_sector;
    uint8_t      auth_keytype;           /* 0 = key A, 1 = key B */
    uint64_t     pending_key;
    uint32_t     nt;

    /* two phase commands */
    uint8_t      pending_block;
    uint8_t      pending_cmd;

    /* value block arithmetic */
    uint32_t     intreg;
    uint8_t      intblock;
    bool         intreg_valid;

    /* nonce source */
    bool         weak_prng;              /* deterministic nonce (tests) */
    bool         harden_nonce;           /* reject weak (darkside-able) nonces */
    uint32_t     prng;
    m1ce_rand_fn rand_fn;
    void        *rand_ctx;

    /* behaviour switches */
    bool         enforce_sector;         /* commands must stay inside the authed sector */
    bool         strict_parity;          /* drop plain frames with bad parity */

    /* counters */
    uint32_t     stat_frames;
    uint32_t     stat_auth_ok;
    uint32_t     stat_auth_fail;
    uint32_t     stat_reads;
    uint32_t     stat_writes;
    uint32_t     stat_nacks;
    uint32_t     stat_parity_err;
    uint32_t     stat_crc_err;
} m1ce_card_t;

/* ---- lifecycle -------------------------------------------------------- */
void m1ce_card_init(m1ce_card_t *c, m1ce_type_t type, const uint8_t *uid, uint8_t uid_len);
void m1ce_card_reset_session(m1ce_card_t *c);
void m1ce_card_set_rng(m1ce_card_t *c, m1ce_rand_fn fn, void *ctx);
void m1ce_card_set_ident(m1ce_card_t *c, const uint8_t atqa[2], uint8_t sak);
uint32_t m1ce_default_rand(void *ctx);

/* ---- memory image ----------------------------------------------------- */
bool m1ce_card_load_mfd(m1ce_card_t *c, const char *path);
bool m1ce_card_save_mfd(const m1ce_card_t *c, const char *path);
bool m1ce_card_set_key(m1ce_card_t *c, uint8_t sector, uint8_t keytype, const uint8_t key[6]);
bool m1ce_card_get_key(const m1ce_card_t *c, uint8_t sector, uint8_t keytype, uint8_t key[6]);
void m1ce_card_format_defaults(m1ce_card_t *c);   /* FF..FF keys, transport AC bits */

/* ---- geometry / access bits ------------------------------------------ */
uint8_t m1ce_sector_of(uint8_t block);
uint8_t m1ce_trailer_of(uint8_t block);
bool    m1ce_is_trailer(uint8_t block);
uint8_t m1ce_first_block_of_sector(uint8_t sector);
uint8_t m1ce_sector_count(const m1ce_card_t *c);
bool    m1ce_access_allowed(const m1ce_card_t *c, uint8_t block, uint8_t keytype, m1ce_action_t action);

/* ---- value blocks ----------------------------------------------------- */
bool m1ce_val_bl_parse(const uint8_t *blk, uint32_t *value, uint8_t *addr);
void m1ce_val_bl_build(uint8_t *blk, uint32_t value, uint8_t addr);

/* ---- frames ----------------------------------------------------------- */
void m1ce_frame_clear(m1ce_frame_t *f);
void m1ce_frame_set(m1ce_frame_t *f, const uint8_t *bytes, uint8_t len);
void m1ce_frame_set_bits(m1ce_frame_t *f, uint8_t bits, uint8_t nbits);
bool m1ce_card_handle(m1ce_card_t *c, const m1ce_frame_t *in, m1ce_frame_t *out);

#endif /* M1CE_CARD_H */
