package com.winlator.autogame;

import android.app.AlertDialog;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.winlator.MainActivity;
import com.winlator.container.Container;
import com.winlator.container.ContainerManager;
import com.winlator.container.Drive;
import com.winlator.core.AppUtils;
import com.winlator.core.Callback;
import com.winlator.core.FileUtils;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;

// Auto Games: add a PC game (ZIP, RAR, 7z or an unpacked folder),
// the app extracts it, finds the container setup that fits this
// game and this phone by itself, installs it and plays it with one
// tap. If a game does not work after install, "Container Search"
// looks up a better container setup online or detects it from the
// game files and applies it. The user is never asked to pick a
// profile or name the game. Every step and every failure stays on
// screen in the status line + log — never only a vanishing toast.
// Each installed game is a shortcut on this screen: tap it (or
// "Start Game") and it launches straight into its container — no
// digging through files or the Windows desktop. Long-press a game
// to uninstall it (game files deleted, entry removed). The Drives
// section lists C: (installed games) and D: (Downloads) inside
// the container — tap a file to play it, no desktop needed. When
// the screen opens and the phone is online, the app itself finds
// and applies the right container setup for games that are not
// working yet. If an update download fails, the exact reason
// stays on screen and "Download in Chrome" opens the same APK
// link in the browser.
public class AutoGamesFragment extends Fragment {
    private LinearLayout gamesLayout;
    private LinearLayout drivesLayout;
    private TextView logView;
    private TextView statusView;
    private TextView updateStatusView;
    private TextView updateVersionView;
    private Button chromeDownloadButton;
    private UpdateChecker.UpdateInfo pendingUpdateInfo;
    private AutoGameStore store;
    private DeviceSpecs deviceSpecs;
    private final StringBuilder logText = new StringBuilder();
    private boolean busy = false;
    // Drives expanded by key ("C:<game>", "C:<game>:<folder>",
    // "D:<containerId>", "D:<containerId>:<folder>") — kept across
    // refreshes so an open drive stays open.
    private final HashSet<String> expandedDriveKeys = new HashSet<>();
    // Games the automatic container update already tried this
    // session, so opening the screen again does not re-apply the
    // same setup. Cleared for a game when it is removed.
    private final HashSet<String> autoUpdatedGames = new HashSet<>();

    // Pending install state, kept while the user picks the setup exe.
    private AutoGameStore.Game pendingGame;
    private File pendingExtractDir;
    private GameSpec pendingSpec;

    @Nullable
    @Override
    public View onCreateView(LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        if (getActivity() == null) return null;
        store = new AutoGameStore(getActivity());
        deviceSpecs = DeviceSpecs.read(getActivity());

        ScrollView scroll = new ScrollView(getActivity());
        LinearLayout root = new LinearLayout(getActivity());
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(16);
        root.setPadding(pad, pad, pad, pad);
        scroll.addView(root);

        TextView title = new TextView(getActivity());
        title.setText("Auto Games");
        title.setTextSize(22);
        title.setTypeface(null, Typeface.BOLD);
        root.addView(title);

        TextView subtitle = new TextView(getActivity());
        subtitle.setText("Game zip, RAR, 7z or folder-ஐ add பண்ணுங்க — app தானாவே install பண்ணி play பண்ண வைக்கும்.");
        subtitle.setTextSize(14);
        root.addView(subtitle);

        // Persistent status line: what is happening right now.
        // Errors stay here too, so the user always knows what happened.
        statusView = new TextView(getActivity());
        statusView.setText("Ready.");
        statusView.setTextSize(14);
        statusView.setTypeface(null, Typeface.BOLD);
        root.addView(statusView);

        TextView deviceView = new TextView(getActivity());
        deviceView.setText("Phone: " + deviceSpecs.summary());
        deviceView.setTextSize(13);
        deviceView.setTypeface(null, Typeface.ITALIC);
        root.addView(deviceView);

        Button addButton = new Button(getActivity());
        addButton.setText("Add Game (ZIP / RAR / 7z)");
        addButton.setOnClickListener((v) -> pickArchiveFile());
        root.addView(addButton);

        Button addFolderButton = new Button(getActivity());
        addFolderButton.setText("Add Game Folder");
        addFolderButton.setOnClickListener((v) -> pickGameFolder());
        root.addView(addFolderButton);

        TextView gamesLabel = new TextView(getActivity());
        gamesLabel.setText("My Games");
        gamesLabel.setTextSize(17);
        gamesLabel.setTypeface(null, Typeface.BOLD);
        root.addView(gamesLabel);

        TextView gamesHint = new TextView(getActivity());
        gamesHint.setText("Tap a game to play it. Long-press a game to uninstall it.");
        gamesHint.setTextSize(13);
        gamesHint.setTypeface(null, Typeface.ITALIC);
        root.addView(gamesHint);

        gamesLayout = new LinearLayout(getActivity());
        gamesLayout.setOrientation(LinearLayout.VERTICAL);
        root.addView(gamesLayout);

        // Drives: C: and D: inside the container, Android-style —
        // tap a drive to see its games, tap a game file to play it.
        // No digging through the Windows desktop.
        TextView drivesLabel = new TextView(getActivity());
        drivesLabel.setText("Drives");
        drivesLabel.setTextSize(17);
        drivesLabel.setTypeface(null, Typeface.BOLD);
        root.addView(drivesLabel);

        TextView drivesHint = new TextView(getActivity());
        drivesHint.setText("C: and D: inside the container — tap a drive to see its games, tap a game file to play it. No Windows desktop needed.");
        drivesHint.setTextSize(13);
        drivesHint.setTypeface(null, Typeface.ITALIC);
        root.addView(drivesHint);

        drivesLayout = new LinearLayout(getActivity());
        drivesLayout.setOrientation(LinearLayout.VERTICAL);
        root.addView(drivesLayout);

        TextView logLabel = new TextView(getActivity());
        logLabel.setText("Log");
        logLabel.setTextSize(17);
        logLabel.setTypeface(null, Typeface.BOLD);
        root.addView(logLabel);

        logView = new TextView(getActivity());
        logView.setTextSize(12);
        logView.setTypeface(Typeface.MONOSPACE);
        root.addView(logView);

        TextView updateLabel = new TextView(getActivity());
        updateLabel.setText("Update");
        updateLabel.setTextSize(17);
        updateLabel.setTypeface(null, Typeface.BOLD);
        root.addView(updateLabel);

        updateVersionView = new TextView(getActivity());
        updateVersionView.setTextSize(13);
        updateVersionView.setText("Installed: WinMaker " + UpdateChecker.installedVersionName(getActivity()));
        root.addView(updateVersionView);

        Switch updateSwitch = new Switch(getActivity());
        updateSwitch.setText("Auto update check");
        updateSwitch.setChecked(UpdateChecker.isAutoCheckOn(getActivity()));
        updateSwitch.setOnCheckedChangeListener((button, checked) -> {
            if (getActivity() == null) return;
            UpdateChecker.setAutoCheck(getActivity(), checked);
        });
        root.addView(updateSwitch);

        Button checkButton = new Button(getActivity());
        checkButton.setText("Check for update");
        checkButton.setOnClickListener((v) -> checkForUpdate(true));
        root.addView(checkButton);

        updateStatusView = new TextView(getActivity());
        updateStatusView.setTextSize(13);
        root.addView(updateStatusView);

        // Fallback when the in-app download fails: the same APK link
        // in Chrome, so the update can still be downloaded by hand.
        // Enabled only while an update is known (see checkForUpdate).
        chromeDownloadButton = new Button(getActivity());
        chromeDownloadButton.setText("Download in Chrome");
        chromeDownloadButton.setEnabled(false);
        chromeDownloadButton.setOnClickListener((v) -> {
            if (pendingUpdateInfo != null) openChromeDownload(pendingUpdateInfo);
        });
        root.addView(chromeDownloadButton);

        log("Auto Games ready. Phone tier: " + deviceSpecs.tierName() + ".");
        refreshGames();
        if (UpdateChecker.isAutoCheckOn(getActivity())) checkForUpdate(false);
        return scroll;
    }

