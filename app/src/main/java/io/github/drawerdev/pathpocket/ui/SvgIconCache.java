// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket.ui;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.RectF;
import android.graphics.drawable.BitmapDrawable;
import android.util.LruCache;
import android.util.TypedValue;
import android.widget.ImageButton;
import android.widget.ImageView;

import com.caverock.androidsvg.SVG;
import com.caverock.androidsvg.SVGParseException;

/**
 * Renders a unified stroke-based SVG icon set with AndroidSVG and caches
 * rasterized Bitmaps in memory so UI drawables stay crisp across API 19+
 * without repeated XML/SVG parsing on redraws.
 */
public final class SvgIconCache {

    public static final String ICON_MENU = "menu";
    public static final String ICON_CLOSE = "close";
    public static final String ICON_ARROW_BACK = "arrow_back";
    public static final String ICON_COMPASS = "compass";
    public static final String ICON_COMPASS_HEADING = "compass_heading";
    public static final String ICON_ZOOM_IN = "zoom_in";
    public static final String ICON_ZOOM_OUT = "zoom_out";
    public static final String ICON_MY_LOCATION = "my_location";
    public static final String ICON_LOCK = "lock";
    public static final String ICON_CHEVRON_DOWN = "chevron_down";
    public static final String ICON_CHEVRON_UP = "chevron_up";
    public static final String ICON_WALK = "walk";
    public static final String ICON_BIKE = "bike";
    public static final String ICON_VOICE_ON = "voice_on";
    public static final String ICON_VOICE_OFF = "voice_off";

    private static final int MAX_CACHED_BITMAPS = 64;
    private static final LruCache<String, Bitmap> BITMAP_CACHE =
            new LruCache<String, Bitmap>(MAX_CACHED_BITMAPS);

    private SvgIconCache() {
    }

