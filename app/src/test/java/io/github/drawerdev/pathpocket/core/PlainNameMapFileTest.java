// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

public class PlainNameMapFileTest {

    @Test
    public void languageMarkIsRemoved() {
        assertEquals("Naka-don", PlainNameMapFile.withoutLanguageMark("en\bNaka-don"));
    }

    @Test
    public void otherNamesStayAsTheyAre() {
        assertEquals("\u6771\u4eac", PlainNameMapFile.withoutLanguageMark("\u6771\u4eac"));
        assertEquals("en Naka", PlainNameMapFile.withoutLanguageMark("en Naka"));
        assertNull(PlainNameMapFile.withoutLanguageMark(null));
    }
}