    @Override
    public void onResume() {
        super.onResume();
        // The user may have just finished a game installer. Look for
        // the installed exe of every game that was installing.
        if (getActivity() == null) return;
        final android.content.Context appContext = getActivity().getApplicationContext();
        final ArrayList<AutoGameStore.Game> games = store.loadGames();
        for (final AutoGameStore.Game game : games) {
            // Installing: the installer just finished (or is still
            // running). Ready but no exe yet: the exe was never found.
            // In both cases look for the installed exe now.
            boolean needsExe = "Installing".equals(game.status)
                || ("Ready".equals(game.status) && (game.exePath == null || game.exePath.isEmpty()));
            if (!needsExe || game.containerId <= 0) continue;
            final AutoGameStore.Game g = game;
            AutoGameManager.runBackground(() -> {
                Container container = new ContainerManager(appContext).getContainerById(g.containerId);
                if (container == null) return;
                String exe = AutoGameManager.findInstalledExe(appContext, container, g.name);
                if (exe != null && !exe.equals(g.exePath)) {
                    g.exePath = exe;
                    g.status = "Ready";
                    store.saveGame(g);
                    log("Game ready: " + g.name + " (" + new File(exe).getName() + ")");
                    runOnUi(this::refreshGames);
                }
            });
        }
        // Internet is on (or just came back): the app itself finds
        // the right container setup for games that are not working
        // yet and applies it. Ready games are never touched.
        autoUpdateContainers();
    }

    private void refreshGames() {
        if (getActivity() == null || gamesLayout == null) return;
        gamesLayout.removeAllViews();
        ArrayList<AutoGameStore.Game> games = store.loadGames();
        if (games.isEmpty()) {
            TextView empty = new TextView(getActivity());
            empty.setText("No games yet. Tap \"Add Game\".");
            empty.setTextSize(14);
            gamesLayout.addView(empty);
            return;
        }
        for (AutoGameStore.Game game : games) {
            gamesLayout.addView(buildGameRow(game));
        }
        refreshDrives();
    }

    private View buildGameRow(final AutoGameStore.Game game) {
        LinearLayout row = new LinearLayout(getActivity());
        row.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(8);
        row.setPadding(0, pad, 0, pad);

        // The row itself is the game shortcut: tap it and the game
        // starts straight in its container — no file digging, no
        // Windows desktop first. Long-press opens Uninstall.
        row.setOnClickListener((v) -> playGame(game));
        row.setOnLongClickListener((v) -> {
            showUninstallMenu(game);
            return true;
        });

        TextView nameView = new TextView(getActivity());
        nameView.setText(game.name + (game.specName.isEmpty() ? "" : "  (" + game.specName + ")"));
        nameView.setTextSize(16);
        nameView.setTypeface(null, Typeface.BOLD);
        row.addView(nameView);

        TextView statusView = new TextView(getActivity());
        String status = game.status;
        if (game.containerId > 0) status += "  •  Container #" + game.containerId;
        if (game.exePath != null && !game.exePath.isEmpty()) status += "  •  " + new File(game.exePath).getName();
        statusView.setText(status);
        statusView.setTextSize(13);
        row.addView(statusView);

        // Installed files: every .exe in the game's folder inside
        // its container (C:\Games\<name>), so the setup exe can be
        // tapped again and the game exe picked without digging
        // through the desktop. Scanned in the background.
        LinearLayout exeLayout = new LinearLayout(getActivity());
        exeLayout.setOrientation(LinearLayout.VERTICAL);
        row.addView(exeLayout);
        if (game.containerId > 0) {
            TextView scanningView = new TextView(getActivity());
            scanningView.setText("Looking for installed files…");
            scanningView.setTextSize(12);
            exeLayout.addView(scanningView);
            loadExeList(game, exeLayout);
        }
        else {
            TextView noContainerView = new TextView(getActivity());
            noContainerView.setText("No container yet — tap Install first.");
            noContainerView.setTextSize(12);
            exeLayout.addView(noContainerView);
        }

        LinearLayout buttons = new LinearLayout(getActivity());
        buttons.setOrientation(LinearLayout.HORIZONTAL);

        Button installButton = smallButton("Install");
        installButton.setEnabled(!busy && !"Installing".equals(game.status));
        installButton.setOnClickListener((v) -> installGame(game));
        buttons.addView(installButton);

        Button playButton = smallButton("▶ Start Game");
        playButton.setEnabled(!busy && game.containerId > 0);
        playButton.setOnClickListener((v) -> playGame(game));
        buttons.addView(playButton);

        Button searchButton = smallButton("Container Search");
        searchButton.setEnabled(!busy);
        searchButton.setOnClickListener((v) -> containerSearch(game));
        buttons.addView(searchButton);

        Button deleteButton = smallButton("Delete");
        deleteButton.setEnabled(!busy);
        deleteButton.setOnClickListener((v) -> {
            autoUpdatedGames.remove(game.name);
            for (String k : new ArrayList<>(expandedDriveKeys)) {
                if (k.startsWith("C:" + game.name)) expandedDriveKeys.remove(k);
            }
            store.removeGame(game.name);
            log("Removed: " + game.name + " (its container stays in the Containers tab)");
            refreshGames();
        });
        buttons.addView(deleteButton);

        row.addView(buttons);
        return row;
    }

