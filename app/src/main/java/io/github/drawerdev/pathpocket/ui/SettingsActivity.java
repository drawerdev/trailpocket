// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket.ui;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.pm.PackageInfo;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.ImageView;
import android.widget.RadioGroup;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;

import io.github.drawerdev.pathpocket.PathPocketApp;
import io.github.drawerdev.pathpocket.R;
import io.github.drawerdev.pathpocket.compat.Api20Insets;
import io.github.drawerdev.pathpocket.compat.ApiCompat;
import io.github.drawerdev.pathpocket.core.ErrorReport;
import io.github.drawerdev.pathpocket.core.GeoMath;
import io.github.drawerdev.pathpocket.core.SpotlightProfile;
import io.github.drawerdev.pathpocket.core.UiButtonSize;
import io.github.drawerdev.pathpocket.data.AppLanguage;
import io.github.drawerdev.pathpocket.data.AppPrefs;
import io.github.drawerdev.pathpocket.data.StorageLocator;

public class SettingsActivity extends Activity {
    private static final String STATE_CHANGES = "has_changes";
    private boolean hasChanges;

    @Override
    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(AppLanguage.wrap(newBase));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_settings);
        if (ApiCompat.isAtLeast(20)) {
            Api20Insets.applyPaddingInsets(findViewById(R.id.settings_root));
        }

        if (savedInstanceState != null && savedInstanceState.getBoolean(STATE_CHANGES, false)) {
            hasChanges = true;
            setResult(RESULT_OK);
        }

        Button btnBack = (Button) findViewById(R.id.btn_settings_back);
        btnBack.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });

        setUpAbout();

        RadioGroup rgLanguage = (RadioGroup) findViewById(R.id.rg_language);
        CheckBox chkVoice = (CheckBox) findViewById(R.id.chk_voice_guidance);
        RadioGroup rgTheme = (RadioGroup) findViewById(R.id.rg_theme_mode);
        RadioGroup rgButtonSize = (RadioGroup) findViewById(R.id.rg_button_size);
        RadioGroup rgUnit = (RadioGroup) findViewById(R.id.rg_distance_unit);
        CheckBox chkFast = (CheckBox) findViewById(R.id.chk_fast_route);
        CheckBox chkRecord = (CheckBox) findViewById(R.id.chk_record_gpx);
        CheckBox chkVolumeZoom = (CheckBox) findViewById(R.id.chk_volume_zoom);
        RadioGroup rgProfile = (RadioGroup) findViewById(R.id.rg_spotlight_profile);
        Button btnLicenses = (Button) findViewById(R.id.btn_settings_licenses);

        String language = AppPrefs.getLanguage(this);
        rgLanguage.check(AppLanguage.JAPANESE.equals(language) ? R.id.rb_language_ja
                : (AppLanguage.ENGLISH.equals(language) ? R.id.rb_language_en : R.id.rb_language_auto));
        chkVoice.setChecked(AppPrefs.isVoiceGuidanceEnabled(this));
        String mode = AppPrefs.getThemeMode(this);
        if (AppPrefs.THEME_DARK.equals(mode)) {
            rgTheme.check(R.id.rb_theme_dark);
        } else if (AppPrefs.THEME_EINK.equals(mode)) {
            rgTheme.check(R.id.rb_theme_eink);
        } else {
            rgTheme.check(R.id.rb_theme_light);
        }
        String buttonSize = AppPrefs.getButtonSize(this);
        rgButtonSize.check(UiButtonSize.SIZE_COMPACT.equals(buttonSize) ? R.id.rb_button_size_compact
                : (UiButtonSize.SIZE_LARGE.equals(buttonSize) ? R.id.rb_button_size_large
                : R.id.rb_button_size_standard));
        String unit = AppPrefs.getDistanceUnit(this);
        rgUnit.check(GeoMath.UNIT_KM.equals(unit) ? R.id.rb_unit_km
                : (GeoMath.UNIT_MILES.equals(unit) ? R.id.rb_unit_mi : R.id.rb_unit_auto));
        chkFast.setChecked(AppPrefs.isFastRoute(this));
        chkRecord.setChecked(AppPrefs.isRecordGpx(this));
        chkVolumeZoom.setChecked(AppPrefs.isVolumeZoomEnabled(this));
        String profile = AppPrefs.getSpotlightProfile(this);
        if (SpotlightProfile.PROFILE_JAPAN.equals(profile)) {
            rgProfile.check(R.id.rb_profile_japan);
        } else if (SpotlightProfile.PROFILE_GLOBAL.equals(profile)) {
            rgProfile.check(R.id.rb_profile_global);
        } else {
            rgProfile.check(R.id.rb_profile_auto);
        }

        rgLanguage.setOnCheckedChangeListener(new RadioGroup.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(RadioGroup group, int checkedId) {
                String next = checkedId == R.id.rb_language_ja ? AppLanguage.JAPANESE
                        : (checkedId == R.id.rb_language_en ? AppLanguage.ENGLISH : AppLanguage.AUTO);
                // Also called when the view state is restored, with the value already stored.
                if (next.equals(AppPrefs.getLanguage(SettingsActivity.this))) {
                    return;
                }
                AppPrefs.setLanguage(SettingsActivity.this, next);
                ((PathPocketApp) getApplication()).refreshLanguage();
                hasChanges = true;
                setResult(RESULT_OK);
                recreate();
            }
        });
        chkVoice.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                AppPrefs.setVoiceGuidanceEnabled(SettingsActivity.this, isChecked);
            }
        });
        rgTheme.setOnCheckedChangeListener(new RadioGroup.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(RadioGroup group, int checkedId) {
                String newMode = AppPrefs.THEME_LIGHT;
                if (checkedId == R.id.rb_theme_dark) {
                    newMode = AppPrefs.THEME_DARK;
                } else if (checkedId == R.id.rb_theme_eink) {
                    newMode = AppPrefs.THEME_EINK;
                }
                AppPrefs.setThemeMode(SettingsActivity.this, newMode);
                hasChanges = true;
                setResult(RESULT_OK);
            }
        });
        rgButtonSize.setOnCheckedChangeListener(new RadioGroup.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(RadioGroup group, int checkedId) {
                AppPrefs.setButtonSize(SettingsActivity.this,
                        checkedId == R.id.rb_button_size_compact ? UiButtonSize.SIZE_COMPACT
                                : (checkedId == R.id.rb_button_size_large ? UiButtonSize.SIZE_LARGE
                                : UiButtonSize.SIZE_STANDARD));
                hasChanges = true;
                setResult(RESULT_OK);
            }
        });
        rgUnit.setOnCheckedChangeListener(new RadioGroup.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(RadioGroup group, int checkedId) {
                AppPrefs.setDistanceUnit(SettingsActivity.this,
                        checkedId == R.id.rb_unit_km ? GeoMath.UNIT_KM
                                : (checkedId == R.id.rb_unit_mi ? GeoMath.UNIT_MILES
                                : GeoMath.UNIT_AUTO));
                hasChanges = true;
                setResult(RESULT_OK);
            }
        });
        chkFast.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                AppPrefs.setFastRoute(SettingsActivity.this, isChecked);
            }
        });
        chkRecord.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                AppPrefs.setRecordGpx(SettingsActivity.this, isChecked);
            }
        });
        chkVolumeZoom.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                AppPrefs.setVolumeZoomEnabled(SettingsActivity.this, isChecked);
            }
        });
        rgProfile.setOnCheckedChangeListener(new RadioGroup.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(RadioGroup group, int checkedId) {
                String nextProfile = SpotlightProfile.PROFILE_AUTO;
                if (checkedId == R.id.rb_profile_japan) {
                    nextProfile = SpotlightProfile.PROFILE_JAPAN;
                } else if (checkedId == R.id.rb_profile_global) {
                    nextProfile = SpotlightProfile.PROFILE_GLOBAL;
                }
                AppPrefs.setSpotlightProfile(SettingsActivity.this, nextProfile);
                hasChanges = true;
                setResult(RESULT_OK);
            }
        });
        btnLicenses.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                AttributionDialogHelper.show(SettingsActivity.this,
                        AttributionDialogHelper.loadMapSummariesFromStorage(SettingsActivity.this));
            }
        });
    }

    private void setUpAbout() {
        ((TextView) findViewById(R.id.tv_about_app_version)).setText(appNameAndVersion());

        // Keep the QR modules sharp when scaled.
        Drawable qr = ((ImageView) findViewById(R.id.iv_about_official_qr)).getDrawable();
        if (qr instanceof BitmapDrawable) {
            ((BitmapDrawable) qr).setFilterBitmap(false);
        }

        findViewById(R.id.btn_about_copy_report).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Toast.makeText(SettingsActivity.this, copyErrorReport()
                        ? R.string.about_report_copied : R.string.about_report_copy_failed,
                        Toast.LENGTH_SHORT).show();
            }
        });
    }

    @SuppressWarnings("deprecation")
    private String appNameAndVersion() {
        String name = "?";
        int code = 0;
        try {
            PackageInfo info = getPackageManager().getPackageInfo(getPackageName(), 0);
            name = info.versionName;
            code = info.versionCode;
        } catch (Exception ignored) {
        }
        return getString(R.string.about_app_name_version_format,
                getString(R.string.app_name), name, code);
    }

    private boolean copyErrorReport() {
        try {
            String report = ErrorReport.build(appNameAndVersion(),
                    "Android " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")",
                    getString(R.string.about_report_device_format, Build.MANUFACTURER, Build.MODEL),
                    readCrashLog());
            ClipboardManager clipboard = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (clipboard == null) {
                return false;
            }
            clipboard.setPrimaryClip(ClipData.newPlainText(getString(R.string.app_name), report));
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** Reads at most {@link ErrorReport#MAX_CRASH_CHARS} characters; null if there is no readable log. */
    private String readCrashLog() {
        File file = StorageLocator.getCrashLogFile(this);
        if (!file.isFile()) {
            return null;
        }
        char[] buffer = new char[ErrorReport.MAX_CRASH_CHARS];
        int length = 0;
        try (Reader reader = new InputStreamReader(new FileInputStream(file), "UTF-8")) {
            int n;
            while (length < buffer.length
                    && (n = reader.read(buffer, length, buffer.length - length)) != -1) {
                length += n;
            }
        } catch (IOException e) {
            return null;
        }
        return new String(buffer, 0, length);
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putBoolean(STATE_CHANGES, hasChanges);
    }
}
