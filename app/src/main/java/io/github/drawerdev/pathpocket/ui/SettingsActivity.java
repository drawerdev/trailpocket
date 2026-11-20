// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket.ui;

import android.app.Activity;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.RadioGroup;

import io.github.drawerdev.pathpocket.R;
import io.github.drawerdev.pathpocket.compat.Api20Insets;
import io.github.drawerdev.pathpocket.compat.ApiCompat;
import io.github.drawerdev.pathpocket.core.SpotlightProfile;
import io.github.drawerdev.pathpocket.core.UiButtonSize;
import io.github.drawerdev.pathpocket.data.AppPrefs;

public class SettingsActivity extends Activity {
    private static final String STATE_CHANGES = "has_changes";
    private boolean hasChanges;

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

        CheckBox chkVoice = (CheckBox) findViewById(R.id.chk_voice_guidance);
        RadioGroup rgTheme = (RadioGroup) findViewById(R.id.rg_theme_mode);
        RadioGroup rgButtonSize = (RadioGroup) findViewById(R.id.rg_button_size);
        CheckBox chkFast = (CheckBox) findViewById(R.id.chk_fast_route);
        CheckBox chkRecord = (CheckBox) findViewById(R.id.chk_record_gpx);
        CheckBox chkVolumeZoom = (CheckBox) findViewById(R.id.chk_volume_zoom);
        RadioGroup rgProfile = (RadioGroup) findViewById(R.id.rg_spotlight_profile);
        Button btnLicenses = (Button) findViewById(R.id.btn_settings_licenses);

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

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putBoolean(STATE_CHANGES, hasChanges);
    }
}