    // Shortcut exe list: every .exe in the game's installed folder
    // (C:\Games\<name> inside its container). Tapping a setup /
    // install exe runs the installer; tapping a game exe plays it
    // (and remembers it as the game's exe, so Start Game uses it).
    // Scanned in the background; the row updates when it finishes.
    private void loadExeList(final AutoGameStore.Game game, final LinearLayout exeLayout) {
        if (getActivity() == null) return;
        final android.content.Context appContext = getActivity().getApplicationContext();
        AutoGameManager.runBackground(() -> {
            Container container = null;
            ArrayList<File> exes = new ArrayList<>();
            try {
                container = new ContainerManager(appContext).getContainerById(game.containerId);
                if (container != null) {
                    File gameDir = new File(container.getRootDir(), ".wine/drive_c/Games/" + game.name);
                    if (gameDir.isDirectory()) exes = AutoGameManager.findExes(gameDir);
                }
            }
            catch (Exception e) {
                exes = new ArrayList<>();
            }
            final Container foundContainer = container;
            final ArrayList<File> foundExes = exes;
            runOnUi(() -> {
                if (getActivity() == null || exeLayout == null) return;
                exeLayout.removeAllViews();
                if (foundContainer == null || foundExes.isEmpty()) {
                    TextView none = new TextView(getActivity());
                    none.setText("No .exe files here yet — finish the setup first.");
                    none.setTextSize(12);
                    exeLayout.addView(none);
                    return;
                }
                for (File exe : foundExes) {
                    Button exeButton = smallButton(exe.getName());
                    final File exeFile = exe;
                    exeButton.setOnClickListener((v) -> launchGameExe(game, foundContainer, exeFile));
                    exeLayout.addView(exeButton);
                }
            });
        });
    }

    // Long-press menu: Uninstall deletes the game's files and
    // removes it from My Games; Cancel does nothing.
    private void showUninstallMenu(final AutoGameStore.Game game) {
        if (getActivity() == null) return;
        new AlertDialog.Builder(getActivity())
            .setTitle("Uninstall " + game.name + "?")
            .setMessage("Delete the game files and remove it from My Games?")
            .setPositiveButton("Uninstall", (dialog, which) -> doUninstall(game))
            .setNegativeButton("Cancel", null)
            .show();
    }

    private void doUninstall(final AutoGameStore.Game game) {
        if (getActivity() == null || busy) return;
        busy = true;
        refreshGames();
        setStatus("Uninstalling " + game.name + "…");
        final android.content.Context appContext = getActivity().getApplicationContext();
        // The container goes too, but only when no other game uses it.
        boolean shared = false;
        for (AutoGameStore.Game g : store.loadGames()) {
            if (!g.name.equals(game.name) && g.containerId > 0 && g.containerId == game.containerId) {
                shared = true;
                break;
            }
        }
        final boolean containerShared = shared;
        AutoGameManager.uninstallGame(appContext, game, containerShared, this::log, (ok) -> {
            busy = false;
            autoUpdatedGames.remove(game.name);
            store.removeGame(game.name);
            setStatus("Uninstalled: " + game.name);
            refreshGames();
        });
    }

    private Button smallButton(String text) {
        Button button = new Button(getActivity());
        button.setText(text);
        button.setTextSize(12);
        int pad = dp(6);
        button.setPadding(pad, pad, pad, pad);
        return button;
    }

    // True when the phone has at least `need` bytes free. On failure
    // the reason stays on screen (status + log), never just a toast.
    private boolean hasFreeSpace(long need) {
        if (getActivity() == null) return true;
        long free = AutoGameManager.getFreeSpaceBytes(AutoGameManager.getGamesDir(getActivity()));
        if (free < 0) {
            log("Free space unknown — continuing anyway.");
            return true;
        }
        if (free < need) {
            setStatus("Not enough free space — this game needs about " + AutoGameManager.formatSize(need)
                + " free, but the phone has " + AutoGameManager.formatSize(free)
                + " free. Free up space or use a smaller game.");
            return false;
        }
        return true;
    }

    private void pickArchiveFile() {
        if (getActivity() == null || busy) return;
        MainActivity activity = (MainActivity) getActivity();
        activity.setOpenFileCallback((uri) -> {
            if (uri != null) onArchivePicked(uri);
        });
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        activity.startActivityForResult(intent, MainActivity.OPEN_FILE_REQUEST_CODE);
    }

    private void pickGameFolder() {
        if (getActivity() == null || busy) return;
        MainActivity activity = (MainActivity) getActivity();
        activity.setOpenFolderCallback((uri) -> {
            if (uri != null) onFolderPicked(uri);
        });
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        activity.startActivityForResult(intent, MainActivity.OPEN_GAME_FOLDER_REQUEST_CODE);
    }

    private void onArchivePicked(Uri uri) {
        if (getActivity() == null) return;
        String fileName = getDisplayName(uri);
        if (fileName == null || fileName.isEmpty()) {
            setStatus("Could not read that file — pick it again.");
            return;
        }
        String kind = ArchiveExtractor.archiveKind(fileName);
        if (kind == null) {
            setStatus("That file is not a ZIP, RAR or 7z file — pick a .zip, .rar or .7z file, or use Add Game Folder.");
            return;
        }
        // Free space: archive copy (1x) + extract (1x) + container copy (1x).
        long size = ArchiveExtractor.querySize(getActivity(), uri);
        long need = size > 0 ? size * 3 : 2L * 1024 * 1024 * 1024;
        if (!hasFreeSpace(need)) return;
        String gameName = fileName;
        int dot = gameName.lastIndexOf('.');
        if (dot > 0) gameName = gameName.substring(0, dot);
        gameName = gameName.replace('_', ' ').replace('-', ' ').replace('.', ' ').trim();
        if (gameName.isEmpty()) gameName = "Game";

        final AutoGameStore.Game game = new AutoGameStore.Game();
        game.name = gameName;
        game.zipName = fileName;
        game.sourceKind = kind;
        game.status = "Added";
        store.saveGame(game);
        refreshGames();

        setStatus("Copying " + fileName + "…");
        busy = true;
        refreshGames();
        AutoGameManager.copyZipToStorage(getActivity(), uri, fileName, this::log, (archiveFile) -> {
            busy = false;
            refreshGames();
            if (archiveFile == null) {
                setStatus("Could not read that file — pick it again.");
                return;
            }
            extractArchiveAndContinue(game, archiveFile);
        });
    }

    private void onFolderPicked(Uri treeUri) {
        if (getActivity() == null) return;
        try {
            getActivity().getContentResolver().takePersistableUriPermission(treeUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION);
        }
        catch (Exception e) {}
        ArchiveExtractor.FolderInfo info = ArchiveExtractor.inspectFolder(getActivity(), treeUri);
        String folderName = info.name;
        if (folderName == null || folderName.isEmpty()) folderName = "Game";
        // A folder needs one copy into the container + room to create it.
        long need = info.sizeBytes > 0 ? info.sizeBytes + 1024L * 1024 * 1024 : 2L * 1024 * 1024 * 1024;
        if (!hasFreeSpace(need)) return;
        String gameName = folderName.replace('_', ' ').replace('-', ' ').replace('.', ' ').trim();
        if (gameName.isEmpty()) gameName = "Game";

        final AutoGameStore.Game game = new AutoGameStore.Game();
        game.name = gameName;
        game.zipName = folderName;
        game.sourceKind = "folder";
        game.status = "Added";
        store.saveGame(game);
        refreshGames();

        final android.content.Context appContext = getActivity().getApplicationContext();
        final File extractDir = new File(AutoGameManager.getGamesDir(getActivity()), game.name + "_extracted");
        setStatus("Copying game folder (" + info.fileCount + " files)…");
        busy = true;
        refreshGames();
        AutoGameManager.runBackground(() -> {
            ArchiveExtractor.Result result = ArchiveExtractor.copyFolderTree(appContext, treeUri, extractDir);
            runOnUi(() -> {
                busy = false;
                refreshGames();
                if (!result.ok) {
                    setStatus(result.error);
                    return;
                }
                onFilesReady(game, extractDir);
            });
        });
    }

