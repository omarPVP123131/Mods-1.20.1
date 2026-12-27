package com.radiotowers.audio;

import com.radiotowers.RadioTowersConfig;
import com.radiotowers.RadioTowersMod;
import com.radiotowers.radio.RadioNetworkManager;
import com.radiotowers.util.RadioText;
import com.radiotowers.voice.RadioVoicechatPlugin;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.sedmelluq.discord.lavaplayer.player.AudioPlayer;
import com.sedmelluq.discord.lavaplayer.player.event.AudioEventAdapter;
import com.sedmelluq.discord.lavaplayer.tools.FriendlyException;
import com.sedmelluq.discord.lavaplayer.track.AudioTrack;
import com.sedmelluq.discord.lavaplayer.track.AudioTrackEndReason;
import com.sedmelluq.discord.lavaplayer.track.playback.AudioFrame;
import de.maxhenkel.voicechat.api.opus.OpusEncoder;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

public final class AudioStreamManager {
    public static final Path AUDIO_DIR = Path.of("config", "radiotowers", "audio");
    private static final int SAMPLE_RATE = 48_000;
    private static final int FRAME_QUEUE_CAPACITY = 150;
    private static final int PREBUFFER_FRAMES = 10;
    private static final List<String> YOUTUBE_HTTP_HEADERS =
            List.of("User-Agent", "Accept", "Accept-Language", "Sec-Fetch-Mode");
    private static final DuckingTracker DUCKING = new DuckingTracker();

    public record TrackRequest(AudioTargetValidator.SourceKind kind, String target, String label) {
        public boolean isYouTube() {
            return kind == AudioTargetValidator.SourceKind.YOUTUBE;
        }
    }
    private record YoutubeMedia(String title, String url, String httpHeaders) {}

    @FunctionalInterface
    private interface FfmpegCommandBuilder {
        List<String> build(long startSeconds);
    }

    private static final RadioAudioEngine<TrackRequest, MinecraftServer> ENGINE = new RadioAudioEngine<>(
            AudioStreamManager::startPlayback,
            (track, error) -> RadioTowersMod.LOGGER.error("No se pudo iniciar {}: {}", track.label(), error.getMessage(), error)
    );

    private AudioStreamManager() {}

    public static void notifyVoiceActivity(double frequency) {
        DUCKING.notifyVoice(frequency);
    }

    public static boolean isDuckingActive(double frequency) {
        return DUCKING.isActive(frequency);
    }

    public static void ensureAudioDirectory() {
        try {
            Files.createDirectories(AUDIO_DIR);
        } catch (IOException e) {
            RadioTowersMod.LOGGER.error("No se pudo crear {}", AUDIO_DIR, e);
        }
    }

    public static List<String> listLocalAudioFiles() {
        ensureAudioDirectory();
        try (Stream<Path> files = Files.list(AUDIO_DIR)) {
            return files.filter(Files::isRegularFile)
                    .map(p -> p.getFileName().toString())
                    .filter(name -> {
                        String lower = name.toLowerCase(Locale.ROOT);
                        return lower.endsWith(".mp3") || lower.endsWith(".wav")
                                || lower.endsWith(".ogg") || lower.endsWith(".m4a");
                    })
                    .sorted(String.CASE_INSENSITIVE_ORDER)
                    .limit(128)
                    .toList();
        } catch (IOException e) {
            RadioTowersMod.LOGGER.error("No se pudieron listar los audios locales de {}", AUDIO_DIR, e);
            return List.of();
        }
    }

    public static String getActiveLabel(double frequency) {
        return ENGINE.getCurrentTrack(frequency).map(TrackRequest::label).orElse("");
    }

    public static int getQueueSize(double frequency) {
        return ENGINE.getQueueSize(frequency);
    }

    public static List<String> getQueueLabels(double frequency) {
        return ENGINE.getQueueTracks(frequency).stream()
                .map(TrackRequest::label)
                .limit(128)
                .toList();
    }

    public static boolean isPaused(double frequency) {
        return ENGINE.isPaused(frequency);
    }

    public static RadioAudioEngine.LoopMode getLoopMode(double frequency) {
        return ENGINE.getLoopMode(frequency);
    }

    public static RadioAudioEngine.LoopMode cycleLoopMode(double frequency) {
        return ENGINE.cycleLoopMode(frequency);
    }

    public static boolean hasHistory(double frequency) {
        return ENGINE.hasHistory(frequency);
    }

    private static boolean youtubeEnabled() {
        try {
            return RadioTowersConfig.ALLOW_YOUTUBE.get();
        } catch (RuntimeException ignored) {
            // Unit tests run without a loaded ModConfigSpec; keep URLs usable there.
            return true;
        }
    }

    private static boolean streamsEnabled() {
        try {
            return RadioTowersConfig.ALLOW_STREAMS.get();
        } catch (RuntimeException ignored) {
            return true;
        }
    }

    /** Modo de motor web: "auto", "lavaplayer" o "ffmpeg" (ver audioSourceMode en la config). */
    private static String audioSourceMode() {
        try {
            return LavaPlayerBackend.normalizeMode(RadioTowersConfig.AUDIO_SOURCE_MODE.get());
        } catch (RuntimeException ignored) {
            return "auto";
        }
    }

    private static boolean lavaPreferred() {
        return !"ffmpeg".equals(audioSourceMode());
    }

    private static String plain(String key, Object... args) {
        return RadioText.str(key, args);
    }

    private static Component error(String key, Object... args) {
        return RadioText.tr(key, args).withStyle(net.minecraft.ChatFormatting.RED);
    }

