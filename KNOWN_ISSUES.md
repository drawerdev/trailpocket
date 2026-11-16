# TrailPocket Known Issues & Crash Records

## ISSUE-001: VFD 200 実機で原因不明のプロセス終了・クラッシュダイアログ（再現未確認）

- **発生日時**: 2026-11-14 15:22:08 JST 頃
- **発生端末**: VFD 200（Android 5.1 / API 22, 低メモリ端末）
- **対象パッケージ**: `io.github.drawerdev.pathpocket.debug`（PID `29362`）
- **再現性**: 現時点で未再現（USB / ADB 接続が直後に切断されたため完全なスタックトレースは未取得）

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
