# Building Maxima on Android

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
