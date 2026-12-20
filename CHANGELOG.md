# Changelog

## 4.0.0 (not yet released)

First release since Yasuaki Honda's original app (Maxima 5.41, last
updated 2019). Almost everything was rebuilt.

### Engine
- Maxima 5.50.0 on ECL 26.5.5 and gnuplot 6.0.6, built from source for
  64-bit ARM (x86_64 for Chromebooks and emulators can be built too),
  instead of 2018-era 32-bit binaries.
- Runs on Android 10 and later, which forbid running files an app unpacks
  itself: the executables are installed as native libraries.
- `compile()` and self-compiling share packages (`draw`, `distrib`, …) use
  ECL's bytecode compiler.
- Share packages are loaded on demand: the app asks when a command uses a
  function of a package that is not loaded.
- Maxima's TeX output is corrected where MathJax showed it wrongly.
- wxMaxima's animations (`with_slider`, `wxanimate`), subscripts,
  statistics plots and `table_form` are available.

### App
- Rewritten for Android 7 to 16: Material 3, light and dark theme, edge to
  edge, phones and tablets, portrait and landscape, split screen.
- Formulas with MathJax 4 (offline); long ones break across lines.
- Plots and animations appear in the worksheet; tap one to zoom, share or
  save it. Full-screen 3D plots (`plot3d`, `draw3d`) can be turned,
  tilted and zoomed.
- Tap a result to simplify, plot, copy (Maxima input, LaTeX, image) or
  share it; tap an input to use it again.
- Extra keys above the keyboard, function suggestions with argument
  templates (type over an argument, "," goes to the next one), automatic
  brackets, and templates (Σ) for common tasks.
- The complete reference manual, offline, with search and examples you can
  run; beside the worksheet on tablets.
- Continue the previous worksheet: its commands are run again. Save a
  session (variables, functions, options, numbered results) and open it
  later.
- Open `.mac` and `.wxm` files; export the worksheet as `.wxm`, as a web
  page or as PDF.
- No permissions, no data collected.
