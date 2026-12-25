// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.format.Formatter;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import org.mapsforge.core.model.BoundingBox;
import org.mapsforge.core.model.LatLong;
import org.mapsforge.map.reader.MapFile;
import org.mapsforge.map.reader.header.MapFileInfo;
import org.mapsforge.poi.android.storage.AndroidPoiPersistenceManagerFactory;
import org.mapsforge.poi.storage.PoiFileInfo;
import org.mapsforge.poi.storage.PoiPersistenceManager;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import io.github.drawerdev.pathpocket.R;
import io.github.drawerdev.pathpocket.compat.Api19Saf;
import io.github.drawerdev.pathpocket.compat.Api20Insets;
import io.github.drawerdev.pathpocket.compat.ApiCompat;
import io.github.drawerdev.pathpocket.compat.LocationAssist;
import io.github.drawerdev.pathpocket.core.BookmarkItem;
import io.github.drawerdev.pathpocket.core.GeoMath;
import io.github.drawerdev.pathpocket.core.GpxCodec;
import io.github.drawerdev.pathpocket.data.AppLanguage;
import io.github.drawerdev.pathpocket.data.FileImporter;
import io.github.drawerdev.pathpocket.data.StorageLocator;
import io.github.drawerdev.pathpocket.routing.BRouterClient;
import io.github.drawerdev.pathpocket.search.BookmarkStore;

public class DataManagerActivity extends Activity {
    public static final String EXTRA_CENTER_LAT = "center_lat";
    public static final String EXTRA_CENTER_LON = "center_lon";
    public static final String RESULT_LOAD_GPX_PATH = "result_load_gpx_path";
    public static final String RESULT_REVERSE_GPX = "result_reverse_gpx";
    public static final String RESULT_JUMP_MAP_LAT = "result_jump_map_lat";
    public static final String RESULT_JUMP_MAP_LON = "result_jump_map_lon";

    private static final int REQ_IMPORT_FILE = 2001;
    private static final int REQ_EXPORT_GPX = 2002;
    private static final int REQ_EXPORT_BOOKMARKS = 2003;
    private static final int REQ_IMPORT_BOOKMARKS = 2004;
    private static final String STATE_CHANGES = "has_changes";

    // The official Mapsforge server has limited bandwidth, so download from this mirror,
    // which is linked from the official server's page.
    public static final String URL_DIRECT_JAPAN_MAP = "https://ftp-stud.hs-esslingen.de/pub/Mirrors/download.mapsforge.org/maps/v5/asia/japan.map";
    public static final String URL_JAPAN_KANTO = "https://ftp-stud.hs-esslingen.de/pub/Mirrors/download.mapsforge.org/maps/v5/asia/japan/kanto.map";
    public static final String URL_JAPAN_KANSAI = "https://ftp-stud.hs-esslingen.de/pub/Mirrors/download.mapsforge.org/maps/v5/asia/japan/kansai.map";
    public static final String URL_JAPAN_CHUBU = "https://ftp-stud.hs-esslingen.de/pub/Mirrors/download.mapsforge.org/maps/v5/asia/japan/chubu.map";
    public static final String URL_JAPAN_KYUSHU = "https://ftp-stud.hs-esslingen.de/pub/Mirrors/download.mapsforge.org/maps/v5/asia/japan/kyushu.map";
    public static final String URL_JAPAN_TOHOKU = "https://ftp-stud.hs-esslingen.de/pub/Mirrors/download.mapsforge.org/maps/v5/asia/japan/tohoku.map";
    public static final String URL_JAPAN_CHUGOKU = "https://ftp-stud.hs-esslingen.de/pub/Mirrors/download.mapsforge.org/maps/v5/asia/japan/chugoku.map";
    public static final String URL_JAPAN_HOKKAIDO = "https://ftp-stud.hs-esslingen.de/pub/Mirrors/download.mapsforge.org/maps/v5/asia/japan/hokkaido.map";
    public static final String URL_JAPAN_SHIKOKU = "https://ftp-stud.hs-esslingen.de/pub/Mirrors/download.mapsforge.org/maps/v5/asia/japan/shikoku.map";
    public static final String URL_MAPSFORGE_ORIGINAL = "https://download.mapsforge.org/";
    public static final String URL_DIRECT_JAPAN_POI = "https://ftp-stud.hs-esslingen.de/pub/Mirrors/download.mapsforge.org/pois/asia/japan.poi";
    public static final String URL_MAPSFORGE_MAPS = "https://ftp-stud.hs-esslingen.de/pub/Mirrors/download.mapsforge.org/maps/v5/";
    public static final String URL_MAPSFORGE_POIS = "https://ftp-stud.hs-esslingen.de/pub/Mirrors/download.mapsforge.org/pois/";
    public static final String URL_OPENANDROMAPS = "https://www.openandromaps.org/en/downloads";
    public static final String URL_BROUTER_SEGMENTS = "https://brouter.de/brouter/segments4/";

