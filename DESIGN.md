# TrailPocket 詳細設計書 v1.2 — 散歩・サイクリング・防災向け軽量2Dオフライン地図＆ナビ

> **文書ステータス**: 詳細設計書 v1.2（実装基準書・Phase 5 差別化仕様統合版）  
> **作者 / Maintainer**: `drawerdev`  
> **ライセンス**: `GPL-3.0-or-later`  
> **設計方針**: `BRIEF.md`（試作共通規約）に完全準拠し、通信権限ゼロ（完全オフライン）・AndroidX / Google Play 開発者サービス不使用・Pure Java（Java 8 構文上限）・Android 標準 View + XML（240×320 QVGA 対応）で構成する散歩・サイクリング・デジタルデトックス・非常時向け軽量オフライン地図アプリ。

---

## 1. プロジェクト位置づけ・基本仕様・規約準拠見直し点

### 1.1 `BRIEF.md` 確認に基づく設計見直し事項（v1.0 → v1.1）

| 項目 | v1.0 での問題点 | v1.1 での修正内容 |
| :--- | :--- | :--- |
| **通信と権限** | アプリ内ダウンローダー・任意オンライン検索/経路 API により `INTERNET` 権限を前提としていた | **通信機能・`INTERNET` 権限を完全削除**。地図/POI/GPX は SAF 取り込み（または LAN 転送経由）、経路は BRouter AIDL（ローカル IPC）で完結させ、権限を位置情報（＋API 33+ 通知）のみに最小化 |
| **最小画面サイズ** | 想定最小画面を `480×800〜` としていた | **`240×320`（QVGA）** でも崩れないレイアウトに再設計（狭小画面での検索バー省スペース化・チップ折畳み・ボトムシート `ScrollView` 保護） |
| **Java 構文上限** | JDK 17 コンパイル表記のみで Java 8 制約が曖昧だった | `sourceCompatibility` / `targetCompatibility` を **`JavaVersion.VERSION_1_8`** に固定し、`java.time` / `java.util.stream` 等を全面禁止 |
| **依存ライブラリ** | Maven Central 準拠・AndroidX 非混入の検証が未記載だった | `org.mapsforge:*:0.25.0`（Java 8 バイトコード・LGPL-3.0）＋ `com.caverock:androidsvg:1.4`（Apache-2.0）のみ使用し、推移的依存に AndroidX / Support / Play Services が含まれないことを Maven POM で事前確認済み |
| **匿名・禁止表現** | ローカルユーザーパスへのリンクが含まれていた | PC ユーザー名・ローカル絶対パス・AI 関連名称を一切排除 |
| **試作外項目** | 署名番号・リリース手順・情報画面等を含み得る記述があった | `BRIEF.md`「今はしなくてよいこと」に従い試作スコープから除外（`local.properties` / 署名鍵は入れない） |

### 1.2 基本仕様

| 項目 | 設計仕様 |
| :--- | :--- |
| **アプリ名** | **TrailPocket**（2026-11-16 に PathPocket から改名。パッケージ名・クラス名 `PathPocketApp`・テーマ名・署名の値 `PATHPOCKET_*` は旧名のまま） |
| **applicationId / namespace** | `io.github.drawerdev.pathpocket` |
| **ライセンス** | **GPL-3.0-or-later**（`SPDX-License-Identifier: GPL-3.0-or-later`） |
| **対応 OS 範囲** | `minSdkVersion 21`（Android 5.0）〜 `compileSdkVersion 36` / `targetSdkVersion 36`（Android 16）<br>※ Phase 0 で `minSdk 19` ビルド互換性も検証し、問題無ければ `19` まで対応検討 |
| **想定最小ハードウェア** | **画面 240×320（QVGA）**、OpenGL ES 2.0 止まりまたは GPU 非依存、RAM 1GB〜 |
| **言語・UI 方式** | **Java（Java 8 構文上限）のみ**、Android 標準 View + XML（`android.widget.*`）。Kotlin / Jetpack Compose 不使用 |
| **外部依存ライブラリ** | Maven Central のみ：`org.mapsforge:mapsforge-map-android:0.25.0`、`mapsforge-themes:0.25.0`、`mapsforge-poi-android:0.25.0`（`androidsvg:1.4` を推移的に含む）。AndroidX / Support / Play Services 完全不使用 |
| **テスト依存** | PC 単体テスト用 `testImplementation 'junit:junit:4.13.2'` のみ |
| **目標 APK サイズ** | **10 MB 以下**（単一 APK、ネイティブ `.so` 同梱なし） |
| **権限（最小限）** | `ACCESS_FINE_LOCATION`、`ACCESS_COARSE_LOCATION`、`FOREGROUND_SERVICE` / `FOREGROUND_SERVICE_LOCATION`（API 34+）、`POST_NOTIFICATIONS`（API 33+）。**`INTERNET` 権限は付与しない** |
| **多言語化** | `res/values/strings.xml`（英語デフォルト）、`res/values-ja/strings.xml`（日本語）。ハードコード禁止 |

