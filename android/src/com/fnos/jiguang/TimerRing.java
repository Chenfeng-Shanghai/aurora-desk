package com.fnos.jiguang;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.view.View;

/** 专注计时环。 */
public class TimerRing extends View {
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint t = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private float progress;
    private String time = "25:00";
    private String label = "专注模式";
    private int accent = Theme.ACCENT;

    public TimerRing(Context c) {
        super(c);
    }

    public void set(float progress, String time, String label, boolean running) {
        this.progress = Math.max(0, Math.min(1, progress));
        this.time = time;
        this.label = running ? "专注中" : label;
        invalidate();
    }

    public void setAccent(int color) {
        accent = color;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        float cx = w / 2f, cy = h / 2f;
        float stroke = Theme.dp(getContext(), 5f);
        float r = Math.min(w, h) / 2f - stroke - Theme.dp(getContext(), 12f);

        p.setShader(new RadialGradient(cx, cy, r * 1.5f,
                new int[]{Theme.alpha(accent, 0.16f), 0x00000000}, null, Shader.TileMode.CLAMP));
        p.setStyle(Paint.Style.FILL);
        c.drawCircle(cx, cy, r * 1.5f, p);
        p.setShader(null);

        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(stroke);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setColor(Theme.alpha(0xFFFFFFFF, 0.08f));
        c.drawCircle(cx, cy, r, p);

        rect.set(cx - r, cy - r, cx + r, cy + r);
        p.setShader(new SweepGradient(cx, cy,
                new int[]{Theme.alpha(accent, 0.20f), accent, Theme.lighten(accent, 0.55f)},
                new float[]{0f, 0.55f, 1f}));
        c.save();
        c.rotate(-90, cx, cy);
        c.drawArc(rect, 0, Math.max(0.5f, progress * 360f), false, p);
        c.restore();
        p.setShader(null);

        t.setTextAlign(Paint.Align.CENTER);
        t.setTypeface(Theme.light());
        t.setLetterSpacing(0.02f);
        t.setTextSize(r * 0.42f);
        t.setColor(Theme.TEXT);
        c.drawText(time, cx, cy + r * 0.10f, t);

        t.setTypeface(Theme.medium());
        t.setLetterSpacing(0.22f);
        t.setTextSize(r * 0.11f);
        t.setColor(Theme.alpha(accent, 0.9f));
        c.drawText(label, cx, cy + r * 0.34f, t);
    }
}
