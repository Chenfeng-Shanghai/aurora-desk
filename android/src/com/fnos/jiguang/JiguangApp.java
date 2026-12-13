package com.fnos.jiguang;

import android.app.Application;

public class JiguangApp extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        Crash.install(this);
    }
}
