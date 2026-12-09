package com.winlator.autogame;

import android.app.DownloadManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.database.Cursor;
import android.net.Uri;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import androidx.core.content.FileProvider;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

// In-app update for WinMaker. On start (if the switch is ON) it
// fetches version.json from the repo; if the version there is newer
// than the installed one, the app shows "புது update வந்துள்ளது"
// and only updates when the user taps Update. The APK downloads
// with DownloadManager into the phone's Downloads folder, then the
// install screen opens. Nothing installs by itself, and no APK
// file has to be downloaded by hand.
public class UpdateChecker {
    public static final String VERSION_URL = "https://raw.githubusercontent.com/surisan1590-cloud/WinMaker/main/version.json";
    public static final String APK_FILE_NAME = "WinMaker.apk";
    private static final String PREFS = "winmaker_update";
    private static final String KEY_AUTO_CHECK = "auto_check";
    private static final String KEY_DOWNLOADED_VERSION = "downloaded_version";
    private static final String FILE_PROVIDER_AUTHORITY = "com.winlator.FileProvider";
    private static final Handler mainHandler = new Handler(Looper.getMainLooper());

    public static class UpdateInfo {
        public int versionCode;
        public String versionName = "";
        public String apkUrl = "";
        public String notes = "";
        public boolean hasUpdate;
    }

    public interface UpdateListener {
        // info is null when the check itself failed (no internet).
        void onResult(UpdateInfo info);
    }

    public interface DownloadListener {
        // Called on the main thread when the update download fails,
        // with the exact reason — never a bare "Download failed".
        void onDownloadFailed(String reason);
    }

