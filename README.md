<!-- SPDX-License-Identifier: GPL-3.0-or-later -->
<p align="center">
  <img src="fastlane/metadata/android/en-US/images/icon.png" width="96" alt="">
</p>

<h1 align="center">TrailPocket (トレイルポケット)</h1>

<p align="center">
  Offline map, search and walking or cycling routes for old and new Android phones.<br>
  通信しない地図。検索と、徒歩・自転車の道案内も。
</p>

<p align="center">
  <strong>Free · No ads · No network access · Android 4.4–17 · 0.7 MB · Works without Google Play services · GPL-3.0-or-later</strong>
</p>

<p align="center">
  <a href="https://github.com/drawerdev/trailpocket/releases/latest"><strong>Download APK</strong></a>
  &nbsp;·&nbsp;
  <a href="https://drawerdev.github.io/#trailpocket"><strong>Website</strong></a>
  &nbsp;·&nbsp;
  <a href="#日本語"><strong>日本語</strong></a>
</p>

<p align="center">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/1.png" width="23%" alt="Restaurants on the map">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/2.png" width="23%" alt="Walking route">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/3.png" width="23%" alt="Search results">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/4.png" width="23%" alt="Dark colours">
</p>

<p align="center">
  <sub>Screenshots: Sony Xperia Z5 Compact (SO-02H), Android 7.0. From the left: restaurants on the map, a walking route, search results, dark colours. The position (Ueno, Tokyo) is set by hand. Map data © OpenStreetMap contributors.</sub>
</p>

---

## English

TrailPocket is an offline map for walking and cycling, on Android 4.4–17.
Put a map file on the phone once, and the map, the search and the routes all work without a connection.
It is written in plain Java with the standard Android View toolkit, and is made to stay light on old phones and small screens.

