package com.gzsl.flymewework;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.os.Process;
import android.text.TextUtils;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Shared configuration + diagnostic log store for the LSPosed module.
 * SystemUITools (injected by LSPosed) reads the allow-list and appends log
 * batches; MainActivity reads/writes the same data in-process.
 */
public class ConfigProvider extends ContentProvider {
    public static final String AUTHORITY = "com.gzsl.flymewework.config";
    public static final Uri URI = Uri.parse("content://" + AUTHORITY);
    public static final String DEFAULT_ALLOWED = "com.tencent.wework";

    private static final String PREFS = "config";
    private static final String KEY_ALLOWED = "allowed_packages";
    private static final String LOG_FILE = "danmaku.log";
    private static final long MAX_LOG_BYTES = 200_000L;
    private static final long KEEP_LOG_BYTES = 100_000L;

    private final Object logLock = new Object();

    @Override
    public boolean onCreate() {
        return true;
    }

    private SharedPreferences prefs() {
        return getContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static Set<String> readAllowed(Context context) {
        Set<String> stored = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getStringSet(KEY_ALLOWED, null);
        if (stored == null) {
            Set<String> defaults = new LinkedHashSet<>();
            defaults.add(DEFAULT_ALLOWED);
            return defaults;
        }
        return new LinkedHashSet<>(stored);
    }

    private boolean isTrustedCaller() {
        int uid = Binder.getCallingUid();
        if (uid == Process.myUid()) {
            return true;
        }
        String[] pkgs = getContext().getPackageManager().getPackagesForUid(uid);
        if (pkgs == null) {
            return false;
        }
        for (String p : pkgs) {
            if ("com.flyme.systemuitools".equals(p)
                    || "com.gzsl.flymewework".equals(p)
                    || "com.android.shell".equals(p)
                    || "android".equals(p)) {
                return true;
            }
        }
        return false;
    }

    @Override
    public Bundle call(String method, String arg, Bundle extras) {
        if (!isTrustedCaller()) {
            return null;
        }
        if ("get_config".equals(method)) {
            Bundle out = new Bundle();
            Set<String> allowed = readAllowed(getContext());
            out.putStringArray("packages", allowed.toArray(new String[0]));
            return out;
        }
        if ("save_config".equals(method)) {
            Bundle out = new Bundle();
            Set<String> set = new LinkedHashSet<>();
            if (extras != null) {
                String[] pkgs = extras.getStringArray("packages");
                if (pkgs != null) {
                    for (String p : pkgs) {
                        if (p != null && !p.trim().isEmpty()) {
                            set.add(p.trim());
                        }
                    }
                }
            }
            prefs().edit().putStringSet(KEY_ALLOWED, set).commit();
            out.putInt("count", set.size());
            return out;
        }
        if ("append_log_batch".equals(method)) {
            String lines = extras == null ? null : extras.getString("lines");
            if (!TextUtils.isEmpty(lines)) {
                appendLogs(lines);
            }
            return null;
        }
        if ("get_logs".equals(method)) {
            Bundle out = new Bundle();
            out.putString("logs", readLogs());
            return out;
        }
        if ("clear_logs".equals(method)) {
            clearLogs();
            return null;
        }
        return null;
    }

    private File logFile() {
        return new File(getContext().getFilesDir(), LOG_FILE);
    }

    private void appendLogs(String lines) {
        synchronized (logLock) {
            File f = logFile();
            try (FileOutputStream fos = new FileOutputStream(f, true)) {
                fos.write(lines.getBytes(StandardCharsets.UTF_8));
                if (!lines.endsWith("\n")) {
                    fos.write('\n');
                }
            } catch (Throwable ignored) {
            }
            if (f.length() > MAX_LOG_BYTES) {
                trimLogs(f);
            }
        }
    }

    private void trimLogs(File f) {
        try {
            byte[] all = readBytes(f);
            int start = Math.max(0, all.length - (int) KEEP_LOG_BYTES);
            while (start < all.length && all[start] != '\n') {
                start++;
            }
            if (start < all.length) {
                start++;
            }
            byte[] kept = Arrays.copyOfRange(all, Math.min(start, all.length), all.length);
            try (FileOutputStream fos = new FileOutputStream(f, false)) {
                fos.write(kept);
            }
        } catch (Throwable ignored) {
        }
    }

    private byte[] readBytes(File f) throws IOException {
        try (FileInputStream fis = new FileInputStream(f);
             ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = fis.read(buf)) > 0) {
                bos.write(buf, 0, n);
            }
            return bos.toByteArray();
        }
    }

    private String readLogs() {
        synchronized (logLock) {
            File f = logFile();
            if (!f.exists()) {
                return "";
            }
            try {
                return new String(readBytes(f), StandardCharsets.UTF_8);
            } catch (Throwable t) {
                return "";
            }
        }
    }

    private void clearLogs() {
        synchronized (logLock) {
            File f = logFile();
            if (f.exists()) {
                f.delete();
            }
        }
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
        return null;
    }

    @Override
    public String getType(Uri uri) {
        return null;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        return null;
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        return 0;
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        return 0;
    }
}
