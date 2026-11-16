// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class OriginTest {
    private static final long NOW = 10000000L;

    private static Origin decide(boolean anchor, boolean following, boolean hasFix, boolean manual,
            long fixMs, boolean hasCenter) {
        return Origin.decide(anchor, 1.0, 1.0, following, hasFix, manual, 2.0, 2.0, fixMs,
                hasCenter, 3.0, 3.0, NOW);
    }

    @Test
    public void anchorWins() {
        Origin o = decide(true, true, true, false, NOW, true);
        assertEquals(Origin.ANCHOR, o.kind);
        assertEquals(1.0, o.lat, 0.0);
        assertFalse(o.isFix());
    }

    @Test
    public void freshFixIsCurrent() {
        Origin o = decide(false, true, true, false, NOW - 30000L, true);
        assertEquals(Origin.CURRENT, o.kind);
        assertEquals(2.0, o.lat, 0.0);
        assertEquals(30000L, o.ageMs);
        assertTrue(o.isFix());
    }

    @Test
    public void oldFixIsUsedButCalledOld() {
        Origin o = decide(false, true, true, false, NOW - 49L * 60L * 1000L, true);
        assertEquals(Origin.OLD, o.kind);
        assertEquals(2.0, o.lat, 0.0);
        assertEquals(49L * 60L * 1000L, o.ageMs);
    }

    @Test
    public void fixWithoutTimeIsOld() {
        assertEquals(Origin.OLD, decide(false, true, true, false, 0L, true).kind);
    }

    @Test
    public void handSetFixIsManualEvenWhenOld() {
        assertEquals(Origin.MANUAL, decide(false, true, true, true, NOW - 10L * 60L * 1000L, true).kind);
    }

    @Test
    public void movedMapUsesCenter() {
        Origin o = decide(false, false, true, false, NOW, true);
        assertEquals(Origin.MAP_CENTER, o.kind);
        assertEquals(3.0, o.lat, 0.0);
    }

    @Test
    public void noFixUsesCenter() {
        assertEquals(Origin.MAP_CENTER, decide(false, true, false, false, 0L, true).kind);
    }

    @Test
    public void movedMapWithoutCenterFallsBackToFix() {
        assertEquals(Origin.CURRENT, decide(false, false, true, false, NOW, false).kind);
    }

    @Test
    public void nothingAtAll() {
        Origin o = decide(false, true, false, false, 0L, false);
        assertEquals(Origin.NONE, o.kind);
        assertTrue(Double.isNaN(o.lat));
    }
}
