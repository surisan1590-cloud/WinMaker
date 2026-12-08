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
import com.winlator.core.AppUtils;
import com.winlator.core.FileUtils;

import java.io.File;
import java.util.ArrayList;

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
// to uninstall it (game files deleted, entry removed).
public class AutoGamesFragment extends Fragment {
    private LinearLayout gamesLayout;
    private TextView logView;
    private TextView statusView;
    private TextView updateStatusView;
    private TextView updateVersionView;
    private AutoGameStore store;
    private DeviceSpecs deviceSpecs;
    private final StringBuilder logText = new StringBuilder();
    private boolean busy = false;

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
            store.removeGame(game.name);
            log("Removed: " + game.name + " (its container stays in the Containers tab)");
            refreshGames();
        });
        buttons.addView(deleteButton);

        row.addView(buttons);
        return row;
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
        GameSpecLookup.lookup(game.name, (spec) -> {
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
                log("Container already fits the best profile — nothing to change.");
                return;
            }
            chosen = autoSpec(chosen);
            log("Trying profile: " + chosen.name + " (" + chosen.dxwrapper + ", " + chosen.screenSize + ") — tap Start Game; if it still fails, tap Container Search again.");
            applySpecToGame(game, chosen);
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
                log("Container already fits this preset — nothing to change.");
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
        });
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
                if (manual) updateStatus("Update இல்லை — latest version தான்.");
                return;
            }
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
                UpdateChecker.downloadAndInstall(getActivity(), info);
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
