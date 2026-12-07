# Maxima on Android

The full [Maxima](https://maxima.sourceforge.io/) computer algebra system
on Android phones and tablets, with formulas rendered by MathJax.

The original app was written by **Yasuaki Honda** (maintained 2012–2019) and
is no longer on Google Play. This repository continues his work from
[YasuakiHonda/Maxima-on-Android-AS](https://github.com/YasuakiHonda/Maxima-on-Android-AS);
his original README is in [ORIGINAL_README.md](ORIGINAL_README.md).

Current maintainer: **Michael Quellmalz**.

<p>
<img src="fastlane/metadata/android/en-US/images/phoneScreenshots/1-input.png" width="32%" alt="Typing a command: a function template with the extra keys above the keyboard">
<img src="fastlane/metadata/android/en-US/images/phoneScreenshots/2-calculus.png" width="32%" alt="Solving, integrating, factoring, Taylor series and a limit, typeset by MathJax">
<img src="fastlane/metadata/android/en-US/images/phoneScreenshots/3-simplify.png" width="32%" alt="The simplify menu of a result: ratsimp, factor, expand, radcan, trigsimp and more">
</p>
<p>
<img src="fastlane/metadata/android/en-US/images/phoneScreenshots/4-plot3d.png" width="32%" alt="A 3D plot in the worksheet">
<img src="fastlane/metadata/android/en-US/images/phoneScreenshots/5-slider.png" width="32%" alt="An animation with a slider (with_slider)">
<img src="fastlane/metadata/android/en-US/images/phoneScreenshots/6-dark.png" width="32%" alt="The dark theme">
</p>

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

## Download

The APK of each release is on the
[releases page](https://github.com/michaelquellmalz/maxima-android/releases).
Download the `.apk` of the newest release and open it on the phone; a newer
one installs over an older one. For 64-bit ARM phones and tablets with
Android 7 or later. To build the app yourself, see
[BUILDING.md](BUILDING.md).

## Status

| Part | State |
|---|---|
| Maxima 5.50.0 on ECL 26.5.5, 64-bit ARM (arm64-v8a) | runs on test phone |
| Plotting: gnuplot 6.0.6, SVG shown in the worksheet | works on test phone |
| Maxima manual (English, offline, formulas via bundled MathJax) | built in CI |
| App for Android 7–16 (minSdk 24, target API 36) | tested on phone |
| `lapack`, `cobyla`, `fftpack5` packages | do not load (too large for ECL's bytecode compiler); `load()` says so |
| x86_64 (Chromebooks, emulators) | builds (CI, best effort); runs on an emulator; not in the APK |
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
archives (artifact `engine-sources`), and each GitHub release includes
them as `corresponding-source.tar.gz`, together with this repository.
