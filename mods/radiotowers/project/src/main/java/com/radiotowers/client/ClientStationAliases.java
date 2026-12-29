package com.radiotowers.client;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.radiotowers.radio.RadioNetworkManager;
import net.neoforged.fml.loading.FMLPaths;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/** Alias locales de emisora (solo este cliente, invisibles para el servidor y otros jugadores),
 *  persistidos en config/radiotowers/aliases.json. Se muestran en HUD, receptor y directorio. */
public final class ClientStationAliases {
    private static final Gson GSON = new GsonBuilder().create();
    private static Map<String, String> aliases;

    private ClientStationAliases() {}

    private static final String HUD_HIDDEN_KEY = "__hud_hidden";

    public static boolean hudHidden() {
        return "true".equals(load().get(HUD_HIDDEN_KEY));
    }

    public static boolean setHudHidden(boolean hidden) {
        Map<String, String> map = load();
        synchronized (ClientStationAliases.class) {
            if (hidden) map.put(HUD_HIDDEN_KEY, "true");
            else map.remove(HUD_HIDDEN_KEY);
        }
        save(map);
        return hidden;
    }

    private static final String HUD_POS_KEY = "__hud_pos";

    /** Esquina de la tarjetita: 0 inferior derecha (defecto), 1 inferior izquierda, 2 superior derecha, 3 superior izquierda. */
    public static int hudPos() {
        try {
            return Math.floorMod(Integer.parseInt(load().getOrDefault(HUD_POS_KEY, "0")), 4);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    public static int cycleHudPos() {
        int next = (hudPos() + 1) % 4;
        Map<String, String> map = load();
        synchronized (ClientStationAliases.class) {
            map.put(HUD_POS_KEY, Integer.toString(next));
        }
        save(map);
        return next;
    }

    private static synchronized Map<String, String> load() {
        if (aliases != null) return aliases;
        aliases = new LinkedHashMap<>();
        try {
            Path file = file();
            if (Files.exists(file)) {
                String text = Files.readString(file, StandardCharsets.UTF_8);
                if (text != null && !text.isBlank()) {
                    JsonObject obj = JsonParser.parseString(text).getAsJsonObject();
                    for (var entry : obj.entrySet()) {
                        if (entry.getValue().isJsonPrimitive()) {
                            aliases.put(entry.getKey(), entry.getValue().getAsString());
                        }
                    }
                }
            }
        } catch (RuntimeException | IOException ignored) {
        }
        return aliases;
    }

    private static Path file() {
        return FMLPaths.CONFIGDIR.get().resolve("radiotowers").resolve("aliases.json");
    }

    private static String key(double frequency) {
        return String.format(Locale.ROOT, "%.1f", RadioNetworkManager.normalizeFreq(frequency));
    }

    public static String get(double frequency) {
        return load().get(key(frequency));
    }

    /** Guarda (o borra si name esta vacio) el alias. Devuelve true si hubo cambio. */
    public static boolean set(double frequency, String name) {
        Map<String, String> map = load();
        String safe = name == null ? "" : name.trim();
        if (safe.length() > 32) safe = safe.substring(0, 32);
        boolean changed;
        synchronized (ClientStationAliases.class) {
            changed = safe.isEmpty()
                    ? map.remove(key(frequency)) != null
                    : !safe.equals(map.put(key(frequency), safe));
        }
        if (changed) save(map);
        return changed;
    }

    private static void save(Map<String, String> map) {
        try {
            Path file = file();
            if (file.getParent() != null) Files.createDirectories(file.getParent());
            Map<String, String> snapshot;
            synchronized (ClientStationAliases.class) {
                snapshot = new LinkedHashMap<>(map);
            }
            Files.writeString(file, GSON.toJson(snapshot), StandardCharsets.UTF_8);
        } catch (RuntimeException | IOException ignored) {
        }
    }
}
