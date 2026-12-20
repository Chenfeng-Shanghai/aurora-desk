package com.aurora.notes;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;

/** 全局视觉：纯黑底、玻璃卡片、随封面变化的主色。 */
public final class Theme {
    public static int ACCENT = 0xFF7FD7FF;
    public static final int BG = 0xFF000000;
    public static final int TEXT = 0xFFF5F7FA;
    public static final int SUB = 0x99F5F7FA;
    public static final int FAINT = 0x5CF5F7FA;
    public static final int HAIR = 0x14FFFFFF;
    public static final int CARD = 0x0AFFFFFF;

    public static final int WORKING = 0xFF6C9BFF;
    public static final int THINKING = 0xFF8AB4FF;
    public static final int WAITING = 0xFFFFC15A;
    public static final int DONE = 0xFF4FE0A6;
    public static final int ERROR = 0xFFFF6B81;
    public static final int IDLE = 0xFF7C8798;

    private Theme() {
    }

    public static int dp(Context c, float v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    public static int sp(Context c, float v) {
        return Math.round(android.util.TypedValue.applyDimension(
                android.util.TypedValue.COMPLEX_UNIT_SP, v, c.getResources().getDisplayMetrics()));
    }

    public static Typeface light() {
        return Typeface.create("sans-serif-light", Typeface.NORMAL);
    }

    public static Typeface medium() {
        return Typeface.create("sans-serif-medium", Typeface.NORMAL);
    }

    public static Typeface regular() {
        return Typeface.create("sans-serif", Typeface.NORMAL);
    }

    public static GradientDrawable glass(Context c, float radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(CARD);
        d.setCornerRadius(dp(c, radius));
        d.setStroke(Math.max(1, dp(c, 0.8f)), HAIR);
        return d;
    }

    public static GradientDrawable pill(Context c, int fill, float radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(dp(c, radius));
        return d;
    }

    public static int alpha(int color, float a) {
        return Color.argb(Math.max(0, Math.min(255, (int) (a * 255))),
                Color.red(color), Color.green(color), Color.blue(color));
    }

    public static int lighten(int color, float f) {
        int r = (int) (Color.red(color) + (255 - Color.red(color)) * f);
        int g = (int) (Color.green(color) + (255 - Color.green(color)) * f);
        int b = (int) (Color.blue(color) + (255 - Color.blue(color)) * f);
        return Color.rgb(Math.min(255, r), Math.min(255, g), Math.min(255, b));
    }

    public static int darken(int color, float f) {
        int r = (int) (Color.red(color) * f);
        int g = (int) (Color.green(color) * f);
        int b = (int) (Color.blue(color) * f);
        return Color.rgb(Math.max(0, r), Math.max(0, g), Math.max(0, b));
    }

    public static int stateColor(String state) {
        if ("working".equals(state)) return WORKING;
        if ("thinking".equals(state)) return THINKING;
        if ("waiting".equals(state)) return WAITING;
        if ("done".equals(state)) return DONE;
        if ("error".equals(state)) return ERROR;
        if ("unavailable".equals(state)) return WAITING;
        return IDLE;
    }

    public static String stateZh(String state) {
        if ("thinking".equals(state)) return "思考中";
        if ("working".equals(state)) return "工作中";
        if ("waiting".equals(state)) return "等待你";
        if ("done".equals(state)) return "已完成";
        if ("error".equals(state)) return "出错了";
        return "待命";
    }

    public static String stateEn(String state) {
        if ("thinking".equals(state)) return "THINKING";
        if ("working".equals(state)) return "WORKING";
        if ("waiting".equals(state)) return "WAITING";
        if ("done".equals(state)) return "DONE";
        if ("error".equals(state)) return "ERROR";
        return "IDLE";
    }

    public static String mmss(long ms) {
        long s = Math.max(0, ms / 1000);
        return String.format("%02d:%02d", s / 60, s % 60);
    }

    public static String rate(long n) {
        if (n > 1048576L) return String.format("%.1fM", n / 1048576.0);
        if (n > 1024L) return String.format("%.0fK", n / 1024.0);
        return n + "B";
    }

    public static float luminance(int color) {
        return (0.2126f * Color.red(color) + 0.7152f * Color.green(color)
                + 0.0722f * Color.blue(color)) / 255f;
    }

    public static int onAccent(int color) {
        return luminance(color) > 0.58f ? Color.BLACK : Color.WHITE;
    }

    public static int ensureAccent(int color) {
        float l = luminance(color);
        if (l < 0.42f) return lighten(color, 0.45f);
        return color;
    }

    public static int parseHex(String hex, int fallback) {
        try {
            if (hex == null) return fallback;
            String h = hex.trim();
            if (h.startsWith("#")) h = h.substring(1);
            if (h.length() != 6) return fallback;
            return 0xFF000000 | Integer.parseInt(h, 16);
        } catch (NumberFormatException e) {
            return fallback;
        }
    }
}
