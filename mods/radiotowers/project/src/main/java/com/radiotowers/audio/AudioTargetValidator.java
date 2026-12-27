package com.radiotowers.audio;

import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public final class AudioTargetValidator {
    public static final int MAX_TARGET_LENGTH = 256;
    public static final long MAX_FILE_SIZE = 128L * 1024 * 1024;
    private static final Set<String> LOCAL_EXTENSIONS = Set.of(".mp3", ".wav", ".ogg", ".m4a");

    /** Tipo de fuente reconocida en un destino de audio. */
    public enum SourceKind { LOCAL, YOUTUBE, STREAM }

    /**
     * Result of validating an audio target. {@link #error()} holds a translation key and
     * {@link #errorComponent()} builds the localized component with its arguments.
     */
    public record Validation(boolean valid, SourceKind kind, Path file, String error, List<Object> arguments) {
        static Validation ok(SourceKind kind, Path file) {
            return new Validation(true, kind, file, "", List.of());
        }

        static Validation error(String key, Object... args) {
            return new Validation(false, null, null, key, List.of(args));
        }

        public boolean youtube() {
            return kind == SourceKind.YOUTUBE;
        }

        public boolean stream() {
            return kind == SourceKind.STREAM;
        }

        public MutableComponent errorComponent() {
            return Component.translatable(error, arguments.toArray());
        }
    }

    private AudioTargetValidator() {}

    public static boolean looksLikeHttpUrl(String input) {
        String target = input == null ? "" : input.trim();
        return target.regionMatches(true, 0, "http://", 0, 7)
                || target.regionMatches(true, 0, "https://", 0, 8);
    }

    public static Validation validate(String input, Path audioDirectory, boolean allowYoutube) {
        return validate(input, audioDirectory, allowYoutube, false);
    }

    public static Validation validate(String input, Path audioDirectory, boolean allowYoutube, boolean allowStreams) {
        String target = input == null ? "" : input.trim();
        if (target.isEmpty()) return Validation.error("message.radiotowers.error.target.empty");
        if (target.length() > MAX_TARGET_LENGTH) return Validation.error("message.radiotowers.error.target.too_long");

        if (target.startsWith("http://") || target.startsWith("https://")) {
            try {
                URI uri = URI.create(target);
                String scheme = uri.getScheme();
                String host = uri.getHost();
                boolean youtubeHost = host != null && (host.equalsIgnoreCase("youtu.be")
                        || host.equalsIgnoreCase("youtube.com") || host.toLowerCase(Locale.ROOT).endsWith(".youtube.com"));
                boolean schemeOk = scheme != null
                        && (scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https"));
                if (!schemeOk || host == null || uri.getUserInfo() != null) {
                    return Validation.error(youtubeHost
                            ? "message.radiotowers.error.url.invalid_youtube"
                            : "message.radiotowers.error.url.invalid_stream");
                }
                if (youtubeHost) {
                    if (!allowYoutube) return Validation.error("message.radiotowers.error.url.youtube_disabled");
                    return Validation.ok(SourceKind.YOUTUBE, null);
                }
                if (!allowStreams) return Validation.error("message.radiotowers.error.url.stream_disabled");
                return Validation.ok(SourceKind.STREAM, null);
            } catch (IllegalArgumentException ex) {
                return Validation.error("message.radiotowers.error.url.invalid_stream");
            }
        }

        if (target.contains("/") || target.contains("\\") || target.contains("..")
                || target.equals(".") || target.indexOf(':') >= 0) {
            return Validation.error("message.radiotowers.error.file.not_flat");
        }
        String lower = target.toLowerCase(Locale.ROOT);
        if (LOCAL_EXTENSIONS.stream().noneMatch(lower::endsWith)) {
            return Validation.error("message.radiotowers.error.file.unsupported_format");
        }

        Path directory = audioDirectory.toAbsolutePath().normalize();
        Path file = directory.resolve(target).normalize();
        if (!file.getParent().equals(directory)) {
            return Validation.error("message.radiotowers.error.file.outside_audio_dir");
        }
        if (!Files.isRegularFile(file) || !Files.isReadable(file)) {
            return Validation.error("message.radiotowers.error.file.not_found", target);
        }
        try {
            Path realDirectory = directory.toRealPath();
            Path realFile = file.toRealPath();
            if (!realFile.getParent().equals(realDirectory)) {
                return Validation.error("message.radiotowers.error.file.realpath_outside");
            }
            long size = Files.size(file);
            if (size == 0) return Validation.error("message.radiotowers.error.file.empty", target);
            if (size > MAX_FILE_SIZE) return Validation.error("message.radiotowers.error.file.too_large");
        } catch (java.io.IOException ex) {
            return Validation.error("message.radiotowers.error.file.unreadable", target);
        }
        return Validation.ok(SourceKind.LOCAL, file);
    }
}
