// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket.ui;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import io.github.drawerdev.pathpocket.R;
import io.github.drawerdev.pathpocket.compat.Api20Insets;
import io.github.drawerdev.pathpocket.compat.ApiCompat;
import io.github.drawerdev.pathpocket.core.GeoMath;
import io.github.drawerdev.pathpocket.core.SearchScorer;
import io.github.drawerdev.pathpocket.core.SpotlightProfile;
import io.github.drawerdev.pathpocket.data.AppLanguage;
import io.github.drawerdev.pathpocket.search.PoiDbReader;
import io.github.drawerdev.pathpocket.search.SearchCoordinator;

public class SearchActivity extends Activity {
    public static final String EXTRA_CENTER_LAT = "center_lat";
    public static final String EXTRA_CENTER_LON = "center_lon";
    public static final String EXTRA_CATEGORY = "category";
    public static final String EXTRA_ORIGIN_LABEL = "origin_label";
    public static final String RESULT_NAME = "result_name";
    public static final String RESULT_LAT = "result_lat";
    public static final String RESULT_LON = "result_lon";
    public static final String RESULT_BOOKMARK_ID = "result_bookmark_id";
    public static final String RESULT_SUBTITLE_EXTRA = "result_subtitle_extra";
    public static final String RESULT_ACTION_SPOTLIGHT = "result_action_spotlight";
    public static final String RESULT_SPOTLIGHT_CATEGORY = "result_spotlight_category";
    private static final String STATE_CATEGORY = "state_category";
    private static final long SEARCH_DEBOUNCE_MS = 200L;

    private double centerLat;
    private double centerLon;
    private String originLabel;
    private String activeCategory;
    private EditText editQuery;
    private ProgressBar progressSearch;
    private TextView txtNotice;
    private Button btnShowOnMap;
    private ResultAdapter adapter;
    private final List<SearchScorer.Candidate> items = new ArrayList<SearchScorer.Candidate>();
    private final List<CategoryChip> categoryChips = new ArrayList<CategoryChip>();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService searchExecutor = Executors.newSingleThreadExecutor();
    private CancellationSignal activeCancelSignal;
    private volatile int searchSeq;

    private final Runnable debouncedSearchTask = new Runnable() {
        @Override
        public void run() {
            triggerSearchNow();
        }
    };

    private static final class CategoryChip {
        final Button button;
        final String key;

