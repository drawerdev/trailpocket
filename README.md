<!-- SPDX-License-Identifier: GPL-3.0-or-later -->
# TrailPocket

完全オフラインで動作する、Android 向けの軽量地図・検索・経路案内アプリです（Android 4.4 / API 19 〜 Android 16 / API 36 対応）。

---

## 本物の見分け方（都道府県別配布ファイルの検証 / Verify Downloads First）

TrailPocket 向けに配布する地図データファイル（`.map` / `.poi` / `.zip`）は、導入前に必ず配布元ページおよび **`SHA256SUMS.txt` で SHA-256 ハッシュ値を照合**してください。ハッシュが一致しないファイルは破損しているか、第三者により改変されている可能性があるため取り込まないでください。

- **更新方針**: **更新は不定期**です（特定周期での自動更新・継続配信は約束しません）。
- **データ日付とライセンス表記**: 各ファイルには **データ日付（例：`2026-11` 時点）** と `© OpenStreetMap contributors (ODbL 1.0)` をファイル内ヘッダおよび `manifest.json` に持たせています。アプリ内の「オフライン地図・データ管理」画面でも確認できます。
- **配布ファイル整理方針**: GitHub Releases には旧版を無制限に積み上げ続けず、最新版リリースへ整理・置換します。

### SHA-256 の確認例

**Windows (PowerShell):**
```powershell
Get-FileHash .\13_tokyo.map -Algorithm SHA256
# SHA256SUMS.txt 内の該当行と一致することを確認
```

**macOS / Linux:**
```bash
sha256sum -c SHA256SUMS.txt --ignore-missing
# macOS の場合は: shasum -a 256 13_tokyo.map
```

---

## 防災まわりの重要な注意（Disclaimer）

> **OSM データに基づく。公式の避難情報と併用すること。**

緊急検索（「緊急（避難・水・病院）」）や地図上の避難場所・給水所・医療機関等は OpenStreetMap（OSM）の登録データに基づきます。地域によって登録の網羅性・最新性にばらつきがあり、検索結果が 0 件となる場合もあります。災害時・避難時は **必ず自治体・公的機関が発表する公式の避難情報（ハザードマップ・防災無線・自治体広報等）と併用** してください。

---

## 主な特徴とプロジェクト制約

1. **完全オフライン維持 (`INTERNET` 権限なし)**
   - `AndroidManifest.xml` に `INTERNET` 権限を一切持ちません。外部サイト（地図ダウンロード、OSM 著作権ページ）を開く場合のみ `Intent.ACTION_VIEW` で端末の外部ブラウザを起動します。
2. **需要ベースのスポットライト検索 & 地域プロファイル**
   - 店種別ではなく欲しい目的別にチップを分類：**「食料・日用品」「交通」「トイレ」「緊急（避難・水・病院）」「保存済み」**。
   - **設定 > スポットライト地域プロファイル** で `自動 / 日本向け / 世界標準` を切り替え可能。日本向けプロファイルではコンビニ・スーパーに加え、個人商店・キオスク・直売所（`shop=farm`）・市場・道の駅（`services=michinoeki`）・給水所・公民館等を広く検索します。
   - 検索結果が 0 件の場合も、自動で段階的に範囲を広げ、それでも登録がない場合は「この範囲には登録がありません」と検索範囲円とともに正直に表示します（OSM データの未登録をアプリの不具合に見せません）。
3. **都度インポート時の空き容量チェック**
   - 地図の取り込み前（特に `.zip`）に必要な空き容量を検査し、容量不足による途中失敗を防止します。

---

## 大容量ファイルのダウンロード案内（重要）

地図データのダウンロード自体は外部ブラウザが行います。近年の Android では省電力（電池最適化）や画面消灯により大容量ファイルのダウンロードが途中停止することがあるため、以下を守ってダウンロードしてください。

- **画面をつけたままにする**（ダウンロード完了までスリープさせない）
- **ブラウザの電池設定を「制限なし」にする**
- **Wi-Fi 環境を推奨**（数百 MB 〜 1 GB 超のため）
- **端末の空き容量はファイルサイズの 2〜3 倍を確保する**（`.zip` 取り込み時は展開中に一時的な二重容量が必要になります）

---

## 都道府県別分割マップ（小分け配布）の設計

都道府県単位でファイルを配布する場合に「県境をまたぐ経路案内が途切れる」小分け固有の弱点を防ぐため、`tools/prefecture-maps/` では以下の仕様で切り出しを行います。

- **約 4 km の境界バッファ（重なり）**: 各都道府県の切り出し領域を境界から約 4 km 外側まで重ね、`osmium extract --strategy=complete_ways` で完全な道路ポリラインを保持します。
- **県境またぎルート対応**: 隣接する 2 県の `.map` ファイルを端末に両方取り込んだ状態では、内蔵 A\* ルーター（`RoadGraphRouter`）が重複エッジを統合しながら県境をまたぐルートを探索します（[RoadGraphRouterTest.java](app/src/test/java/io/github/drawerdev/pathpocket/core/RoadGraphRouterTest.java) で自動テスト済み）。
- **謙虚な Geofabrik 取得**: [Geofabrik Download Guidelines](https://osm-internal.download.geofabrik.de/) に準拠し、`japan-latest.osm.pbf` 単一ファイルを ETag / `If-Modified-Since` / MD5 キャッシュ・リダイレクト追従・明示的な `User-Agent` 付きで謙虚に取得する仕組みを用意しています（詳細は [tools/prefecture-maps/README.md](tools/prefecture-maps/README.md)）。

---

## 帰属表記・ライセンス（Attribution & Licenses）

- **地図・POI データ**: **© OpenStreetMap contributors** — Licensed under the **Open Database License (ODbL 1.0)** ([https://www.openstreetmap.org/copyright](https://www.openstreetmap.org/copyright))
- **地図描画・POI・経路エンジン基盤**: Mapsforge (`LGPL-3.0-or-later`)
- **TrailPocket アプリ本体**: **GPL-3.0-or-later**（全ソースファイルの先頭に `SPDX-License-Identifier: GPL-3.0-or-later` を記載）

アプリ内では地図画面左下の `© OSM contributors (ODbL)` バッジ、または **設定 > ライセンス・防災注意** から、帰属表記・ロード中 `.map` ファイルのデータ日付・防災注意を確認できます。

---

## 開発・ビルド方法

Java 8 ソース互換（ラムダ式・メソッド参照・`java.util.stream`・`java.time` は不使用、`core/` パッケージは `android.*` / `org.mapsforge.*` に依存しません）。

```powershell
.\gradlew.bat test
.\gradlew.bat assembleDebug
```
