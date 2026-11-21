# T-0002 ナビ中の前方視界オフセットと通常時ボタンサイズ調整

- 起案: 監督AI / 承認: Owner 2026-11-20
- 実装担当: 外部AI（実装担当）
- 関連: `SPECIFICATION.md` §3.1・§3.3・§3.4 / `DESIGN.md` §5.1 / `AGENTS.md`

## 目的

ナビ中と通常時の 2 つの UI の使いづらさを直す。
1. **ナビ中の現在地位置（前方視界の確保）**: ナビ開始時・追従中に現在地が画面のど真ん中に置かれるため、進行方向の経路の先が見づらい。ヘディングアップでのナビ追従時は現在地を可視地図の下側（約 72% の位置）へ配置し、前方の経路を広く見渡せるようにする。
2. **通常時・共通ボタンのサイズ改善と設定化**: 現行の検索バー・チップ・地図操作ボタン・ボトムシートのボタンが小さく押しづらい。一般的な地図アプリ（Material 基準: 現在地 56dp・丸ボタン/検索バー 48dp・チップ 36dp）を「標準」の既定サイズとし、アプリ内設定で「小 / 標準 / 大」を切り替えられるようにする（`240×320` QVGA 崩れ防止を維持）。

## 読むもの（これ以外は全読みしない）

- `AGENTS.md`
- `app/src/main/java/io/github/drawerdev/pathpocket/core/GeoMath.java`
- `app/src/test/java/io/github/drawerdev/pathpocket/core/GeoMathTest.java`
- `app/src/main/java/io/github/drawerdev/pathpocket/map/MapCanvasController.java`（`setCenter*`・`fitPointsInViewport`・`resetNorth`・`setBearingDegrees` 周辺）
- `app/src/main/java/io/github/drawerdev/pathpocket/data/AppPrefs.java`
- `app/src/main/java/io/github/drawerdev/pathpocket/ui/SettingsActivity.java`
- `app/src/main/res/layout/activity_settings.xml`
- `app/src/main/res/layout/activity_main.xml`
- `app/src/main/res/drawable/bg_search_bar.xml` / `bg_chip.xml` / `bg_chip_selected.xml` / `bg_rec_active.xml`
- `app/src/main/java/io/github/drawerdev/pathpocket/ui/MainActivity.java`（`onCreate`・`captureBaseInsetsLayoutMetrics`・`applyMainInsets`・`applySmallScreenAdjustments`・`applyUiThemeStyling`・`updateCompassButtonUi`・`updateVoiceButtonUi`・`updateModeButtons`・`applySheetState`・`btn_my_location`・`btn_zoom_*`・`onKeyDown`・`onCompassButtonClicked`・`centerOnActiveOriginForNav`・`beginNavigationWithSessionState`・`stopNavigation`・`onNavigationArrived`・`onLocationUpdated`・`applyHeadingRotation`・`onActivityResult` 周辺）
- `app/src/main/res/values/strings.xml` / `app/src/main/res/values-ja/strings.xml`

## 範囲

