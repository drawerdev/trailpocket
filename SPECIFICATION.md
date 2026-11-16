# TrailPocket 本アプリ仕様書 (Application Specification) v1.3

> **文書ステータス**: 公式仕様書 v1.3（実装基準・今後の地図小分け配信＆初期マップ内蔵ロードマップ記録版）  
> **対象パッケージ**: `io.github.drawerdev.pathpocket`  
> **作者 / Maintainer**: `drawerdev`  
> **ライセンス**: `GPL-3.0-or-later` (`SPDX-License-Identifier: GPL-3.0-or-later`)

---

## 1. プロダクト概要・基本理念

**TrailPocket** は、通信権限（`android.permission.INTERNET`）を一切持たず、OS レベルで外部通信が不可能であることが保証された、散歩・サイクリング・デジタルデトックス・防災サバイバル向けの超軽量 2D オフライン地図＆ナビゲーションアプリである。

### 1.1 コンセプト（ポジショニング）
- **「APK 1MB 未満・通信権限ゼロ。古いスマホ・小型機（QVGA）・電子ペーパー（E-Ink）を『街歩き・サイクリング専用計器・災害サバイバル地図』に変える最軽量ナビ」**
- OpenGL ES 3.0 必須化や大容量化（65MB〜150MB 超）によって現代の地図アプリが切り捨てた **古い Android 端末（Android 4.4 KitKat / API 19〜）、低メモリ機（32MB〜64MB ヒープ）、小型画面機（240×320 QVGA）、電子ペーパー端末（E-Ink）** でも軽快・安定して動作する。
- 最新の Android 15 / 16（`targetSdk 36`）の強制 Edge-to-Edge やフォアグラウンド位置情報サービス権限にも完全準拠し、1 本の単一 APK（Release 約 622 KB）で API 19〜36 の全世代をカバーする。

### 1.2 絶対厳守事項（アーキテクチャ制約）

| 項目 | 仕様・制約内容 |
| :--- | :--- |
| **通信と権限** | **`android.permission.INTERNET` 完全不使用（ゼロ通信）**。<br>使用権限は `ACCESS_FINE_LOCATION`、`ACCESS_COARSE_LOCATION`、`ACCESS_LOCATION_EXTRA_COMMANDS`（A-GPS 補助）、`FOREGROUND_SERVICE` / `FOREGROUND_SERVICE_LOCATION`（API 34+）、`POST_NOTIFICATIONS`（API 33+）のみ。 |
| **対応 OS** | `minSdk 19`（Android 4.4）〜 `compileSdk 36` / `targetSdk 36`（Android 16） |
| **言語・バイトコード** | **Pure Java（`JavaVersion.VERSION_1_8` 上限、`coreLibraryDesugaringEnabled false`）**。<br>ラムダ式、メソッド参照、`java.util.stream`、`java.time`、Kotlin、Jetpack Compose は一切使用しない。 |
| **UI フレームワーク** | Android 標準 View + XML（`android.widget.*`）。**240×320 (QVGA)** の極小画面でもボタン切れ・重なりが起きないレスポンシブ設計。 |
| **外部依存ライブラリ** | Maven Central のみ：<br>・`org.mapsforge:mapsforge-map-android:0.25.0`<br>・`org.mapsforge:mapsforge-themes:0.25.0`<br>・`org.mapsforge:mapsforge-poi-android:0.25.0`<br>・`com.caverock:androidsvg:1.4`<br>**AndroidX / Support Library / Google Play Services / Firebase 完全不使用**。リポジトリ内に `.jar` / `.aar` バイナリを直接配置しない。 |
| **Pure Java コア分離** | `io.github.drawerdev.pathpocket.core.*` パッケージ内では `android.*` および `org.mapsforge.*` の import を全面禁止し、PC 上の `./gradlew test`（JUnit 4）で全ロジックを高速検証する。 |
| **多言語対応** | `res/values/strings.xml`（英語）と `res/values-ja/strings.xml`（日本語）のキー 1:1 完全一致。ハードコード文字列禁止。 |
| **ライセンス・衛生管理** | 全ソース・XML に `SPDX-License-Identifier: GPL-3.0-or-later` を記載。ローカル PC パス・AI ツール名・個人情報・端末固有シリアル番号等の混入を厳禁とする。 |

---

