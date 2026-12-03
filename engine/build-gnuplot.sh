#!/usr/bin/env bash
#
# Cross-compile gnuplot (canvas/HTML5 and SVG output only, no GUI) for
# Android. Maxima's plot2d/plot3d/draw write a gnuplot script and run gnuplot
# on it (init.lisp points gnuplot_command at this executable); the app shows
# the resulting HTML page.
#
# gnuplot is built from the unmodified upstream release; its licence (see
# the Copyright file, shipped in the app) allows distributing binaries of it.
#
# Output (in $OUT, default ./engine-out):
#   jniLibs/<abi>/libgnuplot.so     the gnuplot executable
#   assets/gnuplot-js.zip           JavaScript files used by canvas output
#   assets/licenses/gnuplot/        gnuplot's Copyright file
#
# Usage: ANDROID_NDK_HOME=/path/to/ndk ./engine/build-gnuplot.sh

set -euo pipefail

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
LDFLAGS="-Wl,-z,max-page-size=16384 -Wl,-z,common-page-size=16384" \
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
readelf -d "$OUT/jniLibs/$ABI/libgnuplot.so" | grep NEEDED || true

STAGE=$WORK/gnuplot-stage; rm -rf "$STAGE"; mkdir -p "$STAGE/gnuplot/js"
cp "$WORK/src/gnuplot-$GNUPLOT_VERSION"/term/js/* "$STAGE/gnuplot/js/"
cp "$WORK/src/gnuplot-$GNUPLOT_VERSION/Copyright" "$STAGE/gnuplot/"
(cd "$STAGE" && rm -f "$OUT/assets/gnuplot-js.zip" && zip -qr -X "$OUT/assets/gnuplot-js.zip" gnuplot)

mkdir -p "$OUT/assets/licenses/gnuplot"
cp "$WORK/src/gnuplot-$GNUPLOT_VERSION/Copyright" "$OUT/assets/licenses/gnuplot/Copyright.txt"
echo "$GNUPLOT_VERSION" > "$OUT/gnuplot-version.txt"

ls -la "$OUT/jniLibs/$ABI/libgnuplot.so" "$OUT/assets/gnuplot-js.zip"
echo "gnuplot build finished"