- やること:
  1. **ナビ中の前方視界オフセット（`core/GeoMath.java` / `MapCanvasController.java` / `MainActivity.java`）**
     - **重要（実装方式）**: `MapView.setMapViewCenterY(...)` は**使わない**（Mapsforge 0.25.0 の `ROTATION_MATRIX` ではフレームバッファ自体を平行移動するため、低メモリ用の `overdraw 1.01〜1.03` で画面上端に空白帯が出るとともに `fromPixels` もずれる）。既存の `fitPointsInViewport()` と同じく、**カメラ中心座標（`LatLong`）をメルカトルピクセル空間で進行方向へずらす方式**で実装する。
     - `core/GeoMath.java`（Pure Java、`android.*` 不使用）に以下を追加する:
       - `computeNavCameraShiftPx(int viewHeightPx, int topInsetPx, int bottomInsetPx, boolean headingUp)`:
         - `viewHeightPx <= 0` または可視高さ `visibleH = viewHeightPx - safeTop - safeBottom <= 0` なら `0.0`（`safeTop` は `[0, viewHeightPx / 2]`、`safeBottom` は `[0, viewHeightPx - safeTop - 1]` へクランプ）。
         - `headingUp == true` のとき目標 Y を `safeTop + visibleH * 0.72`、`headingUp == false`（ナビ中の北固定）のとき `safeTop + visibleH * 0.50` とし、`targetY - viewHeightPx * 0.5` を返す。
       - `computeLookAheadPixelDelta(double upBearingDeg, double shiftPx)`:
         - 入力が非有限または `shiftPx == 0.0` なら `{0.0, 0.0}`。
         - 画面上方向の方位角 `upBearingDeg` に対し、メルカトルピクセルの移動量 `{ shiftPx * sin(rad), -shiftPx * cos(rad) }` を返す（`0°` で北＝`-Y`、`90°` で東＝`+X`）。
       - `computeInitialRouteBearingDeg(double originLat, double originLon, List<double[]> trackPoints, double fallbackDestLat, double fallbackDestLon)`:
         - 起点から最寄りの経路点以降で `15 m` 以上先の点があればその方位を返し、無ければ目的地への方位を返す（座標不正時は `Double.NaN`）。
     - `MapCanvasController.java` に `setCenterForNavigation(double lat, double lon, int targetZoom, float upBearingDeg, double shiftPx, boolean applyRotation)` を追加する:
       - **ズーム計算順の注意**: `targetZoom > 0` の場合は `zoomLevelMin`〜`zoomLevelMax` にクランプした **`effectiveZoom` を使って** `MercatorProjection.getMapSize((byte) effectiveZoom, tileSize)` を求め、その縮尺で `(dx, dy)` を加算して `shiftedLat` / `shiftedLon` を算出してから `setCenterAndZoom(shiftedLat, shiftedLon, targetZoom)` を呼ぶ（旧ズームでずらしてからズーム変更すると画面上のずれ量が倍・半分に狂うため）。
       - ピクセル X/Y は `[0, mapSize]`、緯度は `[-85.0, 85.0]` にクランプする。`applyRotation == true` かつ `upBearingDeg` が有限なら `setBearingDegrees(upBearingDeg)` も適用する。
     - `MainActivity.java`:
       - ナビ中の可視インセット（`topContainer` / `bottomSheetScroll` の現在高さ）からシフト量を求め、ナビ追従中（`navSession.isNavActive() && navSession.isFollowLocation()`）は常にオフセット付きでセンタリングする共通ヘルパー（例: `centerCameraOnPoint(lat, lon, targetZoom, applyRotation)` / `recenterForActiveNavIfFollowing()`）を用意する。
       - **ナビ開始時（`beginNavigationWithSessionState()`）**:
         - `getActiveHeadingDeg()` が `NaN`（コンパス未搭載・未取得）の場合は `GeoMath.computeInitialRouteBearingDeg(...)` で経路初期方位を求め、即座に回転＋前方視界オフセットを適用する。
         - `searchBarPanel` 非表示・`navBannerPanel` 表示・`sheetCollapsed = true` の直後はビュー高さが未確定のため、同期適用に加えて `mapView.post(...)` でもレイアウト確定後に再センタリングする（ナビ実行中かつ追従中のままのときのみ）。
       - **回転・更新・操作との連動**:
         - `applyHeadingRotation(bearingDeg)`: 方位を更新した際、ナビ中かつヘディングアップ追従中なら新方位に合わせてカメラ中心も同時に更新し、現在地マーカーが画面中央の周りを振り回されないようにする。
         - `onLocationUpdated`・`btn_my_location`・`btnAnchorUseGps`・`useGpsInsteadOfManual`・`onCompassButtonClicked`（ヘディングアップ ⇔ ノースアップ双方の切替時）・`onCreate` のナビ状態復元時にも同ヘルパーを使う。
         - ナビ追従中のズーム操作（`btn_zoom_in` / `btn_zoom_out` / 音量キー `onKeyDown`）直後に `recenterForActiveNavIfFollowing()` を呼び、現在地の画面縦位置を保つ。
         - `stopNavigation()`・`onNavigationArrived()` で `resetNorth()` した際、追従中かつ現在地があればオフセット無しの現在地へ戻す。
  2. **通常時・共通ボタンのサイズ改善とアプリ内設定（`core/UiButtonSize.java` / `AppPrefs.java` / `SettingsActivity.java` / `MainActivity.java` / XML・リソース）**
     - `core/UiButtonSize.java`（Pure Java、`android.*` 不使用）を新設し、3 段階プリセット（`SIZE_COMPACT = "compact"`、`SIZE_STANDARD = "standard"`［既定］、`SIZE_LARGE = "large"`）と `resolve(String preset, float screenWidthDp, float screenHeightDp)` を定義する。
     - 各サイズの基準値（dp / sp）:
       | UI 要素 | `compact`（小） | `standard`（標準・既定） | `large`（大） | 極小 QVGA 上限（`min(w,h)<=280dp` または `h<360dp`） |
       |---|---:|---:|---:|---:|
       | 現在地 (`btn_my_location`) / アイコン | 40dp / 20dp | 56dp / 24dp | 64dp / 28dp | 32dp / 16dp |
       | 右側丸ボタン (`btn_compass`, `btn_voice`, `btn_zoom_in`, `btn_zoom_out`) / アイコン | 36dp / 18dp | 48dp / 22dp | 56dp / 26dp | 28dp / 15dp |
       | 誤タッチ防止 (`btn_touch_lock`) / アイコン | 34×32dp / 15dp | 44×44dp / 20dp | 52×52dp / 24dp | 28×28dp / 14dp |
       | 左側ピル (`btn_gpx_rec`, `btn_set_anchor_center`) 高さ / 文字 | 32dp / 11sp | 40dp / 13sp | 46dp / 14sp | 28dp / 10sp |
       | 検索バー (`search_bar_row`) 最小高さ / 文字 | 38dp / 14sp | 48dp / 15sp | 56dp / 16sp | 36dp / 13sp |
       | 検索バー左右ボタン (`btn_menu`, `btn_clear_selection`) / アイコン | 34dp / 18・15dp | 44dp / 22・18dp | 50dp / 24・20dp | 32dp / 16・14dp |
       | カテゴリチップ (`chip_*`) 高さ / 文字 / 左右余白 | 28dp / 12sp / 10dp | 36dp / 13sp / 12dp | 42dp / 14sp / 14dp | （`h<360dp` で非表示） |
       | シート開閉・閉じる (`btn_sheet_collapse`, `btn_sheet_close`) / アイコン | 28dp / 16・15dp | 40dp / 20・18dp | 46dp / 22・20dp | 28dp / 15・14dp |
       | シート移動手段 (`btn_mode_walk`, `btn_mode_bike`) 高さ / アイコン | 30dp / 18dp | 40dp / 22dp | 46dp / 25dp | 30dp / 17dp |
       | シート主要ボタン (`btn_route_calc`, `btn_nav_toggle`, `btn_bookmark_toggle`) 高さ / 文字 | 32dp / 12sp | 42dp / 13sp | 48dp / 14sp | 32dp / 11sp |
       | シート補助・ミニナビ (`btn_sheet_mini_nav`, `btn_sheet_here`, `btn_sheet_anchor`, `btn_sheet_reverse`, `btn_sheet_edit_bookmark`) 高さ / 文字 | 28dp / 11sp | 36dp / 12sp | 42dp / 13sp | 28dp / 10sp |
       | バナー内ボタン (`btn_spotlight_list`, `btn_spotlight_clear`, `btn_location_settings`, `btn_anchor_use_gps`, `btn_open_data_manager`) 高さ / 文字 | 28dp / 11sp | 36dp / 12sp | 42dp / 13sp | 26dp / 10sp |
     - 画面サイズ保護フラグ:
       - `hideChips = (screenHeightDp < 360f)`
       - `hideZoomButtons = (Math.min(screenWidthDp, screenHeightDp) <= 320f || screenHeightDp <= 440f)`（横画面・`320×480`・QVGA ではズーム `+/-` を隠してピンチ・音量キーに任せ、他ボタンの重なりや切れを防ぐ。一方で `320×480` では極小クランプをかけずユーザー設定の「小 / 標準 / 大」を反映する）。
       - `compactTopPadding = (Math.min(screenWidthDp, screenHeightDp) <= 280f || screenHeightDp < 360f)`
     - `AppPrefs.java`: `KEY_BUTTON_SIZE = "button_size"`（既定: `UiButtonSize.SIZE_STANDARD`）の getter / setter を追加する（未知値は `SIZE_STANDARD` へフォールバック）。
     - `activity_settings.xml`・`SettingsActivity.java`: テーマ選択（`rg_theme_mode`）の直下にボタンサイズ選択の `RadioGroup`（`rg_button_size`: 小 / 標準 / 大）を追加し、変更時に `AppPrefs.setButtonSize(...)`・`hasChanges = true`・`setResult(RESULT_OK)` を行う。
     - `MainActivity.java`:
       - 既存の `applySmallScreenAdjustments()` を `applyButtonSizeStyling()` へ置き換え、解決済み `UiButtonSize` に応じて各ビューの `LayoutParams`・`minHeight`・`padding`・`textSize`・表示/非表示を更新する。
       - **インセット二重加算の防止**: `captureBaseInsetsLayoutMetrics()` は `onCreate()` でインセット適用前に 1 回だけ呼び、`applyButtonSizeStyling()` では `topBasePadT` / `topBasePadB` のみ調整して `applyMainInsets()` を呼ぶ（設定画面から戻った際に `insetT` が二重加算されないようにする）。
       - `applyUiThemeStyling()`・`updateCompassButtonUi()`・`updateVoiceButtonUi()`・`updateModeButtons()`・`applySheetState()` の `SvgIconCache` 呼び出しで固定値を使わず、現在の `UiButtonSize` のアイコンサイズ（dp）を参照する。
       - `onActivityResult(REQ_SETTINGS, RESULT_OK, ...)` で `applyButtonSizeStyling()` → `applyUiThemeStyling()` を呼び、設定変更を即座に反映する（ナビ追従中ならレイアウト後に再センタリング）。
     - `bg_search_bar.xml`（角丸 `24dp`）・`bg_chip.xml` / `bg_chip_selected.xml` / `bg_rec_active.xml`（角丸 `18dp`）を調整し、標準・大サイズでも自然な角丸を保つ。
     - `values/strings.xml`・`values-ja/strings.xml` に設定見出し・選択肢の文字列を 1:1 のキーで追加する（UI 文言に他社製品名を書かない）。
  3. **単体テストの追加**
     - `GeoMathTest`: `computeNavCameraShiftPx`（ヘディングアップ約 72%・ノースアップ 50%・インセット大小・0/負値入力）、`computeLookAheadPixelDelta`（0°/90°/180°/270°・0 シフト・NaN）、`computeInitialRouteBearingDeg`（通常ルート・15m 未満点のスキップ・空ルート時の目的地フォールバック）。
     - `UiButtonSizeTest`: `compact < standard < large` の単調増加、null/未知値の `standard` フォールバック、通常画面（`360×800`）・`320×480`（プリセット反映＋ズームボタン非表示）・横画面（`640×360`）・QVGA（`240×320` でクランプ＋チップ/ズーム非表示）。
