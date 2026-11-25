package com.serafico.orchestrator;

import android.app.Application;

public final class SeraficoApplication extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        RootChecker.configure();
    }
}
