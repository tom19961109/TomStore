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

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

public final class BatchInstaller {
    private static final String SESSION = "session";
    private static final String RESULT = "result";
    private static final String COUNT = "count";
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
            if (!prefs(context).edit().putInt(SESSION, parentId).putInt(COUNT, items.size()).remove(RESULT).commit()) {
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
                prefs(context).edit().remove(SESSION).remove(COUNT).apply();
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
        finish(context, id, "無法開啟 Android 批次安裝確認畫面。");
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

    private static void finish(Context context, int id, String message) {
        SharedPreferences preferences = prefs(context);
        if (preferences.getInt(SESSION, -1) != id) return;
        PendingIntent pending = confirmation(context);
        if (pending != null) pending.cancel();
        preferences.edit().remove(SESSION).remove(COUNT).putString(RESULT, message).commit();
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
                    if (listener != null) listener.run();
                } else {
                    abandon(context.getPackageManager().getPackageInstaller(), id);
                    finish(context, id, "Android 未提供批次安裝確認畫面。");
                }
                return;
            }
            if (status == PackageInstaller.STATUS_SUCCESS) {
                finish(context, id, "批次更新完成，已更新 " + preferences.getInt(COUNT, 0) + " 款 App。");
            } else {
                Log.w("TomStore", "Batch install status " + status + ": "
                        + result.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE));
                finish(context, id, status == PackageInstaller.STATUS_FAILURE_ABORTED
                        ? "已取消批次更新。" : "Android 未能完成這批更新，請重新檢查更新。");
            }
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
                    BatchInstaller.finish(this, id, "無法開啟 Android 批次安裝確認畫面。");
                }
            }
            finish();
        }
    }
}
