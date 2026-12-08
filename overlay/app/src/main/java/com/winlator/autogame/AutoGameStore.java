package com.winlator.autogame;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;

// Small store for the games the user added: which zip, which
// container, which exe to play, and the current status.
public class AutoGameStore {
    public static class Game {
        public String name = "";
        public String zipName = "";
        // Where the game came from: "zip", "rar", "7z" or "folder".
        // Empty means an old v2 save (always a zip).
        public String sourceKind = "";
        public int containerId = -1;
        public String exePath = "";
        public String setupPath = "";
        public String specName = "";
        public String status = "Added";
        // Where Container Search is in the auto-fallback chain: each
        // tap tries the next profile by itself (0 = first profile).
        public int fallbackStep = 0;

        public JSONObject toJSON() {
            JSONObject obj = new JSONObject();
            try {
                obj.put("name", name);
                obj.put("zipName", zipName);
                obj.put("sourceKind", sourceKind);
                obj.put("containerId", containerId);
                obj.put("exePath", exePath);
                obj.put("setupPath", setupPath);
                obj.put("specName", specName);
                obj.put("status", status);
                obj.put("fallbackStep", fallbackStep);
            }
            catch (Exception e) {}
            return obj;
        }

        public static Game fromJSON(JSONObject obj) {
            Game game = new Game();
            game.name = obj.optString("name", "");
            game.zipName = obj.optString("zipName", "");
            game.sourceKind = obj.optString("sourceKind", "");
            game.containerId = obj.optInt("containerId", -1);
            game.exePath = obj.optString("exePath", "");
            game.setupPath = obj.optString("setupPath", "");
            game.specName = obj.optString("specName", "");
            game.status = obj.optString("status", "Added");
            game.fallbackStep = obj.optInt("fallbackStep", 0);
            return game;
        }
    }

    private final SharedPreferences prefs;

    public AutoGameStore(Context context) {
        prefs = context.getSharedPreferences("autogames", Context.MODE_PRIVATE);
    }

    public ArrayList<Game> loadGames() {
        ArrayList<Game> games = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(prefs.getString("games", "[]"));
            for (int i = 0; i < arr.length(); i++) games.add(Game.fromJSON(arr.getJSONObject(i)));
        }
        catch (Exception e) {}
        return games;
    }

    public void saveGames(ArrayList<Game> games) {
        try {
            JSONArray arr = new JSONArray();
            for (Game game : games) arr.put(game.toJSON());
            prefs.edit().putString("games", arr.toString()).apply();
        }
        catch (Exception e) {}
    }

    public void saveGame(Game game) {
        ArrayList<Game> games = loadGames();
        boolean replaced = false;
        for (int i = 0; i < games.size(); i++) {
            if (games.get(i).name.equals(game.name)) {
                games.set(i, game);
                replaced = true;
                break;
            }
        }
        if (!replaced) games.add(game);
        saveGames(games);
    }

    public void removeGame(String name) {
        ArrayList<Game> games = loadGames();
        for (int i = 0; i < games.size(); i++) {
            if (games.get(i).name.equals(name)) {
                games.remove(i);
                break;
            }
        }
        saveGames(games);
    }
}
