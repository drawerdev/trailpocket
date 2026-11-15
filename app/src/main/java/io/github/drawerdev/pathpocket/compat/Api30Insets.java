// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket.compat;

import android.annotation.TargetApi;
import android.graphics.Insets;
import android.os.Build;
import android.view.WindowInsets;

@TargetApi(Build.VERSION_CODES.R)
public final class Api30Insets {
    private Api30Insets() {
    }

    public static int[] getSystemBarCutoutImeInsets(WindowInsets insets) {
        Insets i = insets.getInsets(
                WindowInsets.Type.systemBars()
                        | WindowInsets.Type.displayCutout()
                        | WindowInsets.Type.ime()
        );
        return new int[] { i.left, i.top, i.right, i.bottom };
    }
}