- やらないこと:
  - `MapView.setMapViewCenterY(...)` の利用や `overdrawFactor` の引き上げ
  - 非ナビ中（通常地図閲覧時）のカメラ前方オフセット
  - `SearchActivity`・`DataManagerActivity` のボタン全面変更
  - `AndroidManifest.xml` の権限追加（`INTERNET` 厳禁）、外部依存の追加、無関係なリファクタリング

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

- [ ] ナビ開始時・ヘディングアップ追従中に、現在地が可視地図の下側（約 72% 位置）へ配置され、進行方向の経路の先が広く見えること（`setMapViewCenterY` 未使用で上端空白帯が出ないこと）
- [ ] コンパス未取得のままナビ開始した場合でも、経路の初期方向へ向き・前方視界オフセットが効くこと
- [ ] ナビ中の回転・位置更新・ズーム操作・方位ボタン切替・現在地ボタン押下で現在地位置が正しく維持/復帰し、ナビ終了・到着時にオフセットが解除されること
- [ ] 通常時の各ボタンが既定（「標準」）で押しやすい大きさになり、アイコン・文字・角丸のバランスが崩れないこと
- [ ] 設定画面からボタンの大きさ（小 / 標準 / 大）を切り替えられ、戻った直後に地図画面へ反映されること（インセット二重加算が起きないこと）
- [ ] `240×320`（QVGA）・`320×480`・横画面でもボタンの画面外切れや重なりが起きないこと
- [ ] `values/strings.xml` と `values-ja/strings.xml` のキーが 1:1 一致していること
- [ ] 以下の検証コマンドがすべて成功すること:
  - `.\gradlew.bat test`
  - `.\gradlew.bat assembleDebug`
  - `.\gradlew.bat lintDebug`

## 報告

`docs/reports/T-0002-nav-lookahead-and-button-sizing.md` に以下の項目で報告書を作成し、コミットせずに止まる（AI ツール名・PC パス・個人情報は書かない）。
- 実装日付・状態（完了 / 一部完了 / 停止）
- 変更したファイル一覧と要約
- 受け入れ基準ごとの確認結果
- 検証コマンド（`test` / `assembleDebug` / `lintDebug`）の実出力要約
- `git diff` 自己確認結果（範囲外変更・デバッグ出力・秘密情報なし）
- 気づいた点・仕様との食い違い（あれば）
