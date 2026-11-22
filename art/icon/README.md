<!-- SPDX-License-Identifier: GPL-3.0-or-later -->
# App icon

`trailpocket-icon.svg` is the master (108 x 108 grid). Change it first, then remake the rest from it.

| File | What |
|---|---|
| `trailpocket-icon.svg` | Master. Deep green background, white route, cyan pin |
| `trailpocket-icon-512.png` | 512 px, for download pages and app stores |
| `app/src/main/res/mipmap-*/ic_launcher.png` | Android 7.1 and older: the whole master, square. mdpi 48, hdpi 72, xhdpi 96, xxhdpi 144, xxxhdpi 192 px |
| `app/src/main/res/mipmap-anydpi-v26/ic_launcher.xml` | Android 8.0 and newer: adaptive icon |
| `app/src/main/res/drawable-v26/ic_launcher_foreground.xml` | Adaptive icon foreground: the master's route and pin, scaled by 72/108 around the centre, because launchers show only the middle 72 x 72 of the layer |
| `app/src/main/res/values/colors.xml` `ic_launcher_background` | Adaptive icon background: the deep green |

The deep green `#14532D` is final (2026-11-23).

## Remaking the PNGs (Inkscape 1.x)

```
inkscape art/icon/trailpocket-icon.svg --export-type=png -w 512 -h 512 --export-filename=art/icon/trailpocket-icon-512.png
inkscape art/icon/trailpocket-icon.svg --export-type=png -w 48 -h 48 --export-filename=app/src/main/res/mipmap-mdpi/ic_launcher.png
```

Repeat the second line for hdpi 72, xhdpi 96, xxhdpi 144 and xxxhdpi 192. If the route or pin changes, copy the new path data into `ic_launcher_foreground.xml` by hand.
