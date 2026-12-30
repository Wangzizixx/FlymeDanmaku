package com.gzsl.flymewework;

import android.app.Notification;
import android.content.Context;
import android.os.Bundle;
import android.os.SystemClock;
import android.service.notification.StatusBarNotification;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * Flyme 12.6 (MEIZU 20) native game danmaku extension.
 *
 * - A0.b#b(String): Flyme's hard-coded notification whitelist. Native apps are
 *   left untouched; packages configured in the module UI are allowed here.
 * - GMPanelBarrageLayout#i(StatusBarNotification): custom apps (not Flyme's
 *   built-in ones) get group-summary filtering, WeCom ONGOING_EVENT
 *   placeholder filtering and a 300 ms identical-content fallback dedupe.
 * - GameNotificationView#setupView: records whether title/text existed so
 *   blank danmaku can be diagnosed.
 */
public final class HookEntry implements IXposedHookLoadPackage {
    private static final String TARGET_PACKAGE = "com.flyme.systemuitools";
    private static final String WHITELIST_CLASS = "A0.b";
    private static final String BARRAGE_CLASS = "com.flyme.systemuitools.gameassiant.gamemode.layout.GMPanelBarrageLayout";
    private static final String RENDER_CLASS = "com.flyme.systemuitools.gameassiant.gameheadsup.GameNotificationView";
    private static final long DUPLICATE_WINDOW_MS = 300L;
    private static final Object DEDUPE_LOCK = new Object();
    private static String lastFingerprint = "";
    private static long lastFingerprintMs = 0L;

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) {
        if (lpparam == null || !TARGET_PACKAGE.equals(lpparam.packageName)) {
            return;
        }

        try {
            Class<?> whitelistClass = XposedHelpers.findClass(WHITELIST_CLASS, lpparam.classLoader);
            try {
                XposedHelpers.findAndHookMethod(whitelistClass, "a", Context.class, new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (param.args != null && param.args.length == 1 && param.args[0] instanceof Context) {
                            AppConfig.setContext((Context) param.args[0]);
                        }
                    }
                });
            } catch (Throwable t) {
                LogSink.record("HOOK context capture failed: " + t);
            }
            XposedHelpers.findAndHookMethod(whitelistClass, "b", String.class, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (param.args == null || param.args.length != 1 || !(param.args[0] instanceof String)) {
                        return;
                    }
                    String pkg = (String) param.args[0];
                    if (AppConfig.isNativeSupported(pkg)) {
                        return;
                    }
                    if (AppConfig.isAllowed(pkg)) {
                        param.setResult(Boolean.TRUE);
                        LogSink.record("FILTER allow pkg=" + pkg);
                    }
                }
            });
            LogSink.record("HOOK installed filter hook");
        } catch (Throwable t) {
            LogSink.record("HOOK filter install failed: " + t);
        }

        try {
            Class<?> barrageClass = XposedHelpers.findClass(BARRAGE_CLASS, lpparam.classLoader);
            XposedHelpers.findAndHookMethod(barrageClass, "i", StatusBarNotification.class, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (param.args == null || param.args.length == 0 || !(param.args[0] instanceof StatusBarNotification)) {
                        return;
                    }
                    StatusBarNotification sbn = (StatusBarNotification) param.args[0];
                    if (sbn == null) {
                        return;
                    }
                    String pkg = sbn.getPackageName();
                    if (!AppConfig.isWatched(pkg)) {
                        return;
                    }
                    Notification notification = sbn.getNotification();
                    int flags = notification == null ? 0 : notification.flags;
                    String fingerprint = fingerprint(sbn);
                    String meta = "pkg=" + pkg + " key=" + sbn.getKey()
                            + " flags=0x" + Integer.toHexString(flags)
                            + " hash=" + Integer.toHexString(fingerprint.hashCode());
                    if (AppConfig.isNativeSupported(pkg)) {
                        LogSink.record("BARRAGE native_pass " + meta);
                        return;
                    }
                    if ((flags & Notification.FLAG_GROUP_SUMMARY) != 0) {
                        param.setResult(null);
                        LogSink.record("BARRAGE skip group_summary " + meta);
                        return;
                    }
                    if (AppConfig.WECOM_PACKAGE.equals(pkg)
                            && (flags & Notification.FLAG_ONGOING_EVENT) != 0) {
                        param.setResult(null);
                        LogSink.record("BARRAGE skip ongoing_placeholder " + meta);
                        return;
                    }
                    long now = SystemClock.elapsedRealtime();
                    synchronized (DEDUPE_LOCK) {
                        if (fingerprint.equals(lastFingerprint)
                                && (now - lastFingerprintMs) < DUPLICATE_WINDOW_MS) {
                            param.setResult(null);
                            LogSink.record("BARRAGE skip duplicate " + meta);
                            return;
                        }
                        lastFingerprint = fingerprint;
                        lastFingerprintMs = now;
                    }
                    LogSink.record("BARRAGE queue " + meta);
                }
            });
            LogSink.record("HOOK installed barrage hook");
        } catch (Throwable t) {
            LogSink.record("HOOK barrage install failed: " + t);
        }

        try {
            Class<?> renderClass = XposedHelpers.findClass(RENDER_CLASS, lpparam.classLoader);
            XposedHelpers.findAndHookMethod(renderClass, "setupView", StatusBarNotification.class, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (param.args == null || param.args.length == 0 || !(param.args[0] instanceof StatusBarNotification)) {
                        return;
                    }
                    StatusBarNotification sbn = (StatusBarNotification) param.args[0];
                    if (sbn == null) {
                        return;
                    }
                    String pkg = sbn.getPackageName();
                    if (!AppConfig.isWatched(pkg)) {
                        return;
                    }
                    Notification notification = sbn.getNotification();
                    Bundle extras = notification == null ? null : notification.extras;
                    CharSequence title = extras == null ? null : extras.getCharSequence(Notification.EXTRA_TITLE);
                    CharSequence text = extras == null ? null : extras.getCharSequence(Notification.EXTRA_TEXT);
                    int flags = notification == null ? 0 : notification.flags;
                    String fingerprint = fingerprint(sbn);
                    LogSink.record("RENDER setup pkg=" + pkg
                            + " flags=0x" + Integer.toHexString(flags)
                            + " titleLen=" + (title == null ? -1 : title.length())
                            + " textLen=" + (text == null ? -1 : text.length())
                            + " hash=" + Integer.toHexString(fingerprint.hashCode())
                            + ((title == null || text == null) ? " MISSING_TITLE_OR_TEXT" : ""));
                }
            });
            LogSink.record("HOOK installed render hook");
        } catch (Throwable t) {
            LogSink.record("HOOK render install failed: " + t);
        }
    }

    private static String fingerprint(StatusBarNotification sbn) {
        Bundle extras = sbn.getNotification() == null ? null : sbn.getNotification().extras;
        String title = "";
        String text = "";
        if (extras != null) {
            CharSequence titleChars = extras.getCharSequence(Notification.EXTRA_TITLE);
            CharSequence textChars = extras.getCharSequence(Notification.EXTRA_TEXT);
            if (textChars == null) {
                textChars = extras.getCharSequence(Notification.EXTRA_BIG_TEXT);
            }
            if (textChars == null) {
                textChars = extras.getCharSequence(Notification.EXTRA_SUMMARY_TEXT);
            }
            title = titleChars == null ? "" : titleChars.toString().trim();
            text = textChars == null ? "" : textChars.toString().trim();
        }
        if (title.isEmpty() && text.isEmpty()) {
            return "key:" + sbn.getKey();
        }
        return title + "\u0000" + text;
    }
}
