<!-- SPDX-License-Identifier: GPL-3.0-or-later -->
# 都道府県別（小分け）地図ビルドガイド (`tools/prefecture-maps`)

TrailPocket 向けに 47 都道府県別の Mapsforge `.map` を生成するパイプラインです。

## 設計上の必須仕様

1. **境界バッファ（約 4 km の重なり）**
   - 隣接県との境界を外側 4 km 拡張した `.poly` を生成し、`osmium extract --strategy=complete_ways` で切り出します。
   - 隣接 2 県の `.map` を同時導入することで、県境をまたぐ道路グラフが途中で途切れず経路探索できます。
   - ルーター側の重複エッジ統合と県境テストは `app/src/test/.../RoadGraphRouterTest.java` に実装済みです。
2. **データ日付と ODbL 帰属のファイル内埋め込み**
   - `osmosis --mapfile-writer` の `comment` に `Data date: YYYY-MM-DD | © OpenStreetMap contributors (ODbL 1.0)` を書き込みます。
   - アプリの「オフライン地図・データ管理」画面およびライセンス画面でデータ日付がそのまま表示されます。
3. **Geofabrik ガイドライン準拠（謙虚な取得）**
   - 県ごとに 47 回ダウンロードせず、**単一の `japan-latest.osm.pbf` のみをキャッシュ前提**で取得します。
   - 明示的な `User-Agent`、HTTP リダイレクト追従、`ETag` / `If-Modified-Since` による条件付きリクエスト（304 時は再取得なし）、ローカル TTL（デフォルト 24 時間）を備えています。
4. **チェックサムと旧版リリース整理**
   - 出力先に `SHA256SUMS.txt` と `manifest.json` を同時出力します。
   - GitHub Actions（`.github/workflows/build-prefecture-maps.yml`）は手動実行（`workflow_dispatch`・**不定期更新**）とし、古いリリースが溜まらないよう旧タグを整理して最新ローリングリリース（`prefectures-latest`）に集約します。
5. **地図に入れる場所の種類（`tag-mapping.xml`）**
   - 初期設定の一覧にはコンビニ、ドラッグストア、診療所などが無く、検索に出ません。`TRAILPOCKET` と書いた 2 か所で足しています。
   - アプリのカテゴリー（`SpotlightProfile.java`）に種類を足すときは、ここにも足します。

## ローカル実行・Dry-Run

```bash
# 4km バッファ .poly 生成と対象リスト確認のみ（osmium/osmosis 不要）
python3 tools/prefecture-maps/build_prefectures.py --dry-run --out-dir ./build_pref_dry

# 東京(13)・神奈川(14)のみ本番ビルド（osmium + osmosis + mapsforge-map-writer が必要）
python3 tools/prefecture-maps/build_prefectures.py --codes 13,14 --out-dir ./dist
```
