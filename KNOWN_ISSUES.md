# TrailPocket Known Issues & Crash Records

## ISSUE-001: VFD 200 実機でのプロセス終了・クラッシュダイアログ（2026-11-17 原因特定・対処済み）

- **発生日時**: 2026-11-14 15:22:08 JST 頃
- **発生端末**: VFD 200（Android 5.1 / API 22, 低メモリ端末）
- **対象パッケージ**: `io.github.drawerdev.pathpocket.debug`（PID `29362`）
- **再現性**: 2026-11-14 時点では未再現（USB / ADB 接続が直後に切断されたため完全なスタックトレースは未取得）。2026-11-17 に再現（下の「再現と原因」）

### 取得できたログ抜粋（`logcat`）

```text
11-14 15:22:08.810 D/WindowManager(  505): Input focus has changed to Window{3f00a1cf u0 Application Error: io.github.drawerdev.pathpocket.debug}
11-14 15:22:08.950 I/art     (29362): Alloc concurrent mark sweep GC freed 404745(13MB) AllocSpace objects, 3(642KB) LOS objects, 5% free, 31MB/33MB, paused 1.525ms total 302.642ms
11-14 15:22:08.950 I/art     (29362): WaitForGcToComplete blocked for 1.151s for cause HeapTrim
11-14 15:22:08.950 E/System  (29362): Uncaught exception thrown by finalizer
11-14 15:22:08.950 I/art     (29362): WaitForGcToComplete blocked for 1.584s for cause Alloc
11-14 15:22:08.950 I/art     (29362): WaitForGcToComplete blocked for 948.028ms for cause Alloc
11-14 15:22:08.950 I/Process (29362): Sending signal. PID: 29362 SIG: 9
11-14 15:22:09.051 I/ActivityManager(  505): Process io.github.drawerdev.pathpocket.debug (pid 29362) has died
```

### 観測された事実と着眼点

1. **Java/ART ヒープの逼迫**:
   - クラッシュ直前に `31MB / 33MB (5% free)` までヒープが逼迫し、`404,745` 個のオブジェクト回収を伴う長時間の GC（`302.6ms`）・`WaitForGcToComplete`（最大 `1.584s`）が発生している。
2. **`Application Error` ダイアログおよび finalizer 例外**:
   - `WindowManager` に `Application Error` ダイアログが表示され、あわせて `Uncaught exception thrown by finalizer` 後に `SIG: 9` で終了している。
   - 未回収・大量生成された `TileBitmap` / `Marker` 用 `Bitmap` / `MapFile` 等のリソース解放タイミング、または `OutOfMemoryError`（もしくは `TimeoutException` 等）に起因した可能性が高いが、初回例外スレッドのスタックトレース自体は ADB 切断により未回収。

### 関連コード箇所

- `app/src/main/java/io/github/drawerdev/pathpocket/map/MapCanvasController.java`
  - `computeSafeCacheRatio(...)`（タイルキャッシュ倍率設定）
  - `showPin(...)`（ピン用 `Bitmap` 生成と旧 `Marker` の破棄処理）
  - `trimMemory()` / `clearLayers()`
- `app/src/main/java/io/github/drawerdev/pathpocket/PathPocketApp.java`
  - `onLowMemory()`（現時点で `onTrimMemory(int)` 未実装、またローカルクラッシュログ保存なし）

### 再現と原因（2026-11-17）

- **再現の手順**: `shikoku.map`（四国全体、72 MB）を表示し、四国全体が見える縮尺から音量キーで続けてズームする。z7 から z8 に上げたところで `OutOfMemoryError`（アプリの `crash_last.txt`: タイルを描くスレッド `pool-6-thread-1` と `Animator`）。ヒープの上限は 48 MB（`dalvik.vm.heapgrowthlimit`、`ro.config.low_ram=true`）。
- **ヒープの中身**（z8 で 1 段ズームした直後、`am dumpheap`）: タイルの画像は 128 KB × 20 枚 = 2.5 MB だけ。大部分は、描いている途中の地図データ。1 枚のタイルのために、`Way` 25,634 本、`Point` 156,863 個、`ShapePaintContainer` 77,056 個、名前などの文字列が載り、合わせて 15 MB を超える。描くスレッドが 2 本だったので、2 枚が同時に描かれていた。
- **ズームの段ごとのヒープの最大**（描くスレッド 1 本、z3 から 1 段ずつ）: z7 36 MB、**z8 47 MB**、z9 43 MB、z10 36 MB、z11 20 MB。z7〜z10 は地図ファイルから読むデータが多い（森の面など）。

### 対処

1. ヒープの上限が 64 MB 以下の端末では、タイルを描くスレッドを 1 本にし、親の段の先読みをやめる（`MapCanvasController.LOW_MEMORY_CLASS_MB`）。
2. 森（`natural=wood|forest|scrub`、`landuse=forest`）を描くのを z8 から z11 からに変える（3 つのテーマとも）。z9 43 → 32 MB、z10 36 → 15 MB。
3. ~~ヒープの上限が 64 MB 以下の端末では、いちばん引いた縮尺を z9 までにする~~（下の「追記」で置き換え）。

