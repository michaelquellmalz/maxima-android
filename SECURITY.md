# Security policy

## Reporting a vulnerability

Please do **not** report security problems in public issues. Use GitHub's
private reporting instead: **Security → Report a vulnerability** in this
repository. Only the maintainers see the report. You will get an answer,
usually within two weeks.

Helpful in a report: the app version (from **Copy debug info** in the menu),
the Android version and device, and the steps or file that show the
problem.

## Supported versions

The app is in early development; only the newest build is fixed. There are
no stable releases yet.

## Scope

The app runs Maxima, a full programming system, without network access and
without Android permissions. Maxima code can read and write the app's own
files and run programs through `system()`, inside Android's app sandbox.
This is intended, so loading a Maxima script is like running a program.
**Only load scripts you trust.**

Problems we want to hear about include:

* content that is only *shown* running code or reaching other apps: a
  result, a manual page, a plot or a `.wxm` file that runs JavaScript in
  the app, opens links or activities without being tapped, or reads files;
* other apps getting at this app's files or components;
* the build or release process (GitHub Actions, the bundled sources and
  binaries).

Bugs in Maxima, ECL or gnuplot themselves belong to those projects.