    /**
     * Applies a cached line-art SVG icon onto an ImageView / ImageButton.
     */
    public static void apply(ImageView target, String iconName, float sizeDp, int strokeArgb) {
        if (target == null) {
            return;
        }
        Context ctx = target.getContext();
        Resources res = ctx.getResources();
        int sizePx = Math.max(1, Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, sizeDp, res.getDisplayMetrics())));
        Bitmap bmp = getOrRenderBitmap(iconName, sizePx, strokeArgb, strokeArgb);
        if (bmp != null) {
            target.setColorFilter(null);
            target.setImageDrawable(new BitmapDrawable(res, bmp));
        }
    }

    /**
     * Applies a two-tone cached compass icon (ring/south + highlighted north needle).
     */
    public static void applyCompass(ImageButton target, float sizeDp, int strokeArgb, int northArgb) {
        if (target == null) {
            return;
        }
        Context ctx = target.getContext();
        Resources res = ctx.getResources();
        int sizePx = Math.max(1, Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, sizeDp, res.getDisplayMetrics())));
        Bitmap bmp = getOrRenderBitmap(ICON_COMPASS, sizePx, strokeArgb, northArgb);
        if (bmp != null) {
            target.setColorFilter(null);
            target.setImageDrawable(new BitmapDrawable(res, bmp));
        }
    }

    static Bitmap getOrRenderBitmap(String iconName, int sizePx, int strokeArgb, int accentArgb) {
        String key = buildCacheKey(iconName, sizePx, strokeArgb, accentArgb);
        Bitmap cached;
        synchronized (BITMAP_CACHE) {
            cached = BITMAP_CACHE.get(key);
        }
        if (cached != null && !cached.isRecycled()) {
            return cached;
        }
        String svgDoc = buildSvgDocument(iconName, strokeArgb, accentArgb);
        if (svgDoc == null) {
            return null;
        }
        try {
            SVG svg = SVG.getFromString(svgDoc);
            svg.setDocumentWidth("100%");
            svg.setDocumentHeight("100%");
            Bitmap bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(bmp);
            svg.renderToCanvas(canvas, new RectF(0f, 0f, sizePx, sizePx));
            synchronized (BITMAP_CACHE) {
                BITMAP_CACHE.put(key, bmp);
            }
            return bmp;
        } catch (SVGParseException e) {
            return null;
        }
    }

    static String buildCacheKey(String iconName, int sizePx, int strokeArgb, int accentArgb) {
        return iconName + "|" + sizePx + "|" + Integer.toHexString(strokeArgb)
                + "|" + Integer.toHexString(accentArgb);
    }

    static String formatHexRgb(int argb) {
        return String.format("#%06X", (0xFFFFFF & argb));
    }

    static String buildSvgDocument(String iconName, int strokeArgb, int accentArgb) {
        String body = getIconBody(iconName, formatHexRgb(strokeArgb), formatHexRgb(accentArgb));
        if (body == null) {
            return null;
        }
        return "<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 24 24\" "
                + "fill=\"none\" stroke-width=\"2\" stroke-linecap=\"round\" stroke-linejoin=\"round\">"
                + body + "</svg>";
    }

    private static String getIconBody(String iconName, String color, String accent) {
        if (ICON_MENU.equals(iconName)) {
            return "<path stroke=\"" + color + "\" d=\"M4 7H20M4 12H20M4 17H20\"/>";
        }
        if (ICON_CLOSE.equals(iconName)) {
            return "<path stroke=\"" + color + "\" d=\"M6 6L18 18M18 6L6 18\"/>";
        }
        if (ICON_ARROW_BACK.equals(iconName)) {
            return "<path stroke=\"" + color + "\" d=\"M19 12H5M12 19L5 12L12 5\"/>";
        }
        if (ICON_COMPASS.equals(iconName)) {
            return "<circle stroke=\"" + color + "\" stroke-width=\"1.6\" cx=\"12\" cy=\"12\" r=\"9\"/>"
                    + "<polygon fill=\"" + accent + "\" stroke=\"" + accent + "\" stroke-width=\"1\" points=\"12,5 9.5,12 14.5,12\"/>"
                    + "<polygon fill=\"none\" stroke=\"" + color + "\" stroke-width=\"1.2\" points=\"9.5,12 14.5,12 12,19\"/>";
        }
        if (ICON_COMPASS_HEADING.equals(iconName)) {
            // Solid navigation arrow: a silhouette that stays distinct from the ring compass
            // even on a 28dp black-and-white E-Ink screen.
            return "<polygon fill=\"" + color + "\" stroke=\"" + color + "\" stroke-width=\"1\" "
                    + "stroke-linejoin=\"round\" points=\"12,3 20,20.5 12,16 4,20.5\"/>";
        }
        if (ICON_ZOOM_IN.equals(iconName)) {
            return "<path stroke=\"" + color + "\" d=\"M12 5V19M5 12H19\"/>";
        }
        if (ICON_ZOOM_OUT.equals(iconName)) {
            return "<path stroke=\"" + color + "\" d=\"M5 12H19\"/>";
        }
        if (ICON_MY_LOCATION.equals(iconName)) {
            return "<circle stroke=\"" + color + "\" cx=\"12\" cy=\"12\" r=\"5\"/>"
                    + "<circle fill=\"" + color + "\" stroke=\"none\" cx=\"12\" cy=\"12\" r=\"1.8\"/>"
                    + "<path stroke=\"" + color + "\" d=\"M12 2V5M12 19V22M2 12H5M19 12H22\"/>";
        }
        if (ICON_LOCK.equals(iconName)) {
            return "<rect stroke=\"" + color + "\" x=\"5\" y=\"11\" width=\"14\" height=\"10\" rx=\"2\"/>"
                    + "<path stroke=\"" + color + "\" d=\"M8 11V7a4 4 0 0 1 8 0v4\"/>";
        }
        if (ICON_CHEVRON_DOWN.equals(iconName)) {
            return "<path stroke=\"" + color + "\" d=\"M6 9L12 15L18 9\"/>";
        }
        if (ICON_CHEVRON_UP.equals(iconName)) {
            return "<path stroke=\"" + color + "\" d=\"M18 15L12 9L6 15\"/>";
        }
        if (ICON_WALK.equals(iconName)) {
            return "<circle stroke=\"" + color + "\" cx=\"13\" cy=\"4.5\" r=\"2\"/>"
                    + "<path stroke=\"" + color + "\" d=\"M13 8.5L10.5 13L7 20M13 8.5L16.5 11.5L19.5 10.5M10.5 13L15 16L15 21M13 8.5L9 11L7 13.5\"/>";
        }
        if (ICON_BIKE.equals(iconName)) {
            return "<circle stroke=\"" + color + "\" cx=\"5.5\" cy=\"16.5\" r=\"3.5\"/>"
                    + "<circle stroke=\"" + color + "\" cx=\"18.5\" cy=\"16.5\" r=\"3.5\"/>"
                    + "<path stroke=\"" + color + "\" d=\"M5.5 16.5L10 9.5H15L18.5 16.5M10 9.5L13 16.5H5.5M15 9.5L16 6.5H18.5M8.5 6.5H11\"/>";
        }
        if (ICON_VOICE_ON.equals(iconName) || ICON_VOICE_OFF.equals(iconName)) {
            String speaker = "<path stroke=\"" + color + "\" d=\"M4 9.5H8L13 5V19L8 14.5H4Z\"/>";
            if (ICON_VOICE_ON.equals(iconName)) {
                return speaker + "<path stroke=\"" + color + "\" d=\"M16.5 9a4 4 0 0 1 0 6M19 6.5a7.5 7.5 0 0 1 0 11\"/>";
            }
            return speaker + "<path stroke=\"" + color + "\" d=\"M16.5 9.5L21 14.5M21 9.5L16.5 14.5\"/>";
        }
        return null;
    }
}