対処のあと、速いズームの出し入れ（0.8 秒おきに 30 回）と地図の移動 20 回を 2 回続けても終了しない。z9 の市街（高知）での最大は 33 MB／48 MB。

### 追記（2026-11-17、同じ日の続き）

- **同じ地図を 2 回読んでいた**: この端末では、同じフォルダが `/storage/sdcard0`（`/storage/emulated/legacy` への別名）と `/storage/emulated/0` の 2 つの道すじで見え、`shikoku.map` が 2 回開かれていた（一覧にも 2 つ並んでいた）。名前・大きさ・更新時刻が同じファイルを 1 つにまとめた（`StorageLocator.dedupeSameFiles`）。これだけで、z3 から速く出し入れしても四国では終了しなくなった（最大 29 MB／31 MB）。
- **東京（`kanto.map`、442 MB）では足りなかった**: 重複を直し、z9 で止めても、z10・z9 へ引いたところで 47 MB／48 MB に達した。
- **`android:largeHeap="true"` を付けた**: この端末ではヒープの上限が 48 MB → 128 MB（`dalvik.vm.heapsize`）になる。東京で z3 まで引いても最大 49 MB で余裕があり、速い出し入れと移動を 2 回続けても終了しない。
- **引ける縮尺の制限は、実際に使えるヒープで決める**: `Runtime.maxMemory()` が 64 MB 以下（`largeHeap` を受け付けない端末）のときだけ、z11 までにする（東京で z11 以上は 28 MB 以下だった）。それ以外は z3 まで引ける。描くスレッド 1 本と先読みなしは、標準のヒープ（`getMemoryClass()`）が 64 MB 以下の端末で続ける。

### 残り

- `largeHeap` で使えるヒープが増えた分、裏に回ったときにシステムに止められやすくなる可能性がある（ナビと記録は前面サービスで続く）。
- 描いている途中でメモリが足りなくなったときに、アプリが落ちずに済む仕組みは無い（mapsforge のスレッドの中で起きるため）。

---

## 内蔵ルーターの軽量化・高知公園の経路失敗（PC 検証済み・VFD 200 未測定）

### 内蔵ルーターの遠距離・省メモリ化
- **原因・課題**: 旧実装では途中の形状点もノード・オブジェクトとして保持し、`MAX_ROUTE_AIR_METERS = 15km` / `MAX_TILES = 36`・`200 B/点` 見積もりだったため、東京駅〜蒲田（約 14km）級でタイル数上限に達していた。
- **対処**:
  - `RoadGraphRouter` で交差点・端点・長鎖分割点・出発/到着 `350m` 内のみをノード化し、途中の形状点は辺に畳み込んで E7 整数座標＋ forward-star プリミティブ配列（`int[]` / `float[]`）へ置換。
  - `MapFileRouter` の予算見積もりを `GRAPH_BYTES_PER_POINT = 50L` に更新し、`MAX_ROUTE_AIR_METERS = 25000.0`（25km）・`MAX_TILES = 64` へ引き上げ。
- **検証状況**:
  - PC 環境（`-Xmx128m`、`kanto.map`）で東京駅〜JR蒲田（直線 約14km / 50 タイル）等の探索成功を確認済み。
  - VFD 200 実機での所要時間・ヒープ実測は **未測定**。

### 高知の公園付近で経路が出ない問題（解消）
- **原因（2 点）**:
  1. Mapsforge `.map` では `highway=steps`（階段）の `zoom-appear` が `16` に設定されており、Zoom 14 の `readMapData(tile)` では階段ウェイが読み込まれず公園・城郭内の通路網が分断されていた。
  2. `access=private` で囲まれた最寄りの孤立小成分（数 m 先）に単一ノードでスナップし、数十 m 先の本線道路網（`350m` 以内）へフォールバックできなかった。
- **対処**:
  - `MapFileRouter.readTileDataWithSteps` で選択 Zoom 14 タイル内の Zoom 16 `4×4` 範囲（`readMapData(ul, lr)`）を読み込み、階段を含めて道路グラフ化するよう修正。
  - `RoadGraphRouter` で `MAX_SNAP_DISTANCE_METERS`（`350m`）内の複数ノードを距離ペナルティ（`SNAP_COST_FACTOR = 6.0`）付き候補として A* で探索するよう変更。
- **検証状況**:
  - 単体テスト `RoadGraphRouterTest.route_fallsBackAcrossIsolatedPrivateIslandToMainNetwork` を追加し、PC 上の `shikoku.map`（高知南奉公人町公園→高知城公園・高知城天守→はりまや橋・高知城公園→高知駅）および `kanto.map`（東京駅→JR蒲田）の 4 経路すべて成功を確認済み。VFD 200 実機での再現解消確認は **未測定**。