    public static synchronized Component enqueue(MinecraftServer server, double frequency, String target) {
        double freq = RadioNetworkManager.normalizeFreq(frequency);
        AudioTargetValidator.Validation validation = AudioTargetValidator.validate(target, AUDIO_DIR, youtubeEnabled(), streamsEnabled());
        if (!validation.valid()) return validation.errorComponent().withStyle(net.minecraft.ChatFormatting.RED);
        if (!RadioVoicechatPlugin.isAvailable()) return error("message.radiotowers.error.voicechat_required");

        String clean = target.trim();
        TrackRequest request = makeRequest(validation.kind(), clean);
        boolean wasIdle = ENGINE.getCurrentTrack(freq).isEmpty();
        ENGINE.enqueue(freq, request, server);
        if (validation.youtube() && !wasIdle) {
            resolveQueuedYouTubeAsync(server, freq, request);
        }
        if (wasIdle) {
            return RadioText.tr("message.radiotowers.status.playing", request.label(), formatFrequency(freq));
        }
        return RadioText.tr("message.radiotowers.status.queued", ENGINE.getQueueSize(freq), request.label());
    }

    public static synchronized Component enqueueAllLocal(MinecraftServer server, double frequency, List<String> candidates) {
        double freq = RadioNetworkManager.normalizeFreq(frequency);
        if (!RadioVoicechatPlugin.isAvailable()) {
            return error("message.radiotowers.error.voicechat_required");
        }
        int added = 0;
        for (String file : candidates) {
            AudioTargetValidator.Validation validation = AudioTargetValidator.validate(file, AUDIO_DIR, false);
            if (!validation.valid()) continue;
            ENGINE.enqueue(freq, makeRequest(validation.kind(), file.trim()), server);
            added++;
        }
        if (added == 0) return error("message.radiotowers.error.no_local_audio");
        return RadioText.tr("message.radiotowers.status.queued_all", added, formatFrequency(freq));
    }

    public static synchronized Component startImmediate(MinecraftServer server, double frequency, boolean isYouTube, String target) {
        double freq = RadioNetworkManager.normalizeFreq(frequency);
        if (isYouTube && !youtubeEnabled()) {
            return error("message.radiotowers.error.url.youtube_disabled");
        }
        if (!isYouTube && AudioTargetValidator.looksLikeHttpUrl(target)) {
            return error("message.radiotowers.error.url.use_stream");
        }
        AudioTargetValidator.Validation validation = AudioTargetValidator.validate(
                target, AUDIO_DIR, youtubeEnabled(), streamsEnabled());
        if (!validation.valid()) return validation.errorComponent().withStyle(net.minecraft.ChatFormatting.RED);
        if (isYouTube && validation.kind() == AudioTargetValidator.SourceKind.LOCAL) {
            return error("message.radiotowers.error.url.invalid_youtube");
        }
        if (!RadioVoicechatPlugin.isAvailable()) return error("message.radiotowers.error.voicechat_required");

        TrackRequest request = makeRequest(validation.kind(), target.trim());
        ENGINE.playNow(freq, request, server);
        return RadioText.tr("message.radiotowers.status.playing", request.label(), formatFrequency(freq));
    }

    private static String formatFrequency(double freq) {
        return String.format(Locale.ROOT, "%.1f MHz", freq);
    }

    public static synchronized boolean playQueuedAt(MinecraftServer server, double frequency, int index) {
        if (!RadioVoicechatPlugin.isAvailable()) return false;
        return ENGINE.playQueuedAt(frequency, index);
    }

    public static synchronized boolean previous(MinecraftServer server, double frequency) {
        if (!RadioVoicechatPlugin.isAvailable()) return false;
        return ENGINE.previous(frequency);
    }

    public static synchronized boolean removeQueuedAt(double frequency, int index) {
        return ENGINE.removeQueuedAt(frequency, index);
    }

    public static synchronized boolean moveQueued(double frequency, int fromIndex, int toIndex) {
        return ENGINE.moveQueued(frequency, fromIndex, toIndex);
    }

    public static synchronized boolean skip(MinecraftServer server, double frequency) {
        return ENGINE.skip(frequency);
    }

    public static synchronized boolean pause(double frequency) {
        return ENGINE.pause(frequency);
    }

    public static synchronized boolean resume(double frequency) {
        return ENGINE.resume(frequency);
    }

    public static synchronized boolean seek(double frequency, int seconds) {
        return ENGINE.seekSeconds(frequency, seconds);
    }

    public static synchronized void clearQueue(double frequency) {
        ENGINE.clearQueue(frequency);
    }

    public static synchronized boolean stop(double frequency) {
        return ENGINE.stop(frequency);
    }

    public static synchronized void stopAll() {
        ENGINE.stopAll();
        DUCKING.clear();
    }

    private static TrackRequest makeRequest(AudioTargetValidator.SourceKind kind, String target) {
        if (kind == AudioTargetValidator.SourceKind.YOUTUBE) return new TrackRequest(kind, target,
                YouTubePlaylistResolver.isPlaylistUrl(target)
                        ? plain("message.radiotowers.label.youtube_loading_playlist")
                        : plain("message.radiotowers.label.youtube_loading"));
        if (kind == AudioTargetValidator.SourceKind.STREAM) {
            String host;
            try {
                String parsed = URI.create(target).getHost();
                host = parsed != null ? parsed : target;
            } catch (RuntimeException ignored) {
                host = target;
            }
            return new TrackRequest(kind, target, "STREAM: " + host);
        }
        String filename = Path.of(target).getFileName().toString();
        String ext = filename.substring(filename.lastIndexOf('.') + 1).toUpperCase(Locale.ROOT);
        return new TrackRequest(AudioTargetValidator.SourceKind.LOCAL, target, ext + ": " + filename);
    }

