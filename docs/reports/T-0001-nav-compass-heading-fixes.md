# T-0001 実装報告: ナビ中の方位ボタン切替・アイコン表示と停止時の進行方向保持

- 実装日付: 2026-11-20
- 状態: 完了（実機での動作確認は未実施）

## 変更したファイルと要約

| ファイル | 要約 |
|---|---|
| `app/src/main/java/io/github/drawerdev/pathpocket/core/GeoMath.java` | `shouldPreferGpsBearing(...)` と `applyMagneticDeclination(...)` を追加。`android.*` への依存はなし。 |
| `app/src/main/java/io/github/drawerdev/pathpocket/routing/NavigationSession.java` | `startNavigation()` で、前回の GPS 進行方位が 4.5 秒以上前または時刻不明なら `hasLastGpsBearing` をクリア。歩行中に開始した場合は新鮮な方位を引き継ぐ。 |
| `app/src/main/java/io/github/drawerdev/pathpocket/ui/SvgIconCache.java` | `ICON_COMPASS_HEADING`（上向きの塗りつぶし進行方向矢印）を追加。既存の丸枠＋北針のコンパスとはシルエットで区別できる。 |
| `app/src/main/java/io/github/drawerdev/pathpocket/ui/MainActivity.java` | ナビ中の方位ボタンをヘディングアップ／ノースアップでトグル。`updateCompassButtonUi()` を追加し、テーマ・シート状態・各押下から更新。`btn_my_location` の無条件ヘディングアップを廃止。GPS 方位判定を `GeoMath.shouldPreferGpsBearing(...)` に統一。`GeomagneticField` による磁気偏角をキャッシュし、コンパス方位へ適用。 |
| `app/src/main/res/values/strings.xml` | 方位ボタンの状態説明とモード表示の英語文字列を追加。 |
| `app/src/main/res/values-ja/strings.xml` | 上記と同じキーの日本語文字列を追加。 |
| `app/src/test/java/io/github/drawerdev/pathpocket/core/GeoMathTest.java` | `shouldPreferGpsBearing` と `applyMagneticDeclination` の単体テストを追加。 |
| `app/src/test/java/io/github/drawerdev/pathpocket/ui/SvgIconCacheTest.java` | ヘディングアップ用アイコンの SVG 生成とキャッシュキー区別のテストを追加。 |
| `docs/reports/T-0001-nav-compass-heading-fixes.md` | 本報告書。 |

## 受け入れ基準ごとの確認結果

- [x] ナビ中に `btn_compass` を押すたびにヘディングアップとノースアップが切り替わる実装を追加。ヘディングアップへ戻すときは現在地へ中央合わせし、有効な方位をデッドバンド待ちなしで適用する。
- [x] `updateCompassButtonUi()` がモードに応じてアイコンと `contentDescription` を更新。通常テーマは `pp_primary`、E-Ink は `pp_eink_fg`。`applyUiThemeStyling()` と `applySheetState()` から呼ぶため、ナビ開始・終了・到着・復元（画面回転を含む）で状態と一致する。
- [x] `btn_my_location` から無条件の `navSession.setHeadingUp(true)` を削除。向きを合わせるのはナビ中かつヘディングアップ中のときだけにした。
- [x] ナビ中は GPS 進行方位を取得済みなら経過時間にかかわらず保持する判定に変更。停止して 4.5 秒以上経ってもコンパスへ戻らない。ナビ開始時は古い GPS 方位をクリアする。
- [x] `GeomagneticField` のインスタンスをフィールドにキャッシュし、現在地・地図中心・前回保存座標から算出。前回算出地点から 50 km 以上移動、または 60 秒経過時だけ再生成する。`onSensorChanged` では毎回生成しない。
- [x] `values/strings.xml` と `values-ja/strings.xml` の文字列キーを比較し、差分がないことを確認。
- [x] `test`・`assembleDebug`・`lintDebug` がすべて成功。

## 検証コマンドの実出力要約

### `.\gradlew.bat test`

- `BUILD SUCCESSFUL`
- 追加した `GeoMathTest > shouldPreferGpsBearing_holdsDuringNavigationAndExpiresOutside` と `GeoMathTest > applyMagneticDeclination_westEastAndBoundary` が PASSED。
- 追加した `SvgIconCacheTest > headingCompassIcon_hasDistinctSilhouetteAndCacheKey` が PASSED。
- debug / release の両方の単体テストが成功。

### `.\gradlew.bat assembleDebug`

- `BUILD SUCCESSFUL`
- `packageDebug`・`assembleDebug` まで完了。

### `.\gradlew.bat lintDebug`

- `BUILD SUCCESSFUL`
- `app/build/reports/lint-results-debug.html` を出力。
- Java 8 のソース／ターゲット指定に関する既存の警告のみで、今回の変更に起因する lint エラーはなし。

## `git diff` 自己確認結果

- 変更は本タスクの範囲内の 8 ファイルと本報告書のみ。
- `NOTICE`・`LICENSE`・`README.md`・`SPECIFICATION.md`・`DESIGN.md`・`AGENTS.md`、`app/build.gradle`、Gradle ラッパー、`AndroidManifest.xml`、経路計算・案内ロジックには変更なし。
- `INTERNET` 権限や外部依存の追加なし。
- デバッグ出力、秘密情報、個人情報、PC のユーザーパス、AI ツール名の追加なし。
- コミット・push・ブランチ作成は実施していない。

## 気づいた点・仕様との食い違い

- 実機（VFD 200 を含む）でのタッチ操作・センサー・地図回転の確認は未実施。コードと単体テスト、ビルド、lint までの確認。
- 磁気偏角の再計算間隔は 60 秒、再計算距離は 50 km とした。仕様の「一定時間経過」に対する具体的な値は実装側で決めたもの。
- 磁気偏角の高度は 0 m として算出している。歩行・サイクリング用途では影響は小さいと判断した。
- 方位ボタンのノースアップ時 `contentDescription` は既存の `btn_compass`（「北向きにリセット」）をそのまま使っている。