        CategoryChip(Button button, String key) {
            this.button = button;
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
        setContentView(R.layout.activity_search);
        if (ApiCompat.isAtLeast(20)) {
            Api20Insets.applyPaddingInsets(findViewById(R.id.search_root));
        }

        centerLat = getIntent().getDoubleExtra(EXTRA_CENTER_LAT, 35.681236);
        centerLon = getIntent().getDoubleExtra(EXTRA_CENTER_LON, 139.767125);
        String passedOriginLabel = getIntent().getStringExtra(EXTRA_ORIGIN_LABEL);
        originLabel = (passedOriginLabel != null && !passedOriginLabel.trim().isEmpty())
                ? passedOriginLabel.trim()
                : getString(R.string.origin_map_center);
        activeCategory = savedInstanceState != null
                ? savedInstanceState.getString(STATE_CATEGORY)
                : getIntent().getStringExtra(EXTRA_CATEGORY);

        editQuery = (EditText) findViewById(R.id.edit_search_query);
        progressSearch = (ProgressBar) findViewById(R.id.progress_search);
        txtNotice = (TextView) findViewById(R.id.txt_search_notice);
        btnShowOnMap = (Button) findViewById(R.id.btn_show_on_map);
        ListView listView = (ListView) findViewById(R.id.list_search_results);
        adapter = new ResultAdapter();
        listView.setAdapter(adapter);

        btnShowOnMap.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (activeCategory == null || items.isEmpty()) {
                    return;
                }
                Intent res = new Intent();
                res.putExtra(RESULT_ACTION_SPOTLIGHT, true);
                res.putExtra(RESULT_SPOTLIGHT_CATEGORY, activeCategory);
                setResult(RESULT_OK, res);
                finish();
            }
        });

        int iconPrimaryColor = getResources().getColor(R.color.pp_text_primary);
        int iconSecondaryColor = getResources().getColor(R.color.pp_text_secondary);

        ImageButton btnBack = (ImageButton) findViewById(R.id.btn_search_back);
        SvgIconCache.apply(btnBack, SvgIconCache.ICON_ARROW_BACK, 18f, iconPrimaryColor);
        btnBack.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });

        ImageButton btnClear = (ImageButton) findViewById(R.id.btn_search_clear);
        SvgIconCache.apply(btnClear, SvgIconCache.ICON_CLOSE, 15f, iconSecondaryColor);
        btnClear.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                activeCategory = null;
                updateCategoryChipStyles();
                editQuery.setText("");
                triggerSearchNow();
            }
        });

        bindCategoryButton(R.id.cat_eat, SpotlightProfile.CAT_EAT);
        bindCategoryButton(R.id.cat_food_supplies, SpotlightProfile.CAT_FOOD_SUPPLIES);
        bindCategoryButton(R.id.cat_station, SpotlightProfile.CAT_STATION);
        bindCategoryButton(R.id.cat_bus_stop, SpotlightProfile.CAT_BUS_STOP);
        bindCategoryButton(R.id.cat_emergency, SpotlightProfile.CAT_EMERGENCY);
        bindCategoryButton(R.id.cat_bookmarks, SpotlightProfile.CAT_BOOKMARKS);
        updateCategoryChipStyles();

        editQuery.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                scheduleDebouncedSearch();
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        });

        editQuery.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override
            public boolean onEditorAction(TextView v, int actionId, KeyEvent event) {
                if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                    triggerSearchNow();
                    return true;
                }
                return false;
            }
        });

        listView.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                SearchScorer.Candidate c = items.get(position);
                Intent res = new Intent();
                res.putExtra(RESULT_NAME, c.getName());
                res.putExtra(RESULT_LAT, c.getLat());
                res.putExtra(RESULT_LON, c.getLon());
                if (c.isBookmark()) {
                    res.putExtra(RESULT_BOOKMARK_ID, c.getId());
                }
                String extra = c.getExtraWithOriginalName();
                if (!extra.isEmpty()) {
                    res.putExtra(RESULT_SUBTITLE_EXTRA, extra);
                }
                setResult(RESULT_OK, res);
                finish();
            }
        });

        triggerSearchNow();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString(STATE_CATEGORY, activeCategory);
    }

    @Override
    protected void onDestroy() {
        mainHandler.removeCallbacks(debouncedSearchTask);
        if (activeCancelSignal != null) {
            activeCancelSignal.cancel();
            activeCancelSignal = null;
        }
        searchExecutor.shutdownNow();
        super.onDestroy();
    }

    private void bindCategoryButton(int id, final String categoryKey) {
        Button btn = (Button) findViewById(id);
        categoryChips.add(new CategoryChip(btn, categoryKey));
        btn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                activeCategory = categoryKey.equals(activeCategory) ? null : categoryKey;
                updateCategoryChipStyles();
                showItems(new ArrayList<SearchScorer.Candidate>(), activeCategory);
                triggerSearchNow();
            }
        });
    }

    private void updateCategoryChipStyles() {
        int colorSelectedText = 0xFFFFFFFF;
        int colorNormalText = getResources().getColor(R.color.pp_text_primary);
        for (int i = 0; i < categoryChips.size(); i++) {
            CategoryChip chip = categoryChips.get(i);
            boolean selected = chip.key.equals(activeCategory);
            chip.button.setBackgroundResource(selected ? R.drawable.bg_chip_selected : R.drawable.bg_chip);
            chip.button.setTextColor(selected ? colorSelectedText : colorNormalText);
        }
    }

    private void scheduleDebouncedSearch() {
        mainHandler.removeCallbacks(debouncedSearchTask);
        mainHandler.postDelayed(debouncedSearchTask, SEARCH_DEBOUNCE_MS);
    }

    private void triggerSearchNow() {
        mainHandler.removeCallbacks(debouncedSearchTask);
        if (activeCancelSignal != null) {
            activeCancelSignal.cancel();
        }
        final CancellationSignal signal = new CancellationSignal();
        activeCancelSignal = signal;
        final int seq = ++searchSeq;
        final String q = editQuery.getText() != null ? editQuery.getText().toString() : "";
        final String cat = activeCategory;

        progressSearch.setVisibility(View.VISIBLE);
        txtNotice.setVisibility(View.VISIBLE);
        txtNotice.setText(q.trim().isEmpty() || SpotlightProfile.CAT_BOOKMARKS.equals(cat)
                ? (GeoMath.isImperial() ? R.string.search_in_progress_scope_mi : R.string.search_in_progress_scope)
                : R.string.search_in_progress_all);
        if (!q.trim().isEmpty()) {
            // Until results come in, keep only what still fits the new word.
            showItems(SearchScorer.rank(q, centerLat, centerLon,
                    new ArrayList<SearchScorer.Candidate>(items), items.size()), cat);
        }

        searchExecutor.execute(new Runnable() {
            @Override
            public void run() {
                if (signal.isCanceled()) {
                    return;
                }
                final boolean hasPoi = PoiDbReader.hasAnyPoiDb(SearchActivity.this);
                final List<SearchScorer.Candidate> found = SearchCoordinator.searchAll(
                        SearchActivity.this,
                        q,
                        cat,
                        centerLat,
                        centerLon,
                        50,
                        signal,
                        new SearchCoordinator.ProgressListener() {
                            @Override
                            public void onPartial(final List<SearchScorer.Candidate> partial) {
                                if (partial.isEmpty()) {
                                    return;
                                }
                                mainHandler.post(new Runnable() {
                                    @Override
                                    public void run() {
                                        if (seq != searchSeq || isFinishing() || isDestroyed()) {
                                            return;
                                        }
                                        showItems(partial, cat);
                                    }
                                });
                            }
                        }
                );
                if (signal.isCanceled()) {
                    return;
                }
                mainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        if (seq != searchSeq || isFinishing() || isDestroyed()) {
                            return;
                        }
                        progressSearch.setVisibility(View.GONE);
                        showItems(found, cat);

                        if (items.isEmpty()) {
                            txtNotice.setVisibility(View.VISIBLE);
                            txtNotice.setText((!hasPoi && !SpotlightProfile.CAT_BOOKMARKS.equals(cat))
                                    ? R.string.search_no_results
                                    : R.string.search_no_results_osm);
                        } else {
                            double maxDist = 0.0;
                            for (int i = 0; i < items.size(); i++) {
                                SearchScorer.Candidate c = items.get(i);
                                if (c != null) {
                                    double d = GeoMath.haversineMeters(centerLat, centerLon, c.getLat(), c.getLon());
                                    if (!Double.isNaN(d) && d > maxDist) {
                                        maxDist = d;
                                    }
                                }
                            }
                            boolean japanese = "ja".equals(Locale.getDefault().getLanguage());
                            String summary = getString(
                                    R.string.search_results_scope_fmt,
                                    items.size(),
                                    GeoMath.formatDistance(maxDist, japanese),
                                    originLabel);
                            if (!hasPoi && !"bookmarks".equals(cat)) {
                                summary = summary + " \u2022 " + getString(R.string.search_map_fallback_hint);
                            }
                            txtNotice.setVisibility(View.VISIBLE);
                            txtNotice.setText(summary);
                        }
                    }
                });
            }
        });
    }

    /** Replaces the list in place, so that the scroll position holds while results come in. */
    private void showItems(List<SearchScorer.Candidate> found, String cat) {
        items.clear();
        items.addAll(found);
        adapter.notifyDataSetChanged();
        btnShowOnMap.setVisibility((cat != null && !items.isEmpty()) ? View.VISIBLE : View.GONE);
    }

    private final class ResultAdapter extends BaseAdapter {
        private final boolean japanese = "ja".equals(Locale.getDefault().getLanguage());

        @Override
        public int getCount() {
            return items.size();
        }

        @Override
        public Object getItem(int position) {
            return items.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            View v = convertView;
            if (v == null) {
                v = LayoutInflater.from(SearchActivity.this).inflate(R.layout.item_search_result, parent, false);
            }
            SearchScorer.Candidate c = items.get(position);
            TextView title = (TextView) v.findViewById(R.id.item_title);
            TextView subtitle = (TextView) v.findViewById(R.id.item_subtitle);
            TextView extra = (TextView) v.findViewById(R.id.item_extra);
            title.setText(c.getName());
            double dist = GeoMath.haversineMeters(centerLat, centerLon, c.getLat(), c.getLon());
            String distStr = GeoMath.formatDistance(dist, japanese);
            String catStr = c.getCategory().length() > 0 ? (c.getCategory() + " · ") : "";
            String original = c.getOriginalName().isEmpty() ? "" : (c.getOriginalName() + " · ");
            subtitle.setText(original + catStr + distStr);
            String extraText = c.getSubtitleExtra();
            if (extraText != null && !extraText.isEmpty()) {
                extra.setText(extraText);
                extra.setVisibility(View.VISIBLE);
            } else {
                extra.setVisibility(View.GONE);
            }
            return v;
        }
    }
}
