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

// Auto Games: add a PC game zip, auto-install it into a container
// that fits this phone, and play it with one tap. If a game does
// not work after install, "Container Search" looks up a better
// container setup for that game online and applies it.
public class AutoGamesFragment extends Fragment {
    private LinearLayout gamesLayout;
    private TextView logView;
    private TextView updateStatusView;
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
        subtitle.setText("Game zip-ஐ add பண்ணுங்க — app தானாவே install பண்ணி play பண்ண வைக்கும்.");
        subtitle.setTextSize(14);
        root.addView(subtitle);

        TextView deviceView = new TextView(getActivity());
        deviceView.setText("Phone: " + deviceSpecs.summary());
        deviceView.setTextSize(13);
        deviceView.setTypeface(null, Typeface.ITALIC);
        root.addView(deviceView);

        Button addButton = new Button(getActivity());
        addButton.setText("Add Game (ZIP file)");
        addButton.setOnClickListener((v) -> pickZipFile());
        root.addView(addButton);

        TextView gamesLabel = new TextView(getActivity());
        gamesLabel.setText("My Games");
        gamesLabel.setTextSize(17);
        gamesLabel.setTypeface(null, Typeface.BOLD);
        root.addView(gamesLabel);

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
            if (!"Installing".equals(game.status) || game.containerId <= 0) continue;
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
            empty.setText("No games yet. Tap \"Add Game (ZIP file)\".");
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

        Button playButton = smallButton("Play");
        playButton.setEnabled(!busy && ("Ready".equals(game.status) || (game.exePath != null && !game.exePath.isEmpty())));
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

    private Button smallButton(String text) {
        Button button = new Button(getActivity());
        button.setText(text);
        button.setTextSize(12);
        int pad = dp(6);
        button.setPadding(pad, pad, pad, pad);
        return button;
    }

    private void pickZipFile() {
        if (getActivity() == null || busy) return;
        MainActivity activity = (MainActivity) getActivity();
        activity.setOpenFileCallback((uri) -> {
            if (uri != null) onZipPicked(uri);
        });
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        activity.startActivityForResult(intent, MainActivity.OPEN_FILE_REQUEST_CODE);
    }

    private void onZipPicked(Uri uri) {
        if (getActivity() == null) return;
        String zipName = getDisplayName(uri);
        if (zipName == null || !zipName.toLowerCase().endsWith(".zip")) {
            log("Pick a .zip file.");
            AppUtils.showToast(getActivity(), "Pick a .zip file");
            return;
        }
        String gameName = zipName.substring(0, zipName.length() - 4).replace('_', ' ').replace('-', ' ').replace('.', ' ').trim();
        if (gameName.isEmpty()) gameName = "Game";
        log("Adding game: " + gameName);

        final AutoGameStore.Game game = new AutoGameStore.Game();
        game.name = gameName;
        game.zipName = zipName;
        game.status = "Added";
        store.saveGame(game);
        refreshGames();

        busy = true;
        refreshGames();
        AutoGameManager.copyZipToStorage(getActivity(), uri, zipName, this::log, (zipFile) -> {
            busy = false;
            refreshGames();
            if (zipFile == null) {
                log("Could not read that zip.");
                return;
            }
            extractAndPickSetup(game, zipFile);
        });
    }

    private void extractAndPickSetup(final AutoGameStore.Game game, final File zipFile) {
        final File extractDir = new File(AutoGameManager.getGamesDir(getActivity()), game.name + "_extracted");
        busy = true;
        refreshGames();
        log("Extracting zip...");
        AutoGameManager.extractZip(zipFile, extractDir, this::log, (ok) -> {
            busy = false;
            refreshGames();
            if (!ok || getActivity() == null) return;
            ArrayList<File> exes = AutoGameManager.findExes(extractDir);
            if (exes.isEmpty()) {
                log("No .exe found in this zip.");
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
        });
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
        log("Looking up the best container for " + game.name + " (internet)...");
        GameSpecLookup.lookup(game.name, (spec) -> {
            if (getActivity() == null) return;
            if (spec != null) {
                log("Found preset: " + spec.name + " — " + spec.notes);
                pendingSpec = spec;
            }
            else {
                pendingSpec = GameSpec.forTier(deviceSpecs.tier());
                log("No preset online — using phone default: " + pendingSpec.name);
            }
            runOnUi(() -> installWithSpec(game, extractDir, setupExe, pendingSpec));
        });
    }

    private void installWithSpec(final AutoGameStore.Game game, final File extractDir, final File setupExe, final GameSpec spec) {
        if (getActivity() == null) return;
        busy = true;
        refreshGames();
        game.specName = spec.name;
        game.status = "Installing";
        store.saveGame(game);
        AutoGameManager.createContainerForGame(getActivity(), spec, game.name, this::log, (container) -> {
            busy = false;
            refreshGames();
            if (container == null || getActivity() == null) return;
            game.containerId = container.id;
            store.saveGame(game);
            AutoGameManager.copyGameIntoContainer(extractDir, container, game.name, this::log, (ok) -> {
                if (!ok || getActivity() == null) return;
                String rel = setupExe.getPath().substring(extractDir.getPath().length() + 1);
                String unixSetup = new File(container.getRootDir(), ".wine/drive_c/Games/" + game.name + "/" + rel).getPath();
                log("Setup starting — finish the installer inside, then come back here: menu → Auto Games.");
                AutoGameManager.launchExe(getActivity(), container, unixSetup);
            });
        });
    }

    private void installGame(final AutoGameStore.Game game) {
        if (getActivity() == null || busy) return;
        File zipFile = new File(AutoGameManager.getGamesDir(getActivity()), game.zipName);
        if (!zipFile.isFile()) {
            log("Zip not found: " + game.zipName + " — add the game again.");
            return;
        }
        log("Installing: " + game.name);
        extractAndPickSetup(game, zipFile);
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
                    log("Game exe not found yet — tap Container Search, or Install again.");
                    return;
                }
                log("Playing: " + new File(exeToPlay).getName());
                AutoGameManager.launchExe(getActivity(), container, exeToPlay);
            });
        });
    }

    private void containerSearch(final AutoGameStore.Game game) {
        if (getActivity() == null || busy) return;
        log("Container Search: " + game.name + " (internet)...");
        GameSpecLookup.lookup(game.name, (spec) -> {
            if (getActivity() == null) return;
            if (spec != null) {
                log("Found preset: " + spec.name + " — " + spec.notes);
                applySpecToGame(game, spec);
            }
            else {
                log("No preset online for this game — pick the closest profile:");
                runOnUi(() -> showProfilePicker(game));
            }
        });
    }

    private void showProfilePicker(final AutoGameStore.Game game) {
        if (getActivity() == null) return;
        final String[] names = {"Light 2D (old / 2D games)", "Old DX9 3D", "DX11", "Heavy 3D"};
        final GameSpec[] specs = {GameSpec.light2D(), GameSpec.oldDX9(), GameSpec.dx11(), GameSpec.heavy()};
        new AlertDialog.Builder(getActivity())
            .setTitle("Pick the closest profile")
            .setItems(names, (dialog, which) -> applySpecToGame(game, specs[which]))
            .setNegativeButton("Cancel", null)
            .show();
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
