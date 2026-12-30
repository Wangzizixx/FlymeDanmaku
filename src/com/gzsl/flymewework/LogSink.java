package com.gzsl.flymewework;

import android.content.Context;
import android.os.Bundle;

import de.robv.android.xposed.XposedBridge;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/** Queues diagnostic lines and flushes them to ConfigProvider from a background thread. */
final class LogSink {
    private static final String TAG = "[FlymeDanmaku] ";
    private static final BlockingQueue<String> QUEUE = new LinkedBlockingQueue<>();
    private static final SimpleDateFormat FORMAT =
            new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US);
    private static final ScheduledExecutorService EXECUTOR =
            Executors.newSingleThreadScheduledExecutor(runnable -> {
                Thread thread = new Thread(runnable, "FlymeDanmakuLogger");
                thread.setDaemon(true);
                return thread;
            });
    private static boolean scheduled = false;

    private LogSink() {
    }

    static void record(String event) {
        String line;
        synchronized (FORMAT) {
            line = FORMAT.format(new Date()) + " " + event;
        }
        try {
            XposedBridge.log(TAG + event);
        } catch (Throwable ignored) {
        }
        QUEUE.offer(line);
        ensureScheduled();
    }

    private static synchronized void ensureScheduled() {
        if (scheduled) {
            return;
        }
        scheduled = true;
        try {
            EXECUTOR.scheduleWithFixedDelay(LogSink::flush, 400L, 400L, TimeUnit.MILLISECONDS);
        } catch (Throwable ignored) {
        }
    }

    private static void flush() {
        if (QUEUE.isEmpty()) {
            return;
        }
        Context context = AppConfig.getContext();
        if (context == null) {
            return;
        }
        StringBuilder sb = new StringBuilder();
        String item;
        int count = 0;
        while (count < 200 && (item = QUEUE.poll()) != null) {
            sb.append(item).append('\n');
            count++;
        }
        if (sb.length() == 0) {
            return;
        }
        try {
            Bundle bundle = new Bundle();
            bundle.putString("lines", sb.toString());
            context.getContentResolver().call(
                    android.net.Uri.parse("content://com.gzsl.flymewework.config"),
                    "append_log_batch", null, bundle);
        } catch (Throwable ignored) {
        }
    }
}
