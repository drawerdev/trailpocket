// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket.data;

import android.content.Context;
import android.os.Environment;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public final class StorageLocator {
    public static final String DIR_MAPS = "maps";
    public static final String DIR_POIS = "poi";
    public static final String DIR_GPX = "gpx";
    public static final String FILE_BOOKMARKS = "bookmarks.json";
    public static final String FILE_CRASH_LOG = "crash_last.txt";
    public static final String FILE_CRASH_LOG_PREV = "crash_prev.txt";

    private StorageLocator() {
    }

    public static File getBaseDir(Context context) {
        File ext = context.getExternalFilesDir(null);
        if (ext != null && (ext.exists() || ext.mkdirs())) {
            return ext;
        }
        return context.getFilesDir();
    }

    public static List<File> getAllBaseDirs(Context context) {
        List<File> dirs = new ArrayList<File>();
        Set<String> seen = new HashSet<String>();
        File[] extDirs = context.getExternalFilesDirs(null);
        if (extDirs != null) {
            for (int i = 0; i < extDirs.length; i++) {
                addUniqueDir(dirs, seen, extDirs[i]);
            }
        }
        addUniqueDir(dirs, seen, context.getFilesDir());
        return dirs;
    }

    private static void addUniqueDir(List<File> dirs, Set<String> seen, File dir) {
        if (dir == null || !dir.exists()) {
            return;
        }
        String key;
        try {
            key = dir.getCanonicalPath();
        } catch (IOException e) {
            key = dir.getAbsolutePath();
        }
        if (seen.add(key)) {
            dirs.add(dir);
        }
    }

    public static File getSubDir(Context context, String name) {
        File dir = new File(getBaseDir(context), name);
        if (!dir.exists()) {
            dir.mkdirs();
        }
        return dir;
    }

    public static File getBookmarksFile(Context context) {
        return new File(context.getFilesDir(), FILE_BOOKMARKS);
    }

    public static File getCrashLogFile(Context context) {
        return new File(getBaseDir(context), FILE_CRASH_LOG);
    }

    public static File getCrashLogPrevFile(Context context) {
        return new File(getBaseDir(context), FILE_CRASH_LOG_PREV);
    }

    public static List<File> listFilesWithExtension(Context context, String subDirName, String extLowerCase) {
        List<File> result = new ArrayList<File>();
        Set<String> seenFiles = new HashSet<String>();
        List<File> roots = getAllBaseDirs(context);
        for (int r = 0; r < roots.size(); r++) {
            File dir = new File(roots.get(r), subDirName);
            if (!dir.isDirectory()) {
                continue;
            }
            File[] files = dir.listFiles();
            if (files == null) {
                continue;
            }
            for (int i = 0; i < files.length; i++) {
                File f = files[i];
                String name = f.getName();
                if (!f.isFile() || name.startsWith(".")) {
                    continue;
                }
                if (name.toLowerCase(Locale.US).endsWith(extLowerCase)) {
                    if (seenFiles.add(f.getAbsolutePath())) {
                        result.add(f);
                    }
                }
            }
        }
        Collections.sort(result, new Comparator<File>() {
            @Override
            public int compare(File a, File b) {
                int cmp = a.getName().compareToIgnoreCase(b.getName());
                if (cmp != 0) {
                    return cmp;
                }
                return a.getAbsolutePath().compareTo(b.getAbsolutePath());
            }
        });
        return result;
    }

    public static boolean isExternalStorageWritable() {
        return Environment.MEDIA_MOUNTED.equals(Environment.getExternalStorageState());
    }
}
