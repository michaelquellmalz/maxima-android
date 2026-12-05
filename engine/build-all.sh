#!/usr/bin/env bash
#
# Builds everything the app bundles, from source, in one go: ECL and Maxima,
# gnuplot (with its preload library) and the HTML manual, into ./engine-out.
# Afterwards Gradle builds the APK: gradle assembleRelease (or assembleDebug).
#
# This is the command for F-Droid's build recipe and for local builds. The
# GitHub Actions workflow runs the three scripts as separate steps instead,
# so that it can cache their results.
#
# Needs Linux x86_64 and the Android NDK (ANDROID_NDK_HOME), plus these
# Debian/Ubuntu packages:
#   build-essential autoconf automake libtool texinfo patchelf zip file curl perl
# The scripts download the ECL, Maxima and gnuplot source releases and check
# them against the SHA-256 checksums written in the scripts.
#
# Takes an hour or more (ECL and Maxima are each built twice: for the build
# machine and for Android).
#
# Usage: ANDROID_NDK_HOME=/path/to/ndk ./engine/build-all.sh
# For x86_64 (Chromebooks, emulators) as well, run it a second time with
# ABI=x86_64: engine-out then holds both, and the APK contains both.

set -euo pipefail
HERE=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)

bash "$HERE/build-engine.sh"
bash "$HERE/build-gnuplot.sh"
# Uses the ECL for the build machine that build-engine.sh made.
bash "$HERE/build-manual.sh"

OUT=${OUT:-$PWD/engine-out}
A=${ABI:-arm64-v8a}
for f in jniLibs/$A/libmaxima.so jniLibs/$A/libgnuplot.so \
         jniLibs/$A/libgnuplot-preload.so assets/ecl-$A.zip assets/maxima-doc/index.html; do
  [ -f "$OUT/$f" ] || { echo "ERROR: $OUT/$f is missing" >&2; exit 1; }
done
echo "engine-out is complete; now run: gradle assembleRelease"
