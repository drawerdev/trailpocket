// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.hardware.GeomagneticField;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.location.Location;
import android.net.Uri;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.view.Display;
import android.view.KeyEvent;
import android.view.MenuItem;
import android.view.Surface;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.ProgressBar;
import android.widget.RelativeLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.mapsforge.core.model.LatLong;
import org.mapsforge.map.android.view.MapView;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import io.github.drawerdev.pathpocket.R;
import io.github.drawerdev.pathpocket.compat.Api19Saf;
import io.github.drawerdev.pathpocket.compat.Api20Insets;
import io.github.drawerdev.pathpocket.compat.Api23Permission;
import io.github.drawerdev.pathpocket.compat.Api33Back;
import io.github.drawerdev.pathpocket.compat.Api33Notification;
import io.github.drawerdev.pathpocket.compat.ApiCompat;
import io.github.drawerdev.pathpocket.compat.LocationAssist;
import io.github.drawerdev.pathpocket.core.BookmarkItem;
import io.github.drawerdev.pathpocket.core.FixSelector;
import io.github.drawerdev.pathpocket.core.GeoMath;
import io.github.drawerdev.pathpocket.core.GpxCodec;
import io.github.drawerdev.pathpocket.core.LocationFilter;
import io.github.drawerdev.pathpocket.core.LocationFreshness;
import io.github.drawerdev.pathpocket.core.LocationStatus;
import io.github.drawerdev.pathpocket.core.Origin;
import io.github.drawerdev.pathpocket.core.PlusCodeCodec;
import io.github.drawerdev.pathpocket.core.SearchScorer;
import io.github.drawerdev.pathpocket.core.SpotlightProfile;
import io.github.drawerdev.pathpocket.core.MapTapPolicy;
import io.github.drawerdev.pathpocket.core.TurnCue;
import io.github.drawerdev.pathpocket.core.UiButtonSize;
import io.github.drawerdev.pathpocket.data.AppLanguage;
import io.github.drawerdev.pathpocket.data.AppPrefs;
import io.github.drawerdev.pathpocket.data.FileImporter;
import io.github.drawerdev.pathpocket.map.MapCanvasController;
import io.github.drawerdev.pathpocket.routing.BRouterClient;
import io.github.drawerdev.pathpocket.routing.NavigationEngine;
import io.github.drawerdev.pathpocket.routing.NavigationSession;
import io.github.drawerdev.pathpocket.search.BookmarkStore;
import io.github.drawerdev.pathpocket.search.MapFileSearcher;
import io.github.drawerdev.pathpocket.search.SearchCoordinator;

public class MainActivity extends Activity implements SensorEventListener, NavigationSession.UiListener {
    private static final int REQ_SEARCH = 1001;
    private static final int REQ_DATA_MANAGER = 1002;
    private static final int REQ_SETTINGS = 1003;
    private static final int REQ_IMPORT_FILE = 1004;
    private static final int REQ_PERM_LOCATION = 1101;
    private static final int REQ_PERM_NOTIF = 1102;

    private static final String STATE_MAP_LAT = "state_map_lat";
    private static final String STATE_MAP_LON = "state_map_lon";
    private static final String STATE_MAP_ZOOM = "state_map_zoom";
    private static final String STATE_BEARING = "state_bearing";
    private static final String STATE_SHEET_COLLAPSED = "state_sheet_collapsed";
    private static final String STATE_TOUCH_LOCKED = "state_touch_locked";
    private static final String STATE_SPOTLIGHT_CAT = "state_spotlight_cat";

    private static final float SENSOR_LOW_PASS_ALPHA = 0.20f;
    private static final long SENSOR_UI_INTERVAL_MS = 160L;
    private static final long GPS_BEARING_HOLD_MS = 4500L;
    private static final long DECLINATION_RECALC_MS = 60000L;
    private static final double DECLINATION_RECALC_DISTANCE_M = 50000.0;
    private static final long AGPS_COOLDOWN_MS = 60000L;
    private static final long LOCATION_STATUS_TICK_MS = 5000L;

    private MapView mapView;
    private MapCanvasController mapController;
    private NavigationSession navSession;
    private SensorManager sensorManager;
    private Display defaultDisplay;

    private final float[] accelReading = new float[3];
    private final float[] magnetReading = new float[3];
    private final float[] rawRotationMatrix = new float[9];
    private final float[] remappedRotationMatrix = new float[9];
    private boolean hasRotationVectorSensor;
    private boolean hasAccel;
    private boolean hasMagnet;
    private boolean hasCompassHeading;
    private float currentAzimuthDeg;
    private GeomagneticField geomagneticField;
    private double geomagneticLat = Double.NaN;
    private double geomagneticLon = Double.NaN;
    private long geomagneticElapsedMs;
    private float magneticDeclinationDeg;
    private boolean hasMagneticDeclination;
    private long lastSensorUiElapsedMs;
    private float lastRenderedBearingDeg;

    private View topContainer;
    private View searchBarRow;
    private LinearLayout searchBarPanel;
    private LinearLayout navBannerPanel;
    private HorizontalScrollView chipScroll;
    private View mapControlsLeft;
    private View mapControlsRight;
    private View crosshairOverlay;
    private View touchLockOverlay;
    private TextView txtSearchTrigger;
    private ImageButton btnMenu;
    private ImageButton btnClearSelection;
    private View noMapBannerPanel;
    private View onboardingCardPanel;
    private View mainImportProgressPanel;
    private TextView txtMainImportStatus;
    private ProgressBar progressMainImport;
    private boolean importingInMain;
    private View spotlightBannerPanel;
    private ProgressBar progressSpotlight;
    private TextView txtSpotlightBanner;
    private Button btnSpotlightList;
    private ImageButton btnSpotlightClear;
    private View anchorBannerPanel;
    private View locationBannerPanel;
    private TextView txtLocationBanner;
    private Button btnLocationSettings;
    private TextView txtAnchorBanner;
    private Button btnAnchorUseGps;
    private Button btnSetAnchorCenter;
    private Button btnGpxRec;
    private ImageButton btnTouchLock;
    private Button btnUnlockTouch;
    private ImageButton btnCompass;
    private ImageButton btnVoice;
    private ImageButton btnZoomIn;
    private ImageButton btnZoomOut;
    private ImageButton btnMyLocation;
    private TextView txtOsmAttribution;
    private TextView txtNavArrow;
    private TextView txtNavPrimary;
    private TextView txtNavSecondary;

    private ScrollView bottomSheetScroll;
    private ProgressBar progressRouteCalc;
    private TextView txtSheetTitle;
    private TextView txtSheetSubtitle;
    private TextView txtSheetPlusCode;
    private View sheetElevationRow;
    private TextView txtSheetElevation;
    private ElevationSparklineView viewElevationSparkline;
    private ImageButton btnSheetCollapse;
    private ImageButton btnSheetClose;
    private Button btnSheetMiniNav;
    private View sheetModeRow;
    private ImageButton btnModeWalk;
    private ImageButton btnModeBike;
    private View sheetActionRow;
    private Button btnRouteCalc;
    private Button btnNavToggle;
    private Button btnBookmarkToggle;
    private View sheetExtraRow;
    private Button btnSheetAnchor;
    private Button btnSheetHere;
    /** The location banner's button says "Use GPS" (hand-set position) rather than "Settings". */
    private boolean locationBannerOffersGps;
    private Button btnSheetReverse;
    private Button btnSheetEditBookmark;

    private final List<CategoryChipBinding> categoryChipBindings = new ArrayList<CategoryChipBinding>();
    private final ExecutorService spotlightExecutor = Executors.newSingleThreadExecutor();
    private CancellationSignal spotlightCancelSignal;
    private int spotlightSeq;
    private int pinLookupSeq;
    private String activeSpotlightCategory;
    private int spotlightRadiusTier;
    private boolean spotlightHasResults;
    private String activeSelectionExtra = "";
    private int lastRenderedRouteVersion = -1;
    private boolean touchLocked;
    private long lastAgpsElapsedMs;

    private int topBasePadL;
    private int topBasePadT;
    private int topBasePadR;
    private int topBasePadB;
    private int sheetBasePadL;
    private int sheetBasePadR;
    private int sheetBasePadB;
    private int controlsBaseMarginR;
    private int controlsBaseMarginL;
    private int controlsBaseMarginB;
    private int insetL;
    private int insetT;
    private int insetR;
    private int insetB;
    private UiButtonSize uiButtonSize;

    private boolean sheetCollapsed;
    private boolean userRequestedMyLocation;
    private boolean hasLastDrawnFix;
    private double lastDrawnLat;
    private double lastDrawnLon;
    private float lastDrawnAcc;
    private double myEle = Double.NaN;
    private boolean japanese;
    /** The locale the screen was built in. */
    private Locale createdLocale;
    private AlertDialog activeDialog;
    private PopupMenu activePopupMenu;
    private Object backCallbackToken;

    private static final class CategoryChipBinding {
        final TextView view;
        final String key;

        CategoryChipBinding(TextView view, String key) {
            this.view = view;
            this.key = key;
        }
    }

    @Override
    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(AppLanguage.wrap(newBase));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        createdLocale = Locale.getDefault();
        japanese = "ja".equals(createdLocale.getLanguage());
        navSession = NavigationSession.getInstance(this);
        sensorManager = (SensorManager) getSystemService(Context.SENSOR_SERVICE);
        defaultDisplay = getWindowManager().getDefaultDisplay();

        bindViews();
        captureBaseInsetsLayoutMetrics();
        if (ApiCompat.isAtLeast(20)) {
            Api20Insets.observe(findViewById(R.id.main_root), new Api20Insets.InsetsConsumer() {
                @Override
                public void onInsets(int left, int top, int right, int bottom) {
                    insetL = left;
                    insetT = top;
                    insetR = right;
                    insetB = bottom;
                    applyMainInsets();
                }
            });
        }
        applyButtonSizeStyling();

        double initLat = AppPrefs.getLastLat(this);
        double initLon = AppPrefs.getLastLon(this);
        int initZoom = AppPrefs.getLastZoom(this);
        if (savedInstanceState != null) {
            if (savedInstanceState.containsKey(STATE_MAP_LAT) && savedInstanceState.containsKey(STATE_MAP_LON)) {
                initLat = savedInstanceState.getDouble(STATE_MAP_LAT, initLat);
                initLon = savedInstanceState.getDouble(STATE_MAP_LON, initLon);
                initZoom = savedInstanceState.getInt(STATE_MAP_ZOOM, initZoom);
            }
            lastRenderedBearingDeg = savedInstanceState.getFloat(STATE_BEARING, 0f);
            sheetCollapsed = savedInstanceState.getBoolean(STATE_SHEET_COLLAPSED, false);
            touchLocked = savedInstanceState.getBoolean(STATE_TOUCH_LOCKED, false);
            activeSpotlightCategory = savedInstanceState.getString(STATE_SPOTLIGHT_CAT);
        } else if (navSession.isNavActive()) {
            sheetCollapsed = true;
        }

        mapController = new MapCanvasController(this, mapView);
        mapController.initialize(
                initLat,
                initLon,
                initZoom,
                AppPrefs.getThemeMode(this),
                createLongPressListener()
        );
        mapController.setOnMapTapListener(createMapTapListener());
        mapController.setOnUserMapMoveListener(new Runnable() {
            @Override
            public void run() {
                navSession.setFollowLocation(false);
                updateCrosshairAndAnchorUi();
            }
        });
        if (savedInstanceState == null) {
            mapController.centerOnLoadedMapsIfNeeded(true, initLat, initLon);
        } else if (Math.abs(lastRenderedBearingDeg) > 0.5f) {
            final float restoreBearing = lastRenderedBearingDeg;
            mapView.post(new Runnable() {
                @Override
                public void run() {
                    if (!isFinishing() && !isDestroyed()) {
                        mapController.setBearingDegrees(restoreBearing);
                    }
                }
            });
        }

        applyUiThemeStyling();
        refreshMapStatusBanner();
        updateModeButtons();
        updateTouchLockUi();
        restoreUiFromSession();
        if (activeSpotlightCategory != null) {
            runSpotlightQuery(activeSpotlightCategory);
        }

