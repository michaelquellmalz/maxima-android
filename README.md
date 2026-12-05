# Maxima on Android

The full Maxima computer algebra system on Android phones and tablets,
with formulas rendered by MathJax.

The original app was written by **Yasuaki Honda** (maintained 2012–2019) and
is no longer on Google Play. This repository continues his work from
[YasuakiHonda/Maxima-on-Android-AS](https://github.com/YasuakiHonda/Maxima-on-Android-AS);
his original README is in [ORIGINAL_README.md](ORIGINAL_README.md).

Current maintainer: **Michael Quellmalz**.

## Features

* **Full Maxima, offline.** Maxima 5.50 with its share packages, for
  symbolic and numeric computation. No internet connection, no
  permissions, no data collected.
* **Typeset results.** Formulas are shown as in a textbook (MathJax), long
  ones broken across lines. Tap a result to simplify it (`ratsimp`,
  `factor`, `trigsimp`, `float`, …) or plot it, to copy it as Maxima
  input, as LaTeX or as an image, or to share or save it. Select several
  commands and results to copy them as text in Maxima's input form.
* **Plots in the worksheet.** `plot2d`, `plot3d`, `draw2d`, `draw3d` (and
  wxMaxima's `wxplot2d`, `wxdraw2d`, …) appear right below the command.
  Tap a plot to zoom it, or to share, copy or save it as an image.
* **Input made for touch.** An extra key row with brackets, operators,
  cursor keys and the command history; function suggestions with their
  arguments; wxMaxima-style templates (picking `integrate` gives
  `integrate(expr, x)`); brackets closed automatically; a function name
  selected in the input opens its manual entry (**Manual** in the
  selection menu).
* **Templates** (Σ button) for plots, calculus, equations and algebra,
  inspired by wxMaxima's dialogs: plots start with `x` from -5 to 5.
* **Share packages on demand.** A command that calls a function of a
  package Maxima has not loaded (`simplify_sum`, `mean`, `create_graph`,
  …) asks whether to load the package, then runs.
* **Animations.** wxMaxima's `with_slider`, `with_slider_draw` and
  `wxanimate` show their plots in the worksheet with a slider and a play
  button. Names like `x_a`, `v_max` and `alpha_i` are shown with
  subscripts, as in wxMaxima (`wxsubscripts`).
* **Tables and statistics plots.** `table_form` shows a matrix or list as a
  table; `wxhistogram`, `wxscatterplot`, `wxbarsplot`, `wxpiechart` and
  `wxboxplot` (package `descriptive`) plot in the worksheet.
* **The worksheet stays.** When Android closes the app, the worksheet is
  there again on the next start (Maxima itself starts afresh). **New
  worksheet** offers to save the commands first.
* **The complete reference manual, offline.** With formulas and examples:
  tap an example to run it. Search by function name or text; `? name`, or
  the help button next to a suggestion, opens a function's entry. On
  tablets the manual opens beside the worksheet.
* **wxMaxima files.** Export the session's commands as a `.wxm` file; load
  `.wxm` files and Maxima scripts.
* **Web page and PDF.** Export the worksheet with its formulas and plots as
  a web page (`.html`) that needs nothing else, or print it or save it as a
  PDF.
* **Light and dark theme**, including formulas, plots and the manual.
* **Phones and tablets**, portrait and landscape, split screen; Android 7
  to 16 on 64-bit ARM devices (x86_64, for Chromebooks and emulators, can
  be built as well).
* **Long computations.** Interrupt a calculation or restart Maxima; very
  long results are shown as text until you ask for the formula.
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
* `init.lisp` rewritten. The 5.41-era workarounds were dropped (the old file
  is in `docs/`). `system()` and gnuplot run through Android's shell, and
  results are sent to the app as TeX plus one-line input form. Matrices are
  written as LaTeX `pmatrix` (MathJax cannot read Maxima's `\ifx` form).
  The start-up message is shorter (version, licence, no warranty, the
  dedication to William Schelter).
  wxMaxima's animations (`with_slider_draw`, `wxanimate`, …) and
  subscripts (`wxsubscripts`) are added. Before a command runs, the
  functions it calls are looked up in `package-index.txt` (written by
  `engine/make-package-index.sh`), and the app is asked whether to load
  the package of one Maxima does not know.
  Maxima's TeX is corrected where MathJax showed it wrongly or oddly:
  `-1/2` without brackets, `mod`, bigfloats, very long numbers (which may
  now break across lines), operators defined with `infix` and friends.
  `table_form` is added.
  `tests/init-test.sh` runs `init.lisp` in Maxima for the build machine
  and checks its output (also in CI).
* gnuplot is the unmodified release. Its start-up `setuid(getuid())` is
  forbidden for Android apps ("Bad system call"), and its `tmpfile()`
  cannot write in an app, so a tiny library (`engine/gnuplot-preload.c`)
  that replaces these two functions is linked in before the C library.

**App**
* Rewritten for current Android: AndroidX, Material 3, edge-to-edge layout,
  predictive back, no permissions, works in portrait, landscape, split
  screen and on tablets. On phones in landscape the app bar is low and is
  hidden while the keyboard is open.
* MathJax 4 (offline, 12 MB) instead of MathJax 2.7 and jQuery Mobile
  (35 MB). Long formulas are broken across lines.
* Extra keys, right above the keyboard while it is open: parentheses,
  operators and cursor keys in one row; ▾ opens a
  second row with brackets, `:`, `%pi`, `%e`, `%i`, `sqrt`, newline and more.
  ↑ and ↓ step through the command history.
* Results can be copied as Maxima input, as LaTeX or as an image, and shared
  or saved.
* Plots appear in the worksheet (SVG), never higher than the screen (width:
  setting); tap one to see it whole and to zoom, share, copy or save it as
  PNG. wxMaxima's `wxplot2d`, `wxdraw2d`, … work as well. A plot
  command without `;` or `$` gets `$`, so only the plot is shown (as in
  wxMaxima). So do loops (`for … do …`, unless they `return` a value) and
  `print` and commands that only print something and return `done` or `false`
  (`kill`, `display`, `disp`, `declare`, `remove`, `grind`, `tex`,
  `printf(true, …)`, `example`, `demo`, `closefile`).
* Function templates from the suggestions (like wxMaxima): picking
  `integrate` inserts `integrate(expr, x)`, the argument names to be
  replaced; the suggestions show the argument lists from the manual.
  Settings: off, or only the brackets.
* Brackets and quotes are closed while typing (setting).
* Light and dark theme (setting: as the system, light or dark). Formulas,
  plots and the manual follow it; plots keep their colours on a dark
  background. Exported images stay light.
* Very long results are not typeset unless asked, to keep the app fast.
* The session's commands can be exported as a wxMaxima `.wxm` file; `.wxm`
  files load with "Open". The worksheet can be exported as a
  web page or printed (or saved as PDF).
* The worksheet is kept when Android closes the app (`worksheet.json` in
  the app's files) and shown again on the next start; Quit forgets it.
  New worksheet clears it, after offering to save the commands.
* Manual one tap away (book icon), next to the worksheet on large screens
  (setting: also on phones in landscape, or never).
  Completion suggestions have a help button; `? name` and `describe(name)`
  open the manual at that function. Search with suggestions from the
  function index, or for text on the page.
* After a command is sent, the cursor stays in the input field.
* Stop button to interrupt a computation, Restart Maxima, and
  "Copy debug info" for bug reports.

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
