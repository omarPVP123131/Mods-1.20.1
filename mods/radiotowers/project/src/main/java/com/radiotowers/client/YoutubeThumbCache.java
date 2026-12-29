package com.radiotowers.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.NativeImage;
import net.minecraft.resources.ResourceLocation;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Miniaturas de YouTube para los resultados de búsqueda de la consola: descarga en
 * segundo plano desde i.ytimg.com, registro como DynamicTexture en el hilo principal
 * y caché acotada (las texturas expulsadas quedan registradas en el TextureManager;
 * son ~48 imágenes pequeñas por sesión, asumido). Si una miniatura falla, se marca
 * y no se reintenta: la fila dibuja un marcador.
 */
final class YoutubeThumbCache {
    private static final int MAX_ENTRIES = 48;

    private static final Map<String, ResourceLocation> CACHE = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, ResourceLocation> eldest) {
            return size() > MAX_ENTRIES;
        }
    };
    private static final Set<String> IN_FLIGHT = ConcurrentHashMap.newKeySet();
    private static final Set<String> FAILED = ConcurrentHashMap.newKeySet();
    private static final ExecutorService POOL = Executors.newFixedThreadPool(2, r -> {
        Thread t = new Thread(r, "radiotowers-thumbs");
        t.setDaemon(true);
        return t;
    });

    private YoutubeThumbCache() {}

    /** ID del video en URLs watch (incl. music.youtube.com), youtu.be, shorts, embed o live; null si no hay. */
    static String videoIdOf(String url) {
        if (url == null || url.isBlank()) return null;
        String id = null;
        int shortStart = url.indexOf("youtu.be/");
        if (shortStart >= 0) {
            id = segment(url, shortStart + "youtu.be/".length());
        } else {
            int v = url.indexOf("v=");
            if (v >= 0) {
                id = segment(url, v + 2);
            } else {
                for (String marker : new String[]{"/shorts/", "/embed/", "/live/"}) {
                    int at = url.indexOf(marker);
                    if (at >= 0) {
                        id = segment(url, at + marker.length());
                        break;
                    }
                }
            }
        }
        if (id == null || id.length() < 6 || id.length() > 20) return null;
        for (int i = 0; i < id.length(); i++) {
            char c = id.charAt(i);
            if (!Character.isLetterOrDigit(c) && c != '_' && c != '-') return null;
        }
        return id;
    }

    private static String segment(String url, int from) {
        int end = from;
        while (end < url.length()) {
            char c = url.charAt(end);
            if (c == '&' || c == '?' || c == '#' || c == '/' || c == ' ') break;
            end++;
        }
        return url.substring(from, end);
    }

    /** Textura si ya está cargada; si no, lanza la descarga (una sola vez por video) y devuelve null. */
    static ResourceLocation get(String videoId) {
        synchronized (CACHE) {
            ResourceLocation tex = CACHE.get(videoId);
            if (tex != null) return tex;
        }
        if (!FAILED.contains(videoId) && IN_FLIGHT.add(videoId)) {
            POOL.submit(() -> load(videoId));
        }
        return null;
    }

    private static void load(String videoId) {
        try {
            byte[] bytes = download("https://i.ytimg.com/vi/" + videoId + "/mqdefault.jpg");
            NativeImage image = NativeImage.read(new ByteArrayInputStream(bytes));
            Minecraft.getInstance().execute(() -> {
                try {
                    DynamicTexture texture = new DynamicTexture(image);
                    ResourceLocation id = Minecraft.getInstance().getTextureManager()
                            .register("radiotowers:thumb/" + videoId, texture);
                    synchronized (CACHE) {
                        CACHE.put(videoId, id);
                    }
                } catch (RuntimeException ex) {
                    FAILED.add(videoId);
                } finally {
                    IN_FLIGHT.remove(videoId);
                }
            });
        } catch (Exception ex) {
            IN_FLIGHT.remove(videoId);
            FAILED.add(videoId);
        }
    }

    private static byte[] download(String spec) throws IOException {
        HttpURLConnection conn = (HttpURLConnection) new URL(spec).openConnection();
        conn.setConnectTimeout(5_000);
        conn.setReadTimeout(8_000);
        conn.setRequestProperty("User-Agent", "Mozilla/5.0");
        conn.setInstanceFollowRedirects(true);
        try {
            if (conn.getResponseCode() != HttpURLConnection.HTTP_OK) {
                throw new IOException("HTTP " + conn.getResponseCode());
            }
            try (InputStream in = conn.getInputStream()) {
                return in.readAllBytes();
            }
        } finally {
            conn.disconnect();
        }
    }
}
