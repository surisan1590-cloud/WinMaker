package com.winlator.autogame;

import java.io.File;
import java.io.FileInputStream;
import java.util.ArrayList;
import java.util.Locale;

// Detects a game's graphics API from its extracted files, so the app
// can pick a container profile by itself — no game name needed, and
// the user is never asked to pick a profile. Detection is a
// best-effort heuristic: shipped DLL names (d3d8/d3d9/d3d11/d3d12/
// OpenGL/Vulkan), DLL names imported by the game's .exe files, and
// known engine markers (Unity, Unreal, GameMaker, Ren'Py, LÖVE, ...).
// DirectX 8 is kept apart from DirectX 9 on purpose: DXVK does NOT
// support DX8 (black screen), so a DX8 game must get WineD3D.
// If nothing is found at all, detect() falls back to the phone-tier
// default (GameSpec.forTier).
public class GameApiDetector {
    public enum Api { DX12, DX11, DX9, DX8, OPENGL, VULKAN, UNITY, UNREAL, TWO_D, UNKNOWN }

    // Bounds so a huge game folder cannot make the scan slow.
    private static final int MAX_FILES_SCANNED = 20000;
    private static final int MAX_EXES_STRING_SCANNED = 8;
    private static final int EXE_STRING_SCAN_BYTES = 2 * 1024 * 1024;

    public static GameSpec detect(File gameDir, int phoneTier) {
        Api api = detectApi(gameDir);
        switch (api) {
            case DX12: return GameSpec.heavy();
            case DX11: case VULKAN: case UNITY: case UNREAL: return GameSpec.dx11();
            case DX9: case OPENGL: return GameSpec.oldDX9();
            case DX8: return GameSpec.oldDX8();
            case TWO_D: return GameSpec.light2D();
            default: return GameSpec.forTier(phoneTier);
        }
    }

    public static Api detectApi(File dir) {
        if (dir == null || !dir.isDirectory()) return Api.UNKNOWN;
        Flags flags = new Flags();
        ArrayList<File> exes = new ArrayList<>();
        scanDir(dir, flags, exes, 0);
        scanExeImports(exes, flags);
        if (flags.d3d12) return Api.DX12;
        if (flags.d3d11) return Api.DX11;
        if (flags.vulkan) return Api.VULKAN;
        if (flags.d3d8) return Api.DX8;
        if (flags.d3d9) return Api.DX9;
        if (flags.opengl) return Api.OPENGL;
        if (flags.unity) return Api.UNITY;
        if (flags.unreal) return Api.UNREAL;
        if (flags.twoD) return Api.TWO_D;
        return Api.UNKNOWN;
    }

    private static class Flags {
        boolean d3d12, d3d11, d3d9, d3d8, opengl, vulkan, unity, unreal, twoD;
        int filesSeen = 0;
    }

    private static void scanDir(File dir, Flags flags, ArrayList<File> exes, int depth) {
        if (depth > 6 || flags.filesSeen > MAX_FILES_SCANNED) return;
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            if (flags.filesSeen > MAX_FILES_SCANNED) return;
            flags.filesSeen++;
            String name = f.getName().toLowerCase(Locale.US);
            String path = f.getAbsolutePath().toLowerCase(Locale.US);
            if (f.isDirectory()) {
                if (name.startsWith(".")) continue;
                checkDirName(name, path, flags);
                scanDir(f, flags, exes, depth + 1);
            }
            else {
                checkFileName(name, path, flags);
                if (name.endsWith(".exe") && !isHelperExe(name)) exes.add(f);
            }
        }
    }

    private static void checkDirName(String name, String path, Flags flags) {
        if (name.equals("renpy")) flags.twoD = true;
        // Unreal: <game>/Engine/Binaries/Win64
        if (path.contains("/engine/binaries/win64")) flags.unreal = true;
    }

    private static void checkFileName(String name, String path, Flags flags) {
        if (name.contains("d3d12")) flags.d3d12 = true;
        else if (name.contains("d3d11") || name.equals("dxgi.dll")) flags.d3d11 = true;
        else if (name.contains("d3d8")) flags.d3d8 = true;
        else if (name.contains("d3d9") || name.contains("d3d10")) flags.d3d9 = true;
        if (name.contains("opengl32")) flags.opengl = true;
        if (name.contains("vulkan-1")) flags.vulkan = true;
        if (name.contains("unityplayer")) flags.unity = true;
        if (name.endsWith("-win64-shipping.exe") || name.contains("ue4game") || name.contains("ue5")) flags.unreal = true;
        // 2D engines / frameworks (only count when no 3D API was found).
        if (name.equals("data.win") || name.equals("rpg_rt.exe") || name.equals("love.exe")
            || name.equals("nw.exe") || name.equals("app.asar") || name.equals("renpy.exe")) {
            flags.twoD = true;
        }
    }

    // The game's own .exe files usually import their graphics DLL
    // even when the DLL is not shipped next to them. Read the first
    // bytes of a few exes and look for the DLL names as plain text.
    private static void scanExeImports(ArrayList<File> exes, Flags flags) {
        int scanned = 0;
        for (File exe : exes) {
            if (scanned >= MAX_EXES_STRING_SCANNED) return;
            if (exe.length() <= 0 || exe.length() > 512L * 1024 * 1024) continue;
            scanned++;
            try (FileInputStream in = new FileInputStream(exe)) {
                int n = (int) Math.min(EXE_STRING_SCAN_BYTES, exe.length());
                byte[] buf = new byte[n];
                int read = 0;
                while (read < n) {
                    int r = in.read(buf, read, n - read);
                    if (r < 0) break;
                    read += r;
                }
                String text = new String(buf, 0, read, "ISO-8859-1").toLowerCase(Locale.US);
                if (text.contains("d3d12.dll")) flags.d3d12 = true;
                if (text.contains("d3d11.dll") || text.contains("dxgi.dll")) flags.d3d11 = true;
                if (text.contains("d3d8.dll")) flags.d3d8 = true;
                if (text.contains("d3d9.dll") || text.contains("d3d10.dll")) flags.d3d9 = true;
                if (text.contains("opengl32.dll")) flags.opengl = true;
                if (text.contains("vulkan-1.dll")) flags.vulkan = true;
                if (text.contains("unityplayer.dll")) flags.unity = true;
            }
            catch (Exception e) {}
        }
    }

    private static boolean isHelperExe(String name) {
        return name.contains("setup") || name.contains("install") || name.contains("uninstall")
            || name.contains("unins") || name.contains("update") || name.contains("config");
    }
}
