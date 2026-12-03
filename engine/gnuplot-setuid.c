/*
    Maxima on Android: lets the unmodified gnuplot start on Android.

    On Linux, gnuplot's main() calls setuid(getuid()) to be sure it does not
    run with elevated privileges. Android's seccomp filter for app processes
    forbids every setuid call, even one that changes nothing, and kills the
    process ("Bad system call"). This library is loaded before gnuplot's
    C library (LD_PRELOAD, see init.lisp) and answers that call itself:
    keeping the own user id succeeds; anything else fails as not permitted,
    as it would for an app.

    This file is part of MaximaOnAndroid (GNU GPL version 2 or later).
*/
#include <errno.h>
#include <unistd.h>

__attribute__((visibility("default")))
int setuid(uid_t uid) {
    if (uid == getuid()) return 0;
    errno = EPERM;
    return -1;
}
