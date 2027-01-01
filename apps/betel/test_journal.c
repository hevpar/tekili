#include "betel_v2.h"
#include <assert.h>
#include <sqlite3.h>
#include <stdio.h>

/* Pass a fresh temporary database path. Reopen it to exercise process restart. */
int main(int argc, char **argv) {
    assert(argc == 2);
    sqlite3 *db, *other;
    BetelContext c = {1,25,1,1000,1700000000,true,true,true};
    BetelID id = {{125}}, next = {{215}};
    uint64_t expires = c.unix_seconds + 90;
    assert(sqlite3_open(argv[1], &db) == SQLITE_OK);
    assert(betel_reserve_sqlite(db, &c, id, expires));
    assert(sqlite3_close(db) == SQLITE_OK);
    assert(sqlite3_open(argv[1], &db) == SQLITE_OK);
    assert(!betel_reserve_sqlite(db, &c, next, expires));
    c.unix_seconds += 31;
    assert(!betel_reserve_sqlite(db, &c, id, expires));
    assert(sqlite3_open(argv[1], &other) == SQLITE_OK);
    assert(sqlite3_exec(other, "BEGIN IMMEDIATE", NULL, NULL, NULL) == SQLITE_OK);
    assert(!betel_reserve_sqlite(db, &c, next, expires));
    assert(sqlite3_exec(other, "ROLLBACK", NULL, NULL, NULL) == SQLITE_OK);
    assert(betel_reserve_sqlite(db, &c, next, expires));
    c.contact++; c.unix_seconds--;
    assert(!betel_reserve_sqlite(other, &c, next, expires));
    c.unix_seconds++;
    assert(betel_reserve_sqlite(other, &c, next, expires));
    assert(!betel_reserve_sqlite(db, &c, next, expires));
    assert(sqlite3_close(db) == SQLITE_OK && sqlite3_close(other) == SQLITE_OK);
    puts("PASS disk replay across reopen, burst limit, conflicting transaction, contact binding and clock rollback");
}
