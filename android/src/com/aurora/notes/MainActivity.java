package com.aurora.notes;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class MainActivity extends Activity {
    private static final String[] TITLES = {"工作状态", "正在播放", "设备性能", "余额", "时间", "专注"};

    private SharedPreferences sp;
    private String server;
    private String token;
    private boolean audioFollow;
    private boolean wide;

    private Pager pager;
    private Dots dots;
    private final View[] pages = new View[6];
    private Backdrop backdrop;
    private TextView headerTitle, headerClock, brandText, connDot;
    private View dotAccent;

    private Orb orb;
    private TextView sessionTitle, sessionDetail, elapsedChip, sessionCount, sessionSummary;
    private LinearLayout sessionList;

    private ImageView bgA, bgB;
    private RoundImage art;
    private TextView artNote, song, artist, lineNow, lineNext, posText, durText, pauseChip, lyricHint;
    private Line progress;
    private boolean bgFront;

    private TextView cpuVal, memVal, diskVal, tempVal, swapVal, rootVal, netVal, gpuNote;
    private Spark spark;

    private ClockView clockView;
    private TextView bigDate;

    private TextView balanceTotal, balanceBreakdown, balanceStatus, balanceUpdated, balanceMini;

    private TimerRing timer;
    private TextView focusBtn;
    private LinearLayout presets;

    private FrameLayout pairOverlay;
    private EditText pairServer, pairCode;
    private TextView pairMsg;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final JSONArray cues = new JSONArray();
    private int musicRev = -1;
    private long durMs;
    private long posBase;
    private long posAt;
    private long frozenPos;
    private boolean pausedLocal = true;
    private boolean serverPaused = true;
    private boolean phoneEngaged;
    private String agentState = "idle";
    private String agentSig = "";
    private String coverGuid = "";
    private String accentHex = "#7FD7FF";
    private String localAccentGuid = "";
    private String localAccentHex = "";
    private int cueIndex = -1;
    private long lastTick;
    private long lastSparkAt;
    private long lastPosPaint;

    private long focusLeft = 25 * 60 * 1000L;
    private long focusTotal = 25 * 60 * 1000L;
    private boolean focusRunning;
    private long focusEndAt;
    private ToneGenerator tone;

    private volatile boolean stopped = true;
    private int streamSeq;
    private AudioManager audioManager;
    private JSONObject lastState;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Crash.install(this);
        try {
            boot();
        } catch (Throwable error) {
            Crash.handle(this, error);
            showFatal(error);
        }
    }

    private void boot() {
        setupWindow();
        sp = getSharedPreferences("jiguang", MODE_PRIVATE);
        server = sp.getString("server", "").replaceAll("/+$", "");
        token = sp.getString("token", "");
        if (token == null) token = "";
        audioFollow = sp.getBoolean("audioFollow", true);
        audioManager = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        buildUi();
        hideBars();
        pairOverlay.setVisibility(token.isEmpty() ? View.VISIBLE : View.GONE);
        if (!token.isEmpty()) startStream();
        ui.post(tick);
        ui.post(clockTick);
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        rebuildUi();
    }

    private void rebuildUi() {
        stopped = true;
        streamSeq++;
        ui.removeCallbacks(tick);
        ui.removeCallbacks(clockTick);
        buildUi();
        hideBars();
        pairOverlay.setVisibility(token.isEmpty() ? View.VISIBLE : View.GONE);
        if (lastState != null) applyState(lastState);
        ui.post(tick);
        ui.post(clockTick);
        if (!token.isEmpty()) startStream();
    }

    private void showFatal(Throwable error) {
        try {
            ScrollView sv = new ScrollView(this);
            TextView t = new TextView(this);
            t.setText(Crash.describe(this, error));
            t.setTextSize(11);
            t.setTextColor(0xFFFF9A9A);
            t.setBackgroundColor(Color.BLACK);
            t.setPadding(Theme.dp(this, 18), Theme.dp(this, 50), Theme.dp(this, 18), Theme.dp(this, 60));
            t.setTypeface(Typeface.MONOSPACE);
            sv.addView(t);
            setContentView(sv);
        } catch (Throwable ignored) {
        }
    }

    // ------------------------------------------------------------ window

    private void setupWindow() {
        Window w = getWindow();
        w.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        w.setStatusBarColor(Color.TRANSPARENT);
        w.setNavigationBarColor(Color.TRANSPARENT);
        if (Build.VERSION.SDK_INT >= 28) {
            WindowManager.LayoutParams lp = w.getAttributes();
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            w.setAttributes(lp);
        }
        if (Build.VERSION.SDK_INT >= 30) {
            Api30.edgeToEdge(w);
        }
    }

    private void hideBars() {
        Window w = getWindow();
        if (Build.VERSION.SDK_INT >= 30) {
            Api30.hideBars(w);
        } else {
            w.getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        }
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) hideBars();
    }

    // ------------------------------------------------------------ ui

    private void buildUi() {
        wide = getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
        coverGuid = "";
        if (wide) buildWide();
        else buildTall();
        applyAccent(accentHex, true);
    }

    private FrameLayout newRoot() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        backdrop = new Backdrop(this);
        root.addView(backdrop, new FrameLayout.LayoutParams(-1, -1));
        return root;
    }

    private LinearLayout newShell() {
        LinearLayout shell = new LinearLayout(this);
        shell.setOrientation(LinearLayout.VERTICAL);
        shell.setPadding(0, Theme.dp(this, 8), 0, Theme.dp(this, 4));
        return shell;
    }

    private void installInsets(FrameLayout root, LinearLayout shell) {
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            int top, bottom;
            if (Build.VERSION.SDK_INT >= 30) {
                int[] v30 = Api30.cutout(insets);
                top = v30[0];
                bottom = Math.max(v30[1], Theme.dp(this, 10));
            } else {
                top = insets.getSystemWindowInsetTop();
                bottom = Math.max(insets.getSystemWindowInsetBottom(), Theme.dp(this, 10));
            }
            shell.setPadding(0, Math.max(top, Theme.dp(this, 8)), 0, Math.max(bottom, Theme.dp(this, 4)));
            return insets;
        });
        root.requestApplyInsets();
    }

    private void buildTall() {
        pager = null;
        dots = null;
        FrameLayout root = newRoot();
        LinearLayout shell = newShell();
        shell.addView(buildHeader(false));

        pager = new Pager(this);
        pages[0] = statusBlock(false);
        pages[1] = musicBlock(false);
        pages[2] = systemBlock(false);
        pages[3] = balanceBlock();
        pages[4] = clockBlock(false);
        pages[5] = focusBlock(false);
        for (View page : pages) pager.addView(page);
        pager.setListener(this::onPageChanged);
        shell.addView(pager, new LinearLayout.LayoutParams(-1, 0, 1f));

        dots = new Dots(this, TITLES.length);
        dots.setListener(index -> pager.setCurrent(index, true));
        LinearLayout dotWrap = new LinearLayout(this);
        dotWrap.setGravity(Gravity.CENTER);
        dotWrap.addView(dots);
        shell.addView(dotWrap, new LinearLayout.LayoutParams(-1, -2));
        dots.setCurrent(0);

        root.addView(shell, new FrameLayout.LayoutParams(-1, -1));
        pairOverlay = (FrameLayout) pairOverlay();
        root.addView(pairOverlay, new FrameLayout.LayoutParams(-1, -1));
        setContentView(root);
        installInsets(root, shell);
    }

    private void buildWide() {
        pager = null;
        dots = null;
        artNote = null;
        FrameLayout root = newRoot();
        LinearLayout shell = newShell();
        shell.setPadding(0, Theme.dp(this, 6), 0, Theme.dp(this, 6));
        shell.addView(buildHeader(true));

        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(Theme.dp(this, 14), Theme.dp(this, 4), Theme.dp(this, 14), Theme.dp(this, 6));

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        View status = statusBlock(true);
        View music = musicBlock(true);
        View clock = clockBlock(true);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(0, -1, 0.30f);
        slp.rightMargin = Theme.dp(this, 10);
        top.addView(status, slp);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(0, -1, 0.46f);
        mlp.rightMargin = Theme.dp(this, 10);
        top.addView(music, mlp);
        top.addView(clock, new LinearLayout.LayoutParams(0, -1, 0.24f));
        body.addView(top, new LinearLayout.LayoutParams(-1, 0, 0.54f));

        LinearLayout bottom = new LinearLayout(this);
        bottom.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-1, 0, 0.46f);
        blp.topMargin = Theme.dp(this, 10);
        View system = systemBlock(true);
        View focus = focusBlock(true);
        LinearLayout.LayoutParams sylp = new LinearLayout.LayoutParams(0, -1, 0.56f);
        sylp.rightMargin = Theme.dp(this, 10);
        bottom.addView(system, sylp);
        bottom.addView(focus, new LinearLayout.LayoutParams(0, -1, 0.44f));
        body.addView(bottom, blp);

        shell.addView(body, new LinearLayout.LayoutParams(-1, 0, 1f));
        root.addView(shell, new FrameLayout.LayoutParams(-1, -1));
        pairOverlay = (FrameLayout) pairOverlay();
        root.addView(pairOverlay, new FrameLayout.LayoutParams(-1, -1));
        setContentView(root);
        installInsets(root, shell);
    }

    private TextView label(String text, float size, int color, boolean letter) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(size);
        t.setTextColor(color);
        t.setIncludeFontPadding(false);
        t.setTypeface(letter ? Theme.medium() : Theme.regular());
        if (letter) t.setLetterSpacing(0.22f);
        return t;
    }

    private TextView value(String text, float size, int color) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(size);
        t.setTextColor(color);
        t.setIncludeFontPadding(false);
        t.setTypeface(Theme.medium());
        return t;
    }

    private View buildHeader(boolean compact) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        int px = Theme.dp(this, compact ? 16 : 22);
        row.setPadding(px, 0, px, Theme.dp(this, compact ? 4 : 8));

        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        LinearLayout brandRow = new LinearLayout(this);
        brandRow.setGravity(Gravity.CENTER_VERTICAL);
        dotAccent = new View(this);
        dotAccent.setBackground(Theme.pill(this, Theme.ACCENT, 3));
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(Theme.dp(this, 5), Theme.dp(this, 5));
        dlp.rightMargin = Theme.dp(this, 8);
        brandRow.addView(dotAccent, dlp);
        brandText = label("极光", compact ? 8 : 9, Theme.ACCENT, true);
        brandText.setLetterSpacing(0.45f);
        brandRow.addView(brandText);
        left.addView(brandRow);
        headerTitle = value(compact ? "总览" : "工作状态", compact ? 17 : 21, Theme.TEXT);
        headerTitle.setLetterSpacing(0.02f);
        headerTitle.setPadding(0, Theme.dp(this, compact ? 1 : 3), 0, 0);
        left.addView(headerTitle);
        row.addView(left, new LinearLayout.LayoutParams(0, -2, 1f));

        LinearLayout right = new LinearLayout(this);
        right.setOrientation(LinearLayout.VERTICAL);
        right.setGravity(Gravity.END);
        headerClock = label("--:--", compact ? 11 : 12, Theme.FAINT, false);
        right.addView(headerClock);
        connDot = new TextView(this);
        connDot.setText("●");
        connDot.setTextSize(9);
        connDot.setTextColor(Theme.DONE);
        connDot.setGravity(Gravity.END);
        connDot.setPadding(0, Theme.dp(this, 2), 0, 0);
        right.addView(connDot);
        row.addView(right);

        row.setOnLongClickListener(v -> {
            openSettings();
            return true;
        });
        headerTitle.setOnLongClickListener(v -> {
            openSettings();
            return true;
        });
        return row;
    }

    private ScrollView pageScroll() {
        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        sv.setClipToPadding(false);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        sv.setVerticalScrollBarEnabled(false);
        return sv;
    }

    private LinearLayout cardBox() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Theme.glass(this, 20));
        int p = Theme.dp(this, 10);
        card.setPadding(p, p, p, p);
        return card;
    }

    // ------------------------------------------------------------ status

    private View statusBlock(boolean compact) {
        if (compact) {
            LinearLayout card = cardBox();
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            orb = new Orb(this);
            row.addView(orb, new LinearLayout.LayoutParams(Theme.dp(this, 94), Theme.dp(this, 94)));
            LinearLayout text = new LinearLayout(this);
            text.setOrientation(LinearLayout.VERTICAL);
            text.setPadding(Theme.dp(this, 10), 0, 0, 0);
            sessionTitle = value("正在连接", 12, Theme.TEXT);
            sessionTitle.setMaxLines(1);
            sessionTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
            sessionDetail = label("", 10, Theme.SUB, false);
            sessionDetail.setMaxLines(1);
            sessionDetail.setEllipsize(android.text.TextUtils.TruncateAt.END);
            elapsedChip = label("", 9, Theme.FAINT, true);
            elapsedChip.setPadding(0, Theme.dp(this, 3), 0, 0);
            text.addView(sessionTitle);
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(-2, -2);
            dlp.topMargin = Theme.dp(this, 3);
            text.addView(sessionDetail, dlp);
            text.addView(elapsedChip);
            row.addView(text, new LinearLayout.LayoutParams(0, -2, 1f));
            card.addView(row);

            sessionSummary = label("", 9, Theme.FAINT, false);
            sessionSummary.setMaxLines(1);
            sessionSummary.setEllipsize(android.text.TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams smlp = new LinearLayout.LayoutParams(-1, -2);
            smlp.topMargin = Theme.dp(this, 10);
            card.addView(sessionSummary, smlp);
            sessionList = null;
            sessionCount = null;
            return card;
        }

        ScrollView sv = pageScroll();
        LinearLayout v = new LinearLayout(this);
        v.setOrientation(LinearLayout.VERTICAL);
        v.setGravity(Gravity.CENTER_HORIZONTAL);
        v.setPadding(Theme.dp(this, 24), Theme.dp(this, 4), Theme.dp(this, 24), Theme.dp(this, 20));

        orb = new Orb(this);
        v.addView(orb, new LinearLayout.LayoutParams(-1, Theme.dp(this, 296)));

        sessionTitle = value("正在连接", 17, Theme.TEXT);
        sessionTitle.setGravity(Gravity.CENTER);
        sessionTitle.setPadding(0, Theme.dp(this, 2), 0, 0);
        v.addView(sessionTitle);

        sessionDetail = label("", 12.5f, Theme.SUB, false);
        sessionDetail.setGravity(Gravity.CENTER);
        sessionDetail.setPadding(0, Theme.dp(this, 7), 0, 0);
        v.addView(sessionDetail);

        elapsedChip = label("", 10.5f, Theme.FAINT, true);
        elapsedChip.setGravity(Gravity.CENTER);
        elapsedChip.setPadding(Theme.dp(this, 13), Theme.dp(this, 7), Theme.dp(this, 13), Theme.dp(this, 7));
        elapsedChip.setBackground(Theme.glass(this, 20));
        LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(-2, -2);
        elp.topMargin = Theme.dp(this, 13);
        v.addView(elapsedChip, elp);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Theme.glass(this, 24));
        card.setPadding(Theme.dp(this, 17), Theme.dp(this, 14), Theme.dp(this, 17), Theme.dp(this, 8));
        LinearLayout cardHead = new LinearLayout(this);
        cardHead.setGravity(Gravity.CENTER_VERTICAL);
        cardHead.addView(label("会话", 9, Theme.FAINT, true), new LinearLayout.LayoutParams(0, -2, 1f));
        sessionCount = label("", 9, Theme.FAINT, true);
        cardHead.addView(sessionCount);
        card.addView(cardHead);
        sessionList = new LinearLayout(this);
        sessionList.setOrientation(LinearLayout.VERTICAL);
        card.addView(sessionList);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-1, -2);
        clp.topMargin = Theme.dp(this, 22);
        v.addView(card, clp);

        TextView foot = label("左右滑动切换 · 长按顶部可改服务器", 9.5f, Theme.FAINT, false);
        foot.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(-1, -2);
        flp.topMargin = Theme.dp(this, 18);
        v.addView(foot, flp);

        sv.addView(v, new ScrollView.LayoutParams(-1, -2));
        return sv;
    }

    // ------------------------------------------------------------ music

    private View musicBlock(boolean compact) {
        FrameLayout page = new FrameLayout(this);
        page.setBackground(Theme.glass(this, compact ? 20 : 0));
        if (compact) roundOutline(page, 20);
        bgA = new ImageView(this);
        bgA.setScaleType(ImageView.ScaleType.CENTER_CROP);
        bgA.setAlpha(0f);
        bgB = new ImageView(this);
        bgB.setScaleType(ImageView.ScaleType.CENTER_CROP);
        bgB.setAlpha(0f);
        page.addView(bgA, new FrameLayout.LayoutParams(-1, -1));
        page.addView(bgB, new FrameLayout.LayoutParams(-1, -1));
        page.addView(new Scrim(this), new FrameLayout.LayoutParams(-1, -1));
        if (!compact) {
            View topFade = new View(this);
            topFade.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                    new int[]{0xFF000000, 0xFF000000, 0x00000000}));
            page.addView(topFade, new FrameLayout.LayoutParams(-1, Theme.dp(this, 150), Gravity.TOP));
        }

        if (compact) {
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(Theme.dp(this, 12), Theme.dp(this, 12), Theme.dp(this, 12), Theme.dp(this, 12));
            art = new RoundImage(this);
            art.setRadiusDp(16f);
            art.setAlpha(0f);
            row.addView(art, new LinearLayout.LayoutParams(Theme.dp(this, 122), Theme.dp(this, 122)));
            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setPadding(Theme.dp(this, 12), 0, 0, 0);
            LinearLayout top = new LinearLayout(this);
            top.setGravity(Gravity.CENTER_VERTICAL);
            top.addView(label("NOW PLAYING", 8, Theme.FAINT, true), new LinearLayout.LayoutParams(0, -2, 1f));
            pauseChip = label("已暂停", 8, Theme.WAITING, true);
            pauseChip.setPadding(Theme.dp(this, 8), Theme.dp(this, 3), Theme.dp(this, 8), Theme.dp(this, 3));
            pauseChip.setBackground(Theme.pill(this, 0x22FFC15A, 16));
            pauseChip.setVisibility(View.GONE);
            top.addView(pauseChip);
            col.addView(top);
            song = value("还没检测到播放", 15, Theme.TEXT);
            song.setMaxLines(1);
            song.setEllipsize(android.text.TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, -2);
            slp.topMargin = Theme.dp(this, 5);
            col.addView(song, slp);
            artist = label("飞牛音乐", 10, Theme.SUB, false);
            artist.setMaxLines(1);
            artist.setEllipsize(android.text.TextUtils.TruncateAt.END);
            col.addView(artist);
            lineNow = value("等待播放", 16, Theme.TEXT);
            lineNow.setMaxLines(1);
            lineNow.setEllipsize(android.text.TextUtils.TruncateAt.END);
            lineNow.setPadding(0, Theme.dp(this, 10), 0, 0);
            col.addView(lineNow);
            lineNext = label("", 10.5f, Theme.FAINT, false);
            lineNext.setMaxLines(1);
            lineNext.setEllipsize(android.text.TextUtils.TruncateAt.END);
            lineNext.setPadding(0, Theme.dp(this, 4), 0, 0);
            col.addView(lineNext);
            progress = new Line(this);
            LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(-1, Theme.dp(this, 2));
            plp.topMargin = Theme.dp(this, 10);
            col.addView(progress, plp);
            LinearLayout times = new LinearLayout(this);
            times.setPadding(0, Theme.dp(this, 4), 0, 0);
            posText = label("00:00", 8.5f, Theme.FAINT, false);
            durText = label("00:00", 8.5f, Theme.FAINT, false);
            times.addView(posText, new LinearLayout.LayoutParams(0, -2, 1f));
            times.addView(durText);
            col.addView(times);
            row.addView(col, new LinearLayout.LayoutParams(0, -1, 1f));
            page.addView(row, new FrameLayout.LayoutParams(-1, -1));
            return page;
        }

        ScrollView sv = pageScroll();
        LinearLayout v = new LinearLayout(this);
        v.setOrientation(LinearLayout.VERTICAL);
        v.setGravity(Gravity.CENTER_HORIZONTAL);
        v.setPadding(Theme.dp(this, 24), Theme.dp(this, 4), Theme.dp(this, 24), Theme.dp(this, 20));

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.addView(label("NOW PLAYING", 9, Theme.FAINT, true), new LinearLayout.LayoutParams(0, -2, 1f));
        pauseChip = label("已暂停", 9.5f, Theme.WAITING, true);
        pauseChip.setPadding(Theme.dp(this, 10), Theme.dp(this, 5), Theme.dp(this, 10), Theme.dp(this, 5));
        pauseChip.setBackground(Theme.pill(this, 0x22FFC15A, 20));
        pauseChip.setVisibility(View.GONE);
        top.addView(pauseChip);
        v.addView(top);

        art = new RoundImage(this);
        art.setRadiusDp(26f);
        art.setAlpha(0f);
        FrameLayout artBox = new FrameLayout(this);
        artBox.setBackground(Theme.glass(this, 26));
        artBox.setElevation(Theme.dp(this, 8));
        roundOutline(artBox, 26);
        artBox.addView(art, new FrameLayout.LayoutParams(-1, -1));
        artNote = new TextView(this);
        artNote.setText("♪");
        artNote.setTextSize(44);
        artNote.setTextColor(Theme.alpha(Theme.ACCENT, 0.6f));
        artNote.setGravity(Gravity.CENTER);
        artBox.addView(artNote, new FrameLayout.LayoutParams(-1, -1));
        LinearLayout.LayoutParams ablp = new LinearLayout.LayoutParams(Theme.dp(this, 232), Theme.dp(this, 232));
        ablp.topMargin = Theme.dp(this, 18);
        ablp.gravity = Gravity.CENTER_HORIZONTAL;
        v.addView(artBox, ablp);

        song = value("还没检测到播放", 22, Theme.TEXT);
        song.setGravity(Gravity.CENTER);
        song.setPadding(0, Theme.dp(this, 24), 0, 0);
        v.addView(song);
        artist = label("飞牛音乐", 12.5f, Theme.SUB, false);
        artist.setGravity(Gravity.CENTER);
        artist.setPadding(0, Theme.dp(this, 6), 0, 0);
        v.addView(artist);

        lineNow = value("等待播放", 25, Theme.TEXT);
        lineNow.setGravity(Gravity.CENTER);
        lineNow.setLineSpacing(0, 1.15f);
        lineNow.setPadding(0, Theme.dp(this, 30), 0, 0);
        v.addView(lineNow);
        lineNext = label("", 14, Theme.FAINT, false);
        lineNext.setGravity(Gravity.CENTER);
        lineNext.setPadding(0, Theme.dp(this, 12), 0, 0);
        v.addView(lineNext);

        progress = new Line(this);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(-1, Theme.dp(this, 3));
        plp.topMargin = Theme.dp(this, 22);
        v.addView(progress, plp);

        LinearLayout times = new LinearLayout(this);
        times.setPadding(0, Theme.dp(this, 8), 0, 0);
        posText = label("00:00", 10, Theme.FAINT, false);
        durText = label("00:00", 10, Theme.FAINT, false);
        times.addView(posText, new LinearLayout.LayoutParams(0, -2, 1f));
        times.addView(durText);
        v.addView(times);

        lyricHint = label("", 10, Theme.FAINT, false);
        lyricHint.setGravity(Gravity.CENTER);
        lyricHint.setPadding(0, Theme.dp(this, 20), 0, 0);
        v.addView(lyricHint);

        sv.addView(v, new ScrollView.LayoutParams(-1, -2));
        page.addView(sv, new FrameLayout.LayoutParams(-1, -1));
        return page;
    }

    // ------------------------------------------------------------ system

    private View systemBlock(boolean compact) {
        if (compact) {
            LinearLayout card = cardBox();
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            cpuVal = metricCol(row, "CPU", 21, 7.5f);
            memVal = metricCol(row, "内存", 21, 7.5f);
            diskVal = metricCol(row, "磁盘", 21, 7.5f);
            card.addView(row);
            spark = new Spark(this);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, Theme.dp(this, 32));
            slp.topMargin = Theme.dp(this, 6);
            card.addView(spark, slp);
            LinearLayout small = new LinearLayout(this);
            small.setPadding(0, Theme.dp(this, 6), 0, 0);
            tempVal = miniCol(small, "温度");
            swapVal = miniCol(small, "交换");
            rootVal = miniCol(small, "系统盘");
            netVal = miniCol(small, "网络");
            card.addView(small);
            gpuNote = label("", 8, Theme.FAINT, false);
            gpuNote.setVisibility(View.GONE);
            return card;
        }

        ScrollView sv = pageScroll();
        LinearLayout v = new LinearLayout(this);
        v.setOrientation(LinearLayout.VERTICAL);
        v.setPadding(Theme.dp(this, 24), Theme.dp(this, 6), Theme.dp(this, 24), Theme.dp(this, 20));

        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        cpuVal = metricCol(row, "CPU", 33, 10);
        memVal = metricCol(row, "内存", 33, 10);
        diskVal = metricCol(row, "磁盘", 33, 10);
        v.addView(row);

        LinearLayout sparkCard = new LinearLayout(this);
        sparkCard.setOrientation(LinearLayout.VERTICAL);
        sparkCard.setBackground(Theme.glass(this, 24));
        sparkCard.setPadding(Theme.dp(this, 18), Theme.dp(this, 15), Theme.dp(this, 18), Theme.dp(this, 10));
        sparkCard.addView(label("CPU 负载", 9, Theme.FAINT, true));
        spark = new Spark(this);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, Theme.dp(this, 92));
        slp.topMargin = Theme.dp(this, 8);
        sparkCard.addView(spark, slp);
        LinearLayout.LayoutParams sclp = new LinearLayout.LayoutParams(-1, -2);
        sclp.topMargin = Theme.dp(this, 20);
        v.addView(sparkCard, sclp);

        LinearLayout rows = new LinearLayout(this);
        rows.setOrientation(LinearLayout.VERTICAL);
        rows.setBackground(Theme.glass(this, 24));
        rows.setPadding(Theme.dp(this, 18), Theme.dp(this, 6), Theme.dp(this, 18), Theme.dp(this, 6));
        tempVal = metricRow(rows, "CPU 温度");
        swapVal = metricRow(rows, "交换分区");
        rootVal = metricRow(rows, "系统盘");
        netVal = metricRow(rows, "网络");
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
        rlp.topMargin = Theme.dp(this, 14);
        v.addView(rows, rlp);

        gpuNote = label("", 10, Theme.FAINT, false);
        gpuNote.setPadding(0, Theme.dp(this, 16), 0, 0);
        v.addView(gpuNote);

        sv.addView(v, new ScrollView.LayoutParams(-1, -2));
        return sv;
    }

    private TextView metricCol(LinearLayout row, String name, float size, float labelSize) {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER);
        TextView val = new TextView(this);
        val.setText("—");
        val.setTextSize(size);
        val.setTextColor(Theme.TEXT);
        val.setIncludeFontPadding(false);
        val.setTypeface(Theme.light());
        val.setGravity(Gravity.CENTER);
        TextView lab = label(name, labelSize, Theme.FAINT, true);
        lab.setLetterSpacing(0.25f);
        lab.setGravity(Gravity.CENTER);
        lab.setPadding(0, Theme.dp(this, 3), 0, 0);
        col.addView(val);
        col.addView(lab);
        row.addView(col, new LinearLayout.LayoutParams(0, -2, 1f));
        return val;
    }

    private TextView miniCol(LinearLayout row, String name) {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER);
        TextView val = value("—", 10, Theme.TEXT);
        val.setGravity(Gravity.CENTER);
        TextView lab = label(name, 8, Theme.FAINT, false);
        lab.setGravity(Gravity.CENTER);
        col.addView(val);
        col.addView(lab);
        row.addView(col, new LinearLayout.LayoutParams(0, -2, 1f));
        return val;
    }

    private TextView metricRow(LinearLayout parent, String name) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, Theme.dp(this, 11), 0, Theme.dp(this, 11));
        row.addView(label(name, 12, Theme.SUB, false), new LinearLayout.LayoutParams(0, -2, 1f));
        TextView val = value("—", 12.5f, Theme.TEXT);
        row.addView(val);
        parent.addView(row);
        if (parent.getChildCount() > 1) {
            View line = new View(this);
            line.setBackgroundColor(Theme.HAIR);
            parent.addView(line, new LinearLayout.LayoutParams(-1, Math.max(1, Theme.dp(this, 0.7f))));
        }
        return val;
    }

    // ------------------------------------------------------------ clock

    private View balanceBlock() {
        FrameLayout page = new FrameLayout(this);
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Theme.glass(this, 26));
        card.setPadding(Theme.dp(this, 24), Theme.dp(this, 26), Theme.dp(this, 24), Theme.dp(this, 26));

        card.addView(label("DEEPSEEK 余额", 10, Theme.ACCENT, true));

        balanceTotal = new TextView(this);
        balanceTotal.setText("—");
        balanceTotal.setTextSize(46);
        balanceTotal.setTextColor(Theme.TEXT);
        balanceTotal.setIncludeFontPadding(false);
        balanceTotal.setTypeface(Theme.light());
        balanceTotal.setPadding(0, Theme.dp(this, 10), 0, 0);
        card.addView(balanceTotal);

        balanceBreakdown = label("", 12, Theme.SUB, false);
        balanceBreakdown.setPadding(0, Theme.dp(this, 8), 0, 0);
        card.addView(balanceBreakdown);

        balanceStatus = label("", 10, Theme.ACCENT, true);
        balanceStatus.setPadding(0, Theme.dp(this, 16), 0, 0);
        card.addView(balanceStatus);

        balanceUpdated = label("", 9, Theme.FAINT, false);
        balanceUpdated.setPadding(0, Theme.dp(this, 5), 0, 0);
        card.addView(balanceUpdated);

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-1, -2);
        lp.gravity = Gravity.CENTER;
        lp.leftMargin = Theme.dp(this, 24);
        lp.rightMargin = Theme.dp(this, 24);
        page.addView(card, lp);
        return page;
    }

    private View clockBlock(boolean compact) {
        LinearLayout card = compact ? cardBox() : null;
        LinearLayout v = new LinearLayout(this);
        v.setOrientation(LinearLayout.VERTICAL);
        v.setGravity(Gravity.CENTER);
        TextView top = label("本地时间", compact ? 8 : 9, Theme.FAINT, true);
        top.setLetterSpacing(0.35f);
        top.setGravity(Gravity.CENTER);
        v.addView(top);

        clockView = new ClockView(this);
        clockView.setSizeSp(compact ? 34 : 80);
        clockView.setAccent(Theme.ACCENT);
        clockView.setPadding(0, Theme.dp(this, compact ? 2 : 10), 0, 0);
        v.addView(clockView, new LinearLayout.LayoutParams(-1, -2));

        bigDate = label("", compact ? 9.5f : 12.5f, Theme.SUB, false);
        bigDate.setGravity(Gravity.CENTER);
        bigDate.setPadding(0, Theme.dp(this, 2), 0, 0);
        v.addView(bigDate);

        if (compact) {
            View divider = new View(this);
            divider.setBackgroundColor(Theme.HAIR);
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(Theme.dp(this, 30), Math.max(1, Theme.dp(this, 0.8f)));
            dlp.gravity = Gravity.CENTER_HORIZONTAL;
            dlp.topMargin = Theme.dp(this, 12);
            v.addView(divider, dlp);
            balanceMini = label("DeepSeek 余额 —", 9.5f, Theme.FAINT, true);
            balanceMini.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-1, -2);
            blp.topMargin = Theme.dp(this, 8);
            v.addView(balanceMini, blp);
        }

        if (compact) {
            card.addView(v, new LinearLayout.LayoutParams(-1, -2));
            return card;
        }
        FrameLayout page = new FrameLayout(this);
        page.addView(v, new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER));
        return page;
    }

    // ------------------------------------------------------------ focus

    private View focusBlock(boolean compact) {
        if (compact) {
            LinearLayout card = cardBox();
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            timer = new TimerRing(this);
            row.addView(timer, new LinearLayout.LayoutParams(Theme.dp(this, 104), Theme.dp(this, 104)));
            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setPadding(Theme.dp(this, 10), 0, 0, 0);
            presets = new LinearLayout(this);
            presets.setGravity(Gravity.CENTER_VERTICAL);
            String[] names = {"25", "45", "60"};
            for (int i = 0; i < names.length; i++) {
                final int min = i == 0 ? 25 : i == 1 ? 45 : 60;
                TextView chip = label(names[i] + " 分", 8.5f, Theme.SUB, false);
                chip.setPadding(Theme.dp(this, 8), Theme.dp(this, 4), Theme.dp(this, 8), Theme.dp(this, 4));
                chip.setBackground(Theme.glass(this, 14));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
                lp.rightMargin = Theme.dp(this, 4);
                chip.setLayoutParams(lp);
                chip.setOnClickListener(v1 -> {
                    if (focusRunning) return;
                    focusTotal = min * 60 * 1000L;
                    focusLeft = focusTotal;
                    paintFocus();
                });
                presets.addView(chip);
            }
            col.addView(presets);
            focusBtn = value("开始专注", 11, Color.BLACK);
            focusBtn.setGravity(Gravity.CENTER);
            focusBtn.setBackground(Theme.pill(this, Theme.ACCENT, 16));
            focusBtn.setOnClickListener(v1 -> toggleFocus());
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-1, Theme.dp(this, 32));
            blp.topMargin = Theme.dp(this, 8);
            col.addView(focusBtn, blp);
            row.addView(col, new LinearLayout.LayoutParams(0, -1, 1f));
            card.addView(row, new LinearLayout.LayoutParams(-1, 0, 1f));
            return card;
        }

        ScrollView sv = pageScroll();
        LinearLayout v = new LinearLayout(this);
        v.setOrientation(LinearLayout.VERTICAL);
        v.setGravity(Gravity.CENTER);
        v.setPadding(Theme.dp(this, 24), Theme.dp(this, 10), Theme.dp(this, 24), Theme.dp(this, 20));

        timer = new TimerRing(this);
        v.addView(timer, new LinearLayout.LayoutParams(Theme.dp(this, 252), Theme.dp(this, 252)));

        presets = new LinearLayout(this);
        presets.setGravity(Gravity.CENTER);
        presets.setPadding(0, Theme.dp(this, 12), 0, 0);
        String[] names = {"25 分", "45 分", "60 分"};
        for (int i = 0; i < names.length; i++) {
            final int min = i == 0 ? 25 : i == 1 ? 45 : 60;
            TextView chip = label(names[i], 11.5f, Theme.SUB, false);
            chip.setPadding(Theme.dp(this, 16), Theme.dp(this, 8), Theme.dp(this, 16), Theme.dp(this, 8));
            chip.setBackground(Theme.glass(this, 20));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.setMargins(Theme.dp(this, 4), 0, Theme.dp(this, 4), 0);
            chip.setLayoutParams(lp);
            chip.setOnClickListener(v1 -> {
                if (focusRunning) return;
                focusTotal = min * 60 * 1000L;
                focusLeft = focusTotal;
                paintFocus();
            });
            presets.addView(chip);
        }
        v.addView(presets);

        focusBtn = value("开始专注", 14, Color.BLACK);
        focusBtn.setGravity(Gravity.CENTER);
        focusBtn.setBackground(Theme.pill(this, Theme.ACCENT, 26));
        focusBtn.setOnClickListener(v1 -> toggleFocus());
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-1, Theme.dp(this, 50));
        blp.topMargin = Theme.dp(this, 20);
        v.addView(focusBtn, blp);

        TextView note = label("计时在手机本地走，到点会响一声", 10, Theme.FAINT, false);
        note.setGravity(Gravity.CENTER);
        note.setPadding(0, Theme.dp(this, 14), 0, 0);
        v.addView(note);

        sv.addView(v, new ScrollView.LayoutParams(-1, -2));
        return sv;
    }

    // ------------------------------------------------------------ pair

    private View pairOverlay() {
        FrameLayout overlay = new FrameLayout(this);
        overlay.setBackgroundColor(Color.BLACK);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Theme.glass(this, 28));
        card.setPadding(Theme.dp(this, 24), Theme.dp(this, 26), Theme.dp(this, 24), Theme.dp(this, 26));

        LinearLayout brandRow = new LinearLayout(this);
        brandRow.setGravity(Gravity.CENTER_VERTICAL);
        View dot = new View(this);
        dot.setBackground(Theme.pill(this, Theme.ACCENT, 3));
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(Theme.dp(this, 6), Theme.dp(this, 6));
        dlp.rightMargin = Theme.dp(this, 9);
        brandRow.addView(dot, dlp);
        TextView brand = label("极光", 10, Theme.ACCENT, true);
        brand.setLetterSpacing(0.42f);
        brandRow.addView(brand);
        card.addView(brandRow);

        TextView title = value("配对这台飞牛", 26, Theme.TEXT);
        title.setPadding(0, Theme.dp(this, 10), 0, 0);
        card.addView(title);
        TextView hint = label("和服务器在同一个 Wi-Fi，在飞牛应用中心「极光副屏」管理页查看配对码和 NAS 地址", 12, Theme.SUB, false);
        hint.setLineSpacing(0, 1.35f);
        hint.setPadding(0, Theme.dp(this, 8), 0, Theme.dp(this, 20));
        card.addView(hint);

        pairServer = new EditText(this);
        pairServer.setHint("填管理页显示的 NAS 地址，如 http://NAS-IP:8791");
        pairServer.setText(server);
        pairServer.setTextSize(13);
        pairServer.setTextColor(Theme.TEXT);
        pairServer.setHintTextColor(Theme.FAINT);
        pairServer.setSingleLine(true);
        pairServer.setBackground(Theme.glass(this, 14));
        pairServer.setPadding(Theme.dp(this, 14), Theme.dp(this, 12), Theme.dp(this, 14), Theme.dp(this, 12));
        pairServer.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        card.addView(pairServer, new LinearLayout.LayoutParams(-1, -2));

        pairCode = new EditText(this);
        pairCode.setHint("8 位配对码");
        pairCode.setTextSize(26);
        pairCode.setGravity(Gravity.CENTER);
        pairCode.setTextColor(Theme.TEXT);
        pairCode.setHintTextColor(Theme.FAINT);
        pairCode.setLetterSpacing(0.4f);
        pairCode.setSingleLine(true);
        pairCode.setBackground(Theme.glass(this, 14));
        pairCode.setInputType(InputType.TYPE_CLASS_NUMBER);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-1, Theme.dp(this, 60));
        clp.topMargin = Theme.dp(this, 12);
        card.addView(pairCode, clp);

        pairMsg = label("", 11.5f, Theme.ERROR, false);
        pairMsg.setPadding(0, Theme.dp(this, 10), 0, 0);
        card.addView(pairMsg);

        TextView go = value("配对", 14, Color.BLACK);
        go.setGravity(Gravity.CENTER);
        go.setBackground(Theme.pill(this, Theme.ACCENT, 26));
        go.setOnClickListener(v -> doPair());
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(-1, Theme.dp(this, 50));
        glp.topMargin = Theme.dp(this, 16);
        card.addView(go, glp);

        TextView contact = label("作者联系方式：QQ 群 543144599", 11, Theme.FAINT, false);
        contact.setPadding(0, Theme.dp(this, 14), 0, 0);
        card.addView(contact);

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-1, -2);
        lp.gravity = Gravity.CENTER;
        lp.leftMargin = Theme.dp(this, 22);
        lp.rightMargin = Theme.dp(this, 22);
        overlay.addView(card, lp);
        return overlay;
    }

    private void roundOutline(View v, float radiusDp) {
        final float r = Theme.dp(this, radiusDp);
        v.setClipToOutline(true);
        v.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override
            public void getOutline(View view, android.graphics.Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), r);
            }
        });
    }

    // ------------------------------------------------------------ pages

    private void onPageChanged(int index) {
        if (dots != null) dots.setCurrent(index);
        headerTitle.setText(TITLES[index]);
        headerTitle.setAlpha(0.8f);
        headerTitle.animate().alpha(1f).setDuration(200).start();
        headerTitle.postDelayed(() -> headerTitle.setAlpha(1f), 260);
        View page = pages[index];
        page.setAlpha(0.82f);
        page.setTranslationY(Theme.dp(this, 10));
        page.animate().alpha(1f).translationY(0f).setDuration(240).start();
    }

    // ------------------------------------------------------------ data

    private void applyState(JSONObject o) {
        lastState = o;
        try {
            applyStateInner(o);
        } catch (Throwable error) {
            Crash.handle(this, error);
        }
    }

    private void applyStateInner(JSONObject o) {
        JSONObject agent = o.optJSONObject("agent");
        if (agent != null) {
            agentState = agent.optString("state", "idle");
            orb.setState(agentState);
            sessionTitle.setText(agent.optString("title", "没有进行中的会话"));
            sessionDetail.setText(agent.optString("detail", ""));
            long elapsed = agent.optLong("elapsed", 0);
            if (elapsed > 0) {
                elapsedChip.setVisibility(View.VISIBLE);
                elapsedChip.setText("已进行 " + Theme.mmss(elapsed * 1000));
            } else {
                elapsedChip.setVisibility(View.GONE);
            }
            JSONArray sessions = agent.optJSONArray("sessions");
            String sig = signature(sessions);
            if (!sig.equals(agentSig)) {
                agentSig = sig;
                rebuildSessions(sessions);
            }
        }

        JSONObject m = o.optJSONObject("metrics");
        if (m != null) {
            cpuVal.setText(Math.round(m.optDouble("cpu", 0)) + "%");
            memVal.setText(Math.round(m.optDouble("mem", 0)) + "%");
            diskVal.setText(Math.round(m.optDouble("disk", 0)) + "%");
            double temp = m.optDouble("cpuTemp", Double.NaN);
            tempVal.setText(Double.isNaN(temp) ? "—" : Math.round(temp) + "°");
            swapVal.setText(String.format(Locale.US, "%.0f%%", m.optDouble("swap", 0)));
            rootVal.setText(Math.round(m.optDouble("rootDisk", 0)) + "%");
            netVal.setText("↓" + Theme.rate(m.optLong("netRx")) + " ↑" + Theme.rate(m.optLong("netTx")));
            if (gpuNote != null) gpuNote.setText(m.optString("gpuNote", ""));
            long now = SystemClock.elapsedRealtime();
            if (now - lastSparkAt > 900) {
                lastSparkAt = now;
                spark.push((float) m.optDouble("cpu", 0));
            }
        }

        JSONObject music = o.optJSONObject("music");
        if (music != null) {
            serverPaused = music.optBoolean("paused", true);
            long dur = music.optLong("durationMs", 0);
            int rev = music.optInt("rev", -1);
            String title = music.optString("title", "");
            String artists = joinArtists(music.optJSONArray("artists"));
            String album = music.optString("album", "");
            String musicError = music.optString("error", "");
            if (title.isEmpty()) {
                if (!musicError.isEmpty()) {
                    song.setText("音乐数据不可用");
                    artist.setText("检查 NAS 数据目录授权 / ACL");
                    lineNow.setText("请在应用设置中授权音乐数据目录");
                    lineNext.setText("或按 README 配置管理员 ACL");
                } else {
                    song.setText("还没检测到播放");
                    artist.setText("飞牛音乐");
                    lineNow.setText("等待播放");
                    lineNext.setText("");
                }
            } else {
                song.setText(title);
                artist.setText(artists.isEmpty() ? "飞牛音乐"
                        : artists + (album.isEmpty() ? "" : "  ·  " + album));
            }
            if (rev != musicRev) {
                musicRev = rev;
                durMs = dur;
                posBase = music.optLong("positionMs", 0);
                posAt = SystemClock.elapsedRealtime();
                frozenPos = posBase;
                pausedLocal = music.optBoolean("paused", true);
                cueIndex = -1;
                JSONArray c = music.optJSONArray("cues");
                while (cues.length() > 0) cues.remove(0);
                if (c != null) {
                    for (int i = 0; i < c.length(); i++) cues.put(c.optJSONArray(i));
                }
            } else if (dur > 0) {
                durMs = dur;
            }
            String cover = music.optString("cover", "");
            if (!cover.equals(coverGuid)) loadCover(cover);
            if (cover.equals(localAccentGuid) && !localAccentHex.isEmpty()) {
                applyAccent(localAccentHex, false);
            } else {
                applyAccent(music.optString("accent", "#7FD7FF"), false);
            }
            if (serverPaused && !phoneEngaged) {
                // 服务端报告暂停时直接对齐
                long remote = music.optLong("positionMs", frozenPos);
                if (Math.abs(remote - frozenPos) > 600) {
                    frozenPos = remote;
                    posBase = remote;
                }
                pausedLocal = true;
            }
            if (!phoneEngaged && !pausedLocal && dur > 0) {
                long now = SystemClock.elapsedRealtime();
                long local = posBase + (now - posAt);
                long remote = music.optLong("positionMs", local);
                if (Math.abs(local - remote) > 2600) {
                    posBase = remote;
                    posAt = now;
                }
            }
        }
        JSONObject balance = o.optJSONObject("balance");
        if (balance != null) updateBalance(balance);
        updatePauseChip();
    }

    private void updateBalance(JSONObject bal) {
        boolean ok = bal.optBoolean("ok");
        String currency = bal.optString("currency", "CNY");
        String sym = "CNY".equalsIgnoreCase(currency) ? "¥"
                : "USD".equalsIgnoreCase(currency) ? "$" : currency + " ";
        if (ok) {
            double total = bal.optDouble("total", 0);
            double granted = bal.optDouble("granted", 0);
            double topped = bal.optDouble("topped", 0);
            if (balanceTotal != null) {
                balanceTotal.setText(sym + String.format(Locale.US, "%.2f", total));
                balanceBreakdown.setText("赠送 " + sym + String.format(Locale.US, "%.2f", granted)
                        + "   ·   充值 " + sym + String.format(Locale.US, "%.2f", topped));
                balanceStatus.setText(bal.optBoolean("available") ? "可用" : "不可用");
                balanceStatus.setTextColor(bal.optBoolean("available") ? Theme.ACCENT : Theme.ERROR);
                long updated = bal.optLong("updated", 0);
                balanceUpdated.setText(updated > 0
                        ? "更新于 " + new SimpleDateFormat("HH:mm", Locale.CHINA).format(new Date(updated)) : "");
            }
            if (balanceMini != null) {
                balanceMini.setText("DeepSeek " + sym + String.format(Locale.US, "%.2f", total));
                balanceMini.setTextColor(Theme.SUB);
            }
        } else {
            if (balanceTotal != null) {
                balanceTotal.setText("—");
                balanceBreakdown.setText(bal.optString("error", "余额不可用"));
                balanceStatus.setText("不可用");
                balanceStatus.setTextColor(Theme.ERROR);
                balanceUpdated.setText("");
            }
            if (balanceMini != null) {
                balanceMini.setText("DeepSeek 余额 —");
                balanceMini.setTextColor(Theme.FAINT);
            }
        }
    }

    private String joinArtists(JSONArray arr) {
        if (arr == null) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < arr.length(); i++) {
            if (i > 0) sb.append(" / ");
            sb.append(arr.optString(i));
        }
        return sb.toString();
    }

    private String signature(JSONArray sessions) {
        StringBuilder sb = new StringBuilder();
        if (sessions != null) {
            for (int i = 0; i < sessions.length(); i++) {
                JSONObject it = sessions.optJSONObject(i);
                if (it != null) sb.append(it.optString("title")).append('|').append(it.optString("state"))
                        .append('|').append(it.optString("label")).append(';');
            }
        }
        return sb.toString();
    }

    private void rebuildSessions(JSONArray sessions) {
        int count = sessions == null ? 0 : sessions.length();
        if (wide) {
            if (sessionSummary != null) {
                if (count == 0) {
                    sessionSummary.setText("当前没有进行中的会话");
                } else {
                    JSONObject first = sessions.optJSONObject(0);
                    sessionSummary.setText(count + " 个会话 · "
                            + (first == null ? "" : first.optString("title", ""))
                            + (first == null ? "" : " · " + first.optString("label", "")));
                }
            }
            return;
        }
        sessionList.removeAllViews();
        sessionCount.setText(count == 0 ? "空闲" : count + " 个");
        if (count == 0) {
            TextView empty = label("当前没有进行中的会话", wide ? 10 : 12, Theme.FAINT, false);
            empty.setPadding(0, Theme.dp(this, wide ? 4 : 14), 0, Theme.dp(this, 4));
            sessionList.addView(empty);
            return;
        }
        int max = wide ? 1 : 4;
        for (int i = 0; i < Math.min(max, count); i++) {
            JSONObject it = sessions.optJSONObject(i);
            if (it == null) continue;
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, Theme.dp(this, wide ? 4 : 13), 0, Theme.dp(this, wide ? 4 : 13));
            View dot = new View(this);
            dot.setBackground(Theme.pill(this, Theme.stateColor(it.optString("state")), 3));
            int ds = Theme.dp(this, wide ? 5 : 6);
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(ds, ds);
            dlp.rightMargin = Theme.dp(this, wide ? 7 : 11);
            row.addView(dot, dlp);
            TextView title = label(it.optString("title", "未命名会话"), wide ? 10 : 12.5f, Theme.TEXT, false);
            title.setMaxLines(1);
            title.setEllipsize(android.text.TextUtils.TruncateAt.END);
            row.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));
            TextView state = label(it.optString("label", ""), wide ? 8.5f : 10, Theme.FAINT, true);
            row.addView(state);
            sessionList.addView(row);
            if (i < Math.min(max, count) - 1) {
                View line = new View(this);
                line.setBackgroundColor(Theme.HAIR);
                sessionList.addView(line, new LinearLayout.LayoutParams(-1, Math.max(1, Theme.dp(this, 0.7f))));
            }
        }
    }

    private void updatePauseChip() {
        boolean paused = pausedLocal || serverPaused;
        if (durMs <= 0) {
            pauseChip.setVisibility(View.GONE);
        } else {
            pauseChip.setVisibility(paused ? View.VISIBLE : View.GONE);
        }
    }

    // ------------------------------------------------------------ cover

    private void loadCover(final String guid) {
        coverGuid = guid;
        if (guid.isEmpty()) {
            localAccentGuid = "";
            localAccentHex = "";
            bgA.animate().alpha(0f).setDuration(400).start();
            bgB.animate().alpha(0f).setDuration(400).start();
            art.animate().alpha(0f).setDuration(250).start();
            if (artNote != null) artNote.setVisibility(View.VISIBLE);
            return;
        }
        if (!guid.equals(localAccentGuid)) {
            localAccentGuid = "";
            localAccentHex = "";
        }
        new Thread(() -> {
            Bitmap artBmp = fetchBitmap("/api/art?guid=" + guid);
            Bitmap blurBmp = fetchBitmap("/api/blur?guid=" + guid);
            final String localAccent = accentFromBitmap(artBmp);
            runOnUiThread(() -> {
                if (!guid.equals(coverGuid)) return;
                if (blurBmp != null) crossfadeBlur(blurBmp);
                if (artBmp != null) {
                    art.setBitmap(artBmp);
                    art.setAlpha(0f);
                    art.animate().alpha(1f).setDuration(420).start();
                    if (artNote != null) artNote.setVisibility(View.GONE);
                }
                if (!localAccent.isEmpty()) {
                    localAccentGuid = guid;
                    localAccentHex = localAccent;
                    applyAccent(localAccent, true);
                }
            });
        }).start();
    }

    private String accentFromBitmap(Bitmap src) {
        if (src == null) return "";
        try {
            Bitmap small = Bitmap.createScaledBitmap(src, 24, 24, true);
            int w = small.getWidth(), h = small.getHeight();
            int[] pixels = new int[w * h];
            small.getPixels(pixels, 0, w, 0, 0, w, h);
            long rr = 0, gg = 0, bb = 0;
            int n = 0;
            for (int color : pixels) {
                if (Color.alpha(color) < 128) continue;
                rr += Color.red(color);
                gg += Color.green(color);
                bb += Color.blue(color);
                n++;
            }
            if (n == 0) return "";
            int r = (int) (rr / n), g = (int) (gg / n), b = (int) (bb / n);
            int mx = Math.max(r, Math.max(g, b));
            if (mx > 0 && mx < 96) {
                double k = 150.0 / mx;
                r = Math.min(255, (int) (r * k));
                g = Math.min(255, (int) (g * k));
                b = Math.min(255, (int) (b * k));
            }
            return String.format(Locale.US, "#%02X%02X%02X", r, g, b);
        } catch (Throwable ignored) {
            return "";
        }
    }

    private void crossfadeBlur(Bitmap bmp) {
        ImageView in = bgFront ? bgA : bgB;
        ImageView out = bgFront ? bgB : bgA;
        in.setImageBitmap(bmp);
        in.setAlpha(0f);
        in.animate().alpha(0.82f).setDuration(700).start();
        out.animate().alpha(0f).setDuration(700).start();
        bgFront = !bgFront;
    }

    private Bitmap fetchBitmap(String path) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(server + path).openConnection();
            c.setConnectTimeout(6000);
            c.setReadTimeout(9000);
            c.setRequestProperty("Authorization", "Bearer " + token);
            if (c.getResponseCode() != 200) return null;
            return BitmapFactory.decodeStream(c.getInputStream());
        } catch (Exception e) {
            return null;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    // ------------------------------------------------------------ accent

    private void applyAccent(String hex, boolean force) {
        accentHex = hex;
        int c = Theme.ensureAccent(Theme.parseHex(hex, 0xFF7FD7FF));
        if (!force && c == Theme.ACCENT) return;
        Theme.ACCENT = c;
        backdrop.invalidate();
        orb.setAccent(c);
        spark.setAccent(c);
        timer.setAccent(c);
        if (dots != null) dots.setAccent(c);
        progress.setAccent(c);
        dotAccent.setBackground(Theme.pill(this, c, 3));
        brandText.setTextColor(c);
        if (clockView != null) clockView.setAccent(c);
        if (artNote != null) artNote.setTextColor(Theme.alpha(c, 0.65f));
        focusBtn.setBackground(Theme.pill(this, c, wide ? 16 : 26));
        focusBtn.setTextColor(Theme.onAccent(c));
        updatePauseChip();
    }

    // ------------------------------------------------------------ loop

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            long now = SystemClock.elapsedRealtime();
            float dt = lastTick == 0 ? 0.016f : Math.min(0.08f, (now - lastTick) / 1000f);
            lastTick = now;
            if (orb != null) orb.advance(dt);

            boolean phoneMusic = audioFollow && audioManager != null && audioManager.isMusicActive();
            if (phoneMusic) phoneEngaged = true;
            boolean paused;
            if (serverPaused) {
                paused = true;
            } else if (phoneEngaged) {
                paused = !phoneMusic;
            } else {
                paused = false;
            }
            if (paused && !pausedLocal) {
                frozenPos = posBase + (now - posAt);
            } else if (!paused && pausedLocal) {
                posBase = frozenPos;
                posAt = now;
            }
            pausedLocal = paused;
            long pos = pausedLocal ? frozenPos : posBase + (now - posAt);
            if (durMs > 0) pos = Math.min(pos, durMs);
            paintLyrics(pos, now);

            if (focusRunning) {
                long left = focusEndAt - now;
                if (left <= 0) {
                    focusRunning = false;
                    focusLeft = 0;
                    focusBtn.setText("开始专注");
                    beep();
                } else {
                    focusLeft = left;
                }
                paintFocus();
            }
            ui.postDelayed(this, 33);
        }
    };

    private void paintLyrics(long pos, long now) {
        if (cues.length() == 0) {
            if (!"等待播放".contentEquals(lineNow.getText())) {
                lineNow.setText("等待播放");
                lineNext.setText("");
            }
            progress.set(0);
            if (now - lastPosPaint > 300) {
                lastPosPaint = now;
                posText.setText("00:00");
                durText.setText(Theme.mmss(durMs));
            }
            return;
        }
        int idx = -1;
        for (int i = 0; i < cues.length(); i++) {
            JSONArray cue = cues.optJSONArray(i);
            if (cue != null && cue.optLong(0) <= pos) idx = i;
            else break;
        }
        if (idx != cueIndex) {
            cueIndex = idx;
            String text = idx >= 0 ? cues.optJSONArray(idx).optString(1) : "";
            String next = idx + 1 < cues.length() ? cues.optJSONArray(idx + 1).optString(1) : "";
            lineNow.setText(text);
            lineNext.setText(next);
            lineNow.setAlpha(0.86f);
            lineNow.setTranslationY(Theme.dp(this, wide ? 3 : 6));
            lineNow.animate().alpha(1f).translationY(0f).setDuration(280).start();
        }
        progress.set(durMs > 0 ? (float) pos / durMs : 0f);
        if (now - lastPosPaint > 240) {
            lastPosPaint = now;
            posText.setText(Theme.mmss(pos));
            durText.setText(Theme.mmss(durMs));
            updatePauseChip();
        }
        if (lyricHint != null) {
            lyricHint.setText(pausedLocal ? "已暂停 · 歌词停在这一句"
                    : wide ? "" : "左右滑动，去看设备状态");
        }
    }

    private final Runnable clockTick = new Runnable() {
        @Override
        public void run() {
            Date d = new Date();
            SimpleDateFormat tf = new SimpleDateFormat("HH:mm", Locale.CHINA);
            SimpleDateFormat sf = new SimpleDateFormat("ss", Locale.CHINA);
            SimpleDateFormat df = new SimpleDateFormat("M月d日 EEEE", Locale.CHINA);
            String time = tf.format(d);
            headerClock.setText(time);
            clockView.setTime(time, sf.format(d));
            bigDate.setText(df.format(d));
            ui.postDelayed(this, 1000);
        }
    };

    private void paintFocus() {
        float done = focusTotal > 0 ? (float) (focusTotal - focusLeft) / focusTotal : 0;
        timer.set(done, Theme.mmss(focusLeft), "专注模式", focusRunning);
    }

    private void toggleFocus() {
        if (focusRunning) {
            focusRunning = false;
            focusBtn.setText("继续");
            paintFocus();
            return;
        }
        if (focusLeft <= 0) focusLeft = focusTotal;
        focusEndAt = SystemClock.elapsedRealtime() + focusLeft;
        focusRunning = true;
        focusBtn.setText("暂停");
        paintFocus();
    }

    private void beep() {
        try {
            if (tone == null) tone = new ToneGenerator(AudioManager.STREAM_ALARM, 80);
            tone.startTone(ToneGenerator.TONE_PROP_BEEP2, 700);
        } catch (Exception ignored) {
        }
    }

    // ------------------------------------------------------------ network

    private void startStream() {
        stopped = true;
        final int seq = ++streamSeq;
        ui.postDelayed(() -> {
            stopped = false;
            Api.stream(server, token, new Api.StateCallback() {
                @Override
                public void onState(JSONObject state) {
                    applyState(state);
                }

                @Override
                public void onAuthLost() {
                    token = "";
                    sp.edit().remove("token").apply();
                    pairOverlay.setVisibility(View.VISIBLE);
                }

                @Override
                public void onConnection(boolean ok) {
                    connDot.setTextColor(ok ? Theme.DONE : Theme.ERROR);
                }
            }, () -> stopped || seq != streamSeq);
        }, 100);
    }

    private void doPair() {
        final String s = pairServer.getText().toString().trim().replaceAll("/+$", "");
        final String code = pairCode.getText().toString().trim();
        if (!s.startsWith("http")) {
            pairMsg.setText("服务器地址要以 http:// 开头");
            return;
        }
        pairMsg.setText("正在配对…");
        Api.pair(s, code, (ok, t, error) -> {
            if (!ok) {
                pairMsg.setText(error == null ? "配对失败" : error);
                return;
            }
            server = s;
            token = t;
            sp.edit().putString("server", s).putString("token", t).apply();
            pairOverlay.setVisibility(View.GONE);
            startStream();
        });
    }

    private void openSettings() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Theme.dp(this, 18), Theme.dp(this, 10), Theme.dp(this, 18), 0);
        EditText e = new EditText(this);
        e.setText(server);
        e.setTextSize(13);
        e.setSingleLine(true);
        box.addView(e);
        TextView contact = label("作者联系方式：QQ 群 543144599", 12, Theme.SUB, false);
        contact.setPadding(0, Theme.dp(this, 12), 0, 0);
        box.addView(contact);
        new AlertDialog.Builder(this)
                .setTitle("服务器")
                .setView(box)
                .setPositiveButton("保存", (d, w) -> {
                    server = e.getText().toString().trim().replaceAll("/+$", "");
                    token = "";
                    sp.edit().putString("server", server).remove("token").apply();
                    pairServer.setText(server);
                    pairOverlay.setVisibility(View.VISIBLE);
                    stopped = true;
                })
                .setNeutralButton("重新连接", (d, w) -> startStream())
                .setNegativeButton("取消", null)
                .show();
    }

    @Override
    protected void onResume() {
        super.onResume();
        hideBars();
        lastTick = 0;
        ui.removeCallbacks(tick);
        ui.post(tick);
        ui.removeCallbacks(clockTick);
        ui.post(clockTick);
        if (token != null && !token.isEmpty()) startStream();
    }

    @Override
    protected void onPause() {
        super.onPause();
        stopped = true;
        ui.removeCallbacks(tick);
        ui.removeCallbacks(clockTick);
    }

    // ------------------------------------------------------------ painting helpers

    private static class Backdrop extends View {
        private final Paint p = new Paint();

        Backdrop(Context c) {
            super(c);
        }

        @Override
        protected void onDraw(Canvas c) {
            c.drawColor(Color.BLACK);
            float w = getWidth(), h = getHeight();
            p.setShader(new RadialGradient(w * 0.5f, -h * 0.06f, w * 1.15f,
                    new int[]{Theme.alpha(Theme.ACCENT, 0.16f), 0x00000000},
                    null, Shader.TileMode.CLAMP));
            c.drawRect(0, 0, w, h, p);
            p.setShader(new RadialGradient(w * 0.12f, h * 1.02f, w * 0.9f,
                    new int[]{Theme.alpha(Theme.ACCENT, 0.08f), 0x00000000},
                    null, Shader.TileMode.CLAMP));
            c.drawRect(0, 0, w, h, p);
            p.setShader(null);
        }
    }

    private static class Scrim extends View {
        private final Paint p = new Paint();

        Scrim(Context c) {
            super(c);
        }

        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight();
            p.setShader(new LinearGradient(0, 0, 0, h, new int[]{
                    0xBE000000, 0x33000000, 0x88000000, 0xEB000000, 0xFF000000},
                    new float[]{0f, 0.24f, 0.55f, 0.8f, 1f}, Shader.TileMode.CLAMP));
            c.drawRect(0, 0, w, h, p);
            p.setShader(new RadialGradient(w * 0.5f, h * 0.34f, w * 0.95f,
                    new int[]{Theme.alpha(Theme.ACCENT, 0.22f), 0x00000000},
                    null, Shader.TileMode.CLAMP));
            c.drawRect(0, 0, w, h, p);
            p.setShader(new RadialGradient(w * 0.5f, h * 0.42f, Math.max(w, h) * 0.78f,
                    new int[]{0x00000000, 0x00000000, 0xA6000000},
                    new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
            c.drawRect(0, 0, w, h, p);
            p.setShader(null);
        }
    }
}
