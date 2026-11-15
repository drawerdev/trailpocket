// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket.data;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import io.github.drawerdev.pathpocket.R;
import io.github.drawerdev.pathpocket.core.GeoMath;

public final class FileImporter {
    private static final int BUFFER_SIZE = 32768;
    private static final int HEADER_PROBE_SIZE = 256;
    private static final long MIN_FREE_MARGIN_BYTES = 512L * 1024L;
    private static final byte[] MAP_MAGIC = new byte[] {
            'm', 'a', 'p', 's', 'f', 'o', 'r', 'g', 'e', ' ',
            'b', 'i', 'n', 'a', 'r', 'y', ' ', 'O', 'S', 'M'
    };
    private static final byte[] SQLITE_MAGIC = new byte[] {
            'S', 'Q', 'L', 'i', 't', 'e', ' ', 'f', 'o', 'r', 'm', 'a', 't', ' ', '3', 0
    };
    private static final byte[] ZIP_MAGIC = new byte[] { 'P', 'K', 3, 4 };
    private static final Object IMPORT_LOCK = new Object();

    public interface ProgressListener {
        void onProgress(String filename, long bytesWritten, long totalBytes);
    }

    private static final long PROGRESS_STEP_BYTES = 512L * 1024L;

    public static final class ImportResult {
        public final File file;
        public final String kind;

        public ImportResult(File file, String kind) {
            this.file = file;
            this.kind = kind;
        }
    }

    private FileImporter() {
    }

    public static String computeBrouterRd5Filename(double lat, double lon) {
        return GeoMath.formatBrouterRd5Filename(lat, lon);
    }

    public static ImportResult importFromUri(Context context, Uri uri) throws IOException {
        List<ImportResult> results = importAllFromUri(context, uri);
        if (results.isEmpty()) {
            throw new IOException(context.getString(R.string.import_err_empty_file));
        }
        return results.get(0);
    }

    public static List<ImportResult> importAllFromUri(Context context, Uri uri) throws IOException {
        return importAllFromUri(context, uri, null);
    }

    public static List<ImportResult> importAllFromUri(
            Context context, Uri uri, ProgressListener listener) throws IOException {
        if (uri == null) {
            throw new IOException(context.getString(R.string.import_err_empty_uri));
        }
        String rawName = resolveDisplayName(context, uri);
        String safeName = sanitizeFilename(rawName);
        String lower = safeName.toLowerCase(Locale.US);
        String mimeType = null;
        try {
            mimeType = context.getContentResolver().getType(uri);
        } catch (RuntimeException ignored) {
        }

        if (lower.endsWith(".zip") || "application/zip".equalsIgnoreCase(mimeType)
                || "application/x-zip-compressed".equalsIgnoreCase(mimeType)) {
            return importZipFromUri(context, uri, safeName, listener);
        }

        String kind = kindFromFilename(lower);
        String subDir = subDirForKind(kind);
        if (kind == null || subDir == null) {
            throw new IOException(context.getString(R.string.import_err_unsupported_ext, safeName));
        }

        long declaredSize = resolveFileSize(context, uri);
        if (declaredSize == 0L) {
            throw new IOException(context.getString(R.string.import_err_empty_file));
        }

        File targetDir = StorageLocator.getSubDir(context, subDir);
        ensureSpaceOrThrow(context, targetDir, declaredSize, false);

        ContentResolver resolver = context.getContentResolver();
        InputStream in = null;
        try {
            InputStream rawIn = resolver.openInputStream(uri);
            if (rawIn == null) {
                throw new IOException(context.getString(R.string.import_err_open_stream));
            }
            in = new BufferedInputStream(rawIn, BUFFER_SIZE);
            ImportResult result = importStreamToDir(
                    in,
                    kind,
                    safeName,
                    declaredSize,
                    targetDir,
                    context.getString(R.string.import_err_empty_file),
                    context.getString(R.string.import_err_no_space),
                    context.getString(R.string.import_err_invalid_format, "." + kind),
                    context.getString(R.string.import_err_finalize),
                    listener
            );
            return Collections.singletonList(result);
        } finally {
            if (in != null) {
                try {
                    in.close();
                } catch (IOException ignored) {
                }
            }
        }
    }

    public static long computeSafetyMarginBytes(long declaredSize) {
        if (declaredSize <= 0L) {
            return MIN_FREE_MARGIN_BYTES;
        }
        long scaled = declaredSize / 10L;
        long capped = Math.min(128L * 1024L * 1024L, scaled);
        return Math.max(MIN_FREE_MARGIN_BYTES, capped);
    }

