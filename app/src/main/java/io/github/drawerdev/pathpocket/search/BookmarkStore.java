// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket.search;

import android.content.Context;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.Writer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import io.github.drawerdev.pathpocket.core.BookmarkItem;
import io.github.drawerdev.pathpocket.core.GeoMath;
import io.github.drawerdev.pathpocket.core.GpxCodec;
import io.github.drawerdev.pathpocket.core.JsonCodec;
import io.github.drawerdev.pathpocket.data.StorageLocator;

public final class BookmarkStore {
    public static final class ToggleResult {
        public final boolean saved;
        public final boolean persisted;
        public final BookmarkItem item;

        public ToggleResult(boolean saved, boolean persisted, BookmarkItem item) {
            this.saved = saved;
            this.persisted = persisted;
            this.item = item;
        }
    }

    private static final AtomicLong ID_SEQ = new AtomicLong(0L);
    private static List<BookmarkItem> cachedItems;
    private static String cachedPath;

    private BookmarkStore() {
    }

    public static synchronized void clearCache() {
        cachedItems = null;
        cachedPath = null;
    }

    public static synchronized List<BookmarkItem> loadAll(Context context) {
        File file = StorageLocator.getBookmarksFile(context);
        String path = file.getAbsolutePath();
        if (cachedItems != null && path.equals(cachedPath)) {
            return cachedItems;
        }

        List<BookmarkItem> loaded = readBookmarksFile(file);
        if (loaded == null) {
            File backup = new File(file.getParentFile(), file.getName() + ".bak");
            loaded = readBookmarksFile(backup);
        }
        if (loaded == null) {
            // If file does not exist yet or could not be parsed cleanly, never overwrite disk on read.
            if (!file.exists()) {
                cachedItems = Collections.emptyList();
                cachedPath = path;
            }
            return Collections.emptyList();
        }
        cachedItems = loaded;
        cachedPath = path;
        return cachedItems;
    }