    private void extractArchiveAndContinue(final AutoGameStore.Game game, final File archiveFile) {
        final File extractDir = new File(AutoGameManager.getGamesDir(getActivity()), game.name + "_extracted");
        setStatus("Extracting " + archiveFile.getName() + "…");
        busy = true;
        refreshGames();
        AutoGameManager.runBackground(() -> {
            ArchiveExtractor.Result result = ArchiveExtractor.extractArchive(archiveFile, extractDir);
            runOnUi(() -> {
                busy = false;
                refreshGames();
                if (!result.ok) {
                    setStatus(result.error);
                    return;
                }
                onFilesReady(game, extractDir);
            });
        });
    }

    private void onFilesReady(final AutoGameStore.Game game, final File extractDir) {
        ArrayList<File> exes = AutoGameManager.findExes(extractDir);
        if (exes.isEmpty()) {
            setStatus("No .exe found in these game files.");
            return;
        }
        pendingGame = game;
        pendingExtractDir = extractDir;
        if (exes.size() == 1) {
            onSetupExePicked(exes.get(0));
        }
        else {
            File preferred = AutoGameManager.pickSetupExe(exes);
            if (preferred != null && (preferred.getName().toLowerCase().contains("setup") || preferred.getName().toLowerCase().contains("install"))) {
                onSetupExePicked(preferred);
            }
            else {
                showExePicker("Pick the setup file", exes, (exe) -> onSetupExePicked(exe));
            }
        }
    }

    private void showExePicker(String title, final ArrayList<File> exes, final OnExePicked listener) {
        if (getActivity() == null) return;
        String[] names = new String[exes.size()];
        for (int i = 0; i < exes.size(); i++) names[i] = exes.get(i).getName();
        new AlertDialog.Builder(getActivity())
            .setTitle(title)
            .setItems(names, (dialog, which) -> listener.onPicked(exes.get(which)))
            .setNegativeButton("Cancel", null)
            .show();
    }

    private interface OnExePicked {
        void onPicked(File exe);
    }

    private void onSetupExePicked(final File setupExe) {
        if (getActivity() == null || pendingGame == null) return;
        final AutoGameStore.Game game = pendingGame;
        final File extractDir = pendingExtractDir;
        game.setupPath = setupExe.getName();
        log("Setup file: " + setupExe.getName());
        setStatus("Finding the best container for this game…");
        GameSpecLookup.lookup(game.name, (spec) -> {
            if (getActivity() == null) return;
            if (spec != null) {
                log("Found preset: " + spec.name + " — " + spec.notes);
                pendingSpec = spec;
            }
            else {
                // No preset and no game name needed: detect the
                // graphics API from the game files themselves.
                GameApiDetector.Api api = GameApiDetector.detectApi(extractDir);
                pendingSpec = GameApiDetector.detect(extractDir, deviceSpecs.tier());
                if (api != GameApiDetector.Api.UNKNOWN) {
                    log("No preset online — detected " + api + " — using " + pendingSpec.name);
                }
                else {
                    log("No preset online and no graphics clues found — using phone default: " + pendingSpec.name);
                }
            }
            // The container is built for THIS game by the app itself:
            // the picked profile is lowered to what this phone can
            // handle (resolution, Box64 preset) before the container
            // is created. Nothing is picked by hand.
            pendingSpec = autoSpec(pendingSpec);
            runOnUi(() -> installWithSpec(game, extractDir, setupExe, pendingSpec));
        });
    }

    private void installWithSpec(final AutoGameStore.Game game, final File extractDir, final File setupExe, final GameSpec spec) {
        if (getActivity() == null) return;
        // Room to create the container (Wine files) before copying in.
        long free = AutoGameManager.getFreeSpaceBytes(AutoGameManager.getGamesDir(getActivity()));
        if (free >= 0 && free < 1024L * 1024 * 1024) {
            setStatus("Not enough free space left to create the container — "
                + AutoGameManager.formatSize(free) + " free. Free up space.");
            return;
        }
        busy = true;
        refreshGames();
        game.specName = spec.name;
        game.status = "Installing";
        game.fallbackStep = 0;
        store.saveGame(game);
        setStatus("Creating container (" + spec.name + ")…");
        log("Auto-build: Wine + " + spec.dxwrapper + " + " + spec.graphicsDriver
            + " at " + spec.screenSize + " — all from inside the app, nothing to download.");
        AutoGameManager.createContainerForGame(getActivity(), spec, game.name, this::log, (container) -> {
            busy = false;
            refreshGames();
            if (container == null || getActivity() == null) {
                setStatus("Container failed — not enough free space?");
                return;
            }
            game.containerId = container.id;
            store.saveGame(game);
            setStatus("Copying game files into the container…");
            AutoGameManager.copyGameIntoContainer(extractDir, container, game.name, this::log, (ok) -> {
                if (!ok || getActivity() == null) {
                    setStatus("Copy into container failed — not enough free space?");
                    return;
                }
                String rel = setupExe.getPath().substring(extractDir.getPath().length() + 1);
                String unixSetup = new File(container.getRootDir(), ".wine/drive_c/Games/" + game.name + "/" + rel).getPath();
                setStatus("Setup starting — finish the installer inside, then come back here.");
                AutoGameManager.launchExe(getActivity(), container, unixSetup);
            });
        });
    }

    private void installGame(final AutoGameStore.Game game) {
        if (getActivity() == null || busy) return;
        File archiveFile = new File(AutoGameManager.getGamesDir(getActivity()), game.zipName);
        File extractDir = new File(AutoGameManager.getGamesDir(getActivity()), game.name + "_extracted");
        if ("folder".equals(game.sourceKind)) {
            if (extractDir.isDirectory()) {
                setStatus("Installing: " + game.name);
                onFilesReady(game, extractDir);
            }
            else {
                setStatus("Game files not found — add the game again.");
            }
            return;
        }
        if (archiveFile.isFile()) {
            // Re-extract: extract (1x) + container copy (1x).
            long need = archiveFile.length() * 2;
            if (!hasFreeSpace(need)) return;
            setStatus("Installing: " + game.name);
            extractArchiveAndContinue(game, archiveFile);
        }
        else if (extractDir.isDirectory()) {
            setStatus("Installing: " + game.name);
            onFilesReady(game, extractDir);
        }
        else {
            setStatus("Game files not found (" + game.zipName + ") — add the game again.");
        }
    }