### 1.3 やらないこと（Non-Goals）

* インターネット通信（オンライン検索、地図ダウンロード、外部 API 通信、解析・追跡）
* 自動車カーナビ（渋滞回避、車線レーン案内、VICS）
* 電車・バスの乗換案内（GTFS 時刻表）
* オフラインでの「丁目・番・号」ピンポイント住所検索（駅・観光地・町名検索＋手動ピン止めで運用）

---

## 2. 描画エンジン設計とパフォーマンス最適化

### 2.1 Mapsforge 2D `Canvas` 採用と抽象化

* **採用モジュール（Maven Central 確認済み・Java 8 バイトコード・AndroidX ゼロ）**:
  * `org.mapsforge:mapsforge-map-android:0.25.0`（推移：`mapsforge-map-reader`, `mapsforge-map`, `mapsforge-core`, `com.caverock:androidsvg:1.4`）
  * `org.mapsforge:mapsforge-themes:0.25.0`
  * `org.mapsforge:mapsforge-poi-android:0.25.0`（推移：`mapsforge-poi`, `mapsforge-core`）
* **2D `Canvas` 基準の利点**:
  1. Organic Maps（PR #10256）が切り捨てた OpenGL ES 2.0 以下の GPU 機でも GPU ドライバ不具合やコンテキストロストなしで安定動作する。
  2. ネイティブ `.so` 不要で単一 APK サイズを極小に保てる。

### 2.2 動作軽量化の 5原則

1. **軽量独自レンダーテーマ (`pocket_light.xml` / `pocket_dark.xml`)**:
   - 高精細登山テーマ（等高線・建物影・密集アイコン）を使わず、道路・歩道・自転車道・駅・公園・水域を視認性高くシンプル配色で描画。マイナーな建物輪郭・小ラベルは高ズームのみに限定し CPU 負荷を抑える。
2. **`Bitmap.Config.RGB_565` 強制**:
   - タイルキャッシュのメモリ使用量を `ARGB_8888` 比で半減し、低 RAM 端末の GC 停止を防ぐ。
3. **マルチスレッドタイル生成の適正化**:
   - Mapsforge 0.25 のスレッドプール設定を端末コア数に合わせて調整。
4. **動的キャッシュ上限管理**:
   - `ActivityManager.getMemoryClass()` に応じてキャッシュ上限を制限し、`onLowMemory()` / `onTrimMemory()` で解放する。
5. **ヘディングアップ回転の負荷抑制**:
   - 方位変化の閾値（3〜5度）および GPS 更新間隔で更新を間引き、静止時の無駄な再描画を行わない。

---

## 3. ストレージ・データ取り込み設計（通信ゼロ前提）

| データ種別 | 拡張子 | 用途 | 取り込み方法 |
| :--- | :--- | :--- | :--- |
| **ベクタ地図** | `.map` | Mapsforge 地図描画 | SAF (`ACTION_OPEN_DOCUMENT`) / 他アプリ共有 (`ACTION_VIEW`) から正本領域へコピー |
| **オフライン POI** | `.poi` | 駅・観光地・町名・コンビニ検索 | 同上 |
| **経路データ** | `.rd5` | BRouter 用道路グラフ | BRouter アプリ側で管理（本アプリは IPC で利用） |
| **GPX トラック** | `.gpx` | 歩行/走行ログ、インポート経路 | インポート読込および記録保存・エクスポート |

* **正本格納先**: `Context.getExternalFilesDir(null)` 配下（`maps/`, `poi/`, `gpx/`）。SD カード利用可能時は `getExternalFilesDirs(null)` により選択可。Android 11+ Scoped Storage 下でも追加ストレージ権限なしで `java.io.File` 実パスとして高速に開ける。

---

## 4. オフライン検索と手動ピン止め設計

1. **検索対象**:
   - マイピン / ブックマーク（最優先表示）
   - `.poi` DB 内の駅（`railway=station`）、観光名所・寺社・公園・山頂、コンビニ・トイレ・駐輪場、市区町村・町名ノード（`place=city/town/suburb/neighbourhood`）
2. **Android SQLite 互換検索（日本語対応）**:
   - OS 標準 SQLite は API 24 未満で FTS5 非対応、`trigram` も SQLite 3.34.0 以上が必要なため、**標準 SQLite のみで確実に動く `LIKE '%検索語%'` ＋ 地図中心からの距離順ソート（上位 50件）** を基本実装とし、APK 肥大化を防ぐ（FTS テーブルが存在し利用可能な端末では補助的に活用可能）。
