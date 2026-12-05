# Versions and releases

## Version numbers

`app/build.gradle` holds the version of the release that the source is, or
is about to become:

```groovy
versionCode = 40000      // major * 10000 + minor * 100 + patch
versionName = "4.0.0"
```

So 4.0.1 is 40001 and 4.1.0 is 40100. Each release needs a larger
`versionCode` than the one before.

**Test builds** from GitHub Actions are built with `-PtestBuild=<run number>`.
They get the run number as `versionCode` and a name such as
`4.0.0-test.57`. Each test build therefore installs over the previous one,
and "Copy debug info" shows exactly which build it is. Test builds are
signed with the public test key in `app/debug.keystore`.

Builds without `-PtestBuild` (F-Droid, local builds) use the release numbers.

Test builds and release builds are signed with different keys. Android
does not install one over the other: to switch, uninstall the app first.
Uninstalling deletes the command history and settings.

## Updating Maxima

After changing `maximaVersion` in `gradle.properties`, run
`engine/make-package-index.sh` with a Maxima of the new version built for
the computer and the new manual (see the script). It rewrites
`app/src/main/assets/package-index.txt`, which tells the app which share
package to offer when a command calls a function Maxima has not loaded.

## Making a release

1. In `app/build.gradle`, set `versionCode` and `versionName`.
2. Add `fastlane/metadata/android/en-US/changelogs/<versionCode>.txt`
   (what changed, at most 500 characters).
3. Update the README or About page if features changed.
4. Commit and push, wait for the green CI build, and test its APK.
5. Tag the commit and push the tag:
   ```sh
   git tag -a v4.0.0 -m "Maxima on Android 4.0.0"
   git push origin v4.0.0
   ```
   CI checks that the tag matches `versionName`. It publishes the test APK
   and the corresponding source code as a GitHub pre-release.
6. Once the app is on F-Droid, F-Droid notices the new tag and builds the
   release from source, usually within a few days.

A tag such as `v4.0.0-test1` only makes a GitHub pre-release for testing.
The F-Droid recipe should follow only plain release tags
(`UpdateCheckMode: Tags ^v[0-9.]+$`).

## Building like F-Droid

```sh
export ANDROID_NDK_HOME=/path/to/ndk
bash engine/build-all.sh       # ECL, Maxima, gnuplot, manual -> engine-out/
gradle assembleRelease         # unsigned APK in app/build/outputs/apk/release/
```

The Debian packages needed are listed in `engine/build-all.sh`.
