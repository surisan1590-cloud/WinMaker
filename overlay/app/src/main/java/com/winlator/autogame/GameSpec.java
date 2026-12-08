package com.winlator.autogame;

import com.winlator.box64.Box64Preset;
import com.winlator.container.Container;
import com.winlator.container.DXWrappers;
import com.winlator.container.GraphicsDrivers;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;

// A container preset for one game: which graphics wrapper, driver,
// screen size and Box64 preset to use. Wine version is always the
// main bundled Wine in v1 (other Wine versions need a manual install
// in Winlator Settings first).
public class GameSpec {
    public String name = "";
    public String dxwrapper = DXWrappers.DXVK;
    public String graphicsDriver = GraphicsDrivers.DEFAULT_VULKAN_DRIVER + "," + GraphicsDrivers.DEFAULT_OPENGL_DRIVER;
    public String screenSize = "1280x720";
    public String box64Preset = Box64Preset.DEFAULT;
    public String envVars = "";
    public String notes = "";

    public GameSpec() {
    }

    public GameSpec(String name) {
        this.name = name;
    }

    // Old or 2D games. WineD3D is light, no DXVK.
    public static GameSpec light2D() {
        GameSpec spec = new GameSpec("Light 2D");
        spec.dxwrapper = DXWrappers.WINED3D;
        spec.graphicsDriver = GraphicsDrivers.VIRGL + "," + GraphicsDrivers.GLADIO;
        spec.screenSize = "800x600";
        spec.box64Preset = Box64Preset.STABILITY;
        spec.notes = "Old or 2D games. Uses WineD3D so it runs light.";
        return spec;
    }

    // Very old 3D games (DirectX 8, e.g. GTA Vice City). DXVK does
    // NOT support DirectX 8 — it black-screens — so WineD3D is
    // required here. Low resolution: old games run best small.
    public static GameSpec oldDX8() {
        GameSpec spec = new GameSpec("Old DX8 3D");
        spec.dxwrapper = DXWrappers.WINED3D;
        spec.graphicsDriver = GraphicsDrivers.VIRGL + "," + GraphicsDrivers.GLADIO;
        spec.screenSize = "800x600";
        spec.box64Preset = Box64Preset.STABILITY;
        spec.notes = "Very old 3D games (DirectX 8, e.g. GTA Vice City). WineD3D — DXVK does not support DX8.";
        return spec;
    }

    // Older 3D games (DirectX 9). Good balance on most phones.
    public static GameSpec oldDX9() {
        GameSpec spec = new GameSpec("Old DX9 3D");
        spec.dxwrapper = DXWrappers.DXVK;
        spec.graphicsDriver = GraphicsDrivers.DEFAULT_VULKAN_DRIVER + "," + GraphicsDrivers.DEFAULT_OPENGL_DRIVER;
        spec.screenSize = "1280x720";
        spec.box64Preset = Box64Preset.INTERMEDIATE;
        spec.notes = "Older 3D games (DirectX 9). Good balance on most phones.";
        return spec;
    }

    // Newer 3D games (DirectX 11). Needs a strong phone.
    public static GameSpec dx11() {
        GameSpec spec = new GameSpec("DX11");
        spec.dxwrapper = DXWrappers.VKD3D;
        spec.graphicsDriver = GraphicsDrivers.DEFAULT_VULKAN_DRIVER + "," + GraphicsDrivers.DEFAULT_OPENGL_DRIVER;
        spec.screenSize = "1280x720";
        spec.box64Preset = Box64Preset.INTERMEDIATE;
        spec.notes = "Newer 3D games (DirectX 11). Needs a strong phone.";
        return spec;
    }

    // Heavy games. May still be slow on a phone.
    public static GameSpec heavy() {
        GameSpec spec = new GameSpec("Heavy 3D");
        spec.dxwrapper = DXWrappers.VKD3D;
        spec.graphicsDriver = GraphicsDrivers.DEFAULT_VULKAN_DRIVER + "," + GraphicsDrivers.DEFAULT_OPENGL_DRIVER;
        spec.screenSize = "1280x720";
        spec.box64Preset = Box64Preset.PERFORMANCE;
        spec.notes = "Heavy games. May be slow on a phone.";
        return spec;
    }

    public static GameSpec forTier(int tier) {
        if (tier == DeviceSpecs.TIER_LOW) return light2D();
        if (tier == DeviceSpecs.TIER_HIGH) return dx11();
        return oldDX9();
    }