## 2. 地図データ導入仕様と今後の拡張計画（保留枠・次案メモ）

### 2.1 【現在実装済】Mapsforge 公式「日本 8 地方分割マップ（60MB〜300MB）」直リンク導入
1.3GB の全国版（`japan.map`）を一括ダウンロードする負担を避けるため、`DataManagerActivity` および初回オンボーディングカードから、Mapsforge 公式 `v5/asia/japan/` の 8 地方別 `.map` を 1 タップで外部ブラウザ直接ダウンロードできる。複数地域の `.map` を追加した場合は `MultiMapDataStore` により自動合成して描画・検索・道路ルート計算を行う。

| 地域名 | ファイル名 | 容量目安 | 主な対象都道府県 |
| :--- | :--- | :---: | :--- |
| **関東** | `kanto.map` | 約 300 MB | 東京・神奈川・埼玉・千葉・茨城・栃木・群馬 |
| **中部** | `chubu.map` | 約 250 MB | 愛知・静岡・岐阜・三重・長野・山梨・新潟・富山・石川・福井 |
| **近畿（関西）** | `kansai.map` | 約 200 MB | 大阪・京都・兵庫・奈良・滋賀・和歌山 |
| **九州・沖縄** | `kyushu.map` | 約 160 MB | 福岡・佐賀・長崎・熊本・大分・宮崎・鹿児島・沖縄 |
| **東北** | `tohoku.map` | 約 150 MB | 宮城・福島・岩手・青森・秋田・山形 |
| **中国** | `chugoku.map` | 約 100 MB | 広島・岡山・山口・島根・鳥取 |
| **北海道** | `hokkaido.map` | 約 90 MB | 北海道全域 |
| **四国** | `shikoku.map` | 約 60 MB | 香川・愛媛・徳島・高知 |
| *(任意) 全国一括* | `japan.map` | 約 1.3 GB | 日本全国一括（大容量ストレージ機向け） |
| *(任意) 施設詳細DB* | `japan.poi` | 約 350 MB | 電話番号・営業時間等の拡張検索用 SQLite DB（無くても `.map` 単体で検索・ナビ動作可） |

---

### 2.2 【保留枠・次案メモ】さらなる軽量化・初期体験向上のための拡張計画

以下の 3 施策は方針決定済みであり、実装タイミングに応じて順次着手できるよう仕様をここに記録する。

#### 📌 保留枠①（案1採用・現在は実装保留）：8地方直リンク ＋ BBBike Extract（市区町村・任意範囲 1MB〜15MB 切り出し）リンク追加
- **ステータス**: **採用決定・保留枠（今は実装しない）**
- **目的**: 8地方分割（60MB〜300MB）よりもさらに小さい「自分の住む市区町村だけ」「旅行先の数km四方だけ（約 1MB〜15MB）」を最小サイズで入手したいユーザー向けの導線を追加する。
- **実装時の仕様メモ**:
  1. `DataManagerActivity` のダウンロード元選択ダイアログ（および日本地域選択ダイアログ末尾）に、OpenStreetMap 公式コミュニティの無料切り出しサービス **BBBike Extract** の Mapsforge 形式指定 URL を追加する：
     - 任意範囲指定 URL：`https://extract.bbbike.org/?format=mapsforge-osm.zip`
     - 東京プリセット例：`https://extract.bbbike.org/?format=mapsforge-osm.zip&city=Tokyo`
  2. ユーザーがブラウザ上で任意の四角形/ポリゴンを囲んでダウンロードした `.mapsforge-osm.zip`（数MB）は、既存の `FileImporter.importZipStream()` により **解凍不要で `.zip` のまま直接インポート** でき、内部の `.map` が自動展開・検証されて `maps/` へ配置される。

---