    public static boolean isAutoCheckOn(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_AUTO_CHECK, true);
    }

    public static void setAutoCheck(Context context, boolean on) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_AUTO_CHECK, on).apply();
    }

    public static int installedVersionCode(Context context) {
        try {
            PackageInfo info = context.getPackageManager().getPackageInfo(context.getPackageName(), 0);
            return info.versionCode;
        }
        catch (Exception e) {
            return 0;
        }
    }

    public static String installedVersionName(Context context) {
        try {
            PackageInfo info = context.getPackageManager().getPackageInfo(context.getPackageName(), 0);
            return info.versionName != null ? info.versionName : "";
        }
        catch (Exception e) {
            return "";
        }
    }

    public static void check(final Context context, final UpdateListener listener) {
        new Thread(() -> {
            UpdateInfo info = null;
            try {
                HttpURLConnection conn = (HttpURLConnection) new URL(VERSION_URL).openConnection();
                conn.setConnectTimeout(8000);
                conn.setReadTimeout(8000);
                conn.setInstanceFollowRedirects(true);
                if (conn.getResponseCode() == 200) {
                    StringBuilder sb = new StringBuilder();
                    try (InputStream in = conn.getInputStream();
                         BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
                        String line;
                        while ((line = reader.readLine()) != null) sb.append(line);
                    }
                    JSONObject json = new JSONObject(sb.toString());
                    info = new UpdateInfo();
                    info.versionCode = json.optInt("versionCode", 0);
                    info.versionName = json.optString("versionName", "");
                    info.apkUrl = json.optString("apkUrl", "");
                    info.notes = json.optString("notes", "");
                    info.hasUpdate = info.versionCode > installedVersionCode(context) && !info.apkUrl.isEmpty();
                }
                conn.disconnect();
            }
            catch (Exception e) {}
            final UpdateInfo result = info;
            mainHandler.post(() -> listener.onResult(result));
        }).start();
    }

    // Download the update APK with DownloadManager, then open the
    // install screen. If this version was already downloaded, skip
    // the download and install the file directly. When the download
    // fails, the listener (if any) gets the exact reason, so it can
    // stay on screen instead of a bare "Download failed" toast.
    public static void downloadAndInstall(final Context context, final UpdateInfo info) {
        downloadAndInstall(context, info, null);
    }

    public static void downloadAndInstall(final Context context, final UpdateInfo info, final DownloadListener listener) {
        final Context appContext = context.getApplicationContext();
        final File apkFile = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), APK_FILE_NAME);
        final SharedPreferences prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (apkFile.isFile() && prefs.getInt(KEY_DOWNLOADED_VERSION, -1) == info.versionCode) {
            installApk(appContext, apkFile);
            return;
        }
        DownloadManager.Request request = new DownloadManager.Request(Uri.parse(info.apkUrl));
        request.setTitle("WinMaker update");
        request.setDescription("Downloading WinMaker " + info.versionName);
        request.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
        request.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, APK_FILE_NAME);
        request.setMimeType("application/vnd.android.package-archive");
        final DownloadManager manager = (DownloadManager) appContext.getSystemService(Context.DOWNLOAD_SERVICE);
        if (manager == null) {
            reportDownloadFailed(listener, appContext, "the download service is not available on this phone");
            return;
        }
        final long downloadId;
        try {
            downloadId = manager.enqueue(request);
        }
        catch (Exception e) {
            reportDownloadFailed(listener, appContext, "could not start the download: " + (e.getMessage() != null ? e.getMessage() : e.toString()));
            return;
        }
        final BroadcastReceiver receiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context c, Intent intent) {
                if (!DownloadManager.ACTION_DOWNLOAD_COMPLETE.equals(intent.getAction())) return;
                long id = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1);
                if (id != downloadId) return;
                try {
                    appContext.unregisterReceiver(this);
                }
                catch (Exception e) {}
                DownloadManager.Query query = new DownloadManager.Query();
                query.setFilterById(downloadId);
                Cursor cursor = null;
                boolean reported = false;
                try {
                    cursor = manager.query(query);
                    if (cursor != null && cursor.moveToFirst()) {
                        int status = cursor.getInt(cursor.getColumnIndex(DownloadManager.COLUMN_STATUS));
                        if (status == DownloadManager.STATUS_SUCCESSFUL) {
                            prefs.edit().putInt(KEY_DOWNLOADED_VERSION, info.versionCode).apply();
                            mainHandler.post(() -> installApk(appContext, apkFile));
                        }
                        else {
                            reported = true;
                            reportDownloadFailed(listener, appContext, downloadFailReason(cursor));
                        }
                    }
                    else {
                        reported = true;
                        reportDownloadFailed(listener, appContext, "the download finished with no result — try again");
                    }
                }
                catch (Exception e) {
                    if (!reported) {
                        reported = true;
                        reportDownloadFailed(listener, appContext, "could not read the download result — try again");
                    }
                }
                finally {
                    if (cursor != null) cursor.close();
                }
            }
        };
        appContext.registerReceiver(receiver, new IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE));
    }

    // The exact DownloadManager failure reason, as plain words —
    // "Download failed" alone never says what went wrong.
    private static String downloadFailReason(Cursor cursor) {
        if (cursor == null) return "the download finished with no result — try again";
        int reasonIdx = cursor.getColumnIndex(DownloadManager.COLUMN_REASON);
        if (reasonIdx < 0) return "download failed";
        int reason = cursor.getInt(reasonIdx);
        switch (reason) {
            case DownloadManager.ERROR_FILE_ERROR: return "could not write the file (storage problem?)";
            case DownloadManager.ERROR_HTTP_DATA_ERROR: return "the internet broke during the download";
            case DownloadManager.ERROR_TOO_MANY_REDIRECTS: return "too many redirects from the download link";
            case DownloadManager.ERROR_INSUFFICIENT_SPACE: return "not enough space on the phone";
            case DownloadManager.ERROR_DEVICE_NOT_FOUND: return "storage not found";
            case DownloadManager.ERROR_CANNOT_RESUME: return "the download cannot resume";
            case DownloadManager.ERROR_UNHANDLED_HTTP_CODE: return "the server refused the download (HTTP error)";
            case DownloadManager.ERROR_FILE_ALREADY_EXISTS: return "the file already exists";
            default: return "download error " + reason;
        }
    }

    private static void reportDownloadFailed(final DownloadListener listener, final Context appContext, final String reason) {
        if (listener != null) {
            mainHandler.post(() -> listener.onDownloadFailed(reason));
        }
        else {
            mainHandler.post(() -> Toast.makeText(appContext, "Download fail ஆச்சு — மறுபடியும் try பண்ணுங்க", Toast.LENGTH_LONG).show());
        }
    }

    private static void installApk(Context context, File apkFile) {
        try {
            Uri uri = FileProvider.getUriForFile(context, FILE_PROVIDER_AUTHORITY, apkFile);
            Intent intent = new Intent(Intent.ACTION_VIEW);
            intent.setDataAndType(uri, "application/vnd.android.package-archive");
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_GRANT_READ_URI_PERMISSION);
            context.startActivity(intent);
        }
        catch (Exception e) {
            Toast.makeText(context, "Install open ஆகலை — Downloads folder-ல WinMaker.apk-ஐ தட்டுங்க", Toast.LENGTH_LONG).show();
        }
    }
}
