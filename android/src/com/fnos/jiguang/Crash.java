package com.fnos.jiguang;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import java.io.File;
import java.io.FileWriter;
import java.io.OutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** 崩溃时把堆栈写到本地并回传到副屏服务。 */
public final class Crash {
    private static final String TAG = "Jiguang";

    private Crash() {
    }

    public static void install(final Context ctx) {
        final Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, error) -> {
            try {
                handle(ctx, error);
            } catch (Throwable ignored) {
            }
            if (prev != null) prev.uncaughtException(thread, error);
        });
    }

    public static String describe(Context ctx, Throwable error) {
        StringWriter sw = new StringWriter();
        PrintWriter pw = new PrintWriter(sw);
        pw.println("time=" + new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA).format(new Date()));
        pw.println("device=" + android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL
                + " sdk=" + android.os.Build.VERSION.SDK_INT);
        try {
            pw.println("version=" + ctx.getPackageManager()
                    .getPackageInfo(ctx.getPackageName(), 0).versionName);
        } catch (Throwable ignored) {
        }
        error.printStackTrace(pw);
        pw.flush();
        return sw.toString();
    }

    public static void handle(Context ctx, Throwable error) {
        String text = describe(ctx, error);
        Log.e(TAG, text);
        try {
            File f = new File(ctx.getFilesDir(), "crash.txt");
            FileWriter w = new FileWriter(f, false);
            w.write(text);
            w.close();
        } catch (Throwable ignored) {
        }
        send(ctx, text);
    }

    public static void note(Context ctx, String message) {
        send(ctx, "[note] " + message + " sdk=" + android.os.Build.VERSION.SDK_INT
                + " " + android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL);
    }

    public static void send(final Context ctx, final String body) {
        new Thread(() -> {
            SharedPreferences sp = ctx.getSharedPreferences("jiguang", Context.MODE_PRIVATE);
            String server = sp.getString("server", "http://192.168.0.8:8791");
            HttpURLConnection c = null;
            try {
                c = (HttpURLConnection) new URL(server + "/api/crash").openConnection();
                c.setConnectTimeout(3000);
                c.setReadTimeout(3000);
                c.setRequestMethod("POST");
                c.setDoOutput(true);
                byte[] data = body.getBytes(StandardCharsets.UTF_8);
                c.setRequestProperty("Content-Type", "text/plain; charset=utf-8");
                c.setFixedLengthStreamingMode(data.length);
                OutputStream out = c.getOutputStream();
                out.write(data);
                out.close();
                c.getResponseCode();
            } catch (Throwable ignored) {
            } finally {
                if (c != null) c.disconnect();
            }
        }).start();
    }
}
