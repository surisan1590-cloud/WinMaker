package com.winlator.autogame;

import com.winlator.box64.Box64Preset;
import com.winlator.container.Container;
import com.winlator.container.DXWrappers;
import com.winlator.container.GraphicsDrivers;

import org.json.JSONException;
import org.json.JSONObject;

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
