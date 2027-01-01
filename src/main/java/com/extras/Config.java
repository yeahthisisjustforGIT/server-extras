package com.extras;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

/** Lives in config/extras.json. Also remembers active chunk loaders. */
public class Config {
    public static class Data {
        public java.util.List<String> loaders = new java.util.ArrayList<>();
        public int eyeGap = 2, eyeRow = 1, eyeWidth = 1, eyeHeightPixels = 1, eyeOuterLayer = 1;
        public Map<String, String> auras = new HashMap<>();
    }

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("extras.json");
    public static Data data = new Data();

    public static void load() {
        try {
            if (Files.exists(FILE)) {
                Data read = GSON.fromJson(Files.readString(FILE), Data.class);
                if (read != null) data = read;
                if (data.auras == null) data.auras = new HashMap<>();
                if (data.loaders == null) data.loaders = new java.util.ArrayList<>();
            } else {
                save();
            }
        } catch (Exception e) {
            System.err.println("[extras] Could not read config: " + e);
        }
    }

    public static void save() {
        try {
            Files.writeString(FILE, GSON.toJson(data));
        } catch (Exception e) {
            System.err.println("[extras] Could not save config: " + e);
        }
    }
}
