package com.radiotowers.audio;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

/**
 * Caché con TTL de resoluciones de yt-dlp: el medio directo (título, URL, cabeceras,
 * duración, autor) y las listas planas ya expandidas. Evita repetir ejecuciones de
 * yt-dlp cuando una pista vuelve a sonar o se consulta su título/metadatos.
 */
final class YoutubeResolveCache {
    /** Medio remoto ya resuelto a URL directa reproducible. */
    record CachedMedia(String title, String url, String httpHeaders,
                       long durationSeconds, String uploader) {}

    private record Slot<T>(T value, long expiresAtMillis) {}

    private static final int MAX_ENTRIES = 256;

    private final long ttlMillis;
    private final LongSupplier clock;
    private final ConcurrentHashMap<String, Slot<CachedMedia>> media = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Slot<List<YtDlpJsonParser.Entry>>> playlists = new ConcurrentHashMap<>();

    YoutubeResolveCache(long ttlMillis, LongSupplier clock) {
        this.ttlMillis = Math.max(1_000, ttlMillis);
        this.clock = clock == null ? System::currentTimeMillis : clock;
    }

    Optional<CachedMedia> media(String key) {
        return get(media, key);
    }

    void putMedia(String key, CachedMedia value) {
        put(media, key, value);
    }

    void evictMedia(String key) {
        if (key != null) media.remove(key);
    }

    Optional<List<YtDlpJsonParser.Entry>> entries(String key) {
        return get(playlists, key);
    }

    void putEntries(String key, List<YtDlpJsonParser.Entry> value) {
        put(playlists, key, List.copyOf(value));
    }

    int size() {
        return media.size() + playlists.size();
    }

    void clear() {
        media.clear();
        playlists.clear();
    }

    private <T> Optional<T> get(ConcurrentHashMap<String, Slot<T>> map, String key) {
        if (key == null) return Optional.empty();
        Slot<T> slot = map.get(key);
        if (slot == null) return Optional.empty();
        if (clock.getAsLong() >= slot.expiresAtMillis()) {
            map.remove(key, slot);
            return Optional.empty();
        }
        return Optional.ofNullable(slot.value());
    }

    private <T> void put(ConcurrentHashMap<String, Slot<T>> map, String key, T value) {
        if (key == null || value == null) return;
        if (map.size() >= MAX_ENTRIES) map.clear();
        map.put(key, new Slot<>(value, clock.getAsLong() + ttlMillis));
    }
}
