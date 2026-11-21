# T-0001 ナビ中の方位ボタン切替・アイコン表示と停止時の進行方向保持

- 起案: 監督AI / 承認: Owner 2026-11-20
- 実装担当: 外部AI（実装担当）
- 関連: `SPECIFICATION.md` §3.1・§3.3 / `AGENTS.md`

## 目的

ナビ中の 2 つの不具合を直す。
1. 方位ボタン（`btn_compass`）を一度押すと北固定のままヘディングアップへ戻せず、アイコンも変わらないため現在のモードが分からない。
2. 立ち止まって約 4.5 秒（`GPS_BEARING_HOLD_MS`）経つと、GPS 進行方位からコンパスセンサー（磁気偏角も未補正）へ勝手に切り替わり、止まるたびに地図が毎回少し左を向いてしまう。ナビ中に一度 GPS 進行方位を取得した後は、停止してもコンパスに切り替えず直前の GPS 進行方位を保持するようにし、あわせてコンパス利用時（非ナビ中・ナビ開始直後の移動前）も磁気偏角を補正して真北基準に揃える。

## 読むもの（これ以外は全読みしない）

- `AGENTS.md`
- `app/src/main/java/io/github/drawerdev/pathpocket/core/GeoMath.java`（角度・方位ヘルパー周辺）
- `app/src/test/java/io/github/drawerdev/pathpocket/core/GeoMathTest.java`
- `app/src/main/java/io/github/drawerdev/pathpocket/routing/NavigationSession.java`（`lastGpsBearing*`・`startNavigation`・`headingUp` 周辺）
- `app/src/main/java/io/github/drawerdev/pathpocket/ui/SvgIconCache.java`
- `app/src/test/java/io/github/drawerdev/pathpocket/ui/SvgIconCacheTest.java`
- `app/src/main/java/io/github/drawerdev/pathpocket/ui/MainActivity.java`（`btn_compass`・`btn_my_location`・`applyUiThemeStyling`・`applySheetState`・`beginNavigationWithSessionState`・`stopNavigation`・`onNavigationArrived`・`isGpsBearingFresh`・`getActiveHeadingDeg`・`onSensorChanged` 周辺）
- `app/src/main/res/values/strings.xml` / `app/src/main/res/values-ja/strings.xml`（`btn_compass`・`voice_*` 周辺）

## 範囲

- やること:
  1. **方位ボタンのトグル切替とアイコン表示（`MainActivity.java` / `SvgIconCache.java` / `strings.xml`・`values-ja/strings.xml`）**
     - ナビ中（`navSession.isNavActive()`）に `btn_compass` を押したとき、ヘディングアップ（進行方向を上）とノースアップ（北を上）をトグル切替する。
       - ヘディングアップ → ノースアップ: `navSession.setHeadingUp(false)`、`lastRenderedBearingDeg = 0f`、`mapController.resetNorth()`。
       - ノースアップ → ヘディングアップ: `navSession.setHeadingUp(true)`、`navSession.setFollowLocation(true)`、`updateCrosshairAndAnchorUi()`。手動基準点が無く現在地がある場合は現在地へ中央合わせし、有効な方位（`getActiveHeadingDeg()`）があればデッドバンドを待たず即座に `lastRenderedBearingDeg` 更新＋`mapController.setBearingDegrees(...)` を適用する。
       - 切替時に短い `Toast` で現在のモードを表示する（`btn_voice` と同じ流儀）。
     - 非ナビ中（`!navSession.isNavActive()`）の `btn_compass` は従来どおり北リセット（`setHeadingUp(false)` + `resetNorth()`）とし、見た目はノースアップ固定にする。
     - `btn_my_location` のクリック処理で無条件の `navSession.setHeadingUp(true)` をやめ、現在地追従・センタリングに専念させる（ナビ中かつ `isHeadingUp()` のときだけ向きを合わせる）。
     - `SvgIconCache` にヘディングアップ用アイコン定数（例: `ICON_COMPASS_HEADING`、上向きの塗りつぶし進行方向矢印）を追加し、既存の `ICON_COMPASS`（丸枠＋北針）と**図形（シルエット）だけで白黒 E-Ink・28dp 小画面でも区別できる**ようにする。
     - `MainActivity` に `updateCompassButtonUi()` を追加し、ヘディングアップ有効時（`navSession.isNavActive() && navSession.isHeadingUp()`）は `ICON_COMPASS_HEADING`（通常テーマ時は `pp_primary`、E-Ink 時は `pp_eink_fg`）、それ以外は従来の `ICON_COMPASS` を適用し、`contentDescription` も状態に合わせて更新する。
     - `updateCompassButtonUi()` を `applyUiThemeStyling()`・`applySheetState()`（ナビ開始/終了/到着/復元を網羅）・`btn_compass` / `btn_my_location` 押下時など状態変化の全経路から呼ぶ。
     - 追加する文字列リソースは `values/strings.xml`（英語）と `values-ja/strings.xml`（日本語）でキーを 1:1 一致させる。
  2. **ナビ停止時の GPS 進行方向保持とコンパス磁気偏角補正（`core/GeoMath.java` / `NavigationSession.java` / `MainActivity.java`）**
     - `core/GeoMath.java`（Pure Java、`android.*` 不使用）に次の 2 つを追加する:
       - `shouldPreferGpsBearing(boolean navActive, boolean hasGpsBearing, long gpsBearingElapsedMs, long nowElapsedMs, long nonNavHoldMs)`:
         - `!hasGpsBearing` なら `false`。
         - `navActive` なら `true`（ナビ中に取得済みの GPS 進行方位は、停止して時間が経ってもコンパスへ切り替えず保持する）。
         - `!navActive` なら `gpsBearingElapsedMs > 0L && (nowElapsedMs - gpsBearingElapsedMs) < nonNavHoldMs`（非ナビ中は従来通り直近 4.5 秒のみ GPS 方位、それ以外はコンパス）。
       - `applyMagneticDeclination(double magneticAzimuthDeg, double declinationDeg)`:
         - `magneticAzimuthDeg` が非有限なら `NaN`、`declinationDeg` が非有限なら `normalizeDegrees(magneticAzimuthDeg)`、それ以外は `normalizeDegrees(magneticAzimuthDeg + declinationDeg)`。
     - `NavigationSession.startNavigation()` で、ナビ開始時点で保持している `lastGpsBearingElapsedMs` が古い（現在時刻との差が `GPS_BEARING_HOLD_MS` 以上、または `<= 0`）場合は `hasLastGpsBearing = false` にクリアする（過去の移動の古い方位を次回のナビへ持ち越さないため。歩きながらナビ開始した場合は新鮮な GPS 方位をそのまま引き継ぐ）。
     - `MainActivity` の `isGpsBearingFresh(long nowElapsed)`（または `shouldPreferGpsBearing(long nowElapsed)` へ改名）を `GeoMath.shouldPreferGpsBearing(...)` ベースに置き換え、`getActiveHeadingDeg()` と `onSensorChanged()` の両方で同じ判定を使う。これにより、ナビ中に一度 GPS 進行方位を取得した後は、停止しても地図回転・現在地マーカー矢印ともにコンパスへ戻らず直前の GPS 進行方位を保つ。
     - コンパスを使う場面（非ナビ中、およびナビ開始直後のまだ移動していない間）でも真北基準に揃うよう、`MainActivity` で `android.hardware.GeomagneticField`（API 3+、完全オフライン）から磁気偏角を算出・キャッシュ（`onSensorChanged` 毎に生成しない。現在地、未測位時は地図中心または前回保存座標を使い、前回算出地点から 50 km 以上移動または一定時間経過時に再計算）し、`onSensorChanged` で `GeoMath.applyMagneticDeclination(...)` を適用してから `currentAzimuthDeg` を平滑化する。
  3. **単体テストの追加**
     - `GeoMathTest`: `shouldPreferGpsBearing`（ナビ中は経過時間が長くても `true`、未取得時は `false`、非ナビ中は `holdMs` 未満/以上で切替）と `applyMagneticDeclination`（西偏 `-7.8°`、東偏 `+15.0°`、0°/360° 境界跨ぎ、`NaN` 入力）。
     - `SvgIconCacheTest`: 追加したヘディングアップ用アイコンの SVG 生成とキャッシュキー区別。
