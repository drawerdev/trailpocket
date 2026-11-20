// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket.ui;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class SvgIconCacheTest {

    @Test
    public void buildSvgDocument_producesUnifiedStrokeMarkup() {
        String[] icons = new String[] {
                SvgIconCache.ICON_MENU,
                SvgIconCache.ICON_CLOSE,
                SvgIconCache.ICON_ARROW_BACK,
                SvgIconCache.ICON_COMPASS,
                SvgIconCache.ICON_COMPASS_HEADING,
                SvgIconCache.ICON_ZOOM_IN,
                SvgIconCache.ICON_ZOOM_OUT,
                SvgIconCache.ICON_MY_LOCATION,
                SvgIconCache.ICON_LOCK,
                SvgIconCache.ICON_CHEVRON_DOWN,
                SvgIconCache.ICON_CHEVRON_UP,
                SvgIconCache.ICON_WALK,
                SvgIconCache.ICON_BIKE,
                SvgIconCache.ICON_VOICE_ON,
                SvgIconCache.ICON_VOICE_OFF
        };
        for (int i = 0; i < icons.length; i++) {
            String svg = SvgIconCache.buildSvgDocument(icons[i], 0xFF202124, 0xFFD93025);
            assertNotNull("Expected SVG markup for " + icons[i], svg);
            assertTrue(svg.contains("viewBox=\"0 0 24 24\""));
            assertTrue(svg.contains("stroke-width=\"2\""));
            assertTrue(svg.contains("#202124"));
        }
        String compass = SvgIconCache.buildSvgDocument(SvgIconCache.ICON_COMPASS, 0xFF202124, 0xFFD93025);
        assertTrue(compass.contains("#D93025"));
    }

    @Test
    public void buildSvgDocument_unknownReturnsNull() {
        assertNull(SvgIconCache.buildSvgDocument("unknown_icon", 0xFF000000, 0xFF000000));
        assertNull(SvgIconCache.buildSvgDocument(null, 0xFF000000, 0xFF000000));
    }

    @Test
    public void headingCompassIcon_hasDistinctSilhouetteAndCacheKey() {
        String heading = SvgIconCache.buildSvgDocument(
                SvgIconCache.ICON_COMPASS_HEADING, 0xFF202124, 0xFF202124);
        String northUp = SvgIconCache.buildSvgDocument(
                SvgIconCache.ICON_COMPASS, 0xFF202124, 0xFFD93025);
        assertNotNull(heading);
        assertNotNull(northUp);
        assertFalse(heading.equals(northUp));
        assertFalse(heading.contains("<circle"));
        assertTrue(heading.contains("<polygon"));

        String headingKey = SvgIconCache.buildCacheKey(
                SvgIconCache.ICON_COMPASS_HEADING, 36, 0xFF202124, 0xFF202124);
        String northUpKey = SvgIconCache.buildCacheKey(
                SvgIconCache.ICON_COMPASS, 36, 0xFF202124, 0xFF202124);
        assertNotEquals(northUpKey, headingKey);
    }

    @Test
    public void buildCacheKey_distinguishesSizeAndColors() {
        String base = SvgIconCache.buildCacheKey(SvgIconCache.ICON_WALK, 36, 0xFF202124, 0xFF202124);
        String diffSize = SvgIconCache.buildCacheKey(SvgIconCache.ICON_WALK, 48, 0xFF202124, 0xFF202124);
        String diffColor = SvgIconCache.buildCacheKey(SvgIconCache.ICON_WALK, 36, 0xFFFFFFFF, 0xFFFFFFFF);
        String diffAccent = SvgIconCache.buildCacheKey(SvgIconCache.ICON_COMPASS, 36, 0xFF202124, 0xFF000000);
        assertFalse(base.isEmpty());
        assertNotEquals(base, diffSize);
        assertNotEquals(base, diffColor);
        assertNotEquals(base, diffAccent);
    }
}