3. **手動ピン止め（長押しドロップピン）**:
   - 地図上の長押しで即座にピンを配置し、最寄り POI 名・現在地からの直線距離を表示してボトムシートを開く。

---

## 5. Google マップ風 UI/UX（240×320 QVGA 対応）＆ BRouter ナビ設計

### 5.1 240×320 (QVGA) 対応レスポンシブ配置

240×320 画面（`120dpi` で `320dp` 未満相当、または `160dpi` で `240dp × 320dp`）では余白過多な固定高さバーは地図領域を潰すため、以下のルールを厳守する。

* **検索バー**: 高さ `36dp〜40dp` 相当に抑え、狭小画面では左メニュー・入力欄・クリアボタンのみを 1行に収める。
* **カテゴリチップ**: 通常画面では検索バー直下に `HorizontalScrollView` で表示するが、高さが `360dp` 未満の極小画面では検索画面（`SearchActivity`）内へ収納し、地図領域を **画面高さの 60% 以上** 確保する。
* **ボトムシート**: 内部を `ScrollView` で囲み、ボタン折り返し・テキスト省略（`ellipsize="end"`）により 240px 幅でもボタンが画面外に切れないようにする。
* **右下の現在地・コンパスボタン**: `36dp〜40dp` の省スペースボタンとし、ボトムシート展開時は重ならないよう自動退避または上寄せする。

### 5.2 経路計算の 2段階オフラインフォールバック

`INTERNET` 権限を持たない完全オフライン構成のため、経路計算は次の 2段階で確実に動作させる。

1. **Tier 1: BRouter AIDL 連携（`btools.routingapp` / `IBRouterService.aidl`）**:
   - パラメータ：`lonlats`（`lon1,lat1|lon2,lat2`）、`v`（`foot` / `bicycle`）、`fast`（`1` / `0`）、`turnInstructionMode`（`3` = OsmAnd-style）。
   - 返却された GPX 内のターン指示ノードを `GpxCodec` で解析し、曲がり角の矢印・距離・案内テキストを生成する。
   - **距離ガード**: 直線 80 km 超は計算遅延・60秒タイムアウト警告を表示。
2. **Tier 2: 直線ガイド＆ GPX トラック追従（BRouter 未導入・データ無し時）**:
   - 目的地ピンへの直線距離・コンパス方位角・案内矢印を表示。保存済みまたは取り込んだ GPX トラックの追従案内もオフライン単体で完結する。

### 5.3 ナビ中の挙動

* **上部ターンバナー**: ナビ開始時に検索バーが案内バナー（例：`↱ 120m先 右折`）へ切り替わる。
* **音声案内**: Android 標準 `android.speech.tts.TextToSpeech` を使用し、200m 手前・30m 手前で読み上げ（TTS 未導入環境では無音・視覚案内のみで安全継続）。
* **スマート・リルート**: ルート線から **50m 以上** 逸脱した状態が **5秒以上** 継続した場合のみ再計算を発火し、前回再計算から **15秒のクールダウン** を設けて旧端末の連続フリーズを防ぐ。

---

## 6. パッケージ構造と API 世代別互換設計

### 6.1 パッケージ構成