    // Auto-fallback order for Container Search: the picked profile
    // first, then the next best profiles, one per tap. The app tries
    // them by itself — the user never picks a profile by hand.
    // Duplicates (same settings) are dropped.
    public static ArrayList<GameSpec> fallbackChain(GameSpec first) {
        ArrayList<GameSpec> chain = new ArrayList<>();
        addUnique(chain, first);
        addUnique(chain, oldDX8());
        addUnique(chain, light2D());
        addUnique(chain, oldDX9());
        addUnique(chain, dx11());
        addUnique(chain, heavy());
        return chain;
    }

    private static void addUnique(ArrayList<GameSpec> chain, GameSpec spec) {
        if (spec == null) return;
        for (GameSpec s : chain) if (s.sameSettingsAs(spec)) return;
        chain.add(spec);
    }

    // Auto-lower a picked profile to what this phone can handle:
    // resolution and Box64 preset are chosen from the phone tier.
    // A DX8 game already gets WineD3D + low resolution from its own
    // profile; this only lowers the graphics level further on
    // weaker phones. The app does this by itself — nobody picks
    // settings by hand. Returns a copy; the input is untouched.
    public static GameSpec forPhone(GameSpec base, int tier) {
        if (base == null) return null;
        GameSpec spec = new GameSpec(base.name);
        spec.dxwrapper = base.dxwrapper;
        spec.graphicsDriver = base.graphicsDriver;
        spec.screenSize = base.screenSize;
        spec.box64Preset = base.box64Preset;
        spec.envVars = base.envVars;
        spec.notes = base.notes;
        if (tier == DeviceSpecs.TIER_LOW) {
            spec.screenSize = "800x600";
            spec.box64Preset = Box64Preset.STABILITY;
        }
        else if (tier == DeviceSpecs.TIER_MID) {
            if ("1280x720".equals(spec.screenSize)) spec.screenSize = "1024x768";
            if (Box64Preset.PERFORMANCE.equals(spec.box64Preset)) spec.box64Preset = Box64Preset.INTERMEDIATE;
        }
        return spec;
    }

    public static GameSpec fromJSON(JSONObject obj) {
        GameSpec spec = new GameSpec(obj.optString("name", "Preset"));
        spec.dxwrapper = obj.optString("dxwrapper", spec.dxwrapper);
        spec.graphicsDriver = obj.optString("graphicsDriver", spec.graphicsDriver);
        spec.screenSize = obj.optString("screenSize", spec.screenSize);
        spec.box64Preset = obj.optString("box64Preset", spec.box64Preset);
        spec.envVars = obj.optString("envVars", "");
        spec.notes = obj.optString("notes", "");
        return spec;
    }

    public JSONObject toJSON() {
        JSONObject obj = new JSONObject();
        try {
            obj.put("name", name);
            obj.put("dxwrapper", dxwrapper);
            obj.put("graphicsDriver", graphicsDriver);
            obj.put("screenSize", screenSize);
            obj.put("box64Preset", box64Preset);
            obj.put("envVars", envVars);
            obj.put("notes", notes);
        }
        catch (JSONException e) {}
        return obj;
    }

    // Data passed to ContainerManager.createContainerAsync.
    public JSONObject toContainerData(String containerName) {
        JSONObject data = new JSONObject();
        try {
            data.put("name", containerName);
            data.put("screenSize", screenSize);
            data.put("dxwrapper", dxwrapper);
            data.put("graphicsDriver", graphicsDriver);
            data.put("box64Preset", box64Preset);
            if (envVars != null && !envVars.isEmpty()) data.put("envVars", Container.DEFAULT_ENV_VARS + " " + envVars);
        }
        catch (JSONException e) {}
        return data;
    }

    // Apply these settings to an existing container and save them.
    public void applyTo(Container container) {
        container.setScreenSize(screenSize);
        container.setDXWrapper(dxwrapper);
        container.setGraphicsDriver(graphicsDriver);
        container.setBox64Preset(box64Preset);
        if (envVars != null && !envVars.isEmpty()) container.setEnvVars(Container.DEFAULT_ENV_VARS + " " + envVars);
        container.saveData();
    }

    public boolean sameSettingsAs(GameSpec other) {
        if (other == null) return false;
        return dxwrapper.equals(other.dxwrapper)
            && graphicsDriver.equals(other.graphicsDriver)
            && screenSize.equals(other.screenSize)
            && box64Preset.equals(other.box64Preset)
            && envVars.equals(other.envVars);
    }
}
