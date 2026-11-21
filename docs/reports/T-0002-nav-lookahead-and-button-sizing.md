<!-- SPDX-License-Identifier: GPL-3.0-or-later -->
# T-0002 ナビ中の前方視界オフセットと通常時ボタンサイズ調整

## 実装日付・状態

2026-11-21。状態: 完了（単体テスト・デバッグビルド・lint・公開物検査はすべて合格。実機での操作確認は別途実施）

## 変更したファイル一覧と要約

- `core/GeoMath.java`: ナビ用カメラシフト、方位に沿うメルカトルピクセル差分、経路の初期方位を追加。
- `core/UiButtonSize.java`: 小・標準・大と極小画面保護を Pure Java で定義。
- `map/MapCanvasController.java`: フレームバッファ移動を使わないナビ用センタリングを追加。
- `data/AppPrefs.java`、設定画面 XML と Activity: ボタンサイズ選択の保存と設定 UI を追加。
- `ui/MainActivity.java`: ナビ追従、6°デッドバンドを通す回転、ズーム、現在地ボタン、設定反映時の再センタリングとボタンサイズ（角丸・余白含む）適用を追加。到着・終了時は北固定へ戻し、手動基準点がない追従中は現在地を中央へ戻す。
- レイアウト用 drawable と英日文字列: 角丸と設定文言を追加。
- `GeoMathTest.java`、`UiButtonSizeTest.java`: 計算・境界条件・プリセット・画面保護のテストを追加・修正。

## 受け入れ基準ごとの確認結果

- [x] 前方視界オフセット: 実装済み。カメラ中心をメルカトルピクセルで移動し、フレームバッファ位置は変更しない。
- [x] コンパス未取得時の初期方向: 実装済み。経路点または目的地から方位を求める。
- [x] 追従・回転・ズーム・終了・到着時の復帰: 実装済み。位置更新時の回転は 6° デッドバンドを越えたときだけ再センタリングと同時に適用し、ナビ終了・到着時にオフセットを解除する。
- [x] 標準サイズと設定画面の反映: 実装済み。検索バーと文字入りバナーは最小高さを使い、文字量を保つ。設定変更時はインセットを二重加算せず即座に反映する。
- [x] 小画面保護: 実装済み。QVGA と短辺画面ではチップ・ズームボタンを隠し、QVGA だけ極小値へクランプして正方形ボタン内側余白も調整する。
- [x] 英日文字列キー: 確認済み。一致している。
- [x] 検証コマンド: `test`・`assembleDebug`・`lintDebug` すべて成功。

## 検証コマンドの実出力要約

- `.\gradlew.bat test`: `BUILD SUCCESSFUL`（`testDebugUnitTest`・`testReleaseUnitTest` の全テストが `PASSED`、失敗 0 件）
- `.\gradlew.bat assembleDebug`: `BUILD SUCCESSFUL`（`app/build/outputs/apk/debug/app-debug.apk` 生成）
- `.\gradlew.bat lintDebug`: `BUILD SUCCESSFUL`（新規エラーなし）
- `leak-check.sh tree`: `leak-check: OK`

## `git diff` 自己確認結果

対象指示の範囲内の 15 ファイル（`app/` 配下）を変更した。フレームバッファ中心位置の変更、デバッグ出力、秘密情報、個人情報、PC パス、AI ツール名、権限追加はない。

## 気づいた点・仕様との食い違い

- 初回作成時の `GeoMathTest`（非ヘディングアップ＋非対称インセット時のシフト値 `-10.0`）と `UiButtonSizeTest`（高さ 360dp 境界値）の期待値、および `MainActivity.onLocationUpdated` の回転デッドバンド迂回・ボタン余白調整・到着時手動基準点ガードを最終確認時に補正し、全テストとビルドの合格を確認した。
