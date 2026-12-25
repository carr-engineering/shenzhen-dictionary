/* A read-only SQLite file layer ("vfs") for a database stored inside another file: the app opens its
 * dictionaries in place, uncompressed in the APK, instead of copying them out (DATA-146).
 *
 *   file:<any name>?vfs=packaged&fd=<descriptor>&offset=<bytes>&length=<bytes>&immutable=1
 *
 * The descriptor stays the caller's: it must stay open while a connection uses it, and it can serve
 * any number of them (pread has no shared position). Loaded as an SQLite extension, so it registers
 * itself in the SQLite library the driver carries. */
#define _GNU_SOURCE
#include <errno.h>
#include <string.h>
#include <sys/types.h>
#include <unistd.h>
#include "sqlite3ext.h"
SQLITE_EXTENSION_INIT1

#ifdef __APPLE__  /* only to check this file on a Mac */
#define pread64 pread
#endif

typedef struct {
    sqlite3_file base;
    int fd;
    sqlite3_int64 offset, length;
} PackagedFile;

static int xClose(sqlite3_file *file) { (void)file; return SQLITE_OK; }

static int xRead(sqlite3_file *file, void *out, int amount, sqlite3_int64 at) {
    PackagedFile *f = (PackagedFile *)file;
    char *to = out;
    sqlite3_int64 left = at >= f->length ? 0 : f->length - at;
    int want = amount < left ? amount : (int)left, got = 0;
    while (got < want) {
        ssize_t n = pread64(f->fd, to + got, (size_t)(want - got), f->offset + at + got);
        if (n < 0 && errno == EINTR) continue;
        if (n <= 0) return SQLITE_IOERR_READ;
        got += (int)n;
    }
    if (got == amount) return SQLITE_OK;
    memset(to + got, 0, (size_t)(amount - got));  /* SQLite requires the rest zeroed */
    return SQLITE_IOERR_SHORT_READ;
}

static int xWrite(sqlite3_file *file, const void *data, int amount, sqlite3_int64 at) {
    (void)file; (void)data; (void)amount; (void)at;
    return SQLITE_READONLY;
}
static int xTruncate(sqlite3_file *file, sqlite3_int64 size) { (void)file; (void)size; return SQLITE_READONLY; }
static int xSync(sqlite3_file *file, int flags) { (void)file; (void)flags; return SQLITE_OK; }
static int xFileSize(sqlite3_file *file, sqlite3_int64 *size) {
    *size = ((PackagedFile *)file)->length;
    return SQLITE_OK;
}
static int xLock(sqlite3_file *file, int level) { (void)file; (void)level; return SQLITE_OK; }
static int xCheckReservedLock(sqlite3_file *file, int *held) { (void)file; *held = 0; return SQLITE_OK; }
static int xFileControl(sqlite3_file *file, int op, void *arg) {
    (void)file; (void)op; (void)arg;
    return SQLITE_NOTFOUND;
}
static int xSectorSize(sqlite3_file *file) { (void)file; return 4096; }
static int xDeviceCharacteristics(sqlite3_file *file) { (void)file; return SQLITE_IOCAP_IMMUTABLE; }

static const sqlite3_io_methods METHODS = {
    1, xClose, xRead, xWrite, xTruncate, xSync, xFileSize, xLock, xLock,
    xCheckReservedLock, xFileControl, xSectorSize, xDeviceCharacteristics, 0, 0, 0, 0, 0, 0,
};

static sqlite3_vfs *system_vfs;

static int xOpen(sqlite3_vfs *vfs, const char *name, sqlite3_file *file, int flags, int *out_flags) {
    PackagedFile *f = (PackagedFile *)file;
    f->base.pMethods = 0;
    /* A temporary file (a large sort) is an ordinary one, and has no name. */
    if (!(flags & SQLITE_OPEN_MAIN_DB)) return system_vfs->xOpen(system_vfs, name, file, flags, out_flags);
    (void)vfs;
    f->fd = (int)sqlite3_uri_int64(name, "fd", -1);
    f->offset = sqlite3_uri_int64(name, "offset", -1);
    f->length = sqlite3_uri_int64(name, "length", -1);
    if (f->fd < 0 || f->offset < 0 || f->length <= 0 || !(flags & SQLITE_OPEN_READONLY)) return SQLITE_CANTOPEN;
    if (out_flags) *out_flags = flags;
    f->base.pMethods = &METHODS;
    return SQLITE_OK;
}

static int xDelete(sqlite3_vfs *vfs, const char *name, int sync) {
    (void)vfs;
    return system_vfs->xDelete(system_vfs, name, sync);
}
static int xAccess(sqlite3_vfs *vfs, const char *name, int flags, int *result) {
    (void)vfs; (void)name; (void)flags;
    *result = 0;  /* no journal or write-ahead log beside a packaged database */
    return SQLITE_OK;
}
static int xFullPathname(sqlite3_vfs *vfs, const char *name, int size, char *out) {
    (void)vfs;
    sqlite3_snprintf(size, out, "%s", name);
    return SQLITE_OK;
}

static sqlite3_vfs packaged;

__attribute__((visibility("default")))
int sqlite3_packageddb_init(sqlite3 *db, char **error, const sqlite3_api_routines *api) {
    SQLITE_EXTENSION_INIT2(api);
    (void)db; (void)error;
    if (sqlite3_vfs_find("packaged")) return SQLITE_OK_LOAD_PERMANENTLY;
    system_vfs = sqlite3_vfs_find(0);
    if (!system_vfs) return SQLITE_ERROR;
    /* Everything but the methods above (randomness, time, sleep…) is the system's. */
    packaged = *system_vfs;
    packaged.pNext = 0;
    packaged.zName = "packaged";
    if (packaged.szOsFile < (int)sizeof(PackagedFile)) packaged.szOsFile = (int)sizeof(PackagedFile);
    packaged.xOpen = xOpen;
    packaged.xDelete = xDelete;
    packaged.xAccess = xAccess;
    packaged.xFullPathname = xFullPathname;
    int rc = sqlite3_vfs_register(&packaged, 0);
    return rc == SQLITE_OK ? SQLITE_OK_LOAD_PERMANENTLY : rc;
}