    public static long computeRequiredSpaceBytes(long declaredSize, boolean isZip) {
        if (declaredSize <= 0L) {
            return 0L;
        }
        long base = isZip ? (declaredSize * 2L) : declaredSize;
        return base + computeSafetyMarginBytes(declaredSize);
    }

    public static boolean hasEnoughSpace(long usableBytes, long declaredSize, boolean isZip) {
        if (declaredSize <= 0L || usableBytes <= 0L) {
            return true;
        }
        return usableBytes >= computeRequiredSpaceBytes(declaredSize, isZip);
    }

    private static void ensureSpaceOrThrow(
            Context context, File targetDir, long declaredSize, boolean isZip) throws IOException {
        if (!targetDir.exists()) {
            targetDir.mkdirs();
        }
        long usableBytes = targetDir.getUsableSpace();
        if (!hasEnoughSpace(usableBytes, declaredSize, isZip)) {
            long needBytes = computeRequiredSpaceBytes(declaredSize, isZip);
            throw new IOException(context.getString(
                    R.string.import_err_no_space_detail,
                    Math.max(0L, usableBytes / (1024L * 1024L)),
                    Math.max(1L, (needBytes + 1024L * 1024L - 1L) / (1024L * 1024L))));
        }
    }

    private static List<ImportResult> importZipFromUri(
            Context context, Uri uri, String archiveName, ProgressListener listener) throws IOException {
        long declaredArchiveSize = resolveFileSize(context, uri);
        if (declaredArchiveSize == 0L) {
            throw new IOException(context.getString(R.string.import_err_empty_file));
        }
        File mapsDir = StorageLocator.getSubDir(context, StorageLocator.DIR_MAPS);
        File poisDir = StorageLocator.getSubDir(context, StorageLocator.DIR_POIS);
        File gpxDir = StorageLocator.getSubDir(context, StorageLocator.DIR_GPX);

        ensureSpaceOrThrow(context, mapsDir, declaredArchiveSize, true);

        ContentResolver resolver = context.getContentResolver();
        InputStream in = null;
        try {
            InputStream rawIn = resolver.openInputStream(uri);
            if (rawIn == null) {
                throw new IOException(context.getString(R.string.import_err_open_stream));
            }
            in = new BufferedInputStream(rawIn, BUFFER_SIZE);
            return importZipStream(in, mapsDir, poisDir, gpxDir, declaredArchiveSize, context, archiveName, listener);
        } finally {
            if (in != null) {
                try {
                    in.close();
                } catch (IOException ignored) {
                }
            }
        }
    }

    /**
     * Streams matching {@code .map}, {@code .poi}, and {@code .gpx} entries from a ZIP archive into
     * their target directories with Zip-Slip path sanitization, magic-byte validation, and space checks.
     */
    public static List<ImportResult> importZipStream(
            InputStream rawIn,
            File mapsDir,
            File poisDir,
            File gpxDir) throws IOException {
        return importZipStream(rawIn, mapsDir, poisDir, gpxDir, -1L, null, "archive.zip", null);
    }

    public static List<ImportResult> importZipStream(
            InputStream rawIn,
            File mapsDir,
            File poisDir,
            File gpxDir,
            long declaredArchiveSize) throws IOException {
        return importZipStream(rawIn, mapsDir, poisDir, gpxDir, declaredArchiveSize, null, "archive.zip", null);
    }