    private void playGame(final AutoGameStore.Game game) {
        if (getActivity() == null || busy) return;
        if (game.containerId <= 0) {
            log("No container yet — tap Install first.");
            return;
        }
        busy = true;
        refreshGames();
        final android.content.Context appContext = getActivity().getApplicationContext();
        AutoGameManager.runBackground(() -> {
            Container container = new ContainerManager(appContext).getContainerById(game.containerId);
            if (container == null) {
                log("Container #" + game.containerId + " not found.");
                runOnUi(() -> {
                    busy = false;
                    refreshGames();
                });
                return;
            }
            String exe = game.exePath;
            if (exe == null || exe.isEmpty() || !new File(exe).isFile()) {
                exe = AutoGameManager.findInstalledExe(appContext, container, game.name);
                if (exe != null) {
                    game.exePath = exe;
                    game.status = "Ready";
                    store.saveGame(game);
                }
            }
            final String exeToPlay = exe;
            runOnUi(() -> {
                busy = false;
                refreshGames();
                if (getActivity() == null) return;
                if (exeToPlay == null || !new File(exeToPlay).isFile()) {
                    setStatus("Game exe not found yet — the installer may still be running. Come back here after it finishes, then tap Start Game.");
                    return;
                }
                log("Playing: " + new File(exeToPlay).getName());
                AutoGameManager.launchExe(getActivity(), container, exeToPlay);
            });
        });
    }

    private void containerSearch(final AutoGameStore.Game game) {
        if (getActivity() == null || busy) return;
        setStatus("Container Search: " + game.name + "…");
        // The lookup runs off the UI thread and the container
        // update below touches the container files: any failure
        // here used to kill the app with no message. It must
        // stay on screen instead — the app never closes.
        resolveSpec(game, (first) -> {
            try {
            if (getActivity() == null || first == null) return;
            // Auto-fallback: each tap tries the NEXT profile in the
            // chain by itself (WineD3D ones included), skipping the
            // one the container already has. If the game still does
            // not work, tap Container Search again for the next one.
            ArrayList<GameSpec> chain = GameSpec.fallbackChain(first);
            GameSpec current = currentSpec(game);
            GameSpec chosen = null;
            int n = chain.size();
            int start = n == 0 ? 0 : game.fallbackStep % n;
            for (int i = 0; i < n; i++) {
                GameSpec c = chain.get((start + i) % n);
                if (current == null || !c.sameSettingsAs(current)) {
                    chosen = c;
                    game.fallbackStep = start + i + 1;
                    break;
                }
            }
            if (chosen == null) {
                setStatus("Container already fits the best profile — nothing to change.");
                return;
            }
            chosen = autoSpec(chosen);
            log("Trying profile: " + chosen.name + " (" + chosen.dxwrapper + ", " + chosen.screenSize + ") — tap Start Game; if it still fails, tap Container Search again.");
            final GameSpec specToApply = chosen;
            runOnUi(() -> applySpecToGame(game, specToApply));
            }
            catch (Exception e) {
                String why = e.getMessage() != null ? e.getMessage() : e.toString();
                log("Container Search failed: " + why);
                setStatus("Container Search failed: " + why + " — try again.");
                runOnUi(() -> {
                    busy = false;
                    refreshGames();
                });
            }
        });
    }

    // Lower a picked profile to what this phone can handle, and say
    // so on screen when something was lowered. The app does this by
    // itself — nobody picks settings by hand.
    private GameSpec autoSpec(GameSpec base) {
        if (base == null || deviceSpecs == null) return base;
        GameSpec lowered = GameSpec.forPhone(base, deviceSpecs.tier());
        if (!lowered.screenSize.equals(base.screenSize) || !lowered.box64Preset.equals(base.box64Preset)) {
            log("Phone tier " + deviceSpecs.tierName() + " — graphics lowered automatically: " + lowered.screenSize + ", " + lowered.box64Preset);
        }
        return lowered;
    }

    // The container settings the game has right now, or null when it
    // has no container yet.
    private GameSpec currentSpec(AutoGameStore.Game game) {
        if (getActivity() == null || game.containerId <= 0) return null;
        Container container = new ContainerManager(getActivity().getApplicationContext()).getContainerById(game.containerId);
        if (container == null) return null;
        GameSpec spec = new GameSpec(game.specName);
        spec.dxwrapper = container.getDXWrapper();
        spec.graphicsDriver = container.getGraphicsDriver();
        spec.screenSize = container.getScreenSize();
        spec.box64Preset = container.getBox64Preset();
        return spec;
    }

    // The game's files: the extracted folder if it is still there,
    // else the copy inside its container.
    private File gameFilesDir(AutoGameStore.Game game) {
        if (getActivity() == null) return null;
        File extractDir = new File(AutoGameManager.getGamesDir(getActivity()), game.name + "_extracted");
        if (extractDir.isDirectory()) return extractDir;
        if (game.containerId > 0) {
            Container container = new ContainerManager(getActivity().getApplicationContext()).getContainerById(game.containerId);
            if (container != null) {
                File inContainer = new File(container.getRootDir(), ".wine/drive_c/Games/" + game.name);
                if (inContainer.isDirectory()) return inContainer;
            }
        }
        return null;
    }

    private void applySpecToGame(final AutoGameStore.Game game, final GameSpec spec) {
        if (getActivity() == null) return;
        if (game.containerId <= 0) {
            log("No container yet — tap Install and this preset will be used: " + spec.name);
            game.specName = spec.name;
            store.saveGame(game);
            refreshGames();
            return;
        }
        busy = true;
        refreshGames();
        final android.content.Context appContext = getActivity().getApplicationContext();
        AutoGameManager.runBackground(() -> {
            // applyTo/saveData used to throw here with no catch:
            // the executor thread died uncaught and the whole app
            // closed. Any failure now stays on screen instead.
            try {
            Container container = new ContainerManager(appContext).getContainerById(game.containerId);
            if (container == null) {
                log("Container #" + game.containerId + " not found.");
                runOnUi(() -> {
                    busy = false;
                    refreshGames();
                });
                return;
            }
            GameSpec current = new GameSpec(game.specName);
            // Rebuild the current spec from the container so we can compare.
            current.dxwrapper = container.getDXWrapper();
            current.graphicsDriver = container.getGraphicsDriver();
            current.screenSize = container.getScreenSize();
            current.box64Preset = container.getBox64Preset();
            if (spec.sameSettingsAs(current)) {
                setStatus("Container already fits this preset — nothing to change.");
            }
            else {
                spec.applyTo(container);
                game.specName = spec.name;
                store.saveGame(game);
                log("Container updated: " + spec.name + " (" + spec.screenSize + ", " + spec.dxwrapper + ")");
            }
            runOnUi(() -> {
                busy = false;
                refreshGames();
            });
            }
            catch (Exception e) {
                String why = e.getMessage() != null ? e.getMessage() : e.toString();
                log("Container update failed: " + why);
                setStatus("Container update failed: " + why + " — tap Container Search again.");
                runOnUi(() -> {
                    busy = false;
                    refreshGames();
                });
            }
        });
    }