```text
io.github.drawerdev.pathpocket
├── PathPocketApp.java
│
├── core/                               // ★ Pure Java 層（android.* インポート完全禁止・gradlew test 対象）
│   ├── GeoMath.java                    // Haversine 距離、点と線分の最短距離、方位角
│   ├── TurnCue.java                    // ターン指示モデル（種別、座標、距離、ヒント文字列）
│   ├── GpxCodec.java                   // GPX 1.1 読込・書出・BRouter ターン指示解析
│   ├── SearchScorer.java               // 名前一致度＋距離スコアランキング
│   ├── BookmarkItem.java               // ブックマークモデル
│   ├── JsonCodec.java                  // 外部依存ゼロ軽量 JSON エンコーダ/デコーダ
│   ├── OsmPoiFormatter.java            // OSM タグ整形・ユーティリティバッジ抽出
│   ├── PlusCodeCodec.java              // Open Location Code 解析・生成
│   ├── SpotlightProfile.java           // 5大目印スポットライト用タグ定義
│   ├── FixSelector.java                // プロバイダ横断の位置採用規則・手動位置判定
│   ├── LocationFreshness.java          // 位置の経過時間（2分超で古い扱い）・ソース状態
│   ├── LocationStatus.java             // 位置状態バナー判定（設定無効・探索中・粗い・手動）
│   ├── LocationFilter.java             // 監視対象プロバイダ・要求間隔・静止描画間引き
│   ├── Origin.java                     // 検索・距離・経路の起点決定規則
│   ├── TrackRecordPolicy.java          // GPX 軌跡記録の精度・移動距離フィルタ
│   └── RoadGraphRouter.java            // Pure Java A* 道路網ルーター（交差点ノード＋プリミティブ配列）
│
├── map/                                // ★ Mapsforge 描画・軽量テーマ・オーバーレイ層
│   ├── MapCanvasController.java
│   └── ThemeAssets.java
│
├── search/                             // ★ オフライン POI 検索・ブックマーク保存層
│   ├── PoiDbReader.java
│   ├── BookmarkStore.java
│   ├── MapFileSearcher.java
│   └── SearchCoordinator.java
│
├── routing/                            // ★ BRouter IPC・内蔵ルーター・ナビ状態機械・音声・通知サービス
│   ├── BRouterClient.java
│   ├── MapFileRouter.java
│   ├── NavigationEngine.java
│   ├── NavigationSession.java
│   ├── VoiceSpeaker.java
│   └── NavigationForegroundService.java
│
├── data/                               // ★ SAF 取り込み・ストレージ解決・設定・クラッシュ記録
│   ├── AppPrefs.java
│   ├── CrashLogger.java
│   ├── StorageLocator.java
│   └── FileImporter.java
│
├── compat/                             // ★ VerifyError 回避用 API 世代別隔離クラス
│   ├── ApiCompat.java
│   ├── Api19Saf.java
│   ├── Api19LocationRequest.java       // 高精度の位置要求（API 19–30、隠しメソッド）
│   ├── Api19GpsStatus.java             // 衛星の数（API 19–23）
│   ├── Api20Insets.java
│   ├── Api21Tts.java
│   ├── Api23Permission.java
│   ├── Api24GnssStatus.java            // 衛星の数（API 24+）
│   ├── Api26Notification.java
│   ├── Api28Cutout.java
│   ├── Api30Insets.java
│   ├── Api31LocationRequest.java       // 高精度の位置要求（API 31+）
│   ├── Api33Back.java                  // 戻る操作（API 33+ OnBackInvokedCallback）
│   ├── Api33Notification.java
│   ├── Api34ForegroundLocation.java
│   ├── SatelliteStatus.java            // 衛星の数の API 世代の振り分け
│   └── LocationAssist.java             // A-GPS 補助コマンド
│
└── ui/                                 // ★ 標準 View + XML UI 層（240x320 QVGA 対応）
    ├── MainActivity.java
    ├── SearchActivity.java
    ├── DataManagerActivity.java
    └── SettingsActivity.java
```

### 6.2 API 世代別重要対応（`minSdk 19`）

| API レベル | 必須対応 |
| :--- | :--- |
| **API 19–22** | SAF `ACTION_OPEN_DOCUMENT`（API 19+）、`< API 23` 権限チェック不要、`VerifyError` 回避のため高 API 呼び出しを `compat/ApiNN*` へ隔離、APK v1 署名有効化 |
| **API 23–25** | `ACCESS_FINE_LOCATION` 実行時権限要求、`< API 24` `GpsStatus` / `24+` `GnssStatus` 分岐 |
| **API 26–29** | `NotificationChannel` 作成および `startForeground()` 呼び出し |
| **API 30+** | `<queries><package android:name="btools.routingapp" /></queries>` マニフェスト宣言、`getExternalFilesDir` による実パスアクセス |
| **API 31+** | **`ACCESS_COARSE_LOCATION` ＋ `ACCESS_FINE_LOCATION` 同時要求**（「おおよそ」選択時は警告表示しつつ直線ガイド等で継続） |
| **API 33+** | `POST_NOTIFICATIONS` 権限要求 |
| **API 34+** | `FOREGROUND_SERVICE_LOCATION` 権限および `startForeground(..., FOREGROUND_SERVICE_TYPE_LOCATION)` |

---

## 7. 実装ロードマップ

* **Phase 0（骨格＆依存検証ゲート）**: Gradle プロジェクト構築、`minSdk 21`（および `19` 可否確認）で Mapsforge `0.25.0`＋`androidsvg:1.4` ビルド・APK サイズ・単体テスト実行環境を確立。
* **Phase 1（Pure Java コア＋地図表示＆手動ピン）**: `core/` 全クラス＋JUnit テスト、Mapsforge `Canvas`＋軽量テーマ＋現在地・長押しピン・`.map` SAF インポート。
* **Phase 2（オフライン検索＆240×320 対応 UI）**: `PoiDbReader`、常設検索バー、カテゴリチップ、ブックマーク保存。
* **Phase 3（BRouter 連携＆経路ボトムシート）**: `IBRouterService.aidl` 連携、徒歩/自転車切替、直線ガイドフォールバック。
* **Phase 4（ナビ HUD・TTS・スマートリルート・GPX 記録）**: ターンバナー、音声案内、50m/15s リルート、バックグラウンド GPX 記録。
* **Phase 5（差別化・勝ち筋実装：5大目印スポットライト・GPSロスト照準・GPX/標高・現場計器UX）**: セクション 8 に定義する全差別化機能の実装。