    private static List<ImportResult> importZipStream(
            InputStream rawIn,
            File mapsDir,
            File poisDir,
            File gpxDir,
            long declaredArchiveSize,
            Context context,
            String archiveName,
            ProgressListener listener) throws IOException {
        if (mapsDir != null && !mapsDir.exists()) {
            mapsDir.mkdirs();
        }
        if (mapsDir != null && declaredArchiveSize > 0L) {
            long usable = mapsDir.getUsableSpace();
            if (!hasEnoughSpace(usable, declaredArchiveSize, true)) {
                throw new IOException(context != null
                        ? context.getString(R.string.import_err_no_space)
                        : "Insufficient storage space for ZIP extraction (requires 2x archive size).");
            }
        }
        if (rawIn == null) {
            throw new IOException(context != null
                    ? context.getString(R.string.import_err_empty_file)
                    : "Empty zip stream");
        }
        String msgEmpty = context != null ? context.getString(R.string.import_err_empty_file) : "Empty file";
        String msgNoSpace = context != null ? context.getString(R.string.import_err_no_space) : "Insufficient space";
        String msgFinalize = context != null ? context.getString(R.string.import_err_finalize) : "Finalize failed";

        BufferedInputStream bis = rawIn instanceof BufferedInputStream
                ? (BufferedInputStream) rawIn
                : new BufferedInputStream(rawIn, BUFFER_SIZE);
        bis.mark(16);
        byte[] sniff = new byte[4];
        int sniffLen = 0;
        while (sniffLen < 4) {
            int r = bis.read(sniff, sniffLen, 4 - sniffLen);
            if (r == -1) {
                break;
            }
            sniffLen += r;
        }
        if (sniffLen == 0) {
            throw new IOException(msgEmpty);
        }
        if (!isValidMagicHeader("zip", sniff, sniffLen)) {
            throw new IOException(context != null
                    ? context.getString(R.string.import_err_invalid_format, ".zip")
                    : "Invalid zip format");
        }
        bis.reset();

        List<ImportResult> results = new ArrayList<ImportResult>();
        ZipInputStream zis = new ZipInputStream(bis);
        ZipEntry entry;
        while ((entry = zis.getNextEntry()) != null) {
            try {
                if (entry.isDirectory()) {
                    continue;
                }
                String entryName = entry.getName();
                if (!isSafeZipEntryPath(entryName)) {
                    throw new IOException(context != null
                            ? context.getString(R.string.import_err_zip_unsafe_entry, entryName)
                            : "Unsafe zip entry path: " + entryName);
                }
                if (entryName.startsWith("__MACOSX/") || entryName.contains("/__MACOSX/")) {
                    continue;
                }
                String baseName = sanitizeFilename(entryName);
                String kind = kindFromFilename(baseName.toLowerCase(Locale.US));
                if (kind == null) {
                    continue;
                }
                File targetDir;
                if ("map".equals(kind)) {
                    targetDir = mapsDir;
                } else if ("poi".equals(kind)) {
                    targetDir = poisDir;
                } else {
                    targetDir = gpxDir;
                }
                String msgInvalidKind = context != null
                        ? context.getString(R.string.import_err_invalid_format, "." + kind)
                        : "Invalid ." + kind + " format";
                ImportResult one = importStreamToDir(
                        zis,
                        kind,
                        baseName,
                        entry.getSize(),
                        targetDir,
                        msgEmpty,
                        msgNoSpace,
                        msgInvalidKind,
                        msgFinalize,
                        listener
                );
                results.add(one);
            } finally {
                zis.closeEntry();
            }
        }
        if (results.isEmpty()) {
            throw new IOException(context != null
                    ? context.getString(R.string.import_err_zip_no_supported_files, archiveName)
                    : "No .map, .poi, or .gpx entries found in zip");
        }
        return results;
    }

    public static boolean isSafeZipEntryPath(String entryName) {
        if (entryName == null || entryName.trim().isEmpty()) {
            return false;
        }
        String normalized = entryName.replace('\\', '/');
        if (normalized.startsWith("/")) {
            return false;
        }
        String[] parts = normalized.split("/");
        for (int i = 0; i < parts.length; i++) {
            String part = parts[i];
            if ("..".equals(part) || ".".equals(part)) {
                return false;
            }
        }
        return true;
    }

    private static String kindFromFilename(String lowerName) {
        if (lowerName == null) {
            return null;
        }
        if (lowerName.endsWith(".map")) {
            return "map";
        }
        if (lowerName.endsWith(".poi")) {
            return "poi";
        }
        if (lowerName.endsWith(".gpx")) {
            return "gpx";
        }
        return null;
    }

    private static String subDirForKind(String kind) {
        if ("map".equals(kind)) {
            return StorageLocator.DIR_MAPS;
        }
        if ("poi".equals(kind)) {
            return StorageLocator.DIR_POIS;
        }
        if ("gpx".equals(kind)) {
            return StorageLocator.DIR_GPX;
        }
        return null;
    }

