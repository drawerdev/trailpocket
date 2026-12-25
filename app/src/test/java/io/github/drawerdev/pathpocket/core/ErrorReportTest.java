// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket.core;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.Arrays;

public class ErrorReportTest {
    private static final String BASE = "app\nandroid\ndevice";

    @Test
    public void withoutCrashLog() {
        assertEquals(BASE, ErrorReport.build("app", "android", "device", null));
        assertEquals(BASE, ErrorReport.build("app", "android", "device", ""));
    }

    @Test
    public void withCrashLog() {
        assertEquals(BASE + "\n" + ErrorReport.CRASH_HEADING + "\nboom",
                ErrorReport.build("app", "android", "device", "boom"));
    }

    @Test
    public void longCrashLogIsCutFromTheStart() {
        char[] chars = new char[ErrorReport.MAX_CRASH_CHARS + 100];
        Arrays.fill(chars, 'a');
        Arrays.fill(chars, ErrorReport.MAX_CRASH_CHARS, chars.length, 'z');
        String kept = new String(chars, 0, ErrorReport.MAX_CRASH_CHARS);
        assertEquals(BASE + "\n" + ErrorReport.CRASH_HEADING + "\n" + kept,
                ErrorReport.build("app", "android", "device", new String(chars)));
    }
}
