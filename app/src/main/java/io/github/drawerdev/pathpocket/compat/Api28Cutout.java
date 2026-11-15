// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket.compat;

import android.annotation.TargetApi;
import android.os.Build;
import android.view.DisplayCutout;
import android.view.WindowInsets;

@TargetApi(Build.VERSION_CODES.P)
public final class Api28Cutout {
    private Api28Cutout() {
    }

    public static int[] getSafeInsets(WindowInsets insets) {
        DisplayCutout cutout = insets.getDisplayCutout();
        if (cutout == null) {
            return new int[] { 0, 0, 0, 0 };
        }
        return new int[] {
                cutout.getSafeInsetLeft(),
                cutout.getSafeInsetTop(),
                cutout.getSafeInsetRight(),
                cutout.getSafeInsetBottom()
        };
    }
}