---

## 8. Phase 5 差別化・勝ち筋仕様（競合優位性と「迷わない・諦めない」UX設計）

### 8.1 プロダクト・ポジショニング（勝ち筋の定義）

高機能・重量級の汎用オフライン地図（OsmAnd 等：140MB超・情報過多・Android 7.0+）や 3D GPU 必須の地図（Organic Maps 等：OpenGL ES 3.0 必須・約 65MB〜）に対し、TrailPocket は以下の独自領域で第1位を目指す：

> **「1MB未満・通信権限ゼロ。古いスマホ・小型機（QVGA）・電子ペーパー（E-Ink）を『都会のデジタルデトックス散歩・サイクリング専用計器・災害サバイバル地図』に変える最軽量ナビ」**

---

### 8.2 「5大生活・サバイバル目印システム」と GPS ロスト対策（最重要 UX）

古いスマホやビル街で GPS が途切れ・暴れた際、ユーザーが情報過多の地図や文字だけのリストを見て諦めてしまう問題を防ぐため、**「静かなベースマップ ＋ 街角で実際に目視できる5大目印 ＋ 地図上スポットライト表示 ＋ 手動照準アンカー」** を統合する。

1. **5大目印カテゴリチップの明確な分離（駅とバス停の混同排除）**:
   - **`[駅]`（`station`）**: 鉄道・地下鉄・モノレール駅（`railway=station|halt`）のみを抽出。都市部で数が多いバス停に鉄道駅が埋もれるのを防ぐ。
   - **`[バス停]`（`bus_stop`）**: バス停・バスターミナル（`highway=bus_stop`, `amenity=bus_station`, `public_transport=platform`）を独立カテゴリとして分離。
   - **`[コンビニ・スーパー]`（`convenience`）**: コンビニ（`shop=convenience`）およびスーパーマーケット（`shop=supermarket`）。街角の看板として最も視認しやすい目印。
   - **`[トイレ]`（`toilets`）**: 公衆トイレ（`amenity=toilets`）を最優先表示。
     - **名前無しデータの救出（必須）**: OSM 上の公園・街角トイレの大半は `name=` タグを持たないため、`name` が空の `amenity=toilets` を捨てず、自動で `「公衆トイレ」` / `"Public Toilet"`（＋車椅子対応 `[♿]` 等）の表示名を合成して救出する。また客専用の店舗（`toilets=yes` の飲食店等）が公衆トイレより上位を占領しないよう区別する。
   - **`[避難・水・病院]`（`emergency`：災害・非常時チップ）**:
     - 大規模災害・停電時には電車が止まりコンビニも閉店するため、防災用途として本当に機能するよう **小中学校・公園（指定避難場所の主要対象：`amenity=school`, `leisure=park`, `emergency=assembly_point`, `social_facility=shelter`）**、**水飲み場・給水点（`amenity=drinking_water`）**、**病院（`amenity=hospital`）** を一括抽出する（名前無しの水飲み場・避難点も自動命名で救出する）。

2. **地図キャンバス上の「スポットライト・マルチピン表示」**:
   - カテゴリチップをタップした際、別画面の文字リスト（`SearchActivity`）に飛ばすだけでなく、**現在の地図キャンバス上に直接、周辺の該当上位 10〜15件を目立つラベル付きピンとして一斉ハイライト表示（スポットライト表示）**できるようにする（リスト一覧表示ともワンタップで切替可能）。
   - これにより、普段のベースマップはノイズの少ない静かな表示（`z16+`）を保ちつつ、迷った時はズームを引いても（`z13〜z15`）「北に駅、この角にコンビニ、向かいにバス停」という空間配置が一目で把握できる。

3. **GPS 不安定時の「手動照準（クロスヘア `+`）＆『今ここにいる』アンカー」**:
   - ユーザーが地図を手動パンした際（または GPS 精度が悪化・未測位の時）、画面中央に照準（`+`）を表示し、照準位置を基準に周辺検索・距離計算を行えるようにする。
   - 目の前にあるバス停やコンビニを地図上で見つけて照準を合わせ、**「ここを現在地（基準点）にする」** と指定することで、GPS が死んでいる状態でもその目印を起点に目的地への距離・方角・経路確認ができるようにする。

4. **レンダーテーマの目印強化（`pocket_light.xml` / `pocket_dark.xml` / `pocket_eink.xml`）**:
   - スーパーマーケット、大型トイレ棟、駅舎、学校、病院などは OSM 上で点（`e="node"`）だけでなく建物ポリゴン（`e="way"`）として記録されているため、POI ルールを `e="any"` に対応する。
   - 徒歩・自転車での交差点特定に不可欠な **信号機（`highway=traffic_signals`）** や神社仏閣（`amenity=place_of_worship`）・駐輪場（`amenity=bicycle_parking`）・山頂（`natural=peak`）を高ズーム域で視認可能にする。

