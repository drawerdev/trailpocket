// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket.core;

/** Pure-Java button-size presets used by the map screen. Values are dp except text values. */
public final class UiButtonSize {
    public static final String SIZE_COMPACT = "compact";
    public static final String SIZE_STANDARD = "standard";
    public static final String SIZE_LARGE = "large";
    public final String preset;
    public final boolean hideChips;
    public final boolean hideZoomButtons;
    public final boolean compactTopPadding;
    public final float myLocationDp;
    public final float myLocationIconDp;
    public final float roundDp;
    public final float roundIconDp;
    public final float touchLockDp;
    public final float touchLockIconDp;
    public final float pillHeightDp;
    public final float pillTextSp;
    public final float searchHeightDp;
    public final float searchTextSp;
    public final float searchButtonDp;
    public final float chipHeightDp;
    public final float chipTextSp;
    public final float chipPaddingDp;
    public final float sheetIconDp;
    public final float modeHeightDp;
    public final float primaryHeightDp;
    public final float primaryTextSp;
    public final float secondaryHeightDp;
    public final float secondaryTextSp;
    public final float bannerHeightDp;
    public final float bannerTextSp;

    private UiButtonSize(String preset, boolean hideChips, boolean hideZoomButtons, boolean compactTopPadding,
            float myLocationDp, float myLocationIconDp, float roundDp, float roundIconDp,
            float touchLockDp, float touchLockIconDp, float pillHeightDp, float pillTextSp,
            float searchHeightDp, float searchTextSp, float searchButtonDp, float chipHeightDp,
            float chipTextSp, float chipPaddingDp, float sheetIconDp, float modeHeightDp,
            float primaryHeightDp, float primaryTextSp, float secondaryHeightDp, float secondaryTextSp,
            float bannerHeightDp, float bannerTextSp) {
        this.preset = preset;
        this.hideChips = hideChips;
        this.hideZoomButtons = hideZoomButtons;
        this.compactTopPadding = compactTopPadding;
        this.myLocationDp = myLocationDp;
        this.myLocationIconDp = myLocationIconDp;
        this.roundDp = roundDp;
        this.roundIconDp = roundIconDp;
        this.touchLockDp = touchLockDp;
        this.touchLockIconDp = touchLockIconDp;
        this.pillHeightDp = pillHeightDp;
        this.pillTextSp = pillTextSp;
        this.searchHeightDp = searchHeightDp;
        this.searchTextSp = searchTextSp;
        this.searchButtonDp = searchButtonDp;
        this.chipHeightDp = chipHeightDp;
        this.chipTextSp = chipTextSp;
        this.chipPaddingDp = chipPaddingDp;
        this.sheetIconDp = sheetIconDp;
        this.modeHeightDp = modeHeightDp;
        this.primaryHeightDp = primaryHeightDp;
        this.primaryTextSp = primaryTextSp;
        this.secondaryHeightDp = secondaryHeightDp;
        this.secondaryTextSp = secondaryTextSp;
        this.bannerHeightDp = bannerHeightDp;
        this.bannerTextSp = bannerTextSp;
    }
    public static UiButtonSize resolve(String requested, float widthDp, float heightDp) {
        String p = SIZE_COMPACT.equals(requested) || SIZE_LARGE.equals(requested) ? requested : SIZE_STANDARD;
        boolean tiny = Math.min(widthDp, heightDp) <= 280f || heightDp < 360f;
        boolean hideChips = heightDp < 360f;
        boolean hideZoomButtons = Math.min(widthDp, heightDp) <= 320f || heightDp <= 440f;
        if (tiny) return new UiButtonSize(p, hideChips, hideZoomButtons, true, 32, 16, 28, 15, 28, 14, 28, 10, 36, 13, 32, 28, 10, 10, 28, 30, 32, 11, 28, 10, 26, 10);
        if (SIZE_COMPACT.equals(p)) return new UiButtonSize(p, hideChips, hideZoomButtons, false, 40, 20, 36, 18, 34, 15, 32, 11, 38, 14, 34, 28, 12, 10, 28, 30, 32, 12, 28, 11, 28, 11);
        if (SIZE_LARGE.equals(p)) return new UiButtonSize(p, hideChips, hideZoomButtons, false, 64, 28, 56, 26, 52, 24, 46, 14, 56, 16, 50, 42, 14, 14, 46, 46, 48, 14, 42, 13, 42, 13);
        return new UiButtonSize(p, hideChips, hideZoomButtons, false, 56, 24, 48, 22, 44, 20, 40, 13, 48, 15, 44, 36, 13, 12, 40, 40, 42, 13, 36, 12, 36, 12);
    }
}