#### 📌 次案（案2・次期フェーズ計画）：GitHub Releases での「47都道府県別 `.map`（約 5MB〜45MB）」自作・直リンク配布
- **ステータス**: **次案（次フェーズの有力候補として計画記録）**
- **目的**: 外部サイトでの範囲指定すら不要にし、アプリ内のダイアログから **「東京都 (約45MB)」「大阪府 (約35MB)」「神奈川県 (約35MB)」「鳥取県 (約6MB)」のように 47 都道府県単位で 1 タップ直リンクダウンロード** できるようにする。
- **実装時の仕様・構築手順メモ**:
  1. **サイズ目安**:
     - 東京都：約 45MB（関東全体 300MB の約 1/6）
     - 大阪府・愛知県・神奈川県：各 30〜40MB
     - 京都府・福岡県・宮城県等：各 20〜30MB
     - 地方県（鳥取・島根・高知・福井等）：各 5〜15MB
  2. **自動ビルド＆無料配信パイプライン（サーバー維持費 0 円）**:
     - Geofabrik の日本 `.osm.pbf` を 47 都道府県の境界ポリゴン（`.poly`）で切り出し、Osmosis ＋ `mapsforge-map-writer` で `jp-01-hokkaido.map` 〜 `jp-47-okinawa.map` を生成する GitHub Actions ワークフローを構築する。
     - 生成された 47 個の `.map`（または `.map.zip`）を本プロジェクトの **GitHub Releases** に公開し、アプリ内の地域選択ダイアログから各都道府県の直リンク URL を外部ブラウザへ渡す。

---

#### 📌 保留枠②（案3-1採用・現在は実装保留）：APK `assets/` への「日本全国・広域ベースマップ（数MB）」初期内蔵
- **ステータス**: **案1（日本全国・広域ベースマップ同梱）を採用・保留枠**
- **目的**: インストール直後（外部 `.map` ファイルを 1 つもダウンロードする前）でも、地図画面が白紙にならず、日本全国の海岸線・都道府県境・市区町村名・主要国道・主要鉄道が最初から表示されるようにする。
- **実装時の仕様メモ**:
  1. **同梱データ内容（案3-1：日本全国・広域ベースマップ）**:
     - 全国の海岸線・主要島嶼、都道府県境、47都道府県庁所在地・主要市区町村名、主要幹線道路（高速道路・主要国道）、主要鉄道路線・主要駅のみを抽出した軽量ベースマップ（数MB、または圧縮同梱・内蔵 `MapDataStore`）を APK に内蔵する。
  2. **詳細地図（地域別 `.map`）との重畳動作**:
     - 初回起動時は内蔵ベースマップにより日本全国の広域地図・主要都市検索・広域ナビが即座に動作する。
     - ユーザーが後から地方別 `.map`（例：`kanto.map`）や都道府県別 `.map` をインポートすると、`MultiMapDataStore` で自動合成され、導入した地域では細かい生活道路・建物・コンビニ・公衆トイレまでフル表示され、未導入の他地方へスクロールした際も白紙にならず内蔵広域ベースマップで補完される。
  3. **UI 挙動**:
     - 内蔵ベースマップのみの状態（ユーザー追加 `.map` が 0 件の状態）では、画面上部のコンパクトバナーで「広域ベースマップ表示中（細かい道路・店舗表示は地域地図を追加）」と案内し、オンボーディングカードは 1 タップで閉じて広域マップをすぐ試せるようにする。

---

## 3. 主要機能仕様（現在実装済み一覧）

### 3.1 地図描画・高速化・方位センサー制御
1. **Mapsforge 2D `Canvas` + `RGB_565` 省メモリ描画 (`MapCanvasController.java`)**:
   - 端末の `ActivityManager.getMemoryClass()` に応じて `InMemoryTileCache` 容量（`RGB_565` の `2 bytes/pixel` 実測換算）とワーカースレッド数を動的制御。
   - 回転時の四隅欠けを防ぐ `SQUARE_FRAME_BUFFER`（`> 32MB` 機）および低オーバードロー係数（`1.01〜1.03`）を設定。
2. **空白タイル（白紙）ゼロ化 4 段階フォールバック**:
   - ズームイン時：最大 4 階層上の親タイル（`zoom - 1` 〜 `zoom - 4`）を拡大描画。
   - ズームアウト時：キャッシュ済みの子タイル（`zoom + 1`：4分割）および孫タイル（`zoom + 2`：16分割）をその場で合成縮小描画（`drawCachedChildTilesFallback`）。
   - アイドル時先読み：画面内の描画完了後、1段広域の親タイル（`zoom - 1`）と周囲 1 タイル外周をバックグラウンドでプリフェッチ。
