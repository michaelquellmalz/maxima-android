#!/usr/bin/env bash
#
# Build the Maxima engine (ECL + Maxima) for Android with the Android NDK.
#
# Output (in $OUT, default ./engine-out):
#   jniLibs/<abi>/libmaxima.so   the Maxima executable (named lib*.so so that
#                                Android installs it in nativeLibraryDir, the
#                                only place an app may execute files from)
#   jniLibs/<abi>/libecl.so      the ECL runtime library
#   assets/maxima-<ver>.zip      Maxima's share/ tree and licence files
#   assets/ecl-<abi>.zip         ECL's runtime directory (modules, encodings)
#   assets/licenses/{maxima,ecl}/ licence files of what is bundled
#
# ABI: arm64-v8a (default: phones and tablets) or x86_64 (Chromebooks and
# emulators, which could also run arm64-v8a through ARM translation, but
# more slowly). Both use the same ECL and Maxima for the build machine in
# $WORK, so building the second ABI takes less time.
#
# HOST_ONLY=1 builds only ECL and Maxima for the build machine (steps 1 and
# 3), without the NDK: for tests/init-test.sh, which runs the app's
# init.lisp in that Maxima.
#
# Approach (adapted from Termux, https://github.com/termux/termux-packages,
# packages/ecl and packages/maxima; their build recipes are licensed like the
# packages themselves, LGPL for ECL and GPL for Maxima):
#   1. build ECL for the build machine (ECL needs itself to cross-compile)
#   2. cross-compile ECL for Android
#   3. build Maxima for the build machine (to get loadable .fas files)
#   4. build Maxima for Android: the host ECL compiles Lisp to C, a "gcc"
#      wrapper hands the C to the NDK's clang; whenever the build tries to
#      load a freshly compiled Android .fas into the host ECL (which fails),
#      the host .fas is copied in its place and make is run again.
#
# Requirements: Linux x86_64, Android NDK (r27+), gcc, make, autoconf,
# automake, libtool, texinfo, patchelf, zip, curl.
#
# Usage: ANDROID_NDK_HOME=/path/to/ndk ./engine/build-engine.sh

set -euo pipefail

HERE=$(cd "$(dirname "$0")" && pwd)
# The Maxima version is set in gradle.properties (maximaVersion), so the app
# and the engine always agree.
DEFAULT_MAXIMA_VERSION=$(sed -n 's/^maximaVersion=//p' "$HERE/../gradle.properties" | tr -d '\r')
MAXIMA_VERSION=${MAXIMA_VERSION:-${DEFAULT_MAXIMA_VERSION:-5.50.0}}
MAXIMA_SHA256=${MAXIMA_SHA256:-0bc4b5e11fe153ef20b24a3a816b668ece5378cc738fa24ca426b62fd6d8fc37}
ECL_VERSION=${ECL_VERSION:-26.5.5}
ECL_SHA256=${ECL_SHA256:-a01a5bcda8c5b73e59dda3494fd13e5fec5db6aa1dad782c3cc3bb57f1633435}
ABI=${ABI:-arm64-v8a}
export -n ABI   # GMP's configure reads an ABI variable of its own (32 or 64)
API=${ANDROID_API:-24}
NDK=${ANDROID_NDK_HOME:-${ANDROID_NDK_LATEST_HOME:-}}
JOBS=${JOBS:-$(nproc)}
MAX_LOOPS=${MAX_LOOPS:-1500}

WORK=${WORK:-$PWD/engine-build}
OUT=${OUT:-$PWD/engine-out}

log() { printf '\n=== %s ===\n' "$*"; }
die() { printf '\nERROR: %s\n' "$*" >&2; exit 1; }

HOST_ONLY=${HOST_ONLY:-}
if [ -z "$HOST_ONLY" ]; then
[ -n "$NDK" ] && [ -d "$NDK" ] || die "Set ANDROID_NDK_HOME to an Android NDK directory."