    // Tap an exe: a setup/install exe runs its installer; a game
    // exe plays it and is remembered as the game's exe, so Start
    // Game uses it. Shared by the shortcut exe list and the
    // Drives view.
    private void launchGameExe(final AutoGameStore.Game game, final Container container, final File exeFile) {
        if (getActivity() == null || container == null) return;
        String lower = exeFile.getName().toLowerCase();
        if (!lower.contains("setup") && !lower.contains("install")) {
            game.exePath = exeFile.getPath();
            game.status = "Ready";
            store.saveGame(game);
        }
        log("Starting: " + exeFile.getName());
        AutoGameManager.launchExe(getActivity(), container, exeFile.getPath());
    }

    // Add a game archive straight from the D: listing — same path
    // as picking it with the system picker (copy, extract, find
    // the setup). Uri.fromFile works here: querySize handles
    // file://, and the copy reads it through the ContentResolver.
    private void addArchiveFile(final File file) {
        if (getActivity() == null || busy) return;
        log("Adding from D:: " + file.getName());
        onArchivePicked(Uri.fromFile(file));
    }

    private static String normName(String s) {
        return s.toLowerCase().replaceAll("[^a-z0-9]", "");
    }

    // Game folders on C:: C:\Games\<name> plus any Program Files
    // folder named like the game — the same match the installer
    // search and the uninstaller use.
    private ArrayList<File> driveGameFolders(Container container, AutoGameStore.Game game) {
        ArrayList<File> out = new ArrayList<>();
        File driveC = new File(container.getRootDir(), ".wine/drive_c");
        File gamesDir = new File(driveC, "Games/" + game.name);
        if (gamesDir.isDirectory()) out.add(gamesDir);
        String want = normName(game.name);
        for (String sub : new String[]{"Program Files", "Program Files (x86)"}) {
            File dir = new File(driveC, sub);
            if (!dir.isDirectory()) continue;
            File[] subs = dir.listFiles();
            if (subs == null) continue;
            for (File f : subs) {
                if (!f.isDirectory()) continue;
                String n = normName(f.getName());
                if (!n.isEmpty() && (want.contains(n) || n.contains(want))) out.add(f);
            }
        }
        return out;
    }

    // Drives: C: and D: inside the container, Android-style.
    // C: holds the installed games; D: is the phone's Downloads
    // folder as mapped into the container (Container.getDrives():
    // D: = Downloads, E: = internal storage). E: is not shown —
    // the user asked for C: and D:.
    private void refreshDrives() {
        if (getActivity() == null || drivesLayout == null) return;
        drivesLayout.removeAllViews();
        ArrayList<AutoGameStore.Game> games = store.loadGames();
        HashSet<Integer> dShown = new HashSet<>();
        boolean any = false;
        for (AutoGameStore.Game game : games) {
            if (game.containerId <= 0) continue;
            any = true;
            addCDriveRow(game);
            if (!dShown.contains(game.containerId)) {
                dShown.add(game.containerId);
                addDDriveRow(game.containerId);
            }
        }
        if (!any) {
            TextView none = new TextView(getActivity());
            none.setText("No drives yet — install a game first.");
            none.setTextSize(13);
            drivesLayout.addView(none);
        }
    }

    private void addCDriveRow(final AutoGameStore.Game game) {
        final String key = "C:" + game.name;
        final boolean expanded = expandedDriveKeys.contains(key);
        Button driveButton = new Button(getActivity());
        driveButton.setText((expanded ? "▼ " : "▶ ") + "C:  •  " + game.name + "  (Container #" + game.containerId + ")");
        driveButton.setOnClickListener((v) -> {
            if (expandedDriveKeys.contains(key)) expandedDriveKeys.remove(key);
            else expandedDriveKeys.add(key);
            refreshDrives();
        });
        drivesLayout.addView(driveButton);
        if (!expanded) return;
        final LinearLayout child = new LinearLayout(getActivity());
        child.setOrientation(LinearLayout.VERTICAL);
        child.setPadding(dp(16), 0, 0, 0);
        drivesLayout.addView(child);
        TextView loading = new TextView(getActivity());
        loading.setText("Looking for game folders…");
        loading.setTextSize(12);
        child.addView(loading);
        final android.content.Context appContext = getActivity().getApplicationContext();
        AutoGameManager.runBackground(() -> {
            Container container = null;
            ArrayList<File> folders = new ArrayList<>();
            File driveC = null;
            try {
                container = new ContainerManager(appContext).getContainerById(game.containerId);
                if (container != null) {
                    driveC = new File(container.getRootDir(), ".wine/drive_c");
                    folders = driveGameFolders(container, game);
                }
            }
            catch (Exception e) {
                folders = new ArrayList<>();
            }
            final Container foundContainer = container;
            final ArrayList<File> foundFolders = folders;
            final File foundDriveC = driveC;
            runOnUi(() -> {
                if (getActivity() == null) return;
                child.removeAllViews();
                if (foundContainer == null || foundFolders.isEmpty()) {
                    TextView none = new TextView(getActivity());
                    none.setText("No installed game folders in C: yet — finish the setup first.");
                    none.setTextSize(12);
                    child.addView(none);
                    return;
                }
                for (File folder : foundFolders) {
                    addDriveFolderRow(child, game, foundContainer, foundDriveC, folder);
                }
            });
        });
    }

    private void addDriveFolderRow(final LinearLayout parent, final AutoGameStore.Game game,
            final Container container, final File driveC, final File folder) {
        String rel = folder.getPath();
        if (driveC != null && rel.startsWith(driveC.getPath())) {
            rel = rel.substring(driveC.getPath().length() + 1).replace('/', '\\');
        }
        final String folderKey = "C:" + game.name + ":" + folder.getPath();
        final boolean expanded = expandedDriveKeys.contains(folderKey);
        Button folderButton = new Button(getActivity());
        folderButton.setText((expanded ? "▼ " : "▶ ") + rel);
        folderButton.setOnClickListener((v) -> {
            if (expandedDriveKeys.contains(folderKey)) expandedDriveKeys.remove(folderKey);
            else expandedDriveKeys.add(folderKey);
            refreshDrives();
        });
        parent.addView(folderButton);
        if (!expanded) return;
        final LinearLayout exeLayout = new LinearLayout(getActivity());
        exeLayout.setOrientation(LinearLayout.VERTICAL);
        exeLayout.setPadding(dp(16), 0, 0, 0);
        parent.addView(exeLayout);
        TextView loading = new TextView(getActivity());
        loading.setText("Looking for .exe files…");
        loading.setTextSize(12);
        exeLayout.addView(loading);
        AutoGameManager.runBackground(() -> {
            ArrayList<File> exes = new ArrayList<>();
            try {
                exes = AutoGameManager.findExes(folder);
            }
            catch (Exception e) {
                exes = new ArrayList<>();
            }
            final ArrayList<File> foundExes = exes;
            runOnUi(() -> {
                if (getActivity() == null) return;
                exeLayout.removeAllViews();
                if (foundExes.isEmpty()) {
                    TextView none = new TextView(getActivity());
                    none.setText("No .exe files in this folder.");
                    none.setTextSize(12);
                    exeLayout.addView(none);
                    return;
                }
                for (File exe : foundExes) {
                    Button exeButton = smallButton(exe.getName());
                    final File exeFile = exe;
                    exeButton.setOnClickListener((v) -> launchGameExe(game, container, exeFile));
                    exeLayout.addView(exeButton);
                }
            });
        });
    }

