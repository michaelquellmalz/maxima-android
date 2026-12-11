# App icon

A ξ over an M, after Maxima's logo (Σ, M and ξ).

- `icon.svg`: the icon as launchers show it (round).
- `icon-adaptive.svg`: the full 108 × 108 adaptive-icon canvas.
- `gen_icon.py`: makes both, and the vector drawables
  `app/src/main/res/drawable/ic_launcher_foreground.xml` and
  `ic_launcher_monochrome.xml` (themed icons), and `ic_logo.xml`, the logo
  at the start of the app bar. Change the icon there, then
  run `python3 art/gen_icon.py`.

The PNGs (`mipmap-*dpi/ic_launcher.png` for Android 7,
`fastlane/.../images/icon.png` at 512 px) are renderings of `icon.svg`.