---

### 8.3 `.map` 単体での「地図タップ調査」とローカル検索フォールバック

1. **地図上のアイコン・道路のシングルタップ調査（`TileRendererLayer.onTap`）**:
   - Mapsforge `0.25.0` の `MapDataStore.readNamedItems(Tile)` / `readPoiData(Tile)` を用い、地図上の駅・コンビニ・トイレ・公園・道路をタップしただけで、その名称・OSMタグ属性・現在地（または照準）からの距離をボトムシートに即座に表示する。
2. **長押しピンの最寄り名称自動解決**:
   - 地図長押し時に無名の `"Dropped Pin"` で終わらせず、タップ周辺タイルの最寄り POI 名または道路名を自動取得して表示する。
3. **`.poi` 未導入時の `.map` 直接検索フォールバック**:
   - `.poi` ファイルが未導入（`.map` のみ導入済み）の環境でも、現在表示中および周辺タイルの `MapDataStore` から直接名前検索・5大目印抽出を行えるようにし、`.map` 1本だけでアプリの全基本機能を成立させる。

---

### 8.4 非通信（`INTERNET` ゼロ）を守ったままの「実質2タップ初期導入」＆ A-GPS 補助

古い端末（Android 4.4〜7.0）での SSL 証明書切れ（Let's Encrypt `ISRG Root X1` 非対応）トラブルを回避し、かつ OS レベルの完全非通信（`INTERNET` 権限ゼロ）を維持したまま初回導入ハードルを最小化する。

1. **地域別ダイレクトリンク＋セットアップ診断カード（`DataManagerActivity`）**:
   - 階層構造のトップページではなく、端末ロケールや現在地に応じた **推奨マップ直リンク（例：`japan.map` 等）** と、「1. 地図(`.map`) / 2. 検索DB(`.poi`) / 3. BRouter経路データ（現在地に必要な `E135_N35.rd5` 等のファイル名自動算出）」のチェックリストを表示する。
2. **ブラウザ完了通知からの1タップ自動取込＆ `.zip` 直接解凍**:
   - `MainActivity.onNewIntent()` と `.map` / `.poi` / `.gpx` / `.zip` 対応の `ACTION_VIEW` Intent Filter、および `FileImporter` の `ZipInputStream` ストリーミング解凍（Zip Slip 対策・容量検査付き）により、ブラウザでダウンロードしたファイルをタップするだけで自動解凍・自動配置・地図再読込まで完了させる。
3. **古い端末向け A-GPS キャッシュ更新アシスト（通信権限不要）**:
   - A-GPS（SUPL / XTRA）および `NETWORK_PROVIDER` はアプリに `INTERNET` 権限が無くても OS（`LocationManagerService`）側で機能する。出発前の Wi-Fi 接続時に衛星軌道データ更新を促すガイドおよび補助コマンド（必要時 `sendExtraCommand("gps", "force_xtra_injection", null)`）により、屋外での初期測位を高速化する。

---

### 8.5 GPX トラックの自動ターン生成・標高スパークライン・単体 GPX ロガー

1. **外部 GPX トラックの形状からの自動ターン指示合成（Pure Java）**:
   - ターン指示（`<wpt>` / `<rtept>`）を含まない外部 GPX（登山・サイクリング共有サイト等の `<trkpt>` のみのファイル）を読み込んだ際、`core/GeoMath` による折れ線簡略化と方位角変化検出によって曲がり角（右折・左折・Uターン等）を自動合成し、音声・バナー案内を可能にする。
2. **獲得標高（`+m / -m`）算出と高低差ミニグラフ（スパークライン）**:
   - GPX 内の `<ele>` タグから累積獲得標高・下降標高・最高/最低標高を算出し、ボトムシート内に軽量 `Canvas` による高低差スパークライン（現在地進捗ドット付き）を描画する。
3. **単体 GPX レコーダー＆逆走（Reverse Track）モード**:
   - 目的地ナビを行わない自由散歩・サイクリングでもワンタップで GPX 記録（開始・一時停止・保存）ができ、保存済み/インポート済み GPX の統計表示（距離・獲得標高・所要時間）と「逆向きに辿る（Reverse）」機能を提供する。

---

### 8.6 現場エルゴノミクス（手袋・雨天・ハンドルバー・E-Ink・省電力）

1. **物理音量キー（`Volume +/-`）ズーム＆雨天タッチロック**:
   - 手袋着用時や `240×320` 小画面でも片手でズームできる音量キー操作オプションと、雨粒やポケット内での誤操作を防ぐ画面タッチロック機能。
