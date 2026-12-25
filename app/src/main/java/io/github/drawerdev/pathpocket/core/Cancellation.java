// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket.core;

/** Polled by long computations so that a result nobody wants any more stops early. */
public interface Cancellation {
    boolean isCancelled();
}
