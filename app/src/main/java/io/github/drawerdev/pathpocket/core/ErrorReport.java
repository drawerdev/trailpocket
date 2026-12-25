// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket.core;

/** Builds the text that "Copy error report" puts on the clipboard. */
public final class ErrorReport {
    public static final int MAX_CRASH_CHARS = 8000;
    static final String CRASH_HEADING = "--- previous crash ---";

    private ErrorReport() {
    }

    /**
     * @param crashLog record of an earlier crash, or null if there is none. Only the first
     *                 {@link #MAX_CRASH_CHARS} characters are used.
     */
    public static String build(String appLine, String androidLine, String deviceLine, String crashLog) {
        StringBuilder sb = new StringBuilder();
        sb.append(appLine).append('\n').append(androidLine).append('\n').append(deviceLine);
        if (crashLog != null && crashLog.length() > 0) {
            sb.append('\n').append(CRASH_HEADING).append('\n')
                    .append(crashLog, 0, Math.min(crashLog.length(), MAX_CRASH_CHARS));
        }
        return sb.toString();
    }
}
