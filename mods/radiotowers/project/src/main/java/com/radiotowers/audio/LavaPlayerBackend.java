package com.radiotowers.audio;

import com.radiotowers.RadioTowersMod;
import com.sedmelluq.discord.lavaplayer.format.AudioDataFormat;
import com.sedmelluq.discord.lavaplayer.format.Pcm16AudioDataFormat;
import com.sedmelluq.discord.lavaplayer.player.AudioLoadResultHandler;
import com.sedmelluq.discord.lavaplayer.player.AudioPlayer;
import com.sedmelluq.discord.lavaplayer.player.AudioPlayerManager;
import com.sedmelluq.discord.lavaplayer.player.DefaultAudioPlayerManager;
import com.sedmelluq.discord.lavaplayer.source.http.HttpAudioSourceManager;
import com.sedmelluq.discord.lavaplayer.source.soundcloud.SoundCloudAudioSourceManager;
import com.sedmelluq.discord.lavaplayer.tools.FriendlyException;
import com.sedmelluq.discord.lavaplayer.track.AudioPlaylist;
import com.sedmelluq.discord.lavaplayer.track.AudioTrack;
import dev.lavalink.youtube.YoutubeAudioSourceManager;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Motor de fuentes en servidor basado en LavaPlayer (sin binarios externos):
 * resuelve enlaces de YouTube, SoundCloud y streams http(s) directos y entrega
 * PCM 48 kHz estéreo que {@link AudioStreamManager} convierte a mono y codifica
 * a Opus como el resto de fuentes. Es el respaldo moderno frente a yt-dlp/FFmpeg;
 * si LavaPlayer no puede cargar una fuente, el llamador puede caer a FFmpeg.
 */
public final class LavaPlayerBackend {
    public static final int CHANNELS = 2;
    public static final int SAMPLE_RATE = 48_000;
    public static final int FRAME_SAMPLES = 960;

    /** Formato de salida: PCM16 big-endian tal como lo entrega player.provide(). */
    public static final AudioDataFormat FORMAT =
            new Pcm16AudioDataFormat(CHANNELS, SAMPLE_RATE, FRAME_SAMPLES, true);

    private static final long LOAD_TIMEOUT_SECONDS = 45;
    private static volatile AudioPlayerManager manager;

    private LavaPlayerBackend() {}

    /** La fuente no pudo cargarse (red, formato o plataforma): el llamador puede usar FFmpeg como respaldo. */
    public static final class LavaLoadException extends IOException {
        public LavaLoadException(String message) {
            super(message);
        }

        public LavaLoadException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    /** Una pista de la lista que sigue a la primera (para encolar). */
    public record UpNext(String uri, String title, boolean stream) {}

    /** Resultado de cargar una fuente y empezar a reproducirla. */
    public record LoadedSource(AudioPlayer player, AudioTrack track, String title, boolean stream,
                                List<UpNext> upNext) {}

    /** Resultado de resolver una fuente sin reproducirla (títulos/expansión de cola). */
    public record ResolvedSource(String title, boolean stream, List<UpNext> upNext) {}

    private record ResolvedInternal(AudioTrack track, String title, boolean stream, List<UpNext> upNext) {}

    /** Normaliza el modo configurado: "lavaplayer", "ffmpeg" o "auto" (por defecto). */
    public static String normalizeMode(String raw) {
        if (raw == null) return "auto";
        return switch (raw.trim().toLowerCase(Locale.ROOT)) {
            case "lavaplayer", "lava" -> "lavaplayer";
            case "ffmpeg" -> "ffmpeg";
            default -> "auto";
        };
    }

    private static AudioPlayerManager manager() {
        AudioPlayerManager local = manager;
        if (local != null) return local;
        synchronized (LavaPlayerBackend.class) {
            if (manager != null) return manager;
            DefaultAudioPlayerManager created = new DefaultAudioPlayerManager();
            created.setFrameBufferDuration(1000);
            created.setPlayerCleanupThreshold(Long.MAX_VALUE);
            // YouTube moderno (con resolución de retos JS) en lugar del gestor clásico de LavaPlayer.
            try {
                created.registerSourceManager(new YoutubeAudioSourceManager());
            } catch (Throwable t) {
                RadioTowersMod.LOGGER.warn("No se pudo registrar la fuente de YouTube de LavaPlayer: {}", t.getMessage());
            }
            created.registerSourceManager(SoundCloudAudioSourceManager.createDefault());
            created.registerSourceManager(new HttpAudioSourceManager());
            created.getConfiguration().setOutputFormat(FORMAT);
            manager = created;
            return created;
        }
    }

