#include "betel_live.h"
#include "betel_v2.h"
#include "betel_sqlite.h"
#include <stdlib.h>
#include <string.h>
#include <time.h>

/* SQLCipher exports this entry point from the same verified mobile library
 * as sqlite3_open_v2. System SQLite must never be substituted at link time. */
extern int sqlite3_key(sqlite3 *, const void *, int);
typedef struct { BetelSession session; sqlite3 *db; } Live;

void *betel_live_open(const char *path, const uint8_t *key, size_t n) {
    if (!path || !key || n != 32) return NULL;
    Live *live = calloc(1, sizeof *live);
    if (!live) return NULL;
    if (sqlite3_open_v2(path, &live->db, SQLITE_OPEN_READWRITE | SQLITE_OPEN_CREATE, NULL) != SQLITE_OK ||
        sqlite3_key(live->db, key, (int)n) != SQLITE_OK ||
        sqlite3_exec(live->db, "SELECT count(*) FROM sqlite_master", NULL, NULL, NULL) != SQLITE_OK) {
        betel_live_close(live);
        return NULL;
    }
    return live;
}

void betel_live_stop(void *handle) {
    Live *live = handle;
    if (live) betel_stop(&live->session);
}

void betel_live_close(void *handle) {
    Live *live = handle;
    if (!live) return;
    betel_live_stop(live);
    if (live->db) sqlite3_close(live->db);
    free(live);
}

static BetelContext context(int64_t profile, int64_t contact, uint64_t epoch) {
    struct timespec stamp;
#ifdef __APPLE__
    const clockid_t clock = CLOCK_MONOTONIC_RAW;
#else
    const clockid_t clock = CLOCK_BOOTTIME;
#endif
    if (clock_gettime(clock, &stamp)) return (BetelContext){0};
    return (BetelContext){profile, contact, epoch, (uint64_t)stamp.tv_sec * 1000 + stamp.tv_nsec / 1000000,
                          (uint64_t)time(NULL), epoch != 0, contact > 0, epoch != 0};
}

int betel_live_phase(void *handle, int64_t profile, uint64_t epoch) {
    Live *live = handle;
    BetelContext c = context(profile, 0, epoch);
    return live && betel_check(&live->session, &c) ? (int)live->session.phase : BETEL_IDLE;
}

int betel_live_receive(void *handle, int64_t profile, int64_t contact, uint64_t epoch,
                       uint64_t stamp, const uint8_t *wire, size_t size) {
    Live *live = handle;
    BetelContext c = context(profile, contact, epoch);
    BetelMessage accepted;
    return live && betel_receive(&live->session, &c, stamp, wire, size, betel_reserve_sqlite, live->db,
                                 &accepted) ? (int)accepted.type : 0;
}

size_t betel_live_send(void *handle, int64_t profile, int64_t contact, uint64_t epoch,
                       unsigned type, const uint8_t *random_id, unsigned flags, const uint8_t *audio,
                       size_t length, uint8_t *wire, size_t capacity) {
    Live *live = handle;
    if (!live || type > BETEL_CANCEL || flags > 3) return 0;
    BetelContext c = context(profile, contact, epoch);
    BetelID id;
    if (random_id) memcpy(id.bytes, random_id, sizeof id.bytes);
    return betel_compose(&live->session, &c, (BetelType)type, random_id ? &id : NULL, (uint8_t)flags,
                         audio, length, betel_reserve_sqlite, live->db, wire, capacity);
}
