#include "betel_v2.h"
#include <assert.h>
#include <stdio.h>
#include <string.h>

/* Deliberately separate from session memory, as a persistent adapter must be. */
typedef struct { bool full; BetelID id; } Journal;
static bool reserve(void *storage, const BetelContext *c, BetelID id, uint64_t expires) {
    Journal *journal = storage;
    assert(c->profile > 0 && expires > c->unix_seconds);
    if (!journal || journal->full) return false;
    journal->id = id;
    journal->full = true;
    return true;
}

static bool deliver(BetelSession *s, BetelContext c, BetelMessage m, bool outgoing, Journal *j) {
    uint8_t bytes[BETEL_HEADER_BYTES + BETEL_MAX_AUDIO];
    BetelMessage packet;
    size_t n = betel_encode(&m, bytes, sizeof bytes);
    return n && betel_decode(bytes, n, &packet) && betel_step(s, &c, &packet, outgoing, reserve, j);
}

int main(void) {
    BetelContext alice = {1, 25, 1, 1000, 1700000000, true, true, true};
    BetelContext bob = {2, 91, 4, 5000, 1700000000, true, true, true};
    BetelSession a = {0}, b = {0};
    Journal aj = {0}, bj = {0};
    BetelMessage invite = {0};
    invite.type = BETEL_INVITE;
    invite.session.bytes[0] = 123;
    invite.issued = alice.unix_seconds;
    uint8_t bytes[BETEL_HEADER_BYTES + 1];
    BetelMessage parsed;
    assert(betel_encode(&invite, bytes, sizeof bytes) == BETEL_HEADER_BYTES);
    assert(!betel_decode(bytes, BETEL_HEADER_BYTES - 1, &parsed));
    assert(!betel_decode(bytes, BETEL_HEADER_BYTES + 1, &parsed));
    assert(!betel_decode((const uint8_t *)"tekili-funk:1", 13, &parsed));
    bytes[3] = '1';
    assert(!betel_decode(bytes, BETEL_HEADER_BYTES, &parsed));
    BetelContext bad = bob;
    bad.local_direct = false;
    assert(!deliver(&b, bad, invite, false, &bj));
    bad = bob; bad.unix_seconds += 90;
    assert(!deliver(&b, bad, invite, false, &bj));
    bad = bob; bad.unix_seconds -= 6;
    assert(!deliver(&b, bad, invite, false, &bj));
    assert(!deliver(&b, bob, invite, false, NULL));
    assert(deliver(&a, alice, invite, true, &aj));
    assert(deliver(&b, bob, invite, false, &bj));
    assert(!deliver(&b, bob, invite, false, &bj));

    BetelSession caller = a, callee = b;
    BetelMessage decline = invite, cancel = invite;
    decline.type = BETEL_DECLINE;
    cancel.type = BETEL_CANCEL;
    assert(!deliver(&caller, alice, decline, true, &aj));
    assert(!deliver(&callee, bob, cancel, true, &bj));
    assert(deliver(&callee, bob, decline, true, &bj));
    assert(deliver(&caller, alice, decline, false, &aj));
    assert(!deliver(&caller, alice, decline, false, &aj));
    caller = a; callee = b;
    assert(deliver(&caller, alice, cancel, true, &aj));
    assert(deliver(&callee, bob, cancel, false, &bj));
    assert(caller.phase == BETEL_IDLE && callee.phase == BETEL_IDLE);

    BetelMessage accept = invite;
    accept.type = BETEL_ACCEPT;
    accept.acceptance.bytes[0] = 231;
    BetelMessage confirm = accept;
    confirm.type = BETEL_CONFIRM;
    BetelMessage speech = accept;
    speech.type = BETEL_AUDIO; speech.sequence = 1; speech.flags = 1;
    uint8_t frame[41] = {0x24};
    speech.audio = frame; speech.length = sizeof frame;
    assert(!deliver(&b, bob, confirm, false, &bj));
    assert(!deliver(&a, alice, speech, true, &aj));
    assert(!deliver(&b, bob, speech, false, &bj));
    assert(deliver(&b, bob, accept, true, &bj));
    callee = b;
    assert(deliver(&callee, bob, cancel, false, &bj));
    assert(!deliver(&b, bob, decline, true, &bj));
    bad = alice; ++bad.contact;
    assert(!deliver(&a, bad, accept, false, &aj));
    assert(deliver(&a, alice, accept, false, &aj));
    assert(!deliver(&a, alice, accept, false, &aj));
    BetelMessage forged = confirm;
    forged.acceptance.bytes[1] = 1;
    assert(!deliver(&b, bob, forged, false, &bj));
    assert(!deliver(&b, bob, confirm, true, &bj));
    assert(deliver(&a, alice, confirm, true, &aj));
    assert(deliver(&b, bob, confirm, false, &bj));
    assert(!deliver(&b, bob, cancel, false, &bj));
    assert(!deliver(&b, bob, confirm, false, &bj));

    forged = speech; ++forged.session.bytes[1];
    assert(!deliver(&b, bob, forged, false, &bj));
    forged = speech; forged.length--;
    assert(!deliver(&a, alice, forged, true, &aj));
    forged = speech; forged.length = 6001;
    assert(!deliver(&a, alice, forged, true, &aj));
    assert(deliver(&a, alice, speech, true, &aj));
    assert(deliver(&b, bob, speech, false, &bj));
    assert(!deliver(&b, bob, speech, false, &bj));
    speech.flags = 0; speech.sequence = 3;
    assert(!deliver(&b, bob, speech, false, &bj));
    speech.sequence = 2;
    assert(deliver(&a, alice, speech, true, &aj));
    assert(deliver(&b, bob, speech, false, &bj));
    speech.flags = 2; speech.sequence = 3;
    assert(!deliver(&a, alice, speech, true, &aj));
    assert(!deliver(&b, bob, speech, false, &bj));
    BetelMessage ack = accept;
    ack.type = BETEL_ACK; ack.sequence = 3;
    assert(!deliver(&a, alice, ack, false, &aj));
    ack.sequence = 2;
    assert(deliver(&b, bob, ack, true, &bj));
    assert(deliver(&a, alice, ack, false, &aj));
    assert(deliver(&a, alice, speech, true, &aj));
    assert(deliver(&b, bob, speech, false, &bj));
    assert(!a.transmitting && !b.receiving);
    BetelSession snapshot = b;
    bad = bob; ++bad.circuit_epoch;
    assert(!betel_check(&snapshot, &bad) && snapshot.phase == BETEL_IDLE);
    snapshot = b; bad = bob; bad.foreground_unlocked = false;
    assert(!betel_check(&snapshot, &bad) && snapshot.phase == BETEL_IDLE);
    snapshot = b; bad = bob; ++bad.profile;
    assert(!betel_check(&snapshot, &bad) && snapshot.phase == BETEL_IDLE);
    snapshot = b; bad = bob; bad.monotonic_ms += 600000;
    assert(!betel_check(&snapshot, &bad) && snapshot.phase == BETEL_IDLE);
    bad = bob; bad.circuit_ready = false;
    assert(!betel_check(&b, &bad) && b.phase == BETEL_IDLE);
    assert(!deliver(&b, bob, speech, false, &bj));
    assert(!deliver(&b, bob, invite, false, &bj));
    assert(!deliver(&b, bob, confirm, false, &bj));
    puts("PASS v2 wire, version gate, direct envelope, peer/session, consent, expiry, replay journal, AMR-WB bounds, sequence/ACK window, lock, profile and Tor epoch transitions");
    return 0;
}
