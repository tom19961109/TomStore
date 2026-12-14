package com.tomforge.tomstore;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.util.Log;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;

public final class BatchInstaller {
    private static final String SESSION = "session";
    private static final String RESULT = "result";
    private static final String COUNT = "count";
    private static final String TARGETS = "targets";
    private static final String REPORT = "report";
    private static final String PENDING_ISSUE = "pendingIssue";
    private static Runnable listener;

    record Item(String packageName, long versionCode, File file) {}

    private BatchInstaller() {}

    static void submit(Context context, List<Item> items) throws IOException {
        PackageInstaller installer = context.getPackageManager().getPackageInstaller();
        var parentParams = updateParams();
        parentParams.setMultiPackage();
        int parentId = installer.createSession(parentParams);
        List<Integer> children = new ArrayList<>();
        boolean committed = false;
        try (var parent = installer.openSession(parentId)) {
            for (Item item : items) {
                try {
                    if (context.getPackageManager().getPackageInfo(item.packageName(), 0).getLongVersionCode()
                            >= item.versionCode()) throw new IOException("An app changed while preparing the batch");
                } catch (PackageManager.NameNotFoundException removed) {
                    throw new IOException("An app was removed while preparing the batch", removed);
                }
                var params = updateParams();
                params.setAppPackageName(item.packageName());
                params.setSize(item.file().length());
                int childId = installer.createSession(params);
                children.add(childId);
                try (var child = installer.openSession(childId);
                     var input = new FileInputStream(item.file());
                     var output = child.openWrite("base.apk", 0, item.file().length())) {
                    MainActivity.copy(input, output, item.file().length());
                    child.fsync(output);
                }
                parent.addChildSessionId(childId);
            }
            var targets = new LinkedHashMap<String, Long>();
            for (Item item : items) targets.put(item.packageName(), item.versionCode());
            if (!prefs(context).edit().putInt(SESSION, parentId).putInt(COUNT, items.size())
                    .putString(TARGETS, new JSONObject(targets).toString()).remove(RESULT).remove(PENDING_ISSUE).commit()) {
                throw new IOException("Cannot save batch session");
            }
            Intent callback = new Intent(context, ResultReceiver.class).putExtra(SESSION, parentId);
            PendingIntent result = PendingIntent.getBroadcast(context, parentId, callback,
                    PendingIntent.FLAG_MUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
            parent.commit(result.getIntentSender());
            committed = true;
        } finally {
            if (!committed) {
                abandon(installer, parentId);
                for (int childId : children) abandon(installer, childId);
                prefs(context).edit().remove(SESSION).remove(COUNT).remove(TARGETS).apply();
            }
        }
    }

    private static PackageInstaller.SessionParams updateParams() {
        var params = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        if (Build.VERSION.SDK_INT >= 31) {
            params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED);
        }
        return params;
    }

    static void listen(Runnable next) { listener = next; }

    static boolean pending(Context context) {
        return prefs(context).contains(SESSION);
    }

    static int missingSession(Context context) {
        int id = prefs(context).getInt(SESSION, -1);
        return id != -1 && context.getPackageManager().getPackageInstaller().getSessionInfo(id) == null ? id : -1;
    }

    static void resolveMissingSession(Context context, int id) {
        if (id == -1 || missingSession(context) != id) return;
        if (targetsInstalled(context)) {
            finish(context, id, "已核對所選 App 都已更新。", null);
        } else {
            finish(context, id, "Android 已結束這批安裝，但未回傳結果。請重新檢查更新。", null);
        }
    }

    static String cancel(Context context) {
        int id = prefs(context).getInt(SESSION, -1);
        if (id == -1) return null;
        if (missingSession(context) == id) {
            resolveMissingSession(context, id);
            return null;
        }
        try {
            context.getPackageManager().getPackageInstaller().abandonSession(id);
            finish(context, id, targetsInstalled(context) ? "已核對所選 App 都已更新。" : "已取消批次更新。", null);
        } catch (SecurityException | IllegalArgumentException failure) {
            Log.w("TomStore", "Could not cancel batch", failure);
            if (missingSession(context) == id) resolveMissingSession(context, id);
            else {
                String message = "Android 目前無法取消這批安裝。可稍候再試或分享安裝回報。";
                prefs(context).edit().putString(PENDING_ISSUE, message).apply();
                return message;
            }
        }
        return null;
    }

    private static boolean targetsInstalled(Context context) {
        try {
            var targets = new JSONObject(prefs(context).getString(TARGETS, "{}"));
            if (targets.length() == 0) return false;
            var packages = targets.keys();
            while (packages.hasNext()) {
                String name = packages.next();
                if (context.getPackageManager().getPackageInfo(name, 0).getLongVersionCode() < targets.getLong(name)) {
                    return false;
                }
            }
            return true;
        } catch (PackageManager.NameNotFoundException | org.json.JSONException invalid) {
            return false;
        }
    }

    static String report(Context context) {
        SharedPreferences preferences = prefs(context);
        if (pending(context)) return reportText(preferences,
                preferences.getString(PENDING_ISSUE, "TomStore 正等待 Android 回傳批次安裝結果。"), null);
        return preferences.getString(REPORT, null);
    }

    static boolean hasReport(Context context) {
        return pending(context) || prefs(context).contains(REPORT);
    }

    static void recordPreparationResult(Context context, String message) {
        prefs(context).edit().putString(REPORT, message).apply();
    }

