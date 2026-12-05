#!/usr/bin/env bash
#
# Cross-compile gnuplot (no GUI) for Android. Maxima's plot2d/plot3d/draw
# write a gnuplot script and run gnuplot on it (init.lisp points
# gnuplot_command at this executable); gnuplot writes the plot as SVG, which
# the app shows in the worksheet.
#
# gnuplot is built from the unmodified upstream release; its licence (see
# the Copyright file, shipped in the app) allows distributing binaries of it.
#
# Output (in $OUT, default ./engine-out):
#   jniLibs/<abi>/libgnuplot.so     the gnuplot executable
#   jniLibs/<abi>/libgnuplot-preload.so  loaded before it (gnuplot-preload.c)
#   assets/licenses/gnuplot/        gnuplot's Copyright file
#
# Usage: ANDROID_NDK_HOME=/path/to/ndk ./engine/build-gnuplot.sh

set -euo pipefail
HERE=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)

GNUPLOT_VERSION=${GNUPLOT_VERSION:-6.0.6}
GNUPLOT_SHA256=${GNUPLOT_SHA256:-9d39d8499c9533550144092375aac45ba8bf0c18c9cee50897fe411b6d93004e}
ABI=${ABI:-arm64-v8a}
API=${ANDROID_API:-24}
NDK=${ANDROID_NDK_HOME:-${ANDROID_NDK_LATEST_HOME:-}}
JOBS=${JOBS:-$(nproc)}
WORK=${WORK:-$PWD/engine-build}
OUT=${OUT:-$PWD/engine-out}

die() { printf '\nERROR: %s\n' "$*" >&2; exit 1; }
[ -n "$NDK" ] && [ -d "$NDK" ] || die "Set ANDROID_NDK_HOME to an Android NDK directory."

case "$ABI" in
  arm64-v8a)   TRIPLE=aarch64-linux-android;    HOST=aarch64-linux-android ;;
  armeabi-v7a) TRIPLE=armv7a-linux-androideabi; HOST=arm-linux-androideabi ;;
  x86_64)      TRIPLE=x86_64-linux-android;     HOST=x86_64-linux-android ;;
  *) die "Unsupported ABI $ABI" ;;
esac
TC=$NDK/toolchains/llvm/prebuilt/linux-x86_64

mkdir -p "$WORK/src" "$OUT/jniLibs/$ABI" "$OUT/assets"
cd "$WORK/src"
TARBALL=gnuplot-$GNUPLOT_VERSION.tar.gz
if [ ! -f "$TARBALL" ]; then
  curl -fL --retry 5 --retry-delay 5 -o "$TARBALL.part" \
    "https://downloads.sourceforge.net/project/gnuplot/gnuplot/$GNUPLOT_VERSION/$TARBALL"
  mv "$TARBALL.part" "$TARBALL"
fi
echo "$GNUPLOT_SHA256  $TARBALL" | sha256sum -c - || die "Checksum mismatch for $TARBALL"
rm -rf "gnuplot-$GNUPLOT_VERSION" "$WORK/gnuplot-build"
tar xf "$TARBALL"
mkdir -p "$WORK/gnuplot-build"; cd "$WORK/gnuplot-build"

CC="$TC/bin/${TRIPLE}${API}-clang" CXX="$TC/bin/${TRIPLE}${API}-clang++" \
AR="$TC/bin/llvm-ar" RANLIB="$TC/bin/llvm-ranlib" \
CFLAGS="-O2 -fPIC" CXXFLAGS="-O2 -fPIC" \
LDFLAGS="-static-libstdc++ -Wl,-z,max-page-size=16384 -Wl,-z,common-page-size=16384" \
  "$WORK/src/gnuplot-$GNUPLOT_VERSION/configure" \
    --host="$HOST" --build=x86_64-pc-linux-gnu \
    --prefix=/gnuplot \
    --without-x --with-qt=no --disable-wxwidgets --without-cairo \
    --without-lua --without-libcerf --without-gd --without-latex \
    --without-caca --without-amos --without-readline \
    --disable-plugins

make -C src -j"$JOBS" gnuplot
file src/gnuplot | grep -q 'ARM\|aarch64\|x86-64' || die "src/gnuplot is not an Android executable"

cp src/gnuplot "$OUT/jniLibs/$ABI/libgnuplot.so"
"$TC/bin/llvm-strip" --strip-unneeded "$OUT/jniLibs/$ABI/libgnuplot.so"
# Only libraries that every Android device has may be needed (the NDK's C++
# runtime is linked in statically: -static-libstdc++).
NEEDED=$(readelf -d "$OUT/jniLibs/$ABI/libgnuplot.so" | sed -n 's/.*NEEDED.*\[\(.*\)\]/\1/p')
echo "gnuplot needs: $NEEDED"
for lib in $NEEDED; do
  case "$lib" in
    libc.so|libm.so|libdl.so|liblog.so|libz.so) ;;
    *) die "gnuplot needs $lib, which Android does not provide" ;;
  esac
done
rm -f "$OUT/assets/gnuplot-js.zip"

# gnuplot's setuid(getuid()) at start is punished by Android's seccomp
# filter for apps ("Bad system call"), and its tmpfile() cannot write in an
# app. Instead of changing gnuplot, a small library replaces these two
# functions: it is the first library gnuplot needs, so its functions come
# before the C library's. (Not LD_PRELOAD, which the ARM translation of
# x86_64 Chromebooks and emulators applies to its own x86_64 program.)
rm -f "$OUT/jniLibs/$ABI/libgnuplot-setuid.so"
SHIM="$OUT/jniLibs/$ABI/libgnuplot-preload.so"
"$TC/bin/${TRIPLE}${API}-clang" -O2 -fPIC -shared \
  -Wl,-z,max-page-size=16384 -Wl,-z,common-page-size=16384 \
  -o "$SHIM" "$HERE/gnuplot-preload.c"
"$TC/bin/llvm-strip" --strip-unneeded "$SHIM"
for f in setuid tmpfile; do
  "$TC/bin/llvm-nm" -D --defined-only "$SHIM" | grep -q " T $f\$" \
    || die "libgnuplot-preload.so does not define $f"
done
GP="$OUT/jniLibs/$ABI/libgnuplot.so"
patchelf --add-needed libgnuplot-preload.so "$GP"
# found next to gnuplot (the app's LD_LIBRARY_PATH is not used under the
# ARM translation either)
patchelf --set-rpath '$ORIGIN' "$GP"
[ "$(patchelf --print-needed "$GP" | head -n 1)" = libgnuplot-preload.so ] \
  || die "libgnuplot-preload.so is not the first library gnuplot needs"

mkdir -p "$OUT/assets/licenses/gnuplot"
cp "$WORK/src/gnuplot-$GNUPLOT_VERSION/Copyright" "$OUT/assets/licenses/gnuplot/Copyright.txt"
echo "$GNUPLOT_VERSION" > "$OUT/gnuplot-version.txt"

ls -la "$OUT/jniLibs/$ABI/libgnuplot.so"
echo "gnuplot build finished"