    // D: inside a container: the phone's Downloads folder as mapped
    // into the container. Tap to expand: archives can be added as a
    // game, exes run in the container, folders drill in (Back
    // returns to D:).
    private void addDDriveRow(final int containerId) {
        final String key = "D:" + containerId;
        final boolean expanded = expandedDriveKeys.contains(key);
        Button driveButton = new Button(getActivity());
        driveButton.setText((expanded ? "▼ " : "▶ ") + "D:  •  Downloads  (Container #" + containerId + ")");
        driveButton.setOnClickListener((v) -> {
            if (expandedDriveKeys.contains(key)) {
                expandedDriveKeys.remove(key);
                for (String k : new ArrayList<>(expandedDriveKeys)) {
                    if (k.startsWith(key + ":")) expandedDriveKeys.remove(k);
                }
            }
            else expandedDriveKeys.add(key);
            refreshDrives();
        });
        drivesLayout.addView(driveButton);
        if (!expanded) return;
        // Sub-folder drilled into, "" for the D: root itself.
        String subPath = "";
        for (String k : expandedDriveKeys) {
            if (k.startsWith(key + ":")) { subPath = k.substring((key + ":").length()); break; }
        }
        final String currentSub = subPath;
        final LinearLayout child = new LinearLayout(getActivity());
        child.setOrientation(LinearLayout.VERTICAL);
        child.setPadding(dp(16), 0, 0, 0);
        drivesLayout.addView(child);
        TextView loading = new TextView(getActivity());
        loading.setText("Reading D:…");
        loading.setTextSize(12);
        child.addView(loading);
        final android.content.Context appContext = getActivity().getApplicationContext();
        AutoGameManager.runBackground(() -> {
            Container container = null;
            File dRoot = null;
            ArrayList<File> entries = new ArrayList<>();
            String error = null;
            try {
                container = new ContainerManager(appContext).getContainerById(containerId);
                if (container != null) {
                    for (Drive drive : Container.drivesIterator(container.getDrives())) {
                        if ("D".equalsIgnoreCase(drive.letter)) { dRoot = new File(drive.path); break; }
                    }
                    if (dRoot == null) {
                        error = "D: is not mapped in this container.";
                    }
                    else {
                        File dir = currentSub.isEmpty() ? dRoot : new File(dRoot, currentSub);
                        File[] files = dir.listFiles();
                        if (files != null) {
                            Arrays.sort(files, (a, b) -> {
                                if (a.isDirectory() != b.isDirectory()) return a.isDirectory() ? -1 : 1;
                                return a.getName().compareToIgnoreCase(b.getName());
                            });
                            for (File f : files) {
                                entries.add(f);
                                if (entries.size() >= 200) break;
                            }
                        }
                    }
                }
            }
            catch (Exception e) {
                error = "Could not read D:: " + (e.getMessage() != null ? e.getMessage() : e.toString());
            }
            final Container foundContainer = container;
            final File foundDRoot = dRoot;
            final ArrayList<File> foundEntries = entries;
            final String foundError = error;
            runOnUi(() -> {
                if (getActivity() == null) return;
                child.removeAllViews();
                if (foundError != null) {
                    TextView err = new TextView(getActivity());
                    err.setText(foundError);
                    err.setTextSize(12);
                    child.addView(err);
                    return;
                }
                if (!currentSub.isEmpty()) {
                    Button back = smallButton("← D:");
                    back.setOnClickListener((v) -> {
                        for (String k : new ArrayList<>(expandedDriveKeys)) {
                            if (k.startsWith(key + ":")) expandedDriveKeys.remove(k);
                        }
                        refreshDrives();
                    });
                    child.addView(back);
                }
                if (foundEntries.isEmpty()) {
                    TextView none = new TextView(getActivity());
                    none.setText("D: is empty.");
                    none.setTextSize(12);
                    child.addView(none);
                    return;
                }
                for (File entry : foundEntries) {
                    Button entryButton = smallButton(entry.getName() + (entry.isDirectory() ? "  /" : ""));
                    final File entryFile = entry;
                    entryButton.setOnClickListener((v) -> {
                        if (entryFile.isDirectory()) {
                            for (String k : new ArrayList<>(expandedDriveKeys)) {
                                if (k.startsWith(key + ":")) expandedDriveKeys.remove(k);
                            }
                            String rel = entryFile.getPath();
                            if (foundDRoot != null && rel.startsWith(foundDRoot.getPath())) {
                                rel = rel.substring(foundDRoot.getPath().length() + 1);
                            }
                            expandedDriveKeys.add(key + ":" + rel);
                            refreshDrives();
                        }
                        else if (ArchiveExtractor.isArchiveName(entryFile.getName())) {
                            addArchiveFile(entryFile);
                        }
                        else if (entryFile.getName().toLowerCase().endsWith(".exe")) {
                            if (foundContainer != null) {
                                log("Starting: " + entryFile.getName());
                                AutoGameManager.launchExe(getActivity(), foundContainer, entryFile.getPath());
                            }
                        }
                        else {
                            log(entryFile.getName() + " is not a game file — use Add Game for game archives.");
                        }
                    });
                    child.addView(entryButton);
                }
            });
        });
    }

    // Resolve the best container setup for a game: the online
    // preset first, else detection from the game files. The result
    // is NOT lowered here — the caller lowers it where the old
    // code did, so the Container Search fallback chain behaves
    // exactly as before. Shared by Container Search and the
    // automatic container update — one code path, not two.
    // The callback gets null only when the lookup itself failed.
    private void resolveSpec(final AutoGameStore.Game game, final Callback<GameSpec> callback) {
        GameSpecLookup.lookup(game.name, (spec) -> {
            try {
                if (getActivity() == null) return;
                GameSpec first;
                if (spec != null) {
                    log("Found preset: " + spec.name + " — " + spec.notes);
                    first = spec;
                }
                else {
                    // No preset: detect from the game files. The app
                    // chooses by itself — the user is never asked to
                    // pick a profile.
                    File dir = gameFilesDir(game);
                    GameApiDetector.Api api = dir != null ? GameApiDetector.detectApi(dir) : GameApiDetector.Api.UNKNOWN;
                    GameSpec detected = dir != null
                        ? GameApiDetector.detect(dir, deviceSpecs.tier())
                        : GameSpec.forTier(deviceSpecs.tier());
                    if (api != GameApiDetector.Api.UNKNOWN) {
                        log("No preset online — detected " + api + " — using " + detected.name);
                    }
                    else {
                        log("No preset online and no graphics clues found — using phone default: " + detected.name);
                    }
                    first = detected;
                }
                callback.call(first);
            }
            catch (Exception e) {
                String why = e.getMessage() != null ? e.getMessage() : e.toString();
                log("Container lookup failed: " + why);
                callback.call(null);
            }
        });
    }

