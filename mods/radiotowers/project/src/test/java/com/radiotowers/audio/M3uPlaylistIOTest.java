package com.radiotowers.audio;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class M3uPlaylistIOTest {
    @TempDir
    Path tempDir;

    @Test
    void roundTripsTracksWithLabels() throws Exception {
        Path file = tempDir.resolve("playlists/lista.m3u");
        List<M3uPlaylistIO.Track> tracks = List.of(
                new M3uPlaylistIO.Track("rock/tema.flac", "FLAC: tema.flac"),
                new M3uPlaylistIO.Track("https://youtu.be/abc123", "YT: Una canción"));
        M3uPlaylistIO.write(file, tracks);

        List<M3uPlaylistIO.Track> back = M3uPlaylistIO.read(file, 512);
        assertEquals(tracks, back);
        assertTrue(Files.readString(file).startsWith("#EXTM3U"));
    }

    @Test
    void readSkipsCommentsBlanksAndLongLines() throws Exception {
        Path file = tempDir.resolve("manual.m3u");
        String longLine = "x".repeat(AudioTargetValidator.MAX_TARGET_LENGTH + 10);
        Files.writeString(file, """
                #EXTM3U
                #EXTINF:-1,Título con, comas
                cancion.mp3

                # un comentario suelto
                https://example.com/track
                """ + longLine + "\n");
        List<M3uPlaylistIO.Track> tracks = M3uPlaylistIO.read(file, 512);
        assertEquals(2, tracks.size());
        assertEquals("cancion.mp3", tracks.get(0).target());
        assertEquals("Título con, comas", tracks.get(0).label());
        assertEquals("", tracks.get(1).label());
    }
}
