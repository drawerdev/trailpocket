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
import io.github.drawerdev.pathpocket.core.WorldMaps;
import io.github.drawerdev.pathpocket.data.AppLanguage;

/** Continent, country and, for a divided country, region; back goes up one level. */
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
        WorldMaps maps;
        try {
            BufferedReader reader = new BufferedReader(new InputStreamReader(
                    activity.getAssets().open("maps/world.tsv"), "UTF-8"));
            try {
                maps = WorldMaps.parse(reader);
            } finally {
                reader.close();
            }
        } catch (IOException e) {
            Toast.makeText(activity, R.string.country_maps_unreadable, Toast.LENGTH_SHORT).show();
            return null;
        }
        return new CountryMapDialog(activity, maps).dialog;
    }

    private CountryMapDialog(Activity activity, WorldMaps worldMaps) {
        this.activity = activity;
        this.maps = worldMaps;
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
        showContinents();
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
                dialog.dismiss();
                DataManagerActivity.openExternalBrowser(activity,
                        DataManagerActivity.URL_MAPSFORGE_MAPS + entry.path);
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
