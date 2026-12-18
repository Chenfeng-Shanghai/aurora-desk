package com.aurora.notes;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

/** 大时间精确居中，秒数挂在右侧，不影响居中。 */
public class ClockView extends View {
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private String hhmm = "00:00";
    private String ss = "00";
    private int accent = Theme.ACCENT;
    private float sizePx = 100f;

    public ClockView(Context c) {
        super(c);
        p.setTypeface(Theme.light());
        try {
            p.setFontFeatureSettings("'tnum'");
        } catch (Throwable ignored) {
        }
    }

    public void setSizeSp(float sp) {
        sizePx = Theme.sp(getContext(), sp);
        requestLayout();
        invalidate();
    }

    public void setAccent(int color) {
        accent = color;
        invalidate();
    }

    public void setTime(String hhmm, String ss) {
        if (!hhmm.equals(this.hhmm) || !ss.equals(this.ss)) {
            this.hhmm = hhmm;
            this.ss = ss;
            invalidate();
        }
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int w = MeasureSpec.getSize(widthSpec);
        int h = Math.round(sizePx * 1.2f) + getPaddingTop() + getPaddingBottom();
        setMeasuredDimension(w, h);
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        p.setTextAlign(Paint.Align.CENTER);
        p.setTypeface(Theme.light());
        p.setTextSize(sizePx);
        p.setColor(Theme.TEXT);
        Paint.FontMetrics fm = p.getFontMetrics();
        float baseline = h / 2f - (fm.ascent + fm.descent) / 2f;
        c.drawText(hhmm, w / 2f, baseline, p);

        float mainW = p.measureText(hhmm);
        float secSize = Math.max(sizePx * 0.2f, Theme.sp(getContext(), 8));
        p.setTextSize(secSize);
        p.setColor(accent);
        p.setTextAlign(Paint.Align.LEFT);
        c.drawText(ss, w / 2f + mainW / 2f + sizePx * 0.10f, baseline, p);
    }
}