2. **E-Ink / 直射日光ハイコントラストモード（`pocket_eink.xml`）**:
   - 電子ペーパー端末や真夏の直射日光下で最高の視認性を得るための、純白黒・太線・アンチエイリアス無効テーマおよび高コントラスト UI 配色。
3. **ヘッディングアップ時の正立ラベル表示（`LabelLayer`）**:
   - メモリに余裕がある端末（`memClass >= 64`）では `LabelLayer` を分離描画し、地図が進行方向に回転しても駅名や道路名が逆さまにならないようにする（`memClass <= 32` では省メモリ優先モードを維持）。
4. **ポケット省電力ナビ＆ハンドルバー1行フッター**:
   - ナビ中はボトムシートを1行のスリムフッター（残り距離・到着予想・停止）に自動折りたたみし、画面オフ状態でも `NavigationForegroundService` の音声・ビープ音だけで長時間案内を継続できる省電力運用を実現する。

---

### 8.7 座標・Plus Code 検索、OSM サバイバルタグ表示、ポータブル拠点管理

1. **オフライン座標・Plus Code（Open Location Code）・`geo:` 即時ジャンプ**:
   - 検索バーに緯度経度（`35.6812, 139.7671`）や Plus Code（`8Q7X...`）を入力すると SQLite を介さず即座に地点表示し、現在地や選択地点の座標・Plus Code もワンタップでコピー・共有できる（災害時の合流・登山・住所の無い場所で有効）。
2. **OSM 詳細ユーティリティタグのバッジ表示**:
   - `.poi`（`poi_data.data`）および `.map` 内の既存タグから、`opening_hours`（営業時間・24h）、`wheelchair` / `toilets:wheelchair`（バリアフリー）、`drinking_water`（飲用水）、`bicycle_parking` / `capacity`（駐輪場）、`ele`（標高）、`fee`（有料/無料）を抽出し、ボトムシートや検索結果に分かりやすいバッジとして表示する。
3. **ブックマークの GPX `<wpt>` インポート／エクスポート＆メモ編集**:
   - 保存したブックマーク（名称・メモ `note` 編集対応）を標準 GPX `<wpt>` 形式で SAF エクスポート／インポート可能にし、クラウドや通信権限なしで端末間移行・バックアップを完結させる。

---

## 9. 地図小分け配信・初期マップ内蔵に関する保留枠・次案メモ（v1.3 追記）

> 詳細な全体仕様は [SPECIFICATION.md](SPECIFICATION.md) を参照。現在は Mapsforge 公式の日本 8 地方分割マップ（`kanto.map`〜`shikoku.map`：約 60MB〜300MB）の 1 タップ直リンク導入までを実装済みとし、以下の 3 項目は保留枠・次案として記録する。

1. **【保留枠①（案1採用・現在は実装しない）】8地方直リンク ＋ BBBike Extract（市区町村・任意範囲 1MB〜15MB 切り出し）リンク追加**
   - 自分の市区町村や数km四方だけを数MBで入手したいユーザー向けに、`https://extract.bbbike.org/?format=mapsforge-osm.zip`（および主要都市プリセット）へのリンクを選択肢に追加する（ダウンロードした `.zip` は `FileImporter` でそのまま自動展開・配置可能）。
2. **【次案（案2・次期フェーズ計画）】GitHub Releases での「47都道府県別 `.map`（約 5MB〜45MB）」自作・直リンク配布**
   - Geofabrik の `.osm.pbf` と都道府県 `.poly` から Osmosis + `mapsforge-map-writer` で 47 都道府県別 `.map`（東京都 約45MB、大阪府 約35MB、地方県 約5〜15MB）を GitHub Actions で自動生成し、GitHub Releases（サーバー代 0 円）の直リンクとしてアプリ内ダイアログから 1 タップ選択できるようにする。
3. **【保留枠②（案3-1採用・現在は実装しない）】APK `assets/` への「日本全国・広域ベースマップ（数MB）」初期内蔵**
   - 全国の海岸線・都道府県境・主要市区町村名・主要国道・主要鉄道のみを収録した軽量な日本全国広域ベースマップをアプリに初期内蔵し、外部 `.map` ダウンロード前の初回起動直後から日本中どこでも白紙にならないようにする（後から地域別 `.map` を追加すると `MultiMapDataStore` でシームレスに重畳される）。

---

## 10. 位置情報の省電力設計（草案・承認待ち）

> この節は実装前の設計草案です。Owner の承認後に実装します。

