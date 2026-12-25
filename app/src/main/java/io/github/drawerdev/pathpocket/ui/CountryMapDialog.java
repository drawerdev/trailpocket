// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket.ui;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.ListView;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

import io.github.drawerdev.pathpocket.R;
import io.github.drawerdev.pathpocket.compat.Api33Back;
import io.github.drawerdev.pathpocket.compat.ApiCompat;
import io.github.drawerdev.pathpocket.core.PrefectureMaps;
import io.github.drawerdev.pathpocket.core.WorldMaps;
import io.github.drawerdev.pathpocket.data.AppLanguage;

/**
 * Continent, country and, for a divided country, region; Japan goes by region and prefecture.
 * Back goes up one level.
 */
final class CountryMapDialog {

    /** One row and what tapping it does. */
    private static final class Row {
        final String label;
        final Runnable action;

        Row(String label, Runnable action) {
            this.label = label;
            this.action = action;
        }
    }

    private final Activity activity;
    private final WorldMaps maps;
    private final PrefectureMaps prefectures;
    private final Locale locale = Locale.getDefault();
    private final AlertDialog dialog;
    private final ListView list;
    private final List<Row> rows = new ArrayList<Row>();
    private Runnable up;

    private final WorldMaps.Names names = new WorldMaps.Names() {
        @Override
        public String countryName(String code) {
            return new Locale("", code).getDisplayCountry();
        }
    };

    static AlertDialog show(Activity activity) {
        return open(activity, false);
    }

    /** Opens at Japan's regions, where back closes the dialog. */
    static AlertDialog showJapan(Activity activity) {
        return open(activity, true);
    }

    private static AlertDialog open(Activity activity, boolean japanOnly) {
        WorldMaps maps;
        PrefectureMaps prefectures;
        try {
            BufferedReader reader = reader(activity, "maps/world.tsv");
            try {
                maps = WorldMaps.parse(reader);
            } finally {
                reader.close();
            }
            reader = reader(activity, "maps/prefectures.tsv");
            try {
                prefectures = PrefectureMaps.parse(reader);
            } finally {
                reader.close();
            }
        } catch (IOException e) {
            Toast.makeText(activity, R.string.country_maps_unreadable, Toast.LENGTH_SHORT).show();
            return null;
        }
        return new CountryMapDialog(activity, maps, prefectures, japanOnly).dialog;
    }

    private static BufferedReader reader(Activity activity, String asset) throws IOException {
        return new BufferedReader(new InputStreamReader(activity.getAssets().open(asset), "UTF-8"));
    }