        if (savedInstanceState == null) {
            handleIncomingIntent(getIntent());
        }
        requestLocationPermissionIfNeeded();
    }

    private MapCanvasController.OnMapLongPressListener createLongPressListener() {
        return new MapCanvasController.OnMapLongPressListener() {
            @Override
            public void onMapLongPress(final double lat, final double lon) {
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (isFinishing() || isDestroyed() || navSession.isNavActive()) {
                            return;
                        }
                        if (isRouteShown()) {
                            Toast.makeText(MainActivity.this, R.string.map_target_locked, Toast.LENGTH_SHORT).show();
                            return;
                        }
                        final int seq = ++pinLookupSeq;
                        selectTarget(getString(R.string.dropped_pin_title), lat, lon, false, null, "");
                        mapController.resolveNearestLabelAsync(lat, lon, new MapCanvasController.OnNearestLabelListener() {
                            @Override
                            public void onNearestLabelResolved(double qLat, double qLon, MapFileSearcher.TapMatch match) {
                                if (seq != pinLookupSeq || isFinishing() || isDestroyed() || !navSession.hasSelection()) {
                                    return;
                                }
                                if (match == null || match.name.isEmpty()) {
                                    return;
                                }
                                double d = GeoMath.haversineMeters(navSession.getSelLat(), navSession.getSelLon(), qLat, qLon);
                                if (d > 5.0 || !getString(R.string.dropped_pin_title).equals(navSession.getSelName())) {
                                    return;
                                }
                                String nearTitle = getString(R.string.near_landmark_fmt, match.name);
                                navSession.setSelection(navSession.getSelLat(), navSession.getSelLon(), nearTitle,
                                        navSession.getSelBookmarkId());
                                txtSearchTrigger.setText(nearTitle);
                                txtSheetTitle.setText(nearTitle);
                            }
                        });
                    }
                });
            }
        };
    }

    private MapCanvasController.OnMapTapListener createMapTapListener() {
        return new MapCanvasController.OnMapTapListener() {
            @Override
            public void onSpotlightPinTapped(SearchScorer.Candidate candidate) {
                if (isFinishing() || isDestroyed() || candidate == null || isRouteShown()) {
                    return;
                }
                selectTarget(
                        candidate.getName(),
                        candidate.getLat(),
                        candidate.getLon(),
                        false,
                        candidate.isBookmark() ? candidate.getId() : null,
                        candidate.getExtraWithOriginalName()
                );
            }

            @Override
            public void onMapTapped(double lat, double lon, MapFileSearcher.TapMatch match) {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                MapTapPolicy.Action action = MapTapPolicy.onTap(
                        isRouteShown(), navSession.hasSelection(), match != null && !match.name.isEmpty());
                if (action == MapTapPolicy.Action.CLEAR) {
                    clearAllTargetAndNav();
                }
                if (action != MapTapPolicy.Action.SELECT) {
                    return;
                }
                StringBuilder extra = new StringBuilder();
                if (!match.originalName.isEmpty()) {
                    extra.append(match.originalName).append(" • ");
                }
                if (!match.category.isEmpty()) {
                    extra.append(match.category);
                } else {
                    extra.append(getString(R.string.map_tapped_poi));
                }
                if (!match.badges.isEmpty()) {
                    extra.append(" • ").append(match.badges);
                }
                selectTarget(match.name, match.lat, match.lon, false, null, extra.toString());
            }
        };
    }

    private boolean isRouteShown() {
        GpxCodec.GpxRoute route = navSession.getPreviewRoute();
        return MapTapPolicy.isRouteShown(navSession.isNavActive(), navSession.isRouteCalculating(),
                route != null && route.getTrackPoints().size() >= 2, navSession.isPreviewDirectRoute());
    }

    private void bindViews() {
        topContainer = findViewById(R.id.top_container);
        mapView = (MapView) findViewById(R.id.map_view);
        searchBarRow = findViewById(R.id.search_bar_row);
        searchBarPanel = (LinearLayout) findViewById(R.id.search_bar_panel);
        navBannerPanel = (LinearLayout) findViewById(R.id.nav_banner_panel);
        chipScroll = (HorizontalScrollView) findViewById(R.id.chip_scroll);
        mapControlsLeft = findViewById(R.id.map_controls_left);
        mapControlsRight = findViewById(R.id.map_controls_right);
        crosshairOverlay = findViewById(R.id.crosshair_overlay);
        touchLockOverlay = findViewById(R.id.touch_lock_overlay);
        txtSearchTrigger = (TextView) findViewById(R.id.txt_search_trigger);
        btnClearSelection = (ImageButton) findViewById(R.id.btn_clear_selection);
        noMapBannerPanel = findViewById(R.id.no_map_banner_panel);
        onboardingCardPanel = findViewById(R.id.onboarding_card_panel);
        mainImportProgressPanel = findViewById(R.id.main_import_progress_panel);
        txtMainImportStatus = (TextView) findViewById(R.id.txt_main_import_status);
        progressMainImport = (ProgressBar) findViewById(R.id.progress_main_import);
        spotlightBannerPanel = findViewById(R.id.spotlight_banner_panel);
        progressSpotlight = (ProgressBar) findViewById(R.id.progress_spotlight);
        txtSpotlightBanner = (TextView) findViewById(R.id.txt_spotlight_banner);
        btnSpotlightList = (Button) findViewById(R.id.btn_spotlight_list);
        btnSpotlightClear = (ImageButton) findViewById(R.id.btn_spotlight_clear);
        anchorBannerPanel = findViewById(R.id.anchor_banner_panel);
        locationBannerPanel = findViewById(R.id.location_banner_panel);
        txtLocationBanner = (TextView) findViewById(R.id.txt_location_banner);
        btnLocationSettings = (Button) findViewById(R.id.btn_location_settings);
        btnLocationSettings.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (locationBannerOffersGps) {
                    useGpsInsteadOfManual();
                } else {
                    openLocationSettings();
                }
            }
        });
        txtAnchorBanner = (TextView) findViewById(R.id.txt_anchor_banner);
        btnAnchorUseGps = (Button) findViewById(R.id.btn_anchor_use_gps);
        btnSetAnchorCenter = (Button) findViewById(R.id.btn_set_anchor_center);
        btnGpxRec = (Button) findViewById(R.id.btn_gpx_rec);
        btnTouchLock = (ImageButton) findViewById(R.id.btn_touch_lock);
        btnUnlockTouch = (Button) findViewById(R.id.btn_unlock_touch);
        btnCompass = (ImageButton) findViewById(R.id.btn_compass);
        btnVoice = (ImageButton) findViewById(R.id.btn_voice);
        btnVoice.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                boolean on = !AppPrefs.isVoiceGuidanceEnabled(MainActivity.this);
                navSession.setVoiceGuidanceEnabled(on);
                updateVoiceButtonUi();
                Toast.makeText(MainActivity.this, on ? R.string.voice_now_on : R.string.voice_now_off,
                        Toast.LENGTH_SHORT).show();
            }
        });
        btnZoomIn = (ImageButton) findViewById(R.id.btn_zoom_in);
        btnZoomOut = (ImageButton) findViewById(R.id.btn_zoom_out);
        btnMyLocation = (ImageButton) findViewById(R.id.btn_my_location);
        txtOsmAttribution = (TextView) findViewById(R.id.txt_osm_attribution);
        txtOsmAttribution.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                AttributionDialogHelper.show(MainActivity.this,
                        AttributionDialogHelper.loadMapSummariesFromStorage(MainActivity.this));
            }
        });
        txtNavArrow = (TextView) findViewById(R.id.txt_nav_arrow);
        txtNavPrimary = (TextView) findViewById(R.id.txt_nav_primary);
        txtNavSecondary = (TextView) findViewById(R.id.txt_nav_secondary);

        bottomSheetScroll = (ScrollView) findViewById(R.id.bottom_sheet_scroll);
        progressRouteCalc = (ProgressBar) findViewById(R.id.progress_route_calc);
        txtSheetTitle = (TextView) findViewById(R.id.txt_sheet_title);
        txtSheetSubtitle = (TextView) findViewById(R.id.txt_sheet_subtitle);
        txtSheetPlusCode = (TextView) findViewById(R.id.txt_sheet_plus_code);
        sheetElevationRow = findViewById(R.id.sheet_elevation_row);
        txtSheetElevation = (TextView) findViewById(R.id.txt_sheet_elevation);
        viewElevationSparkline = (ElevationSparklineView) findViewById(R.id.view_elevation_sparkline);
        btnSheetCollapse = (ImageButton) findViewById(R.id.btn_sheet_collapse);
        btnSheetClose = (ImageButton) findViewById(R.id.btn_sheet_close);
        btnSheetMiniNav = (Button) findViewById(R.id.btn_sheet_mini_nav);
        sheetModeRow = findViewById(R.id.sheet_mode_row);
        btnModeWalk = (ImageButton) findViewById(R.id.btn_mode_walk);
        btnModeBike = (ImageButton) findViewById(R.id.btn_mode_bike);
        sheetActionRow = findViewById(R.id.sheet_action_row);
        btnRouteCalc = (Button) findViewById(R.id.btn_route_calc);
        btnNavToggle = (Button) findViewById(R.id.btn_nav_toggle);
        btnBookmarkToggle = (Button) findViewById(R.id.btn_bookmark_toggle);
        sheetExtraRow = findViewById(R.id.sheet_extra_row);
        btnSheetAnchor = (Button) findViewById(R.id.btn_sheet_anchor);
        btnSheetHere = (Button) findViewById(R.id.btn_sheet_here);
        btnSheetReverse = (Button) findViewById(R.id.btn_sheet_reverse);
        btnSheetEditBookmark = (Button) findViewById(R.id.btn_sheet_edit_bookmark);

        btnMenu = (ImageButton) findViewById(R.id.btn_menu);
        btnMenu.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showMainMenu(v);
            }
        });

        txtSearchTrigger.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openSearch(activeSpotlightCategory);
            }
        });

        btnClearSelection.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (navSession.isNavActive()) {
                    confirmStopNavigation();
                } else {
                    clearAllTargetAndNav();
                }
            }
        });

        View.OnClickListener openDataManagerClick = new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openDataManagerActivity();
            }
        };
        noMapBannerPanel.setOnClickListener(openDataManagerClick);
        findViewById(R.id.btn_open_data_manager).setOnClickListener(openDataManagerClick);

        findViewById(R.id.btn_onboard_dl_japan).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (activeDialog != null && activeDialog.isShowing()) {
                    activeDialog.dismiss();
                }
                activeDialog = "ja".equals(Locale.getDefault().getLanguage())
                        ? DataManagerActivity.showPrefectureMapDialog(MainActivity.this)
                        : DataManagerActivity.showCountryMapDialog(MainActivity.this);
            }
        });
        findViewById(R.id.btn_onboard_dl_other).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (activeDialog != null && activeDialog.isShowing()) {
                    activeDialog.dismiss();
                }
                activeDialog = DataManagerActivity.showDownloadSourceDialog(MainActivity.this);
            }
        });
        findViewById(R.id.btn_onboard_import).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (!importingInMain) {
                    Api19Saf.openDocumentPicker(MainActivity.this, REQ_IMPORT_FILE);
                }
            }
        });

        categoryChipBindings.clear();
        bindChip(R.id.chip_eat, SpotlightProfile.CAT_EAT);
        bindChip(R.id.chip_food_supplies, SpotlightProfile.CAT_FOOD_SUPPLIES);
        bindChip(R.id.chip_station, SpotlightProfile.CAT_STATION);
        bindChip(R.id.chip_bus_stop, SpotlightProfile.CAT_BUS_STOP);
        bindChip(R.id.chip_emergency, SpotlightProfile.CAT_EMERGENCY);
        bindChip(R.id.chip_bookmarks, SpotlightProfile.CAT_BOOKMARKS);

        btnSpotlightList.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (!spotlightHasResults && activeSpotlightCategory != null
                        && !SpotlightProfile.CAT_BOOKMARKS.equals(activeSpotlightCategory)
                        && spotlightRadiusTier < 2) {
                    runSpotlightQuery(activeSpotlightCategory, spotlightRadiusTier + 1);
                } else {
                    openSearch(activeSpotlightCategory);
                }
            }
        });
        btnSpotlightClear.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                clearSpotlight();
            }
        });

        btnAnchorUseGps.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                navSession.clearManualAnchor();
                updateCrosshairAndAnchorUi();
                updateSubtitleForSelection();
                if (navSession.isNavActive() || navSession.isFollowLocation()) {
                    centerOnActiveOriginForNav(false);
                }
            }
        });

        btnSetAnchorCenter.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                LatLong center = mapController.getCenter();
                if (center == null) {
                    return;
                }
                setManualFixAt(center.latitude, center.longitude, null);
            }
        });

        btnGpxRec.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                toggleStandaloneRecording();
            }
        });

        btnTouchLock.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                touchLocked = true;
                updateTouchLockUi();
            }
        });

        btnUnlockTouch.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Toast.makeText(MainActivity.this, R.string.touch_unlock_button, Toast.LENGTH_SHORT).show();
            }
        });
        btnUnlockTouch.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                touchLocked = false;
                updateTouchLockUi();
                return true;
            }
        });

        findViewById(R.id.btn_compass).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                onCompassButtonClicked();
            }
        });
        findViewById(R.id.btn_zoom_in).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                mapController.zoomIn();
                recenterForActiveNavIfFollowing();
            }
        });
        findViewById(R.id.btn_zoom_out).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                mapController.zoomOut();
                recenterForActiveNavIfFollowing();
            }
        });
        findViewById(R.id.btn_my_location).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                navSession.clearManualAnchor();
                navSession.setFollowLocation(true);
                userRequestedMyLocation = true;
                updateCrosshairAndAnchorUi();
                updateCompassButtonUi();
                if (!NavigationSession.hasAnyLocationPermission(MainActivity.this)) {
                    requestLocationPermissionIfNeeded();
                    return;
                }
                long nowElapsed = SystemClock.elapsedRealtime();
                if ((nowElapsed - lastAgpsElapsedMs) >= AGPS_COOLDOWN_MS) {
                    lastAgpsElapsedMs = nowElapsed;
                    LocationAssist.triggerAgpsAssist(MainActivity.this);
                }
                navSession.refreshLocationTracking();
                Location cached = navSession.seedBestLastKnownLocation();
                if (navSession.hasLastKnownLocation()) {
                    double lat = navSession.getLastKnownLat();
                    double lon = navSession.getLastKnownLon();
                    mapController.showMyLocation(lat, lon, navSession.getLastKnownAcc(), getActiveHeadingDeg());
                    if (navSession.isNavActive()) centerCameraOnPoint(lat, lon, 0, navSession.isHeadingUp());
                    else mapController.setCenter(lat, lon);
                    userRequestedMyLocation = false;
                    updateCrosshairAndAnchorUi();
                    refreshLocationStatusUi();
                } else if (cached != null) {
                    mapController.setCenter(cached.getLatitude(), cached.getLongitude());
                    userRequestedMyLocation = false;
                }
            }
        });

        View.OnClickListener sheetToggleClick = new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                sheetCollapsed = !sheetCollapsed;
                applySheetState();
            }
        };
        btnSheetCollapse.setOnClickListener(sheetToggleClick);
        // Tapping any non-button area of the sheet toggles it (map-app style).
        findViewById(R.id.sheet_content_container).setOnClickListener(sheetToggleClick);

        btnSheetClose.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (navSession.isNavActive()) {
                    stopNavigation();
                } else {
                    clearAllTargetAndNav();
                }
            }
        });

        View.OnClickListener navToggleClick = new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (navSession.isNavActive()) {
                    stopNavigation();
                } else {
                    startNavigation();
                }
            }
        };
        btnNavToggle.setOnClickListener(navToggleClick);
        btnSheetMiniNav.setOnClickListener(navToggleClick);

        btnModeWalk.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                setTravelMode("foot");
            }
        });
        btnModeBike.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                setTravelMode("bicycle");
            }
        });

        btnRouteCalc.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                calculatePreviewRoute(false);
            }
        });

        btnBookmarkToggle.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (!navSession.hasSelection()) {
                    return;
                }
                BookmarkStore.ToggleResult res = BookmarkStore.toggleBookmarkWithResult(
                        MainActivity.this,
                        navSession.getSelBookmarkId(),
                        navSession.getSelName(),
                        navSession.getSelLat(),
                        navSession.getSelLon()
                );
                if (!res.persisted) {
                    Toast.makeText(MainActivity.this, R.string.bookmark_save_failed, Toast.LENGTH_SHORT).show();
                    return;
                }
                navSession.setSelBookmarkId(res.saved && res.item != null ? res.item.getId() : null);
                updateBookmarkButtonVisuals(res.saved);
                applySheetState();
            }
        });

        txtSheetPlusCode.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (!navSession.hasSelection()) {
                    return;
                }
                String code = PlusCodeCodec.encode(navSession.getSelLat(), navSession.getSelLon());
                ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                if (cm != null) {
                    cm.setPrimaryClip(ClipData.newPlainText("plus_code", code));
                    Toast.makeText(MainActivity.this, getString(R.string.plus_code_copied, code), Toast.LENGTH_SHORT).show();
                }
            }
        });

        btnSheetHere.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (!navSession.hasSelection()) {
                    return;
                }
                setManualFixAt(navSession.getSelLat(), navSession.getSelLon(), navSession.getSelName());
            }
        });

        btnSheetAnchor.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (!navSession.hasSelection()) {
                    return;
                }
                String label = navSession.getSelName();
                if (label == null || label.isEmpty()) {
                    label = getString(R.string.anchor_default_label);
                }
                navSession.setManualAnchor(navSession.getSelLat(), navSession.getSelLon(), label);
                updateCrosshairAndAnchorUi();
                updateSubtitleForSelection();
            }
        });

        btnSheetReverse.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                reverseLoadedRoute();
            }
        });

        btnSheetEditBookmark.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showEditBookmarkDialog();
            }
        });
    }

    private void captureBaseInsetsLayoutMetrics() {
        topBasePadL = topContainer.getPaddingLeft();
        topBasePadT = topContainer.getPaddingTop();
        topBasePadR = topContainer.getPaddingRight();
        topBasePadB = topContainer.getPaddingBottom();

        sheetBasePadL = bottomSheetScroll.getPaddingLeft();
        sheetBasePadR = bottomSheetScroll.getPaddingRight();
        sheetBasePadB = bottomSheetScroll.getPaddingBottom();

        RelativeLayout.LayoutParams lpR = (RelativeLayout.LayoutParams) mapControlsRight.getLayoutParams();
        controlsBaseMarginR = lpR.rightMargin;
        controlsBaseMarginB = lpR.bottomMargin;
        RelativeLayout.LayoutParams lpL = (RelativeLayout.LayoutParams) mapControlsLeft.getLayoutParams();
        controlsBaseMarginL = lpL.leftMargin;
    }

    private void applyMainInsets() {
        topContainer.setPadding(
                topBasePadL + insetL,
                topBasePadT + insetT,
                topBasePadR + insetR,
                topBasePadB
        );
        bottomSheetScroll.setPadding(
                sheetBasePadL + insetL,
                bottomSheetScroll.getPaddingTop(),
                sheetBasePadR + insetR,
                sheetBasePadB + insetB
        );
        // The map runs under the navigation bar on Android 15+; keep the scale bar above it.
        mapView.getMapScaleBar().setMarginVertical(insetB);
        updateControlsInsetsMargin();
    }

    private void updateControlsInsetsMargin() {
        boolean sheetVisible = bottomSheetScroll.getVisibility() == View.VISIBLE;
        int targetBottom = controlsBaseMarginB + (sheetVisible ? 0 : insetB);

        RelativeLayout.LayoutParams lpR = (RelativeLayout.LayoutParams) mapControlsRight.getLayoutParams();
        int targetRight = controlsBaseMarginR + insetR;
        if (lpR.rightMargin != targetRight || lpR.bottomMargin != targetBottom) {
            lpR.rightMargin = targetRight;
            lpR.bottomMargin = targetBottom;
            mapControlsRight.setLayoutParams(lpR);
        }

        RelativeLayout.LayoutParams lpL = (RelativeLayout.LayoutParams) mapControlsLeft.getLayoutParams();
        int targetLeft = controlsBaseMarginL + insetL;
        if (lpL.leftMargin != targetLeft || lpL.bottomMargin != targetBottom) {
            lpL.leftMargin = targetLeft;
            lpL.bottomMargin = targetBottom;
            mapControlsLeft.setLayoutParams(lpL);
        }
    }

    private void applyButtonSizeStyling() {
        DisplayMetrics dm = getResources().getDisplayMetrics();
        float widthDp = dm.widthPixels / dm.density;
        float heightDp = dm.heightPixels / dm.density;
        uiButtonSize = UiButtonSize.resolve(AppPrefs.getButtonSize(this), widthDp, heightDp);
        chipScroll.setVisibility(uiButtonSize.hideChips ? View.GONE : View.VISIBLE);
        btnZoomIn.setVisibility(uiButtonSize.hideZoomButtons ? View.GONE : View.VISIBLE);
        btnZoomOut.setVisibility(uiButtonSize.hideZoomButtons ? View.GONE : View.VISIBLE);
        setSquareControl(btnMyLocation, uiButtonSize.myLocationDp, dm);
        setSquareControl(btnCompass, uiButtonSize.roundDp, dm);
        setSquareControl(btnVoice, uiButtonSize.roundDp, dm);
        setSquareControl(btnZoomIn, uiButtonSize.roundDp, dm);
        setSquareControl(btnZoomOut, uiButtonSize.roundDp, dm);
        setSquareControl(btnTouchLock, uiButtonSize.touchLockDp, dm);
        setSquareControl(btnSpotlightClear, uiButtonSize.bannerHeightDp, dm);
        setHeight(btnGpxRec, uiButtonSize.pillHeightDp, dm, uiButtonSize.pillTextSp);
        setHeight(btnSetAnchorCenter, uiButtonSize.pillHeightDp, dm, uiButtonSize.pillTextSp);
        setMinimumHeight(searchBarRow, uiButtonSize.searchHeightDp, dm, 0f);
        setSquareControl(btnMenu, uiButtonSize.searchButtonDp, dm);
        setSquareControl(btnClearSelection, uiButtonSize.searchButtonDp, dm);
        ((TextView) findViewById(R.id.txt_search_trigger)).setTextSize(uiButtonSize.searchTextSp);
        int[] chips = { R.id.chip_eat, R.id.chip_food_supplies, R.id.chip_station, R.id.chip_bus_stop,
                R.id.chip_emergency, R.id.chip_bookmarks };
        for (int id : chips) {
            TextView chip = (TextView) findViewById(id);
            setHeight(chip, uiButtonSize.chipHeightDp, dm, uiButtonSize.chipTextSp);
            int pad = Math.round(uiButtonSize.chipPaddingDp * dm.density);
            chip.setPadding(pad, chip.getPaddingTop(), pad, chip.getPaddingBottom());
        }
        setSquareControl(btnSheetCollapse, uiButtonSize.sheetIconDp, dm);
        setSquareControl(btnSheetClose, uiButtonSize.sheetIconDp, dm);
        setHeight(btnModeWalk, uiButtonSize.modeHeightDp, dm, 0f);
        setHeight(btnModeBike, uiButtonSize.modeHeightDp, dm, 0f);
        setHeight(btnRouteCalc, uiButtonSize.primaryHeightDp, dm, uiButtonSize.primaryTextSp);
        setHeight(btnNavToggle, uiButtonSize.primaryHeightDp, dm, uiButtonSize.primaryTextSp);
        setHeight(btnBookmarkToggle, uiButtonSize.primaryHeightDp, dm, uiButtonSize.primaryTextSp);
        int[] secondary = { R.id.btn_sheet_mini_nav, R.id.btn_sheet_here, R.id.btn_sheet_anchor,
                R.id.btn_sheet_reverse, R.id.btn_sheet_edit_bookmark };
        for (int id : secondary) setHeight(findViewById(id), uiButtonSize.secondaryHeightDp, dm, uiButtonSize.secondaryTextSp);
        int[] banners = { R.id.btn_spotlight_list, R.id.btn_location_settings, R.id.btn_anchor_use_gps,
                R.id.btn_open_data_manager };
        for (int id : banners) setMinimumHeight(findViewById(id), uiButtonSize.bannerHeightDp, dm, uiButtonSize.bannerTextSp);
        topBasePadT = Math.round((uiButtonSize.compactTopPadding ? 3f : 6f) * dm.density);
        topBasePadB = Math.round((uiButtonSize.compactTopPadding ? 2f : 6f) * dm.density);
        applyMainInsets();
    }

    private static void setSquareControl(View v, float sizeDp, DisplayMetrics dm) {
        int sizePx = Math.round(sizeDp * dm.density);
        ViewGroup.LayoutParams lp = v.getLayoutParams();
        if (lp != null) {
            lp.width = sizePx;
            lp.height = sizePx;
            v.setLayoutParams(lp);
        }
        int padPx = Math.round(Math.max(4f, Math.min(12f, sizeDp * 0.16f)) * dm.density);
        v.setPadding(padPx, padPx, padPx, padPx);
    }

    private static void setHeight(View v, float heightDp, DisplayMetrics dm, float textSp) {
        ViewGroup.LayoutParams lp = v.getLayoutParams();
        if (lp != null) { lp.height = Math.round(heightDp * dm.density); v.setLayoutParams(lp); }
        v.setMinimumHeight(0);
        if (textSp > 0f && v instanceof TextView) ((TextView) v).setTextSize(textSp);
    }

    private static void setMinimumHeight(View v, float heightDp, DisplayMetrics dm, float textSp) {
        ViewGroup.LayoutParams lp = v.getLayoutParams();
        if (lp != null) { lp.height = ViewGroup.LayoutParams.WRAP_CONTENT; v.setLayoutParams(lp); }
        v.setMinimumHeight(Math.round(heightDp * dm.density));
        int horizontalPadding = Math.round(Math.max(4f, heightDp * 0.2f) * dm.density);
        v.setPadding(horizontalPadding, v.getPaddingTop(), horizontalPadding, v.getPaddingBottom());
        if (textSp > 0f && v instanceof TextView) ((TextView) v).setTextSize(textSp);
    }

    /**
     * The voice switch is shown while a route or navigation is on screen, where guidance speaks
     * or is about to. It shows the current state: a speaker with waves when on, crossed when off.
     */
    private void updateVoiceButtonUi() {
        if (btnVoice == null) {
            return;
        }
        GpxCodec.GpxRoute route = navSession.getPreviewRoute();
        boolean hasRoute = route != null && route.getTrackPoints().size() >= 2;
        // A straight-line guide (no road route) also speaks, on arrival.
        boolean show = navSession.isNavActive()
                || (navSession.hasSelection() && (hasRoute || navSession.isPreviewDirectRoute()));
        btnVoice.setVisibility(show ? View.VISIBLE : View.GONE);
        if (!show) {
            return;
        }
        boolean on = AppPrefs.isVoiceGuidanceEnabled(this);
        boolean eink = AppPrefs.isEinkTheme(this);
        int color = getResources().getColor(eink ? R.color.pp_eink_fg
                : (on ? R.color.pp_text_primary : R.color.pp_danger));
        SvgIconCache.apply(btnVoice, on ? SvgIconCache.ICON_VOICE_ON : SvgIconCache.ICON_VOICE_OFF,
                uiButtonSize != null ? uiButtonSize.roundIconDp : 18f, color);
        btnVoice.setContentDescription(getString(on ? R.string.voice_turn_off : R.string.voice_turn_on));
    }

    /** Switches the compass button between heading-up and north-up while navigating. */
    private void onCompassButtonClicked() {
        if (!navSession.isNavActive()) {
            navSession.setHeadingUp(false);
            lastRenderedBearingDeg = 0f;
            mapController.resetNorth();
            updateCompassButtonUi();
            return;
        }
        if (navSession.isHeadingUp()) {
            navSession.setHeadingUp(false);
            lastRenderedBearingDeg = 0f;
            mapController.resetNorth();
            recenterForActiveNavIfFollowing();
            Toast.makeText(this, R.string.compass_mode_north_up, Toast.LENGTH_SHORT).show();
        } else {
            navSession.setHeadingUp(true);
            navSession.setFollowLocation(true);
            updateCrosshairAndAnchorUi();
            float heading = getActiveHeadingDeg();
            if (!Float.isNaN(heading)) {
                lastRenderedBearingDeg = (float) GeoMath.normalizeDegrees(heading);
            }
            recenterForActiveNavIfFollowing(true);
            Toast.makeText(this, R.string.compass_mode_heading_up, Toast.LENGTH_SHORT).show();
        }
        updateCompassButtonUi();
    }

    /**
     * Shows the compass mode: a solid heading arrow while the map follows the walking direction,
     * and the ring-and-needle compass when north is up.
     */
    private void updateCompassButtonUi() {
        if (btnCompass == null) {
            return;
        }
        boolean eink = AppPrefs.isEinkTheme(this);
        if (navSession.isNavActive() && navSession.isHeadingUp()) {
            int color = getResources().getColor(eink ? R.color.pp_eink_fg : R.color.pp_primary);
            SvgIconCache.apply(btnCompass, SvgIconCache.ICON_COMPASS_HEADING,
                    uiButtonSize != null ? uiButtonSize.roundIconDp : 19f, color);
            btnCompass.setContentDescription(getString(R.string.btn_compass_heading_up));
        } else {
            int stroke = getResources().getColor(eink ? R.color.pp_eink_fg : R.color.pp_text_primary);
            int north = getResources().getColor(eink ? R.color.pp_eink_fg : R.color.pp_danger);
            SvgIconCache.applyCompass(btnCompass, uiButtonSize != null ? uiButtonSize.roundIconDp : 19f, stroke, north);
            btnCompass.setContentDescription(getString(R.string.btn_compass));
        }
    }

    /**
     * Keeps the screen on while navigating, so the route and the next turn stay in sight without
     * touching the device. The flag belongs to this window: it is dropped when the app leaves
     * the screen, and the device's own timeout applies again once navigation ends.
     */
    private void updateKeepScreenOn() {
        if (navSession.isNavActive()) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        } else {
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }
    }

    private void applySheetState() {
        updateCompassButtonUi();
        updateVoiceButtonUi();
        updateKeepScreenOn();
        boolean visible = navSession.hasSelection();
        bottomSheetScroll.setVisibility(visible ? View.VISIBLE : View.GONE);
        updateBackCallbackRegistration();
        if (!visible) {
            updateControlsInsetsMargin();
            return;
        }
        boolean navActive = navSession.isNavActive();
        boolean eink = AppPrefs.isEinkTheme(this);
        int secondaryIconColor = getResources().getColor(
                eink ? R.color.pp_eink_fg : R.color.pp_text_secondary);
        SvgIconCache.apply(btnSheetCollapse,
                sheetCollapsed ? SvgIconCache.ICON_CHEVRON_UP : SvgIconCache.ICON_CHEVRON_DOWN,
                uiButtonSize.sheetIconDp * 0.5f, secondaryIconColor);
        btnSheetCollapse.setContentDescription(getString(
                sheetCollapsed ? R.string.action_expand : R.string.action_collapse));
        btnSheetClose.setVisibility(navActive ? View.GONE : View.VISIBLE);
        btnSheetCollapse.setVisibility(navActive ? View.GONE : View.VISIBLE);
        findViewById(R.id.sheet_content_container).setContentDescription(getString(
                sheetCollapsed ? R.string.action_expand : R.string.action_collapse));

        GpxCodec.GpxRoute route = navSession.getPreviewRoute();
        boolean hasRoute = route != null && route.getTrackPoints().size() >= 2;
        boolean hasEle = hasRoute && route.hasElevation();
        boolean canReverse = hasRoute && !navActive;
        boolean hasBookmark = navSession.getSelBookmarkId() != null && !navActive;

        txtSheetSubtitle.setVisibility(View.VISIBLE);
        txtSheetSubtitle.setMaxLines(sheetCollapsed ? 1 : 3);
        txtSheetPlusCode.setVisibility((!sheetCollapsed && !hasRoute && !navActive) ? View.VISIBLE : View.GONE);
        btnSheetMiniNav.setVisibility(sheetCollapsed ? View.VISIBLE : View.GONE);

        sheetElevationRow.setVisibility((!sheetCollapsed && hasEle) ? View.VISIBLE : View.GONE);
        sheetModeRow.setVisibility((sheetCollapsed || navActive) ? View.GONE : View.VISIBLE);
        sheetActionRow.setVisibility(sheetCollapsed ? View.GONE : View.VISIBLE);
        btnRouteCalc.setVisibility((sheetCollapsed || navActive) ? View.GONE : View.VISIBLE);
        btnBookmarkToggle.setVisibility((sheetCollapsed || navActive) ? View.GONE : View.VISIBLE);

        updateNavButtonVisuals(navActive);

        btnSheetAnchor.setVisibility((!sheetCollapsed && !navActive) ? View.VISIBLE : View.GONE);
        btnSheetHere.setVisibility(!sheetCollapsed ? View.VISIBLE : View.GONE);
        btnSheetReverse.setVisibility((!sheetCollapsed && canReverse) ? View.VISIBLE : View.GONE);
        btnSheetEditBookmark.setVisibility((!sheetCollapsed && hasBookmark) ? View.VISIBLE : View.GONE);
        boolean anyExtra = (!sheetCollapsed && !navActive);
        sheetExtraRow.setVisibility(anyExtra ? View.VISIBLE : View.GONE);

        updateControlsInsetsMargin();
    }

    private void updateNavButtonVisuals(boolean navActive) {
        int labelRes = navActive ? R.string.action_stop_nav : R.string.action_start_nav;
        btnNavToggle.setText(labelRes);
        btnSheetMiniNav.setText(labelRes);
        boolean eink = AppPrefs.isEinkTheme(this);
        if (eink) {
            btnNavToggle.setBackgroundResource(R.drawable.bg_eink_chip_selected);
            btnSheetMiniNav.setBackgroundResource(R.drawable.bg_eink_chip_selected);
        } else {
            int bgRes = navActive ? R.drawable.bg_btn_danger : R.drawable.bg_btn_primary;
            btnNavToggle.setBackgroundResource(bgRes);
            btnSheetMiniNav.setBackgroundResource(bgRes);
        }
    }

    private void updateBookmarkButtonVisuals(boolean saved) {
        btnBookmarkToggle.setText(saved ? R.string.action_saved : R.string.action_save);
        boolean eink = AppPrefs.isEinkTheme(this);
        int selectedBg = eink ? R.drawable.bg_eink_chip_selected : R.drawable.bg_chip_selected;
        int normalBg = eink ? R.drawable.bg_eink_panel : R.drawable.bg_chip;
        int normalText = eink
                ? getResources().getColor(R.color.pp_eink_fg)
                : getResources().getColor(R.color.pp_text_primary);
        btnBookmarkToggle.setBackgroundResource(saved ? selectedBg : normalBg);
        btnBookmarkToggle.setTextColor(saved ? 0xFFFFFFFF : normalText);
    }

    private void updateRouteCalcBusyUi(boolean busy) {
        progressRouteCalc.setVisibility(busy ? View.VISIBLE : View.GONE);
        btnRouteCalc.setEnabled(!busy);
        btnRouteCalc.setText(busy ? R.string.route_calc_btn_busy : R.string.action_route);
    }

    private void bindChip(int id, final String category) {
        TextView view = (TextView) findViewById(id);
        categoryChipBindings.add(new CategoryChipBinding(view, category));
        view.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (category.equals(activeSpotlightCategory)) {
                    clearSpotlight();
                } else {
                    runSpotlightQuery(category);
                }
            }
        });
    }

    private void updateSpotlightChipStyles() {
        boolean eink = AppPrefs.isEinkTheme(this);
        int selectedBg = eink ? R.drawable.bg_eink_chip_selected : R.drawable.bg_chip_selected;
        int normalBg = eink ? R.drawable.bg_eink_panel : R.drawable.bg_chip;
        int normalText = eink
                ? getResources().getColor(R.color.pp_eink_fg)
                : getResources().getColor(R.color.pp_text_primary);
        for (int i = 0; i < categoryChipBindings.size(); i++) {
            CategoryChipBinding chip = categoryChipBindings.get(i);
            boolean selected = chip.key.equals(activeSpotlightCategory);
            chip.view.setBackgroundResource(selected ? selectedBg : normalBg);
            chip.view.setTextColor(selected ? 0xFFFFFFFF : normalText);
        }
        updateBackCallbackRegistration();
    }

    private void runSpotlightQuery(final String category) {
        runSpotlightQuery(category, 0);
    }

    private void runSpotlightQuery(final String category, final int requestedTier) {
        if (category == null) {
            clearSpotlight();
            return;
        }
        if (spotlightCancelSignal != null) {
            spotlightCancelSignal.cancel();
        }
        final CancellationSignal signal = new CancellationSignal();
        spotlightCancelSignal = signal;
        final int seq = ++spotlightSeq;
        activeSpotlightCategory = category;
        spotlightRadiusTier = Math.max(0, requestedTier);
        spotlightHasResults = false;
        updateSpotlightChipStyles();

        final double[] origin = getSearchOriginLatLon();
        final String originLabel = getSearchOriginLabel();
        if (!SpotlightProfile.CAT_BOOKMARKS.equals(category)) {
            double initScope = spotlightRadiusTier == 0 ? 7000.0 : (spotlightRadiusTier == 1 ? 15000.0 : 30000.0);
            mapController.showSpotlightScope(origin[0], origin[1], initScope, true);
        } else {
            mapController.clearSpotlightScope();
        }
        progressSpotlight.setVisibility(View.VISIBLE);
        btnSpotlightList.setVisibility(View.GONE);
        String approxScope;
        if (GeoMath.isImperial()) {
            String miles = spotlightRadiusTier == 0 ? "4〜6" : (spotlightRadiusTier == 1 ? "8〜16" : "12〜34");
            approxScope = japanese ? "約" + miles + "マイル" : "~" + miles.replace('〜', '–') + " mi";
        } else {
            approxScope = spotlightRadiusTier == 0
                    ? (japanese ? "約7〜10km" : "~7–10 km")
                    : (spotlightRadiusTier == 1 ? (japanese ? "約13〜25km" : "~13–25 km") : (japanese ? "約20〜55km" : "~20–55 km"));
        }
        txtSpotlightBanner.setText(getString(
                R.string.spotlight_searching_fmt,
                localizeCategoryName(category),
                originLabel,
                approxScope));
        spotlightBannerPanel.setVisibility(View.VISIBLE);

        spotlightExecutor.execute(new Runnable() {
            @Override
            public void run() {
                if (signal.isCanceled()) {
                    return;
                }
                final SearchCoordinator.SpotlightOutcome outcome = SearchCoordinator.searchSpotlight(
                        MainActivity.this,
                        category,
                        origin[0],
                        origin[1],
                        15,
                        spotlightRadiusTier,
                        signal
                );
                if (signal.isCanceled()) {
                    return;
                }
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (seq != spotlightSeq || isFinishing() || isDestroyed()) {
                            return;
                        }
                        progressSpotlight.setVisibility(View.GONE);
                        spotlightRadiusTier = outcome.radiusTierUsed;
                        List<SearchScorer.Candidate> hits = outcome.candidates;
                        if (hits.isEmpty()) {
                            spotlightHasResults = false;
                            mapController.clearSpotlightPins();
                            if (!SpotlightProfile.CAT_BOOKMARKS.equals(category)) {
                                double scopeMeters = outcome.searchedRadiusMeters > 0.0
                                        ? outcome.searchedRadiusMeters
                                        : 10000.0;
                                mapController.showSpotlightScope(origin[0], origin[1], scopeMeters, false);
                                txtSpotlightBanner.setText(getString(
                                        R.string.spotlight_empty_scope_fmt,
                                        localizeCategoryName(category),
                                        originLabel,
                                        GeoMath.formatDistance(scopeMeters, japanese)));
                                if (spotlightRadiusTier < 2) {
                                    btnSpotlightList.setText(R.string.spotlight_widen);
                                    btnSpotlightList.setVisibility(View.VISIBLE);
                                } else {
                                    btnSpotlightList.setVisibility(View.GONE);
                                }
                            } else {
                                mapController.clearSpotlightScope();
                                txtSpotlightBanner.setText(R.string.spotlight_empty);
                                btnSpotlightList.setVisibility(View.GONE);
                            }
                            spotlightBannerPanel.setVisibility(View.VISIBLE);
                            return;
                        }
                        spotlightHasResults = true;
                        btnSpotlightList.setText(R.string.spotlight_list);
                        double maxDistMeters = 300.0;
                        SearchScorer.Candidate nearest = null;
                        double nearestDist = Double.POSITIVE_INFINITY;
                        for (int i = 0; i < hits.size(); i++) {
                            SearchScorer.Candidate c = hits.get(i);
                            if (c == null) {
                                continue;
                            }
                            double d = GeoMath.haversineMeters(origin[0], origin[1], c.getLat(), c.getLon());
                            if (!Double.isNaN(d)) {
                                if (d > maxDistMeters) {
                                    maxDistMeters = d;
                                }
                                if (d < nearestDist) {
                                    nearestDist = d;
                                    nearest = c;
                                }
                            }
                        }
                        mapController.showSpotlightScope(origin[0], origin[1], maxDistMeters * 1.10, false);
                        mapController.showSpotlightPins(hits, category);
                        btnSpotlightList.setVisibility(View.VISIBLE);
                        String banner = getString(
                                R.string.spotlight_banner_scope_fmt,
                                localizeCategoryName(category),
                                hits.size(),
                                originLabel,
                                GeoMath.formatDistance(maxDistMeters, japanese));
                        if (outcome.widened) {
                            banner = banner + getString(R.string.spotlight_widened_note);
                        }
                        txtSpotlightBanner.setText(banner);
                        spotlightBannerPanel.setVisibility(View.VISIBLE);

                        boolean zoomedTooClose = mapController.getZoomLevel() > 16;
                        boolean nearestOffScreen = nearest != null
                                && !mapController.isPointInViewport(nearest.getLat(), nearest.getLon());
                        if (zoomedTooClose || nearestOffScreen) {
                            List<double[]> fitPts = new ArrayList<double[]>();
                            fitPts.add(new double[] { origin[0], origin[1] });
                            int fitCount = Math.min(5, hits.size());
                            for (int i = 0; i < fitCount; i++) {
                                SearchScorer.Candidate c = hits.get(i);
                                if (c != null) {
                                    fitPts.add(new double[] { c.getLat(), c.getLon() });
                                }
                            }
                            if (nearest != null) {
                                fitPts.add(new double[] { nearest.getLat(), nearest.getLon() });
                            }
                            fitRouteInVisibleMap(fitPts);
                        }
                    }
                });
            }
        });
    }

    private void clearSpotlight() {
        spotlightSeq++;
        if (spotlightCancelSignal != null) {
            spotlightCancelSignal.cancel();
            spotlightCancelSignal = null;
        }
        activeSpotlightCategory = null;
        spotlightRadiusTier = 0;
        spotlightHasResults = false;
        progressSpotlight.setVisibility(View.GONE);
        mapController.clearSpotlightPins();
        mapController.clearSpotlightScope();
        spotlightBannerPanel.setVisibility(View.GONE);
        updateSpotlightChipStyles();
    }

    private String localizeCategoryName(String category) {
        if (SpotlightProfile.CAT_FOOD_SUPPLIES.equals(category) || "convenience".equals(category)) {
            return getString(R.string.chip_food_supplies);
        }
        if (SpotlightProfile.CAT_EAT.equals(category)) {
            return getString(R.string.chip_eat);
        }
        if (SpotlightProfile.CAT_STATION.equals(category)) {
            return getString(R.string.chip_station);
        }
        if (SpotlightProfile.CAT_BUS_STOP.equals(category)) {
            return getString(R.string.chip_bus_stop);
        }
        if (SpotlightProfile.CAT_EMERGENCY.equals(category)) {
            return getString(R.string.chip_emergency);
        }
        if (SpotlightProfile.CAT_BOOKMARKS.equals(category)) {
            return getString(R.string.chip_bookmarks);
        }
        return "";
    }

    /**
     * Where search, distances and routes start from (see {@link Origin}).
     *
     * @param mapWhenMoved use the map center while the user has moved the map by hand (search
     *                     looks around what is on screen); distances and routes start from the
     *                     position even then, since the user may have moved the map to the goal
     */
    private Origin currentOrigin(boolean mapWhenMoved) {
        LatLong center = mapController != null ? mapController.getCenter() : null;
        return Origin.decide(
                navSession.hasManualAnchor(), navSession.getAnchorLat(), navSession.getAnchorLon(),
                !mapWhenMoved || navSession.isFollowLocation(),
                navSession.hasLastKnownLocation(), navSession.isManualFix(),
                navSession.getLastKnownLat(), navSession.getLastKnownLon(), navSession.getLastLocElapsedMs(),
                center != null, center != null ? center.latitude : 0.0, center != null ? center.longitude : 0.0,
                SystemClock.elapsedRealtime());
    }

    private double[] getSearchOriginLatLon() {
        Origin origin = currentOrigin(true);
        if (origin.kind == Origin.NONE) {
            return new double[] { AppPrefs.getLastLat(this), AppPrefs.getLastLon(this) };
        }
        return new double[] { origin.lat, origin.lon };
    }

    private String getSearchOriginLabel() {
        Origin origin = currentOrigin(true);
        switch (origin.kind) {
            case Origin.ANCHOR:
                return getString(R.string.origin_anchor);
            case Origin.CURRENT:
                return getString(R.string.origin_gps);
            case Origin.MANUAL:
                return getString(R.string.origin_manual);
            case Origin.OLD:
                return getString(R.string.origin_old, formatOriginAge(origin.ageMs));
            default:
                return getString(R.string.origin_map_center);
        }
    }

    /** "49 minutes ago", or "an unknown time ago" for a fix without a usable time. */
    private String formatOriginAge(long ageMs) {
        if (ageMs == LocationFreshness.AGE_UNKNOWN) {
            return getString(R.string.origin_age_unknown);
        }
        return formatLocationAge(ageMs);
    }

    private void openSearch(String category) {
        double[] origin = getSearchOriginLatLon();
        Intent intent = new Intent(this, SearchActivity.class);
        intent.putExtra(SearchActivity.EXTRA_CENTER_LAT, origin[0]);
        intent.putExtra(SearchActivity.EXTRA_CENTER_LON, origin[1]);
        intent.putExtra(SearchActivity.EXTRA_ORIGIN_LABEL, getSearchOriginLabel());
        if (category != null) {
            intent.putExtra(SearchActivity.EXTRA_CATEGORY, category);
        }
        startActivityForResult(intent, REQ_SEARCH);
    }

    private void openDataManagerActivity() {
        double[] origin = getSearchOriginLatLon();
        Intent intent = new Intent(this, DataManagerActivity.class);
        intent.putExtra(DataManagerActivity.EXTRA_CENTER_LAT, origin[0]);
        intent.putExtra(DataManagerActivity.EXTRA_CENTER_LON, origin[1]);
        startActivityForResult(intent, REQ_DATA_MANAGER);
    }

    private void showMainMenu(View anchor) {
        if (activePopupMenu != null) {
            activePopupMenu.dismiss();
        }
        PopupMenu popup = new PopupMenu(this, anchor);
        popup.getMenu().add(0, 1, 0, R.string.menu_data_manager);
        popup.getMenu().add(0, 2, 1, R.string.menu_import_file);
        popup.getMenu().add(0, 3, 2, R.string.menu_settings);
        popup.setOnMenuItemClickListener(new PopupMenu.OnMenuItemClickListener() {
            @Override
            public boolean onMenuItemClick(MenuItem item) {
                if (item.getItemId() == 1) {
                    openDataManagerActivity();
                    return true;
                }
                if (item.getItemId() == 2) {
                    Api19Saf.openDocumentPicker(MainActivity.this, REQ_IMPORT_FILE);
                    return true;
                }
                if (item.getItemId() == 3) {
                    startActivityForResult(new Intent(MainActivity.this, SettingsActivity.class), REQ_SETTINGS);
                    return true;
                }
                return false;
            }
        });
        activePopupMenu = popup;
        popup.show();
    }

    private void refreshMapStatusBanner() {
        boolean noMaps = mapController.getLoadedMapCount() == 0;
        noMapBannerPanel.setVisibility(noMaps ? View.VISIBLE : View.GONE);
        onboardingCardPanel.setVisibility(noMaps && !importingInMain ? View.VISIBLE : View.GONE);
        ((TextView) findViewById(R.id.txt_onboard_unit)).setText(
                GeoMath.isImperial() ? R.string.onboard_unit_mi : R.string.onboard_unit_km);
    }

    private void applyUiThemeStyling() {
        boolean eink = AppPrefs.isEinkTheme(this);
        searchBarRow.setBackgroundResource(eink ? R.drawable.bg_eink_panel : R.drawable.bg_search_bar);
        bottomSheetScroll.setBackgroundResource(eink ? R.drawable.bg_eink_panel : R.drawable.bg_bottom_sheet);
        onboardingCardPanel.setBackgroundResource(eink ? R.drawable.bg_eink_panel : R.drawable.bg_bottom_sheet);
        mainImportProgressPanel.setBackgroundResource(eink ? R.drawable.bg_eink_panel : R.drawable.bg_bottom_sheet);
        spotlightBannerPanel.setBackgroundResource(eink ? R.drawable.bg_eink_panel : R.drawable.bg_chip);
        btnSetAnchorCenter.setBackgroundResource(eink ? R.drawable.bg_eink_panel : R.drawable.bg_chip);
        btnTouchLock.setBackgroundResource(eink ? R.drawable.bg_eink_panel : R.drawable.bg_chip);
        txtOsmAttribution.setBackgroundResource(eink ? R.drawable.bg_eink_panel : R.drawable.bg_chip);
        txtOsmAttribution.setTextColor(getResources().getColor(
                eink ? R.color.pp_eink_fg : R.color.pp_text_secondary));
        btnSheetAnchor.setBackgroundResource(eink ? R.drawable.bg_eink_panel : R.drawable.bg_chip);
        btnSheetHere.setBackgroundResource(eink ? R.drawable.bg_eink_panel : R.drawable.bg_chip);
        btnSheetReverse.setBackgroundResource(eink ? R.drawable.bg_eink_panel : R.drawable.bg_chip);
        btnSheetEditBookmark.setBackgroundResource(eink ? R.drawable.bg_eink_panel : R.drawable.bg_chip);

        int ctrlBg = eink ? R.drawable.bg_eink_panel : R.drawable.bg_circle_button;
        btnCompass.setBackgroundResource(ctrlBg);
        btnZoomIn.setBackgroundResource(ctrlBg);
        btnZoomOut.setBackgroundResource(ctrlBg);
        btnMyLocation.setBackgroundResource(ctrlBg);

        int iconPrimaryColor = getResources().getColor(
                eink ? R.color.pp_eink_fg : R.color.pp_text_primary);
        int iconSecondaryColor = getResources().getColor(
                eink ? R.color.pp_eink_fg : R.color.pp_text_secondary);
        int accentPrimaryColor = getResources().getColor(
                eink ? R.color.pp_eink_fg : R.color.pp_primary);
        SvgIconCache.apply(btnMenu, SvgIconCache.ICON_MENU, uiButtonSize.searchButtonDp * 0.5f, iconPrimaryColor);
        SvgIconCache.apply(btnClearSelection, SvgIconCache.ICON_CLOSE, uiButtonSize.searchButtonDp * 0.4f, iconSecondaryColor);
        SvgIconCache.apply(btnSpotlightClear, SvgIconCache.ICON_CLOSE,
                uiButtonSize.bannerHeightDp * 0.45f, iconSecondaryColor);
        SvgIconCache.apply(btnTouchLock, SvgIconCache.ICON_LOCK, uiButtonSize.touchLockIconDp, iconPrimaryColor);
        updateCompassButtonUi();
        btnVoice.setBackgroundResource(ctrlBg);
        updateVoiceButtonUi();
        SvgIconCache.apply(btnZoomIn, SvgIconCache.ICON_ZOOM_IN, uiButtonSize.roundIconDp, iconPrimaryColor);
        SvgIconCache.apply(btnZoomOut, SvgIconCache.ICON_ZOOM_OUT, uiButtonSize.roundIconDp, iconPrimaryColor);
        SvgIconCache.apply(btnMyLocation, SvgIconCache.ICON_MY_LOCATION, uiButtonSize.myLocationIconDp, accentPrimaryColor);
        SvgIconCache.apply(btnSheetClose, SvgIconCache.ICON_CLOSE, uiButtonSize.sheetIconDp * 0.45f, iconSecondaryColor);
        SvgIconCache.apply(btnSheetCollapse,
                sheetCollapsed ? SvgIconCache.ICON_CHEVRON_UP : SvgIconCache.ICON_CHEVRON_DOWN,
                uiButtonSize.sheetIconDp * 0.5f, iconSecondaryColor);

        if (eink) {
            navBannerPanel.setBackgroundColor(getResources().getColor(R.color.pp_eink_fg));
            anchorBannerPanel.setBackgroundResource(R.drawable.bg_eink_panel);
            txtAnchorBanner.setTextColor(getResources().getColor(R.color.pp_eink_fg));
            locationBannerPanel.setBackgroundResource(R.drawable.bg_eink_panel);
            txtLocationBanner.setTextColor(getResources().getColor(R.color.pp_eink_fg));
            btnRouteCalc.setBackgroundResource(R.drawable.bg_eink_chip_selected);
            btnRouteCalc.setTextColor(0xFFFFFFFF);
        } else {
            navBannerPanel.setBackgroundColor(getResources().getColor(R.color.pp_primary));
            anchorBannerPanel.setBackgroundColor(getResources().getColor(R.color.pp_warning_bg));
            txtAnchorBanner.setTextColor(0xFF664D03);
            locationBannerPanel.setBackgroundColor(getResources().getColor(R.color.pp_warning_bg));
            txtLocationBanner.setTextColor(0xFF664D03);
            btnRouteCalc.setBackgroundResource(R.drawable.bg_btn_tonal);
            btnRouteCalc.setTextColor(getResources().getColor(R.color.pp_primary));
        }
        updateNavButtonVisuals(navSession.isNavActive());
        updateBookmarkButtonVisuals(navSession.hasSelection() && navSession.getSelBookmarkId() != null);
        viewElevationSparkline.setEinkMode(eink);
        updateSpotlightChipStyles();
        updateModeButtons();
        updateRecButtonUi();
    }

    private void updateTouchLockUi() {
        touchLockOverlay.setVisibility(touchLocked ? View.VISIBLE : View.GONE);
        updateBackCallbackRegistration();
    }

    private void updateCrosshairAndAnchorUi() {
        boolean navActive = navSession.isNavActive();
        boolean anchored = navSession.hasManualAnchor();
        boolean showCrosshair = !navActive && (!navSession.isFollowLocation() || !navSession.hasLastKnownLocation());
        crosshairOverlay.setVisibility(showCrosshair ? View.VISIBLE : View.GONE);
        btnSetAnchorCenter.setVisibility(showCrosshair ? View.VISIBLE : View.GONE);
        if (anchored) {
            anchorBannerPanel.setVisibility(View.VISIBLE);
            txtAnchorBanner.setText(getString(R.string.anchor_banner_fmt, navSession.getAnchorLabel()));
        } else {
            anchorBannerPanel.setVisibility(View.GONE);
        }
    }

    /**
     * "I am here": holds a hand-set position as the current one. Its accuracy comes from the zoom
     * it is aimed at. Without a name, the nearest landmark is looked up to label it.
     */
    private void setManualFixAt(final double lat, final double lon, String knownLabel) {
        double metersPerPixel = mapController.metersPerPixelAtCenter();
        float pixelsPerMm = getResources().getDisplayMetrics().densityDpi / 25.4f;
        float acc = FixSelector.manualAccuracyM(metersPerPixel, pixelsPerMm);
        String label = knownLabel != null ? knownLabel.trim() : "";
        navSession.setFollowLocation(true);
        userRequestedMyLocation = true;
        navSession.setManualFix(lat, lon, acc, label);
        updateCrosshairAndAnchorUi();
        refreshLocationStatusUi();
        if (navSession.hasSelection()) {
            updateSubtitleForSelection();
        }
        if (!label.isEmpty()) {
            return;
        }
        mapController.resolveNearestLabelAsync(lat, lon, new MapCanvasController.OnNearestLabelListener() {
            @Override
            public void onNearestLabelResolved(double qLat, double qLon, MapFileSearcher.TapMatch match) {
                if (isFinishing() || isDestroyed() || match == null || match.name.isEmpty()) {
                    return;
                }
                if (GeoMath.haversineMeters(lat, lon, qLat, qLon) <= 5.0) {
                    navSession.setManualLabelIfAt(lat, lon, match.name);
                    refreshLocationStatusUi();
                }
            }
        });
    }

    /** "Use GPS": drops the hand-set position and shows the device fix held before it, if any. */
    private void useGpsInsteadOfManual() {
        boolean hasFix = navSession.clearManualFix();
        if (hasFix) {
            mapController.showMyLocation(navSession.getLastKnownLat(), navSession.getLastKnownLon(),
                    navSession.getLastKnownAcc(), getActiveHeadingDeg());
            if (navSession.isFollowLocation() && !navSession.hasManualAnchor()) {
                if (navSession.isNavActive()) recenterForActiveNavIfFollowing();
                else mapController.setCenter(navSession.getLastKnownLat(), navSession.getLastKnownLon());
            }
            hasLastDrawnFix = false;
        } else {
            mapController.hideMyLocation();
            hasLastDrawnFix = false;
        }
        refreshLocationStatusUi();
        updateCrosshairAndAnchorUi();
        if (navSession.hasSelection()) {
            updateSubtitleForSelection();
        }
    }

    private void setManualAnchorWithLabelLookup(final double lat, final double lon, String fallbackLabel) {
        navSession.setManualAnchor(lat, lon, fallbackLabel);
        updateCrosshairAndAnchorUi();
        updateSubtitleForSelection();
        mapController.resolveNearestLabelAsync(lat, lon, new MapCanvasController.OnNearestLabelListener() {
            @Override
            public void onNearestLabelResolved(double qLat, double qLon, MapFileSearcher.TapMatch match) {
                if (isFinishing() || isDestroyed() || !navSession.hasManualAnchor() || match == null || match.name.isEmpty()) {
                    return;
                }
                double d = GeoMath.haversineMeters(navSession.getAnchorLat(), navSession.getAnchorLon(), qLat, qLon);
                if (d <= 5.0) {
                    navSession.setManualAnchor(navSession.getAnchorLat(), navSession.getAnchorLon(), match.name);
                    updateCrosshairAndAnchorUi();
                }
            }
        });
    }

    private void updateRecButtonUi() {
        if (navSession.isNavActive()) {
            btnGpxRec.setVisibility(View.GONE);
            return;
        }
        btnGpxRec.setVisibility(View.VISIBLE);
        boolean eink = AppPrefs.isEinkTheme(this);
        if (navSession.isStandaloneRecording()) {
            String distStr = GeoMath.formatDistance(navSession.getStandaloneDistanceMeters(), japanese);
            long secs = navSession.getStandaloneDurationMillis() / 1000L;
            String timeStr = String.format(Locale.US, "%d:%02d", secs / 60L, secs % 60L);
            btnGpxRec.setText(getString(R.string.gpx_rec_pill_fmt, distStr, timeStr));
            btnGpxRec.setBackgroundResource(eink ? R.drawable.bg_eink_chip_selected : R.drawable.bg_rec_active);
            btnGpxRec.setTextColor(0xFFFFFFFF);
        } else {
            btnGpxRec.setText(R.string.gpx_rec_start);
            btnGpxRec.setBackgroundResource(eink ? R.drawable.bg_eink_panel : R.drawable.bg_chip);
            btnGpxRec.setTextColor(eink
                    ? getResources().getColor(R.color.pp_eink_fg)
                    : getResources().getColor(R.color.pp_text_primary));
        }
    }

    private void toggleStandaloneRecording() {
        if (navSession.isNavActive()) {
            return;
        }
        if (navSession.isStandaloneRecording()) {
            int pts = navSession.stopStandaloneRecordingAndSave();
            mapController.clearRecordedTrack();
            updateRecButtonUi();
            if (pts < 2) {
                Toast.makeText(this, R.string.gpx_rec_too_short, Toast.LENGTH_SHORT).show();
            }
            return;
        }
        if (!NavigationSession.hasAnyLocationPermission(this)) {
            requestLocationPermissionIfNeeded();
            return;
        }
        if (ApiCompat.isAtLeast(33) && !Api33Notification.hasNotificationPermission(this)) {
            Api33Notification.requestNotificationPermission(this, REQ_PERM_NOTIF);
        }
        if (navSession.startStandaloneRecording()) {
            mapController.showRecordedTrack(navSession.getStandaloneTrackSnapshot());
            updateRecButtonUi();
        }
    }

    private void reverseLoadedRoute() {
        if (!navSession.reversePreviewRoute()) {
            return;
        }
        GpxCodec.GpxRoute rev = navSession.getPreviewRoute();
        lastRenderedRouteVersion = navSession.getRouteVersion();
        String baseName = navSession.getSelName();
        String revTitle = (baseName != null && !baseName.isEmpty())
                ? getString(R.string.route_reversed_prefix, baseName)
                : getString(R.string.action_reverse_track);
        navSession.setSelection(navSession.getSelLat(), navSession.getSelLon(), revTitle, null);
        mapController.showPin(navSession.getSelLat(), navSession.getSelLon());
        txtSearchTrigger.setText(revTitle);
        txtSheetTitle.setText(revTitle);
        activeSelectionExtra = "";
        updatePlusCodeUi(navSession.getSelLat(), navSession.getSelLon());
        if (rev != null) {
            mapController.showRouteSegments(rev.getTrackSegments(), false);
            applyRouteSummaryToSheet(rev, -1);
        }
        boolean saved = BookmarkStore.isBookmarked(this, null, revTitle, navSession.getSelLat(), navSession.getSelLon());
        updateBookmarkButtonVisuals(saved);
        applySheetState();
        if (rev != null && !rev.getTrackPoints().isEmpty()) {
            fitRouteInVisibleMap(rev.getTrackPoints());
        } else {
            mapController.setCenter(navSession.getSelLat(), navSession.getSelLon());
        }
        Toast.makeText(this, R.string.route_reversed_toast, Toast.LENGTH_SHORT).show();
    }

    private void showEditBookmarkDialog() {
        final String bookmarkId = navSession.getSelBookmarkId();
        if (bookmarkId == null) {
            return;
        }
        final BookmarkItem existing = BookmarkStore.findById(this, bookmarkId);
        if (existing == null) {
            return;
        }
        if (activeDialog != null && activeDialog.isShowing()) {
            activeDialog.dismiss();
        }
        int pad = Math.round(14f * getResources().getDisplayMetrics().density);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(pad, pad / 2, pad, pad / 2);

        final EditText editName = new EditText(this);
        editName.setHint(R.string.bookmark_name_hint);
        editName.setText(existing.getName());
        editName.setSingleLine(true);

        final EditText editNote = new EditText(this);
        editNote.setHint(R.string.bookmark_note_hint);
        editNote.setText(existing.getNote());
        editNote.setMaxLines(3);

        box.addView(editName);
        box.addView(editNote);

        activeDialog = new AlertDialog.Builder(this)
                .setTitle(R.string.bookmark_edit_title)
                .setView(box)
                .setPositiveButton(R.string.action_save, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        String newName = editName.getText() != null ? editName.getText().toString().trim() : "";
                        String newNote = editNote.getText() != null ? editNote.getText().toString().trim() : "";
                        if (newName.isEmpty()) {
                            newName = existing.getName();
                        }
                        BookmarkItem updated = BookmarkStore.updateBookmark(MainActivity.this, bookmarkId, newName, newNote);
                        if (updated != null) {
                            navSession.setSelection(updated.getLat(), updated.getLon(), updated.getName(), updated.getId());
                            txtSearchTrigger.setText(updated.getName());
                            txtSheetTitle.setText(updated.getName());
                            activeSelectionExtra = updated.getNote();
                            updateSubtitleForSelection();
                            Toast.makeText(MainActivity.this, R.string.bookmark_updated_toast, Toast.LENGTH_SHORT).show();
                        } else {
                            Toast.makeText(MainActivity.this, R.string.bookmark_save_failed, Toast.LENGTH_SHORT).show();
                        }
                    }
                })
                .setNegativeButton(R.string.action_close, null)
                .show();
    }

    private void applyRouteSummaryToSheet(GpxCodec.GpxRoute route, int progressIdx) {
        if (route == null || route.getTrackPoints().size() < 2) {
            return;
        }
        double dist = route.getTotalDistanceMeters();
        String distStr = GeoMath.formatDistance(dist, japanese);
        String etaStr = formatEstimatedMinutes(dist, navSession.getVehicleMode());
        String summary = getString(R.string.route_summary_format, distStr, etaStr);
        if (!navSession.isNavActive() && navSession.hasSelection()) {
            String code = PlusCodeCodec.encode(navSession.getSelLat(), navSession.getSelLon());
            txtSheetSubtitle.setText(summary + " · " + code);
        } else {
            txtSheetSubtitle.setText(summary);
        }
        updateElevationUi(route, progressIdx);
    }

    private void updateElevationUi(GpxCodec.GpxRoute route, int progressIdx) {
        if (route == null || !route.hasElevation() || route.getTrackPoints().size() < 2) {
            sheetElevationRow.setVisibility(View.GONE);
            return;
        }
        String gain = GeoMath.formatElevation(route.getElevationGainMeters());
        String loss = GeoMath.formatElevation(route.getElevationLossMeters());
        String minE = GeoMath.formatElevation(route.getMinElevationMeters());
        String maxE = GeoMath.formatElevation(route.getMaxElevationMeters());
        txtSheetElevation.setText(getString(R.string.elevation_summary_fmt, gain, loss, minE, maxE));
        viewElevationSparkline.setElevationProfile(route.getTrackPoints(), progressIdx);
        if (!sheetCollapsed) {
            sheetElevationRow.setVisibility(View.VISIBLE);
        }
    }

    private void updatePlusCodeUi(double lat, double lon) {
        if (!navSession.hasSelection()) {
            txtSheetPlusCode.setVisibility(View.GONE);
            return;
        }
        String code = PlusCodeCodec.encode(lat, lon);
        txtSheetPlusCode.setText(getString(R.string.plus_code_fmt, code));
        GpxCodec.GpxRoute route = navSession.getPreviewRoute();
        boolean hasRoute = route != null && route.getTrackPoints().size() >= 2;
        txtSheetPlusCode.setVisibility((!sheetCollapsed && !hasRoute && !navSession.isNavActive())
                ? View.VISIBLE : View.GONE);
    }

    private void restoreUiFromSession() {
        NavigationEngine.NavUpdate arrivedPending = navSession.consumePendingArrivedUpdate();
        if (navSession.hasLastKnownLocation()) {
            mapController.showMyLocation(
                    navSession.getLastKnownLat(),
                    navSession.getLastKnownLon(),
                    navSession.getLastKnownAcc(),
                    getActiveHeadingDeg()
            );
        }
        refreshLocationStatusUi();

        if (arrivedPending != null) {
            onNavigationArrived(arrivedPending);
        }

        updateCrosshairAndAnchorUi();
        updateRecButtonUi();

        if (!navSession.hasSelection()) {
            if (lastRenderedRouteVersion != navSession.getRouteVersion()) {
                mapController.clearPin();
                mapController.clearRoute();
                lastRenderedRouteVersion = navSession.getRouteVersion();
            }
            if (navSession.isStandaloneRecording()) {
                mapController.showRecordedTrack(navSession.getStandaloneTrackSnapshot());
            } else {
                mapController.clearRecordedTrack();
            }
            applySheetState();
            updateRouteCalcBusyUi(false);
            searchBarPanel.setVisibility(View.VISIBLE);
            navBannerPanel.setVisibility(View.GONE);
            txtSearchTrigger.setText("");
            btnClearSelection.setVisibility(View.GONE);
            return;
        }

        String name = navSession.getSelName();
        double sLat = navSession.getSelLat();
        double sLon = navSession.getSelLon();
        mapController.showPin(sLat, sLon);
        txtSearchTrigger.setText(name);
        btnClearSelection.setVisibility(View.VISIBLE);
        txtSheetTitle.setText(name);
        updatePlusCodeUi(sLat, sLon);

        BookmarkItem savedBm = BookmarkStore.findMatching(this, navSession.getSelBookmarkId(), name, sLat, sLon);
        boolean saved = savedBm != null;
        if (savedBm != null) {
            navSession.setSelBookmarkId(savedBm.getId());
            if ((activeSelectionExtra == null || activeSelectionExtra.isEmpty()) && !savedBm.getNote().isEmpty()) {
                activeSelectionExtra = savedBm.getNote();
            }
        }
        updateBookmarkButtonVisuals(saved);

        GpxCodec.GpxRoute route = navSession.getPreviewRoute();
        int currentVersion = navSession.getRouteVersion();
        boolean routeVersionChanged = (lastRenderedRouteVersion != currentVersion);
        if (route != null && route.getTrackPoints().size() >= 2) {
            updateRouteCalcBusyUi(false);
            if (routeVersionChanged) {
                mapController.showRouteSegments(route.getTrackSegments(), false);
                lastRenderedRouteVersion = currentVersion;
            }
            int progressIdx = navSession.isNavActive() && navSession.getLatestNavUpdate() != null
                    ? navSession.getLatestNavUpdate().nearestTrackIndex : -1;
            applyRouteSummaryToSheet(route, progressIdx);
        } else if (navSession.isRouteCalculating()) {
            updateRouteCalcBusyUi(true);
            txtSheetSubtitle.setText(R.string.route_calculating);
            updateElevationUi(null, -1);
        } else if (navSession.isPreviewDirectRoute() && (navSession.hasManualAnchor() || navSession.hasLastKnownLocation())) {
            updateRouteCalcBusyUi(false);
            if (routeVersionChanged) {
                double refLat = navSession.getEffectiveOriginLat();
                double refLon = navSession.getEffectiveOriginLon();
                List<double[]> direct = Arrays.asList(
                        new double[] { refLat, refLon },
                        new double[] { sLat, sLon }
                );
                mapController.showRoute(direct, true);
                lastRenderedRouteVersion = currentVersion;
            }
            updateElevationUi(null, -1);
            updateSubtitleForSelection();
        } else {
            updateRouteCalcBusyUi(false);
            if (routeVersionChanged) {
                mapController.clearRoute();
                lastRenderedRouteVersion = currentVersion;
            }
            updateElevationUi(null, -1);
            updateSubtitleForSelection();
        }

        if (navSession.isNavActive()) {
            searchBarPanel.setVisibility(View.GONE);
            navBannerPanel.setVisibility(View.VISIBLE);
            NavigationEngine.NavUpdate lastUpdate = navSession.getLatestNavUpdate();
            if (lastUpdate != null) {
                renderActiveNavUpdate(lastUpdate);
                if (navSession.isRerouteInProgress()) {
                    txtNavSecondary.setText(R.string.route_recalculating);
                }
            } else if (route != null) {
                if (!route.getTurnCues().isEmpty()) {
                    TurnCue first = findFirstDisplayCue(route.getTurnCues());
                    if (first != null) {
                        updateNavBanner(first, first.getDistanceFromStartMeters());
                    } else {
                        updateNavBanner(null, route.getTotalDistanceMeters());
                    }
                } else {
                    updateNavBanner(null, route.getTotalDistanceMeters());
                }
            } else {
                updateDirectNavBannerFromCurrent();
            }
            if (AppPrefs.isRecordGpx(this)) {
                mapController.showRecordedTrack(navSession.getEngine().getRecordedTrackSnapshot());
            } else {
                mapController.clearRecordedTrack();
            }
            mapView.post(new Runnable() {
                @Override public void run() {
                    if (!isFinishing() && !isDestroyed()) recenterForActiveNavIfFollowing();
                }
            });
        } else {
            searchBarPanel.setVisibility(View.VISIBLE);
            navBannerPanel.setVisibility(View.GONE);
            if (navSession.isStandaloneRecording()) {
                mapController.showRecordedTrack(navSession.getStandaloneTrackSnapshot());
            } else {
                mapController.clearRecordedTrack();
            }
        }
        applySheetState();
    }

    private void selectTarget(String name, double lat, double lon, boolean centerMap, String bookmarkId) {
        selectTarget(name, lat, lon, centerMap, bookmarkId, "");
    }

    private void selectTarget(
            String name,
            double lat,
            double lon,
            boolean centerMap,
            String bookmarkId,
            String extraInfo
    ) {
        if (navSession.isNavActive()) {
            stopNavigation();
        }
        navSession.nextRouteGeneration();
        navSession.setPreviewRoute(null, false, false);
        navSession.setSelection(lat, lon, name, bookmarkId);
        lastRenderedRouteVersion = navSession.getRouteVersion();
        sheetCollapsed = false;
        activeSelectionExtra = extraInfo != null ? extraInfo : "";

        mapController.clearRoute();
        if (!navSession.isStandaloneRecording()) {
            mapController.clearRecordedTrack();
        }
        mapController.showPin(lat, lon);
        if (centerMap) {
            navSession.setFollowLocation(false);
            mapController.setCenterAndZoom(lat, lon, Math.max(15, mapController.getZoomLevel()));
            updateCrosshairAndAnchorUi();
        }

        txtSearchTrigger.setText(name);
        btnClearSelection.setVisibility(View.VISIBLE);
        txtSheetTitle.setText(name);
        updatePlusCodeUi(lat, lon);
        updateElevationUi(null, -1);

        BookmarkItem savedBm = BookmarkStore.findMatching(this, bookmarkId, name, lat, lon);
        if (savedBm != null) {
            navSession.setSelBookmarkId(savedBm.getId());
            if (activeSelectionExtra.isEmpty() && !savedBm.getNote().isEmpty()) {
                activeSelectionExtra = savedBm.getNote();
            }
            updateBookmarkButtonVisuals(true);
        } else {
            updateBookmarkButtonVisuals(false);
        }
        updateRouteCalcBusyUi(false);
        updateSubtitleForSelection();
        applySheetState();
    }

    private void updateSubtitleForSelection() {
        if (!navSession.hasSelection()) {
            return;
        }
        if (navSession.isRouteCalculating()) {
            txtSheetSubtitle.setText(R.string.route_calculating);
            return;
        }
        if (navSession.getPreviewRoute() != null && navSession.getPreviewRoute().getTrackPoints().size() >= 2) {
            return;
        }
        double sLat = navSession.getSelLat();
        double sLon = navSession.getSelLon();
        String baseLine;
        Origin origin = currentOrigin(false);
        double dist = origin.kind == Origin.NONE ? Double.NaN
                : GeoMath.haversineMeters(origin.lat, origin.lon, sLat, sLon);
        if (Double.isNaN(dist) || (origin.kind == Origin.MAP_CENTER && dist < 15.0)) {
            baseLine = String.format(Locale.US, "%.5f, %.5f", sLat, sLon);
        } else {
            double bearing = GeoMath.bearingDegrees(origin.lat, origin.lon, sLat, sLon);
            String where = GeoMath.formatDistance(dist, japanese) + " ("
                    + GeoMath.formatBearingCardinal(bearing, japanese) + ")";
            switch (origin.kind) {
                case Origin.ANCHOR:
                    baseLine = getString(R.string.distance_from_anchor, where);
                    break;
                case Origin.CURRENT:
                    baseLine = getString(R.string.distance_from_here, where);
                    break;
                case Origin.MANUAL:
                    baseLine = getString(R.string.distance_from_manual, where);
                    break;
                case Origin.OLD:
                    baseLine = getString(R.string.distance_from_old, formatOriginAge(origin.ageMs), where);
                    break;
                default:
                    baseLine = getString(R.string.distance_from_center, where);
                    break;
            }
        }
        if (activeSelectionExtra != null && !activeSelectionExtra.isEmpty()) {
            txtSheetSubtitle.setText(baseLine + "\n" + activeSelectionExtra);
        } else {
            txtSheetSubtitle.setText(baseLine);
        }
    }

    private void clearAllTargetAndNav() {
        stopNavigation();
        navSession.clearSelectionAndRoute();
        lastRenderedRouteVersion = navSession.getRouteVersion();
        sheetCollapsed = false;
        activeSelectionExtra = "";
        txtSearchTrigger.setText("");
        btnClearSelection.setVisibility(View.GONE);
        mapController.clearPin();
        mapController.clearRoute();
        if (!navSession.isStandaloneRecording()) {
            mapController.clearRecordedTrack();
        }
        updateElevationUi(null, -1);
        updateRouteCalcBusyUi(false);
        applySheetState();
    }

    private void setTravelMode(String mode) {
        String prev = navSession.getVehicleMode();
        if (mode.equals(prev)) {
            return;
        }
        navSession.setVehicleMode(mode);
        updateModeButtons();
        if (navSession.hasSelection() && (navSession.getPreviewRoute() != null || navSession.isPreviewDirectRoute())) {
            calculatePreviewRoute(false);
        }
    }

    private void updateModeButtons() {
        boolean bike = "bicycle".equals(navSession.getVehicleMode());
        boolean eink = AppPrefs.isEinkTheme(this);
        int selectedBg = eink ? R.drawable.bg_eink_chip_selected : R.drawable.bg_chip_selected;
        int normalBg = eink ? R.drawable.bg_eink_panel : R.drawable.bg_chip;
        int white = 0xFFFFFFFF;
        int darkText = eink
                ? getResources().getColor(R.color.pp_eink_fg)
                : getResources().getColor(R.color.pp_text_primary);
        btnModeWalk.setBackgroundResource(bike ? normalBg : selectedBg);
        SvgIconCache.apply(btnModeWalk, SvgIconCache.ICON_WALK,
                uiButtonSize.modeHeightDp * 0.55f, bike ? darkText : white);
        btnModeBike.setBackgroundResource(bike ? selectedBg : normalBg);
        SvgIconCache.apply(btnModeBike, SvgIconCache.ICON_BIKE,
                uiButtonSize.modeHeightDp * 0.55f, bike ? white : darkText);
    }

    private void calculatePreviewRoute(final boolean startNavOnDone) {
        if (!navSession.hasSelection()) {
            return;
        }
        Origin origin = currentOrigin(false);
        if (origin.kind == Origin.NONE) {
            Toast.makeText(this, R.string.location_permission_needed, Toast.LENGTH_SHORT).show();
            return;
        }
        double startLat = origin.lat;
        double startLon = origin.lon;

        double sLat = navSession.getSelLat();
        double sLon = navSession.getSelLon();
        double airDist = GeoMath.haversineMeters(startLat, startLon, sLat, sLon);
        if (!Double.isNaN(airDist) && airDist > 80000.0
                && BRouterClient.isBRouterInstalled(this)) {
            Toast.makeText(this, R.string.route_too_far_warning, Toast.LENGTH_LONG).show();
        }

        txtSheetSubtitle.setText(R.string.route_calculating);
        updateRouteCalcBusyUi(true);
        mapController.showRoute(Arrays.asList(
                new double[] { startLat, startLon },
                new double[] { sLat, sLon }
        ), true);
        pendingStartNavOnRoute = startNavOnDone;
        pendingDirectStartLat = startLat;
        pendingDirectStartLon = startLon;
        navSession.startRouteCalculationAsync(
                startLat, startLon, sLat, sLon,
                navSession.getVehicleMode(), AppPrefs.isFastRoute(this));
    }

    private boolean pendingStartNavOnRoute;
    private double pendingDirectStartLat;
    private double pendingDirectStartLon;

    private void startNavigation() {
        if (!navSession.hasSelection()) {
            return;
        }
        if (ApiCompat.isAtLeast(33) && !Api33Notification.hasNotificationPermission(this)) {
            Api33Notification.requestNotificationPermission(this, REQ_PERM_NOTIF);
        }
        if (navSession.getPreviewRoute() != null && !navSession.getPreviewRoute().getTrackPoints().isEmpty()) {
            beginNavigationWithSessionState();
        } else {
            navSession.setFollowLocation(true);
            centerOnActiveOriginForNav(true);
            updateCrosshairAndAnchorUi();
            calculatePreviewRoute(true);
        }
    }

    private void fitRouteInVisibleMap(final List<double[]> points) {
        if (points == null || points.isEmpty()) {
            return;
        }
        navSession.setFollowLocation(false);
        updateCrosshairAndAnchorUi();
        mapView.post(new Runnable() {
            @Override
            public void run() {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                int topInset = topContainer.getVisibility() == View.VISIBLE ? topContainer.getHeight() : 0;
                int bottomInset = bottomSheetScroll.getVisibility() == View.VISIBLE
                        ? bottomSheetScroll.getHeight() : 0;
                mapController.fitPointsInViewport(points, topInset, bottomInset);
            }
        });
    }

    private void centerOnActiveOriginForNav(boolean ensureStreetZoom) {
        int currentZoom = mapController.getZoomLevel();
        int targetZoom = ensureStreetZoom ? Math.max(16, currentZoom) : 0;
        if (navSession.hasManualAnchor()) {
            double lat = navSession.getAnchorLat();
            double lon = navSession.getAnchorLon();
            centerCameraOnPoint(lat, lon, targetZoom, navSession.isHeadingUp());
            return;
        }
        if (!navSession.hasLastKnownLocation()) {
            navSession.seedBestLastKnownLocation();
        }
        if (navSession.hasLastKnownLocation()) {
            double lat = navSession.getLastKnownLat();
            double lon = navSession.getLastKnownLon();
            mapController.showMyLocation(lat, lon, navSession.getLastKnownAcc(), getActiveHeadingDeg());
            refreshLocationStatusUi();
            centerCameraOnPoint(lat, lon, targetZoom, navSession.isHeadingUp());
            userRequestedMyLocation = false;
        } else {
            userRequestedMyLocation = true;
        }
    }

    private void centerCameraOnPoint(double lat, double lon, int targetZoom, boolean applyRotation) {
        boolean headingUp = navSession.isNavActive() && navSession.isHeadingUp();
        float bearing = headingUp ? lastRenderedBearingDeg : 0f;
        if (headingUp && applyRotation) {
            float activeBearing = getActiveHeadingDeg();
            if (!Float.isNaN(activeBearing)) {
                bearing = (float) GeoMath.normalizeDegrees(activeBearing);
                lastRenderedBearingDeg = bearing;
            }
        }
        int topInset = topContainer.getHeight();
        int bottomInset = bottomSheetScroll.getVisibility() == View.VISIBLE ? bottomSheetScroll.getHeight() : 0;
        double shift = GeoMath.computeNavCameraShiftPx(mapView.getHeight(), topInset, bottomInset, headingUp);
        mapController.setCenterForNavigation(lat, lon, targetZoom, bearing, shift,
                applyRotation && headingUp && !Float.isNaN(bearing));
    }

    private void recenterForActiveNavIfFollowing() {
        recenterForActiveNavIfFollowing(false);
    }

    private void recenterForActiveNavIfFollowing(boolean applyRotation) {
        if (!navSession.isNavActive() || !navSession.isFollowLocation()) return;
        if (navSession.hasManualAnchor()) {
            centerCameraOnPoint(navSession.getAnchorLat(), navSession.getAnchorLon(), 0, applyRotation);
        } else if (navSession.hasLastKnownLocation()) {
            centerCameraOnPoint(navSession.getLastKnownLat(), navSession.getLastKnownLon(), 0, applyRotation);
        }
    }

    private void beginNavigationWithSessionState() {
        navSession.startNavigation();
        navSession.setHeadingUp(true);
        searchBarPanel.setVisibility(View.GONE);
        navBannerPanel.setVisibility(View.VISIBLE);
        mapController.clearRecordedTrack();
        sheetCollapsed = true;
        updateCrosshairAndAnchorUi();
        updateRecButtonUi();
        applySheetState();

        float initialHeading = getActiveHeadingDeg();
        if (Float.isNaN(initialHeading) && (navSession.hasManualAnchor() || navSession.hasLastKnownLocation())) {
            GpxCodec.GpxRoute preview = navSession.getPreviewRoute();
            initialHeading = (float) GeoMath.computeInitialRouteBearingDeg(
                    navSession.hasManualAnchor() ? navSession.getAnchorLat() : navSession.getLastKnownLat(),
                    navSession.hasManualAnchor() ? navSession.getAnchorLon() : navSession.getLastKnownLon(),
                    preview != null ? preview.getTrackPoints() : null, navSession.getSelLat(), navSession.getSelLon());
        }
        if (!Float.isNaN(initialHeading)) {
            lastRenderedBearingDeg = initialHeading;
        }
        centerOnActiveOriginForNav(true);
        final MainActivity activity = this;
        mapView.post(new Runnable() {
            @Override public void run() {
                if (!activity.isFinishing() && !activity.isDestroyed()
                        && activity.navSession.isNavActive() && activity.navSession.isFollowLocation()) {
                    activity.recenterForActiveNavIfFollowing();
                }
            }
        });

        GpxCodec.GpxRoute route = navSession.getPreviewRoute();
        if (route != null && !route.getTrackPoints().isEmpty()) {
            applyRouteSummaryToSheet(route, 0);
            TurnCue first = findFirstDisplayCue(route.getTurnCues());
            if (first != null) {
                updateNavBanner(first, first.getDistanceFromStartMeters());
            } else {
                updateNavBanner(null, route.getTotalDistanceMeters());
            }
        } else {
            updateDirectNavBannerFromCurrent();
        }
    }

    private static TurnCue findFirstDisplayCue(List<TurnCue> cues) {
        if (cues == null) {
            return null;
        }
        for (int i = 0; i < cues.size(); i++) {
            TurnCue cue = cues.get(i);
            if (cue.getManeuver() != TurnCue.Maneuver.START) {
                return cue;
            }
        }
        return null;
    }

    private void updateDirectNavBannerFromCurrent() {
        double sLat = navSession.getSelLat();
        double sLon = navSession.getSelLon();
        double refLat = navSession.hasEffectiveOrigin() ? navSession.getEffectiveOriginLat() : pendingDirectStartLat;
        double refLon = navSession.hasEffectiveOrigin() ? navSession.getEffectiveOriginLon() : pendingDirectStartLon;
        double dist = GeoMath.haversineMeters(refLat, refLon, sLat, sLon);
        double bearing = GeoMath.bearingDegrees(refLat, refLon, sLat, sLon);
        String distStr = GeoMath.formatDistance(dist, japanese);
        txtNavArrow.setText("↑");
        txtNavPrimary.setText(getString(R.string.route_direct_guide,
                distStr,
                GeoMath.formatBearingCardinal(bearing, japanese)));
        txtNavSecondary.setText(navSession.getSelName());
        txtSheetSubtitle.setText(getString(R.string.route_summary_format, distStr,
                formatEstimatedMinutes(dist, navSession.getVehicleMode())));
    }

    private void stopNavigation() {
        if (!navSession.isNavActive()) {
            return;
        }
        navSession.stopNavigation(this, AppPrefs.isRecordGpx(this));
        navBannerPanel.setVisibility(View.GONE);
        searchBarPanel.setVisibility(View.VISIBLE);
        sheetCollapsed = false;
        updateCrosshairAndAnchorUi();
        updateRecButtonUi();
        applySheetState();
        mapController.resetNorth();
        lastRenderedBearingDeg = 0f;
        if (navSession.isFollowLocation() && navSession.hasLastKnownLocation() && !navSession.hasManualAnchor()) {
            mapController.setCenter(navSession.getLastKnownLat(), navSession.getLastKnownLon());
        }
        GpxCodec.GpxRoute route = navSession.getPreviewRoute();
        if (route != null && route.getTrackPoints().size() >= 2) {
            applyRouteSummaryToSheet(route, -1);
        } else {
            updateSubtitleForSelection();
        }
        mapController.clearRecordedTrack();
    }

    private void confirmStopNavigation() {
        if (activeDialog != null && activeDialog.isShowing()) {
            activeDialog.dismiss();
        }
        activeDialog = new AlertDialog.Builder(this)
                .setTitle(R.string.nav_stop_confirm_title)
                .setMessage(R.string.nav_stop_confirm_msg)
                .setPositiveButton(R.string.nav_stop_confirm_stop, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        stopNavigation();
                    }
                })
                .setNegativeButton(R.string.nav_stop_confirm_keep, null)
                .show();
    }

    private void updateNavBanner(TurnCue cue, double distMeters) {
        if (cue != null) {
            txtNavArrow.setText(NavigationEngine.arrowForManeuver(cue.getManeuver()));
            String action = NavigationEngine.localizeManeuver(cue.getManeuver(), japanese);
            txtNavPrimary.setText(getString(R.string.nav_turn_in, GeoMath.formatDistance(distMeters, japanese), action));
            String sub = cue.getStreetName().length() > 0 ? cue.getStreetName() : navSession.getSelName();
            txtNavSecondary.setText(sub);
        } else {
            txtNavArrow.setText("↑");
            txtNavPrimary.setText(GeoMath.formatDistance(distMeters, japanese));
            txtNavSecondary.setText(navSession.getSelName());
        }
    }

    private void renderActiveNavUpdate(NavigationEngine.NavUpdate update) {
        String remDist = GeoMath.formatDistance(update.remainingRouteMeters, japanese);
        txtSheetSubtitle.setText(getString(R.string.route_summary_format, remDist,
                formatEstimatedMinutes(update.remainingRouteMeters, navSession.getVehicleMode())));
        if (navSession.getEngine().getRoute() != null) {
            updateNavBanner(update.nextCue, update.distanceToNextCueMeters);
            if (!update.offRoute && update.followingCue != null) {
                String following = NavigationEngine.followingActionText(
                        NavigationEngine.localizeManeuver(update.followingCue.getManeuver(), japanese), japanese);
                // Put it first: the line is single and cut off at the end.
                txtNavSecondary.setText(getString(R.string.nav_following, following)
                        + " · " + txtNavSecondary.getText());
            }
            if (update.offRoute) {
                txtNavSecondary.setText(getString(R.string.nav_off_route,
                        GeoMath.formatDistance(update.offRouteMeters, japanese)));
            }
        } else {
            double refLat = navSession.hasEffectiveOrigin()
                    ? navSession.getEffectiveOriginLat() : pendingDirectStartLat;
            double refLon = navSession.hasEffectiveOrigin()
                    ? navSession.getEffectiveOriginLon() : pendingDirectStartLon;
            double bearing = GeoMath.bearingDegrees(refLat, refLon, navSession.getSelLat(), navSession.getSelLon());
            txtNavArrow.setText("↑");
            txtNavPrimary.setText(getString(R.string.route_direct_guide,
                    remDist,
                    GeoMath.formatBearingCardinal(bearing, japanese)));
            txtNavSecondary.setText(navSession.getSelName());
        }
    }

    private String formatEstimatedMinutes(double meters, String mode) {
        double speedMetersPerMin = "bicycle".equals(mode) ? 250.0 : 75.0; // ~15km/h bike, ~4.5km/h walk
        int mins = (int) Math.max(1L, Math.round(meters / speedMetersPerMin));
        return getString(R.string.eta_minutes, mins);
    }

    private void requestLocationPermissionIfNeeded() {
        if (!NavigationSession.hasAnyLocationPermission(this)) {
            if (ApiCompat.isAtLeast(23)) {
                Api23Permission.requestLocationPermissions(this, REQ_PERM_LOCATION);
            }
            return;
        }
        navSession.seedBestLastKnownLocation();
        if (navSession.hasLastKnownLocation()) {
            mapController.showMyLocation(
                    navSession.getLastKnownLat(),
                    navSession.getLastKnownLon(),
                    navSession.getLastKnownAcc(),
                    getActiveHeadingDeg()
            );
        }
        refreshLocationStatusUi();
    }

    /**
     * Greys out the location marker when its fix is old, and keeps the location banner in step
     * with the location settings. The banner stays while the problem lasts (no Toast): with GPS
     * off and no network, the marker would otherwise sit still and look current (P-13).
     */
    private void refreshLocationStatusUi() {
        if (locationBannerPanel == null) {
            return;
        }
        boolean permitted = NavigationSession.hasAnyLocationPermission(this);
        int sources = permitted
                ? NavigationSession.locationSources(this)
                : LocationFreshness.SOURCES_OK;
        long nowMs = SystemClock.elapsedRealtime();
        boolean hasFix = navSession.hasLastKnownLocation();
        boolean stale = false;
        long ageMs = LocationFreshness.AGE_UNKNOWN;
        if (hasFix) {
            ageMs = LocationFreshness.ageMs(navSession.getLastLocElapsedMs(), nowMs);
            stale = LocationFreshness.isStale(ageMs);
        }
        mapController.setMyLocationStale(stale);

        boolean manual = navSession.isManualFix();
        mapController.setMyLocationManual(manual, getString(R.string.manual_badge));
        if (navSession.consumeManualReplaced()) {
            Toast.makeText(this, R.string.manual_replaced_by_gps, Toast.LENGTH_SHORT).show();
        }

        int status = manual ? LocationStatus.MANUAL : LocationStatus.OK;
        if (permitted) {
            boolean fineGranted = !ApiCompat.isAtLeast(23) || Api23Permission.hasFineLocationPermission(this);
            boolean needGps = navSession.isNavActive() || navSession.isStandaloneRecording();
            status = LocationStatus.status(manual, needGps, sources, navSession.isLocationListening(), fineGranted,
                    NavigationSession.isGpsEnabled(this), navSession.getLastGpsFixArrivalMs(),
                    hasFix, navSession.getLastLocElapsedMs(), navSession.getLastKnownAcc(), nowMs);
        }

        StringBuilder text = new StringBuilder();
        if (status == LocationStatus.MANUAL) {
            String label = navSession.getManualLabel();
            String age = (ageMs >= 0L && ageMs < 60000L)
                    ? getString(R.string.manual_age_now) : formatLocationAge(Math.max(0L, ageMs));
            if (label == null || label.isEmpty()) {
                text.append(getString(R.string.manual_banner, age));
            } else {
                text.append(getString(R.string.manual_banner_named, label, age));
            }
            txtLocationBanner.setText(text);
            locationBannerOffersGps = true;
            btnLocationSettings.setText(R.string.manual_use_gps);
            btnLocationSettings.setVisibility(View.VISIBLE);
            locationBannerPanel.setVisibility(View.VISIBLE);
            return;
        }
        locationBannerOffersGps = false;
        btnLocationSettings.setText(R.string.location_banner_settings);
        switch (status) {
            case LocationStatus.NONE:
                text.append(getString(R.string.location_banner_none));
                break;
            case LocationStatus.GPS_OFF:
                text.append(getString(R.string.location_banner_gps_off));
                break;
            case LocationStatus.SEARCHING: {
                int used = navSession.getSatellitesUsed();
                int visible = navSession.getSatellitesVisible();
                if (LocationStatus.showSatellites(status, used, visible)) {
                    text.append(getString(R.string.location_banner_searching_sats, used, visible));
                } else {
                    text.append(getString(R.string.location_banner_searching));
                }
                if (hasFix && !stale && navSession.getLastLocElapsedMs() > navSession.getLastGpsFixArrivalMs()) {
                    text.append('\n').append(accuracyText(R.string.location_banner_network_meanwhile,
                            R.string.location_banner_network_meanwhile_ft));
                }
                break;
            }
            case LocationStatus.ROUGH:
                text.append(accuracyText(R.string.location_banner_rough,
                        R.string.location_banner_rough_ft));
                break;
            default:
                break;
        }
        if (stale) {
            if (text.length() > 0) {
                text.append('\n');
            }
            if (ageMs == LocationFreshness.AGE_UNKNOWN) {
                text.append(getString(R.string.location_banner_stale_unknown));
            } else {
                text.append(getString(R.string.location_banner_stale, formatLocationAge(ageMs)));
            }
        }
        if (text.length() == 0) {
            locationBannerPanel.setVisibility(View.GONE);
            return;
        }
        txtLocationBanner.setText(text);
        boolean canFix = sources != LocationFreshness.SOURCES_OK;
        btnLocationSettings.setVisibility(canFix ? View.VISIBLE : View.GONE);
        locationBannerPanel.setVisibility(View.VISIBLE);
    }

    /** "about ±○" of the last fix, in the chosen unit. */
    private String accuracyText(int meterText, int feetText) {
        float acc = navSession.getLastKnownAcc();
        if (GeoMath.isImperial()) {
            return getString(feetText, (int) GeoMath.feet(acc));
        }
        return getString(meterText, Math.round(acc));
    }

    private String formatLocationAge(long ageMs) {
        int count = LocationFreshness.ageCount(ageMs);
        int res;
        switch (LocationFreshness.ageUnit(ageMs)) {
            case LocationFreshness.UNIT_MINUTES:
                res = R.plurals.location_age_minutes;
                break;
            case LocationFreshness.UNIT_HOURS:
                res = R.plurals.location_age_hours;
                break;
            default:
                res = R.plurals.location_age_days;
                break;
        }
        return getResources().getQuantityString(res, count, count);
    }

    private void openLocationSettings() {
        try {
            startActivity(new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS));
        } catch (Exception e) {
            try {
                startActivity(new Intent(Settings.ACTION_SETTINGS));
            } catch (Exception ignored) {
            }
        }
    }

    private final Runnable locationStatusTicker = new Runnable() {
        @Override
        public void run() {
            refreshLocationStatusUi();
            if (locationBannerPanel != null) {
                locationBannerPanel.postDelayed(this, LOCATION_STATUS_TICK_MS);
            }
        }
    };

    @Override
    public void onLocationUpdated(
            double lat,
            double lon,
            float accuracyMeters,
            boolean hasBearing,
            float bearingDeg,
            boolean hasSpeed,
            float speedMps,
            long elapsedMs,
            boolean approxWarningNow,
            NavigationEngine.NavUpdate navUpdate
    ) {
        if (approxWarningNow) {
            Toast.makeText(this, R.string.location_approx_warning, Toast.LENGTH_LONG).show();
        }
        // Fixes now come every second even when standing still. Outside navigation, a fix at the
        // same spot only refreshes the marker's age; the map is not moved or redrawn.
        boolean sameSpot = hasLastDrawnFix && !userRequestedMyLocation && !navSession.isNavActive()
                && LocationFilter.isSameSpot(
                        GeoMath.haversineMeters(lastDrawnLat, lastDrawnLon, lat, lon),
                        Math.abs(accuracyMeters - lastDrawnAcc));
        if (sameSpot) {
            refreshLocationStatusUi();
            return;
        }
        hasLastDrawnFix = true;
        lastDrawnLat = lat;
        lastDrawnLon = lon;
        lastDrawnAcc = accuracyMeters;
        float activeHeading = getActiveHeadingDeg();
        mapController.showMyLocation(lat, lon, accuracyMeters, activeHeading);
        refreshLocationStatusUi();
        updateCrosshairAndAnchorUi();
        if (navSession.isFollowLocation() && !navSession.hasManualAnchor()) {
            if (userRequestedMyLocation
                    || mapController.getLoadedMapCount() == 0
                    || mapController.isInsideLoadedMaps(lat, lon)) {
                if (navSession.isNavActive()) centerCameraOnPoint(lat, lon, 0, false);
                else mapController.setCenter(lat, lon);
                userRequestedMyLocation = false;
            }
        }
        if (navUpdate != null && navSession.isNavActive()) {
            if (navSession.isFollowLocation() && navSession.isHeadingUp() && !Float.isNaN(activeHeading)) {
                applyHeadingRotation(activeHeading);
            }
            renderActiveNavUpdate(navUpdate);
            if (navUpdate.shouldReroute || navSession.isRerouteInProgress()) {
                txtNavSecondary.setText(R.string.route_recalculating);
            }
            if (navUpdate.recordedPointAdded && AppPrefs.isRecordGpx(this)) {
                mapController.appendRecordedTrackPoint(navUpdate.recordedLat, navUpdate.recordedLon);
            }
            GpxCodec.GpxRoute activeRoute = navSession.getEngine().getRoute();
            if (activeRoute != null && activeRoute.hasElevation()) {
                viewElevationSparkline.setElevationProfile(activeRoute.getTrackPoints(), navUpdate.nearestTrackIndex);
            }
        } else {
            if (navSession.isStandaloneRecording()) {
                mapController.showRecordedTrack(navSession.getStandaloneTrackSnapshot());
                updateRecButtonUi();
            }
            if (navSession.hasSelection()) {
                updateSubtitleForSelection();
            }
        }
    }

    @Override
    public void onLocationStatusChanged() {
        if (isFinishing()) {
            return;
        }
        refreshLocationStatusUi();
    }

    @Override
    public void onRouteCalculated(
            int generation,
            GpxCodec.GpxRoute route,
            boolean directRoute,
            boolean importedGpx,
            String errorMessage,
            boolean tooLarge
    ) {
        if (isFinishing() || isDestroyed()) {
            return;
        }
        updateRouteCalcBusyUi(false);
        boolean startNow = pendingStartNavOnRoute;
        pendingStartNavOnRoute = false;
        lastRenderedRouteVersion = navSession.getRouteVersion();

        if (route != null && route.getTrackPoints().size() >= 2) {
            mapController.showRouteSegments(route.getTrackSegments(), false);
            applyRouteSummaryToSheet(route, -1);
            applySheetState();
            if (startNow) {
                beginNavigationWithSessionState();
            } else {
                fitRouteInVisibleMap(route.getTrackPoints());
            }
        } else {
            double startLat = navSession.hasEffectiveOrigin()
                    ? navSession.getEffectiveOriginLat() : pendingDirectStartLat;
            double startLon = navSession.hasEffectiveOrigin()
                    ? navSession.getEffectiveOriginLon() : pendingDirectStartLon;
            List<double[]> direct = Arrays.asList(
                    new double[] { startLat, startLon },
                    new double[] { navSession.getSelLat(), navSession.getSelLon() }
            );
            mapController.showRoute(direct, true);
            updateElevationUi(null, -1);
            applySheetState();
            if (tooLarge) {
                txtSheetSubtitle.setText(R.string.route_too_large_error);
                Toast.makeText(this, R.string.route_too_large_error, Toast.LENGTH_LONG).show();
            } else if (errorMessage != null && !errorMessage.isEmpty()) {
                txtSheetSubtitle.setText(errorMessage);
                if (startNow) {
                    // Navigation takes over the sheet at once, so the reason needs its own place.
                    Toast.makeText(this, errorMessage, Toast.LENGTH_LONG).show();
                }
            } else {
                txtSheetSubtitle.setText(R.string.route_failed_fallback);
            }
            if (startNow) {
                beginNavigationWithSessionState();
            } else {
                fitRouteInVisibleMap(direct);
            }
        }
    }

    @Override
    public void onRerouteCompleted(int generation, GpxCodec.GpxRoute newRoute, String errorMessage) {
        if (isFinishing() || isDestroyed() || !navSession.isNavActive()) {
            return;
        }
        lastRenderedRouteVersion = navSession.getRouteVersion();
        if (newRoute != null && !newRoute.getTrackPoints().isEmpty()) {
            mapController.showRouteSegments(newRoute.getTrackSegments(), false);
            NavigationEngine.NavUpdate latest = navSession.getLatestNavUpdate();
            int progressIdx = latest != null ? latest.nearestTrackIndex : -1;
            applyRouteSummaryToSheet(newRoute, progressIdx);
            if (latest != null) {
                renderActiveNavUpdate(latest);
            } else {
                TurnCue first = findFirstDisplayCue(newRoute.getTurnCues());
                updateNavBanner(first, first != null ? first.getDistanceFromStartMeters() : newRoute.getTotalDistanceMeters());
            }
        } else {
            NavigationEngine.NavUpdate latest = navSession.getLatestNavUpdate();
            if (latest != null) {
                renderActiveNavUpdate(latest);
            } else {
                updateDirectNavBannerFromCurrent();
            }
            if (errorMessage != null && !errorMessage.isEmpty()) {
                Toast.makeText(this, getString(R.string.reroute_failed_toast, errorMessage), Toast.LENGTH_SHORT).show();
            }
        }
    }

    @Override
    public void onNavigationArrived(NavigationEngine.NavUpdate update) {
        if (isFinishing() || isDestroyed()) {
            return;
        }
        Toast.makeText(this, R.string.nav_arrived, Toast.LENGTH_LONG).show();
        navBannerPanel.setVisibility(View.GONE);
        searchBarPanel.setVisibility(View.VISIBLE);
        sheetCollapsed = false;
        updateCrosshairAndAnchorUi();
        updateRecButtonUi();
        applySheetState();
        updateSubtitleForSelection();
        mapController.clearRecordedTrack();
        lastRenderedBearingDeg = 0f;
        mapController.resetNorth();
        if (navSession.isFollowLocation() && navSession.hasLastKnownLocation() && !navSession.hasManualAnchor()) {
            mapController.setCenter(navSession.getLastKnownLat(), navSession.getLastKnownLon());
        }
    }

    @Override
    public void onTrackSaveCompleted(boolean success, String detail) {
        if (isFinishing() || isDestroyed()) {
            return;
        }
        String msg = success
                ? getString(R.string.track_saved_toast, detail)
                : getString(R.string.track_save_failed, detail);
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
    }

    /** Whether a recorded GPS course should win over the compass. */
    private boolean shouldPreferGpsBearing(long nowElapsed) {
        return GeoMath.shouldPreferGpsBearing(
                navSession.isNavActive(),
                navSession.hasLastGpsBearing(),
                navSession.getLastGpsBearingElapsedMs(),
                nowElapsed,
                GPS_BEARING_HOLD_MS);
    }

    private float getActiveHeadingDeg() {
        if (shouldPreferGpsBearing(SystemClock.elapsedRealtime())) {
            return navSession.getLastGpsBearingDeg();
        }
        return hasCompassHeading ? currentAzimuthDeg : Float.NaN;
    }

    private void applyHeadingRotation(float bearingDeg) {
        double diff = Math.abs(GeoMath.shortestSignedAngleDeltaDeg(lastRenderedBearingDeg, bearingDeg));
        if (diff >= 6.0) {
            if (navSession.isNavActive() && navSession.isFollowLocation()) recenterForActiveNavIfFollowing(true);
            else {
                lastRenderedBearingDeg = (float) GeoMath.normalizeDegrees(bearingDeg);
                mapController.setBearingDegrees(lastRenderedBearingDeg);
            }
        }
    }

    /**
     * Keeps a magnetic declination for the current place so the compass can be shown against true
     * north. The field is rebuilt only when the place is unknown, has moved far, or has aged, never
     * on every sensor event.
     */
    private void refreshMagneticDeclinationIfNeeded() {
        double lat;
        double lon;
        if (navSession.hasLastKnownLocation()) {
            lat = navSession.getLastKnownLat();
            lon = navSession.getLastKnownLon();
        } else {
            LatLong center = mapController != null ? mapController.getCenter() : null;
            if (center != null) {
                lat = center.latitude;
                lon = center.longitude;
            } else if (!Double.isNaN(geomagneticLat) && !Double.isNaN(geomagneticLon)) {
                lat = geomagneticLat;
                lon = geomagneticLon;
            } else {
                lat = AppPrefs.getLastLat(this);
                lon = AppPrefs.getLastLon(this);
            }
        }
        if (!BookmarkItem.isValidCoordinate(lat, lon)) {
            return;
        }
        long nowElapsed = SystemClock.elapsedRealtime();
        boolean rebuild = geomagneticField == null
                || Double.isNaN(geomagneticLat)
                || Double.isNaN(geomagneticLon)
                || (nowElapsed - geomagneticElapsedMs) >= DECLINATION_RECALC_MS
                || GeoMath.haversineMeters(geomagneticLat, geomagneticLon, lat, lon)
                        >= DECLINATION_RECALC_DISTANCE_M;
        if (!rebuild) {
            return;
        }
        geomagneticField = new GeomagneticField((float) lat, (float) lon, 0f,
                System.currentTimeMillis());
        magneticDeclinationDeg = geomagneticField.getDeclination();
        geomagneticLat = lat;
        geomagneticLon = lon;
        geomagneticElapsedMs = nowElapsed;
        hasMagneticDeclination = true;
    }

    @Override
    public void onSensorChanged(SensorEvent event) {
        if (event.sensor.getType() == Sensor.TYPE_ROTATION_VECTOR) {
            SensorManager.getRotationMatrixFromVector(rawRotationMatrix, event.values);
        } else if (!hasRotationVectorSensor && event.sensor.getType() == Sensor.TYPE_ACCELEROMETER) {
            if (!hasAccel) {
                System.arraycopy(event.values, 0, accelReading, 0, 3);
                hasAccel = true;
            } else {
                lowPassFilter(event.values, accelReading, SENSOR_LOW_PASS_ALPHA);
            }
            if (!hasMagnet || !SensorManager.getRotationMatrix(rawRotationMatrix, null, accelReading, magnetReading)) {
                return;
            }
        } else if (!hasRotationVectorSensor && event.sensor.getType() == Sensor.TYPE_MAGNETIC_FIELD) {
            if (!hasMagnet) {
                System.arraycopy(event.values, 0, magnetReading, 0, 3);
                hasMagnet = true;
            } else {
                lowPassFilter(event.values, magnetReading, SENSOR_LOW_PASS_ALPHA);
            }
            if (!hasAccel || !SensorManager.getRotationMatrix(rawRotationMatrix, null, accelReading, magnetReading)) {
                return;
            }
        } else {
            return;
        }

        int axisX = SensorManager.AXIS_X;
        int axisY = SensorManager.AXIS_Y;
        int screenRot = defaultDisplay != null ? defaultDisplay.getRotation() : Surface.ROTATION_0;
        if (screenRot == Surface.ROTATION_90) {
            axisX = SensorManager.AXIS_Y;
            axisY = SensorManager.AXIS_MINUS_X;
        } else if (screenRot == Surface.ROTATION_180) {
            axisX = SensorManager.AXIS_MINUS_X;
            axisY = SensorManager.AXIS_MINUS_Y;
        } else if (screenRot == Surface.ROTATION_270) {
            axisX = SensorManager.AXIS_MINUS_Y;
            axisY = SensorManager.AXIS_X;
        }

        float[] matrixForOrientation = rawRotationMatrix;
        if (axisX != SensorManager.AXIS_X || axisY != SensorManager.AXIS_Y) {
            if (SensorManager.remapCoordinateSystem(rawRotationMatrix, axisX, axisY, remappedRotationMatrix)) {
                matrixForOrientation = remappedRotationMatrix;
            }
        }
        double measuredDeg = GeoMath.computeScreenForwardAzimuthDeg(matrixForOrientation);
        if (Double.isNaN(measuredDeg)) {
            return;
        }

        refreshMagneticDeclinationIfNeeded();
        if (hasMagneticDeclination) {
            measuredDeg = GeoMath.applyMagneticDeclination(measuredDeg, magneticDeclinationDeg);
        }

        if (!hasCompassHeading) {
            currentAzimuthDeg = (float) measuredDeg;
            hasCompassHeading = true;
        } else {
            currentAzimuthDeg = (float) GeoMath.smoothAzimuthDegrees(currentAzimuthDeg, measuredDeg, 0.25);
        }

        long nowElapsed = SystemClock.elapsedRealtime();
        if (nowElapsed - lastSensorUiElapsedMs < SENSOR_UI_INTERVAL_MS) {
            return;
        }
        lastSensorUiElapsedMs = nowElapsed;

        if (shouldPreferGpsBearing(nowElapsed)) {
            return;
        }

        mapController.updateMyLocationHeading(currentAzimuthDeg);
        if (navSession.isNavActive() && navSession.isFollowLocation() && navSession.isHeadingUp()) {
            applyHeadingRotation(currentAzimuthDeg);
        }
    }

    private static void lowPassFilter(float[] input, float[] output, float alpha) {
        for (int i = 0; i < 3; i++) {
            output[i] = output[i] + alpha * (input[i] - output[i]);
        }
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_PERM_LOCATION) {
            boolean anyGranted = false;
            for (int i = 0; i < grantResults.length; i++) {
                if (grantResults[i] == PackageManager.PERMISSION_GRANTED) {
                    anyGranted = true;
                    break;
                }
            }
            if (anyGranted) {
                navSession.refreshLocationTracking();
                navSession.seedBestLastKnownLocation();
                if (navSession.hasLastKnownLocation()) {
                    double lat = navSession.getLastKnownLat();
                    double lon = navSession.getLastKnownLon();
                    mapController.showMyLocation(lat, lon, navSession.getLastKnownAcc(), getActiveHeadingDeg());
                    if (navSession.isFollowLocation()) {
                        mapController.setCenter(lat, lon);
                    }
                }
                refreshLocationStatusUi();
            } else {
                Toast.makeText(this, R.string.location_permission_needed, Toast.LENGTH_SHORT).show();
            }
        } else if (requestCode == REQ_PERM_NOTIF) {
            if (grantResults.length > 0 && grantResults[0] != PackageManager.PERMISSION_GRANTED) {
                Toast.makeText(this, R.string.notif_permission_denied, Toast.LENGTH_SHORT).show();
            }
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_SETTINGS && languageChanged()) {
            return; // onResume rebuilds the screen, which reads every setting again.
        }
        if (requestCode == REQ_SEARCH && resultCode == RESULT_OK && data != null) {
            if (data.getBooleanExtra(SearchActivity.RESULT_ACTION_SPOTLIGHT, false)) {
                String cat = data.getStringExtra(SearchActivity.RESULT_SPOTLIGHT_CATEGORY);
                if (cat != null) {
                    runSpotlightQuery(cat);
                }
                return;
            }
            if (navSession.isNavActive()) {
                return;
            }
            String name = data.getStringExtra(SearchActivity.RESULT_NAME);
            double lat = data.getDoubleExtra(SearchActivity.RESULT_LAT, 0.0);
            double lon = data.getDoubleExtra(SearchActivity.RESULT_LON, 0.0);
            String bookmarkId = data.getStringExtra(SearchActivity.RESULT_BOOKMARK_ID);
            String extra = data.getStringExtra(SearchActivity.RESULT_SUBTITLE_EXTRA);
            if (name != null) {
                selectTarget(name, lat, lon, true, bookmarkId, extra != null ? extra : "");
            }
        } else if ((requestCode == REQ_DATA_MANAGER || requestCode == REQ_SETTINGS) && resultCode == RESULT_OK) {
            mapController.reloadMapsAndThemeIfNeeded(AppPrefs.getThemeMode(this), createLongPressListener());
            LatLong c = mapController.getCenter();
            mapController.centerOnLoadedMapsIfNeeded(c != null, c != null ? c.latitude : 0.0, c != null ? c.longitude : 0.0);
            if (requestCode == REQ_SETTINGS) applyButtonSizeStyling();
            mapController.applyScaleBarUnit();
            applyUiThemeStyling();
            if (navSession.isNavActive() && navSession.isFollowLocation()) {
                mapView.post(new Runnable() { @Override public void run() {
                    if (!isFinishing() && !isDestroyed()) recenterForActiveNavIfFollowing();
                } });
            }
            refreshMapStatusBanner();
            if (activeSpotlightCategory != null) {
                runSpotlightQuery(activeSpotlightCategory);
            }
            if (requestCode == REQ_DATA_MANAGER && data != null) {
                if (data.hasExtra(DataManagerActivity.RESULT_LOAD_GPX_PATH)) {
                    String path = data.getStringExtra(DataManagerActivity.RESULT_LOAD_GPX_PATH);
                    boolean reverse = data.getBooleanExtra(DataManagerActivity.RESULT_REVERSE_GPX, false);
                    if (path != null) {
                        loadLocalGpxFileAsync(new File(path), reverse);
                    }
                }
                if (data.hasExtra(DataManagerActivity.RESULT_JUMP_MAP_LAT)
                        && data.hasExtra(DataManagerActivity.RESULT_JUMP_MAP_LON)) {
                    double jumpLat = data.getDoubleExtra(DataManagerActivity.RESULT_JUMP_MAP_LAT, 0.0);
                    double jumpLon = data.getDoubleExtra(DataManagerActivity.RESULT_JUMP_MAP_LON, 0.0);
                    navSession.setFollowLocation(false);
                    mapController.setCenterAndZoom(jumpLat, jumpLon, Math.max(12, mapController.getZoomLevel()));
                    updateCrosshairAndAnchorUi();
                }
            }
        } else if (requestCode == REQ_IMPORT_FILE && resultCode == RESULT_OK && data != null) {
            final Uri uri = data.getData();
            if (uri != null) {
                importUriAsync(uri);
            }
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIncomingIntent(intent);
    }

    private void handleIncomingIntent(Intent intent) {
        if (intent == null || !Intent.ACTION_VIEW.equals(intent.getAction())) {
            return;
        }
        Uri uri = intent.getData();
        if (uri == null) {
            return;
        }
        if ("geo".equals(uri.getScheme())) {
            String ssp = uri.getSchemeSpecificPart();
            if (ssp != null) {
                String coords = ssp.split("\\?")[0];
                String[] parts = coords.split(",");
                if (parts.length >= 2) {
                    try {
                        double lat = Double.parseDouble(parts[0]);
                        double lon = Double.parseDouble(parts[1]);
                        selectTarget(getString(R.string.dropped_pin_title), lat, lon, true, null);
                    } catch (NumberFormatException ignored) {
                    }
                }
            }
        } else {
            importUriAsync(uri);
        }
    }

    private void loadLocalGpxFileAsync(final File file, final boolean reverse) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                GpxCodec.GpxRoute parsed = readGpxFileStreaming(file);
                if (parsed != null && reverse && parsed.getTrackPoints().size() >= 2) {
                    parsed = GpxCodec.reverseRoute(parsed);
                }
                final GpxCodec.GpxRoute loaded = parsed;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (isFinishing() || isDestroyed() || loaded == null || loaded.getTrackPoints().isEmpty()) {
                            return;
                        }
                        displayImportedGpxRoute(file.getName(), loaded, reverse);
                    }
                });
            }
        }).start();
    }

    private void displayImportedGpxRoute(String title, GpxCodec.GpxRoute loadedGpx, boolean reversed) {
        List<double[]> pts = loadedGpx.getTrackPoints();
        if (pts.isEmpty()) {
            return;
        }
        String displayTitle = reversed ? getString(R.string.route_reversed_prefix, title) : title;
        double[] end = pts.get(pts.size() - 1);
        selectTarget(displayTitle, end[0], end[1], false, null, "");
        navSession.setPreviewRoute(loadedGpx, false, true);
        lastRenderedRouteVersion = navSession.getRouteVersion();
        mapController.showRouteSegments(loadedGpx.getTrackSegments(), false);
        applyRouteSummaryToSheet(loadedGpx, -1);
        applySheetState();
        fitRouteInVisibleMap(pts);
    }

    private void importUriAsync(final Uri uri) {
        if (importingInMain) {
            return;
        }
        importingInMain = true;
        onboardingCardPanel.setVisibility(View.GONE);
        mainImportProgressPanel.setVisibility(View.VISIBLE);
        txtMainImportStatus.setText(R.string.data_importing_progress);
        progressMainImport.setIndeterminate(true);

        final FileImporter.ProgressListener progressListener = new FileImporter.ProgressListener() {
            @Override
            public void onProgress(final String filename, final long bytesWritten, final long totalBytes) {
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (isFinishing() || isDestroyed()) {
                            return;
                        }
                        DataManagerActivity.updateImportProgressViews(
                                MainActivity.this,
                                txtMainImportStatus,
                                progressMainImport,
                                filename,
                                bytesWritten,
                                totalBytes);
                    }
                });
            }
        };

        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    final List<FileImporter.ImportResult> results =
                            FileImporter.importAllFromUri(MainActivity.this, uri, progressListener);
                    boolean hasMapOrPoi = false;
                    boolean hasMapFile = false;
                    File firstGpxFile = null;
                    GpxCodec.GpxRoute gpxRoute = null;
                    for (int i = 0; i < results.size(); i++) {
                        FileImporter.ImportResult res = results.get(i);
                        if ("map".equals(res.kind)) {
                            hasMapOrPoi = true;
                            hasMapFile = true;
                        } else if ("poi".equals(res.kind)) {
                            hasMapOrPoi = true;
                        } else if ("gpx".equals(res.kind) && firstGpxFile == null) {
                            GpxCodec.GpxRoute parsed = readGpxFileStreaming(res.file);
                            if (parsed == null || parsed.getTrackPoints().isEmpty()) {
                                res.file.delete();
                                if (results.size() == 1) {
                                    throw new IOException(getString(R.string.import_err_invalid_format, ".gpx"));
                                }
                            } else {
                                firstGpxFile = res.file;
                                gpxRoute = parsed;
                            }
                        }
                    }
                    final boolean reloadMaps = hasMapOrPoi;
                    final boolean recenterOnMap = hasMapFile;
                    final File loadedGpxFile = firstGpxFile;
                    final GpxCodec.GpxRoute loadedGpx = gpxRoute;
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            if (isFinishing() || isDestroyed()) {
                                return;
                            }
                            importingInMain = false;
                            mainImportProgressPanel.setVisibility(View.GONE);
                            String msg;
                            if (results.size() == 1) {
                                msg = getString(R.string.data_import_success, results.get(0).file.getName());
                            } else {
                                msg = getString(R.string.data_import_zip_count,
                                        results.size(), results.get(0).file.getName());
                            }
                            Toast.makeText(MainActivity.this, msg, Toast.LENGTH_SHORT).show();
                            if (reloadMaps) {
                                mapController.reloadMapsAndTheme(AppPrefs.getThemeMode(MainActivity.this),
                                        createLongPressListener());
                                if (recenterOnMap) {
                                    navSession.setFollowLocation(false);
                                    mapController.centerOnLoadedMapsIfNeeded(false, 0.0, 0.0);
                                } else {
                                    LatLong c = mapController.getCenter();
                                    mapController.centerOnLoadedMapsIfNeeded(
                                            c != null, c != null ? c.latitude : 0.0, c != null ? c.longitude : 0.0);
                                }
                            }
                            refreshMapStatusBanner();
                            if (loadedGpxFile != null && loadedGpx != null) {
                                displayImportedGpxRoute(loadedGpxFile.getName(), loadedGpx, false);
                            }
                        }
                    });
                } catch (final Exception e) {
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            if (isFinishing() || isDestroyed()) {
                                return;
                            }
                            importingInMain = false;
                            mainImportProgressPanel.setVisibility(View.GONE);
                            refreshMapStatusBanner();
                            Toast.makeText(MainActivity.this,
                                    getString(R.string.data_import_failed, String.valueOf(e.getMessage())),
                                    Toast.LENGTH_LONG).show();
                        }
                    });
                }
            }
        }).start();
    }

    private static GpxCodec.GpxRoute readGpxFileStreaming(File file) {
        InputStream in = null;
        try {
            in = new FileInputStream(file);
            return GpxCodec.parseGpx(in);
        } catch (Exception ignored) {
            return null;
        } finally {
            if (in != null) {
                try {
                    in.close();
                } catch (Exception ignored) {
                }
            }
        }
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if ((keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN)
                && AppPrefs.isVolumeZoomEnabled(this)) {
            if (keyCode == KeyEvent.KEYCODE_VOLUME_UP) {
                mapController.zoomIn();
            } else {
                mapController.zoomOut();
            }
            recenterForActiveNavIfFollowing();
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    private boolean shouldInterceptBack() {
        return touchLocked
                || (navSession != null && navSession.isNavActive())
                || (bottomSheetScroll != null && bottomSheetScroll.getVisibility() == View.VISIBLE)
                || activeSpotlightCategory != null;
    }

    private void updateBackCallbackRegistration() {
        if (!ApiCompat.isAtLeast(33)) {
            return;
        }
        if (shouldInterceptBack()) {
            if (backCallbackToken == null) {
                backCallbackToken = Api33Back.register(this, new Runnable() {
                    @Override
                    public void run() {
                        if (!isFinishing() && !isDestroyed() && !handleBackNavigation()) {
                            updateBackCallbackRegistration();
                            finish();
                        }
                    }
                });
            }
        } else if (backCallbackToken != null) {
            Api33Back.unregister(this, backCallbackToken);
            backCallbackToken = null;
        }
    }

    private boolean handleBackNavigation() {
        if (touchLocked) {
            Toast.makeText(this, R.string.touch_unlock_button, Toast.LENGTH_SHORT).show();
            return true;
        }
        if (navSession.isNavActive()) {
            confirmStopNavigation();
            return true;
        }
        if (bottomSheetScroll.getVisibility() == View.VISIBLE) {
            clearAllTargetAndNav();
            return true;
        }
        if (activeSpotlightCategory != null) {
            clearSpotlight();
            return true;
        }
        return false;
    }

    @Override
    @SuppressWarnings("deprecation")
    @android.annotation.SuppressLint("GestureBackNavigation")
    public void onBackPressed() {
        if (!handleBackNavigation()) {
            super.onBackPressed();
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        LatLong center = mapController != null ? mapController.getCenter() : null;
        if (center != null) {
            outState.putDouble(STATE_MAP_LAT, center.latitude);
            outState.putDouble(STATE_MAP_LON, center.longitude);
            outState.putInt(STATE_MAP_ZOOM, mapController.getZoomLevel());
        }
        outState.putFloat(STATE_BEARING, lastRenderedBearingDeg);
        outState.putBoolean(STATE_SHEET_COLLAPSED, sheetCollapsed);
        outState.putBoolean(STATE_TOUCH_LOCKED, touchLocked);
        if (activeSpotlightCategory != null) {
            outState.putString(STATE_SPOTLIGHT_CAT, activeSpotlightCategory);
        }
    }

    private boolean languageChanged() {
        return !Locale.getDefault().equals(createdLocale);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (languageChanged()) {
            // Posted: the same path as rotation, once this resume is over.
            mapView.post(new Runnable() {
                @Override
                public void run() {
                    if (!isFinishing() && !isDestroyed()) {
                        recreate();
                    }
                }
            });
        }
        navSession.attachUi(this);
        restoreUiFromSession();
        locationBannerPanel.removeCallbacks(locationStatusTicker);
        locationBannerPanel.postDelayed(locationStatusTicker, LOCATION_STATUS_TICK_MS);
        if (sensorManager != null) {
            Sensor rotVec = sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR);
            if (rotVec != null) {
                hasRotationVectorSensor = true;
                sensorManager.registerListener(this, rotVec, SensorManager.SENSOR_DELAY_UI);
            } else {
                hasRotationVectorSensor = false;
                Sensor accel = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
                Sensor magnet = sensorManager.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD);
                if (accel != null) {
                    sensorManager.registerListener(this, accel, SensorManager.SENSOR_DELAY_UI);
                }
                if (magnet != null) {
                    sensorManager.registerListener(this, magnet, SensorManager.SENSOR_DELAY_UI);
                }
            }
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        navSession.detachUi(this);
        locationBannerPanel.removeCallbacks(locationStatusTicker);
        LatLong center = mapController.getCenter();
        if (center != null) {
            AppPrefs.saveMapPosition(this, center.latitude, center.longitude, mapController.getZoomLevel());
        }
        if (sensorManager != null) {
            sensorManager.unregisterListener(this);
        }
        hasRotationVectorSensor = false;
        hasAccel = false;
        hasMagnet = false;
        hasCompassHeading = false;
    }

    @Override
    public void onLowMemory() {
        super.onLowMemory();
        mapController.trimMemory();
    }

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level == TRIM_MEMORY_RUNNING_CRITICAL || level >= TRIM_MEMORY_COMPLETE) {
            mapController.trimMemory();
        }
    }

    @Override
    protected void onDestroy() {
        if (ApiCompat.isAtLeast(33) && backCallbackToken != null) {
            Api33Back.unregister(this, backCallbackToken);
            backCallbackToken = null;
        }
        if (spotlightCancelSignal != null) {
            spotlightCancelSignal.cancel();
            spotlightCancelSignal = null;
        }
        spotlightExecutor.shutdownNow();
        if (activePopupMenu != null) {
            activePopupMenu.dismiss();
            activePopupMenu = null;
        }
        if (activeDialog != null && activeDialog.isShowing()) {
            activeDialog.dismiss();
            activeDialog = null;
        }
        navSession.detachUi(this);
        mapController.destroy();
        super.onDestroy();
    }
}