    /** Resuelve títulos de videos/playlists de YouTube mientras esperan en cola para mostrarlos en la UI. */
    private static void resolveQueuedYouTubeAsync(MinecraftServer server, double frequency, TrackRequest placeholder) {
        CompletableFuture.runAsync(() -> {
            try {
                if (lavaPreferred()) {
                    LavaPlayerBackend.ResolvedSource resolved =
                            LavaPlayerBackend.resolve(placeholder.target());
                    if (!resolved.upNext().isEmpty()) {
                        List<TrackRequest> expanded = new ArrayList<>();
                        expanded.add(new TrackRequest(AudioTargetValidator.SourceKind.YOUTUBE,
                                placeholder.target(), "YT: " + resolved.title()));
                        for (LavaPlayerBackend.UpNext next : resolved.upNext()) {
                            expanded.add(new TrackRequest(AudioTargetValidator.SourceKind.YOUTUBE,
                                    next.uri(), "YT: " + next.title()));
                        }
                        ENGINE.replaceQueuedTrack(frequency, r -> r == placeholder, expanded, server);
                    } else if (!resolved.title().isEmpty()) {
                        TrackRequest named = new TrackRequest(AudioTargetValidator.SourceKind.YOUTUBE,
                                placeholder.target(), "YT: " + resolved.title());
                        ENGINE.replaceQueuedTrack(frequency, r -> r == placeholder, List.of(named), server);
                    }
                    return;
                }
                YoutubeTools.Executables tools = YoutubeTools.ensureAvailable();
                if (YouTubePlaylistResolver.isPlaylistUrl(placeholder.target())) {
                    List<YouTubePlaylistResolver.Video> videos =
                            resolveYoutubePlaylist(placeholder.target(), null, tools.ytDlp());
                    if (!videos.isEmpty()) {
                        List<TrackRequest> expanded = videos.stream()
                                .map(v -> new TrackRequest(AudioTargetValidator.SourceKind.YOUTUBE, v.url(), "YT: " + v.title()))
                                .toList();
                        ENGINE.replaceQueuedTrack(frequency, r -> r == placeholder, expanded, server);
                    }
                } else {
                    String title = resolveYoutubeTitle(placeholder.target(), tools.ytDlp());
                    if (!title.isEmpty()) {
                        TrackRequest named = new TrackRequest(AudioTargetValidator.SourceKind.YOUTUBE, placeholder.target(), "YT: " + title);
                        ENGINE.replaceQueuedTrack(frequency, r -> r == placeholder, List.of(named), server);
                    }
                }
            } catch (Exception ignored) {
                // Si falla el pre-resuelto, runTrack lo volverá a intentar al reproducirse.
            }
        });
    }

    private static RadioAudioEngine.PlaybackHandle startPlayback(
            double frequency, TrackRequest track, MinecraftServer server, long generation
    ) {
        ActiveStream stream = new ActiveStream(frequency, generation, track.label());
        Thread worker = new Thread(() -> runTrack(server, stream, track), "RadioTowers-Audio-" + frequency);
        worker.setDaemon(true);
        stream.thread = worker;
        worker.start();
        return stream;
    }

