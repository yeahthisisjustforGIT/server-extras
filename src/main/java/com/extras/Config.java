package com.extras;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

/** Lives in config/extras.json. The owner name stays on the server and is never in the jar. */
public class Config {
    public static class Data {
        public String owner = "";
        public double eyeHeight = 0.16;
        public double eyeSpacing = 0.12;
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
                if (data.owner == null) data.owner = "";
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
