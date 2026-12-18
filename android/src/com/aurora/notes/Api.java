package com.aurora.notes;

import android.os.Handler;
import android.os.Looper;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/** 配对与长连接（SSE）。 */
public final class Api {
    public interface PairCallback {
        void onResult(boolean ok, String token, String error);
    }

    public interface StateCallback {
        void onState(JSONObject state);

        void onAuthLost();

        void onConnection(boolean ok);
    }

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private Api() {
    }

    public static void pair(String server, String code, PairCallback cb) {
        new Thread(() -> {
            String error = null;
            String token = null;
            try {
                HttpURLConnection c = open(server + "/api/pair", "POST");
                byte[] body = ("{\"code\":\"" + code + "\"}").getBytes(StandardCharsets.UTF_8);
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type", "application/json");
                c.setFixedLengthStreamingMode(body.length);
                OutputStream out = c.getOutputStream();
                out.write(body);
                out.close();
                int code100 = c.getResponseCode();
                StringBuilder sb = new StringBuilder();
                BufferedReader r = new BufferedReader(new InputStreamReader(
                        code100 >= 400 ? c.getErrorStream() : c.getInputStream(), StandardCharsets.UTF_8));
                String line;
                while ((line = r.readLine()) != null) sb.append(line);
                r.close();
                JSONObject o = new JSONObject(sb.toString());
                if (o.optBoolean("ok")) token = o.optString("token", null);
                else error = o.optString("error", "配对失败");
                c.disconnect();
            } catch (Exception e) {
                error = e.getClass().getSimpleName();
            }
            final String t = token, err = error;
            MAIN.post(() -> cb.onResult(t != null, t, err));
        }).start();
    }

    public static void stream(String server, String token, StateCallback cb, Stoppable stop) {
        new Thread(() -> {
            boolean first = true;
            while (!stop.stopped()) {
                HttpURLConnection c = null;
                try {
                    c = open(server + "/api/stream", "GET");
                    c.setRequestProperty("Authorization", "Bearer " + token);
                    c.setReadTimeout(20000);
                    int code = c.getResponseCode();
                    if (code == 401) {
                        MAIN.post(cb::onAuthLost);
                        return;
                    }
                    if (code != 200) throw new IllegalStateException("HTTP " + code);
                    MAIN.post(() -> cb.onConnection(true));
                    first = false;
                    BufferedReader r = new BufferedReader(new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8));
                    String line;
                    StringBuilder data = new StringBuilder();
                    while (!stop.stopped() && (line = r.readLine()) != null) {
                        if (line.isEmpty()) {
                            if (data.length() > 6) {
                                try {
                                    JSONObject o = new JSONObject(data.substring(6));
                                    MAIN.post(() -> cb.onState(o));
                                } catch (Exception ignored) {
                                }
                            }
                            data.setLength(0);
                        } else if (line.startsWith("data: ")) {
                            data.setLength(0);
                            data.append(line);
                        }
                    }
                } catch (Exception e) {
                    MAIN.post(() -> cb.onConnection(false));
                } finally {
                    if (c != null) c.disconnect();
                }
                if (stop.stopped()) return;
                try {
                    Thread.sleep(1200);
                } catch (InterruptedException ignored) {
                    return;
                }
            }
        }).start();
    }

    private static HttpURLConnection open(String url, String method) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setRequestMethod(method);
        c.setConnectTimeout(5000);
        c.setInstanceFollowRedirects(true);
        c.setRequestProperty("Accept", "application/json, text/event-stream");
        c.setRequestProperty("Cache-Control", "no-store");
        return c;
    }

    public interface Stoppable {
        boolean stopped();
    }
}
