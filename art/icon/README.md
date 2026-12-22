<!-- SPDX-License-Identifier: GPL-3.0-or-later -->
# App icon

`trailpocket-icon.svg` is the master (108 x 108 grid). The icon is a white pocket cut from a city map on a violet background (`#6246EA`). One route runs through it in yellow (`#FFC93C`), with one side street. Do not add more streets: they close up at small sizes.

| File | What |
|---|---|
| `trailpocket-icon.svg` | Master |
| `trailpocket-icon-tile.svg` | The same picture on a rounded tile |
| `trailpocket-icon-512.png` | The tile, 512 px, for download pages and app stores |
| `app/src/main/res/mipmap-*/ic_launcher.png` | Android 7.1 and older: the tile. mdpi 48, hdpi 72, xhdpi 96, xxhdpi 144, xxxhdpi 192 px |
| `app/src/main/res/mipmap-anydpi-v26/ic_launcher.xml` | Android 8.0 and newer: adaptive icon |
| `app/src/main/res/drawable-v26/ic_launcher_foreground.xml` | Adaptive icon foreground: the same paths as the master, not scaled |
| `app/src/main/res/values/colors.xml` `ic_launcher_background` | Adaptive icon background: `#6246EA` |
| `app/src/main/res/drawable-v26/ic_launcher_monochrome.xml` | Themed icon layer (Android 13 and newer): the same picture in one colour, with the route cut out |
| `old/` | Earlier icons, kept for the record |

## Changing the icon

Change the master first, copy its paths into `ic_launcher_foreground.xml`, then render the tile large and scale it down to every size in the table. The gaps between the streets are lines in the background colour, so a new background colour has to be changed in the foreground too.