- Shows OpenStreetMap maps (Mapsforge `.map` files), in light, dark and e-ink colours.
- Searches inside the map file: stations, bus stops, restaurants, shops, and evacuation, water and medical places. Also reads coordinates and Plus Codes.
- Finds walking and cycling routes along the roads in the map, with turn directions and voice.
- Records tracks and saves places as GPX.
- No GPS signal? Set "I am here" by hand on the map.
- No ads, no tracking. No network use at all (no INTERNET permission). Your location never leaves the phone.
- Works without Google: no Google Play, Google Play services or Google account needed. Voice guidance uses the phone's own text-to-speech engine.
- English and Japanese, following the phone's language; you can also choose one in Settings.
- Place names follow the phone's language where the map has them; on phones set to a Latin-script language, English names stand in for names in other scripts. Search finds both the shown and the original name.
- Distances in kilometres or miles (automatic by the phone's country, or your choice).
- A list of maps by country.

> **In a disaster**, always use official evacuation information too. The evacuation, water and medical places come from OpenStreetMap, which does not list every one of them, and some may be out of date.

### Download

Get it from <https://drawerdev.github.io/> or this repository's Releases.
Each release lists the APK's SHA-256 and the signing certificate's SHA-256 fingerprint.
Copies from anywhere else may be fake.

On Android 4.x, download the APK on a PC or another phone, then copy it to the device.

### Getting a map

No maps are included. TrailPocket cannot download them itself, because it does not use the network.

1. In the app, open the map data screen and tap "Get Maps in Browser". Your browser opens the download. Japan has a map for each prefecture, chosen by region and then prefecture; these also let you search convenience stores and drugstores. The maps of whole regions and of all Japan from the Mapsforge project (no convenience stores and the like, about 80 MB to 1.8 GB) are on the same screen. Maps of other countries are picked from a list by continent and country. A large map can take an hour or more to download. On phones older than Android 7.1, the standard browser may show a certificate warning and fail to open the prefecture maps; use Firefox, or download on a computer and send the file to the phone.
2. When the download has finished, tap "Import" and pick the file (`.map`, or a `.zip` with one inside).

- Use Wi-Fi, and keep the screen on until the download ends. Newer Android versions may stop a large download when the screen is off.
- Keep free space of 2 to 3 times the file size.
- If the phone cannot open the download page, download the file on a PC and copy it to the phone.
- A `.poi` file is optional. It adds details such as opening hours to the search.

### Routes

- The built-in router uses the roads in the map file, up to about 25 km in a straight line. For a goal farther than that, the app says so and shows a straight line to it. On phones with little memory it may stop earlier and show a straight line to the goal instead.
- Longer routes and climbs need the separate [BRouter](https://brouter.de/brouter/) app and its data files.
- Voice needs a text-to-speech engine on the phone.

### Designed for

Runs on Android 4.4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16 and 17 (KitKat, Lollipop, Marshmallow, Nougat, Oreo, Pie and later). One APK.

| | |
|---|---|
| minSdk | 19 (Android 4.4) |
| targetSdk | 36 (Android 16) |

### Permissions

| Permission | Why |
|---|---|
| `ACCESS_FINE_LOCATION`, `ACCESS_COARSE_LOCATION` | Showing where you are, and guiding you. You can refuse and still use the map and the search. |
| `ACCESS_LOCATION_EXTRA_COMMANDS` | "Trigger A-GPS Assist" asks Android to refresh its GPS helper data, so the first fix comes sooner. Android itself may use the network for that; TrailPocket does not. |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_LOCATION` | Keeping the guidance and the track going when the screen is off or you leave the app. |
| `POST_NOTIFICATIONS` | The notification during guidance (Android 13 and later). |

### Tested by the author

| Device | Android | How | What was checked | Date |
|---|---|---|---|---|
| Vodafone VFD 200 | 5.1 | real phone | The maps of Shikoku and Kanto, fast zooming and moving, routes inside Tokyo (about 12 seconds from Tokyo station to Ikebukuro) | 2026-11 |
| Vodafone VFD 200 | 5.1 | real phone | The prefecture map of Okinawa: import, coastline and islands, restaurant search, a 4.5 km route (about 10 seconds) | 2026-12 |
| Kyocera KYT31 | 5.1 | real device | Map of Tokyo: moving fast, station and convenience store search, routes of 1.4 km and 19 km. The prefecture map of Aomori from start to finish: the list in the app, download with Firefox (Fennec), import, convenience store search, a 1.3 km route | 2026-12 |
| Sony Xperia Z5 Compact (SO-02H) | 7.0 | real phone | Map of Tokyo: search and routes of 1.3 to 5 km. In English: search and routes in Washington, D.C., Berlin and Cyprus. Switching the language, track recording. Outdoors on an electric bicycle: GPS guidance by voice with the screen off, rerouting after leaving the route, and a second ride through unfamiliar residential streets in Tokyo by voice alone. The prefecture map of Wakayama from start to finish: the list in the app, download with Firefox (Fennec), import, shop search, a 7.1 km bicycle route. Chrome 101 could not download it (certificate warning) | 2026-12 |
| Sony Xperia XZ2 | 15 (custom ROM) | real phone | Prefecture maps of Hokkaido, Tokyo, the Tokyo islands, Kanagawa and Okinawa: coastline, shop search, routes up to 18 km, and one or two neighbouring maps at once | 2026-12 |
| Google Pixel 6 | 17 | real phone | Prefecture map of Aomori: import, shop search, a 1.9 km walking route (position set by hand), the layout of the main, map data and settings screens | 2026-12 |
| Android Emulator | 16 | emulator | Import of the map of Aomori, shop search, a 2.7 km route, and the layout of every screen | 2026-12 |

Not checked on a real phone yet: Android 4.4, 6, 8 to 14, and 16.

### Reports from users

| Device | Android | Result | Report | Date |
|---|---|---|---|---|
| — | — | — | — | — |

Does it work on your phone? Tell us with the "Device report" issue form, or the form at <https://drawerdev.github.io/>.

### Build

Requirements: JDK 21 and the Android SDK (set `sdk.dir` in `local.properties`
or the `ANDROID_HOME` environment variable).

```sh
./gradlew assembleDebug
./gradlew test
./gradlew lint
```

The APK is written to `app/build/outputs/apk/debug/app-debug.apk`.
The specification is in [SPECIFICATION.md](SPECIFICATION.md) and the design in [DESIGN.md](DESIGN.md) (both Japanese).
[tools/prefecture-maps](tools/prefecture-maps/README.md) builds the prefecture maps of Japan.

### Report a problem

Use "Copy error report" at the bottom of Settings, then open an issue at
<https://github.com/drawerdev/trailpocket/issues>.

Found a security problem? Please do not open a public issue. See [SECURITY.md](.github/SECURITY.md).

### License

GPL-3.0-or-later. See [LICENSE](LICENSE) and [NOTICE](NOTICE).
Maps are drawn with [Mapsforge](https://github.com/mapsforge/mapsforge) (LGPL-3.0).
Map data © [OpenStreetMap contributors](https://www.openstreetmap.org/copyright), Open Database License (ODbL) 1.0.

AI is used in development.

### Other apps by drawerdev

- [Mataoto](https://github.com/drawerdev/mataoto) — A music player worth looking at. Turns an old phone into a dedicated player. (Android 5.0–17. For Android 2.1–4.4 or slow phones up to Android 14: [Mataoto Lite](https://github.com/drawerdev/mataotolite))
- [Kurakagi](https://github.com/drawerdev/kurakagi) — An offline two-factor authenticator (TOTP) for old and new Android phones. (Android 2.1–17)
- [HauntChat](https://github.com/drawerdev/hauntchat) — AI chat for old and new Android phones. Start free, or bring your own key. (Android 2.3–17, BlackBerry 10)
- [PocketHop](https://github.com/drawerdev/pockethop) — iPhone, PC, BlackBerry 10, Windows Phone: connect them all to one Android phone. (Android 2.3–17, BlackBerry 10)

See <https://drawerdev.github.io/> for the full list.

### Support

If you like the app, you can support drawerdev on [OFUSE](https://ofuse.me/drawerdev) (optional, changes nothing in the app).

---

## 日本語

TrailPocket（トレイルポケット）は、散歩と自転車のための、通信しない地図です。Android 4.4〜17 で使えます。
地図のファイルを一度入れれば、地図・検索・道案内のどれも、電波の無い所で使えます。
Java と Android の標準の部品（View）で書いていて、古い端末や小さい画面でも軽く動くように作っています。

- OpenStreetMap の地図（Mapsforge の `.map` ファイル）を表示します。明るい色・暗い色・電子ペーパー向けの 3 つ。
- 地図の中を検索します: 駅、バス停、飲食店、店、避難・水・病院。座標と Plus Code も読めます。
- 地図の道に沿って徒歩と自転車の経路をさがし、曲がる所を画面と音声で案内します。
- 移動の記録と、場所の保存（GPX）。
- GPS が入らないときは、地図の上で「ここにいる」を手で決められます。
- 広告・追跡なし。通信もしません（INTERNET の権限なし）。位置は端末の外へ出ません。
- Google が無くても動きます。Google Play も、Google Play 開発者サービスも、Google アカウントも要りません。音声の案内には、端末に入っている読み上げの機能を使います。
- 英語と日本語。端末の言語で決まり、設定で選ぶこともできます。
- 地名は、地図にあれば端末の言語で出ます。ラテン文字の言語の端末では、ほかの文字の地名を英語の名前で出します。検索は、表示する名前と元の名前のどちらでも当たります。
- 距離は km かマイル（端末の国で自動。設定で選べます）。
- 国ごとの地図の一覧。

> **災害のとき**は、必ず公式の避難情報（自治体の広報・ハザードマップなど）と一緒に使ってください。避難・水・病院の場所は OpenStreetMap の登録によります。載っていない所や、古い情報もあります。

### 入手

<https://drawerdev.github.io/> か、このリポジトリの Releases から入れてください。
各リリースに、APK の SHA-256 と、署名の証明書の指紋（SHA-256）を載せています。
ほかの場所から入れたものは、偽物の可能性があります。

Android 4.x では、PC や別のスマホで APK を保存してから、端末へ送ってください。

### 地図の入れ方

地図は入っていません。TrailPocket は通信しないので、自分では取りに行けません。

1. アプリの地図データの画面で「ブラウザで地図を入手」を押すと、端末のブラウザで地図のページが開きます。日本は県別の地図があり、地方と県を選びます。コンビニ・ドラッグストアも検索できます。Mapsforge のプロジェクトの地方まるごと・全国の地図（コンビニなどは入っていません。およそ 80 MB〜1.8 GB）も同じ画面にあります。ほかの国の地図は、大陸と国を選ぶ一覧から入手できます。大きい地図は、落とすのに 1 時間以上かかることがあります。Android 7.1 より前の端末では、標準のブラウザが証明書の警告を出して県別の地図を開けないことがあります。Firefox を使うか、パソコンで落として端末に送ってください。
2. 取り終わったら「取り込み」を押し、ファイル（`.map` か、中に `.map` のある `.zip`）を選びます。

- Wi-Fi を使い、終わるまで画面をつけたままにしてください。新しい Android では、画面を消すと大きいダウンロードが止まることがあります。
- 空き容量は、ファイルの 2〜3 倍を見てください。
- 端末でページを開けないときは、PC で取ってから端末へ送ってください。
- `.poi` ファイルは無くても使えます。入れると、営業時間などの詳しい情報も検索に出ます。

### 経路について

- 内蔵の経路さがしは、地図の中の道を使い、直線でおよそ 25 km までです。それより遠い目的地では、そのことを知らせて、目的地への直線を出します。メモリの少ない端末では、もっと手前で止め、目的地への直線を出すことがあります。
- もっと長い経路や、上り下りを知りたいときは、別のアプリ [BRouter](https://brouter.de/brouter/) とそのデータが要ります。
- 音声には、端末の読み上げのエンジンが要ります。

### 設計の対象

Android 4.4・5・6・7・8・9・10・11・12・13・14・15・16・17 で動くように作っています（KitKat・Lollipop・Marshmallow・Nougat・Oreo・Pie 以降）。APK は 1 本です。

| | |
|---|---|
| minSdk | 19（Android 4.4） |
| targetSdk | 36（Android 16） |

### 権限

| 権限 | 使う理由 |
|---|---|
| `ACCESS_FINE_LOCATION`・`ACCESS_COARSE_LOCATION` | 今いる場所を出し、道を案内する。断っても、地図と検索は使えます。 |
| `ACCESS_LOCATION_EXTRA_COMMANDS` | 「A-GPS 補助データ更新を実行」で、GPS の補助のデータの更新を Android に頼み、最初の位置を早く出す。そのとき Android 自身が通信することがあります。TrailPocket は通信しません。 |
| `FOREGROUND_SERVICE`・`FOREGROUND_SERVICE_LOCATION` | 画面を消したりアプリを離れたりしても、案内と記録を続ける。 |
| `POST_NOTIFICATIONS` | 案内しているあいだの通知（Android 13 以降）。 |

### 作者が確かめた範囲

| 機種 | Android | 確かめ方 | 何を確かめたか | 日付 |
|---|---|---|---|---|
| Vodafone VFD 200 | 5.1 | 実機 | 四国と関東の地図、速いズームと移動、東京の中の経路（東京駅から池袋まで約 12 秒） | 2026-11 |
| Vodafone VFD 200 | 5.1 | 実機 | 沖縄の県別の地図: 取り込み、海岸線と島の形、飲食店の検索、4.5 km の経路（約 10 秒） | 2026-12 |
| 京セラ KYT31 | 5.1 | 実機 | 東京の地図: 速い移動、駅とコンビニの検索、1.4 km と 19 km の経路。青森の県別の地図を通しで: アプリの一覧、Firefox（Fennec）でのダウンロード、取り込み、コンビニの検索、1.3 km の経路 | 2026-12 |
| ソニー Xperia Z5 Compact（SO-02H） | 7.0 | 実機 | 東京の地図: 検索と 1.3〜5 km の経路。英語の表示: ワシントン D.C.・ベルリン・キプロスでの検索と経路。言語の切り替え、移動の記録。屋外で電動自転車に乗り、画面を消して音声だけの GPS の案内、道を外れたときの引き直し。2 回目は、都内の住宅街のほとんど通ったことのない道を、音声だけで目的地まで。和歌山の県別の地図を通しで: アプリの一覧、Firefox（Fennec）でのダウンロード、取り込み、店の検索、7.1 km の自転車の経路。Chrome 101 では証明書の警告が出て落とせなかった | 2026-12 |
| ソニー Xperia XZ2 | 15（カスタム ROM） | 実機 | 北海道・東京・東京の島・神奈川・沖縄の県別の地図: 海岸線、店の検索、18 km までの経路、隣り合う地図を 1 枚と 2 枚で使ったとき | 2026-12 |
| Google Pixel 6 | 17 | 実機 | 青森の県別の地図: 取り込み、店の検索、1.9 km の徒歩の経路（位置は手で決めた）、メイン・地図データ・設定の画面の配置 | 2026-12 |
| Android のエミュレーター | 16 | エミュレーター | 青森の地図の取り込み、店の検索、2.7 km の経路、全部の画面の配置 | 2026-12 |

実機ではまだ確かめていないもの: Android 4.4・6・8〜14・16。

### 利用者の報告

| 機種 | Android | 結果 | 報告 | 日付 |
|---|---|---|---|---|
| — | — | — | — | — |

お使いの端末で動きましたか？ Issue の「動作の報告」か、<https://drawerdev.github.io/> のフォームで知らせてください。

### ビルド

必要なもの: JDK 21 と Android SDK（`local.properties` の `sdk.dir` か、環境変数 `ANDROID_HOME` で場所を指定）。

```sh
./gradlew assembleDebug
./gradlew test
./gradlew lint
```

APK は `app/build/outputs/apk/debug/app-debug.apk` にできます。
仕様は [SPECIFICATION.md](SPECIFICATION.md)、設計は [DESIGN.md](DESIGN.md) に書いています。
[tools/prefecture-maps](tools/prefecture-maps/README.md) は、日本の都道府県ごとの地図を作る道具です。

### 問題の報告

設定の一番下の「エラー報告をコピー」を押してから、
<https://github.com/drawerdev/trailpocket/issues> に書いてください。

セキュリティの問題は、公開の issue に書かず、[SECURITY.md](.github/SECURITY.md) の方法で知らせてください。

### ライセンス

GPL-3.0-or-later。[LICENSE](LICENSE) と [NOTICE](NOTICE) を見てください。
地図は [Mapsforge](https://github.com/mapsforge/mapsforge)（LGPL-3.0）で描いています。
地図のデータは © [OpenStreetMap contributors](https://www.openstreetmap.org/copyright)、Open Database License (ODbL) 1.0。

開発に AI を使っています。

### drawerdev のほかのアプリ

- [Mataoto](https://github.com/drawerdev/mataoto) — 眺めて楽しい音楽プレイヤー。古いスマホを音楽専用機に。（Android 5.0〜17。4.4 以前か、動作が重い 14 までの端末は [Mataoto Lite](https://github.com/drawerdev/mataotolite)）
- [Kurakagi](https://github.com/drawerdev/kurakagi) — 通信しない 2 段階認証（TOTP）。古い端末でも、新しい端末でも。（Android 2.1〜17）
- [HauntChat](https://github.com/drawerdev/hauntchat) — 古い端末でも、新しい端末でも使える AI チャット。無料で始められます。自分のキーも使えます。（Android 2.3〜17、BlackBerry 10）
- [PocketHop](https://github.com/drawerdev/pockethop) — iPhone も PC も、BlackBerry 10 も Windows Phone も、Android 1 台につながる。（Android 2.3〜17、BlackBerry 10）

一覧は <https://drawerdev.github.io/> にあります。

### 応援

気に入ったら、[OFUSE](https://ofuse.me/drawerdev) で drawerdev を応援できます（任意。アプリの機能は変わりません）。
