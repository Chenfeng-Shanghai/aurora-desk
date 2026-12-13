package com.fnos.jiguang;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;

/** 中心裁剪 + 圆角 + 细描边的图片，不依赖 outline 裁剪。 */
public class RoundImage extends View {
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint border = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final Matrix matrix = new Matrix();
    private Bitmap bitmap;
    private float radius;
    private boolean showBorder = true;

    public RoundImage(Context c) {
        super(c);
        border.setStyle(Paint.Style.STROKE);
        border.setStrokeWidth(Math.max(1f, Theme.dp(c, 0.8f)));
        border.setColor(Theme.alpha(0xFFFFFFFF, 0.10f));
    }

    public void setBitmap(Bitmap bmp) {
        bitmap = bmp;
        invalidate();
    }

    public void setRadiusDp(float dp) {
        radius = Theme.dp(getContext(), dp);
        invalidate();
    }

    public void setBorder(boolean show) {
        showBorder = show;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0 || bitmap == null || bitmap.isRecycled()) return;
        BitmapShader shader = new BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        float scale = Math.max(w / bitmap.getWidth(), h / bitmap.getHeight());
        matrix.reset();
        matrix.setScale(scale, scale);
        matrix.postTranslate((w - bitmap.getWidth() * scale) / 2f,
                (h - bitmap.getHeight() * scale) / 2f);
        shader.setLocalMatrix(matrix);
        p.setShader(shader);
        rect.set(0, 0, w, h);
        c.drawRoundRect(rect, radius, radius, p);
        p.setShader(null);
        if (showBorder) c.drawRoundRect(rect, radius, radius, border);
    }
}
