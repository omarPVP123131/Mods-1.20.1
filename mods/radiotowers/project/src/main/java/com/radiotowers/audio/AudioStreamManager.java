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
import de.maxhenkel.voicechat.api.opus.OpusEncoder;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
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
    private static final Set<String> FFMPEG_LOCAL_EXTENSIONS = Set.of(".m4a", ".flac", ".opus", ".webm", ".aac");
    private static final YoutubeResolveCache MEDIA_CACHE =
            new YoutubeResolveCache(5 * 60_000L, System::currentTimeMillis);
    private static final Semaphore STREAM_SLOTS = new Semaphore(maxSimultaneousStreams(), true);
    private static final ConcurrentHashMap<Double, String> LAST_ERROR = new ConcurrentHashMap<>();
    private static final AtomicBoolean COOKIES_WARNED = new AtomicBoolean(false);

    public record TrackRequest(boolean isYouTube, String target, String label) {}
    private record YoutubeMedia(String title, String url, String httpHeaders, long durationSeconds, String uploader) {}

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
        List<String> found = new ArrayList<>();
        try (Stream<Path> walk = Files.walk(AUDIO_DIR, 8)) {
            walk.filter(Files::isRegularFile)
                    .filter(p -> AudioTargetValidator.isLocalAudioName(p.getFileName().toString()))
                    .limit(4096)
                    .forEach(p -> found.add(AUDIO_DIR.relativize(p).toString().replace('\\', '/')));
        } catch (IOException e) {
            RadioTowersMod.LOGGER.error("No se pudieron listar los audios locales de {}", AUDIO_DIR, e);
            return List.of();
        }
        found.sort(String.CASE_INSENSITIVE_ORDER);
        return found.size() > 512 ? List.copyOf(found.subList(0, 512)) : List.copyOf(found);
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

    public static boolean isShuffle(double frequency) {
        return ENGINE.isShuffle(frequency);
    }

    public static boolean toggleShuffle(double frequency) {
        return ENGINE.toggleShuffle(frequency);
    }

    /** Último error de reproducción en la frecuencia (visible en la pantalla), o "" si no hay. */
    public static String getLastError(double frequency) {
        return LAST_ERROR.getOrDefault(RadioNetworkManager.normalizeFreq(frequency), "");
    }

    public static long getPositionSeconds(double frequency) {
        return ENGINE.getPositionSeconds(frequency);
    }

    public static long getDurationSeconds(double frequency) {
        return ENGINE.getDurationSeconds(frequency);
    }

    public static Optional<TrackRequest> getCurrentRequest(double frequency) {
        return ENGINE.getCurrentTrack(frequency);
    }

    public static List<TrackRequest> snapshotQueue(double frequency) {
        return ENGINE.getQueueTracks(frequency);
    }

    /** Encola peticiones ya formadas (p. ej. una playlist guardada), revalidando cada destino. */
    public static synchronized int enqueueRequests(MinecraftServer server, double frequency, List<TrackRequest> requests) {
        double freq = RadioNetworkManager.normalizeFreq(frequency);
        if (!RadioVoicechatPlugin.isAvailable()) return 0;
        int added = 0;
        for (TrackRequest request : requests) {
            AudioTargetValidator.Validation validation = AudioTargetValidator.validate(
                    request.target(), AUDIO_DIR, youtubeEnabled(), genericLinksEnabled());
            if (!validation.valid()) continue;
            boolean wasIdle = ENGINE.getCurrentTrack(freq).isEmpty();
            TrackRequest clean = new TrackRequest(validation.youtube(), request.target().trim(), request.label());
            ENGINE.enqueue(freq, clean, server);
            LAST_ERROR.remove(freq);
            if (validation.youtube() && !wasIdle) {
                resolveQueuedYouTubeAsync(server, freq, clean);
            }
            added++;
        }
        return added;
    }

    /** Pone el destino al frente de la cola (o lo reproduce ya si no suena nada). */
    public static synchronized Component enqueueNext(MinecraftServer server, double frequency, String target) {
        double freq = RadioNetworkManager.normalizeFreq(frequency);
        AudioTargetValidator.Validation validation = AudioTargetValidator.validate(
                target, AUDIO_DIR, youtubeEnabled(), genericLinksEnabled());
        if (!validation.valid()) return validation.errorComponent().withStyle(net.minecraft.ChatFormatting.RED);
        if (!RadioVoicechatPlugin.isAvailable()) return error("message.radiotowers.error.voicechat_required");

        TrackRequest request = makeRequest(validation.youtube(), target.trim());
        boolean wasIdle = ENGINE.getCurrentTrack(freq).isEmpty();
        ENGINE.enqueueNext(freq, request, server);
        LAST_ERROR.remove(freq);
        if (validation.youtube() && !wasIdle) {
            resolveQueuedYouTubeAsync(server, freq, request);
        }
        return RadioText.tr(wasIdle
                ? "message.radiotowers.status.playing"
                : "message.radiotowers.status.next",
                request.label(), formatFrequency(freq));
    }

    private static String truncateError(String message) {
        if (message == null) return "";
        String clean = message.replace('\n', ' ').replace('\r', ' ').strip();
        return clean.length() > 240 ? clean.substring(0, 240) : clean;
    }

    private static boolean youtubeEnabled() {
        try {
            return RadioTowersConfig.ALLOW_YOUTUBE.get();
        } catch (RuntimeException ignored) {
            // Unit tests run without a loaded ModConfigSpec; keep URLs usable there.
            return true;
        }
    }

    private static boolean genericLinksEnabled() {
        try {
            return RadioTowersConfig.ALLOW_GENERIC_LINKS.get();
        } catch (RuntimeException ignored) {
            return true;
        }
    }

    private static int resolveTimeoutSeconds() {
        try {
            return RadioTowersConfig.RESOLVE_TIMEOUT_SECONDS.get();
        } catch (RuntimeException ignored) {
            return 30;
        }
    }

    private static int maxSimultaneousStreams() {
        try {
            return RadioTowersConfig.MAX_SIMULTANEOUS_STREAMS.get();
        } catch (RuntimeException ignored) {
            return 4;
        }
    }

    private static boolean loudnormEnabled() {
        try {
            return RadioTowersConfig.NORMALIZE_LOUDNESS.get();
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    /** Frames de fundido (20 ms cada uno) según fadeSeconds; 0 = desactivado. */
    private static long fadeFrames() {
        double seconds;
        try {
            seconds = RadioTowersConfig.FADE_SECONDS.get();
        } catch (RuntimeException ignored) {
            seconds = 0;
        }
        if (seconds <= 0) return 0;
        return Math.max(1, Math.round(seconds * (SAMPLE_RATE / (double) FrameAssembler.FRAME_SAMPLES)));
    }

    /** FFmpeg disponible (con caché tras el primer chequeo) o null si no se puede usar. */
    private static String tryEnsureFfmpeg() {
        try {
            return YoutubeTools.ensureFfmpegAvailable();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        } catch (IOException e) {
            return null;
        }
    }

    /** Duración de un archivo local en muestras de 48 kHz (cabecera de FFmpeg), o -1 si no se puede saber. */
    private static long probeDurationSamples(String ffmpeg, Path file) {
        Process process = null;
        try {
            process = new ProcessBuilder(ffmpeg, "-nostdin", "-i", file.toAbsolutePath().toString())
                    .redirectErrorStream(true)
                    .start();
            CompletableFuture<String> output = collectOutput(process.getInputStream());
            if (!process.waitFor(10, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                output.cancel(true);
                return -1;
            }
            String text = output.join();
            java.util.regex.Matcher matcher = java.util.regex.Pattern
                    .compile("Duration: (\\d+):(\\d{2}):(\\d{2})(?:\\.(\\d+))?").matcher(text);
            if (!matcher.find()) return -1;
            long seconds = Long.parseLong(matcher.group(1)) * 3600
                    + Long.parseLong(matcher.group(2)) * 60
                    + Long.parseLong(matcher.group(3));
            long samples = seconds * SAMPLE_RATE;
            String fraction = matcher.group(4);
            if (fraction != null && !fraction.isEmpty()) {
                long hundredths = Long.parseLong((fraction + "00").substring(0, 2));
                samples += hundredths * (SAMPLE_RATE / 100);
            }
            return samples;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            if (process != null) destroyProcess(process);
            return -1;
        } catch (Exception e) {
            if (process != null) destroyProcess(process);
            return -1;
        }
    }

    private static String plain(String key, Object... args) {
        return RadioText.str(key, args);
    }

    private static Component error(String key, Object... args) {
        return RadioText.tr(key, args).withStyle(net.minecraft.ChatFormatting.RED);
    }

    public static synchronized Component enqueue(MinecraftServer server, double frequency, String target) {
        double freq = RadioNetworkManager.normalizeFreq(frequency);
        AudioTargetValidator.Validation validation = AudioTargetValidator.validate(
                target, AUDIO_DIR, youtubeEnabled(), genericLinksEnabled());
        if (!validation.valid()) return validation.errorComponent().withStyle(net.minecraft.ChatFormatting.RED);
        if (!RadioVoicechatPlugin.isAvailable()) return error("message.radiotowers.error.voicechat_required");

        String clean = target.trim();
        TrackRequest request = makeRequest(validation.youtube(), clean);
        boolean wasIdle = ENGINE.getCurrentTrack(freq).isEmpty();
        ENGINE.enqueue(freq, request, server);
        LAST_ERROR.remove(freq);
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
            ENGINE.enqueue(freq, makeRequest(false, file.trim()), server);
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
                target, AUDIO_DIR, isYouTube && youtubeEnabled(), genericLinksEnabled());
        if (!validation.valid()) return validation.errorComponent().withStyle(net.minecraft.ChatFormatting.RED);
        if (isYouTube && !validation.youtube()) {
            return error("message.radiotowers.error.url.invalid_youtube");
        }
        if (!RadioVoicechatPlugin.isAvailable()) return error("message.radiotowers.error.voicechat_required");

        TrackRequest request = makeRequest(validation.youtube(), target.trim());
        ENGINE.playNow(freq, request, server);
        LAST_ERROR.remove(freq);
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

    private static TrackRequest makeRequest(boolean youtube, String target) {
        if (youtube) return new TrackRequest(true, target,
                YouTubePlaylistResolver.isPlaylistUrl(target)
                        ? plain("message.radiotowers.label.youtube_loading_playlist")
                        : plain("message.radiotowers.label.youtube_loading"));
        String filename = Path.of(target).getFileName().toString();
        String ext = filename.substring(filename.lastIndexOf('.') + 1).toUpperCase(Locale.ROOT);
        return new TrackRequest(false, target, ext + ": " + filename);
    }

    /** Resuelve títulos de videos/playlists de YouTube mientras esperan en cola para mostrarlos en la UI. */
    private static void resolveQueuedYouTubeAsync(MinecraftServer server, double frequency, TrackRequest placeholder) {
        CompletableFuture.runAsync(() -> {
            try {
                YoutubeTools.Executables tools = YoutubeTools.ensureAvailable();
                List<YtDlpJsonParser.Entry> entries = resolveRemoteEntries(placeholder.target(), null, tools.ytDlp());
                if (entries.size() > 1) {
                    List<TrackRequest> expanded = entries.stream()
                            .map(e -> new TrackRequest(true, e.url(), remoteLabel(e.url(), e.title())))
                            .toList();
                    ENGINE.replaceQueuedTrack(frequency, r -> r == placeholder, expanded, server);
                } else if (entries.size() == 1) {
                    YtDlpJsonParser.Entry only = entries.getFirst();
                    TrackRequest named = new TrackRequest(true, only.url(), remoteLabel(only.url(), only.title()));
                    ENGINE.replaceQueuedTrack(frequency, r -> r == placeholder, List.of(named), server);
                } else {
                    // Vídeo único: la lista plana no trae entries; el título sale del medio resuelto.
                    YoutubeMedia media = resolveYoutubeMedia(placeholder.target(), null, tools.ytDlp());
                    if (!media.title().isEmpty()) {
                        TrackRequest named = new TrackRequest(true, placeholder.target(),
                                remoteLabel(placeholder.target(), media.title()));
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
        LAST_ERROR.remove(RadioNetworkManager.normalizeFreq(frequency));
        Thread worker = new Thread(() -> {
            boolean acquired = false;
            try {
                STREAM_SLOTS.acquire();
                acquired = true;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            if (!acquired) {
                stream.finish();
                ENGINE.complete(stream.frequency, stream.generation, false);
                return;
            }
            try {
                runTrack(server, stream, track);
            } finally {
                STREAM_SLOTS.release();
            }
        }, "RadioTowers-Audio-" + frequency);
        worker.setDaemon(true);
        stream.thread = worker;
        worker.start();
        return stream;
    }

    private static String remoteLabel(String target, String title) {
        String clean = title == null ? "" : title;
        try {
            String host = java.net.URI.create(target).getHost();
            if (AudioTargetValidator.isYouTubeHost(host)) return "YT: " + clean;
        } catch (RuntimeException ignored) {
        }
        return clean;
    }

    private static void runTrack(MinecraftServer server, ActiveStream stream, TrackRequest track) {
        OpusEncoder encoder = null;
        boolean advanceQueue = false;
        try {
            encoder = RadioVoicechatPlugin.createEncoder();
            if (encoder == null) throw new IOException("Could not create the Simple Voice Chat Opus encoder.");
            if (track.isYouTube()) {
                if (!youtubeEnabled()) throw new IOException(plain("message.radiotowers.error.url.youtube_disabled"));
                YoutubeTools.Executables tools = YoutubeTools.ensureAvailable();
                List<YtDlpJsonParser.Entry> entries = resolveRemoteEntries(track.target(), stream, tools.ytDlp());
                if (entries.size() > 1) {
                    for (int i = 1; i < entries.size(); i++) {
                        YtDlpJsonParser.Entry entry = entries.get(i);
                        ENGINE.enqueue(stream.frequency,
                                new TrackRequest(true, entry.url(), remoteLabel(entry.url(), entry.title())), server);
                    }
                    YtDlpJsonParser.Entry first = entries.getFirst();
                    ENGINE.updateCurrentTrack(stream.frequency, stream.generation,
                            new TrackRequest(true, first.url(), remoteLabel(first.url(), first.title())));
                    pumpYouTube(server, stream, new TrackRequest(true, first.url(), first.title()), encoder, tools);
                } else if (entries.size() == 1) {
                    YtDlpJsonParser.Entry only = entries.getFirst();
                    ENGINE.updateCurrentTrack(stream.frequency, stream.generation,
                            new TrackRequest(true, only.url(), remoteLabel(only.url(), only.title())));
                    pumpYouTube(server, stream, new TrackRequest(true, only.url(), only.title()), encoder, tools);
                } else {
                    pumpYouTube(server, stream, track, encoder, tools);
                }
            } else {
                AudioTargetValidator.Validation validation = AudioTargetValidator.validate(track.target(), AUDIO_DIR, false, false);
                if (!validation.valid()) throw new IOException(validation.errorComponent().getString());
                Path localFile = validation.file();
                // Streaming por FFmpeg siempre que esté disponible (memoria baja, seek uniforme
                // y Opus-en-.ogg sin problema); el decoder nativo queda para servidores sin FFmpeg.
                String ffmpeg = tryEnsureFfmpeg();
                if (ffmpeg != null) {
                    long probed = probeDurationSamples(ffmpeg, localFile);
                    if (probed > 0) stream.durationSamples = probed;
                    pumpLocalFfmpeg(server, stream, localFile, encoder);
                } else {
                    DecodedAudio decoded = AudioFileDecoder.decode(localFile);
                    short[] mono = MonoResampler.resample(decoded.samples(), decoded.channels(), decoded.sampleRate());
                    if (mono.length == 0) throw new IOException("El archivo no contiene audio decodificable.");
                    stream.durationSamples = mono.length;
                    pumpSamples(server, stream, mono, encoder);
                }
            }
            advanceQueue = stream.running.get();
        } catch (IOException e) {
            if (stream.running.get()) {
                RadioTowersMod.LOGGER.error("Error de audio ({}): {}", track.label(), e.getMessage());
                LAST_ERROR.put(RadioNetworkManager.normalizeFreq(stream.frequency), truncateError(e.getMessage()));
                advanceQueue = true;
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (RuntimeException e) {
            if (stream.running.get()) {
                RadioTowersMod.LOGGER.error("Error interno de audio ({}): {}", track.label(), e.getMessage(), e);
                LAST_ERROR.put(RadioNetworkManager.normalizeFreq(stream.frequency), truncateError(e.getMessage()));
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
        long frameIndex = 0;
        long totalFrames = (samples.length + (long) FrameAssembler.FRAME_SAMPLES - 1) / FrameAssembler.FRAME_SAMPLES;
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
                stream.positionSamples = offset;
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
            short[] faded = frame;
            long fade = fadeFrames();
            if (fade > 0) {
                faded = frame.clone();
                FadeEnvelope.apply(faded, frameIndex, totalFrames, fade);
            }
            frameIndex++;
            applyDucking(faded, stream.frequency);
            byte[] opus = encoder.encode(faded);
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
                opus = encoder.encode(faded);
                pacer.reset();
            }
            if (!stream.running.get()) return;
            if (stream.hasPendingSeek()) continue;
            offset += count;
            stream.positionSamples = offset;
            RadioVoicechatPlugin.broadcastOpusFrame(server, stream.frequency, opus);
        }
    }

    private static void pumpLocalFfmpeg(MinecraftServer server, ActiveStream stream, Path file, OpusEncoder encoder)
            throws IOException, InterruptedException {
        String ffmpeg = YoutubeTools.ensureFfmpegAvailable();
        String absolutePath = file.toAbsolutePath().toString();
        pumpFfmpegProcess(server, stream, encoder, "No se pudo decodificar el audio local.", startSeconds -> {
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
                    "-vn", "-sn", "-dn"
            ));
            if (loudnormEnabled()) {
                command.addAll(List.of("-af", "loudnorm=I=-16:TP=-1.5:LRA=11"));
            }
            command.addAll(List.of(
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
        if (media.durationSeconds() > 0) {
            stream.durationSamples = media.durationSeconds() * SAMPLE_RATE;
        }
        if (!media.title().isEmpty()) {
            ENGINE.updateCurrentTrack(stream.frequency, stream.generation,
                    new TrackRequest(true, track.target(), remoteLabel(track.target(), media.title())));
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
                    "-vn", "-sn", "-dn"
            ));
            if (loudnormEnabled()) {
                command.addAll(List.of("-af", "loudnorm=I=-16:TP=-1.5:LRA=11"));
            }
            command.addAll(List.of(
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
                long fadeFrameIndex = 0;
                long fadeTotalFrames = stream.durationSamples > 0
                        ? (stream.durationSamples + FrameAssembler.FRAME_SAMPLES - 1) / FrameAssembler.FRAME_SAMPLES
                        : -1;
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

                    short[] faded = frame;
                    long fade = fadeFrames();
                    if (fade > 0) {
                        faded = frame.clone();
                        FadeEnvelope.apply(faded, fadeFrameIndex, fadeTotalFrames, fade);
                    }
                    fadeFrameIndex++;
                    applyDucking(faded, stream.frequency);
                    byte[] opus = encoder.encode(faded);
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
                        opus = encoder.encode(faded);
                        pacer.reset();
                    }
                    if (!stream.running.get() || stream.hasPendingSeek()) break;

                    RadioVoicechatPlugin.broadcastOpusFrame(server, stream.frequency, opus);
                    positionSamples += FrameAssembler.FRAME_SAMPLES;
                    stream.positionSamples = positionSamples;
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

    private static YoutubeMedia resolveYoutubeMedia(String url, ActiveStream stream, String ytDlpExecutable)
            throws IOException, InterruptedException {
        Optional<YoutubeResolveCache.CachedMedia> cached = MEDIA_CACHE.media(url);
        if (cached.isPresent()) {
            YoutubeResolveCache.CachedMedia hit = cached.get();
            return new YoutubeMedia(hit.title(), hit.url(), hit.httpHeaders(), hit.durationSeconds(), hit.uploader());
        }
        List<String> command = new ArrayList<>(List.of(ytDlpExecutable, "--no-warnings", "--no-playlist",
                "--skip-download", "-f", "bestaudio/best", "--retries", "3", "--dump-single-json"));
        applyYtDlpOptions(command);
        command.add(url);
        Process process = new ProcessBuilder(command).start();
        if (stream != null) stream.secondaryProcess = process;
        CompletableFuture<String> output = collectOutput(process.getInputStream());
        CompletableFuture<String> errors = collectOutput(process.getErrorStream());
        if (!process.waitFor(resolveTimeoutSeconds(), TimeUnit.SECONDS)) {
            process.destroyForcibly();
            output.cancel(true);
            errors.cancel(true);
            if (stream != null) stream.secondaryProcess = null;
            throw new IOException("yt-dlp tardó demasiado al resolver el audio.");
        }
        if (stream != null) stream.secondaryProcess = null;
        try {
            String outputText = output.join();
            String errorText = errors.join();
            if (process.exitValue() != 0) {
                throw new IOException("yt-dlp no pudo obtener el audio." + processDiagnostic(errorText));
            }
            YtDlpJsonParser.Media media = YtDlpJsonParser.parseSingle(outputText);
            String headers;
            try {
                headers = ffmpegHttpHeaders(media.httpHeadersJson());
            } catch (IOException headersError) {
                headers = defaultHttpHeaders();
            }
            try {
                java.net.URI uri = java.net.URI.create(media.url());
                if (!("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme()))
                        || uri.getHost() == null) {
                    throw new IOException("yt-dlp devolvió una URL de audio no válida.");
                }
            } catch (IllegalArgumentException ex) {
                throw new IOException("yt-dlp devolvió una URL de audio no válida.", ex);
            }
            YoutubeMedia resolved = new YoutubeMedia(media.title(), media.url(), headers,
                    media.durationSeconds(), media.uploader());
            MEDIA_CACHE.putMedia(url, new YoutubeResolveCache.CachedMedia(
                    resolved.title(), resolved.url(), resolved.httpHeaders(),
                    resolved.durationSeconds(), resolved.uploader()));
            return resolved;
        } catch (JsonParseException e) {
            throw new IOException("yt-dlp devolvió encabezados HTTP no válidos para el audio.", e);
        } catch (java.util.concurrent.CompletionException e) {
            if (e.getCause() instanceof IOException ioException) throw ioException;
            throw new IOException("No se pudo leer la URL del audio.", e);
        }
    }

    private static String defaultHttpHeaders() {
        return "User-Agent: Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0 Safari/537.36\r\n"
                + "Accept: */*\r\n";
    }

    /** Añade cookies/proxy de configuración a un comando de yt-dlp cuando están definidos. */
    private static void applyYtDlpOptions(List<String> command) {
        String cookies = "";
        try {
            cookies = RadioTowersConfig.YTDLP_COOKIES_FILE.get();
        } catch (RuntimeException ignored) {
        }
        if (cookies != null && !cookies.isBlank()) {
            Path cookiesPath = Path.of(cookies.trim());
            if (!cookiesPath.isAbsolute()) cookiesPath = Path.of("config", "radiotowers", cookies.trim());
            if (Files.isRegularFile(cookiesPath)) {
                command.add("--cookies");
                command.add(cookiesPath.toAbsolutePath().toString());
            } else if (COOKIES_WARNED.compareAndSet(false, true)) {
                RadioTowersMod.LOGGER.warn("ytDlpCookiesFile no existe: {}", cookiesPath.toAbsolutePath());
            }
        }
        String proxy = "";
        try {
            proxy = RadioTowersConfig.YTDLP_PROXY.get();
        } catch (RuntimeException ignored) {
        }
        if (proxy != null && !proxy.isBlank()) {
            command.add("--proxy");
            command.add(proxy.trim());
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
        if (result.isEmpty()) return defaultHttpHeaders();
        return result.toString();
    }

    private static List<YtDlpJsonParser.Entry> runFlatPlaylist(
            String target, ActiveStream stream, String ytDlpExecutable, int limit
    ) throws IOException, InterruptedException {
        List<String> command = new ArrayList<>(List.of(ytDlpExecutable, "--flat-playlist", "--no-warnings",
                "-J", "--playlist-end", String.valueOf(Math.max(1, limit)), "--retries", "3"));
        applyYtDlpOptions(command);
        command.add(target);
        Process process;
        try {
            process = new ProcessBuilder(command).start();
        } catch (IOException e) {
            throw new IOException("No se pudo iniciar yt-dlp para leer el enlace.", e);
        }
        if (stream != null) stream.secondaryProcess = process;
        CompletableFuture<String> output = collectOutput(process.getInputStream());
        CompletableFuture<String> errors = collectOutput(process.getErrorStream());
        if (!process.waitFor(resolveTimeoutSeconds(), TimeUnit.SECONDS)) {
            process.destroyForcibly();
            output.cancel(true);
            errors.cancel(true);
            if (stream != null) stream.secondaryProcess = null;
            throw new IOException("yt-dlp tardó demasiado al leer el enlace.");
        }
        if (stream != null) stream.secondaryProcess = null;
        try {
            String outputText = output.join();
            String errorText = errors.join();
            if (process.exitValue() != 0) {
                throw new IOException("yt-dlp no pudo leer el enlace." + processDiagnostic(errorText));
            }
            return YtDlpJsonParser.parsePlaylist(outputText, Math.max(1, limit));
        } catch (java.util.concurrent.CompletionException e) {
            if (e.getCause() instanceof IOException ioException) throw ioException;
            throw new IOException("No se pudo leer la respuesta de yt-dlp.", e);
        }
    }

    private static List<YtDlpJsonParser.Entry> resolveRemoteEntries(
            String target, ActiveStream stream, String ytDlpExecutable
    ) throws IOException, InterruptedException {
        Optional<List<YtDlpJsonParser.Entry>> cached = MEDIA_CACHE.entries(target);
        if (cached.isPresent()) return cached.get();

        List<YtDlpJsonParser.Entry> entries = runFlatPlaylist(
                target, stream, ytDlpExecutable, YouTubePlaylistResolver.MAX_TRACKS);
        if (AudioTargetValidator.isSearchTarget(target)) {
            // La búsqueda web se queda con el primer resultado.
            entries = entries.isEmpty() ? List.of() : List.of(entries.getFirst());
        }
        if (!entries.isEmpty()) MEDIA_CACHE.putEntries(target, entries);
        return entries;
    }

    /** Resultados de una búsqueda web sin reproducir nada: título, canal, duración y URL. */
    public static List<YtDlpJsonParser.Entry> resolveSearchResults(String query)
            throws IOException, InterruptedException {
        String clean = query == null ? "" : query.trim();
        if (clean.isEmpty()) return List.of();
        String cacheKey = "search\u0001" + clean;
        Optional<List<YtDlpJsonParser.Entry>> cached = MEDIA_CACHE.entries(cacheKey);
        if (cached.isPresent()) return cached.get();
        YoutubeTools.Executables tools = YoutubeTools.ensureAvailable();
        List<YtDlpJsonParser.Entry> entries = runFlatPlaylist(
                AudioTargetValidator.SEARCH_PREFIX + clean, null, tools.ytDlp(), 8);
        if (!entries.isEmpty()) MEDIA_CACHE.putEntries(cacheKey, entries);
        return entries;
    }

    /** Metadatos de un destino (remoto o local) para grabar en casetes. */
    public record RemoteMetadata(String title, long durationSeconds, String uploader, String source) {}

    public static RemoteMetadata resolveMetadata(String target) throws IOException, InterruptedException {
        String clean = target == null ? "" : target.trim();
        AudioTargetValidator.Validation validation = AudioTargetValidator.validate(
                clean, AUDIO_DIR, youtubeEnabled(), genericLinksEnabled());
        if (!validation.valid()) throw new IOException(validation.errorComponent().getString());
        if (!validation.youtube()) {
            return new RemoteMetadata(Path.of(clean).getFileName().toString(), -1, "", "local");
        }
        YoutubeTools.Executables tools = YoutubeTools.ensureAvailable();
        YoutubeMedia media = resolveYoutubeMedia(clean, null, tools.ytDlp());
        String title = media.title().isEmpty() ? clean : media.title();
        return new RemoteMetadata(title, media.durationSeconds(),
                media.uploader() == null ? "" : media.uploader(), sourceOf(clean));
    }

    public static CompletableFuture<RemoteMetadata> resolveMetadataAsync(String target) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                return resolveMetadata(target);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new java.util.concurrent.CompletionException(e);
            } catch (IOException e) {
                throw new java.util.concurrent.CompletionException(e);
            }
        });
    }

    /** Origen legible para casetes: "youtube", "link", "search" o "local". */
    public static String sourceOf(String target) {
        if (target == null) return "local";
        String clean = target.trim();
        if (AudioTargetValidator.isSearchTarget(clean)) return "search";
        if (AudioTargetValidator.looksLikeHttpUrl(clean)) {
            try {
                String host = java.net.URI.create(clean).getHost();
                return AudioTargetValidator.isYouTubeHost(host) ? "youtube" : "link";
            } catch (RuntimeException ignored) {
                return "link";
            }
        }
        return "local";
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
        private volatile long positionSamples;
        private volatile long durationSamples = -1;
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

        @Override
        public long positionSeconds() {
            return positionSamples / SAMPLE_RATE;
        }

        @Override
        public long durationSeconds() {
            return durationSamples < 0 ? -1 : durationSamples / SAMPLE_RATE;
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
            destroyProcess(primaryProcess);
            destroyProcess(secondaryProcess);
            if (auxiliaryThread != null) auxiliaryThread.interrupt();
            if (thread != null) thread.interrupt();
        }
    }
}