    private TextView txtStepMap;
    private TextView txtStepPoi;
    private TextView txtStepBrouter;
    private TextView txtRd5Needed;
    private TextView txtBrouterStatus;
    private TextView txtStoragePath;
    private LinearLayout containerMapsList;
    private LinearLayout containerPoisList;
    private LinearLayout containerGpxList;
    private Button btnImport;
    private View layoutImportProgress;
    private TextView txtImportProgress;
    private ProgressBar progressImportBar;
    private AlertDialog activeDialog;
    private File pendingExportGpxFile;
    private double centerLat = 35.681236;
    private double centerLon = 139.767125;
    private String computedRd5Name = "E135_N35.rd5";
    private final ExecutorService workerExecutor = Executors.newSingleThreadExecutor();
    private int loadGeneration;
    private boolean hasChanges;
    private boolean skipFirstResumeRefresh;
    private boolean importing;

    private static final class DataFileItem {
        final File file;
        final String areaSummary;
        final String metaSummary;
        final double centerLat;
        final double centerLon;
        final boolean hasCenter;

        DataFileItem(
                File file,
                String areaSummary,
                String metaSummary,
                double centerLat,
                double centerLon,
                boolean hasCenter) {
            this.file = file;
            this.areaSummary = areaSummary;
            this.metaSummary = metaSummary;
            this.centerLat = centerLat;
            this.centerLon = centerLon;
            this.hasCenter = hasCenter;
        }
    }

