// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket.compat;

import android.annotation.TargetApi;
import android.os.Build;
import android.view.View;
import android.view.WindowInsets;

@TargetApi(Build.VERSION_CODES.KITKAT_WATCH)
public final class Api20Insets {
    public interface InsetsConsumer {
        void onInsets(int left, int top, int right, int bottom);
    }

    private Api20Insets() {
    }

    public static void observe(View target, final InsetsConsumer consumer) {
        if (target == null || consumer == null) {
            return;
        }
        target.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override
            public WindowInsets onApplyWindowInsets(View v, WindowInsets insets) {
                if (ApiCompat.isAtLeast(30)) {
                    int[] bars = Api30Insets.getSystemBarCutoutImeInsets(insets);
                    consumer.onInsets(bars[0], bars[1], bars[2], bars[3]);
                } else {
                    int left = insets.getSystemWindowInsetLeft();
                    int top = insets.getSystemWindowInsetTop();
                    int right = insets.getSystemWindowInsetRight();
                    int bottom = insets.getSystemWindowInsetBottom();
                    if (ApiCompat.isAtLeast(28)) {
                        int[] cut = Api28Cutout.getSafeInsets(insets);
                        left = Math.max(left, cut[0]);
                        top = Math.max(top, cut[1]);
                        right = Math.max(right, cut[2]);
                        bottom = Math.max(bottom, cut[3]);
                    }
                    consumer.onInsets(left, top, right, bottom);
                }
                return insets;
            }
        });
        requestApplyInsetsWhenAttached(target);
    }

    public static void applyPaddingInsets(final View view) {
        if (view == null) {
            return;
        }
        final int baseLeft = view.getPaddingLeft();
        final int baseTop = view.getPaddingTop();
        final int baseRight = view.getPaddingRight();
        final int baseBottom = view.getPaddingBottom();
        observe(view, new InsetsConsumer() {
            @Override
            public void onInsets(int left, int top, int right, int bottom) {
                view.setPadding(
                        baseLeft + left,
                        baseTop + top,
                        baseRight + right,
                        baseBottom + bottom
                );
            }
        });
    }

    private static void requestApplyInsetsWhenAttached(View view) {
        if (view.isAttachedToWindow()) {
            view.requestApplyInsets();
            return;
        }
        view.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override
            public void onViewAttachedToWindow(View v) {
                v.removeOnAttachStateChangeListener(this);
                v.requestApplyInsets();
            }

            @Override
            public void onViewDetachedFromWindow(View v) {
            }
        });
    }
}
