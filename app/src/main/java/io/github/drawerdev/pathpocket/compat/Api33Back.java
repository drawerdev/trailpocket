// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket.compat;

import android.annotation.TargetApi;
import android.app.Activity;
import android.app.Dialog;
import android.os.Build;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;

/**
 * Predictive-back registration for Android 13 and newer (API 33+), where back gestures on
 * Android 16+ (targetSdk 36) no longer call {@code Activity.onBackPressed()}.
 */
@TargetApi(Build.VERSION_CODES.TIRAMISU)
public final class Api33Back {
    private Api33Back() {
    }

    public static Object register(Activity activity, final Runnable action) {
        if (activity == null || action == null) {
            return null;
        }
        OnBackInvokedCallback callback = new OnBackInvokedCallback() {
            @Override
            public void onBackInvoked() {
                action.run();
            }
        };
        activity.getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                OnBackInvokedDispatcher.PRIORITY_DEFAULT, callback);
        return callback;
    }

    /** A dialog's callback lives as long as the dialog, so it is not unregistered. */
    public static void register(Dialog dialog, final Runnable action) {
        dialog.getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                OnBackInvokedDispatcher.PRIORITY_DEFAULT, new OnBackInvokedCallback() {
                    @Override
                    public void onBackInvoked() {
                        action.run();
                    }
                });
    }

    public static void unregister(Activity activity, Object token) {
        if (activity == null || !(token instanceof OnBackInvokedCallback)) {
            return;
        }
        activity.getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(
                (OnBackInvokedCallback) token);
    }
}
