package com.winlator.autogame;

import android.app.ActivityManager;
import android.content.Context;
import android.os.Build;

import com.winlator.core.AppUtils;

// Reads this phone's real specs and picks a performance tier,
// so the app can choose a container setup that fits the phone.
public class DeviceSpecs {
    public static final int TIER_LOW = 0;
    public static final int TIER_MID = 1;
    public static final int TIER_HIGH = 2;

    public String model = "";
    public int cores = 0;
    public long ramGB = 0;
    public int screenWidth = 0;
    public int screenHeight = 0;

    public static DeviceSpecs read(Context context) {
        DeviceSpecs specs = new DeviceSpecs();
        specs.model = Build.MODEL != null ? Build.MODEL : "Unknown phone";
        specs.cores = Runtime.getRuntime().availableProcessors();
        try {
            ActivityManager am = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
            ActivityManager.MemoryInfo info = new ActivityManager.MemoryInfo();
            am.getMemoryInfo(info);
            specs.ramGB = info.totalMem / (1024L * 1024L * 1024L);
        }
        catch (Exception e) {
            specs.ramGB = 0;
        }
        specs.screenWidth = AppUtils.getScreenWidth();
        specs.screenHeight = AppUtils.getScreenHeight();
        return specs;
    }

    public int tier() {
        if (cores <= 4 || (ramGB > 0 && ramGB < 6)) return TIER_LOW;
        if (cores <= 6 || ramGB < 10) return TIER_MID;
        return TIER_HIGH;
    }

    public String tierName() {
        int t = tier();
        if (t == TIER_LOW) return "Low";
        if (t == TIER_HIGH) return "High";
        return "Mid";
    }

    public String summary() {
        return model + "  •  " + cores + " cores  •  " + ramGB + " GB RAM  •  " + screenWidth + "x" + screenHeight + "  •  Tier: " + tierName();
    }
}