    @Override
    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(AppLanguage.wrap(newBase));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_data_manager);
        if (ApiCompat.isAtLeast(20)) {
            Api20Insets.applyPaddingInsets(findViewById(R.id.data_manager_root));
        }

        if (savedInstanceState != null && savedInstanceState.getBoolean(STATE_CHANGES, false)) {
            hasChanges = true;
            setResult(RESULT_OK);
        }

        centerLat = getIntent().getDoubleExtra(EXTRA_CENTER_LAT, 35.681236);
        centerLon = getIntent().getDoubleExtra(EXTRA_CENTER_LON, 139.767125);
        computedRd5Name = FileImporter.computeBrouterRd5Filename(centerLat, centerLon);

        txtStepMap = (TextView) findViewById(R.id.txt_step_map);
        txtStepPoi = (TextView) findViewById(R.id.txt_step_poi);
        txtStepBrouter = (TextView) findViewById(R.id.txt_step_brouter);
        txtRd5Needed = (TextView) findViewById(R.id.txt_rd5_needed);
        txtBrouterStatus = (TextView) findViewById(R.id.txt_brouter_status);
        txtStoragePath = (TextView) findViewById(R.id.txt_storage_path);
        containerMapsList = (LinearLayout) findViewById(R.id.container_maps_list);
        containerPoisList = (LinearLayout) findViewById(R.id.container_pois_list);
        containerGpxList = (LinearLayout) findViewById(R.id.container_gpx_list);
        btnImport = (Button) findViewById(R.id.btn_import_data);
        layoutImportProgress = findViewById(R.id.layout_import_progress);
        txtImportProgress = (TextView) findViewById(R.id.txt_import_progress);
        progressImportBar = (ProgressBar) findViewById(R.id.progress_import_bar);

        Button btnBack = (Button) findViewById(R.id.btn_data_back);
        btnBack.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });

        Button btnCopyRd5 = (Button) findViewById(R.id.btn_copy_rd5);
        btnCopyRd5.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                if (cm != null) {
                    cm.setPrimaryClip(ClipData.newPlainText("rd5", computedRd5Name));
                    Toast.makeText(
                            DataManagerActivity.this,
                            getString(R.string.data_rd5_copied, computedRd5Name),
                            Toast.LENGTH_SHORT
                    ).show();
                }
            }
        });

        btnImport.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (!importing) {
                    Api19Saf.openDocumentPicker(DataManagerActivity.this, REQ_IMPORT_FILE);
                }
            }
        });

        Button btnBrowser = (Button) findViewById(R.id.btn_get_maps_browser);
        btnBrowser.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showBrowserSourceDialog();
            }
        });

        Button btnAgps = (Button) findViewById(R.id.btn_agps_assist);
        btnAgps.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                boolean ok = LocationAssist.triggerAgpsAssist(DataManagerActivity.this);
                Toast.makeText(
                        DataManagerActivity.this,
                        ok ? R.string.agps_assist_triggered : R.string.agps_assist_unavailable,
                        Toast.LENGTH_SHORT
                ).show();
            }
        });

        Button btnExportBookmarks = (Button) findViewById(R.id.btn_export_bookmarks);
        btnExportBookmarks.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                List<BookmarkItem> all = BookmarkStore.loadAll(DataManagerActivity.this);
                if (all.isEmpty()) {
                    Toast.makeText(DataManagerActivity.this, R.string.data_bookmarks_empty, Toast.LENGTH_SHORT).show();
                    return;
                }
                Api19Saf.createGpxDocument(DataManagerActivity.this, REQ_EXPORT_BOOKMARKS, "trailpocket_bookmarks.gpx");
            }
        });

        Button btnImportBookmarks = (Button) findViewById(R.id.btn_import_bookmarks);
        btnImportBookmarks.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Api19Saf.openDocumentPicker(DataManagerActivity.this, REQ_IMPORT_BOOKMARKS);
            }
        });

        skipFirstResumeRefresh = true;
        refreshDataLists();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (skipFirstResumeRefresh) {
            skipFirstResumeRefresh = false;
            return;
        }
        refreshDataLists();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putBoolean(STATE_CHANGES, hasChanges);
    }

    @Override
    protected void onDestroy() {
        if (activeDialog != null && activeDialog.isShowing()) {
            activeDialog.dismiss();
            activeDialog = null;
        }
        workerExecutor.shutdownNow();
        super.onDestroy();
    }

    private void showBrowserSourceDialog() {
        if (activeDialog != null && activeDialog.isShowing()) {
            activeDialog.dismiss();
        }
        activeDialog = showDownloadSourceDialog(this);
    }

    public static AlertDialog showJapanRegionDownloadDialog(final Activity activity) {
        final String[] labels = new String[] {
                activity.getString(R.string.japan_region_kanto),
                activity.getString(R.string.japan_region_kansai),
                activity.getString(R.string.japan_region_chubu),
                activity.getString(R.string.japan_region_kyushu),
                activity.getString(R.string.japan_region_tohoku),
                activity.getString(R.string.japan_region_chugoku),
                activity.getString(R.string.japan_region_hokkaido),
                activity.getString(R.string.japan_region_shikoku),
                activity.getString(R.string.japan_region_all_nationwide)
        };
        final String[] urls = new String[] {
                URL_JAPAN_KANTO,
                URL_JAPAN_KANSAI,
                URL_JAPAN_CHUBU,
                URL_JAPAN_KYUSHU,
                URL_JAPAN_TOHOKU,
                URL_JAPAN_CHUGOKU,
                URL_JAPAN_HOKKAIDO,
                URL_JAPAN_SHIKOKU,
                URL_DIRECT_JAPAN_MAP
        };
        return new AlertDialog.Builder(activity)
                .setTitle(R.string.japan_region_dialog_title)
                .setItems(labels, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        openExternalBrowser(activity, urls[which]);
                    }
                })
                .setNegativeButton(R.string.action_close, null)
                .show();
    }

    public static AlertDialog showCountryMapDialog(Activity activity) {
        return CountryMapDialog.show(activity);
    }

    public static AlertDialog showDownloadSourceDialog(final Activity activity) {
        final String[] labels = new String[] {
                activity.getString(R.string.data_source_japan_regions),
                activity.getString(R.string.data_source_countries),
                activity.getString(R.string.data_source_direct_japan_map),
                activity.getString(R.string.data_source_direct_japan_poi),
                activity.getString(R.string.data_source_mapsforge_maps),
                activity.getString(R.string.data_source_mapsforge_pois),
                activity.getString(R.string.data_source_openandromaps),
                activity.getString(R.string.data_source_brouter),
                activity.getString(R.string.data_source_mapsforge_original)
        };
        return new AlertDialog.Builder(activity)
                .setTitle(R.string.data_browser_chooser_title)
                .setItems(labels, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        if (which == 0) {
                            showJapanRegionDownloadDialog(activity);
                        } else if (which == 1) {
                            showCountryMapDialog(activity);
                        } else if (which == 2) {
                            openExternalBrowser(activity, URL_DIRECT_JAPAN_MAP);
                        } else if (which == 3) {
                            openExternalBrowser(activity, URL_DIRECT_JAPAN_POI);
                        } else if (which == 4) {
                            openExternalBrowser(activity, URL_MAPSFORGE_MAPS);
                        } else if (which == 5) {
                            openExternalBrowser(activity, URL_MAPSFORGE_POIS);
                        } else if (which == 6) {
                            openExternalBrowser(activity, URL_OPENANDROMAPS);
                        } else if (which == 7) {
                            openExternalBrowser(activity, URL_BROUTER_SEGMENTS);
                        } else if (which == 8) {
                            openExternalBrowser(activity, URL_MAPSFORGE_ORIGINAL);
                        }
                    }
                })
                .setNegativeButton(R.string.action_close, null)
                .show();
    }

    public static void openExternalBrowser(Context context, String url) {
        Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
        try {
            context.startActivity(intent);
            Toast.makeText(context, R.string.data_browser_dl_started_hint, Toast.LENGTH_LONG).show();
        } catch (Exception e) {
            Toast.makeText(context, R.string.data_browser_missing, Toast.LENGTH_SHORT).show();
        }
    }

    public static void updateImportProgressViews(
            Context context,
            TextView textView,
            ProgressBar progressBar,
            String filename,
            long bytesWritten,
            long totalBytes) {
        if (context == null || textView == null || progressBar == null) {
            return;
        }
        String safeName = filename != null ? filename : "";
        long writtenMb = bytesWritten / (1024L * 1024L);
        if (totalBytes > 0L) {
            long totalMb = Math.max(1L, totalBytes / (1024L * 1024L));
            int pct = (int) Math.min(100L, (bytesWritten * 100L) / totalBytes);
            progressBar.setIndeterminate(false);
            progressBar.setProgress(pct);
            textView.setText(context.getString(
                    R.string.data_importing_progress_fmt, safeName, writtenMb, totalMb, pct));
        } else {
            progressBar.setIndeterminate(true);
            textView.setText(context.getString(
                    R.string.data_importing_progress_indet_fmt, safeName, writtenMb));
        }
    }

    private void refreshDataLists() {
        final boolean brouterOk = BRouterClient.isBRouterInstalled(this);
        txtBrouterStatus.setText(brouterOk ? R.string.data_brouter_status_ok : R.string.data_brouter_status_missing);
        File baseDir = StorageLocator.getBaseDir(this);
        String freeStr = Formatter.formatShortFileSize(this, baseDir.getUsableSpace());
        txtStoragePath.setText(getString(R.string.data_storage_path_space_fmt, baseDir.getAbsolutePath(), freeStr));
        txtRd5Needed.setText(getString(R.string.data_rd5_needed_fmt, computedRd5Name));

        final int gen = ++loadGeneration;
        workerExecutor.execute(new Runnable() {
            @Override
            public void run() {
                final List<DataFileItem> maps = inspectFiles(
                        StorageLocator.listFilesWithExtension(DataManagerActivity.this, StorageLocator.DIR_MAPS, ".map"),
                        1);
                final List<DataFileItem> pois = inspectFiles(
                        StorageLocator.listFilesWithExtension(DataManagerActivity.this, StorageLocator.DIR_POIS, ".poi"),
                        2);
                final List<DataFileItem> gpxs = inspectFiles(
                        StorageLocator.listFilesWithExtension(DataManagerActivity.this, StorageLocator.DIR_GPX, ".gpx"),
                        0);

                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (gen != loadGeneration || isFinishing() || isDestroyed()) {
                            return;
                        }
                        boolean hasMap = !maps.isEmpty();
                        if (brouterOk) {
                            txtBrouterStatus.setText(R.string.data_brouter_status_ok);
                        } else if (hasMap) {
                            txtBrouterStatus.setText(R.string.data_brouter_status_builtin);
                        } else {
                            txtBrouterStatus.setText(R.string.data_brouter_status_missing);
                        }
                        updateChecklistUi(hasMap, !pois.isEmpty(), brouterOk);
                        renderFileRows(containerMapsList, maps, 1);
                        renderFileRows(containerPoisList, pois, 2);
                        renderFileRows(containerGpxList, gpxs, 0);
                    }
                });
            }
        });
    }

    private void updateChecklistUi(boolean hasMap, boolean hasPoi, boolean brouterOk) {
        int okColor = getResources().getColor(R.color.pp_accent);
        int todoColor = getResources().getColor(R.color.pp_danger);
        int secondaryColor = getResources().getColor(R.color.pp_text_secondary);

        txtStepMap.setText(hasMap ? R.string.data_step_map_ok : R.string.data_step_map_missing);
        txtStepMap.setTextColor(hasMap ? okColor : todoColor);

        txtStepPoi.setText(hasPoi ? R.string.data_step_poi_ok : R.string.data_step_poi_missing);
        txtStepPoi.setTextColor(hasPoi ? okColor : secondaryColor);

        if (brouterOk) {
            txtStepBrouter.setText(R.string.data_step_brouter_ok);
            txtStepBrouter.setTextColor(okColor);
        } else if (hasMap) {
            txtStepBrouter.setText(getString(R.string.data_step_brouter_builtin, computedRd5Name));
            txtStepBrouter.setTextColor(okColor);
        } else {
            txtStepBrouter.setText(getString(R.string.data_step_brouter_missing, computedRd5Name));
            txtStepBrouter.setTextColor(todoColor);
        }
    }

    private List<DataFileItem> inspectFiles(List<File> files, int kind) {
        List<DataFileItem> out = new ArrayList<DataFileItem>();
        if (files == null) {
            return out;
        }
        for (int i = 0; i < files.size(); i++) {
            File f = files.get(i);
            if (kind == 1) {
                out.add(readMapDataItem(f));
            } else if (kind == 2) {
                out.add(readPoiDataItem(f));
            } else {
                out.add(new DataFileItem(f, readGpxSummary(f), null, 0.0, 0.0, false));
            }
        }
        return out;
    }

    private String readGpxSummary(File file) {
        FileInputStream fis = null;
        try {
            fis = new FileInputStream(file);
            GpxCodec.GpxRoute route = GpxCodec.parseGpx(fis);
            int pts = route.getTrackPoints().size();
            if (pts == 0) {
                return null;
            }
            boolean ja = "ja".equals(Locale.getDefault().getLanguage());
            String distStr = GeoMath.formatDistance(route.getTotalDistanceMeters(), ja);
            StringBuilder sb = new StringBuilder(getString(R.string.data_gpx_stats_fmt, distStr, pts));
            if (route.hasElevation()) {
                sb.append(" • +").append(GeoMath.formatElevation(route.getElevationGainMeters()));
                sb.append("/-").append(GeoMath.formatElevation(route.getElevationLossMeters()));
            }
            long durMs = route.getDurationMillis();
            if (durMs >= 60000L) {
                long mins = durMs / 60000L;
                sb.append(" • ").append(mins).append(ja ? "分" : "m");
            }
            return sb.toString();
        } catch (Exception ignored) {
            return null;
        } finally {
            if (fis != null) {
                try {
                    fis.close();
                } catch (Exception ignored) {
                }
            }
        }
    }

    private String buildMetaLine(long epochMillis, String comment) {
        StringBuilder sb = new StringBuilder();
        String dateStr = AttributionDialogHelper.formatUtcDate(epochMillis);
        if (!dateStr.isEmpty()) {
            sb.append(getString(R.string.data_meta_date_fmt, dateStr));
        }
        if (comment != null && !comment.trim().isEmpty()) {
            if (sb.length() > 0) {
                sb.append(" • ");
            }
            sb.append(comment.trim());
        }
        return sb.length() > 0 ? sb.toString() : null;
    }

    private DataFileItem readMapDataItem(File file) {
        MapFile mapFile = null;
        String area = null;
        String meta = null;
        double cLat = 0.0;
        double cLon = 0.0;
        boolean hasCenter = false;
        try {
            mapFile = new MapFile(file);
            MapFileInfo info = mapFile.getMapFileInfo();
            if (info != null) {
                if (info.boundingBox != null) {
                    area = formatBoundingBox(info.boundingBox);
                    LatLong center = info.boundingBox.getCenterPoint();
                    cLat = center.latitude;
                    cLon = center.longitude;
                    hasCenter = true;
                }
                meta = buildMetaLine(info.mapDate, info.comment);
            }
        } catch (Throwable ignored) {
        } finally {
            if (mapFile != null) {
                try {
                    mapFile.close();
                } catch (Throwable ignored) {
                }
            }
        }
        return new DataFileItem(file, area, meta, cLat, cLon, hasCenter);
    }

    private DataFileItem readPoiDataItem(File file) {
        PoiPersistenceManager manager = null;
        String area = null;
        String meta = null;
        try {
            manager = AndroidPoiPersistenceManagerFactory.getPoiPersistenceManager(file.getAbsolutePath());
            if (manager != null) {
                manager.readPoiFileInfo();
                PoiFileInfo info = manager.getPoiFileInfo();
                if (info != null) {
                    if (info.bounds != null) {
                        area = formatBoundingBox(info.bounds);
                    }
                    meta = buildMetaLine(info.date, info.comment);
                }
            }
        } catch (Throwable ignored) {
        } finally {
            if (manager != null) {
                try {
                    manager.close();
                } catch (Throwable ignored) {
                }
            }
        }
        return new DataFileItem(file, area, meta, 0.0, 0.0, false);
    }

    private static String formatBoundingBox(BoundingBox bb) {
        return String.format(
                Locale.US,
                "%.2f..%.2f, %.2f..%.2f",
                bb.minLatitude,
                bb.maxLatitude,
                bb.minLongitude,
                bb.maxLongitude
        );
    }

    private void renderFileRows(LinearLayout container, List<DataFileItem> items, final int kind) {
        final boolean isGpx = (kind == 0);
        final boolean isMap = (kind == 1);
        container.removeAllViews();
        if (items.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText(R.string.data_none);
            empty.setTextColor(getResources().getColor(R.color.pp_text_secondary));
            empty.setTextSize(12f);
            container.addView(empty);
            return;
        }

        int pad = dp(6);
        int gap = dp(4);
        for (int i = 0; i < items.size(); i++) {
            final DataFileItem item = items.get(i);
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackgroundColor(getResources().getColor(R.color.pp_surface_alt));
            row.setPadding(pad, pad, pad, pad);
            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
            );
            rowLp.bottomMargin = gap;
            row.setLayoutParams(rowLp);

            LinearLayout infoCol = new LinearLayout(this);
            infoCol.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams infoLp = new LinearLayout.LayoutParams(
                    0,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    1f
            );
            infoCol.setLayoutParams(infoLp);

            double mb = item.file.length() / (1024.0 * 1024.0);
            TextView txtTitle = new TextView(this);
            txtTitle.setText(item.file.getName() + String.format(Locale.US, " (%.1f MB)", mb));
            txtTitle.setTextColor(getResources().getColor(R.color.pp_text_primary));
            txtTitle.setTextSize(12f);
            infoCol.addView(txtTitle);

            if (item.areaSummary != null) {
                TextView txtArea = new TextView(this);
                txtArea.setText(isGpx
                        ? item.areaSummary
                        : getString(R.string.data_area_format, item.areaSummary));
                txtArea.setTextColor(getResources().getColor(R.color.pp_text_secondary));
                txtArea.setTextSize(11f);
                infoCol.addView(txtArea);
            }
            if (item.metaSummary != null) {
                TextView txtMeta = new TextView(this);
                txtMeta.setText(item.metaSummary);
                txtMeta.setTextColor(getResources().getColor(R.color.pp_text_secondary));
                txtMeta.setTextSize(10f);
                infoCol.addView(txtMeta);
            }

            row.addView(infoCol);

            if (isMap && item.hasCenter) {
                View.OnClickListener jumpListener = new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        Intent out = new Intent();
                        out.putExtra(RESULT_JUMP_MAP_LAT, item.centerLat);
                        out.putExtra(RESULT_JUMP_MAP_LON, item.centerLon);
                        setResult(RESULT_OK, out);
                        finish();
                    }
                };
                infoCol.setOnClickListener(jumpListener);
                Button btnShowMap = new Button(this);
                btnShowMap.setText(R.string.search_show_on_map);
                btnShowMap.setTextSize(11f);
                btnShowMap.setMinWidth(0);
                btnShowMap.setMinimumWidth(0);
                btnShowMap.setMinHeight(0);
                btnShowMap.setMinimumHeight(0);
                btnShowMap.setPadding(dp(8), dp(4), dp(8), dp(4));
                btnShowMap.setOnClickListener(jumpListener);
                row.addView(btnShowMap);
            } else if (isGpx) {
                infoCol.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        showGpxActionDialog(item.file);
                    }
                });
                Button btnExport = new Button(this);
                btnExport.setText(R.string.data_gpx_export);
                btnExport.setTextSize(11f);
                btnExport.setMinWidth(0);
                btnExport.setMinimumWidth(0);
                btnExport.setMinHeight(0);
                btnExport.setMinimumHeight(0);
                btnExport.setPadding(dp(8), dp(4), dp(8), dp(4));
                btnExport.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        pendingExportGpxFile = item.file;
                        Api19Saf.createGpxDocument(DataManagerActivity.this, REQ_EXPORT_GPX, item.file.getName());
                    }
                });
                row.addView(btnExport);
            }

            Button btnDelete = new Button(this);
            btnDelete.setText(R.string.data_delete);
            btnDelete.setTextSize(11f);
            btnDelete.setMinWidth(0);
            btnDelete.setMinimumWidth(0);
            btnDelete.setMinHeight(0);
            btnDelete.setMinimumHeight(0);
            btnDelete.setPadding(dp(8), dp(4), dp(8), dp(4));
            btnDelete.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    confirmDelete(item.file);
                }
            });

            row.addView(btnDelete);
            container.addView(row);
        }
    }

    private void showGpxActionDialog(final File file) {
        if (activeDialog != null && activeDialog.isShowing()) {
            activeDialog.dismiss();
        }
        String[] actions = new String[] {
                getString(R.string.search_show_on_map),
                getString(R.string.data_gpx_reverse),
                getString(R.string.data_gpx_export),
                getString(R.string.data_delete)
        };
        activeDialog = new AlertDialog.Builder(this)
                .setTitle(file.getName())
                .setItems(actions, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        if (which == 0 || which == 1) {
                            Intent out = new Intent();
                            out.putExtra(RESULT_LOAD_GPX_PATH, file.getAbsolutePath());
                            out.putExtra(RESULT_REVERSE_GPX, which == 1);
                            setResult(RESULT_OK, out);
                            finish();
                        } else if (which == 2) {
                            pendingExportGpxFile = file;
                            Api19Saf.createGpxDocument(DataManagerActivity.this, REQ_EXPORT_GPX, file.getName());
                        } else if (which == 3) {
                            confirmDelete(file);
                        }
                    }
                })
                .setNegativeButton(R.string.action_close, null)
                .show();
    }

    private void confirmDelete(final File file) {
        if (activeDialog != null && activeDialog.isShowing()) {
            activeDialog.dismiss();
        }
        activeDialog = new AlertDialog.Builder(this)
                .setTitle(R.string.data_delete_confirm_title)
                .setMessage(getString(R.string.data_delete_confirm_msg, file.getName()))
                .setPositiveButton(R.string.data_delete, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        if (file.delete()) {
                            Toast.makeText(
                                    DataManagerActivity.this,
                                    getString(R.string.data_deleted_toast, file.getName()),
                                    Toast.LENGTH_SHORT
                            ).show();
                            hasChanges = true;
                            setResult(RESULT_OK);
                            refreshDataLists();
                        }
                    }
                })
                .setNegativeButton(R.string.action_close, null)
                .show();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private void setImportingUi(boolean busy) {
        importing = busy;
        btnImport.setEnabled(!busy);
        layoutImportProgress.setVisibility(busy ? View.VISIBLE : View.GONE);
        if (busy) {
            txtImportProgress.setText(R.string.data_importing_progress);
            progressImportBar.setIndeterminate(true);
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null) {
            return;
        }
        final Uri uri = data.getData();
        if (uri == null) {
            return;
        }
        if (requestCode == REQ_IMPORT_FILE) {
            handleImportFileResult(uri);
        } else if (requestCode == REQ_EXPORT_GPX) {
            handleExportGpxResult(uri);
        } else if (requestCode == REQ_EXPORT_BOOKMARKS) {
            handleExportBookmarksResult(uri);
        } else if (requestCode == REQ_IMPORT_BOOKMARKS) {
            handleImportBookmarksResult(uri);
        }
    }

    private void handleImportFileResult(final Uri uri) {
        setImportingUi(true);
        final FileImporter.ProgressListener listener = new FileImporter.ProgressListener() {
            @Override
            public void onProgress(final String filename, final long bytesWritten, final long totalBytes) {
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (isFinishing() || isDestroyed()) {
                            return;
                        }
                        updateImportProgressViews(
                                DataManagerActivity.this,
                                txtImportProgress,
                                progressImportBar,
                                filename,
                                bytesWritten,
                                totalBytes
                        );
                    }
                });
            }
        };
        workerExecutor.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    final List<FileImporter.ImportResult> resList =
                            FileImporter.importAllFromUri(DataManagerActivity.this, uri, listener);
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            if (isFinishing() || isDestroyed()) {
                                return;
                            }
                            setImportingUi(false);
                            String msg;
                            if (resList.size() == 1) {
                                msg = getString(R.string.data_import_success, resList.get(0).file.getName());
                            } else {
                                msg = getString(
                                        R.string.data_import_zip_count,
                                        resList.size(),
                                        resList.get(0).file.getName()
                                );
                            }
                            Toast.makeText(DataManagerActivity.this, msg, Toast.LENGTH_SHORT).show();
                            hasChanges = true;
                            setResult(RESULT_OK);
                            refreshDataLists();
                        }
                    });
                } catch (final Exception e) {
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            if (isFinishing() || isDestroyed()) {
                                return;
                            }
                            setImportingUi(false);
                            Toast.makeText(
                                    DataManagerActivity.this,
                                    getString(R.string.data_import_failed, String.valueOf(e.getMessage())),
                                    Toast.LENGTH_LONG
                            ).show();
                        }
                    });
                }
            }
        });
    }

    private void handleExportGpxResult(final Uri uri) {
        final File src = pendingExportGpxFile;
        pendingExportGpxFile = null;
        if (src == null || !src.exists()) {
            return;
        }
        workerExecutor.execute(new Runnable() {
            @Override
            public void run() {
                InputStream in = null;
                OutputStream out = null;
                try {
                    in = new FileInputStream(src);
                    out = getContentResolver().openOutputStream(uri);
                    if (out == null) {
                        throw new IllegalStateException("Cannot open output stream");
                    }
                    byte[] buf = new byte[16384];
                    int n;
                    while ((n = in.read(buf)) >= 0) {
                        if (n > 0) {
                            out.write(buf, 0, n);
                        }
                    }
                    out.flush();
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            Toast.makeText(DataManagerActivity.this, R.string.data_gpx_exported_toast, Toast.LENGTH_SHORT).show();
                        }
                    });
                } catch (final Exception e) {
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            Toast.makeText(
                                    DataManagerActivity.this,
                                    getString(R.string.track_save_failed, String.valueOf(e.getMessage())),
                                    Toast.LENGTH_LONG
                            ).show();
                        }
                    });
                } finally {
                    closeQuiet(in);
                    closeQuiet(out);
                }
            }
        });
    }

    private void handleExportBookmarksResult(final Uri uri) {
        workerExecutor.execute(new Runnable() {
            @Override
            public void run() {
                BufferedWriter bw = null;
                try {
                    OutputStream out = getContentResolver().openOutputStream(uri);
                    if (out == null) {
                        throw new IllegalStateException("Cannot open output stream");
                    }
                    final int count = BookmarkStore.loadAll(DataManagerActivity.this).size();
                    bw = new BufferedWriter(new OutputStreamWriter(out, "UTF-8"));
                    BookmarkStore.exportAllToGpx(DataManagerActivity.this, bw);
                    bw.flush();
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            Toast.makeText(
                                    DataManagerActivity.this,
                                    getString(R.string.data_bookmarks_exported, count),
                                    Toast.LENGTH_SHORT
                            ).show();
                        }
                    });
                } catch (final Exception e) {
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            Toast.makeText(
                                    DataManagerActivity.this,
                                    getString(R.string.track_save_failed, String.valueOf(e.getMessage())),
                                    Toast.LENGTH_LONG
                            ).show();
                        }
                    });
                } finally {
                    closeQuiet(bw);
                }
            }
        });
    }

    private void handleImportBookmarksResult(final Uri uri) {
        workerExecutor.execute(new Runnable() {
            @Override
            public void run() {
                InputStream in = null;
                try {
                    in = getContentResolver().openInputStream(uri);
                    if (in == null) {
                        throw new IllegalStateException(getString(R.string.import_err_open_stream));
                    }
                    final int added = BookmarkStore.importWaypointsFromGpx(DataManagerActivity.this, in);
                    final int total = BookmarkStore.loadAll(DataManagerActivity.this).size();
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            hasChanges = true;
                            setResult(RESULT_OK);
                            Toast.makeText(
                                    DataManagerActivity.this,
                                    getString(R.string.data_bookmarks_imported, added, total),
                                    Toast.LENGTH_SHORT
                            ).show();
                        }
                    });
                } catch (final Exception e) {
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            Toast.makeText(
                                    DataManagerActivity.this,
                                    getString(R.string.data_import_failed, String.valueOf(e.getMessage())),
                                    Toast.LENGTH_LONG
                            ).show();
                        }
                    });
                } finally {
                    closeQuiet(in);
                }
            }
        });
    }

    private static void closeQuiet(java.io.Closeable closeable) {
        if (closeable != null) {
            try {
                closeable.close();
            } catch (Exception ignored) {
            }
        }
    }
}
