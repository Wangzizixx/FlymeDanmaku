package com.gzsl.flymewework;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ContentValues;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.Collator;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public class MainActivity extends Activity {
    private static final int COLOR_TEXT = 0xFF222222;
    private static final int COLOR_SUB = 0xFF666666;

    private final Set<String> selected = new LinkedHashSet<>();
    private final List<AppEntry> apps = new ArrayList<>();
    private final List<AppEntry> visible = new ArrayList<>();
    private AppAdapter adapter;
    private EditText searchBox;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(20), dp(16), dp(12));
        root.setBackgroundColor(Color.WHITE);

        TextView title = new TextView(this);
        title.setText("Flyme 原生弹幕 · 应用白名单");
        title.setTextSize(22f);
        title.setTextColor(COLOR_TEXT);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(title);

        TextView desc = new TextView(this);
        desc.setText("系统原生已支持微信、QQ、TIM 和来电。勾选其他应用后，其通知会进入 Flyme 原生弹幕通道（默认已勾选企业微信）。");
        desc.setTextSize(13f);
        desc.setTextColor(COLOR_SUB);
        desc.setPadding(0, dp(8), 0, dp(10));
        root.addView(desc);

        searchBox = new EditText(this);
        searchBox.setHint("搜索应用名称或包名");
        searchBox.setSingleLine(true);
        root.addView(searchBox);
        searchBox.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) { applyFilter(); }
        });

        ListView list = new ListView(this);
        list.setDivider(new ColorDrawable(0xFFEEEEEE));
        list.setDividerHeight(1);
        adapter = new AppAdapter();
        list.setAdapter(adapter);
        root.addView(list, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout row1 = buttonRow();
        row1.addView(button("保存并应用", v -> saveConfig()));
        row1.addView(button("重新加载应用", v -> { loadSelected(); loadApps(); applyFilter(); }));
        root.addView(row1);

        LinearLayout row2 = buttonRow();
        row2.addView(button("查看日志", v -> showLogs()));
        row2.addView(button("导出日志", v -> exportLogs()));
        row2.addView(button("清空日志", v -> clearLogs()));
        root.addView(row2);

        setContentView(root);
        loadSelected();
        loadApps();
        applyFilter();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private LinearLayout buttonRow() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        return row;
    }

    private Button button(String text, View.OnClickListener listener) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(13f);
        b.setOnClickListener(listener);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.setMargins(dp(2), dp(2), dp(2), dp(2));
        b.setLayoutParams(lp);
        return b;
    }

    private void loadSelected() {
        selected.clear();
        boolean ok = false;
        try {
            Bundle b = getContentResolver().call(ConfigProvider.URI, "get_config", null, null);
            if (b != null) {
                ok = true;
                String[] pkgs = b.getStringArray("packages");
                if (pkgs != null) {
                    Collections.addAll(selected, pkgs);
                }
            }
        } catch (Throwable ignored) {
        }
        if (!ok) {
            selected.add(ConfigProvider.DEFAULT_ALLOWED);
        }
    }

    private void loadApps() {
        apps.clear();
        visible.clear();
        PackageManager pm = getPackageManager();
        Map<String, AppEntry> map = new LinkedHashMap<>();
        Intent intent = new Intent(Intent.ACTION_MAIN);
        intent.addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> resolveInfos = pm.queryIntentActivities(intent, 0);
        for (ResolveInfo ri : resolveInfos) {
            String pkg = ri.activityInfo.packageName;
            if (getPackageName().equals(pkg) || map.containsKey(pkg)) {
                continue;
            }
            CharSequence label = ri.loadLabel(pm);
            Drawable icon = ri.loadIcon(pm);
            map.put(pkg, new AppEntry(pkg, label == null ? pkg : label.toString(), icon));
        }
        addPackageIfMissing(map, ConfigProvider.DEFAULT_ALLOWED);
        for (String pkg : selected) {
            addPackageIfMissing(map, pkg);
        }
        apps.addAll(map.values());
        final Collator collator = Collator.getInstance(Locale.CHINA);
        Collections.sort(apps, (left, right) -> collator.compare(left.label, right.label));
    }

    private void addPackageIfMissing(Map<String, AppEntry> map, String pkg) {
        if (pkg == null || pkg.isEmpty() || map.containsKey(pkg)) {
            return;
        }
        PackageManager pm = getPackageManager();
        try {
            android.content.pm.ApplicationInfo info = pm.getApplicationInfo(pkg, 0);
            CharSequence label = info.loadLabel(pm);
            map.put(pkg, new AppEntry(pkg, label == null ? pkg : label.toString(), info.loadIcon(pm)));
        } catch (Throwable ignored) {
        }
    }

    private void applyFilter() {
        visible.clear();
        String query = searchBox == null ? "" : searchBox.getText().toString().trim().toLowerCase(Locale.ROOT);
        for (AppEntry entry : apps) {
            if (query.isEmpty()
                    || entry.label.toLowerCase(Locale.ROOT).contains(query)
                    || entry.pkg.toLowerCase(Locale.ROOT).contains(query)) {
                visible.add(entry);
            }
        }
        if (adapter != null) {
            adapter.notifyDataSetChanged();
        }
    }

    private void saveConfig() {
        try {
            Bundle extras = new Bundle();
            extras.putStringArray("packages", selected.toArray(new String[0]));
            Bundle result = getContentResolver().call(ConfigProvider.URI, "save_config", null, extras);
            int count = result == null ? -1 : result.getInt("count", -1);
            if (count >= 0) {
                toast("已保存，共 " + count + " 个应用；新通知约 2 秒内按新配置处理");
            } else {
                toast("保存失败，请确认模块已启用并更新");
            }
        } catch (Throwable t) {
            toast("保存失败：" + t);
        }
    }

    private String fetchLogs() {
        try {
            Bundle result = getContentResolver().call(ConfigProvider.URI, "get_logs", null, null);
            return result == null ? "" : result.getString("logs", "");
        } catch (Throwable t) {
            return "";
        }
    }

    private void showLogs() {
        String logs = fetchLogs();
        if (logs.isEmpty()) {
            toast("暂无日志；进入游戏并收到通知后会自动记录");
            return;
        }
        String shown = logs.length() > 15000 ? logs.substring(logs.length() - 15000) : logs;
        new AlertDialog.Builder(this)
                .setTitle("诊断日志（最近部分）")
                .setMessage(shown)
                .setPositiveButton("关闭", null)
                .setNeutralButton("导出", (dialog, which) -> exportLogs())
                .show();
    }

    private void exportLogs() {
        String logs = fetchLogs();
        if (logs.isEmpty()) {
            toast("暂无日志可导出");
            return;
        }
        String stamp = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date());
        String name = "flyme-danmaku-" + stamp + ".log";
        try {
            ContentValues values = new ContentValues();
            values.put(MediaStore.Downloads.DISPLAY_NAME, name);
            values.put(MediaStore.Downloads.MIME_TYPE, "text/plain");
            values.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/FlymeDanmaku");
            Uri uri = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
            if (uri == null) {
                throw new IOException("无法创建下载文件");
            }
            try (OutputStream out = getContentResolver().openOutputStream(uri)) {
                if (out == null) {
                    throw new IOException("无法写入下载文件");
                }
                out.write(logs.getBytes(StandardCharsets.UTF_8));
            }
            toast("已导出到 下载/FlymeDanmaku/" + name);
        } catch (Throwable t) {
            try {
                Intent share = new Intent(Intent.ACTION_SEND);
                share.setType("text/plain");
                share.putExtra(Intent.EXTRA_SUBJECT, "Flyme 弹幕诊断日志");
                share.putExtra(Intent.EXTRA_TEXT, logs);
                startActivity(Intent.createChooser(share, "导出/分享日志"));
            } catch (Throwable t2) {
                toast("导出失败：" + t);
            }
        }
    }

    private void clearLogs() {
        try {
            getContentResolver().call(ConfigProvider.URI, "clear_logs", null, null);
            toast("日志已清空");
        } catch (Throwable t) {
            toast("清空失败：" + t);
        }
    }

    private void toast(String text) {
        Toast.makeText(this, text, Toast.LENGTH_LONG).show();
    }

    private static final class AppEntry {
        final String pkg;
        final String label;
        final Drawable icon;

        AppEntry(String pkg, String label, Drawable icon) {
            this.pkg = pkg;
            this.label = label;
            this.icon = icon;
        }
    }

    private static final class Holder {
        final ImageView icon;
        final TextView name;
        final TextView pkg;
        final CheckBox check;

        Holder(ImageView icon, TextView name, TextView pkg, CheckBox check) {
            this.icon = icon;
            this.name = name;
            this.pkg = pkg;
            this.check = check;
        }
    }

    private class AppAdapter extends BaseAdapter {
        @Override public int getCount() { return visible.size(); }
        @Override public Object getItem(int position) { return visible.get(position); }
        @Override public long getItemId(int position) { return position; }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            LinearLayout row;
            Holder holder;
            if (convertView == null) {
                row = new LinearLayout(MainActivity.this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(4), dp(8), dp(4), dp(8));
                ImageView icon = new ImageView(MainActivity.this);
                icon.setLayoutParams(new LinearLayout.LayoutParams(dp(42), dp(42)));
                LinearLayout texts = new LinearLayout(MainActivity.this);
                texts.setOrientation(LinearLayout.VERTICAL);
                texts.setPadding(dp(12), 0, dp(8), 0);
                TextView name = new TextView(MainActivity.this);
                name.setTextSize(16f);
                name.setTextColor(COLOR_TEXT);
                TextView pkg = new TextView(MainActivity.this);
                pkg.setTextSize(12f);
                pkg.setTextColor(COLOR_SUB);
                pkg.setSingleLine(true);
                pkg.setEllipsize(android.text.TextUtils.TruncateAt.END);
                texts.addView(name);
                texts.addView(pkg);
                CheckBox check = new CheckBox(MainActivity.this);
                check.setClickable(false);
                check.setFocusable(false);
                row.addView(icon);
                row.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                row.addView(check);
                holder = new Holder(icon, name, pkg, check);
                row.setTag(holder);
                convertView = row;
            } else {
                row = (LinearLayout) convertView;
                holder = (Holder) row.getTag();
            }
            final AppEntry entry = visible.get(position);
            holder.icon.setImageDrawable(entry.icon);
            holder.name.setText(entry.label);
            holder.pkg.setText(entry.pkg);
            holder.check.setChecked(selected.contains(entry.pkg));
            convertView.setOnClickListener(v -> {
                if (selected.contains(entry.pkg)) {
                    selected.remove(entry.pkg);
                } else {
                    selected.add(entry.pkg);
                }
                notifyDataSetChanged();
            });
            return convertView;
        }
    }
}
