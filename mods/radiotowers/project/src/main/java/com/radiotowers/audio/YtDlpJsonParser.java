package com.radiotowers.audio;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Parseo puro (sin Minecraft) de la salida JSON de yt-dlp.
 *
 * <p>{@link #parseSingle(String)} consume {@code --dump-single-json}: título, URL directa
 * del medio, cabeceras HTTP, duración y autor, buscados por nombre de campo en vez de por
 * posición de línea. {@link #parsePlaylist(String, int)} consume la salida de
 * {@code --flat-playlist -J}: la lista {@code entries} con {@code webpage_url} y título.</p>
 */
public final class YtDlpJsonParser {
    public static final int MAX_TITLE_LENGTH = 96;

    /** Medio único ya resuelto a URL directa reproducible. */
    public record Media(String title, String url, String httpHeadersJson,
                        long durationSeconds, String uploader, String webpageUrl) {}

    /** Entrada de una lista/búsqueda plana: URL de la página, título, duración y canal/autor. */
    public record Entry(String url, String title, long durationSeconds, String uploader) {}

    private YtDlpJsonParser() {}

    public static Media parseSingle(String json) throws IOException {
        JsonObject root = parseObject(json);
        String url = optString(root, "url", "");
        if (url.isBlank()) {
            throw new IOException("yt-dlp no devolvió la URL del audio.");
        }
        String headersJson = "{}";
        JsonElement headers = root.get("http_headers");
        if (headers != null && headers.isJsonObject()) {
            headersJson = headers.toString();
        }
        String webpage = optString(root, "webpage_url", url);
        return new Media(
                truncate(optString(root, "title", "")),
                url.trim(),
                headersJson,
                optLong(root, "duration"),
                truncate(optString(root, "uploader", optString(root, "channel", "")), 64),
                webpage
        );
    }

    public static List<Entry> parsePlaylist(String json, int maxEntries) {
        JsonElement root;
        try {
            root = JsonParser.parseString(json == null ? "" : json);
        } catch (RuntimeException | StackOverflowError ex) {
            return List.of();
        }
        JsonArray array = null;
        if (root.isJsonArray()) {
            array = root.getAsJsonArray();
        } else if (root.isJsonObject()) {
            JsonElement entries = root.getAsJsonObject().get("entries");
            if (entries != null && entries.isJsonArray()) array = entries.getAsJsonArray();
        }
        if (array == null) return List.of();

        int limit = Math.max(1, maxEntries);
        List<Entry> result = new ArrayList<>();
        for (JsonElement element : array) {
            if (result.size() >= limit) break;
            if (!element.isJsonObject()) continue;
            JsonObject entry = element.getAsJsonObject();
            String url = optString(entry, "webpage_url", "");
            if (url.isBlank()) url = optString(entry, "url", "");
            if (url.isBlank()) {
                String id = optString(entry, "id", "");
                if (!id.isBlank()) url = "https://www.youtube.com/watch?v=" + id;
            }
            if (url.isBlank() || !looksHttp(url)) continue;
            String title = optString(entry, "title", "");
            if (title.isBlank()) title = "Track " + (result.size() + 1);
            String uploader = optString(entry, "uploader", optString(entry, "channel", ""));
            result.add(new Entry(url.trim(), truncate(title), optLong(entry, "duration"), truncate(uploader, 64)));
        }
        return List.copyOf(result);
    }

    private static JsonObject parseObject(String json) throws IOException {
        JsonElement parsed;
        try {
            parsed = JsonParser.parseString(json == null ? "" : json);
        } catch (RuntimeException | StackOverflowError ex) {
            throw new IOException("yt-dlp devolvió una respuesta no válida.", ex);
        }
        if (!parsed.isJsonObject()) {
            throw new IOException("yt-dlp devolvió una respuesta no válida.");
        }
        return parsed.getAsJsonObject();
    }

    private static boolean looksHttp(String url) {
        String lower = url.strip().toLowerCase(java.util.Locale.ROOT);
        return lower.startsWith("http://") || lower.startsWith("https://");
    }

    private static String optString(JsonObject object, String key, String fallback) {
        JsonElement value = object.get(key);
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) return fallback;
        return value.getAsString();
    }

    private static long optLong(JsonObject object, String key) {
        JsonElement value = object.get(key);
        if (value == null || !value.isJsonPrimitive()) return -1;
        try {
            if (value.getAsJsonPrimitive().isNumber()) return Math.round(value.getAsDouble());
            if (value.getAsJsonPrimitive().isString()) return Math.round(Double.parseDouble(value.getAsString()));
        } catch (RuntimeException ignored) {
            return -1;
        }
        return -1;
    }

    private static String truncate(String text) {
        return truncate(text, MAX_TITLE_LENGTH);
    }

    private static String truncate(String text, int max) {
        if (text == null) return "";
        String clean = text.replace('\r', ' ').replace('\n', ' ').strip();
        return clean.length() > max ? clean.substring(0, max) : clean;
    }
}
