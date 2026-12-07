package com.winlator.autogame;

import com.winlator.core.Callback;
import com.winlator.core.HttpUtils;

import org.json.JSONArray;
import org.json.JSONObject;

// "Container Search": looks up the online preset list for this game.
// The list lives in this project's repo (game_presets.json) so it can
// grow without an app update. If the game is not in the list, the
// callback gets null and the caller falls back to the phone-tier default.
public class GameSpecLookup {
    public static final String PRESETS_URL = "https://raw.githubusercontent.com/surisan1590-cloud/Winlator-Auto/main/game_presets.json";

    public static void lookup(String gameName, Callback<GameSpec> callback) {
        HttpUtils.download(PRESETS_URL, (content) -> {
            GameSpec found = null;
            if (content != null) {
                try {
                    JSONObject root = new JSONObject(content);
                    JSONArray presets = root.optJSONArray("presets");
                    String name = gameName.toLowerCase();
                    if (presets != null) {
                        for (int i = 0; i < presets.length(); i++) {
                            JSONObject preset = presets.getJSONObject(i);
                            String keywords = preset.optString("match", "").toLowerCase();
                            for (String keyword : keywords.split(",")) {
                                keyword = keyword.trim();
                                if (!keyword.isEmpty() && name.contains(keyword)) {
                                    found = GameSpec.fromJSON(preset);
                                    break;
                                }
                            }
                            if (found != null) break;
                        }
                    }
                }
                catch (Exception e) {}
            }
            callback.call(found);
        });
    }
}
