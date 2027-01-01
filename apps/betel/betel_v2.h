#ifndef TEKILI_BETEL_V2_H
#define TEKILI_BETEL_V2_H

#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>

/* Transport adapters supply these from the authenticated local event, never
 * from the message body. Serialize all transitions and loss notifications. */
typedef struct {
    int64_t profile, contact;
    uint64_t circuit_epoch, monotonic_ms, unix_seconds;
    bool circuit_ready, local_direct, foreground_unlocked;
} BetelContext;

typedef enum { BETEL_IDLE, BETEL_RINGING, BETEL_CALLING, BETEL_ACCEPTING, BETEL_ACTIVE } BetelPhase;
typedef enum {
    BETEL_INVITE = 1, BETEL_ACCEPT, BETEL_CONFIRM, BETEL_AUDIO, BETEL_ACK,
    BETEL_END, BETEL_DECLINE, BETEL_CANCEL
} BetelType;
typedef struct { uint8_t bytes[16]; } BetelID;
typedef struct {
    BetelType type;
    BetelID session, acceptance;
    uint64_t issued;
    uint32_t sequence;
    uint8_t flags; /* bit 0 starts a burst, bit 1 ends it */
    const uint8_t *audio;
    size_t length;
} BetelMessage;
typedef struct {
    BetelPhase phase;
    BetelContext owner;
    BetelID session, acceptance;
    uint64_t deadline, last_tick, tx_start, rx_start;
    uint32_t sent, received, acknowledged, ack_sent;
    bool transmitting, receiving;
} BetelSession;

/* Atomically reserve a new session before ringing or sending. Return false on
 * duplicate, full storage, clock rollback or I/O error. Both platforms must
 * implement durable replay protection before exposing a live Bêtêl control. */
typedef bool (*BetelReserve)(void *, const BetelContext *, BetelID, uint64_t expires);
bool betel_reserve_sqlite(void *storage, const BetelContext *context, BetelID id, uint64_t expires);

#define BETEL_HEADER_BYTES 52u
#define BETEL_MAX_AUDIO 6000u
bool betel_decode(const uint8_t *wire, size_t size, BetelMessage *message);
size_t betel_encode(const BetelMessage *message, uint8_t *out, size_t capacity);
void betel_stop(BetelSession *session);
/* Call on clock, route, lock and Tor changes even in the absence of traffic. */
bool betel_check(BetelSession *session, const BetelContext *context);
/* For outgoing INVITE and ACCEPT the adapter generates a fresh 128-bit value
 * from the system random generator. Sending ACCEPT requires a user's action.
 * A failed submission ends the local session; never retain it for retry. */
bool betel_step(BetelSession *session, const BetelContext *context,
                const BetelMessage *message, bool outgoing, BetelReserve reserve, void *storage);

/* The authenticated direct chat event supplies its own timestamp, separate
 * from the sender-controlled binary packet. Never use a history query here. */
bool betel_receive(BetelSession *, const BetelContext *, uint64_t item_seconds,
                   const uint8_t *, size_t, BetelReserve, void *, BetelMessage *);

/* Called on the same serialized session owner as receive. The caller must
 * submit the returned bytes exactly once and stop on submission failure. */
size_t betel_compose(BetelSession *, const BetelContext *, BetelType, const BetelID *fresh,
                     uint8_t flags, const uint8_t *audio, size_t length, BetelReserve, void *,
                     uint8_t *out, size_t capacity);
#endif
