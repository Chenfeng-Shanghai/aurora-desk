package com.fnos.jiguang;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;

/** 会呼吸的状态球：封面主色做光晕，状态色做轨道。 */
public class Orb extends View {
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint t = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private float phase;
    private String state = "idle";
    private int accent = Theme.ACCENT;

    public Orb(Context c) {
        super(c);
        t.setTypeface(Theme.medium());
    }

    public void advance(float seconds) {
        phase += seconds;
        invalidate();
    }

    public void setState(String s) {
        if (!s.equals(state)) {
            state = s;
            invalidate();
        }
    }

    public void setAccent(int color) {
        if (color != accent) {
            accent = color;
            invalidate();
        }
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        float cx = w / 2f, cy = h / 2f;
        float r = Math.min(w, h) * 0.36f;
        int sc = Theme.stateColor(state);
        float breathe = (float) (Math.sin(phase * 1.3) * 0.02 + 1.0);

        // 外层光晕
        p.setStyle(Paint.Style.FILL);
        p.setShader(new RadialGradient(cx, cy, r * 2.2f,
                new int[]{Theme.alpha(accent, 0.20f), Theme.alpha(accent, 0.06f), 0x00000000},
                new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP));
        c.drawCircle(cx, cy, r * 2.2f, p);
        p.setShader(null);

        // 两条静止细环
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(1f, Theme.dp(getContext(), 0.8f)));
        p.setColor(Theme.alpha(0xFFFFFFFF, 0.10f));
        c.drawCircle(cx, cy, r * 1.34f, p);
        p.setColor(Theme.alpha(accent, 0.14f));
        c.drawCircle(cx, cy, r * 1.20f, p);

        // 转动弧
        p.setStrokeWidth(Math.max(2f, Theme.dp(getContext(), 1.6f)));
        p.setStrokeCap(Paint.Cap.ROUND);
        rect.set(cx - r * 1.34f, cy - r * 1.34f, cx + r * 1.34f, cy + r * 1.34f);
        p.setColor(Theme.alpha(sc, 0.90f));
        c.drawArc(rect, (phase * 46f) % 360f, 118f, false, p);
        p.setColor(Theme.alpha(accent, 0.35f));
        p.setStrokeWidth(Math.max(1.5f, Theme.dp(getContext(), 1.1f)));
        rect.set(cx - r * 1.20f, cy - r * 1.20f, cx + r * 1.20f, cy + r * 1.20f);
        c.drawArc(rect, (-phase * 30f) % 360f, 74f, false, p);

        // 球体
        p.setStyle(Paint.Style.FILL);
        p.setShader(new RadialGradient(cx - r * 0.32f, cy - r * 0.38f, r * 1.65f,
                new int[]{Theme.lighten(accent, 0.55f), Theme.darken(accent, 0.62f), 0xFF06060A},
                new float[]{0f, 0.52f, 1f}, Shader.TileMode.CLAMP));
        c.drawCircle(cx, cy, r * breathe, p);
        p.setShader(null);

        // 高光
        p.setShader(new RadialGradient(cx - r * 0.34f, cy - r * 0.42f, r * 0.52f,
                new int[]{0x55FFFFFF, 0x00FFFFFF}, null, Shader.TileMode.CLAMP));
        c.drawCircle(cx, cy, r * 0.92f, p);
        p.setShader(null);

        // 轨道粒子
        for (int i = 0; i < 12; i++) {
            double angle = phase * (0.45 + (i % 4) * 0.09) + i * Math.PI / 6;
            float rr = r * (1.42f + (i % 3) * 0.10f);
            float x = cx + (float) Math.cos(angle) * rr;
            float y = cy + (float) Math.sin(angle) * rr * 0.92f;
            int alpha = (int) (70 + 90 * (0.5 + 0.5 * Math.sin(phase * 2 + i)));
            p.setColor(Theme.alpha(i % 4 == 0 ? sc : accent, Math.min(1f, alpha / 255f)));
            c.drawCircle(x, y, Math.max(1f, Theme.dp(getContext(), 1.1f)), p);
        }

        // 文字
        t.setTextAlign(Paint.Align.CENTER);
        t.setLetterSpacing(0.28f);
        t.setTextSize(r * 0.15f);
        t.setColor(Theme.alpha(sc, 0.95f));
        c.drawText(Theme.stateEn(state), cx, cy - r * 0.18f, t);

        t.setLetterSpacing(0.04f);
        t.setTypeface(Theme.medium());
        t.setTextSize(r * 0.42f);
        t.setColor(Theme.TEXT);
        c.drawText(Theme.stateZh(state), cx, cy + r * 0.24f, t);

        t.setLetterSpacing(0.18f);
        t.setTypeface(Theme.regular());
        t.setTextSize(r * 0.11f);
        t.setColor(Theme.alpha(0xFFFFFFFF, 0.42f));
        c.drawText("JIGUANG", cx, cy + r * 0.52f, t);
    }
}
