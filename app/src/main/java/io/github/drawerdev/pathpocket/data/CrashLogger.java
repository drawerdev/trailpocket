// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket.data;

import android.content.Context;
import android.os.Build;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.io.UnsupportedEncodingException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Persists uncaught exception stack traces locally to app-private external storage
 * without requiring INTERNET or extra permissions.
 */
public final class CrashLogger {
    private static final AtomicBoolean INSTALLED = new AtomicBoolean(false);
    private static final Object FILE_LOCK = new Object();
    private static final byte[] OOM_HEADER;
    private static final byte[] NEWLINE = new byte[] { '\n' };

    static {
        byte[] header;
        try {
            header = "crash_type=OutOfMemoryError\n".getBytes("UTF-8");
        } catch (UnsupportedEncodingException e) {
            header = new byte[0];
        }
        OOM_HEADER = header;
    }

    // Reserve released on OOM to allow writing minimal emergency crash evidence.
    private static volatile byte[] emergencyReserve = new byte[16 * 1024];

    private CrashLogger() {
    }

    public static void install(Context context) {
        if (context == null || !INSTALLED.compareAndSet(false, true)) {
            return;
        }
        final File crashFile = StorageLocator.getCrashLogFile(context.getApplicationContext());
        final Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
            @Override
            public void uncaughtException(Thread thread, Throwable ex) {
                try {
                    if (containsOutOfMemory(ex)) {
                        emergencyReserve = null;
                        writeEmergencyOomFile(crashFile, thread, ex);
                    } else {
                        Runtime rt = Runtime.getRuntime();
                        String report = formatCrashReport(
                                System.currentTimeMillis(),
                                Build.VERSION.SDK_INT,
                                rt.totalMemory() / 1024L,
                                rt.freeMemory() / 1024L,
                                rt.maxMemory() / 1024L,
                                thread != null ? thread.getName() : "unknown",
                                ex
                        );
                        writeCrashFile(crashFile, report);
                    }
                } catch (OutOfMemoryError oom) {
                    emergencyReserve = null;
                    writeEmergencyOomFile(crashFile, thread, ex != null ? ex : oom);
                } catch (Throwable ignored) {
                } finally {
                    if (previous != null) {
                        previous.uncaughtException(thread, ex);
                    }
                }
            }
        });
    }

    private static boolean containsOutOfMemory(Throwable ex) {
        int depth = 0;
        Throwable cur = ex;
        while (cur != null && depth < 16) {
            if (cur instanceof OutOfMemoryError) {
                return true;
            }
            cur = cur.getCause();
            depth++;
        }
        return false;
    }

    public static String formatCrashReport(
            long timestampMillis,
            int sdkInt,
            long totalKb,
            long freeKb,
            long maxKb,
            String threadName,
            Throwable ex
    ) {
        SimpleDateFormat fmt = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS Z", Locale.US);
        fmt.setTimeZone(TimeZone.getDefault());

        StringBuilder sb = new StringBuilder();
        sb.append("time=").append(fmt.format(new Date(timestampMillis))).append('\n');
        sb.append("sdk=").append(sdkInt).append('\n');
        sb.append("thread=").append(threadName != null ? threadName : "unknown").append('\n');
        sb.append("heap_kb=total:").append(totalKb)
                .append(" free:").append(freeKb)
                .append(" max:").append(maxKb)
                .append('\n');
        sb.append("--- stacktrace ---\n");
        if (ex != null) {
            StringWriter sw = new StringWriter();
            PrintWriter pw = new PrintWriter(sw);
            ex.printStackTrace(pw);
            pw.flush();
            sb.append(sw.toString());
        } else {
            sb.append("(null throwable)\n");
        }
        return sb.toString();
    }

    public static boolean writeCrashFile(File outFile, String report) {
        if (outFile == null || report == null) {
            return false;
        }
        synchronized (FILE_LOCK) {
            FileOutputStream fos = null;
            PrintWriter writer = null;
            try {
                File parent = outFile.getParentFile();
                if (parent != null && !parent.exists()) {
                    parent.mkdirs();
                }
                rotatePreviousCrashLog(outFile, parent);
                fos = new FileOutputStream(outFile, false);
                writer = new PrintWriter(new OutputStreamWriter(fos, "UTF-8"));
                writer.print(report);
                writer.flush();
                fos.getFD().sync();
                return true;
            } catch (Throwable ignored) {
                return false;
            } finally {
                if (writer != null) {
                    try {
                        writer.close();
                    } catch (Throwable ignored) {
                    }
                } else if (fos != null) {
                    try {
                        fos.close();
                    } catch (Throwable ignored) {
                    }
                }
            }
        }
    }

    private static void rotatePreviousCrashLog(File outFile, File parent) {
        if (!outFile.exists() || parent == null) {
            return;
        }
        String prevName = StorageLocator.FILE_CRASH_LOG.equals(outFile.getName())
                ? StorageLocator.FILE_CRASH_LOG_PREV
                : outFile.getName() + ".prev";
        File prevFile = new File(parent, prevName);
        if (prevFile.exists()) {
            prevFile.delete();
        }
        outFile.renameTo(prevFile);
    }

    private static void writeEmergencyOomFile(File outFile, Thread thread, Throwable ex) {
        if (outFile == null) {
            return;
        }
        synchronized (FILE_LOCK) {
            FileOutputStream fos = null;
            try {
                File parent = outFile.getParentFile();
                if (parent != null && !parent.exists()) {
                    parent.mkdirs();
                }
                rotatePreviousCrashLog(outFile, parent);
                fos = new FileOutputStream(outFile, false);
                fos.write(OOM_HEADER);
                writeAscii(fos, "epoch_ms=");
                writeAscii(fos, Long.toString(System.currentTimeMillis()));
                fos.write(NEWLINE);
                if (thread != null) {
                    writeAscii(fos, "thread=");
                    writeAscii(fos, thread.getName());
                    fos.write(NEWLINE);
                }
                if (ex != null) {
                    writeAscii(fos, ex.getClass().getName());
                    String msg = ex.getMessage();
                    if (msg != null) {
                        writeAscii(fos, ": ");
                        writeAscii(fos, msg);
                    }
                    fos.write(NEWLINE);
                }
                fos.flush();
                fos.getFD().sync();
            } catch (Throwable ignored) {
            } finally {
                if (fos != null) {
                    try {
                        fos.close();
                    } catch (IOException ignored) {
                    }
                }
            }
        }
    }

    private static void writeAscii(FileOutputStream fos, String text) throws IOException {
        if (text == null) {
            return;
        }
        int len = Math.min(text.length(), 256);
        for (int i = 0; i < len; i++) {
            char c = text.charAt(i);
            fos.write((c >= 0x20 && c < 0x7f) ? (int) c : (int) '?');
        }
    }
}
