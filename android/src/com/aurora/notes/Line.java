package com.aurora.notes;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;

/** 极细进度线。 */
public class Line extends View {
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private float ratio;
    private int accent = Theme.ACCENT;

    public Line(Context c) {
        super(c);
    }

    public void set(float ratio) {
        this.ratio = Math.max(0, Math.min(1, ratio));
        invalidate();
    }

    public void setAccent(int color) {
        accent = color;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight();
        if (w <= 0) return;
        float r = h / 2f;
        p.setColor(Theme.alpha(0xFFFFFFFF, 0.10f));
        rect.set(0, 0, w, h);
        c.drawRoundRect(rect, r, r, p);
        if (ratio <= 0) return;
        float fw = Math.max(h, w * ratio);
        p.setShader(new LinearGradient(0, 0, fw, 0,
                new int[]{accent, Theme.lighten(accent, 0.5f)}, null, Shader.TileMode.CLAMP));
        rect.set(0, 0, fw, h);
        c.drawRoundRect(rect, r, r, p);
        p.setShader(null);
    }
}
