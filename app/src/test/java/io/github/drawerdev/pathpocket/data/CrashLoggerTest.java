// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket.data;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;

import static org.junit.Assert.assertTrue;

public class CrashLoggerTest {
    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void formatAndWriteCrashFile_persistsStacktraceAndMemory() throws Exception {
        RuntimeException err = new RuntimeException("boom-test");
        String report = CrashLogger.formatCrashReport(1700000000000L, 22, 32768L, 1024L, 49152L, "TileWorker", err);
        assertTrue(report.contains("sdk=22"));
        assertTrue(report.contains("thread=TileWorker"));
        assertTrue(report.contains("heap_kb=total:32768 free:1024 max:49152"));
        assertTrue(report.contains("java.lang.RuntimeException: boom-test"));

        File target = new File(tmp.newFolder("logs"), "crash_last.txt");
        assertTrue(CrashLogger.writeCrashFile(target, report));
        assertTrue(target.exists());

        FileInputStream fis = new FileInputStream(target);
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        byte[] buf = new byte[1024];
        int n;
        while ((n = fis.read(buf)) >= 0) {
            baos.write(buf, 0, n);
        }
        fis.close();
        String saved = new String(baos.toByteArray(), "UTF-8");
        assertTrue(saved.contains("boom-test"));
    }

    @Test
    public void writeCrashFile_rotatesPreviousCrashLogToCrashPrev() throws Exception {
        File logsDir = tmp.newFolder("logs_rot");
        File target = new File(logsDir, "crash_last.txt");
        File prev = new File(logsDir, StorageLocator.FILE_CRASH_LOG_PREV);

        assertTrue(CrashLogger.writeCrashFile(target, "crash-first-entry"));
        assertTrue(target.exists());
        assertTrue(!prev.exists());

        assertTrue(CrashLogger.writeCrashFile(target, "crash-second-entry"));
        assertTrue(target.exists());
        assertTrue(prev.exists());

        String currentText = readUtf8(target);
        String prevText = readUtf8(prev);
        assertTrue(currentText.contains("crash-second-entry"));
        assertTrue(prevText.contains("crash-first-entry"));
    }

    private static String readUtf8(File file) throws Exception {
        FileInputStream fis = new FileInputStream(file);
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try {
            byte[] buf = new byte[1024];
            int n;
            while ((n = fis.read(buf)) >= 0) {
                baos.write(buf, 0, n);
            }
            return new String(baos.toByteArray(), "UTF-8");
        } finally {
            fis.close();
        }
    }
}
