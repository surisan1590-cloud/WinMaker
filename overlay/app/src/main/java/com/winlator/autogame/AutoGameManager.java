package com.winlator.autogame;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

import com.winlator.XServerDisplayActivity;
import com.winlator.container.Container;
import com.winlator.container.ContainerManager;
import com.winlator.container.Shortcut;
import com.winlator.core.Callback;
import com.winlator.core.FileUtils;
import com.winlator.core.ZipUtils;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Locale;
import java.util.concurrent.Executors;

// Background work for Auto Games: copy/extract the game zip, create
// the container, copy the game into C:\Games, find the installed exe
// after setup, and launch exes through Winlator's normal path
// (XServerDisplayActivity with container_id + exec_path).
public class AutoGameManager {
    public interface LogListener {
        void onLog(String line);
    }

    private static final Handler mainHandler = new Handler(Looper.getMainLooper());

    public static void runOnUi(Runnable r) {
        mainHandler.post(r);
    }

    public static void runBackground(Runnable r) {
        Executors.newSingleThreadExecutor().execute(r);
    }

    public static void log(LogListener log, String line) {
        if (log != null) mainHandler.post(() -> log.onLog(line));
    }

    // Free space on the storage that holds dir, in bytes (-1 if unknown).
    // The games dir and the containers live on the same phone storage,
    // so this is the number the free-space check uses.
    public static long getFreeSpaceBytes(File dir) {
        try {
            return dir.getFreeSpace();
        }
        catch (Exception e) {
            return -1;
        }
    }

    // "11.9 GB", "850 MB", "24 KB" — for the status line.
    public static String formatSize(long bytes) {
        if (bytes < 0) return "?";
        if (bytes >= 1024L * 1024L * 1024L) {
            return String.format(Locale.US, "%.1f GB", bytes / (1024.0 * 1024.0 * 1024.0));
        }
        if (bytes >= 1024L * 1024L) {
            return String.format(Locale.US, "%.0f MB", bytes / (1024.0 * 1024.0));
        }
        if (bytes >= 1024L) return (bytes / 1024L) + " KB";
        return bytes + " B";
    }

    public static File getGamesDir(Context context) {
        File dir = new File(context.getExternalFilesDir(null), "autogames");
        if (!dir.isDirectory()) dir.mkdirs();
        return dir;
    }

    // Copy the picked zip (content:// or file://) into our own folder.
    public static void copyZipToStorage(final Context context, final Uri uri, final String fileName, final LogListener log, final Callback<File> callback) {
        runBackground(() -> {
            File dest = new File(getGamesDir(context), fileName);
            try (InputStream in = context.getContentResolver().openInputStream(uri);
                 OutputStream out = new FileOutputStream(dest)) {
                if (in == null) {
                    runOnUi(() -> callback.call(null));
                    return;
                }
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
                log(log, "Zip saved: " + dest.getName() + " (" + (dest.length() / 1024 / 1024) + " MB)");
                runOnUi(() -> callback.call(dest));
            }
            catch (Exception e) {
                log(log, "Could not copy zip: " + e.getMessage());
                runOnUi(() -> callback.call(null));
            }
        });
    }

    public static void extractZip(final File zipFile, final File destDir, final LogListener log, final Callback<Boolean> callback) {
        runBackground(() -> {
            if (destDir.isDirectory()) FileUtils.delete(destDir);
            destDir.mkdirs();
            boolean ok = ZipUtils.extract(zipFile, destDir);
            log(log, ok ? "Extracted OK" : "Extract failed — bad zip?");
            runOnUi(() -> callback.call(ok));
        });
    }

    public static ArrayList<File> findExes(File dir) {
        ArrayList<File> out = new ArrayList<>();
        findExes(dir, out);
        return out;
    }