- やらないこと:
  - 非ナビ中の地図回転（ヘディングアップ）有効化
  - GPS 進行方位の採用条件（`speedMps >= 0.7f`・`acc <= 35f`）の変更
  - `AndroidManifest.xml` の権限追加（`INTERNET` は絶対に追加しない）、外部依存の追加、リファクタリング

## 触ってはいけない箇所

- `NOTICE`、`LICENSE`、`README.md`、`SPECIFICATION.md`、`DESIGN.md`、`AGENTS.md`
- `app/build.gradle`、Gradle ラッパー、`AndroidManifest.xml`
- `NavigationEngine.java`・`RoadGraphRouter.java` など経路計算・案内ロジック
- `core/` パッケージへの `android.*` / `org.mapsforge.*` import 追加

## 実装上の制約

- Pure Java（Java 8 構文まで。ラムダ式・メソッド参照・`java.util.stream`・`java.time` 不使用）、Android 標準 View のみ。
- 変更・追加ファイル先頭の `SPDX-License-Identifier: GPL-3.0-or-later` を維持する。
- コード・コメント・リソース・REPORT に AI ツール名、PC のユーザーパス、個人情報を書かない。
- git のブランチ作成・コミット・push は行わない（`master` の作業ツリー変更と REPORT 作成で止まる）。

## 受け入れ基準（全部満たしたら完了）

- [ ] ナビ中に `btn_compass` を押すたびに「ヘディングアップ ⇔ ノースアップ（北固定）」が切り替わり、戻せること
- [ ] `btn_compass` のアイコンと `contentDescription` がモードに応じて変わり（通常テーマ・E-Ink テーマ両対応）、ナビ開始/終了/到着/画面回転後も状態と一致すること
- [ ] `btn_my_location` を押しても、北固定モードが勝手に解除されないこと
- [ ] ナビ中に GPS 進行方位を取得した後は、停止して 4.5 秒以上経ってもコンパスへ切り替わらず直前の GPS 進行方位が維持されること（また、ナビ開始時に古い GPS 方位を持ち越さないこと）
- [ ] コンパス使用時（非ナビ中・ナビ開始直後の移動前）も `GeomagneticField` による磁気偏角補正が適用され、`onSensorChanged` 毎にインスタンス再生成していないこと
- [ ] `values/strings.xml` と `values-ja/strings.xml` のキーが一致していること
- [ ] 以下の検証コマンドがすべて成功すること:
  - `.\gradlew.bat test`
  - `.\gradlew.bat assembleDebug`
  - `.\gradlew.bat lintDebug`

## 報告

`docs/reports/T-0001-nav-compass-heading-fixes.md` に以下の項目で報告書を作成し、コミットせずに止まる（AI ツール名・PC パス・個人情報は書かない）。
- 実装日付・状態（完了 / 一部完了 / 停止）
- 変更したファイル一覧と要約
- 受け入れ基準ごとの確認結果
- 検証コマンド（`test` / `assembleDebug` / `lintDebug`）の実出力要約
- `git diff` 自己確認結果（範囲外変更・デバッグ出力・秘密情報なし）
- 気づいた点・仕様との食い違い（あれば）