3. **3次元傾き連続補正コンパス・180°反転防止 (`GeoMath.computeScreenForwardAzimuthDeg`)**:
   - `Sensor.TYPE_ROTATION_VECTOR`（ジャイロ統合センサー）を優先使用し、未搭載機のみ磁気＋加速度センサーへフォールバック。
   - スマホを水平（0°）〜斜め手持ち（45°）〜垂直立て持ち（90°）のどの角度で保持しても、画面上端ベクトル（$+Y$）と背面カメラ方向ベクトル（$-Z$）を連続合成して水平面へ投影し、閾値ジャンプや 180° 逆転のない方位角を算出する。
   - 移動中（速度 `0.7 m/s` 以上・精度 `35m` 以下）は GPS 実進行方位（Bearing）を優先使用する。

### 3.2 オフライン検索・5大目印スポットライト・手動照準アンカー
1. **ハイブリッド検索エンジン (`SearchCoordinator.java`, `PoiDbReader.java`, `MapFileSearcher.java`)**:
   - ① 座標・DMS・`geo:` URI・Plus Code（Open Location Code 短縮コード対応）の即時解析ジャンプ
   - ② 保存済みブックマーク（マイピン）
   - ③ `.poi` SQLite DB（導入時）の段階的バウンディングボックス高速検索
   - ④ `.map` ベクタタイル直接検索（中心から外周へ向かうリング順スキャン＋早期打ち切り）
2. **5大生活・サバイバル目印チップと検索範囲サークル表示 (`SpotlightScopeLayer`)**:
   - `[駅]`（鉄道駅のみ分離）、`[バス停]`、`[コンビニ・スーパー]`、`[トイレ]`（名前無し公衆トイレの自動命名救出）、`[避難・水・病院]`（学校・公園・避難場所・給水点・病院）。
   - チップ選択時は地図上に検索対象半径のサークルと上位候補ピンを一斉表示し、最寄りピンが画面外の場合は自動フィットする。
3. **GPS ロスト時の手動照準（`+`）＆基準点アンカー**:
   - 地図パン時に中央クロスヘアを表示し、「ここを現在地（基準点）にする」で GPS 圏外・屋内・地下でも任意の目印を起点に周辺検索・距離計算・経路探索が可能。

### 3.3 内蔵 `.map` 道路ルーター＆ BRouter ハイブリッド経路案内
1. **3段階オフライン経路探索 (`NavigationSession.java`, `MapFileRouter.java`, `core/RoadGraphRouter.java`)**:
   - **第1優先**: 外部 BRouter アプリ（`btools.routingapp`）が導入済みかつ `.rd5` データがある場合は AIDL IPC で長距離・標高対応ルートを算出。
   - **第2優先（別アプリ不要・標準動作）**: 内蔵道路ルーター（`MapFileRouter` + `RoadGraphRouter`）が `.map` 内の道路ネットワーク（Zoom 14、直線最大 15km）から直接 A* アルゴリズムで徒歩・自転車の道沿いルートと右左折指示（`TurnCue`・道路名付き）を算出。
   - **第3優先（フォールバック）**: 直線コンパスガイド。
2. **ナビゲーション＆ GPX トラック機能 (`NavigationEngine.java`, `GpxCodec.java`)**:
   - 画面回転やバックグラウンド移行でも途切れない `NavigationForegroundService` 連携。
   - 200m 手前・30m 手前の日本語/英語 TTS 音声案内＋ビープ音、50m 逸脱時のスマートリルート。
   - 外部 GPX トラックの読込、形状からの自動ターン指示合成、累積獲得標高（`+m / -m`）と高低差スパークライン表示（`ElevationSparklineView`）、逆走（復路）反転、単体 GPX 軌跡レコーダー、ブックマークの GPX `<wpt>` 入出力。

### 3.4 現場計器 UX（手袋・雨天・小画面・E-Ink 対応）
- **音量キーズーム**: 物理 `Volume +/-` キーによる片手・手袋ズーム。
- **雨天・ポケット誤タッチ防止ロック**: 画面全体を保護するタッチロックオーバーレイ。
- **3つの描画・UI テーマ**: 標準ライト（`pocket_light`）、夜間ダーク（`pocket_dark`）、電子ペーパー・直射日光用純白黒ハイコントラスト（`pocket_eink`）。
- **リアルタイム取込プログレスバー**: 大容量 `.map` / `.poi` / `.zip` 取り込み時に `コピー済みMB / 合計MB (%)` を水平プログレスバーで表示し、取り込み後は収録エリアへ 1 タップでジャンプ可能。
