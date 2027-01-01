#include "betel_live.h"
#include "betel_v2.h"
#include <assert.h>
#include <stdio.h>
#include <string.h>
#include <time.h>

/* Use a fresh private directory and the actual mobile SQLCipher binary. */
int main(int argc, char **argv) {
    assert(argc == 3);
    uint8_t test_key[32] = {19}, wrong[32] = {97};
    uint8_t sid[16] = {31}, token[16] = {42}, buf[6100], invite[52];
    uint8_t frame[41] = {0x24};
    void *a = betel_live_open(argv[1], test_key, sizeof test_key);
    void *b = betel_live_open(argv[2], test_key, sizeof test_key);
    assert(a && b);
    size_t n = betel_live_send(a, 1, 23, 9, BETEL_INVITE, sid, 0, NULL, 0, buf, sizeof buf);
    assert(n == sizeof invite);
    memcpy(invite, buf, n);
    uint64_t now = (uint64_t)time(NULL);
    assert(betel_live_receive(b, 2, 45, 99, now, buf, n) == BETEL_INVITE);
    n = betel_live_send(b, 2, 45, 99, BETEL_ACCEPT, token, 0, NULL, 0, buf, sizeof buf);
    assert(n && betel_live_receive(a, 1, 23, 9, now, buf, n) == BETEL_ACCEPT);
    n = betel_live_send(a, 1, 23, 9, BETEL_CONFIRM, NULL, 0, NULL, 0, buf, sizeof buf);
    assert(n && betel_live_receive(b, 2, 45, 99, now, buf, n) == BETEL_CONFIRM);
    n = betel_live_send(b, 2, 45, 99, BETEL_AUDIO, NULL, 3, frame, sizeof frame, buf, sizeof buf);
    assert(n && betel_live_receive(a, 1, 23, 9, now, buf, n) == BETEL_AUDIO);
    assert(betel_live_phase(a, 1, 0) == BETEL_IDLE);
    assert(!betel_live_send(a, 1, 23, 10, BETEL_AUDIO, NULL, 3, frame, sizeof frame, buf, sizeof buf));
    betel_live_close(a);
    betel_live_close(b);
    assert(!betel_live_open(argv[2], wrong, sizeof wrong));
    b = betel_live_open(argv[2], test_key, sizeof test_key);
    assert(b && !betel_live_receive(b, 2, 45, 100, now, invite, sizeof invite));
    betel_live_close(b);
    puts("PASS mobile SQLCipher keyed reopen, wrong key refused, replay after restart, session exchange and circuit revocation");
}
