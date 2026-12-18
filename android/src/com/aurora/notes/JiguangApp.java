package com.aurora.notes;

import android.app.Application;

public class JiguangApp extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        Crash.install(this);
    }
}
