// SPDX-License-Identifier: GPL-3.0-or-later
package btools.routingapp;

import android.os.Bundle;

interface IBRouterService {
    String getTrackFromParams(in Bundle params);
}