    private static String reportText(SharedPreferences preferences, String message, Integer androidStatus) {
        StringBuilder report = new StringBuilder(message);
        if (androidStatus != null) report.append("\nAndroid 狀態碼 ").append(androidStatus);
        try {
            var targets = new JSONObject(preferences.getString(TARGETS, "{}"));
            var packages = targets.keys();
            while (packages.hasNext()) {
                String name = packages.next();
                report.append('\n').append(name).append(" · versionCode ").append(targets.getLong(name));
            }
        } catch (org.json.JSONException invalid) {
            Log.w("TomStore", "Could not read batch report targets", invalid);
        }
        return report.toString();
    }

    static String takeResult(Context context) {
        SharedPreferences preferences = prefs(context);
        String message = preferences.getString(RESULT, null);
        if (message != null) preferences.edit().remove(RESULT).apply();
        return message;
    }

    static PendingIntent confirmation(Context context) {
        int id = prefs(context).getInt(SESSION, -1);
        if (id == -1) return null;
        return PendingIntent.getActivity(context, id, confirmationIntent(context, id),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_ONE_SHOT | PendingIntent.FLAG_NO_CREATE);
    }

    static void cancelConfirmation(Context context) {
        int id = prefs(context).getInt(SESSION, -1);
        if (id == -1) return;
        abandon(context.getPackageManager().getPackageInstaller(), id);
        finish(context, id, "無法開啟 Android 批次安裝確認畫面。", null);
        notifyListener();
    }

    private static Intent confirmationIntent(Context context, int id) {
        return new Intent(context, ConfirmationActivity.class).putExtra(SESSION, id);
    }

    private static Intent nestedIntent(Intent intent) {
        if (Build.VERSION.SDK_INT >= 33) return intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent.class);
        return intent.getParcelableExtra(Intent.EXTRA_INTENT);
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("batch_install", Context.MODE_PRIVATE);
    }

    private static void abandon(PackageInstaller installer, int id) {
        try { installer.abandonSession(id); }
        catch (SecurityException | IllegalArgumentException alreadyClosed) {
            Log.d("TomStore", "Batch install session already closed: " + id);
        }
    }

    private static void finish(Context context, int id, String message, Integer androidStatus) {
        SharedPreferences preferences = prefs(context);
        if (preferences.getInt(SESSION, -1) != id) return;
        PendingIntent pending = confirmation(context);
        if (pending != null) pending.cancel();
        String report = reportText(preferences, message, androidStatus);
        preferences.edit().remove(SESSION).remove(COUNT).remove(TARGETS).remove(PENDING_ISSUE)
                .putString(RESULT, message).putString(REPORT, report).commit();
    }

    private static void notifyListener() {
        if (listener != null) listener.run();
    }

    public static final class ResultReceiver extends BroadcastReceiver {
        @Override public void onReceive(Context context, Intent result) {
            int id = result.getIntExtra(SESSION, -1);
            SharedPreferences preferences = prefs(context);
            if (id == -1 || preferences.getInt(SESSION, -1) != id) return;
            int status = result.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
            if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                Intent confirmation = nestedIntent(result);
                if (confirmation != null) {
                    PendingIntent.getActivity(context, id,
                            confirmationIntent(context, id).putExtra(Intent.EXTRA_INTENT, confirmation),
                            PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_ONE_SHOT | PendingIntent.FLAG_UPDATE_CURRENT);
                } else {
                    abandon(context.getPackageManager().getPackageInstaller(), id);
                    finish(context, id, "Android 未提供批次安裝確認畫面。", status);
                }
                notifyListener();
                return;
            }
            if (status == PackageInstaller.STATUS_SUCCESS) {
                finish(context, id, "批次更新完成，已更新 " + preferences.getInt(COUNT, 0) + " 款 App。", status);
            } else {
                Log.w("TomStore", "Batch install status " + status + ": "
                        + result.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE));
                String message = switch (status) {
                    case PackageInstaller.STATUS_FAILURE_ABORTED -> "已取消批次更新。";
                    case PackageInstaller.STATUS_FAILURE_BLOCKED -> "Android 阻止了批次安裝，請查看系統提示。";
                    case PackageInstaller.STATUS_FAILURE_STORAGE -> "Android 無法完成安裝，請確認可用儲存空間。";
                    case PackageInstaller.STATUS_FAILURE_CONFLICT -> "批次更新與已安裝的 App 衝突，請重新檢查更新。";
                    case PackageInstaller.STATUS_FAILURE_INVALID -> "Android 判定批次更新包含無效的安裝檔。";
                    case PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> "批次更新包含與此裝置不相容的安裝檔。";
                    default -> "Android 未能完成這批更新，請重新檢查更新。";
                };
                finish(context, id, message, status);
            }
            notifyListener();
        }
    }

    public static final class ConfirmationActivity extends Activity {
        @Override protected void onCreate(Bundle saved) {
            super.onCreate(saved);
            int id = getIntent().getIntExtra(SESSION, -1);
            Intent confirmation = nestedIntent(getIntent());
            if (id != -1 && prefs(this).getInt(SESSION, -1) == id && confirmation != null) {
                try {
                    startActivity(confirmation);
                } catch (RuntimeException failure) {
                    Log.w("TomStore", "Could not open batch confirmation", failure);
                    abandon(getPackageManager().getPackageInstaller(), id);
                    BatchInstaller.finish(this, id, "無法開啟 Android 批次安裝確認畫面。", null);
                    notifyListener();
                }
            }
            finish();
        }
    }
}
