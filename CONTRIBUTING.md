# Contributing to Maxima on Android

Thank you for helping! Bug reports, tests on devices, translations and code
are all welcome.

## Reporting bugs and ideas

* **App problems** (crashes, display, input, plots, the manual): open an
  [issue](../../issues/new/choose). Please include **Copy debug info** from
  the app's menu: it has the app, Maxima and Android versions and the last
  lines of Maxima's log.
* **Wrong mathematical results** are usually Maxima's own. Please check them
  with Maxima on a computer (for example in wxMaxima). If they are also
  wrong there, report them to [Maxima's bug tracker](https://sourceforge.net/p/maxima/bugs/).
* **Questions about using Maxima**: the
  [Maxima mailing list](https://sourceforge.net/projects/maxima/lists/maxima-discuss)
  and the [manual](https://maxima.sourceforge.io/docs/manual/) are the best
  places.
* **Security problems**: please do not open a public issue; see
  [SECURITY.md](SECURITY.md).

Testing on devices helps a lot, as the app has been tested on only a few
so far. Name your phone or tablet and its Android version, and say what
worked as well as what did not.

## Changing the code

1. Open an issue first for larger changes, so we can agree on the approach.
2. Fork the repository and make a branch. GitHub Actions builds every push;
   the test APK is under **Actions → (your run) → Artifacts**.
3. Keep changes focused, one topic per pull request, and describe what you
   tested and on which device.

How the app is built is described in the [README](README.md#building). The
engine (ECL, Maxima, gnuplot, the manual) is built by the scripts in
`engine/`. Building it takes an hour or more, so CI caches it. The app is
plain Java with AndroidX; the worksheet is a WebView page in
`app/src/main/assets/` (`console.html`, `console.js`), with MathJax 4.

A few rules for the code:

* **No new permissions**, no network access, no tracking or analytics.
* New dependencies must be free software that F-Droid accepts, built from
  source or from an official release.
* The app must stay usable on phones (portrait and landscape) and tablets,
  in light and dark theme.
* Anything shown in a WebView may come from Maxima output, the manual or
  files of others. Do not put it into HTML as markup (`innerHTML`). Only
  open `http`, `https` or `mailto` links outside the app (`Platform.openLink`).
* Comments and user-facing text are in English. Write them for someone new
  to the code.

## Licence

This project is licensed under the GNU GPL, version 2 or later (see
[COPYING](COPYING)). By contributing you agree that your contribution is
licensed in the same way. Bundled components keep their own licences, which
are listed in the README.
