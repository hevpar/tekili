#ifndef TEKILI_BETEL_LIVE_H
#define TEKILI_BETEL_LIVE_H
#include <stddef.h>
#include <stdint.h>

/* The platform serializes calls on one foreground profile. Epoch zero
 * revokes the session. A returned record is valid only for this epoch. */
void *betel_live_open(const char *private_path, const uint8_t *key, size_t key_size);
void betel_live_close(void *);
void betel_live_stop(void *);
int betel_live_phase(void *, int64_t profile, uint64_t epoch);
int betel_live_receive(void *, int64_t profile, int64_t direct_contact, uint64_t epoch,
                       uint64_t item_seconds, const uint8_t *wire, size_t size);
size_t betel_live_send(void *, int64_t profile, int64_t direct_contact, uint64_t epoch,
                       unsigned type, const uint8_t *random_id, unsigned flags,
                       const uint8_t *audio, size_t length, uint8_t *wire, size_t capacity);
#endif
