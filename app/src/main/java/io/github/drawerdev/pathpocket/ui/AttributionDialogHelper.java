// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.net.Uri;
import android.widget.Toast;

import org.mapsforge.map.reader.MapFile;
import org.mapsforge.map.reader.header.MapFileInfo;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

import io.github.drawerdev.pathpocket.R;
import io.github.drawerdev.pathpocket.data.StorageLocator;

/**
 * Displays OpenStreetMap / ODbL / Mapsforge / GPL attribution, loaded map dates,
 * and the official disaster-evacuation disclaimer. External link opens in browser.
 */
public final class AttributionDialogHelper {
    private static final String OSM_COPYRIGHT_URL = "https://www.openstreetmap.org/copyright";

    private AttributionDialogHelper() {
    }

    public static void show(final Activity activity, List<String> mapSummaries) {
        StringBuilder body = new StringBuilder();
        body.append(activity.getString(R.string.attribution_body_intro));
        body.append("\n\n");
        body.append(activity.getString(R.string.attribution_disclaimer));
        body.append("\n\n");
        body.append(activity.getString(R.string.attribution_loaded_maps_header)).append('\n');
        if (mapSummaries == null || mapSummaries.isEmpty()) {
            body.append("- ").append(activity.getString(R.string.attribution_no_maps));
        } else {
            for (int i = 0; i < mapSummaries.size(); i++) {
                body.append("- ").append(mapSummaries.get(i)).append('\n');
            }
        }

        new AlertDialog.Builder(activity)
                .setTitle(R.string.attribution_dialog_title)
                .setMessage(body.toString().trim())
                .setPositiveButton(R.string.action_close, null)
                .setNeutralButton(R.string.attribution_open_osm_copyright,
                        new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface dialog, int which) {
                                openOsmCopyright(activity);
                            }
                        })
                .show();
    }

    public static String formatUtcDate(long epochMillis) {
        if (epochMillis <= 0L) {
            return "";
        }
        SimpleDateFormat fmt = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
        fmt.setTimeZone(TimeZone.getTimeZone("UTC"));
        return fmt.format(new Date(epochMillis));
    }

    public static String formatMapSummary(Context context, String fileName, long dateMillis, String comment) {
        StringBuilder sb = new StringBuilder(fileName);
        String dateStr = formatUtcDate(dateMillis);
        if (!dateStr.isEmpty()) {
            sb.append(" (").append(context.getString(R.string.data_meta_date_fmt, dateStr)).append(')');
        }
        if (comment != null && !comment.trim().isEmpty()) {
            sb.append(" - ").append(comment.trim());
        }
        return sb.toString();
    }

    public static List<String> loadMapSummariesFromStorage(Context context) {
        List<String> out = new ArrayList<String>();
        List<File> files = StorageLocator.listFilesWithExtension(context, StorageLocator.DIR_MAPS, ".map");
        for (int i = 0; i < files.size(); i++) {
            File f = files.get(i);
            MapFile mf = null;
            try {
                mf = new MapFile(f);
                MapFileInfo info = mf.getMapFileInfo();
                if (info != null) {
                    out.add(formatMapSummary(context, f.getName(), info.mapDate, info.comment));
                } else {
                    out.add(f.getName());
                }
            } catch (Exception ignored) {
                out.add(f.getName());
            } finally {
                if (mf != null) {
                    mf.close();
                }
            }
        }
        return out;
    }

    private static void openOsmCopyright(Activity activity) {
        try {
            Intent viewIntent = new Intent(Intent.ACTION_VIEW, Uri.parse(OSM_COPYRIGHT_URL));
            Intent chooser = Intent.createChooser(viewIntent,
                    activity.getString(R.string.data_browser_chooser_title));
            activity.startActivity(chooser);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(activity, R.string.data_browser_missing, Toast.LENGTH_SHORT).show();
        }
    }
}
