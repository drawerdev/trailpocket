// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket.core;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class TrackRecordPolicyTest {
    @Test
    public void firstPointMayBeRough() {
        assertTrue(TrackRecordPolicy.shouldRecord(true, 110f, Double.NaN));
        assertFalse(TrackRecordPolicy.shouldRecord(true, 130f, Double.NaN));
    }

    @Test
    public void laterPointsMustBeSharpAndMoved() {
        assertTrue(TrackRecordPolicy.shouldRecord(false, 20f, 6.0));
        assertFalse(TrackRecordPolicy.shouldRecord(false, 90f, 30.0));
        assertFalse(TrackRecordPolicy.shouldRecord(false, 10f, 3.0));
        assertFalse(TrackRecordPolicy.shouldRecord(false, 10f, Double.NaN));
    }
}