### 10.1 現状と課題
- 現在の `NavigationSession` は、`uiActive || engine.isActive() || standaloneRecording` が真で位置権限がある間、一様に `LocationFilter.GPS_INTERVAL_MS`（`1000ms`）・`LocationFilter.NETWORK_INTERVAL_MS`（`5000ms`）・`LocationFilter.MIN_DISTANCE_M`（`0f`）で測位し続け、同時に `SatelliteStatus`（衛星状態リスナー）も登録している。
- 長時間の散歩・サイクリングや地図を眺めるだけの待機中に不要な測位とコールバックが走り続け、電池消費が増える余地がある。
- 一方で、`LocationFilter` に記載のとおり一部の GPS チップでは測位間隔を空けすぎると再捕捉に時間がかかり精度劣化や再探索の電力増を招く場合があるため、実機（VFD 200 を含む）での比較確認を前提とする。

### 10.2 モード別の更新間隔案
| モード | GPS 更新間隔（案） | Network 更新間隔（案） | 狙い |
|---|---|---|---|
| ナビ中（`engine.isActive()`） | `1000ms`（現状維持） | `15000ms`（有効な GPS 直近時）/ `5000ms`（GPS 喪失時） | 右左折案内（Stage 1/2）とオフルート判定の遅延を防ぐ |
| 単独 GPX 記録中（`standaloneRecording`） | `3000ms`（または通常 `1000ms` 維持＋静止時のみ間引き） | `15000ms` / GPS 喪失時 `5000ms` | 軌跡記録の最小移動間隔（`TrackRecordPolicy.MIN_STEP_M = 5.0` m）に対し 1 秒毎は過剰になりやすいため頻度を落とす |
| 地図閲覧のみ（`uiActive` のみ） | 初回捕捉まで `1000ms` → 捕捉後 `3000ms` | `10000ms` | 現在地の初期取得は速く保ち、表示維持の更新頻度を落とす |
| 待機・非表示（いずれも偽） | 停止（現状維持） | 停止（現状維持） | バックグラウンド不要測位の抑止 |

※ 「現在地」ボタン押下時・ルート開始時・測位復帰時は一時的に `1000ms` へ戻し、初回応答を落とさない。

### 10.3 静止時の扱い（P-13 古い位置判定との両立）
- **`LocationFilter.MIN_DISTANCE_M = 0f` は変えない**: OS 側の距離フィルタ（`minDistance > 0`）を使うと、動いていない間に位置コールバック自体が止まり、P-13 の `LocationFreshness.STALE_AFTER_MS`（2 分）を超えて「N 分前（古い位置）」と誤表示される。
- **アプリ側で静止を判定して間隔を延長する案**:
  - 判定条件（案）: 直近の有効 fix から移動距離 `< 3m` かつ速度 `< 0.5m/s`（未提供時は位置差分から計算）が **30 秒以上** 続いたら静止状態とみなす。
  - 静止時の間隔（案）: 閲覧のみ・単独記録中は GPS を `10000ms`（10 秒）〜`15000ms`（15 秒）へ落とす。`STALE_AFTER_MS`（120 秒）より十分短く保ち、有効な fix が途切れて古い位置扱いにならないようにする。
  - ナビ中は信号待ち等からの発進直後に案内が遅れる懸念があるため、原則として短縮対象から外す（または最大 `3000ms` に留める）。
  - 解除条件（案）: 静止基準点から `>= 5m` 移動、速度 `>= 0.8m/s`、「現在地」タップ、ナビ開始・再探索のいずれかで即座に通常間隔へ戻す。

### 10.4 前面サービス・画面消灯時（`uiActive == false`）との関係
- 画面消灯中や他アプリ表示中に `NavigationForegroundService` が動作している間（`!uiActive && (engine.isActive() || standaloneRecording)`）は、UI 描画不要な処理を止める。
  1. **`SatelliteStatus` リスナーの一時解除**: 画面が見えない間は衛星数 UI が不要なため、`detachUi` で `uiActive == false` になった間は `SatelliteStatus.unregister` し、`attachUi` 復帰時に再登録する。
  2. **`NETWORK_PROVIDER` の間引き**: 前面サービス中に有効な GPS 測位が継続している間は Network 側を `30000ms` 程度へ緩めるか停止し、GPS 途絶（`LocationStatus` 異常）を検知したときだけ `5000ms` で補完する。
  3. **通知更新と UI 配信の抑制**: 前面サービス通知（`NavigationForegroundService`）は案内テキストや記録状態が変わった場合のみ更新し、`uiActive == false` 中の地図再描画通知は送らない。

### 10.5 承認を求める確認事項
1. 単独 GPX 記録中の通常 GPS 間隔は、`3000ms` へ広げる案と `1000ms` 維持＋静止時のみ間引く案（チップの再捕捉特性を安全に避ける案）のどちらを採るか。
2. ナビ中（`engine.isActive()`）は電池よりも即応性を優先して静止スロットル対象外とするか、`3000ms` まで緩めることを許すか。
3. 静止判定の閾値（30 秒・`< 3m`）と最大休止間隔（閲覧時 15 秒 / 記録時 10 秒）に過不足はないか。


