#include "betel_v2.h"
#include <assert.h>
#include <sqlite3.h>
#include <stdio.h>
#include <string.h>

typedef struct {
    BetelContext context;
    BetelSession session;
    sqlite3 *journal;
} Peer;

static void exchange(Peer *from, Peer *to, BetelType type, const BetelID *fresh,
                     uint8_t flags, const uint8_t *audio, size_t length) {
    uint8_t wire[BETEL_HEADER_BYTES + BETEL_MAX_AUDIO];
    size_t n = betel_compose(&from->session, &from->context, type, fresh, flags, audio, length,
                             betel_reserve_sqlite, from->journal, wire, sizeof wire);
    BetelMessage received;
    assert(n == BETEL_HEADER_BYTES + length);
    assert(!betel_receive(&to->session, &to->context, to->context.unix_seconds - 90,
                          wire, n, betel_reserve_sqlite, to->journal, &received));
    assert(betel_receive(&to->session, &to->context, to->context.unix_seconds,
                         wire, n, betel_reserve_sqlite, to->journal, &received));
    assert(received.type == type && received.length == length);
    if (length) assert(memcmp(audio, received.audio, length) == 0);
    assert(!betel_receive(&to->session, &to->context, to->context.unix_seconds,
                          wire, n, betel_reserve_sqlite, to->journal, &received));
}

int main(void) {
    Peer a = {.context = {1,25,1,1000,1700000000,true,true,true}};
    Peer b = {.context = {3,31,9,5000,1700000000,true,true,true}};
    assert(sqlite3_open(":memory:", &a.journal) == SQLITE_OK);
    assert(sqlite3_open(":memory:", &b.journal) == SQLITE_OK);
    BetelID id = {{31}}, nonce = {{87}};
    exchange(&a, &b, BETEL_INVITE, &id, 0, NULL, 0);
    exchange(&b, &a, BETEL_ACCEPT, &nonce, 0, NULL, 0);
    exchange(&a, &b, BETEL_CONFIRM, NULL, 0, NULL, 0);
    uint8_t frame[41] = {0x24};
    exchange(&a, &b, BETEL_AUDIO, NULL, 3, frame, sizeof frame);
    exchange(&b, &a, BETEL_ACK, NULL, 0, NULL, 0);
    exchange(&b, &a, BETEL_AUDIO, NULL, 3, frame, sizeof frame);
    exchange(&a, &b, BETEL_ACK, NULL, 0, NULL, 0);
    exchange(&b, &a, BETEL_END, NULL, 0, NULL, 0);
    assert(a.session.phase == BETEL_IDLE && b.session.phase == BETEL_IDLE);
    sqlite3_close(a.journal);
    sqlite3_close(b.journal);
    puts("PASS compose/receive handshake, outer expiry, bidirectional frames, acknowledgments, end, replay");
}