# ECL compiles Lisp to C for the word size of the ECL that runs the
# compiler, which is 64-bit here: 32-bit ABIs are not supported.
case "$ABI" in
  arm64-v8a) TRIPLE=aarch64-linux-android; HOST=aarch64-linux-android
             CROSS_CONFIG=util/android-arm64.cross_config; ARCH='ARM|aarch64' ;;
  x86_64)    TRIPLE=x86_64-linux-android;  HOST=x86_64-linux-android
             CROSS_CONFIG=$HERE/ecl-android-x86_64.cross_config; ARCH='x86-64' ;;
  *) die "Unsupported ABI $ABI (supported: arm64-v8a, x86_64)" ;;
esac

TC=$NDK/toolchains/llvm/prebuilt/linux-x86_64
export TARGET_CC=$TC/bin/${TRIPLE}${API}-clang
TARGET_AR=$TC/bin/llvm-ar
TARGET_RANLIB=$TC/bin/llvm-ranlib
TARGET_STRIP=$TC/bin/llvm-strip
SYSROOT_LIB=$TC/sysroot/usr/lib/$HOST
[ -x "$TARGET_CC" ] || die "Compiler not found: $TARGET_CC"
fi

SRC=$WORK/src
HPREFIX=$WORK/host-prefix          # host ECL + host Maxima
TPREFIX=$WORK/target-prefix-$ABI   # Android ECL (headers, libecl.so, modules)
WRAP=$WORK/wrap                    # gcc/cc/ar wrappers for the cross step
mkdir -p "$SRC" "$HPREFIX" "$TPREFIX" "$WRAP" "$OUT"

# 16 KB page alignment is required by Google Play for apps targeting Android 15+.
TARGET_LDFLAGS="-L$TPREFIX/lib -Wl,-z,max-page-size=16384 -Wl,-z,common-page-size=16384"

fetch() { # url sha256 file
  local url=$1 sum=$2 file=$3
  if [ ! -f "$file" ]; then
    curl -fL --retry 5 --retry-delay 5 -o "$file.part" "$url"
    mv "$file.part" "$file"
  fi
  echo "$sum  $file" | sha256sum -c - || die "Checksum mismatch for $file"
}

# ---------------------------------------------------------------- sources
log "Downloading sources"
cd "$SRC"
fetch "https://common-lisp.net/project/ecl/static/files/release/ecl-$ECL_VERSION.tgz" \
      "$ECL_SHA256" "ecl-$ECL_VERSION.tgz"
fetch "https://downloads.sourceforge.net/sourceforge/maxima/Maxima-source/$MAXIMA_VERSION-source/maxima-$MAXIMA_VERSION.tar.gz" \
      "$MAXIMA_SHA256" "maxima-$MAXIMA_VERSION.tar.gz"