    private static void findExes(File dir, ArrayList<File> out) {
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            if (f.isDirectory()) {
                if (!f.getName().startsWith(".")) findExes(f, out);
            }
            else if (f.getName().toLowerCase().endsWith(".exe")) {
                out.add(f);
            }
        }
    }

    // Best setup exe: prefer setup/install names, prefer shallow paths.
    public static File pickSetupExe(ArrayList<File> exes) {
        File best = null;
        int bestScore = Integer.MIN_VALUE;
        for (File exe : exes) {
            String n = exe.getName().toLowerCase();
            int score = 0;
            if (n.contains("setup")) score += 10;
            if (n.contains("install")) score += 10;
            if (n.startsWith("setup")) score += 5;
            score -= exe.getAbsolutePath().split("/").length;
            if (score > bestScore) {
                bestScore = score;
                best = exe;
            }
        }
        return best;
    }

    public static void createContainerForGame(final Context context, final GameSpec spec, final String containerName, final LogListener log, final Callback<Container> callback) {
        log(log, "Creating container (" + spec.name + ")... this takes a while");
        ContainerManager manager = new ContainerManager(context);
        manager.createContainerAsync(spec.toContainerData(containerName), (container) -> {
            if (container == null) log(log, "Container failed — not enough free space?");
            else log(log, "Container #" + container.id + " ready");
            callback.call(container);
        });
    }

    public static void copyGameIntoContainer(final File gameDir, final Container container, final String gameName, final LogListener log, final Callback<Boolean> callback) {
        runBackground(() -> {
            File dest = new File(container.getRootDir(), ".wine/drive_c/Games/" + gameName);
            boolean ok = FileUtils.copy(gameDir, dest);
            log(log, ok ? "Game files copied to C:\\Games\\" + gameName : "Copy into container failed");
            runOnUi(() -> callback.call(ok));
        });
    }

    public static void launchExe(Activity activity, Container container, String unixExePath) {
        Intent intent = new Intent(activity, XServerDisplayActivity.class);
        intent.putExtra("container_id", container.id);
        intent.putExtra("exec_path", unixExePath);
        activity.startActivity(intent);
    }

    // Find the game's exe after the installer ran:
    // 1) shortcuts the installer made (Start Menu / Desktop),
    // 2) the game's own folder under C:\Games,
    // 3) Program Files with a matching name.
    // Setup/uninstall exes are never picked as the game. When several
    // real game exes exist, the one whose name matches the game wins;
    // otherwise the biggest one (the main exe is usually largest).
    public static String findInstalledExe(Context context, Container container, String gameName) {
        String want = gameName.toLowerCase().replaceAll("[^a-z0-9]", "");
        try {
            ContainerManager manager = new ContainerManager(context);
            ArrayList<Shortcut> shortcuts = manager.loadShortcuts(null);
            for (Shortcut s : shortcuts) {
                if (s.container == null || s.container.id != container.id) continue;
                if (s.path == null || s.path.isEmpty()) continue;
                String sname = s.name.toLowerCase().replaceAll("[^a-z0-9]", "");
                if (!sname.isEmpty() && (want.contains(sname) || sname.contains(want))) {
                    String unix = dosToUnix(container, s.path);
                    if (unix != null && new File(unix).isFile() && !isHelperExe(unix)) return unix;
                }
            }
        }
        catch (Exception e) {}

        File driveC = new File(container.getRootDir(), ".wine/drive_c");
        File gameDir = new File(driveC, "Games/" + gameName);
        if (gameDir.isDirectory()) {
            File best = pickGameExe(findExes(gameDir), want);
            if (best != null) return best.getPath();
        }

        for (String sub : new String[]{"Program Files", "Program Files (x86)"}) {
            File dir = new File(driveC, sub);
            if (!dir.isDirectory()) continue;
            // A folder named like the game holds the game: its main exe.
            File[] subs = dir.listFiles();
            if (subs != null) {
                for (File f : subs) {
                    if (!f.isDirectory()) continue;
                    String n = f.getName().toLowerCase().replaceAll("[^a-z0-9]", "");
                    if (!n.isEmpty() && (want.contains(n) || n.contains(want))) {
                        File best = pickGameExe(findExes(f), want);
                        if (best != null) return best.getPath();
                    }
                }
            }
            // Otherwise any exe whose name matches the game.
            ArrayList<File> exes = new ArrayList<>();
            collectExes(dir, exes, 3);
            for (File exe : exes) {
                if (isHelperExe(exe.getName())) continue;
                String base = exe.getName().toLowerCase().replace(".exe", "").replaceAll("[^a-z0-9]", "");
                if (!base.isEmpty() && (want.contains(base) || base.contains(want))) return exe.getPath();
            }
        }
        return null;
    }

    // The game's main exe from a list: a name match wins, otherwise
    // the biggest non-helper exe (the main exe is usually largest).
    public static File pickGameExe(ArrayList<File> exes, String wantNorm) {
        File largest = null;
        for (File exe : exes) {
            if (isHelperExe(exe.getName())) continue;
            String base = exe.getName().toLowerCase().replace(".exe", "").replaceAll("[^a-z0-9]", "");
            if (!base.isEmpty() && (wantNorm.contains(base) || base.contains(wantNorm))) return exe;
            if (largest == null || exe.length() > largest.length()) largest = exe;
        }
        return largest;
    }

    // Uninstall a game: delete its installed files from the container
    // (C:\Games\<name>, matching Program Files folders, matching
    // desktop shortcuts), its extracted folder and its archive copy
    // on the phone — and, only when no other stored game uses the
    // same container, the container itself. Other games are never
    // touched. The store entry is removed by the caller afterwards.
    public static void uninstallGame(final Context context, final AutoGameStore.Game game, final boolean containerShared, final LogListener log, final Callback<Boolean> callback) {
        runBackground(() -> {
            Container container = null;
            if (game.containerId > 0) {
                try {
                    container = new ContainerManager(context).getContainerById(game.containerId);
                }
                catch (Exception e) {}
            }
            if (container != null) {
                File driveC = new File(container.getRootDir(), ".wine/drive_c");
                deleteQuietly(new File(driveC, "Games/" + game.name), log, "game folder");
                String want = game.name.toLowerCase().replaceAll("[^a-z0-9]", "");
                for (String sub : new String[]{"Program Files", "Program Files (x86)"}) {
                    File dir = new File(driveC, sub);
                    if (!dir.isDirectory()) continue;
                    File[] subs = dir.listFiles();
                    if (subs == null) continue;
                    for (File f : subs) {
                        if (!f.isDirectory()) continue;
                        String n = f.getName().toLowerCase().replaceAll("[^a-z0-9]", "");
                        if (!n.isEmpty() && (want.contains(n) || n.contains(want))) {
                            deleteQuietly(f, log, "program folder");
                        }
                    }
                }
                deleteMatchingDesktopShortcuts(container, game, log);
            }
            // Staging folder + archive copy on the phone.
            deleteQuietly(new File(getGamesDir(context), game.name + "_extracted"), log, "extracted files");
            if (game.zipName != null && !game.zipName.isEmpty()) {
                deleteQuietly(new File(getGamesDir(context), game.zipName), log, "game archive");
            }
            final Container containerToRemove = (!containerShared && container != null) ? container : null;
            if (containerToRemove != null) {
                // Upstream removeContainerAsync builds a Handler on the
                // calling thread, so call it from the UI thread.
                runOnUi(() -> new ContainerManager(context).removeContainerAsync(containerToRemove, () -> {
                    log(log, "Container #" + game.containerId + " removed (only this game used it)");
                    callback.call(true);
                }));
            }
            else {
                runOnUi(() -> callback.call(true));
            }
        });
    }

    private static void deleteQuietly(File f, LogListener log, String what) {
        if (f == null || !f.exists()) return;
        FileUtils.delete(f);
        if (!f.exists()) log(log, "Deleted " + what + ": " + f.getName());
        else log(log, "Could not delete " + what + ": " + f.getName());
    }

    // Desktop (.desktop) shortcuts whose name matches the game, so a
    // dead shortcut is not left behind after uninstall.
    private static void deleteMatchingDesktopShortcuts(Container container, AutoGameStore.Game game, LogListener log) {
        String want = game.name.toLowerCase().replaceAll("[^a-z0-9]", "");
        File usersDir = new File(container.getRootDir(), ".wine/drive_c/users");
        File[] users = usersDir.listFiles();
        if (users == null) return;
        for (File user : users) {
            if (!user.isDirectory()) continue;
            File desktop = new File(user, "Desktop");
            File[] files = desktop.listFiles();
            if (files == null) continue;
            for (File f : files) {
                if (!f.getName().toLowerCase().endsWith(".desktop")) continue;
                String n = f.getName().toLowerCase().replace(".desktop", "").replaceAll("[^a-z0-9]", "");
                if (!n.isEmpty() && (want.contains(n) || n.contains(want))) {
                    deleteQuietly(f, log, "desktop shortcut");
                }
            }
        }
    }

    private static void collectExes(File dir, ArrayList<File> out, int depth) {
        if (depth < 0) return;
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            if (f.isDirectory()) collectExes(f, out, depth - 1);
            else if (f.getName().toLowerCase().endsWith(".exe")) out.add(f);
        }
    }

    private static boolean isHelperExe(String name) {
        String n = name.toLowerCase();
        return n.contains("setup") || n.contains("install") || n.contains("uninstall") || n.contains("unins")
            || n.contains("update") || n.contains("config");
    }

    private static String dosToUnix(Container container, String dosPath) {
        if (dosPath == null) return null;
        String p = dosPath.trim();
        if (p.length() >= 2 && p.charAt(1) == ':') p = p.substring(2);
        p = p.replace("\\", "/");
        File driveC = new File(container.getRootDir(), ".wine/drive_c");
        File f = new File(driveC, p.startsWith("/") ? p.substring(1) : p);
        return f.getPath();
    }
}