    private static ImportResult importStreamToDir(
            InputStream in,
            String kind,
            String safeName,
            long declaredSize,
            File targetDir,
            String msgEmpty,
            String msgNoSpace,
            String msgInvalidFormat,
            String msgFinalize,
            ProgressListener listener) throws IOException {
        if (!targetDir.exists() && !targetDir.mkdirs()) {
            throw new IOException(msgFinalize);
        }
        long usable = targetDir.getUsableSpace();
        if (!hasEnoughSpace(usable, declaredSize, false)) {
            throw new IOException(msgNoSpace);
        }

        byte[] headerBuf = new byte[HEADER_PROBE_SIZE];
        int headerLen = 0;
        while (headerLen < HEADER_PROBE_SIZE) {
            int r = in.read(headerBuf, headerLen, HEADER_PROBE_SIZE - headerLen);
            if (r == -1) {
                break;
            }
            headerLen += r;
        }
        if (headerLen == 0) {
            throw new IOException(msgEmpty);
        }
        if (!isValidMagicHeader(kind, headerBuf, headerLen)) {
            throw new IOException(msgInvalidFormat);
        }

        File targetFile;
        boolean claimedPlaceholder = false;
        synchronized (IMPORT_LOCK) {
            targetFile = resolveUniqueFile(targetDir, safeName);
            String canonicalDir = targetDir.getCanonicalPath();
            String canonicalTarget = targetFile.getCanonicalPath();
            if (!canonicalTarget.startsWith(canonicalDir + File.separator)) {
                throw new IOException(msgFinalize);
            }
            try {
                claimedPlaceholder = targetFile.createNewFile();
            } catch (IOException ignored) {
                claimedPlaceholder = false;
            }
        }
        File tempFile = new File(targetDir, "." + targetFile.getName() + ".tmp");

        FileOutputStream rawOut = null;
        BufferedOutputStream out = null;
        boolean completed = false;
        try {
            rawOut = new FileOutputStream(tempFile, false);
            out = new BufferedOutputStream(rawOut, BUFFER_SIZE);
            out.write(headerBuf, 0, headerLen);

            long written = headerLen;
            long nextProgressBytes = written + PROGRESS_STEP_BYTES;
            if (listener != null) {
                listener.onProgress(safeName, written, declaredSize);
            }
            byte[] buf = new byte[BUFFER_SIZE];
            int n;
            while ((n = in.read(buf)) != -1) {
                out.write(buf, 0, n);
                written += n;
                if (listener != null && written >= nextProgressBytes) {
                    listener.onProgress(safeName, written, declaredSize);
                    nextProgressBytes = written + PROGRESS_STEP_BYTES;
                }
                if (usable > 0L && (written % (4L * 1024L * 1024L)) < BUFFER_SIZE) {
                    long curUsable = targetDir.getUsableSpace();
                    if (curUsable > 0L && curUsable < MIN_FREE_MARGIN_BYTES) {
                        throw new IOException(msgNoSpace);
                    }
                }
            }
            out.flush();
            rawOut.getFD().sync();
            out.close();
            out = null;
            rawOut = null;

            if (targetFile.exists() && claimedPlaceholder) {
                targetFile.delete();
            }
            if (!tempFile.renameTo(targetFile)) {
                throw new IOException(msgFinalize);
            }
            completed = true;
            if (listener != null) {
                listener.onProgress(safeName, written, declaredSize);
            }
            return new ImportResult(targetFile, kind);
        } finally {
            if (out != null) {
                try {
                    out.close();
                } catch (IOException ignored) {
                }
            } else if (rawOut != null) {
                try {
                    rawOut.close();
                } catch (IOException ignored) {
                }
            }
            if (tempFile.exists()) {
                tempFile.delete();
            }
            if (!completed && claimedPlaceholder && targetFile.exists()) {
                targetFile.delete();
            }
        }
    }