if [ ! -d "ecl-$ECL_VERSION" ]; then
  tar xf "ecl-$ECL_VERSION.tgz"
  for p in "$HERE"/patches/ecl/*.patch; do
    echo "applying $(basename "$p")"; patch -d "ecl-$ECL_VERSION" -p1 < "$p"
  done
  (cd "ecl-$ECL_VERSION/src/gmp" && autoreconf -fi)
  (cd "ecl-$ECL_VERSION/src" && autoreconf -fi)
fi
if [ ! -d "maxima-$MAXIMA_VERSION" ]; then
  tar xf "maxima-$MAXIMA_VERSION.tar.gz"
  for p in "$HERE"/patches/maxima/*.patch; do
    echo "applying $(basename "$p")"; patch -d "maxima-$MAXIMA_VERSION" -p1 < "$p"
  done
fi
ECL_SRC=$SRC/ecl-$ECL_VERSION/src
MAX_SRC=$SRC/maxima-$MAXIMA_VERSION

# Reproducible builds: Maxima keeps the time it was compiled (build_info()).
# It gets SOURCE_DATE_EPOCH instead, by default the time of the last commit.
SOURCE_DATE_EPOCH=${SOURCE_DATE_EPOCH:-$(git -C "$HERE" log -1 --format=%ct 2>/dev/null || date +%s)}
export SOURCE_DATE_EPOCH
BUILD_TIME="(decode-universal-time $((SOURCE_DATE_EPOCH + 2208988800)) 0)"   # Lisp time, UTC
sed -i "s|^\( *(defvar \*maxima-build-time\* '#\.\).*|\1(multiple-value-list $BUILD_TIME))|" \
  "$MAX_SRC/src/init-cl.lisp"
grep -qF "$BUILD_TIME" "$MAX_SRC/src/init-cl.lisp" ||
  die "Could not set the build time in init-cl.lisp"

# A zip with the same bytes on every build: fixed file times, permissions
# and order.
repro_zip() { # zipfile dir...
  local zipfile=$1; shift
  rm -f "$zipfile"
  chmod -R u+rw,go-w,go+r "$@"
  find "$@" -exec touch -h -d "@$SOURCE_DATE_EPOCH" {} +
  find "$@" | LC_ALL=C sort | TZ=UTC zip -q -X -@ "$zipfile"
}

# ---------------------------------------------------------------- 1. host ECL
if [ ! -x "$HPREFIX/bin/ecl" ]; then
  log "1/4 Building ECL for the build machine"
  rm -rf "$WORK/host-ecl"; mkdir -p "$WORK/host-ecl"; cd "$WORK/host-ecl"
  # Plain gcc so the host ECL calls "gcc" (our wrapper intercepts it later).
  # Same library options as the Android build, so that the link commands the
  # host ECL emits while building Maxima also work for Android.
  CC=gcc CFLAGS="-O2 -std=gnu17" \
    "$ECL_SRC/configure" ABI=64 --srcdir="$ECL_SRC" --prefix="$HPREFIX" \
      --disable-c99complex --enable-gmp=included --enable-boehm=included --with-dffi=no
  make -j"$JOBS"
  make install
fi
export PATH=$HPREFIX/bin:$PATH
ecl --version

# ---------------------------------------------------------------- 2. Android ECL
if [ -z "$HOST_ONLY" ] && [ ! -f "$TPREFIX/include/ecl/ecl.h" ]; then
  log "2/4 Cross-compiling ECL for Android ($ABI)"
  # Bionic has pthread and rt inside libc; give the linker empty stand-ins
  # in case a configure test or link line asks for -lpthread / -lrt.
  mkdir -p "$TPREFIX/lib"
  for l in pthread rt; do
    if [ ! -e "$SYSROOT_LIB/lib$l.a" ] && [ ! -e "$SYSROOT_LIB/$API/lib$l.so" ]; then
      "$TARGET_AR" rcs "$TPREFIX/lib/lib$l.a"
    fi
  done
  rm -rf "$WORK/target-ecl-$ABI"; mkdir -p "$WORK/target-ecl-$ABI"; cd "$WORK/target-ecl-$ABI"
  export ECL_TO_RUN=$HPREFIX/bin/ecl
  CC=$TARGET_CC AR=$TARGET_AR RANLIB=$TARGET_RANLIB \
  CFLAGS="-O2 -fPIC -std=gnu17" LDFLAGS="$TARGET_LDFLAGS" \
    "$ECL_SRC/configure" \
      --srcdir="$ECL_SRC" \
      --prefix="$TPREFIX" \
      --host="$HOST" \
      --build=x86_64-pc-linux-gnu \
      --with-cross-config="$(cd "$ECL_SRC" && realpath "$CROSS_CONFIG")" \
      --disable-c99complex \
      --enable-gmp=included \
      --enable-boehm=included \
      --with-dffi=no
  make -j"$JOBS"
  make install
  unset ECL_TO_RUN
fi
[ -n "$HOST_ONLY" ] || file -L "$TPREFIX/lib/libecl.so"

# ---------------------------------------------------------------- 3. host Maxima
HOST_MAX=$WORK/host-maxima
if [ ! -e "$HOST_MAX/src/binary-ecl/maxima" ]; then
  log "3/4 Building Maxima for the build machine"
  rm -rf "$HOST_MAX"; cp -a "$MAX_SRC" "$HOST_MAX"; cd "$HOST_MAX"
  # git_found=false: Maxima's configure takes its version from "git
  # describe" if that works, and in our checkout on a tag it would give
  # this app's tag (v4.0.0) instead of Maxima's version.
  git_found=false ./configure --prefix="$HPREFIX" --enable-ecl
  make -C src
fi
if [ -n "$HOST_ONLY" ]; then
  log "Done: Maxima for the build machine in $HOST_MAX, ECL in $HPREFIX"
  exit 0
fi

# ---------------------------------------------------------------- 4. Android Maxima
TGT_MAX=$WORK/target-maxima-$ABI
log "4/4 Cross-compiling Maxima for Android ($ABI)"
if [ ! -d "$TGT_MAX" ]; then
  cp -a "$MAX_SRC" "$TGT_MAX"
  cd "$TGT_MAX"
  git_found=false ./configure --prefix=/maxima --enable-ecl
fi
cd "$TGT_MAX"

# Wrappers: everything the host ECL compiles or links goes to the NDK.
TFLAGS="-fPIC -I$TPREFIX/include $TARGET_LDFLAGS"
for name in gcc cc; do
  cat > "$WRAP/$name" <<EOF
#!/bin/sh
exec "$TARGET_CC" $TFLAGS "\$@" -Wno-unused-command-line-argument
EOF
done
printf '#!/bin/sh\nexec "%s" "$@"\n' "$TARGET_AR" > "$WRAP/ar"
printf '#!/bin/sh\nexec "%s" "$@"\n' "$TARGET_RANLIB" > "$WRAP/ranlib"
chmod 755 "$WRAP"/*

i=0
while [ ! -e src/binary-ecl/maxima ]; do
  i=$((i + 1))
  [ "$i" -le "$MAX_LOOPS" ] || die "Maxima cross build did not converge after $MAX_LOOPS rounds"
  echo "--- round $i"
  PATH=$WRAP:$PATH make -C src >"$WORK/round.log" 2>&1 || true
  n=0
  while IFS= read -r -d '' f; do
    if [ -f "$HOST_MAX/$f" ] && ! cmp -s "$HOST_MAX/$f" "$f"; then
      cp "$HOST_MAX/$f" "$f"; n=$((n + 1))
    fi
  done < <(find src/binary-ecl -type f -name '*.fas' -print0)
  if [ "$n" -eq 0 ] && [ ! -e src/binary-ecl/maxima ]; then
    tail -n 80 "$WORK/round.log"
    die "Build stopped making progress (see the log above)"
  fi
done
file src/binary-ecl/maxima | tee /dev/stderr | grep -qE "$ARCH" \
  || die "src/binary-ecl/maxima is not an Android $ABI executable"

# ---------------------------------------------------------------- package
log "Packaging"
JNI=$OUT/jniLibs/$ABI
rm -rf "$JNI"; mkdir -p "$JNI" "$OUT/assets"
cp src/binary-ecl/maxima "$JNI/libmaxima.so"

# Copy every non-system library the executable needs, renamed to lib<name>.so
# (Android only installs files matching lib*.so) and relinked accordingly.
SYSTEM_LIBS=" libc.so libm.so libdl.so liblog.so libz.so libandroid.so "
bundle_deps() { # elf
  local elf=$1 n base src
  for n in $(patchelf --print-needed "$elf"); do
    case "$SYSTEM_LIBS" in *" $n "*) continue ;; esac
    base=${n%%.so*}.so
    if [ ! -e "$JNI/$base" ]; then
      src=$(readlink -f "$TPREFIX/lib/$n" 2>/dev/null || true)
      [ -f "$src" ] || die "Needed library $n not found in $TPREFIX/lib"
      cp "$src" "$JNI/$base"; chmod 644 "$JNI/$base"
      patchelf --set-soname "$base" "$JNI/$base"
      bundle_deps "$JNI/$base"
    fi
    [ "$n" = "$base" ] || patchelf --replace-needed "$n" "$base" "$elf"
  done
  patchelf --remove-rpath "$elf"
}
bundle_deps "$JNI/libmaxima.so"
# The bundled libraries are found next to the executable by its RUNPATH
# as well as by LD_LIBRARY_PATH (set by the app): the ARM translation of
# x86_64 Chromebooks and emulators ignores LD_LIBRARY_PATH for executables.
for f in "$JNI"/*.so; do patchelf --set-rpath '$ORIGIN' "$f"; done
"$TARGET_STRIP" --strip-unneeded "$JNI"/*.so
for f in "$JNI"/*.so; do
  echo "$(basename "$f"): needs [$(patchelf --print-needed "$f" | tr '\n' ' ')]" \
       "align [$(readelf -lW "$f" | awk '$1=="LOAD"{print $NF}' | sort -u | tr '\n' ' ')]"
done

# Maxima data: share/ plus licence files.
STAGE=$WORK/stage-$ABI; rm -rf "$STAGE"; mkdir -p "$STAGE/maxima-$MAXIMA_VERSION"
cp -a "$MAX_SRC/share" "$STAGE/maxima-$MAXIMA_VERSION/"
# lisp-utils/defsystem.lisp is loaded by share packages (lapack, cobyla, ...)
mkdir -p "$STAGE/maxima-$MAXIMA_VERSION/lisp-utils"
cp -a "$MAX_SRC/lisp-utils/defsystem.lisp" "$STAGE/maxima-$MAXIMA_VERSION/lisp-utils/"
for f in COPYING AUTHORS README LICENSES; do
  [ -e "$MAX_SRC/$f" ] && cp -a "$MAX_SRC/$f" "$STAGE/maxima-$MAXIMA_VERSION/"
done
find "$STAGE" \( -name 'Makefile*' -o -name '*.o' -o -name '*.fas' \) -delete
(cd "$STAGE" && repro_zip "$OUT/assets/maxima-$MAXIMA_VERSION.zip" "maxima-$MAXIMA_VERSION")

# ECL runtime directory (loadable modules, encodings, help file).
ECLDIR_SRC=$(ls -d "$TPREFIX"/lib/ecl-* | head -n1)
rm -rf "$STAGE/ecl"; cp -a "$ECLDIR_SRC" "$STAGE/ecl"
(cd "$STAGE" && repro_zip "$OUT/assets/ecl-$ABI.zip" ecl)

# Licence files of everything bundled from this build (shown in the app's
# About page). ECL contains GMP (LGPL) and the Boehm-Demers-Weiser GC.
LIC=$OUT/assets/licenses
rm -rf "$LIC/maxima" "$LIC/ecl"; mkdir -p "$LIC/maxima" "$LIC/ecl/gmp" "$LIC/ecl/bdwgc"
for f in COPYING AUTHORS; do
  [ -e "$MAX_SRC/$f" ] && cp "$MAX_SRC/$f" "$LIC/maxima/$f.txt"
done
ECL_TOP=$SRC/ecl-$ECL_VERSION
for f in COPYING LICENSE; do
  [ -e "$ECL_TOP/$f" ] && cp "$ECL_TOP/$f" "$LIC/ecl/$f.txt"
done
for f in COPYING COPYING.LESSERv3 COPYINGv2 COPYINGv3 README; do
  [ -e "$ECL_SRC/gmp/$f" ] && cp "$ECL_SRC/gmp/$f" "$LIC/ecl/gmp/$f.txt"
done
for f in LICENSE README.QUICK; do
  [ -e "$ECL_SRC/bdwgc/$f" ] && cp "$ECL_SRC/bdwgc/$f" "$LIC/ecl/bdwgc/$f.txt"
done
ls -R "$LIC"

echo "$MAXIMA_VERSION" > "$OUT/maxima-version.txt"
ls -la "$JNI" "$OUT/assets"
log "Engine build finished"
