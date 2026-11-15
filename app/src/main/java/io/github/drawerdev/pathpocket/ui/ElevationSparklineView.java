// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.util.AttributeSet;
import android.view.View;

import java.util.List;

/**
 * Lightweight Canvas elevation sparkline with optional active-progress dot.
 */
public class ElevationSparklineView extends View {
    private static final int MAX_SAMPLES = 96;

    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint linePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dotBorderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path linePath = new Path();
    private final Path fillPath = new Path();

    private float[] normElevations = new float[0];
    private float progressRatio = -1f;
    private boolean einkMode;

    public ElevationSparklineView(Context context) {
        super(context);
        init(context);
    }

    public ElevationSparklineView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    public ElevationSparklineView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init(context);
    }

    private void init(Context context) {
        float density = context.getResources().getDisplayMetrics().density;
        linePaint.setStyle(Paint.Style.STROKE);
        linePaint.setStrokeWidth(2.0f * density);
        linePaint.setStrokeCap(Paint.Cap.ROUND);
        linePaint.setStrokeJoin(Paint.Join.ROUND);

        fillPaint.setStyle(Paint.Style.FILL);
        dotPaint.setStyle(Paint.Style.FILL);
        dotBorderPaint.setStyle(Paint.Style.STROKE);
        dotBorderPaint.setStrokeWidth(1.5f * density);
        applyThemeColors();
    }

    public void setEinkMode(boolean eink) {
        if (this.einkMode != eink) {
            this.einkMode = eink;
            applyThemeColors();
            invalidate();
        }
    }

    private void applyThemeColors() {
        if (einkMode) {
            linePaint.setAntiAlias(false);
            linePaint.setColor(0xFF000000);
            fillPaint.setColor(0x22000000);
            dotPaint.setColor(0xFF000000);
            dotBorderPaint.setColor(0xFFFFFFFF);
        } else {
            linePaint.setAntiAlias(true);
            linePaint.setColor(0xFF1A73E8);
            fillPaint.setColor(0x281A73E8);
            dotPaint.setColor(0xFF0F9D58);
            dotBorderPaint.setColor(0xFFFFFFFF);
        }
    }

    public void setElevationProfile(List<double[]> points, int progressIndex) {
        if (points == null || points.size() < 2) {
            normElevations = new float[0];
            progressRatio = -1f;
            invalidate();
            return;
        }
        int total = points.size();
        int validCount = 0;
        double minEle = Double.POSITIVE_INFINITY;
        double maxEle = Double.NEGATIVE_INFINITY;
        for (int i = 0; i < total; i++) {
            double[] pt = points.get(i);
            if (pt.length >= 3 && !Double.isNaN(pt[2]) && !Double.isInfinite(pt[2])) {
                validCount++;
                if (pt[2] < minEle) {
                    minEle = pt[2];
                }
                if (pt[2] > maxEle) {
                    maxEle = pt[2];
                }
            }
        }
        if (validCount < 2) {
            normElevations = new float[0];
            progressRatio = -1f;
            invalidate();
            return;
        }

        int sampleCount = Math.min(total, MAX_SAMPLES);
        float[] samples = new float[sampleCount];
        double span = Math.max(4.0, maxEle - minEle);
        double lastKnownEle = (minEle + maxEle) * 0.5;
        for (int i = 0; i < total; i++) {
            double[] pt = points.get(i);
            if (pt.length >= 3 && !Double.isNaN(pt[2]) && !Double.isInfinite(pt[2])) {
                lastKnownEle = pt[2];
                break;
            }
        }
        for (int s = 0; s < sampleCount; s++) {
            int idx = sampleCount == 1 ? 0 : (int) Math.round((s * (double) (total - 1)) / (sampleCount - 1));
            if (idx >= total) {
                idx = total - 1;
            }
            double[] pt = points.get(idx);
            double ele = (pt.length >= 3 && !Double.isNaN(pt[2]) && !Double.isInfinite(pt[2]))
                    ? pt[2] : lastKnownEle;
            lastKnownEle = ele;
            float norm = (float) ((ele - minEle) / span);
            if (norm < 0f) {
                norm = 0f;
            } else if (norm > 1f) {
                norm = 1f;
            }
            samples[s] = norm;
        }
        this.normElevations = samples;
        if (progressIndex >= 0 && progressIndex < total && total > 1) {
            this.progressRatio = (float) progressIndex / (float) (total - 1);
        } else {
            this.progressRatio = -1f;
        }
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (normElevations.length < 2) {
            return;
        }
        int w = getWidth();
        int h = getHeight();
        if (w <= 4 || h <= 4) {
            return;
        }
        float padX = getPaddingLeft() + 2f;
        float rightX = w - getPaddingRight() - 2f;
        float topY = getPaddingTop() + 3f;
        float bottomY = h - getPaddingBottom() - 2f;
        float drawW = Math.max(1f, rightX - padX);
        float drawH = Math.max(1f, bottomY - topY);

        linePath.reset();
        fillPath.reset();
        int n = normElevations.length;
        for (int i = 0; i < n; i++) {
            float x = padX + drawW * ((float) i / (float) (n - 1));
            float y = bottomY - drawH * normElevations[i];
            if (i == 0) {
                linePath.moveTo(x, y);
                fillPath.moveTo(x, bottomY);
                fillPath.lineTo(x, y);
            } else {
                linePath.lineTo(x, y);
                fillPath.lineTo(x, y);
            }
        }
        fillPath.lineTo(rightX, bottomY);
        fillPath.close();

        canvas.drawPath(fillPath, fillPaint);
        canvas.drawPath(linePath, linePaint);

        if (progressRatio >= 0f && progressRatio <= 1f) {
            float exactIdx = progressRatio * (n - 1);
            int idx0 = Math.min(n - 1, Math.max(0, (int) Math.floor(exactIdx)));
            int idx1 = Math.min(n - 1, idx0 + 1);
            float frac = exactIdx - idx0;
            float normY = normElevations[idx0] * (1f - frac) + normElevations[idx1] * frac;
            float dotX = padX + drawW * progressRatio;
            float dotY = bottomY - drawH * normY;
            float radius = 3.5f * getResources().getDisplayMetrics().density;
            canvas.drawCircle(dotX, dotY, radius, dotPaint);
            canvas.drawCircle(dotX, dotY, radius, dotBorderPaint);
        }
    }
}
