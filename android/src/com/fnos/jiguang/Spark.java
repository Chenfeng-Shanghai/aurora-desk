package com.fnos.jiguang;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.view.View;

/** 负载曲线。 */
public class Spark extends View {
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float[] values = new float[72];
    private int count;
    private int accent = Theme.ACCENT;

    public Spark(Context c) {
        super(c);
    }

    public void setAccent(int color) {
        accent = color;
        invalidate();
    }

    public void push(float v) {
        if (count < values.length) {
            values[count++] = Math.max(0, Math.min(100, v));
        } else {
            System.arraycopy(values, 1, values, 0, values.length - 1);
            values[values.length - 1] = Math.max(0, Math.min(100, v));
        }
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        // 空态也保持一点结构，避免一片空白
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(1f, Theme.dp(getContext(), 0.6f)));
        p.setColor(Theme.alpha(0xFFFFFFFF, 0.055f));
        for (int i = 1; i <= 3; i++) {
            float y = h * 0.12f + (h * 0.8f) * i / 4f;
            c.drawLine(0, y, w, y, p);
        }
        if (count < 2) return;
        float max = 20f;
        for (int i = 0; i < count; i++) max = Math.max(max, values[i]);
        max = Math.min(100f, max * 1.15f);

        float stepX = w / (values.length - 1);
        float top = h * 0.12f, bottom = h * 0.92f;
        Path line = new Path();
        Path area = new Path();
        for (int i = 0; i < count; i++) {
            float x = i * stepX;
            float y = bottom - (values[i] / max) * (bottom - top);
            if (i == 0) {
                line.moveTo(x, y);
                area.moveTo(x, bottom);
                area.lineTo(x, y);
            } else {
                float px = (i - 1) * stepX;
                float py = bottom - (values[i - 1] / max) * (bottom - top);
                float mx = (px + x) / 2f;
                line.quadTo(px, py, mx, (py + y) / 2f);
                area.quadTo(px, py, mx, (py + y) / 2f);
            }
        }
        float lx = (count - 1) * stepX;
        float ly = bottom - (values[count - 1] / max) * (bottom - top);
        line.lineTo(lx, ly);
        area.lineTo(lx, ly);
        area.lineTo(lx, bottom);
        area.close();

        p.setShader(new LinearGradient(0, top, 0, bottom,
                new int[]{Theme.alpha(accent, 0.42f), Theme.alpha(accent, 0.03f)},
                null, Shader.TileMode.CLAMP));
        p.setStyle(Paint.Style.FILL);
        c.drawPath(area, p);
        p.setShader(null);

        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Theme.dp(getContext(), 2.0f));
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        p.setShader(new LinearGradient(0, 0, w, 0,
                new int[]{Theme.alpha(accent, 0.55f), accent, Theme.lighten(accent, 0.45f)},
                null, Shader.TileMode.CLAMP));
        c.drawPath(line, p);
        p.setShader(null);
    }
}
