// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket.core;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class UiButtonSizeTest {
    @Test
    public void presetsGrowAndUnknownUsesStandard() {
        UiButtonSize compact = UiButtonSize.resolve(UiButtonSize.SIZE_COMPACT, 360, 800);
        UiButtonSize standard = UiButtonSize.resolve(null, 360, 800);
        UiButtonSize large = UiButtonSize.resolve(UiButtonSize.SIZE_LARGE, 360, 800);
        assertTrue(compact.myLocationDp < standard.myLocationDp);
        assertTrue(standard.myLocationDp < large.myLocationDp);
        assertEquals(UiButtonSize.SIZE_STANDARD, UiButtonSize.resolve("other", 360, 800).preset);
    }

    @Test
    public void screenProtectionKeepsPresetOn320AndClampsQvga() {
        UiButtonSize normal = UiButtonSize.resolve(UiButtonSize.SIZE_LARGE, 320, 480);
        assertEquals(64f, normal.myLocationDp, 0f);
        assertTrue(normal.hideZoomButtons);
        UiButtonSize landscape = UiButtonSize.resolve(UiButtonSize.SIZE_STANDARD, 640, 360);
        assertFalse(landscape.hideChips);
        assertTrue(landscape.hideZoomButtons);
        UiButtonSize shortLandscape = UiButtonSize.resolve(UiButtonSize.SIZE_STANDARD, 640, 359);
        assertTrue(shortLandscape.hideChips);
        assertTrue(shortLandscape.hideZoomButtons);
        UiButtonSize qvga = UiButtonSize.resolve(UiButtonSize.SIZE_LARGE, 240, 320);
        assertEquals(32f, qvga.myLocationDp, 0f);
        assertTrue(qvga.hideChips);
        assertTrue(qvga.hideZoomButtons);
        assertFalse(UiButtonSize.resolve(UiButtonSize.SIZE_STANDARD, 360, 800).hideZoomButtons);
    }
}