    private CountryMapDialog(Activity activity, WorldMaps worldMaps,
            PrefectureMaps prefectureMaps, boolean japanOnly) {
        this.activity = activity;
        this.maps = worldMaps;
        this.prefectures = prefectureMaps;
        // Android 13 and later take back through the callback registered below; before that
        // it comes here.
        this.dialog = new AlertDialog(activity) {
            @Override
            @SuppressLint("GestureBackNavigation")
            public void onBackPressed() {
                goBack();
            }
        };
        list = new ListView(dialog.getContext());
        list.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                rows.get(position).action.run();
            }
        });
        dialog.setView(list);
        dialog.setButton(DialogInterface.BUTTON_NEGATIVE, activity.getString(R.string.action_close),
                (DialogInterface.OnClickListener) null);
        if (japanOnly) {
            showRegions(null);
        } else {
            showContinents();
        }
        dialog.show();
        if (ApiCompat.isAtLeast(33)) {
            Api33Back.register(dialog, new Runnable() {
                @Override
                public void run() {
                    goBack();
                }
            });
        }
    }

    private void goBack() {
        if (up != null) {
            up.run();
        } else {
            dialog.cancel();
        }
    }

    private void showRows(CharSequence title, List<Row> next, Runnable back) {
        rows.clear();
        rows.addAll(next);
        up = back;
        List<String> labels = new ArrayList<String>(rows.size());
        for (Row row : rows) {
            labels.add(row.label);
        }
        dialog.setTitle(title);
        list.setAdapter(new ArrayAdapter<String>(
                dialog.getContext(), android.R.layout.simple_list_item_1, labels));
    }

    private void showContinents() {
        final Runnable here = new Runnable() {
            @Override
            public void run() {
                showContinents();
            }
        };
        List<Row> continents = new ArrayList<Row>();
        for (final String continent : maps.continents()) {
            final String label = continentName(continent);
            continents.add(new Row(label + " \u203a", new Runnable() {
                @Override
                public void run() {
                    showCountries(continent, label);
                }
            }));
        }
        final Collator collator = Collator.getInstance(locale);
        Collections.sort(continents, new Comparator<Row>() {
            @Override
            public int compare(Row a, Row b) {
                return collator.compare(a.label, b.label);
            }
        });
        List<Row> next = new ArrayList<Row>();
        for (WorldMaps.Country country : maps.countriesOf(AppLanguage.deviceCountry(), names, locale)) {
            next.add(countryRow(country, here));
        }
        next.addAll(continents);
        showRows(activity.getString(R.string.country_maps_title), next, null);
    }

    private void showCountries(final String continent, final String title) {
        final Runnable here = new Runnable() {
            @Override
            public void run() {
                showCountries(continent, title);
            }
        };
        List<Row> next = new ArrayList<Row>();
        for (WorldMaps.Country country : maps.countries(continent, names, locale)) {
            next.add(countryRow(country, here));
        }
        showRows(title, next, new Runnable() {
            @Override
            public void run() {
                showContinents();
            }
        });
    }

    private Row countryRow(final WorldMaps.Country country, final Runnable back) {
        if ("JP".equals(country.code)) {
            return new Row(country.label + " \u203a", new Runnable() {
                @Override
                public void run() {
                    showRegions(back);
                }
            });
        }
        if (country.files.size() == 1) {
            final WorldMaps.Entry only = country.files.get(0);
            return new Row(withSize(country.label, only), open(only));
        }
        return new Row(country.label + " \u203a", new Runnable() {
            @Override
            public void run() {
                showFiles(country, back);
            }
        });
    }

    /** The regions, then the maps of whole regions and of all Japan. */
    private void showRegions(final Runnable back) {
        final Runnable here = new Runnable() {
            @Override
            public void run() {
                showRegions(back);
            }
        };
        List<Row> next = new ArrayList<Row>();
        for (final String region : prefectures.regions()) {
            final String label = activity.getString(regionLabel(region));
            next.add(new Row(label + " \u203a", new Runnable() {
                @Override
                public void run() {
                    showRegion(region, label, here);
                }
            }));
        }
        for (final WorldMaps.Country japan : maps.countriesOf("JP", names, locale)) {
            next.add(new Row(activity.getString(R.string.prefecture_maps_wide) + " \u203a",
                    new Runnable() {
                        @Override
                        public void run() {
                            showFiles(japan, here);
                        }
                    }));
        }
        showRows(activity.getString(R.string.prefecture_maps_title), next, back);
    }

    private void showRegion(String region, String title, Runnable back) {
        boolean japanese = "ja".equals(locale.getLanguage());
        List<Row> next = new ArrayList<Row>();
        for (final PrefectureMaps.Prefecture prefecture : prefectures.of(region)) {
            String label = japanese ? prefecture.nameJa : prefecture.nameEn;
            if (prefecture.megabytes > 0) {
                label = activity.getString(
                        R.string.country_maps_size_fmt, label, prefecture.megabytes);
            }
            next.add(new Row(label, new Runnable() {
                @Override
                public void run() {
                    openPrefecture(prefecture.url());
                }
            }));
        }
        showRows(title, next, back);
    }

    /** Browsers before Android 7.1 may not know the certificate of the download server. */
    private void openPrefecture(final String url) {
        if (ApiCompat.isAtLeast(25)) {
            browse(url);
            return;
        }
        new AlertDialog.Builder(activity)
                .setMessage(R.string.prefecture_maps_old_browser)
                .setPositiveButton(R.string.prefecture_maps_open_browser,
                        new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface confirm, int which) {
                                browse(url);
                            }
                        })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void browse(String url) {
        dialog.dismiss();
        DataManagerActivity.openExternalBrowser(activity, url);
    }

    private static int regionLabel(String region) {
        switch (region) {
            case "hokkaido":
                return R.string.prefecture_area_hokkaido;
            case "tohoku":
                return R.string.prefecture_area_tohoku;
            case "kanto":
                return R.string.prefecture_area_kanto;
            case "chubu":
                return R.string.prefecture_area_chubu;
            case "kansai":
                return R.string.prefecture_area_kansai;
            case "chugoku":
                return R.string.prefecture_area_chugoku;
            case "shikoku":
                return R.string.prefecture_area_shikoku;
            default:
                return R.string.prefecture_area_kyushu;
        }
    }

    private void showFiles(WorldMaps.Country country, Runnable back) {
        List<Row> next = new ArrayList<Row>();
        for (WorldMaps.Entry entry : country.files) {
            int japan = japanLabel(entry.path);
            String label;
            if (japan != 0) {
                label = activity.getString(japan);
            } else if (entry == country.whole) {
                label = withSize(activity.getString(R.string.country_maps_whole), entry);
            } else {
                label = withSize(entry.name, entry);
            }
            next.add(new Row(label, open(entry)));
        }
        showRows(country.label, next, back);
    }

    private Runnable open(final WorldMaps.Entry entry) {
        return new Runnable() {
            @Override
            public void run() {
                browse(DataManagerActivity.URL_MAPSFORGE_MAPS + entry.path);
            }
        };
    }

    private String withSize(String name, WorldMaps.Entry entry) {
        return activity.getString(R.string.country_maps_size_fmt, name, entry.megabytes);
    }

    /** Japan's maps have names of their own in both languages. */
    private static int japanLabel(String path) {
        if ("asia/japan.map".equals(path)) {
            return R.string.japan_region_all_nationwide;
        }
        if ("asia/japan/kanto.map".equals(path)) {
            return R.string.japan_region_kanto;
        }
        if ("asia/japan/kansai.map".equals(path)) {
            return R.string.japan_region_kansai;
        }
        if ("asia/japan/chubu.map".equals(path)) {
            return R.string.japan_region_chubu;
        }
        if ("asia/japan/kyushu.map".equals(path)) {
            return R.string.japan_region_kyushu;
        }
        if ("asia/japan/tohoku.map".equals(path)) {
            return R.string.japan_region_tohoku;
        }
        if ("asia/japan/chugoku.map".equals(path)) {
            return R.string.japan_region_chugoku;
        }
        if ("asia/japan/hokkaido.map".equals(path)) {
            return R.string.japan_region_hokkaido;
        }
        if ("asia/japan/shikoku.map".equals(path)) {
            return R.string.japan_region_shikoku;
        }
        return 0;
    }

    private String continentName(String folder) {
        int id;
        switch (folder) {
            case "africa":
                id = R.string.continent_africa;
                break;
            case "asia":
                id = R.string.continent_asia;
                break;
            case "australia-oceania":
                id = R.string.continent_oceania;
                break;
            case "central-america":
                id = R.string.continent_central_america;
                break;
            case "europe":
                id = R.string.continent_europe;
                break;
            case "north-america":
                id = R.string.continent_north_america;
                break;
            case "russia":
                id = R.string.continent_russia;
                break;
            case "south-america":
                id = R.string.continent_south_america;
                break;
            case "world":
                id = R.string.continent_world;
                break;
            default:
                return folder;
        }
        return activity.getString(id);
    }
}