    private static List<BookmarkItem> readBookmarksFile(File file) {
        if (file == null || !file.isFile()) {
            return null;
        }
        FileInputStream fis = null;
        try {
            fis = new FileInputStream(file);
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = fis.read(buf)) != -1) {
                baos.write(buf, 0, n);
            }
            String json = new String(baos.toByteArray(), "UTF-8");
            return JsonCodec.decodeBookmarks(json);
        } catch (Exception e) {
            return null;
        } finally {
            if (fis != null) {
                try {
                    fis.close();
                } catch (IOException ignored) {
                }
            }
        }
    }

    public static synchronized boolean saveAll(Context context, List<BookmarkItem> items) {
        File file = StorageLocator.getBookmarksFile(context);
        File parent = file.getParentFile();
        if (parent != null && !parent.exists()) {
            parent.mkdirs();
        }
        File tmp = new File(parent, file.getName() + ".tmp");
        File bak = new File(parent, file.getName() + ".bak");
        FileOutputStream fos = null;
        boolean backedUp = false;
        try {
            String json = JsonCodec.encodeBookmarks(items);
            fos = new FileOutputStream(tmp);
            fos.write(json.getBytes("UTF-8"));
            fos.flush();
            fos.getFD().sync();
            fos.close();
            fos = null;

            if (file.exists()) {
                if (bak.exists()) {
                    bak.delete();
                }
                if (file.renameTo(bak)) {
                    backedUp = true;
                }
            }
            if (!tmp.renameTo(file)) {
                if (backedUp && !file.exists()) {
                    bak.renameTo(file);
                }
                return false;
            }

            List<BookmarkItem> snapshot = items == null || items.isEmpty()
                    ? Collections.<BookmarkItem>emptyList()
                    : Collections.unmodifiableList(new ArrayList<BookmarkItem>(items));
            cachedItems = snapshot;
            cachedPath = file.getAbsolutePath();
            return true;
        } catch (Exception e) {
            if (backedUp && !file.exists() && bak.exists()) {
                bak.renameTo(file);
            }
            return false;
        } finally {
            if (fos != null) {
                try {
                    fos.close();
                } catch (IOException ignored) {
                }
            }
            if (tmp.exists()) {
                tmp.delete();
            }
        }
    }

    public static synchronized BookmarkItem findById(Context context, String id) {
        if (id == null || id.isEmpty()) {
            return null;
        }
        List<BookmarkItem> all = loadAll(context);
        for (int i = 0; i < all.size(); i++) {
            BookmarkItem item = all.get(i);
            if (id.equals(item.getId())) {
                return item;
            }
        }
        return null;
    }

    public static synchronized BookmarkItem findMatching(
            Context context, String bookmarkId, String name, double lat, double lon) {
        if (bookmarkId != null && !bookmarkId.isEmpty()) {
            BookmarkItem byId = findById(context, bookmarkId);
            if (byId != null) {
                return byId;
            }
        }
        List<BookmarkItem> all = loadAll(context);
        for (int i = 0; i < all.size(); i++) {
            BookmarkItem item = all.get(i);
            double d = GeoMath.haversineMeters(lat, lon, item.getLat(), item.getLon());
            if (Double.isNaN(d)) {
                continue;
            }
            if (d <= 5.0) {
                return item;
            }
            if (d <= 25.0 && name != null && !name.trim().isEmpty()
                    && name.trim().equalsIgnoreCase(item.getName().trim())) {
                return item;
            }
        }
        return null;
    }

    public static synchronized boolean isBookmarked(Context context, String bookmarkId, String name, double lat, double lon) {
        return findMatching(context, bookmarkId, name, lat, lon) != null;
    }

    public static synchronized boolean isBookmarked(Context context, double lat, double lon) {
        return findNear(context, lat, lon, 25.0) != null;
    }

    public static synchronized BookmarkItem findNear(Context context, double lat, double lon, double maxMeters) {
        List<BookmarkItem> all = loadAll(context);
        for (int i = 0; i < all.size(); i++) {
            BookmarkItem item = all.get(i);
            double d = GeoMath.haversineMeters(lat, lon, item.getLat(), item.getLon());
            if (!Double.isNaN(d) && d <= maxMeters) {
                return item;
            }
        }
        return null;
    }

    public static synchronized ToggleResult toggleBookmarkWithResult(
            Context context, String bookmarkId, String name, double lat, double lon) {
        List<BookmarkItem> existing = new ArrayList<BookmarkItem>(loadAll(context));
        if (bookmarkId != null && !bookmarkId.isEmpty()) {
            for (int i = existing.size() - 1; i >= 0; i--) {
                if (bookmarkId.equals(existing.get(i).getId())) {
                    BookmarkItem removed = existing.remove(i);
                    boolean ok = saveAll(context, existing);
                    return new ToggleResult(false, ok, ok ? null : removed);
                }
            }
        } else {
            BookmarkItem matched = findMatching(context, null, name, lat, lon);
            if (matched != null) {
                for (int i = existing.size() - 1; i >= 0; i--) {
                    if (matched.getId().equals(existing.get(i).getId())) {
                        existing.remove(i);
                        boolean ok = saveAll(context, existing);
                        return new ToggleResult(false, ok, ok ? null : matched);
                    }
                }
            }
        }
        if (!BookmarkItem.isValidCoordinate(lat, lon)) {
            return new ToggleResult(false, false, null);
        }
        long now = System.currentTimeMillis();
        String id = "bm_" + now + "_" + ID_SEQ.incrementAndGet();
        BookmarkItem created = new BookmarkItem(id, name, "", lat, lon, now);
        existing.add(0, created);
        boolean ok = saveAll(context, existing);
        return new ToggleResult(ok, ok, ok ? created : null);
    }

    public static synchronized boolean toggleBookmark(Context context, String name, double lat, double lon) {
        return toggleBookmarkWithResult(context, null, name, lat, lon).saved;
    }

    public static synchronized BookmarkItem updateBookmark(
            Context context, String bookmarkId, String newName, String newNote) {
        if (bookmarkId == null || bookmarkId.isEmpty()) {
            return null;
        }
        List<BookmarkItem> all = new ArrayList<BookmarkItem>(loadAll(context));
        for (int i = 0; i < all.size(); i++) {
            BookmarkItem old = all.get(i);
            if (bookmarkId.equals(old.getId())) {
                String safeName = (newName != null && !newName.trim().isEmpty())
                        ? newName.trim()
                        : old.getName();
                String safeNote = newNote != null ? newNote.trim() : "";
                BookmarkItem updated = new BookmarkItem(
                        old.getId(),
                        safeName,
                        safeNote,
                        old.getLat(),
                        old.getLon(),
                        old.getCreatedAtMs()
                );
                all.set(i, updated);
                return saveAll(context, all) ? updated : null;
            }
        }
        return null;
    }

    public static synchronized void exportAllToGpx(Context context, Writer out) throws IOException {
        List<BookmarkItem> all = loadAll(context);
        GpxCodec.writeWaypointsGpx(all, out);
    }

    public static synchronized int importWaypointsFromGpx(Context context, InputStream in) {
        List<BookmarkItem> parsed = GpxCodec.parseWaypoints(in);
        if (parsed.isEmpty()) {
            return 0;
        }
        List<BookmarkItem> existing = new ArrayList<BookmarkItem>(loadAll(context));
        List<BookmarkItem> added = new ArrayList<BookmarkItem>();
        long now = System.currentTimeMillis();
        for (int i = 0; i < parsed.size(); i++) {
            BookmarkItem candidate = parsed.get(i);
            BookmarkItem dup = findMatchingInList(existing, candidate.getName(), candidate.getLat(), candidate.getLon());
            if (dup != null) {
                continue;
            }
            BookmarkItem dupAdded = findMatchingInList(added, candidate.getName(), candidate.getLat(), candidate.getLon());
            if (dupAdded != null) {
                continue;
            }
            String id = "bm_" + now + "_" + ID_SEQ.incrementAndGet();
            added.add(new BookmarkItem(
                    id,
                    candidate.getName(),
                    candidate.getNote(),
                    candidate.getLat(),
                    candidate.getLon(),
                    candidate.getCreatedAtMs() > 0L ? candidate.getCreatedAtMs() : now
            ));
        }
        if (added.isEmpty()) {
            return 0;
        }
        List<BookmarkItem> merged = new ArrayList<BookmarkItem>(added.size() + existing.size());
        merged.addAll(added);
        merged.addAll(existing);
        return saveAll(context, merged) ? added.size() : 0;
    }

    private static BookmarkItem findMatchingInList(
            List<BookmarkItem> list, String name, double lat, double lon) {
        for (int i = 0; i < list.size(); i++) {
            BookmarkItem item = list.get(i);
            double d = GeoMath.haversineMeters(lat, lon, item.getLat(), item.getLon());
            if (Double.isNaN(d)) {
                continue;
            }
            if (d <= 5.0) {
                return item;
            }
            if (d <= 25.0 && name != null && !name.trim().isEmpty()
                    && name.trim().equalsIgnoreCase(item.getName().trim())) {
                return item;
            }
        }
        return null;
    }
}
