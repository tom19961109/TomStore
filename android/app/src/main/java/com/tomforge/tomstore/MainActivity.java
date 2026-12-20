package com.tomforge.tomstore;

import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.graphics.Canvas;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.view.inputmethod.EditorInfo;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import androidx.activity.ComponentActivity;
import androidx.activity.OnBackPressedCallback;
import androidx.core.content.FileProvider;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.FileInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.text.Normalizer;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.IntConsumer;
import javax.net.ssl.HttpsURLConnection;

public final class MainActivity extends ComponentActivity {
    private static final String RAW = "https://raw.githubusercontent.com/tom19961109/TomStore/main/";
    private static final String RELEASES = "https://github.com/tom19961109/TomStore/releases/download/";
    private static final long APK_LIMIT = 512L * 1024 * 1024;
    private static final int SIGNERS = PackageManager.GET_SIGNING_CERTIFICATES;
    private static final int DARK = 0xff16382d;
    private static final int INK = 0xff202b25;
    private static final int MUTED = 0xff55635a;
    private static final int SURFACE = 0xfff1f5f0;
    private static final int BORDER = 0xffd2e1d5;
    private static final int TAB_SURFACE = 0xffe7efe8;
    private static final int PWA_CATEGORY = 3;
    private static final List<WebApp> WEB_APPS = List.of(
            new WebApp("TomForge", "作品與生活分享", "/", R.drawable.pwa_tomforge),
            new WebApp("TomExplore", "停車定位與地點收藏", "/tomexplore", R.drawable.pwa_tomexplore),
            new WebApp("TomStore", "TomForge 軟體目錄", "/tomstore/", R.drawable.pwa_tomstore));

    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Map<String, Apk> apks = new LinkedHashMap<>();
    private final Map<String, Drawable> listingIcons = new LinkedHashMap<>();
    private JSONArray software = new JSONArray();
    private LinearLayout list;
    private LinearLayout catalogHeader;
    private ScrollView scroll;
    private String detailKey;
    private int catalogScrollY;
    private TextView status;
    private DownloadRing cardProgress;
    private Button stopButton;
    private Download activeDownload;
    private Apk failedDownload;
    private int downloadPercent = -1;
    private String downloadLabel = "";
    private Button refresh;
    private final Button[] categoryTabs = new Button[4];
    private LinearLayout channelFilter;
    private Channel channel = Channel.STABLE;
    private boolean allVersions;
    private String search = "";
    private boolean busy;
    private int category;
    private Apk pending;
    private File pendingFile;
    private final OnBackPressedCallback backFromDetail = new OnBackPressedCallback(false) {
        @Override public void handleOnBackPressed() { closeDetail(); }
    };

    private record Apk(String app, String id, String version, long code, String url, String hash, String signer, int rank, boolean development) {}

    private record ApkListing(Apk apk, PackageInfo installed) {
        boolean updateAvailable() {
            return installed != null && installed.getLongVersionCode() < apk.code;
        }

        int installOrder() {
            if (installed == null) return 2;
            return updateAvailable() ? 0 : 1;
        }
    }

    private record WebApp(String name, String description, String path, int icon) {}

    private enum Channel {
        STABLE, DEVELOPMENT, ALL;

        boolean includes(boolean development) {
            return this == ALL || (this == DEVELOPMENT) == development;
        }
    }

    private static final class Download {
        final Apk apk;
        private volatile boolean cancelled;
        private boolean saving;
        private HttpsURLConnection connection;

        Download(Apk apk) { this.apk = apk; }

        synchronized void attach(HttpsURLConnection value) throws IOException {
            check();
            connection = value;
        }

        synchronized void detach(HttpsURLConnection value) {
            if (connection == value) connection = null;
        }

        void check() throws IOException {
            if (cancelled) throw new IOException("Download stopped");
        }

        synchronized boolean canStop() { return !cancelled && !saving; }

        synchronized void beginSaving() throws IOException {
            check();
            saving = true;
        }

        void stop() {
            HttpsURLConnection current;
            synchronized (this) {
                if (!canStop()) return;
                cancelled = true;
                current = connection;
            }
            // Closing a connection must not block the UI thread.
            if (current != null) new Thread(current::disconnect, "TomStore download stop").start();
        }
    }

