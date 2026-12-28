package com.radiotowers.audio;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Lectura/escritura de playlists en formato M3U (#EXTM3U + #EXTINF) para compartirlas
 * como archivos entre mundos/servidores. Cada pista es un destino (archivo local relativo
 * a {@code audio/}, URL o URL de búsqueda) con su título visible.
 */
public final class M3uPlaylistIO {
    /** Una pista de playlist: destino + título legible (puede ser "" si el archivo no lo trae). */
    public record Track(String target, String label) {}

    private M3uPlaylistIO() {}

    public static void write(Path file, List<Track> tracks) throws IOException {
        if (file.getParent() != null) Files.createDirectories(file.getParent());
        try (BufferedWriter writer = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
            writer.write("#EXTM3U\n");
            for (Track track : tracks) {
                String label = singleLine(track.label());
                writer.write("#EXTINF:-1," + label + "\n");
                writer.write(singleLine(track.target()));
                writer.write("\n");
            }
        }
    }

    public static List<Track> read(Path file, int maxTracks) throws IOException {
        List<Track> tracks = new ArrayList<>();
        String pendingLabel = "";
        try (BufferedReader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (tracks.size() >= Math.max(1, maxTracks)) break;
                String clean = line.strip();
                if (clean.isEmpty()) continue;
                if (clean.startsWith("#EXTINF")) {
                    int comma = clean.indexOf(',');
                    pendingLabel = comma >= 0 ? clean.substring(comma + 1).strip() : "";
                    continue;
                }
                if (clean.startsWith("#")) {
                    // Comentario habitual de M3U, salvo que parezca un destino (un archivo
                    // cuyo nombre empieza por '#', una URL o una busqueda): ahi es una pista.
                    boolean looksLikeTrack = AudioTargetValidator.isLocalAudioName(clean)
                            || clean.contains("://") || AudioTargetValidator.isSearchTarget(clean);
                    if (!looksLikeTrack) continue;
                }
                if (clean.length() > AudioTargetValidator.MAX_TARGET_LENGTH) {
                    pendingLabel = "";
                    continue;
                }
                tracks.add(new Track(clean, pendingLabel));
                pendingLabel = "";
            }
        }
        return List.copyOf(tracks);
    }

    private static String singleLine(String text) {
        if (text == null) return "";
        return text.replace('\r', ' ').replace('\n', ' ').strip();
    }
}
