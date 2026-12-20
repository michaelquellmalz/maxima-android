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
and "Copy debug info" shows exactly which build it is.

## The test key

CI signs test builds with a private test key, kept in two repository
secrets (Settings › Secrets and variables › Actions):
`TEST_KEYSTORE_BASE64` (the keystore in base64) and `TEST_KEYSTORE_PASSWORD`.
The key's alias is `maxima-test`. Without the secrets (local builds, pull
requests from forks) Gradle uses the build machine's own debug key
(`~/.android/debug.keystore`); a tag build fails without them. Keep a backup of the keystore and its password
outside the repository: with a new key, testers have to reinstall.

To make the key (once; keytool comes with any JDK):

```sh
keytool -genkeypair -keystore maxima-test.p12 -storetype PKCS12 \
  -alias maxima-test -keyalg RSA -keysize 4096 -validity 12000 \
  -dname "CN=Maxima on Android test builds"
base64 -w0 maxima-test.p12 > maxima-test.b64   # paste into TEST_KEYSTORE_BASE64
```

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
export ANDROID_NDK_HOME=/path/to/ndk-r30   # CI: NDK_VERSION in build.yml
bash engine/build-all.sh       # ECL, Maxima, gnuplot, manual -> engine-out/
gradle assembleRelease         # unsigned APK in app/build/outputs/apk/release/
```

The Debian packages needed are listed in `engine/build-all.sh`.

For reproducible builds, the engine uses `SOURCE_DATE_EPOCH` (default: the
time of the last commit) as Maxima's build date (`build_info()`) and as the
file times in the asset zips. Not yet reproducible: build paths inside the
compiled ECL code, and the versions of the Debian packages.

## First F-Droid submission

**Before submitting**
- [ ] Signing: F-Droid's own key (simpler; the default) or reproducible
  builds with our key. Switching later means users must reinstall.
- [ ] Test an unsigned release APK, built as above, on a real phone.
- [x] Add `fastlane/metadata/android/en-US/images/icon.png` (512 px).
- [x] Description, changelog and screenshots in `fastlane/`.
- [x] No permissions, no tracking, everything built from source, no
  keystore in the repository.

**Risks to check in a trial build** (Actions › F-Droid trial build ›
Run workflow: `.github/workflows/fdroid-trial.yml` runs `fdroid build` in
the container fdroiddata's CI uses, on the commit it runs on)
- [ ] Build time: the engine takes an hour or more; F-Droid has a limit.
- [ ] F-Droid's tools know Gradle 9.9.3, the Android plugin and compileSdk 37.
- [ ] The engine scripts download ECL, Maxima and gnuplot (with checksums);
  F-Droid may want them as `srclibs` instead.
- [ ] MathJax is bundled minified from npm; reviewers may ask about it.

**The recipe** (`metadata/io.github.michaelquellmalz.maxima.yml` in
[fdroiddata](https://gitlab.com/fdroid/fdroiddata); the draft is
[fdroid/io.github.michaelquellmalz.maxima.yml](fdroid/io.github.michaelquellmalz.maxima.yml))
- [ ] `License: GPL-2.0-or-later`, categories Science & Education, source
  code and issue tracker links.
- [ ] Build entry: `versionName`, `versionCode`, `commit: v4.0.0`,
  `subdir: app`, `ndk: r30`, `sudo:` apt-get install of the packages in
  `engine/build-all.sh`, `build: cd .. && bash engine/build-all.sh`
  (`build`, not `prebuild`: the scanner runs between the two and would
  reject the compiled engine; both run in `subdir`), `gradle: [yes]`.
- [ ] `AutoUpdateMode: Version`, `UpdateCheckMode: Tags ^v[0-9.]+$`.
- [ ] Anti-features: probably none.

**Release** (fdroiddata's CONTRIBUTING.md describes the steps)
- [ ] Tag `v4.0.0` and wait for green CI.
- [ ] Fork fdroiddata on GitLab, make a branch named after the app ID, copy
  the recipe to `metadata/`.
- [ ] With fdroidserver in the fork: `fdroid readmeta`,
  `fdroid rewritemeta <id>`, `fdroid checkupdates <id>`, `fdroid lint <id>`
  (no warnings), `fdroid build -v -l <id>`.
- [ ] Push and check the fork's GitLab pipeline. Its runners may be too
  small or too slow for the engine; say so in the merge request.
- [ ] Open the merge request (fill in its template; mention the downloaded
  tarballs and the minified MathJax), answer the reviewers.
- [ ] Once it is published: the "Get it on F-Droid" badge in the README
  (https://f-droid.org/docs/Badges/).

(For first-time contributors fdroiddata suggests a Request for Packaging
issue at https://gitlab.com/fdroid/rfp/-/issues instead. A merge request is
faster for an app with an unusual build like this one.)