    private static void runTrack(MinecraftServer server, ActiveStream stream, TrackRequest track) {
        OpusEncoder encoder = null;
        boolean advanceQueue = false;
        try {
            encoder = RadioVoicechatPlugin.createEncoder();
            if (encoder == null) throw new IOException("Could not create the Simple Voice Chat Opus encoder.");
            if (track.kind() != AudioTargetValidator.SourceKind.LOCAL && lavaPreferred()
                    && pumpLavaIfAvailable(server, stream, track, encoder)) {
                advanceQueue = stream.running.get();
                return;
            }
            if (track.isYouTube()) {
                if (!youtubeEnabled()) throw new IOException(plain("message.radiotowers.error.url.youtube_disabled"));
                YoutubeTools.Executables tools = YoutubeTools.ensureAvailable();
                List<YouTubePlaylistResolver.Video> playlist = resolveYoutubePlaylist(track.target(), stream, tools.ytDlp());
                if (playlist.size() > 1) {
                    for (int i = 1; i < playlist.size(); i++) {
                        YouTubePlaylistResolver.Video video = playlist.get(i);
                        ENGINE.enqueue(stream.frequency,
                                new TrackRequest(AudioTargetValidator.SourceKind.YOUTUBE, video.url(), "YT: " + video.title()), server);
                    }
                    YouTubePlaylistResolver.Video first = playlist.getFirst();
                    ENGINE.updateCurrentTrack(stream.frequency, stream.generation,
                            new TrackRequest(AudioTargetValidator.SourceKind.YOUTUBE, first.url(), "YT: " + first.title()));
                    pumpYouTube(server, stream, new TrackRequest(AudioTargetValidator.SourceKind.YOUTUBE, first.url(), first.title()), encoder, tools);
                } else if (playlist.size() == 1) {
                    YouTubePlaylistResolver.Video only = playlist.getFirst();
                    ENGINE.updateCurrentTrack(stream.frequency, stream.generation,
                            new TrackRequest(AudioTargetValidator.SourceKind.YOUTUBE, only.url(), "YT: " + only.title()));
                    pumpYouTube(server, stream, new TrackRequest(AudioTargetValidator.SourceKind.YOUTUBE, only.url(), only.title()), encoder, tools);
                } else {
                    pumpYouTube(server, stream, track, encoder, tools);
                }
            } else if (track.kind() == AudioTargetValidator.SourceKind.STREAM) {
                pumpStreamFfmpeg(server, stream, track.target(), encoder);
            } else {
                AudioTargetValidator.Validation validation = AudioTargetValidator.validate(track.target(), AUDIO_DIR, false);
                if (!validation.valid()) throw new IOException(validation.errorComponent().getString());
                Path localFile = validation.file();
                if (localFile.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".m4a")) {
                    pumpLocalM4a(server, stream, localFile, encoder);
                } else {
                    DecodedAudio decoded = AudioFileDecoder.decode(localFile);
                    short[] mono = MonoResampler.resample(decoded.samples(), decoded.channels(), decoded.sampleRate());
                    if (mono.length == 0) throw new IOException("El archivo no contiene audio decodificable.");
                    pumpSamples(server, stream, mono, encoder);
                }
            }
            advanceQueue = stream.running.get();
        } catch (IOException e) {
            if (stream.running.get()) {
                RadioTowersMod.LOGGER.error("Error de audio ({}): {}", track.label(), e.getMessage());
                advanceQueue = true;
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (RuntimeException e) {
            if (stream.running.get()) {
                RadioTowersMod.LOGGER.error("Error interno de audio ({}): {}", track.label(), e.getMessage(), e);
                advanceQueue = true;
            }
        } finally {
            try {
                if (encoder != null) encoder.close();
            } finally {
                stream.finish();
                destroyProcess(stream.primaryProcess);
                destroyProcess(stream.secondaryProcess);
                RadioVoicechatPlugin.flushFrequency(stream.frequency);
                ENGINE.complete(stream.frequency, stream.generation, advanceQueue);
            }
        }
    }

    private static void pumpSamples(MinecraftServer server, ActiveStream stream, short[] samples, OpusEncoder encoder)
            throws InterruptedException {
        FramePacer pacer = new FramePacer();
        boolean resetPacer = true;
        int offset = 0;
        while (stream.running.get()) {
            if (stream.isPausedAndNoSeek()) {
                RadioVoicechatPlugin.flushFrequency(stream.frequency);
                encoder.resetState();
                resetPacer = true;
                if (!stream.awaitPlayback()) return;
            }
            int seekSeconds = stream.consumeSeekSeconds();
            if (seekSeconds != 0) {
                long seekSamples = (long) seekSeconds * SAMPLE_RATE;
                offset = (int) Math.max(0, Math.min(samples.length, offset + seekSamples));
                encoder.resetState();
                RadioVoicechatPlugin.flushFrequency(stream.frequency);
                resetPacer = true;
            }
            if (offset >= samples.length) {
                if (stream.finishIfNoSeekPending()) return;
                continue;
            }

            short[] frame = new short[FrameAssembler.FRAME_SAMPLES];
            int count = Math.min(frame.length, samples.length - offset);
            System.arraycopy(samples, offset, frame, 0, count);
            applyDucking(frame, stream.frequency);
            byte[] opus = encoder.encode(frame);
            if (resetPacer) {
                pacer.reset();
                resetPacer = false;
            } else {
                pacer.pace();
            }
            if (stream.isPausedAndNoSeek()) {
                RadioVoicechatPlugin.flushFrequency(stream.frequency);
                encoder.resetState();
                resetPacer = true;
                if (!stream.awaitPlayback()) return;
                if (stream.hasPendingSeek()) continue;
                opus = encoder.encode(frame);
                pacer.reset();
            }
            if (!stream.running.get()) return;
            if (stream.hasPendingSeek()) continue;
            offset += count;
            RadioVoicechatPlugin.broadcastOpusFrame(server, stream.frequency, opus);
        }
    }

    /**
     * Reproduce una fuente web con LavaPlayer en servidor (YouTube/SoundCloud/stream directo).
     * Devuelve false sin reproducir nada si LavaPlayer no puede cargar la fuente, para que el
     * llamador caiga al camino yt-dlp/FFmpeg existente cuando el modo es "auto".
     */
    private static boolean pumpLavaIfAvailable(MinecraftServer server, ActiveStream stream, TrackRequest track,
            OpusEncoder encoder) throws IOException, InterruptedException {
        LavaPlayerBackend.LoadedSource loaded;
        try {
            loaded = LavaPlayerBackend.load(track.target());
        } catch (IOException e) {
            if ("lavaplayer".equals(audioSourceMode())) throw e;
            RadioTowersMod.LOGGER.warn("LavaPlayer no pudo cargar {} ({}); se intenta con yt-dlp/FFmpeg.",
                    track.label(), e.getMessage());
            return false;
        }

        String label = (track.isYouTube() ? "YT: " : "STREAM: ") + loaded.title();
        ENGINE.updateCurrentTrack(stream.frequency, stream.generation,
                new TrackRequest(track.kind(), track.target(), label));
        for (LavaPlayerBackend.UpNext next : loaded.upNext()) {
            ENGINE.enqueue(stream.frequency,
                    new TrackRequest(track.kind(), next.uri(), (track.isYouTube() ? "YT: " : "STREAM: ") + next.title()),
                    server);
        }

        AudioPlayer player = loaded.player();
        stream.setAuxiliaryPlayer(player);
        AtomicBoolean ended = new AtomicBoolean(false);
        AtomicInteger failure = new AtomicInteger(0);
        player.addListener(new AudioEventAdapter() {
            @Override
            public void onTrackEnd(AudioPlayer p, AudioTrack t, AudioTrackEndReason reason) {
                if (reason.mayStartNext) ended.set(true);
            }

            @Override
            public void onTrackException(AudioPlayer p, AudioTrack t, FriendlyException exception) {
                failure.set(1);
                ended.set(true);
            }

            @Override
            public void onTrackStuck(AudioPlayer p, AudioTrack t, long thresholdMs) {
                failure.set(2);
                ended.set(true);
            }
        });

        try {
            FramePacer pacer = new FramePacer();
            boolean resetPacer = true;
            while (stream.running.get() && !ended.get()) {
                if (stream.isPausedAndNoSeek()) {
                    player.setPaused(true);
                    RadioVoicechatPlugin.flushFrequency(stream.frequency);
                    encoder.resetState();
                    resetPacer = true;
                    if (!stream.awaitPlayback()) return true;
                    if (!stream.isPaused()) player.setPaused(false);
                }
                int seekSeconds = stream.consumeSeekSeconds();
                if (seekSeconds != 0) {
                    AudioTrack playing = player.getPlayingTrack();
                    long currentMs = playing != null ? playing.getPosition() : 0L;
                    long targetMs = Math.max(0L, currentMs + seekSeconds * 1000L);
                    if (playing != null) playing.setPosition(targetMs);
                    RadioVoicechatPlugin.flushFrequency(stream.frequency);
                    encoder.resetState();
                    resetPacer = true;
                }
                AudioFrame frame;
                try {
                    frame = player.provide(250, TimeUnit.MILLISECONDS);
                } catch (TimeoutException e) {
                    // Sin datos todavia (buffering de una fuente lenta): no es un error salvo que el evento ya marco fin/fallo.
                    if (failure.get() != 0) {
                        throw new IOException("LavaPlayer no pudo reproducir la fuente.");
                    }
                    if (ended.get() || player.getPlayingTrack() == null) break;
                    continue;
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw e;
                }
                if (frame == null) {
                    // Con timeout > 0, null indica fin de pista.
                    if (failure.get() != 0) {
                        throw new IOException("LavaPlayer no pudo reproducir la fuente.");
                    }
                    if (ended.get() || player.getPlayingTrack() == null) break;
                    continue;
                }
                short[] mono = pcm16BeStereoToMono(frame.getData());
                if (mono.length == 0) continue;
                applyDucking(mono, stream.frequency);
                byte[] opus = encoder.encode(mono);
                if (resetPacer) {
                    pacer.reset();
                    resetPacer = false;
                } else {
                    pacer.pace();
                }
                if (stream.isPausedAndNoSeek()) {
                    RadioVoicechatPlugin.flushFrequency(stream.frequency);
                    encoder.resetState();
                    resetPacer = true;
                    if (!stream.awaitPlayback()) return true;
                    if (stream.hasPendingSeek()) continue;
                    opus = encoder.encode(mono);
                    pacer.reset();
                }
                if (!stream.running.get()) return true;
                if (stream.hasPendingSeek()) continue;
                RadioVoicechatPlugin.broadcastOpusFrame(server, stream.frequency, opus);
            }
            if (failure.get() != 0) {
                throw new IOException("LavaPlayer no pudo reproducir la fuente.");
            }
            return true;
        } finally {
            try {
                player.destroy();
            } catch (RuntimeException ignored) {
                // El reproductor ya terminó; nada que limpiar.
            }
            stream.clearAuxiliaryPlayer(player);
        }
    }

    /** Convierte un frame PCM16 big-endian estéreo de LavaPlayer a mono de 960 muestras. */
    private static short[] pcm16BeStereoToMono(byte[] pcmBe) {
        int samples = pcmBe.length / 2;
        int frames = samples / LavaPlayerBackend.CHANNELS;
        short[] mono = new short[frames];
        ByteBuffer buffer = ByteBuffer.wrap(pcmBe).order(ByteOrder.BIG_ENDIAN);
        for (int i = 0; i < frames; i++) {
            int left = buffer.getShort(i * LavaPlayerBackend.CHANNELS * 2);
            int right = buffer.getShort(i * LavaPlayerBackend.CHANNELS * 2 + 2);
            mono[i] = (short) ((left + right) / 2);
        }
        return mono;
    }

    private static void pumpLocalM4a(MinecraftServer server, ActiveStream stream, Path file, OpusEncoder encoder)
            throws IOException, InterruptedException {
        String ffmpeg = YoutubeTools.ensureFfmpegAvailable();
        String absolutePath = file.toAbsolutePath().toString();
        pumpFfmpegProcess(server, stream, encoder, "No se pudo decodificar el audio M4A.", startSeconds -> {
            List<String> command = new ArrayList<>();
            command.add(ffmpeg);
            command.add("-nostdin");
            command.add("-loglevel");
            command.add("error");
            if (startSeconds > 0) {
                command.add("-ss");
                command.add(Long.toString(startSeconds));
            }
            command.addAll(List.of(
                    "-i", absolutePath,
                    "-vn", "-sn", "-dn",
                    "-f", "s16le",
                    "-ar", String.valueOf(SAMPLE_RATE),
                    "-ac", "1",
                    "pipe:1"
            ));
            return command;
        });
    }

    /** Respaldo con FFmpeg para streams directos (SoundCloud/URL) cuando LavaPlayer no está disponible o está desactivado. */
    private static void pumpStreamFfmpeg(MinecraftServer server, ActiveStream stream, String url, OpusEncoder encoder)
            throws IOException, InterruptedException {
        String ffmpeg = YoutubeTools.ensureFfmpegAvailable();
        pumpFfmpegProcess(server, stream, encoder, "No se pudo reproducir el stream de audio.", startSeconds -> {
            List<String> command = new ArrayList<>();
            command.add(ffmpeg);
            command.add("-nostdin");
            command.add("-loglevel");
            command.add("error");
            command.add("-reconnect");
            command.add("1");
            command.add("-reconnect_streamed");
            command.add("1");
            command.add("-reconnect_delay_max");
            command.add("5");
            if (startSeconds > 0) {
                command.add("-ss");
                command.add(Long.toString(startSeconds));
            }
            command.addAll(List.of(
                    "-headers", "User-Agent: Mozilla/5.0\r\n",
                    "-i", url,
                    "-vn", "-sn", "-dn",
                    "-f", "s16le",
                    "-ar", String.valueOf(SAMPLE_RATE),
                    "-ac", "1",
                    "pipe:1"
            ));
            return command;
        });
    }

    private static void pumpYouTube(MinecraftServer server, ActiveStream stream, TrackRequest track, OpusEncoder encoder,
            YoutubeTools.Executables tools) throws IOException, InterruptedException {
        YoutubeMedia media = resolveYoutubeMedia(track.target(), stream, tools.ytDlp());
        if (!media.title().isEmpty()) {
            ENGINE.updateCurrentTrack(stream.frequency, stream.generation,
                    new TrackRequest(AudioTargetValidator.SourceKind.YOUTUBE, track.target(), "YT: " + media.title()));
        }
        pumpFfmpegProcess(server, stream, encoder, "No se pudo reproducir o buscar en el audio de YouTube.", startSeconds -> {
            List<String> command = new ArrayList<>();
            command.add(tools.ffmpeg());
            command.add("-nostdin");
            command.add("-loglevel");
            command.add("error");
            command.add("-reconnect");
            command.add("1");
            command.add("-reconnect_streamed");
            command.add("1");
            command.add("-reconnect_delay_max");
            command.add("5");
            if (startSeconds > 0) {
                command.add("-ss");
                command.add(Long.toString(startSeconds));
            }
            command.addAll(List.of(
                    "-headers", media.httpHeaders(),
                    "-i", media.url(),
                    "-vn", "-sn", "-dn",
                    "-f", "s16le",
                    "-ar", String.valueOf(SAMPLE_RATE),
                    "-ac", "1",
                    "pipe:1"
            ));
            return command;
        });
    }

    private static void pumpFfmpegProcess(
            MinecraftServer server,
            ActiveStream stream,
            OpusEncoder encoder,
            String failureMessage,
            FfmpegCommandBuilder commandBuilder
    ) throws IOException, InterruptedException {
        long positionSamples = 0;
        FramePacer pacer = new FramePacer();
        while (stream.running.get()) {
            if (stream.isPausedAndNoSeek()) {
                RadioVoicechatPlugin.flushFrequency(stream.frequency);
                encoder.resetState();
                if (!stream.awaitPlayback()) return;
            }
            int seekSeconds = stream.consumeSeekSeconds();
            if (seekSeconds != 0) {
                positionSamples = Math.max(0, positionSamples + (long) seekSeconds * SAMPLE_RATE);
                encoder.resetState();
                RadioVoicechatPlugin.flushFrequency(stream.frequency);
            }

            List<String> command = commandBuilder.build(positionSamples / SAMPLE_RATE);
            Process ffmpeg = new ProcessBuilder(command).start();
            stream.primaryProcess = ffmpeg;
            CompletableFuture<String> ffmpegErrors = collectOutput(ffmpeg.getErrorStream());
            BlockingQueue<short[]> frameQueue = new ArrayBlockingQueue<>(FRAME_QUEUE_CAPACITY);
            AtomicBoolean eof = new AtomicBoolean(false);
            AtomicBoolean cancelled = new AtomicBoolean(false);
            AtomicReference<IOException> readError = new AtomicReference<>();

            Thread decoderThread = new Thread(
                    () -> readFfmpegFrames(ffmpeg.getInputStream(), frameQueue, eof, cancelled, readError),
                    "RadioTowers-Decoder-" + stream.frequency
            );
            decoderThread.setDaemon(true);
            stream.setAuxiliaryThread(decoderThread);
            decoderThread.start();

            try {
                while (stream.running.get()
                        && !stream.hasPendingSeek()
                        && !eof.get()
                        && frameQueue.size() < PREBUFFER_FRAMES) {
                    Thread.sleep(10);
                }

                boolean resetPacer = true;
                while (stream.running.get()) {
                    if (stream.isPausedAndNoSeek()) {
                        RadioVoicechatPlugin.flushFrequency(stream.frequency);
                        encoder.resetState();
                        resetPacer = true;
                        if (!stream.awaitPlayback()) return;
                    }
                    if (stream.hasPendingSeek()) break;

                    short[] frame = frameQueue.poll(20, TimeUnit.MILLISECONDS);
                    if (frame == null) {
                        if (eof.get() && frameQueue.isEmpty()) break;
                        resetPacer = true;
                        continue;
                    }

                    applyDucking(frame, stream.frequency);
                    byte[] opus = encoder.encode(frame);
                    if (resetPacer) {
                        pacer.reset();
                        resetPacer = false;
                    } else {
                        pacer.pace();
                    }

                    if (stream.isPausedAndNoSeek()) {
                        RadioVoicechatPlugin.flushFrequency(stream.frequency);
                        encoder.resetState();
                        resetPacer = true;
                        if (!stream.awaitPlayback()) return;
                        if (stream.hasPendingSeek()) break;
                        opus = encoder.encode(frame);
                        pacer.reset();
                    }
                    if (!stream.running.get() || stream.hasPendingSeek()) break;

                    RadioVoicechatPlugin.broadcastOpusFrame(server, stream.frequency, opus);
                    positionSamples += FrameAssembler.FRAME_SAMPLES;
                }
            } finally {
                cancelled.set(true);
                stream.setAuxiliaryThread(null);
                if (stream.hasPendingSeek() || !stream.running.get()) {
                    destroyProcess(ffmpeg);
                }
                decoderThread.interrupt();
                decoderThread.join(1_000);
                frameQueue.clear();
            }

            boolean exited = ffmpeg.waitFor(3, TimeUnit.SECONDS);
            if (!exited) {
                destroyProcess(ffmpeg);
                exited = ffmpeg.waitFor(3, TimeUnit.SECONDS);
            }
            stream.clearPrimaryProcess(ffmpeg);
            if (stream.hasPendingSeek() && stream.running.get()) continue;
            if (!exited && stream.running.get()) throw new IOException("FFmpeg no terminó el proceso de audio.");
            IOException ioFailure = readError.get();
            if (ioFailure != null && stream.running.get()) throw ioFailure;
            if (stream.running.get() && ffmpeg.exitValue() != 0) {
                throw new IOException(failureMessage + processDiagnostic(ffmpegErrors.join()));
            }
            if (stream.finishIfNoSeekPending()) return;
        }
    }

    private static void readFfmpegFrames(
            InputStream rawInput,
            BlockingQueue<short[]> frameQueue,
            AtomicBoolean eof,
            AtomicBoolean cancelled,
            AtomicReference<IOException> readError
    ) {
        try (InputStream input = new BufferedInputStream(rawInput, 64 * 1024)) {
            FrameAssembler assembler = new FrameAssembler();
            byte[] byteBuf = new byte[16_384];
            boolean hasCarry = false;
            byte carry = 0;
            int read;
            while (!cancelled.get() && (read = input.read(byteBuf)) != -1) {
                if (read == 0) continue;
                int totalBytes = read + (hasCarry ? 1 : 0);
                int sampleCount = totalBytes / Short.BYTES;
                if (sampleCount > 0) {
                    short[] pcm = new short[sampleCount];
                    int bi = 0;
                    int si = 0;
                    if (hasCarry) {
                        pcm[si++] = (short) ((carry & 0xff) | (byteBuf[bi++] << 8));
                        hasCarry = false;
                    }
                    while (bi + 1 < read) {
                        pcm[si++] = (short) ((byteBuf[bi] & 0xff) | (byteBuf[bi + 1] << 8));
                        bi += 2;
                    }
                    if (bi < read) {
                        carry = byteBuf[bi];
                        hasCarry = true;
                    }
                    for (short[] frame : assembler.add(pcm)) {
                        frameQueue.put(frame);
                    }
                } else {
                    carry = byteBuf[0];
                    hasCarry = true;
                }
            }
            if (!cancelled.get()) {
                for (short[] tail : assembler.flush()) {
                    frameQueue.put(tail);
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (IOException e) {
            if (!cancelled.get()) readError.set(e);
        } finally {
            eof.set(true);
        }
    }

    private static String resolveYoutubeTitle(String url, String ytDlpExecutable)
            throws IOException, InterruptedException {
        Process process = new ProcessBuilder(ytDlpExecutable, "--no-warnings", "--no-playlist",
                "--print", "%(title)s", url).start();
        CompletableFuture<String> output = collectOutput(process.getInputStream());
        if (!process.waitFor(20, TimeUnit.SECONDS)) {
            process.destroyForcibly();
            output.cancel(true);
            return "";
        }
        if (process.exitValue() != 0) return "";
        String title = output.join().strip();
        if (title.length() > 96) title = title.substring(0, 96);
        return title;
    }

    private static YoutubeMedia resolveYoutubeMedia(String url, ActiveStream stream, String ytDlpExecutable)
            throws IOException, InterruptedException {
        Process process = new ProcessBuilder(ytDlpExecutable, "--no-warnings", "--no-playlist", "-f", "bestaudio",
                "--print", "%(title)s", "--print", "%(url)s", "--print", "%(http_headers)j", url)
                .start();
        stream.secondaryProcess = process;
        CompletableFuture<String> output = collectOutput(process.getInputStream());
        CompletableFuture<String> errors = collectOutput(process.getErrorStream());
        if (!process.waitFor(30, TimeUnit.SECONDS)) {
            process.destroyForcibly();
            output.cancel(true);
            errors.cancel(true);
            stream.secondaryProcess = null;
            throw new IOException("YouTube tardó demasiado al resolver la URL del audio.");
        }
        stream.secondaryProcess = null;
        try {
            String outputText = output.join();
            String errorText = errors.join();
            if (process.exitValue() != 0) {
                throw new IOException("yt-dlp no pudo obtener el audio de YouTube." + processDiagnostic(errorText));
            }
            List<String> lines = outputText.lines().map(String::strip).filter(line -> !line.isEmpty()).toList();
            if (lines.size() < 2 || lines.size() > 3) {
                throw new IOException("yt-dlp no devolvió la URL y los encabezados HTTP del audio de YouTube.");
            }
            String title = lines.size() == 3 ? lines.get(0) : "";
            if (title.length() > 96) title = title.substring(0, 96);
            String mediaUrl = lines.get(lines.size() - 2);
            java.net.URI uri = java.net.URI.create(mediaUrl);
            if (!("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme()))
                    || uri.getHost() == null) {
                throw new IOException("yt-dlp devolvió una URL de audio no válida.");
            }
            return new YoutubeMedia(title, mediaUrl, ffmpegHttpHeaders(lines.get(lines.size() - 1)));
        } catch (JsonParseException e) {
            throw new IOException("yt-dlp devolvió encabezados HTTP no válidos para el audio.", e);
        } catch (java.util.concurrent.CompletionException e) {
            if (e.getCause() instanceof IOException ioException) throw ioException;
            throw new IOException("No se pudo leer la URL del audio de YouTube.", e);
        }
    }

    private static String ffmpegHttpHeaders(String json) throws IOException {
        JsonElement parsed = JsonParser.parseString(json);
        if (!parsed.isJsonObject()) {
            throw new IOException("yt-dlp no devolvió encabezados HTTP válidos para el audio.");
        }
        JsonObject headers = parsed.getAsJsonObject();
        StringBuilder result = new StringBuilder();
        for (String name : YOUTUBE_HTTP_HEADERS) {
            JsonElement value = headers.get(name);
            if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) continue;
            String text = value.getAsString();
            if (text.contains("\r") || text.contains("\n")) {
                throw new IOException("yt-dlp devolvió un encabezado HTTP no válido para el audio.");
            }
            result.append(name).append(": ").append(text).append("\r\n");
        }
        if (result.isEmpty()) {
            throw new IOException("yt-dlp no devolvió los encabezados HTTP necesarios para reproducir el audio.");
        }
        return result.toString();
    }

    private static List<YouTubePlaylistResolver.Video> resolveYoutubePlaylist(
            String url, ActiveStream stream, String ytDlpExecutable
    )
            throws IOException, InterruptedException {
        if (!YouTubePlaylistResolver.isPlaylistUrl(url)) return List.of();
        Process process;
        try {
            process = new ProcessBuilder(ytDlpExecutable, "--flat-playlist", "--no-warnings", "--playlist-end",
                    String.valueOf(YouTubePlaylistResolver.MAX_TRACKS),
                    "--print", "%(id)s||%(title)s", url)
                    .start();
        } catch (IOException e) {
            throw new IOException("No se pudo iniciar yt-dlp para procesar la lista de YouTube.", e);
        }
        if (stream != null) stream.secondaryProcess = process;
        CompletableFuture<String> output = collectOutput(process.getInputStream());
        CompletableFuture<String> errors = collectOutput(process.getErrorStream());
        if (!process.waitFor(30, TimeUnit.SECONDS)) {
            process.destroyForcibly();
            output.cancel(true);
            errors.cancel(true);
            if (stream != null) stream.secondaryProcess = null;
            throw new IOException("YouTube tardó demasiado al cargar la lista. Inténtalo de nuevo.");
        }
        if (stream != null) stream.secondaryProcess = null;
        List<String> lines;
        try {
            String outputText = output.join();
            String errorText = errors.join();
            if (process.exitValue() != 0) {
                throw new IOException("No se pudo leer la lista de YouTube." + processDiagnostic(errorText));
            }
            lines = outputText.lines().limit(YouTubePlaylistResolver.MAX_TRACKS).toList();
        } catch (java.util.concurrent.CompletionException e) {
            if (e.getCause() instanceof IOException ioException) throw ioException;
            throw new IOException("No se pudo leer la respuesta de YouTube.", e);
        }
        List<YouTubePlaylistResolver.Video> videos = YouTubePlaylistResolver.parse(lines);
        if (videos.isEmpty()) throw new IOException("No se encontraron videos reproducibles en esa lista.");
        return videos;
    }

    private static CompletableFuture<String> collectOutput(InputStream input) {
        return CompletableFuture.supplyAsync(() -> {
            try (input) {
                return new String(input.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            } catch (IOException e) {
                throw new java.util.concurrent.CompletionException(e);
            }
        });
    }

    private static String processDiagnostic(String output) {
        String details = output.replaceAll("\\s+", " ").strip();
        if (details.length() > 1_000) details = details.substring(details.length() - 1_000);
        return details.isEmpty() ? "" : " Detalle: " + details;
    }

    private static void applyDucking(short[] samples, double frequency) {
        if (!isDuckingActive(frequency)) return;
        VoiceDucking.apply(samples, RadioTowersConfig.DUCKING_MULTIPLIER.get());
    }

    private static void destroyProcess(Process process) {
        if (process != null && process.isAlive()) process.destroyForcibly();
    }

    private static final class ActiveStream implements RadioAudioEngine.PlaybackHandle {
        private final double frequency;
        private final long generation;
        private final String label;
        private final AtomicBoolean running = new AtomicBoolean(true);
        private final Object playbackLock = new Object();
        private boolean paused;
        private int pendingSeekSeconds;
        private boolean finished;
        private volatile Process primaryProcess;
        private volatile Process secondaryProcess;
        private volatile Thread thread;
        private volatile Thread auxiliaryThread;

        private ActiveStream(double frequency, long generation, String label) {
            this.frequency = frequency;
            this.generation = generation;
            this.label = label;
        }

        private boolean isPausedAndNoSeek() {
            synchronized (playbackLock) {
                return paused && running.get() && pendingSeekSeconds == 0;
            }
        }

        private boolean awaitPlayback() throws InterruptedException {
            synchronized (playbackLock) {
                while (paused && running.get() && pendingSeekSeconds == 0) playbackLock.wait();
                return running.get();
            }
        }

        private int consumeSeekSeconds() {
            synchronized (playbackLock) {
                int seek = pendingSeekSeconds;
                pendingSeekSeconds = 0;
                return seek;
            }
        }

        private boolean hasPendingSeek() {
            synchronized (playbackLock) {
                return pendingSeekSeconds != 0;
            }
        }

        private void clearPrimaryProcess(Process process) {
            if (primaryProcess == process) primaryProcess = null;
        }

        private volatile AudioPlayer auxiliaryPlayer;

        private void setAuxiliaryPlayer(AudioPlayer player) {
            this.auxiliaryPlayer = player;
        }

        private void clearAuxiliaryPlayer(AudioPlayer player) {
            if (auxiliaryPlayer == player) auxiliaryPlayer = null;
        }

        private void setAuxiliaryThread(Thread auxiliaryThread) {
            this.auxiliaryThread = auxiliaryThread;
        }

        @Override
        public boolean isPaused() {
            synchronized (playbackLock) {
                return paused && running.get() && !finished;
            }
        }

        @Override
        public boolean pause() {
            synchronized (playbackLock) {
                if (!running.get() || finished || paused) return false;
                paused = true;
                return true;
            }
        }

        @Override
        public boolean resume() {
            synchronized (playbackLock) {
                if (!running.get() || finished || !paused) return false;
                paused = false;
                playbackLock.notifyAll();
                return true;
            }
        }

        @Override
        public boolean seekSeconds(int seconds) {
            if (seconds != -10 && seconds != 10) return false;
            Process process;
            synchronized (playbackLock) {
                if (!running.get() || finished) return false;
                pendingSeekSeconds = Math.max(-600, Math.min(600, pendingSeekSeconds + seconds));
                process = primaryProcess;
                playbackLock.notifyAll();
            }
            destroyProcess(process);
            return true;
        }

        private boolean finishIfNoSeekPending() {
            synchronized (playbackLock) {
                if (pendingSeekSeconds != 0) return false;
                finished = true;
                return true;
            }
        }

        private void finish() {
            synchronized (playbackLock) {
                running.set(false);
                paused = false;
                finished = true;
                playbackLock.notifyAll();
            }
        }

        @Override
        public void stop() {
            finish();
            if (auxiliaryPlayer != null) {
                try {
                    auxiliaryPlayer.destroy();
                } catch (RuntimeException ignored) {
                    // El reproductor ya terminó; nada que limpiar.
                }
            }
            destroyProcess(primaryProcess);
            destroyProcess(secondaryProcess);
            if (auxiliaryThread != null) auxiliaryThread.interrupt();
            if (thread != null) thread.interrupt();
        }
    }
}