    // Automatic container update: when this screen opens and the
    // phone is online, the app itself finds the right container
    // setup for every game that is not working yet and applies it —
    // nobody hands it a file by hand. The lookup is the internet
    // probe: online it finds the preset, offline it falls back to
    // on-device detection, exactly like Container Search. Games
    // that are Ready and playing are never touched, and a game
    // whose installer is still running is never disturbed. One
    // game per opening, so an install in progress is never
    // disturbed either; the next opening handles the next game.
    private void autoUpdateContainers() {
        if (getActivity() == null || busy) return;
        ArrayList<AutoGameStore.Game> games = store.loadGames();
        AutoGameStore.Game needy = null;
        for (AutoGameStore.Game game : games) {
            if ("Installing".equals(game.status)) continue;
            if (autoUpdatedGames.contains(game.name)) continue;
            boolean hasExe = game.exePath != null && !game.exePath.isEmpty()
                && new File(game.exePath).isFile();
            boolean ready = "Ready".equals(game.status) && hasExe;
            if (ready) continue;
            if (game.containerId <= 0 || !hasExe || !"Ready".equals(game.status)) {
                needy = game;
                break;
            }
        }
        if (needy == null) return;
        final AutoGameStore.Game game = needy;
        autoUpdatedGames.add(game.name);
        log("Auto-update: finding the container setup for " + game.name + "…");
        resolveSpec(game, (spec) -> {
            if (getActivity() == null || spec == null) return;
            final GameSpec lowered = autoSpec(spec);
            if (game.containerId <= 0) {
                game.specName = lowered.name;
                store.saveGame(game);
                log("Auto-update: " + game.name + " will use " + lowered.name + " when installed.");
                runOnUi(this::refreshGames);
                return;
            }
            log("Auto-update: applying " + lowered.name + " to " + game.name + ".");
            runOnUi(() -> applySpecToGame(game, lowered));
        });
    }

    // Fallback when the in-app download fails: open the same APK
    // link in Chrome so the user can download and install it by hand.
    private void openChromeDownload(final UpdateChecker.UpdateInfo info) {
        if (getActivity() == null || info == null || info.apkUrl == null || info.apkUrl.isEmpty()) return;
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW);
            intent.setData(Uri.parse(info.apkUrl));
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            getActivity().startActivity(intent);
            log("Opening the update in Chrome: WinMaker " + info.versionName);
        }
        catch (Exception e) {
            updateStatus("Could not open the browser — the update link is in the log.");
            log("Could not open the browser for the update link: " + info.apkUrl);
        }
    }

    private String getDisplayName(Uri uri) {
        String name = null;
        try (Cursor cursor = getActivity().getContentResolver().query(uri, null, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (idx >= 0) name = cursor.getString(idx);
            }
        }
        catch (Exception e) {}
        if (name == null) {
            String path = FileUtils.getFilePathFromUri(uri);
            name = path != null ? FileUtils.getName(path) : "game.zip";
        }
        return name;
    }

    // Update check: if a newer version is on the repo, show
    // "புது update வந்துள்ளது" and update only when the user taps
    // Update. No update installs by itself. On the automatic check
    // (not manual) a failure stays silent.
    private void checkForUpdate(final boolean manual) {
        if (getActivity() == null) return;
        UpdateChecker.check(getActivity(), (info) -> {
            if (getActivity() == null) return;
            if (info == null) {
                if (manual) {
                    updateStatus("Internet இல்லை — பிறகு try பண்ணுங்க.");
                    AppUtils.showToast(getActivity(), "Internet இல்லை");
                }
                return;
            }
            updateVersionLine(info.versionName);
            if (!info.hasUpdate) {
                pendingUpdateInfo = null;
                if (chromeDownloadButton != null) chromeDownloadButton.setEnabled(false);
                if (manual) updateStatus("Update இல்லை — latest version தான்.");
                return;
            }
            pendingUpdateInfo = info;
            if (chromeDownloadButton != null) chromeDownloadButton.setEnabled(true);
            updateStatus("புது update வந்துள்ளது: WinMaker " + info.versionName);
            showUpdateDialog(info);
        });
    }

    private void updateStatus(String text) {
        if (updateStatusView != null) updateStatusView.setText(text);
    }

    // Version line next to the Update panel: always shows the
    // installed version and, once checked, the latest version too,
    // so the last update can be told at a glance.
    private void updateVersionLine(String latestVersionName) {
        if (updateVersionView == null || getActivity() == null) return;
        String installed = UpdateChecker.installedVersionName(getActivity());
        updateVersionView.setText("Installed: WinMaker " + installed + "  •  Latest: WinMaker " + latestVersionName);
    }

    private void showUpdateDialog(final UpdateChecker.UpdateInfo info) {
        if (getActivity() == null) return;
        new AlertDialog.Builder(getActivity())
            .setTitle("புது update வந்துள்ளது")
            .setMessage("WinMaker " + info.versionName + " வந்துள்ளது. Update பண்ணவா? WiFi-ல download பண்ணுங்க.")
            .setPositiveButton("Update", (dialog, which) -> {
                if (getActivity() == null) return;
                updateStatus("Downloading update...");
                UpdateChecker.downloadAndInstall(getActivity(), info, (reason) -> {
                    updateStatus("Update download failed: " + reason + " — tap 'Download in Chrome' to get it in the browser.");
                    log("Update download failed: " + reason);
                });
            })
            .setNeutralButton("Download in Chrome", (dialog, which) -> {
                if (getActivity() == null) return;
                openChromeDownload(info);
            })
            .setNegativeButton("Later", null)
            .show();
    }

    // Status line + log together: the current step (or failure) stays
    // on screen until the next step replaces it.
    private void setStatus(String text) {
        if (getActivity() == null) return;
        getActivity().runOnUiThread(() -> {
            if (statusView != null) statusView.setText(text);
        });
        log(text);
    }

    private void log(String line) {
        if (getActivity() == null) return;
        getActivity().runOnUiThread(() -> {
            logText.append(line).append("\n");
            if (logView != null) logView.setText(logText.toString());
        });
    }

    private void runOnUi(Runnable r) {
        if (getActivity() == null) return;
        getActivity().runOnUiThread(r);
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density);
    }
}
