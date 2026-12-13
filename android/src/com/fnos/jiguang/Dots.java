package com.fnos.jiguang;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.MotionEvent;
import android.view.View;

/** 底部翻页指示：当前页是一枚主色胶囊。 */
public class Dots extends View {
    public interface Listener {
        void onPick(int index);
    }

    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int count;
    private int current;
    private Listener listener;
    private int accent = Theme.ACCENT;

    public Dots(Context c, int count) {
        super(c);
        this.count = count;
    }

    public void setListener(Listener l) {
        listener = l;
    }

    public void setCurrent(int index) {
        current = index;
        invalidate();
    }

    public void setAccent(int color) {
        accent = color;
        invalidate();
    }

    private float step() {
        return Theme.dp(getContext(), 20f);
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int w = Math.round(step() * count) + Theme.dp(getContext(), 12);
        int h = Theme.dp(getContext(), 26);
        setMeasuredDimension(w, h);
    }

    @Override
    protected void onDraw(Canvas c) {
        float cy = getHeight() / 2f;
        float start = (getWidth() - step() * (count - 1)) / 2f;
        for (int i = 0; i < count; i++) {
            float x = start + i * step();
            if (i == current) {
                p.setColor(Theme.alpha(accent, 0.22f));
                c.drawRoundRect(x - Theme.dp(getContext(), 12f), cy - Theme.dp(getContext(), 4f),
                        x + Theme.dp(getContext(), 12f), cy + Theme.dp(getContext(), 4f),
                        Theme.dp(getContext(), 4f), Theme.dp(getContext(), 4f), p);
                p.setColor(accent);
                c.drawRoundRect(x - Theme.dp(getContext(), 9f), cy - Theme.dp(getContext(), 2f),
                        x + Theme.dp(getContext(), 9f), cy + Theme.dp(getContext(), 2f),
                        Theme.dp(getContext(), 2f), Theme.dp(getContext(), 2f), p);
            } else {
                p.setColor(Theme.alpha(0xFFFFFFFF, 0.22f));
                c.drawCircle(x, cy, Theme.dp(getContext(), 2.2f), p);
            }
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
            float start = (getWidth() - step() * (count - 1)) / 2f;
            int idx = Math.round((e.getX() - start) / step());
            idx = Math.max(0, Math.min(count - 1, idx));
            if (listener != null) listener.onPick(idx);
            return true;
        }
        return true;
    }
}
