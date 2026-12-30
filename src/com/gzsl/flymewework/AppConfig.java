package com.gzsl.flymewework;

import android.content.ContentResolver;
import android.content.Context;
import android.net.Uri;
import android.os.Bundle;
import android.os.SystemClock;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/** Reads the user allow-list from ConfigProvider with a short cache. */
final class AppConfig {
    static final String WECOM_PACKAGE = "com.tencent.wework";

    private static final Set<String> NATIVE_SUPPORTED = new HashSet<>(Arrays.asList(
            "com.tencent.mm",
            "com.tencent.mobileqq",
            "com.tencent.tim",
            "com.android.server.telecom"));

    private static final Object LOCK = new Object();
    private static volatile Context context;
    private static volatile Set<String> extraAllowed = new HashSet<>(Collections.singletonList(WECOM_PACKAGE));
    private static volatile long lastLoadMs = 0L;
    private static volatile boolean loaded = false;

    private AppConfig() {
    }

    static void setContext(Context c) {
        if (c == null) {
            return;
        }
        Context app = c.getApplicationContext();
        context = app != null ? app : c;
    }

    static Context getContext() {
        return context;
    }

    static boolean isNativeSupported(String pkg) {
        return pkg != null && NATIVE_SUPPORTED.contains(pkg);
    }

    static boolean isWatched(String pkg) {
        return isNativeSupported(pkg) || isAllowed(pkg);
    }

    static boolean isAllowed(String pkg) {
        if (pkg == null) {
            return false;
        }
        long now = SystemClock.elapsedRealtime();
        if (!loaded || now - lastLoadMs > 1500L) {
            refresh(now);
        }
        return extraAllowed.contains(pkg);
    }

    private static void refresh(long now) {
        synchronized (LOCK) {
            long t = SystemClock.elapsedRealtime();
            if (loaded && t - lastLoadMs < 1500L) {
                return;
            }
            lastLoadMs = t;
            Context c = context;
            if (c == null) {
                return;
            }
            try {
                ContentResolver resolver = c.getContentResolver();
                Bundle b = resolver.call(Uri.parse("content://com.gzsl.flymewework.config"),
                        "get_config", null, null);
                if (b != null) {
                    String[] pkgs = b.getStringArray("packages");
                    Set<String> next = new HashSet<>();
                    if (pkgs != null) {
                        Collections.addAll(next, pkgs);
                    }
                    extraAllowed = next;
                    loaded = true;
                }
            } catch (Throwable ignored) {
                // Keep last known configuration; retry after the cache window.
            }
        }
    }
}
