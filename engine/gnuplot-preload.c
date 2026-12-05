/*
    Maxima on Android: lets the unmodified gnuplot run as part of an app.
    This library is loaded before gnuplot's C library (it is the first
    library gnuplot needs, see build-gnuplot.sh) and replaces two functions
    that do not work for apps:

    setuid: on Linux, gnuplot's main() calls setuid(getuid()) to be sure it
    does not run with elevated privileges. Android's seccomp filter for app
    processes forbids every setuid call, even one that changes nothing, and
    kills the process ("Bad system call"). Here keeping the own user id
    succeeds; anything else fails as not permitted, as it would for an app.

    tmpfile: Android's tmpfile() uses /data/local/tmp or /tmp, which apps
    cannot write ("Cannot open initial state save file"). Here the file is
    made in $TMPDIR (the app's cache directory).

    This file is part of MaximaOnAndroid (GNU GPL version 2 or later).
*/
#include <errno.h>
#include <limits.h>
#include <stdio.h>
#include <stdlib.h>
#include <unistd.h>

__attribute__((visibility("default")))
int setuid(uid_t uid) {
    if (uid == getuid()) return 0;
    errno = EPERM;
    return -1;
}

__attribute__((visibility("default")))
FILE *tmpfile(void) {
    const char *dir = getenv("TMPDIR");
    char path[PATH_MAX];
    if (dir == NULL || *dir == '\0') dir = "/data/local/tmp";
    if (snprintf(path, sizeof path, "%s/gnuplot-XXXXXX", dir) >= (int) sizeof path) {
        errno = ENAMETOOLONG;
        return NULL;
    }
    int fd = mkstemp(path);
    if (fd < 0) return NULL;
    unlink(path);  /* removed when closed, as tmpfile() promises */
    FILE *f = fdopen(fd, "w+");
    if (f == NULL) {
        int e = errno;
        close(fd);
        errno = e;
    }
    return f;
}
