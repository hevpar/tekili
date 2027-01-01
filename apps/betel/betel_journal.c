#include "betel_v2.h"
#include "betel_sqlite.h"

/* storage is a dedicated, already opened, keyed application-private database.
 * The caller owns the connection and serializes its use. A unique constraint
 * and BEGIN IMMEDIATE also protect against two connections ringing at once. */
bool betel_reserve_sqlite(void *storage, const BetelContext *c, BetelID id, uint64_t expires) {
    sqlite3 *db = storage;
    if (!db || !sqlite3_get_autocommit(db) || c->unix_seconds > UINT32_MAX ||
        expires <= c->unix_seconds || expires > c->unix_seconds + 95) return false;
    if (sqlite3_exec(db, "BEGIN IMMEDIATE", NULL, NULL, NULL) != SQLITE_OK) return false;
    sqlite3_stmt *stmt = NULL;
    bool ok = false;
    if (sqlite3_exec(db,
        "CREATE TABLE IF NOT EXISTS betel_clock (id INTEGER PRIMARY KEY CHECK(id=1),latest INTEGER NOT NULL);"
        "INSERT OR IGNORE INTO betel_clock VALUES(1,0);"
        "CREATE TABLE IF NOT EXISTS betel_invites (profile INTEGER NOT NULL,contact INTEGER NOT NULL,"
        "sid BLOB NOT NULL,seen INTEGER NOT NULL,expires INTEGER NOT NULL,PRIMARY KEY(profile,contact,sid));",
        NULL, NULL, NULL) != SQLITE_OK) goto finish;
    if (sqlite3_prepare_v2(db, "UPDATE betel_clock SET latest=?1 WHERE id=1 AND latest<=?1",
                           -1, &stmt, NULL) != SQLITE_OK ||
        sqlite3_bind_int64(stmt, 1, (sqlite3_int64)c->unix_seconds) != SQLITE_OK ||
        sqlite3_step(stmt) != SQLITE_DONE || sqlite3_changes(db) != 1) goto finish;
    sqlite3_finalize(stmt); stmt = NULL;
    if (sqlite3_prepare_v2(db, "DELETE FROM betel_invites WHERE expires<=?1 AND seen+30<=?1",
                           -1, &stmt, NULL) != SQLITE_OK ||
        sqlite3_bind_int64(stmt, 1, (sqlite3_int64)c->unix_seconds) != SQLITE_OK ||
        sqlite3_step(stmt) != SQLITE_DONE) goto finish;
    sqlite3_finalize(stmt); stmt = NULL;
    if (sqlite3_prepare_v2(db,
        "INSERT INTO betel_invites SELECT ?1,?2,?3,?4,?5 WHERE (SELECT COUNT(*) FROM betel_invites)<256"
        " AND NOT EXISTS (SELECT 1 FROM betel_invites WHERE profile=?1 AND contact=?2 AND seen+30>?4)",
        -1, &stmt, NULL) != SQLITE_OK ||
        sqlite3_bind_int64(stmt, 1, c->profile) != SQLITE_OK ||
        sqlite3_bind_int64(stmt, 2, c->contact) != SQLITE_OK ||
        sqlite3_bind_blob(stmt, 3, id.bytes, 16, SQLITE_TRANSIENT) != SQLITE_OK ||
        sqlite3_bind_int64(stmt, 4, (sqlite3_int64)c->unix_seconds) != SQLITE_OK ||
        sqlite3_bind_int64(stmt, 5, (sqlite3_int64)expires) != SQLITE_OK ||
        sqlite3_step(stmt) != SQLITE_DONE || sqlite3_changes(db) != 1) goto finish;
    ok = true;
finish:
    sqlite3_finalize(stmt);
    if (ok && sqlite3_exec(db, "COMMIT", NULL, NULL, NULL) == SQLITE_OK) return true;
    sqlite3_exec(db, "ROLLBACK", NULL, NULL, NULL);
    return false;
}