    /**
     * Carga la fuente indicada y comienza a reproducir su primera pista.
     * Si es una playlist, {@link LoadedSource#upNext()} trae el resto para encolar.
     */
    public static LoadedSource load(String identifier) throws IOException {
        ResolvedInternal resolved = resolveInternal(identifier);
        AudioTrack track = resolved.track();
        if (track == null) {
            throw new LavaLoadException("LavaPlayer no devolvió ninguna pista para la fuente.");
        }
        AudioPlayer player = manager().createPlayer();
        boolean started = player.startTrack(track, true);
        if (!started) {
            player.destroy();
            throw new LavaLoadException("LavaPlayer no pudo iniciar la pista.");
        }
        return new LoadedSource(player, track, resolved.title(), resolved.stream(), resolved.upNext());
    }

    /** Resuelve la fuente sin reproducirla (para títulos de la cola). */
    public static ResolvedSource resolve(String identifier) throws IOException {
        ResolvedInternal resolved = resolveInternal(identifier);
        if (resolved.track() != null) resolved.track().stop();
        return new ResolvedSource(resolved.title(), resolved.stream(), resolved.upNext());
    }

    private static ResolvedInternal resolveInternal(String identifier) throws IOException {
        CompletableFuture<ResolvedInternal> result = new CompletableFuture<>();
        try {
            manager().loadItem(identifier, new AudioLoadResultHandler() {
                @Override
                public void trackLoaded(AudioTrack track) {
                    result.complete(new ResolvedInternal(track, titleOf(track), track.getInfo().isStream, List.of()));
                }

                @Override
                public void playlistLoaded(AudioPlaylist playlist) {
                    List<AudioTrack> tracks = playlist.getTracks();
                    if (tracks.isEmpty()) {
                        result.complete(new ResolvedInternal(null, "", false, List.of()));
                        return;
                    }
                    AudioTrack first = tracks.get(0);
                    List<UpNext> upNext = new ArrayList<>();
                    for (int i = 1; i < tracks.size(); i++) {
                        AudioTrack t = tracks.get(i);
                        String uri = t.getInfo().uri;
                        if (uri != null && !uri.isEmpty()) {
                            upNext.add(new UpNext(uri, titleOf(t), t.getInfo().isStream));
                        }
                        t.stop();
                    }
                    result.complete(new ResolvedInternal(first, titleOf(first), first.getInfo().isStream,
                            List.copyOf(upNext)));
                }

                @Override
                public void noMatches() {
                    result.complete(new ResolvedInternal(null, "", false, List.of()));
                }

                @Override
                public void loadFailed(FriendlyException exception) {
                    result.completeExceptionally(new LavaLoadException(
                            "LavaPlayer no pudo cargar la fuente: " + exception.getMessage(), exception));
                }
            }).get(LOAD_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new LavaLoadException("Se interrumpió la carga con LavaPlayer.", e);
        } catch (ExecutionException e) {
            if (e.getCause() instanceof LavaLoadException lava) throw lava;
            throw new LavaLoadException("LavaPlayer no pudo cargar la fuente: " + rootMessage(e), e);
        } catch (TimeoutException e) {
            throw new LavaLoadException("LavaPlayer tardó demasiado en cargar la fuente (" + LOAD_TIMEOUT_SECONDS + " s).", e);
        }
        return result.join();
    }

    private static String titleOf(AudioTrack track) {
        String title = track.getInfo().title;
        return title == null || title.isBlank() ? track.getInfo().identifier : title;
    }

    private static String rootMessage(Throwable t) {
        Throwable cursor = t;
        while (cursor.getCause() != null) cursor = cursor.getCause();
        return cursor.getMessage() != null ? cursor.getMessage() : cursor.toString();
    }
}
