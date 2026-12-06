# Maxima on Android

The full Maxima computer algebra system on Android phones and tablets,
with formulas rendered by MathJax.

The original app was written by **Yasuaki Honda** (maintained 2012–2019) and
is no longer on Google Play. This repository continues his work from
[YasuakiHonda/Maxima-on-Android-AS](https://github.com/YasuakiHonda/Maxima-on-Android-AS);
his original README is in [ORIGINAL_README.md](ORIGINAL_README.md).

Current maintainer: **Michael Quellmalz**.

## Features

* **Full Maxima, offline.** Maxima 5.50 with its share packages. No
  internet connection, no permissions, no data collected.
* **Typeset results** (MathJax). Tap a result to simplify or plot it, copy
  it as Maxima input, LaTeX or an image, or share it.
* **Plots and animations in the worksheet:** `plot2d`, `plot3d`, `draw`,
  wxMaxima's `wxplot2d`, `with_slider`, `wxanimate` and statistics plots.
  Tap a plot to zoom, share or save it.
* **Input made for touch:** extra keys, function
  suggestions with templates, automatic brackets, and templates (Σ) for
  plots, calculus and equations.
* **The reference manual, offline,** with examples you can run; `? name`
  opens a function's entry.
* **Continue where you left off:** the last worksheet is run again on request.
* **Files:** open `.mac` and `.wxm` files; export as `.wxm`, web page or PDF.
* **Light and dark theme;** phones and tablets; Android 7 to 16 on 64-bit
  ARM (x86_64 can be built too).
* **Free software** (GPL), built entirely from source.

## Status: early development, test builds only

| Part | State |
|---|---|
| Maxima 5.50.0 on ECL 26.5.5, 64-bit ARM (arm64-v8a) | runs on a test phone |
| Plotting: gnuplot 6.0.6, SVG shown in the worksheet | works on a test phone |
| Maxima manual (English, offline, formulas via bundled MathJax) | built in CI |
| App for Android 7–16 (minSdk 24, target API 36) | tested on one phone so far |
| `lapack`, `cobyla`, `fftpack5` packages | do not load (too large for ECL's bytecode compiler); `load()` says so |
| x86_64 (Chromebooks, emulators) | builds (CI, best effort); runs on an emulator; not in the test APK |
| QEPCAD | not yet |
| 32-bit ARM | not planned (ECL's compiler writes C for the word size of the machine it runs on) |

## What changed compared with the original

**Engine**
* Built from source by `engine/build-engine.sh` (ECL and Maxima),
  `engine/build-gnuplot.sh` and `engine/build-manual.sh`, instead of
  shipping 2018-era 32-bit binaries. Versions and checksums are pinned in
  the scripts; the Maxima version is `maximaVersion` in `gradle.properties`.
* Executables are packaged as `lib*.so`, so Android installs them in
  `nativeLibraryDir`. Android 10 and later forbid running files the app
  unpacked itself, which is what the old app did.
* `compile()` and share packages that compile themselves (`draw`,
  `distrib`, …) use ECL's bytecode compiler, since there is no C compiler on
  the phone.
* `init.lisp` rewritten (the old one is in `docs/`): results go to the app
  as TeX plus input form, Maxima's TeX is corrected where MathJax shows it
  wrongly, wxMaxima's animations and subscripts are added, and share
  packages are loaded on demand. `tests/init-test.sh` checks it (also in
  CI).
* gnuplot is the unmodified release. Its start-up `setuid(getuid())` is
  forbidden for Android apps ("Bad system call"), and its `tmpfile()`
  cannot write in an app, so a tiny library (`engine/gnuplot-preload.c`)
  that replaces these two functions is linked in before the C library.

**App**
* Rewritten for current Android: AndroidX, Material 3, edge-to-edge layout,
  predictive back, no permissions; portrait, landscape, split screen and
  tablets.
* MathJax 4 (offline, 12 MB) instead of MathJax 2.7 and jQuery Mobile
  (35 MB).
* Most of the features above are new: result menu, plots and animations in
  the worksheet, extra keys, templates, kept worksheet, export, dark theme.

## Building

Everything builds on GitHub Actions (`.github/workflows/build.yml`):

1. **engine** job: builds ECL, Maxima, gnuplot and the HTML manual for
   Android with the NDK. It is slow (an hour or more) but cached until
   something in `engine/` or `maximaVersion` in `gradle.properties` changes.
2. **app** job: builds the test APK with Gradle.
3. **tests** job: builds ECL and Maxima for the build machine
   (`HOST_ONLY=1 engine/build-engine.sh`, cached) and runs
   `tests/init-test.sh`, which feeds `tests/init-test.mac` to Maxima with
   the app's `init.lisp` and checks the output.
4. **engine-x86_64** job: builds the engine for x86_64 as well (secondary;
   a failure does not fail the run).

The test APK appears under **Actions → (a run) → Artifacts →
maxima-android-test-apk**. Pushing a tag `v*` also creates a GitHub
pre-release with the APK and the corresponding source code.

To build locally you need Linux (or WSL) with the Android NDK and the
packages listed in `engine/build-all.sh` (a C compiler, `make`, `texinfo`,
`libtool`, `zip`, …), then:

```sh
export ANDROID_NDK_HOME=/path/to/ndk
bash engine/build-all.sh     # ECL, Maxima, gnuplot, manual -> engine-out/
gradle assembleDebug         # Gradle 9.9, JDK 17, Android SDK 37
```

`build-all.sh` runs `build-engine.sh`, `build-gnuplot.sh` and
`build-manual.sh`, which can also be run one by one. Run it once more with
`ABI=x86_64` to add the x86_64 engine; the APK then contains both.

To test `init.lisp` without the NDK:

```sh
HOST_ONLY=1 bash engine/build-engine.sh   # ECL and Maxima for this machine
bash tests/init-test.sh
```

Test builds from CI are numbered by their run (`4.0.0-test.57`); releases
have fixed version numbers. See [RELEASING.md](RELEASING.md).

## Signing

`app/debug.keystore` is a **public test key**, committed on purpose so every
test build installs over the previous one. Releases must be signed with a
private key that is never committed.

## Before a public release (F-Droid, Google Play)

* The application ID is `io.github.michaelquellmalz.maxima` (`appId` in
  `gradle.properties`); it must not change after the first release.
  (`jp.yhonda` belongs to the original Play listing.) The launcher name
  can still be changed.
* Release signing key, privacy policy (the app collects nothing) and
  screenshots. The store texts for F-Droid are in `fastlane/metadata/`.
* F-Droid builds everything from source. MathJax is bundled as prebuilt
  JavaScript from its npm release, which F-Droid may ask to be rebuilt or
  documented. The Gradle wrapper JAR is not committed.
* Test on several devices: phone and tablet, Android 7 to 16.

## Licence

This app: GNU General Public License, version 2 or (at your option) any
later version; see [COPYING](COPYING).

Bundled components keep their own licences:

| Component | Licence |
|---|---|
| Maxima | GPL |
| ECL | LGPL 2.1 or later |
| GMP (in ECL) | LGPL 3 or GPL 2 |
| Boehm GC (in ECL) | MIT-style |
| gnuplot (unmodified) | gnuplot licence |
| MathJax and its fonts | Apache 2.0 |
| AndroidX, Material Components | Apache 2.0 |

The licence texts are in the APK and linked from the app's About page.
Because Maxima is GPL, every distributed APK must come with its
corresponding source code. The CI collects the exact upstream source
archives (artifact `engine-sources`), and each tagged pre-release includes
them as `corresponding-source.tar.gz`, together with this repository.