    private static final class CategoryTabs extends LinearLayout {
        CategoryTabs(Context context) {
            super(context);
            setBaselineAligned(false);
        }

        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            super.onMeasure(widthSpec, heightSpec);
            int height = Math.max(0, getMeasuredHeight() - getPaddingTop() - getPaddingBottom());
            int rowHeight = MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY);
            for (int i = 0; i < getChildCount(); i++) {
                View tab = getChildAt(i);
                int tabWidth = MeasureSpec.makeMeasureSpec(tab.getMeasuredWidth(), MeasureSpec.EXACTLY);
                tab.measure(tabWidth, rowHeight);
            }
        }
    }

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        cancelLegacyInstallSession();
        getOnBackPressedDispatcher().addCallback(this, backFromDetail);
        scroll = new ScrollView(this);
        scroll.setBackgroundColor(SURFACE);
        LinearLayout page = column();
        page.setFocusableInTouchMode(true);
        page.setPadding(dp(18), dp(18), dp(18), dp(22));
        scroll.addView(page);
        setContentView(scroll);
        if (saved != null) {
            detailKey = saved.getString("detailKey");
            catalogScrollY = saved.getInt("catalogScrollY");
            category = saved.getInt("category");
            channel = Channel.values()[saved.getInt("channel")];
            allVersions = saved.getBoolean("allVersions");
            search = saved.getString("search", "");
        }
        catalogHeader = column();
        page.addView(catalogHeader);

        page.setOnApplyWindowInsetsListener((view, insets) -> {
            var bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            page.setPadding(dp(18) + bars.left, dp(18) + bars.top, dp(18) + bars.right, dp(22) + bars.bottom);
            return insets;
        });
        TextView title = label("TomStore", 26, DARK);
        title.setTypeface(null, Typeface.BOLD);
        LinearLayout brand = new LinearLayout(this);
        brand.setGravity(Gravity.CENTER_VERTICAL);
        ImageView logo = new ImageView(this);
        logo.setImageDrawable(listingIcon("com.tomforge.tomstore"));
        LinearLayout.LayoutParams logoSize = new LinearLayout.LayoutParams(dp(40), dp(40));
        logoSize.setMarginEnd(dp(10));
        brand.addView(logo, logoSize);
        brand.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        refresh = actionButton("檢查更新");
        refresh.setOnClickListener(v -> refresh());
        refresh.setTextColor(DARK);
        refresh.setBackground(panel(Color.WHITE, 12, 0xffdce6de));
        brand.addView(refresh, new LinearLayout.LayoutParams(-2, dp(44)));
        catalogHeader.addView(brand);
        LinearLayout tabs = new CategoryTabs(this);
        tabs.setPadding(dp(4), dp(4), dp(4), dp(4));
        tabs.setBackground(panel(TAB_SURFACE, 14, BORDER));
        String[] names = {"Android APK", "桌面軟體", "擴充套件", "PWA"};
        for (int i = 0; i < names.length; i++) {
            int tab = i;
            Button button = actionButton(names[i]);
            categoryTabs[i] = button;
            button.setGravity(Gravity.CENTER);
            button.setMinimumHeight(dp(48));
            button.setTextSize(13);
            button.setPadding(dp(3), dp(5), dp(3), dp(5));
            button.setOnClickListener(v -> { category = tab; render(); });
            LinearLayout.LayoutParams tabSize = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1);
            if (i > 0) tabSize.setMarginStart(dp(2));
            tabs.addView(button, tabSize);
        }
        LinearLayout.LayoutParams tabsSize = new LinearLayout.LayoutParams(-1, -2);
        tabsSize.topMargin = dp(12);
        tabsSize.bottomMargin = dp(10);
        catalogHeader.addView(tabs, tabsSize);
        addCatalogFilters();
        status = label("", 14, MUTED);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        status.setVisibility(View.GONE);
        page.addView(status);
        list = column();
        page.addView(list);
        var cache = getPreferences(MODE_PRIVATE);
        if (cache.getInt("catalogSchema", 0) == 1) {
            try {
                Map<String, Apk> cachedApks = compatibleApks(new JSONArray(cache.getString("android", "[]")));
                software = new JSONArray(cache.getString("software", "[]"));
                apks.putAll(cachedApks);
            } catch (Exception ignored) {
                // A missing or invalid cache is replaced by the next successful refresh.
            }
        }
        setBusy(false, apks.isEmpty() && software.length() == 0 ? "" : "已載入上次檢查的版本清單");
    }

    @Override protected void onStart() {
        super.onStart();
        var cache = getPreferences(MODE_PRIVATE);
        String today = LocalDate.now().toString();
        if (!busy && !today.equals(cache.getString("autoRefreshDay", ""))) {
            cache.edit().putString("autoRefreshDay", today).apply();
            refresh();
        }
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putString("detailKey", detailKey);
        state.putInt("catalogScrollY", catalogScrollY);
        state.putInt("category", category);
        state.putInt("channel", channel.ordinal());
        state.putBoolean("allVersions", allVersions);
        state.putString("search", search);
        super.onSaveInstanceState(state);
    }

    @Override protected void onResume() {
        super.onResume();
        if (list != null) render();
    }

    private void cancelLegacyInstallSession() {
        // Only the multi-package session recorded by an older TomStore release belongs to this migration.
        var legacy = getSharedPreferences("batch_install", MODE_PRIVATE);
        int sessionId = legacy.getInt("session", -1);
        if (sessionId == -1) return;
        var installer = getPackageManager().getPackageInstaller();
        for (var session : installer.getMySessions()) {
            if (session.getSessionId() != sessionId || !session.isMultiPackage()) continue;
            try {
                installer.abandonSession(sessionId);
            } catch (SecurityException | IllegalArgumentException race) {
                if (installer.getSessionInfo(sessionId) != null) {
                    Log.w("TomStore", "Could not cancel legacy install session", race);
                    return;
                }
            }
            break;
        }
        legacy.edit().remove("session").apply();
    }

    private void refresh() {
        if (busy) return;
        setBusy(true, "正在讀取 TomStore 發行清單…");
        worker.execute(() -> {
            try {
                JSONArray rows = catalog("android.json");
                Map<String, Apk> next = compatibleApks(rows);
                JSONArray entries = catalog("software.json");
                runOnUiThread(() -> {
                    apks.clear();
                    apks.putAll(next);
                    software = entries;
                    getPreferences(MODE_PRIVATE).edit().putString("android", rows.toString())
                            .putString("software", entries.toString()).putInt("catalogSchema", 1).apply();
                    setBusy(false, "");
                });
            } catch (Exception error) {
                runOnUiThread(() -> {
                    setBusy(false, "讀取失敗，請確認網路後再檢查更新。");
                });
            }
        });
    }

    private Map<String, Apk> compatibleApks(JSONArray rows) throws Exception {
        Map<String, Apk> next = new LinkedHashMap<>();
        for (int i = 0; i < rows.length(); i++) {
            JSONObject row = rows.getJSONObject(i);
            String id = row.getString("packageId");
            String version = row.getString("versionName");
            long code = row.getLong("versionCode");
            String url = row.getString("url");
            String hash = row.getString("sha256");
            String signer = row.getString("signerSha256");
            int rank = abiRank(row.getJSONArray("abis"));
            if (rank < 0 || code < 1 || !id.matches("[a-zA-Z0-9_.]+")
                    || !version.matches("[0-9]+(?:\\.[0-9]+){3}") || !hexHash(hash) || !hexHash(signer)
                    || !url.matches(RELEASES.replace(".", "\\.") + "[a-z0-9.-]+/[A-Za-z0-9_.-]+\\.apk")) continue;
            boolean preview = isDevelopment(row);
            Apk item = new Apk(row.getString("app"), id, version, code, url, hash, signer, rank, preview);
            String key = apkKey(item);
            Apk current = next.get(key);
            if (current == null || rank < current.rank) {
                next.put(key, item);
            }
        }
        return next;
    }

    private static String apkKey(Apk apk) {
        return apk.id + "/" + apk.code + "/" + apk.development;
    }

    private List<Apk> visibleApks() {
        Map<String, Apk> visible = new LinkedHashMap<>();
        for (Apk apk : apks.values()) {
            if (!channel.includes(apk.development)) continue;
            String key = allVersions ? apk.id + "/" + apk.code : apk.id;
            Apk previous = visible.get(key);
            if (previous == null || apk.code > previous.code
                    || (apk.code == previous.code && !apk.development && previous.development)) {
                visible.put(key, apk);
            }
        }
        return new ArrayList<>(visible.values());
    }

    private static int compareVersions(String left, String right) {
        String[] a = left.split("\\.");
        String[] b = right.split("\\.");
        for (int i = 0; i < a.length; i++) {
            int order = Integer.compare(a[i].length(), b[i].length());
            if (order == 0) order = a[i].compareTo(b[i]);
            if (order != 0) return order;
        }
        return 0;
    }

    private List<JSONObject> visibleSoftware() {
        Map<List<String>, JSONObject> visible = new LinkedHashMap<>();
        for (int i = 0; i < software.length(); i++) {
            JSONObject row = software.optJSONObject(i);
            if (row == null || !channel.includes(isDevelopment(row))
                    || !row.optString("category").equals(category == 1 ? "desktop" : "extension")) continue;
            String version = row.optString("versionName");
            String app = row.optString("app");
            String url = row.optString("url");
            String file = row.optString("file");
            boolean storeInstaller = category == 1 && app.equals("TomStore")
                    && file.equals("TomStore-" + version + "-setup-x64.exe")
                    && url.equals("https://tomstore-downloads.pages.dev/" + file);
            if (!version.matches("(0|[1-9][0-9]*)(?:\\.(0|[1-9][0-9]*)){3}")
                    || !file.matches("[A-Za-z0-9_.-]+\\.(exe|msi|zip)")
                    || !(storeInstaller || (url.startsWith(RELEASES) && url.endsWith("/" + file)))) continue;
            List<String> key = allVersions ? List.of(url) : List.of(app, row.optString("platform"));
            JSONObject previous = visible.get(key);
            if (previous == null || compareVersions(version, previous.optString("versionName")) > 0) {
                visible.put(key, row);
            }
        }
        return new ArrayList<>(visible.values());
    }

    private int abiRank(JSONArray abis) {
        if (abis.length() == 0) return Build.SUPPORTED_ABIS.length;
        for (int i = 0; i < Build.SUPPORTED_ABIS.length; i++) {
            for (int j = 0; j < abis.length(); j++) {
                if (Build.SUPPORTED_ABIS[i].equals(abis.optString(j))) return i;
            }
        }
        return -1;
    }

    private static boolean isDevelopment(JSONObject row) {
        return "development".equals(row.optString("channel"));
    }

    private void addCatalogFilters() {
        EditText query = new EditText(this);
        query.setSingleLine();
        query.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        query.setHint("搜尋 App、版本或平台");
        query.setText(search);
        query.setTextSize(15);
        query.setTextColor(INK);
        query.setHintTextColor(MUTED);
        query.setMinimumHeight(dp(48));
        query.setPadding(dp(12), dp(8), dp(12), dp(8));
        query.setBackground(panel(Color.WHITE, 12, BORDER));
        query.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence value, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence value, int start, int before, int count) {
                search = value.toString();
                if (list != null) render();
            }
            @Override public void afterTextChanged(Editable value) {}
        });
        catalogHeader.addView(query, new LinearLayout.LayoutParams(-1, -2));

        channelFilter = new LinearLayout(this);
        addFilter("發行通道", new String[]{"穩定版本", "開發版本", "全部通道"}, channel.ordinal(),
                position -> channel = Channel.values()[position]);
        addFilter("顯示版本", new String[]{"最新", "全部"}, allVersions ? 1 : 0,
                position -> allVersions = position == 1);
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-1, -2);
        size.topMargin = dp(8);
        size.bottomMargin = dp(2);
        catalogHeader.addView(channelFilter, size);
    }

    private void addFilter(String description, String[] options, int selected, IntConsumer select) {
        Spinner spinner = new Spinner(this, Spinner.MODE_DROPDOWN);
        spinner.setContentDescription(description);
        spinner.setMinimumHeight(dp(48));
        LinearLayout box = new LinearLayout(this);
        box.setPadding(dp(6), 0, dp(6), 0);
        box.setBackground(panel(Color.WHITE, 12, BORDER));
        var adapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, options);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinner.setAdapter(adapter);
        spinner.setSelection(selected);
        spinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                select.accept(position);
                if (list != null) render();
            }
            @Override public void onNothingSelected(AdapterView<?> parent) {}
        });
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(0, -2, 1);
        if (channelFilter.getChildCount() > 0) size.setMarginStart(dp(8));
        box.addView(spinner, new LinearLayout.LayoutParams(-1, -2));
        channelFilter.addView(box, size);
    }

    private static String normalized(String value) {
        return Normalizer.normalize(value.trim(), Normalizer.Form.NFKC).toLowerCase(Locale.ROOT);
    }

    private void markSelected(Button button, boolean selected) {
        button.setSelected(selected);
        button.setTextColor(selected ? DARK : MUTED);
        button.setTypeface(null, selected ? Typeface.BOLD : Typeface.NORMAL);
        button.setBackground(panel(selected ? Color.WHITE : Color.TRANSPARENT, 10,
                selected ? BORDER : Color.TRANSPARENT));
    }

    private void render() {
        backFromDetail.setEnabled(detailKey != null);
        for (int i = 0; i < categoryTabs.length; i++) {
            markSelected(categoryTabs[i], i == category);
        }
        channelFilter.setVisibility(category == PWA_CATEGORY ? View.GONE : View.VISIBLE);
        list.removeAllViews();
        cardProgress = null;
        stopButton = null;
        Apk detail = detailKey == null ? null : apks.get(detailKey);
        catalogHeader.setVisibility(detail == null ? View.VISIBLE : View.GONE);
        if (detail != null) {
            renderDetail(detail);
            return;
        }
        String query = normalized(search);
        if (category == PWA_CATEGORY) {
            renderWebApps(query);
            return;
        }
        if (category == 0) {
            List<ApkListing> listings = new ArrayList<>();
            for (Apk apk : visibleApks()) {
                if (!normalized(apk.app + " " + apk.version + " Android " + apk.id).contains(query)) continue;
                listings.add(new ApkListing(apk, installed(apk.id)));
            }
            listings.sort(Comparator.comparingInt(ApkListing::installOrder)
                    .thenComparing(listing -> listing.apk.app, String.CASE_INSENSITIVE_ORDER));
            for (ApkListing listing : listings) {
                Apk apk = listing.apk;
                PackageInfo installed = listing.installed;
                boolean updateAvailable = listing.updateAvailable();
                boolean canInstall = installed == null || updateAvailable;
                String version = updateAvailable ? installed.versionName + " → " + apk.version : apk.version;
                version += channel == Channel.ALL ? (apk.development ? " · 開發版本" : " · 穩定版本") : " · Android";
                String action = installed == null ? "下載" : updateAvailable ? "可更新"
                        : installed.getLongVersionCode() > apk.code ? "已安裝較新版本" : "已安裝";
                Drawable icon = listingIcon(apk.id);
                if (icon == null && installed != null && installed.applicationInfo != null) {
                    icon = installed.applicationInfo.loadIcon(getPackageManager());
                }
                card(apk.app, version, action, canInstall, apk, icon, null);
            }
            if (listings.isEmpty() && !busy) list.addView(label(query.isEmpty() ? "此發行通道沒有相容的 APK。" : "找不到符合條件的 APK。", 15, MUTED));
            return;
        }
        list.addView(label(category == 1 ? "請使用 Windows 版 TomStore 下載桌面應用程式。" : "請使用 Windows 版 TomStore 下載擴充套件。", 15, MUTED));
        int count = 0;
        for (JSONObject row : visibleSoftware()) {
            String app = row.optString("app");
            String version = row.optString("versionName");
            String platform = row.optString("platform");
            if (!normalized(app + " " + version + " " + platform).contains(query)) continue;
            count++;
            String meta = version + " · " + platform;
            if (channel == Channel.ALL) meta += isDevelopment(row) ? " · 開發版本" : " · 穩定版本";
            card(app, meta, "", false, null, null, null);
        }
        if (count == 0) list.addView(label("此分類目前沒有已登錄的發行檔。", 15, MUTED));
    }

    private void renderWebApps(String query) {
        list.addView(label("在瀏覽器開啟後，從瀏覽器選單選擇「安裝」或「加到主畫面」。", 14, MUTED));
        int shown = 0;
        for (WebApp app : WEB_APPS) {
            if (!normalized(app.name() + " " + app.description() + " PWA").contains(query)) continue;
            card(app.name(), app.description(), "開啟", false, null, getDrawable(app.icon()), app);
            shown++;
        }
        if (shown == 0) list.addView(label("找不到符合條件的 PWA。", 15, MUTED));
    }

    private void openWebApp(WebApp app) {
        Intent browser = new Intent(Intent.ACTION_VIEW, Uri.parse("https://tomforge.com" + app.path()))
                .addCategory(Intent.CATEGORY_BROWSABLE);
        try {
            startActivity(browser);
        } catch (ActivityNotFoundException unavailable) {
            new AlertDialog.Builder(this).setTitle("無法開啟瀏覽器")
                    .setMessage(browser.getDataString()).setPositiveButton("確定", null).show();
        }
    }

    private void openDetail(Apk apk) {
        catalogScrollY = scroll.getScrollY();
        detailKey = apkKey(apk);
        render();
        scroll.scrollTo(0, 0);
    }

    private void closeDetail() {
        detailKey = null;
        render();
        scroll.post(() -> scroll.scrollTo(0, catalogScrollY));
    }

    private void renderDetail(Apk apk) {
        Button back = actionButton("返回 APK 清單");
        back.setOnClickListener(v -> closeDetail());
        list.addView(back, new LinearLayout.LayoutParams(-2, -2));

        addDetailHeading(apk.app, 30);
        list.addView(label("TomForge · " + (apk.development ? "開發版本 " : "穩定版本 ") + apk.version, 15, MUTED));
        PackageInfo installed = installed(apk.id);
        String current = installed == null ? "尚未安裝" : "已安裝 " + installed.versionName;
        list.addView(label(current, 15, MUTED));
        if (activeDownload != null && activeDownload.apk.equals(apk)) {
            list.addView(downloadIndicator(activeDownload));
        } else {
            boolean canInstall = installed == null || installed.getLongVersionCode() < apk.code;
            String action = installed == null ? "下載 APK" : canInstall ? "下載更新"
                    : installed.getLongVersionCode() > apk.code ? "已安裝較新版本" : "已是最新版";
            boolean failed = apk.equals(failedDownload);
            Button download = actionButton(failed ? "重試下載" : action);
            download.setMinimumHeight(dp(48));
            download.setEnabled(canInstall && !busy);
            download.setTextColor(download.isEnabled() ? Color.WHITE : MUTED);
            download.setBackground(panel(download.isEnabled() ? DARK : 0xffe7ede6, 12, Color.TRANSPARENT));
            download.setOnClickListener(v -> download(apk));
            LinearLayout.LayoutParams downloadSize = new LinearLayout.LayoutParams(-1, -2);
            downloadSize.topMargin = dp(14);
            list.addView(download, downloadSize);
        }

        addDetailHeading("關於這個 App", 20);
        String folder = "listings/" + apk.id;
        String description = listingText(folder + "/about.txt");
        list.addView(label(description.isEmpty() ? "目前尚無 App 介紹。" : description, 16, INK));
        renderScreenshots(apk, folder);
    }

    private String listingText(String asset) {
        try (InputStream input = getAssets().open(asset)) {
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            copy(input, output, 16 * 1024);
            return new String(output.toByteArray(), StandardCharsets.UTF_8).trim();
        } catch (IOException ignored) {
            // New packages can appear in the remotely updated catalog before a listing is bundled.
            return "";
        }
    }

    private Drawable listingIcon(String packageId) {
        return listingIcons.computeIfAbsent(packageId, id -> {
            try (InputStream input = getAssets().open("listings/" + id + "/icon.webp")) {
                var bitmap = BitmapFactory.decodeStream(input);
                return bitmap == null ? null : new BitmapDrawable(getResources(), bitmap);
            } catch (IOException ignored) {
                return null;
            }
        });
    }

    private void addDetailHeading(String text, int size) {
        TextView heading = label(text, size, INK);
        heading.setTypeface(null, Typeface.BOLD);
        heading.setAccessibilityHeading(true);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(18);
        params.bottomMargin = dp(6);
        list.addView(heading, params);
    }

    private void renderScreenshots(Apk apk, String folder) {
        addDetailHeading("App 畫面", 20);
        HorizontalScrollView gallery = new HorizontalScrollView(this);
        LinearLayout images = new LinearLayout(this);
        gallery.addView(images);
        try {
            String[] files = getAssets().list(folder);
            Arrays.sort(files);
            for (String file : files) {
                if (!file.matches("[0-9]{2}\\.webp")) continue;
                try (InputStream input = getAssets().open(folder + "/" + file)) {
                    var bitmap = BitmapFactory.decodeStream(input);
                    if (bitmap == null) continue;
                    String title = apk.app + " 畫面 " + (images.getChildCount() + 1);
                    ImageView preview = new ImageView(this);
                    preview.setImageBitmap(bitmap);
                    preview.setContentDescription(title + "，點按放大");
                    preview.setFocusable(true);
                    preview.setScaleType(ImageView.ScaleType.FIT_CENTER);
                    int height = dp(318);
                    int width = Math.min(dp(300), height * bitmap.getWidth() / bitmap.getHeight());
                    LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(width, height);
                    size.setMarginEnd(dp(10));
                    images.addView(preview, size);
                    preview.setOnClickListener(v -> {
                        ImageView expanded = new ImageView(this);
                        expanded.setImageBitmap(bitmap);
                        expanded.setContentDescription(title);
                        expanded.setAdjustViewBounds(true);
                        expanded.setMaxHeight(Math.round(getResources().getDisplayMetrics().heightPixels * 0.65f));
                        new AlertDialog.Builder(this).setTitle(title).setView(expanded)
                                .setPositiveButton("關閉", null).show();
                    });
                }
            }
        } catch (IOException ignored) {
            // App details remain usable if there are no readable previews.
        }
        if (images.getChildCount() == 0) {
            list.addView(label("目前尚無畫面。", 15, MUTED));
            return;
        }
        String previewVersion = listingText(folder + "/preview-version.txt");
        if (!previewVersion.isEmpty() && !previewVersion.equals(apk.version)) {
            list.addView(label("畫面取自 " + previewVersion, 14, MUTED));
        }
        list.addView(gallery);
    }

    private void download(Apk apk) {
        if (busy) return;
        Download task = new Download(apk);
        activeDownload = task;
        failedDownload = null;
        downloadPercent = -1;
        downloadLabel = "準備下載";
        setBusy(true, "");
        worker.execute(() -> {
            File file = null;
            String stage = "download";
            try {
                task.check();
                File dir = new File(getCacheDir(), "installs");
                if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("Cache unavailable");
                file = File.createTempFile("tomstore-", ".apk", dir);
                MessageDigest digest = MessageDigest.getInstance("SHA-256");
                HttpsURLConnection connection = open(apk.url, task);
                try (InputStream input = connection.getInputStream(); FileOutputStream output = new FileOutputStream(file)) {
                    long expected = connection.getContentLengthLong();
                    if (expected > APK_LIMIT) throw new IOException("APK too large");
                    runOnUiThread(() -> { if (activeDownload == task && !task.cancelled) showDownloadProgress(0, expected); });
                    byte[] buffer = new byte[65536];
                    long total = 0;
                    long lastUpdate = android.os.SystemClock.elapsedRealtime();
                    for (int n; (n = input.read(buffer)) != -1;) {
                        task.check();
                        total += n;
                        if (total > APK_LIMIT) throw new IOException("APK too large");
                        long now = android.os.SystemClock.elapsedRealtime();
                        if (now - lastUpdate >= 200) {
                            lastUpdate = now;
                            long downloaded = total;
                            runOnUiThread(() -> { if (activeDownload == task && !task.cancelled) showDownloadProgress(downloaded, expected); });
                        }
                        digest.update(buffer, 0, n);
                        output.write(buffer, 0, n);
                    }
                } finally {
                    task.detach(connection);
                    connection.disconnect();
                }
                task.check();
                runOnUiThread(() -> {
                    if (activeDownload == task && !task.cancelled) setDownloadProgress(-1, "驗證中");
                });
                stage = "sha256";
                if (!hex(digest.digest()).equalsIgnoreCase(apk.hash)) throw new IOException("Hash mismatch");
                stage = "package verification";
                verify(apk, file);
                task.beginSaving();
                runOnUiThread(() -> {
                    if (activeDownload == task) setDownloadProgress(-1, "儲存中");
                });
                String filename = saveVerifiedDownload(apk, file);
                File verified = file;
                runOnUiThread(() -> {
                    activeDownload = null;
                    if (pendingFile != null) pendingFile.delete();
                    pending = apk;
                    pendingFile = verified;
                    String instructions = filename == null
                            ? "APK 已驗證。這次無法存入「下載」資料夾，仍可按「立即安裝」。"
                            : "請開啟「檔案」App，進入「下載」，點選 " + filename + " 安裝。";
                    setBusy(false, "");
                    new AlertDialog.Builder(this).setTitle("APK 下載完成")
                            .setMessage(instructions)
                            .setNegativeButton("知道了", null)
                            .setPositiveButton("立即安裝", (dialog, button) -> promptInstall())
                            .show();
                });
            } catch (Exception error) {
                if (!task.cancelled) {
                    Log.w("TomStore", apk.id + ": " + stage + " failed (" + error.getClass().getSimpleName() + ")");
                }
                if (file != null) file.delete();
                runOnUiThread(() -> {
                    activeDownload = null;
                    failedDownload = task.cancelled ? null : apk;
                    setBusy(false, "");
                });
            }
        });
    }

    private void showDownloadProgress(long downloaded, long expected) {
        if (expected > 0) {
            int percent = (int) Math.min(100, downloaded * 100 / expected);
            setDownloadProgress(percent, percent + "%");
        } else {
            setDownloadProgress(-1, downloaded == 0 ? "下載中"
                    : String.format(Locale.ROOT, "%.1f MB", downloaded / 1_000_000.0));
        }
    }

    private void setDownloadProgress(int percent, String message) {
        downloadPercent = percent;
        downloadLabel = message;
        if (cardProgress == null) return;
        cardProgress.update(percent, message);
        cardProgress.setContentDescription(activeDownload.apk.app + " 下載進度 " + message);
        stopButton.setEnabled(activeDownload.canStop());
    }

    private static final class DownloadRing extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF arc = new RectF();
        private final float preferredTextSize;
        private int percent;
        private String text = "";

        DownloadRing(Context context) {
            super(context);
            preferredTextSize = 12f * getResources().getDisplayMetrics().scaledDensity;
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setStrokeCap(Paint.Cap.ROUND);
        }

        void update(int value, String message) {
            percent = value;
            text = value >= 0 ? value + "%" : switch (message) {
                case "驗證中" -> "驗證";
                case "儲存中" -> "儲存";
                case "正在停止" -> "停止";
                default -> "…";
            };
            invalidate();
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float size = Math.min(getWidth(), getHeight());
            float stroke = size / 15f;
            float radius = size / 2f - stroke;
            float x = getWidth() / 2f;
            float y = getHeight() / 2f;
            arc.set(x - radius, y - radius, x + radius, y + radius);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(stroke);
            paint.setColor(0xffc8d8cf);
            canvas.drawCircle(x, y, radius, paint);
            if (percent > 0) {
                paint.setColor(DARK);
                canvas.drawArc(arc, -90f, percent * 3.6f, false, paint);
            }

            float phase = android.os.SystemClock.uptimeMillis() % 1100L / 1100f;
            paint.setColor(0xffc05b2a);
            canvas.drawArc(arc, phase * 360f - 90f, 62f, false, paint);

            paint.setStyle(Paint.Style.FILL);
            paint.setColor(DARK);
            paint.setTextSize(Math.min(preferredTextSize, size / 3.8f));
            float textWidth = paint.measureText(text);
            if (textWidth > size * .70f) paint.setTextSize(paint.getTextSize() * size * .70f / textWidth);
            canvas.drawText(text, x, y - (paint.ascent() + paint.descent()) / 2f, paint);
            if (isShown() && getWindowVisibility() == View.VISIBLE) postInvalidateOnAnimation();
        }
    }

    private View downloadIndicator(Download task) {
        LinearLayout indicator = new LinearLayout(this);
        indicator.setGravity(Gravity.CENTER_VERTICAL);
        cardProgress = new DownloadRing(this);
        cardProgress.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        LinearLayout.LayoutParams circleSize = new LinearLayout.LayoutParams(dp(43), dp(43));
        circleSize.setMarginEnd(dp(6));
        indicator.addView(cardProgress, circleSize);

        stopButton = actionButton("停止");
        stopButton.setTextColor(DARK);
        stopButton.setBackground(panel(0xffe7ede6, 12, Color.TRANSPARENT));
        stopButton.setOnClickListener(v -> {
            task.stop();
            if (task.cancelled) setDownloadProgress(-1, "正在停止");
        });
        indicator.addView(stopButton, new LinearLayout.LayoutParams(-2, dp(44)));
        setDownloadProgress(downloadPercent, downloadLabel);
        return indicator;
    }

    private String saveToDownloads(Apk apk, File file) throws IOException {
        String filename = apk.url.substring(apk.url.lastIndexOf('/') + 1);
        var resolver = getContentResolver();
        ContentValues values = new ContentValues();
        values.put(MediaStore.Downloads.DISPLAY_NAME, filename);
        values.put(MediaStore.Downloads.MIME_TYPE, "application/vnd.android.package-archive");
        values.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
        values.put(MediaStore.Downloads.IS_PENDING, 1);
        Uri saved = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
        if (saved == null) throw new IOException("Downloads unavailable");
        boolean published = false;
        try {
            try (InputStream input = new FileInputStream(file);
                 OutputStream output = resolver.openOutputStream(saved)) {
                if (output == null) throw new IOException("Downloads file unavailable");
                copy(input, output, APK_LIMIT);
            }
            try (var row = resolver.query(saved, new String[] { MediaStore.Downloads.DISPLAY_NAME },
                    null, null, null)) {
                if (row != null && row.moveToFirst()) filename = row.getString(0);
            }
            values.clear();
            values.put(MediaStore.Downloads.IS_PENDING, 0);
            if (resolver.update(saved, values, null, null) != 1) throw new IOException("Unable to publish APK");
            published = true;
            return filename;
        } finally {
            if (!published) resolver.delete(saved, null, null);
        }
    }

    private String saveVerifiedDownload(Apk apk, File file) {
        try {
            return saveToDownloads(apk, file);
        } catch (IOException | IllegalArgumentException | SecurityException error) {
            Log.w("TomStore", apk.id + ": save to Downloads failed (" + error.getClass().getSimpleName() + ")");
            return null;
        }
    }

    private void verify(Apk apk, File file) throws Exception {
        PackageInfo candidate = getPackageManager().getPackageArchiveInfo(file.getAbsolutePath(), SIGNERS);
        if (candidate == null || !apk.id.equals(candidate.packageName) || !apk.version.equals(candidate.versionName)
                || candidate.getLongVersionCode() != apk.code || candidate.signingInfo == null) {
            throw new IOException("APK identity mismatch");
        }
        Signature[] signers = candidate.signingInfo.getApkContentsSigners();
        if (signers.length != 1 || !hex(MessageDigest.getInstance("SHA-256").digest(signers[0].toByteArray()))
                .equalsIgnoreCase(apk.signer)) throw new IOException("APK signer mismatch");
        PackageInfo installed = installed(apk.id);
        if (installed != null && (installed.getLongVersionCode() >= apk.code || installed.signingInfo == null
                || !Arrays.equals(signers, installed.signingInfo.getApkContentsSigners()))) {
            throw new IOException("Not an update signed by the installed app publisher");
        }
    }

    private void promptInstall() {
        if (pending == null) return;
        if (!getPackageManager().canRequestPackageInstalls()) {
            askInstallPermission();
            return;
        }
        try {
            verify(pending, pendingFile);
            Uri uri = FileProvider.getUriForFile(this, getPackageName() + ".downloads", pendingFile);
            Intent installer = new Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive");
            startActivityForResult(installer.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), 2);
        } catch (Exception error) {
            status.setText("無法開啟安裝程式，請重新檢查更新。");
        }
    }

    private void askInstallPermission() {
        new AlertDialog.Builder(this).setTitle("允許 TomStore 安裝 App")
                .setMessage("開啟 Android 設定，允許來自 TomStore 的安裝，再返回繼續。")
                .setNegativeButton("稍後", null)
                .setPositiveButton("開啟設定", (dialog, button) ->
                        startActivityForResult(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                Uri.parse("package:" + getPackageName())), 1)).show();
    }

    private void clearPendingInstall() {
        if (pendingFile != null) pendingFile.delete();
        pending = null;
        pendingFile = null;
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == 1 && pending != null && getPackageManager().canRequestPackageInstalls()) {
            new AlertDialog.Builder(this).setTitle("安裝 " + pending.app)
                    .setMessage("點選「立即安裝」後，請在 Android 安裝畫面確認。")
                    .setNegativeButton("稍後", null)
                    .setPositiveButton("立即安裝", (dialog, button) -> promptInstall())
                    .show();
        }
        if (request == 2 && pending != null) {
            PackageInfo installed = installed(pending.id);
            boolean updated = installed != null && installed.getLongVersionCode() == pending.code;
            Apk completed = pending;
            clearPendingInstall();
            if (updated) status.setText("已安裝 " + completed.app + " " + completed.version);
            render();
        }
    }

    private PackageInfo installed(String id) {
        try { return getPackageManager().getPackageInfo(id, SIGNERS); }
        catch (PackageManager.NameNotFoundException absent) { return null; }
    }

    private static HttpsURLConnection open(String path, Download task) throws IOException {
        URL url = new URL(path);
        for (int hop = 0; hop < 5; hop++) {
            HttpsURLConnection connection = (HttpsURLConnection) url.openConnection();
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(15000);
            connection.setReadTimeout(30000);
            int response;
            String location;
            boolean keep = false;
            try {
                if (task != null) task.attach(connection);
                response = connection.getResponseCode();
                if (task != null) task.check();
                if (response == 200) {
                    keep = true;
                    return connection;
                }
                location = connection.getHeaderField("Location");
            } finally {
                if (!keep) {
                    if (task != null) task.detach(connection);
                    connection.disconnect();
                }
            }
            if (task == null || response < 300 || response > 399 || location == null) throw new IOException("HTTP " + response);
            url = new URL(url, location);
            if (!url.getProtocol().equals("https") || !url.getHost().equals("release-assets.githubusercontent.com")
                    || url.getUserInfo() != null || (url.getPort() != -1 && url.getPort() != 443)) {
                throw new IOException("Unexpected release host");
            }
        }
        throw new IOException("Too many redirects");
    }

    private static JSONArray catalog(String basename) throws Exception {
        HttpsURLConnection connection = open(RAW + basename, null);
        try (InputStream input = connection.getInputStream()) {
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            copy(input, output, 1024 * 1024);
            return new JSONArray(new String(output.toByteArray(), StandardCharsets.UTF_8));
        } finally { connection.disconnect(); }
    }

    static void copy(InputStream input, OutputStream output, long limit) throws IOException {
        byte[] buffer = new byte[16384];
        long total = 0;
        for (int count; (count = input.read(buffer)) != -1;) {
            total += count;
            if (total > limit) throw new IOException("File exceeds size limit");
            output.write(buffer, 0, count);
        }
    }

    private static boolean hexHash(String value) { return value.matches("[a-fA-F0-9]{64}"); }

    private static String hex(byte[] data) {
        StringBuilder out = new StringBuilder(64);
        for (byte value : data) out.append(String.format(Locale.ROOT, "%02x", value & 255));
        return out.toString();
    }

    private void setBusy(boolean value, String message) {
        busy = value;
        refresh.setEnabled(!value);
        status.setText(message);
        status.setVisibility(message.isEmpty() ? View.GONE : View.VISIBLE);
        render();
    }

    private void card(String name, String version, String action, boolean downloadable, Apk apk, Drawable icon, WebApp webApp) {
        LinearLayout card = column();
        card.setPadding(dp(12), dp(10), dp(12), dp(10));
        card.setBackground(panel(Color.WHITE, 14, BORDER));

        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBaselineAligned(false);
        View artwork;
        if (icon != null) {
            ImageView image = new ImageView(this);
            image.setImageDrawable(icon);
            image.setScaleType(ImageView.ScaleType.FIT_CENTER);
            artwork = image;
        } else {
            String markText = name.replaceFirst("^Tom", "");
            if (markText.isEmpty()) markText = name;
            String initials = markText.substring(0, Math.min(2, markText.length())).toUpperCase(Locale.ROOT);
            TextView mark = label(initials, 15, DARK);
            mark.setGravity(Gravity.CENTER);
            mark.setTypeface(null, Typeface.BOLD);
            int tile = switch (category) {
                case 1 -> 0xfff3e4ca;
                case 2 -> 0xffe9e3f1;
                default -> 0xffdceadf;
            };
            mark.setBackground(panel(tile, 12, Color.TRANSPARENT));
            artwork = mark;
        }
        artwork.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams artSize = new LinearLayout.LayoutParams(dp(42), dp(42));
        artSize.setMarginEnd(dp(10));
        row.addView(artwork, artSize);

        boolean failed = apk != null && apk.equals(failedDownload);
        LinearLayout labels = column();
        TextView title = label(name, 17, INK);
        title.setTypeface(null, Typeface.BOLD);
        labels.addView(title);
        labels.addView(label(failed ? "下載或驗證失敗" : version, 13, failed ? 0xffa13927 : MUTED));
        if (apk != null) {
            TextView details = label("查看詳情", 13, DARK);
            labels.addView(details);
            labels.setContentDescription(name + "，查看詳情");
            labels.setFocusable(true);
            labels.setOnClickListener(v -> openDetail(apk));
            artwork.setOnClickListener(v -> openDetail(apk));
        }
        row.addView(labels, new LinearLayout.LayoutParams(0, -2, 1));

        View control = null;
        if (activeDownload != null && activeDownload.apk.equals(apk)) {
            control = downloadIndicator(activeDownload);
        } else if (downloadable) {
            Button button = actionButton(failed ? "重試" : action);
            button.setEnabled(!busy);
            button.setTextColor(busy ? MUTED : Color.WHITE);
            button.setBackground(panel(busy ? 0xffe7ede6 : DARK, 12, Color.TRANSPARENT));
            button.setOnClickListener(v -> download(apk));
            control = button;
        } else if (webApp != null) {
            Button button = actionButton(action);
            button.setContentDescription("在瀏覽器開啟 " + webApp.name());
            button.setMinimumHeight(dp(48));
            button.setTextColor(Color.WHITE);
            button.setBackground(panel(DARK, 10, Color.TRANSPARENT));
            button.setOnClickListener(v -> openWebApp(webApp));
            control = button;
        } else if (!action.isEmpty()) {
            TextView badge = label(action, 12, MUTED);
            badge.setPadding(dp(7), dp(5), dp(7), dp(5));
            control = badge;
        }
        if (control != null) {
            LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-2, downloadable ? dp(44) : -2);
            size.setMarginStart(dp(5));
            row.addView(control, size);
        }
        card.addView(row);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(8);
        list.addView(card, params);
    }

    private Button actionButton(String text) {
        Button button = new Button(this);
        button.setAllCaps(false);
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setPadding(dp(13), 0, dp(13), 0);
        button.setText(text);
        return button;
    }

    private GradientDrawable panel(int fill, int radius, int border) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(fill);
        shape.setCornerRadius(dp(radius));
        if (border != Color.TRANSPARENT) shape.setStroke(dp(1), border);
        return shape;
    }

    private LinearLayout column() {
        LinearLayout view = new LinearLayout(this);
        view.setOrientation(LinearLayout.VERTICAL);
        return view;
    }
    private TextView label(String text, int size, int color) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextSize(size);
        view.setTextColor(color);
        return view;
    }
    private int dp(int size) { return Math.round(size * getResources().getDisplayMetrics().density); }
}