    /**
     * Checks file magic bytes for {@code "map"}, {@code "poi"}, or {@code "gpx"}.
     */
    public static boolean isValidMagicHeader(String kind, byte[] header, int length) {
        if (kind == null || header == null || length <= 0 || length > header.length) {
            return false;
        }
        if ("map".equals(kind)) {
            if (length < MAP_MAGIC.length) {
                return false;
            }
            for (int i = 0; i < MAP_MAGIC.length; i++) {
                if (header[i] != MAP_MAGIC[i]) {
                    return false;
                }
            }
            return true;
        }
        if ("poi".equals(kind)) {
            if (length < SQLITE_MAGIC.length) {
                return false;
            }
            for (int i = 0; i < SQLITE_MAGIC.length; i++) {
                if (header[i] != SQLITE_MAGIC[i]) {
                    return false;
                }
            }
            return true;
        }
        if ("gpx".equals(kind)) {
            int offset = 0;
            if (length >= 3
                    && (header[0] & 0xff) == 0xEF
                    && (header[1] & 0xff) == 0xBB
                    && (header[2] & 0xff) == 0xBF) {
                offset = 3;
            }
            while (offset < length && (header[offset] & 0xff) <= 0x20) {
                offset++;
            }
            if (offset >= length || header[offset] != '<') {
                return false;
            }
            return startsWithAsciiIgnoreCase(header, offset, length, "<?xml")
                    || startsWithAsciiIgnoreCase(header, offset, length, "<gpx")
                    || startsWithAsciiIgnoreCase(header, offset, length, "<!--");
        }
        if ("zip".equals(kind)) {
            if (length < ZIP_MAGIC.length) {
                return false;
            }
            boolean localHeader = header[0] == ZIP_MAGIC[0] && header[1] == ZIP_MAGIC[1]
                    && header[2] == ZIP_MAGIC[2] && header[3] == ZIP_MAGIC[3];
            boolean emptyArchive = header[0] == 'P' && header[1] == 'K'
                    && header[2] == 5 && header[3] == 6;
            return localHeader || emptyArchive;
        }
        return false;
    }

    private static boolean startsWithAsciiIgnoreCase(byte[] buf, int offset, int limit, String prefix) {
        int plen = prefix.length();
        if (offset + plen > limit) {
            return false;
        }
        for (int i = 0; i < plen; i++) {
            char expected = prefix.charAt(i);
            char actual = (char) (buf[offset + i] & 0xff);
            if (actual >= 'A' && actual <= 'Z') {
                actual = (char) (actual + ('a' - 'A'));
            }
            if (actual != expected) {
                return false;
            }
        }
        return true;
    }

    private static long resolveFileSize(Context context, Uri uri) {
        if ("file".equals(uri.getScheme()) && uri.getPath() != null) {
            File f = new File(uri.getPath());
            return f.exists() ? f.length() : -1L;
        }
        Cursor cursor = null;
        try {
            cursor = context.getContentResolver().query(
                    uri,
                    new String[] { OpenableColumns.SIZE },
                    null,
                    null,
                    null
            );
            if (cursor != null && cursor.moveToFirst()) {
                int idx = cursor.getColumnIndex(OpenableColumns.SIZE);
                if (idx >= 0 && !cursor.isNull(idx)) {
                    return cursor.getLong(idx);
                }
            }
        } catch (RuntimeException ignored) {
        } finally {
            if (cursor != null) {
                cursor.close();
            }
        }
        return -1L;
    }

    public static String resolveDisplayName(Context context, Uri uri) {
        if ("file".equals(uri.getScheme()) && uri.getPath() != null) {
            return new File(uri.getPath()).getName();
        }
        Cursor cursor = null;
        try {
            cursor = context.getContentResolver().query(
                    uri,
                    new String[] { OpenableColumns.DISPLAY_NAME },
                    null,
                    null,
                    null
            );
            if (cursor != null && cursor.moveToFirst()) {
                int idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (idx >= 0) {
                    String name = cursor.getString(idx);
                    if (name != null && name.trim().length() > 0) {
                        return name.trim();
                    }
                }
            }
        } catch (RuntimeException ignored) {
        } finally {
            if (cursor != null) {
                cursor.close();
            }
        }
        String last = uri.getLastPathSegment();
        return (last != null && last.trim().length() > 0) ? last.trim() : "imported.bin";
    }

    public static String sanitizeFilename(String input) {
        if (input == null) {
            return "imported.bin";
        }
        String s = input.replace('\\', '/');
        int slash = s.lastIndexOf('/');
        if (slash >= 0) {
            s = s.substring(slash + 1);
        }
        s = s.replaceAll("[\\x00-\\x1f:*?\"<>|]", "_").trim();
        if (s.length() == 0 || ".".equals(s) || "..".equals(s)) {
            return "imported.bin";
        }
        return s;
    }

    private static File resolveUniqueFile(File dir, String name) {
        File candidate = new File(dir, name);
        if (!candidate.exists()) {
            return candidate;
        }
        int dot = name.lastIndexOf('.');
        String stem = dot > 0 ? name.substring(0, dot) : name;
        String ext = dot > 0 ? name.substring(dot) : "";
        for (int i = 1; i < 1000; i++) {
            File alt = new File(dir, stem + "_" + i + ext);
            if (!alt.exists()) {
                return alt;
            }
        }
        return new File(dir, stem + "_" + System.currentTimeMillis() + ext);
    }
}
