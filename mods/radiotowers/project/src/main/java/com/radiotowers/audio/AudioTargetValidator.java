package com.radiotowers.audio;

import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Valida el destino de una pista: archivos locales (con subcarpetas seguras dentro de
 * {@code config/radiotowers/audio/}), enlaces remotos que yt-dlp puede resolver
 * (YouTube y, si la configuración lo permite, sitios genéricos) y búsquedas
 * {@code ytsearch5:} que se resuelven al primer resultado.
 */
public final class AudioTargetValidator {
    public static final int MAX_TARGET_LENGTH = 256;
    public static final long MAX_FILE_SIZE = 128L * 1024 * 1024;
    public static final String SEARCH_PREFIX = "ytsearch5:";
    public static final Set<String> SUPPORTED_EXTENSIONS =
            Set.of(".mp3", ".wav", ".ogg", ".m4a", ".flac", ".opus", ".webm", ".aac");

    /**
     * Result of validating an audio target. {@link #error()} holds a translation key and
     * {@link #errorComponent()} builds the localized component with its arguments.
     * {@code youtube} significa "remoto resuelto con yt-dlp" (YouTube, enlace genérico o búsqueda).
     */
    public record Validation(boolean valid, boolean youtube, Path file, String error, List<Object> arguments) {
        static Validation ok(boolean youtube, Path file) {
            return new Validation(true, youtube, file, "", List.of());
        }

        static Validation error(String key, Object... args) {
            return new Validation(false, false, null, key, List.of(args));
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

    public static boolean isSearchTarget(String input) {
        String target = input == null ? "" : input.trim();
        return target.length() >= SEARCH_PREFIX.length()
                && target.regionMatches(true, 0, SEARCH_PREFIX, 0, SEARCH_PREFIX.length());
    }

    public static String searchQuery(String input) {
        if (!isSearchTarget(input)) return "";
        return input.trim().substring(SEARCH_PREFIX.length()).trim();
    }

    public static boolean isYouTubeHost(String host) {
        if (host == null || host.isBlank()) return false;
        String lower = host.toLowerCase(Locale.ROOT);
        return lower.equals("youtu.be")
                || lower.equals("youtube.com")
                || lower.endsWith(".youtube.com");
    }

    /** Extensión en minúsculas con punto (".mp3") o "" si el nombre no tiene extensión usable. */
    public static String extensionOf(String name) {
        if (name == null) return "";
        String fileName = name.replace('\\', '/');
        int slash = fileName.lastIndexOf('/');
        if (slash >= 0) fileName = fileName.substring(slash + 1);
        int dot = fileName.lastIndexOf('.');
        if (dot <= 0 || dot == fileName.length() - 1) return "";
        return fileName.substring(dot).toLowerCase(Locale.ROOT);
    }

    public static boolean isLocalAudioName(String name) {
        return SUPPORTED_EXTENSIONS.contains(extensionOf(name));
    }

    /**
     * Bloquea destinos locales/privados literales (sin resolución DNS): localhost, sufijos
     * .local/.localhost, loopback y rangos privados IPv4/IPv6..yt-dlp resolvería el host de
     * todas formas, así que esto es defensa básica contra apuntar el proceso a la red interna.
     */
    public static boolean isBlockedHost(String host) {
        if (host == null || host.isBlank()) return true;
        String lower = host.trim().toLowerCase(Locale.ROOT);
        if (lower.startsWith("[") && lower.endsWith("]")) lower = lower.substring(1, lower.length() - 1);
        if (lower.equals("localhost") || lower.endsWith(".localhost") || lower.endsWith(".local")) return true;
        if (lower.equals("::1") || lower.equals("::")) return true;
        if (lower.startsWith("fc") || lower.startsWith("fd") || lower.startsWith("fe8") || lower.startsWith("fe9")
                || lower.startsWith("fea") || lower.startsWith("feb")) return true;
        int[] ipv4 = parseIpv4(literalHost(host));
        if (ipv4 != null) {
            int a = ipv4[0], b = ipv4[1];
            if (a == 0 || a == 10 || a == 127) return true;
            if (a == 172 && b >= 16 && b <= 31) return true;
            if (a == 192 && b == 168) return true;
            if (a == 169 && b == 254) return true;
            if (a == 100 && b >= 64 && b <= 127) return true;
        }
        return false;
    }

    private static String literalHost(String host) {
        String trimmed = host.trim();
        if (trimmed.startsWith("[") && trimmed.endsWith("]")) return trimmed.substring(1, trimmed.length() - 1);
        return trimmed;
    }

    private static int[] parseIpv4(String host) {
        String[] parts = host.split("\\.", -1);
        if (parts.length != 4) return null;
        int[] values = new int[4];
        for (int i = 0; i < 4; i++) {
            String part = parts[i];
            if (part.isEmpty() || part.length() > 3) return null;
            for (int j = 0; j < part.length(); j++) {
                if (!Character.isDigit(part.charAt(j))) return null;
            }
            values[i] = Integer.parseInt(part);
            if (values[i] > 255) return null;
        }
        return values;
    }

    /** Compatibilidad: {@code allowYoutube} habilita YouTube y enlaces genéricos a la vez. */
    public static Validation validate(String input, Path audioDirectory, boolean allowYoutube) {
        return validate(input, audioDirectory, allowYoutube, allowYoutube);
    }

    public static Validation validate(String input, Path audioDirectory, boolean allowYoutube, boolean allowGenericLinks) {
        String target = input == null ? "" : input.trim();
        if (target.isEmpty()) return Validation.error("message.radiotowers.error.target.empty");
        if (target.length() > MAX_TARGET_LENGTH) return Validation.error("message.radiotowers.error.target.too_long");

        if (isSearchTarget(target)) {
            if (!allowYoutube) return Validation.error("message.radiotowers.error.url.youtube_disabled");
            String query = searchQuery(target);
            if (query.isEmpty()) return Validation.error("message.radiotowers.error.search_empty");
            for (int i = 0; i < query.length(); i++) {
                char c = query.charAt(i);
                if (c < 0x20 || c == 0x7F) return Validation.error("message.radiotowers.error.search_invalid");
            }
            return Validation.ok(true, null);
        }

        if (looksLikeHttpUrl(target)) {
            URI uri;
            try {
                uri = URI.create(target);
            } catch (IllegalArgumentException ex) {
                return Validation.error("message.radiotowers.error.url.invalid_youtube");
            }
            String scheme = uri.getScheme();
            String host = uri.getHost();
            if (scheme == null || host == null || host.isBlank() || uri.getUserInfo() != null
                    || (!scheme.equalsIgnoreCase("http") && !scheme.equalsIgnoreCase("https"))) {
                return Validation.error("message.radiotowers.error.url.invalid_youtube");
            }
            if (isYouTubeHost(host)) {
                if (!allowYoutube) return Validation.error("message.radiotowers.error.url.youtube_disabled");
                return Validation.ok(true, null);
            }
            if (!allowGenericLinks) return Validation.error("message.radiotowers.error.url.generic_disabled");
            if (isBlockedHost(host)) return Validation.error("message.radiotowers.error.url.private_host");
            return Validation.ok(true, null);
        }

        // Archivo local: se permiten subcarpetas relativas dentro del directorio de audio,
        // pero nunca rutas absolutas, "..", separadores de Windows ni dos puntos (unidades/URI).
        if (target.contains("\\") || target.contains(":") || target.startsWith("/") || target.startsWith("~")) {
            return Validation.error("message.radiotowers.error.file.not_flat");
        }
        for (String segment : target.split("/", -1)) {
            if (segment.isEmpty() || segment.equals(".") || segment.equals("..")) {
                return Validation.error("message.radiotowers.error.file.not_flat");
            }
        }
        if (!isLocalAudioName(target)) {
            return Validation.error("message.radiotowers.error.file.unsupported_format");
        }

        Path directory = audioDirectory.toAbsolutePath().normalize();
        Path file = directory.resolve(target).normalize();
        if (file.equals(directory) || !file.startsWith(directory)) {
            return Validation.error("message.radiotowers.error.file.outside_audio_dir");
        }
        if (!Files.isRegularFile(file) || !Files.isReadable(file)) {
            return Validation.error("message.radiotowers.error.file.not_found", target);
        }
        try {
            Path realDirectory = directory.toRealPath();
            Path realFile = file.toRealPath();
            if (!realFile.startsWith(realDirectory)) {
                return Validation.error("message.radiotowers.error.file.realpath_outside");
            }
            long size = Files.size(file);
            if (size == 0) return Validation.error("message.radiotowers.error.file.empty", target);
            if (size > MAX_FILE_SIZE) return Validation.error("message.radiotowers.error.file.too_large");
        } catch (java.io.IOException ex) {
            return Validation.error("message.radiotowers.error.file.unreadable", target);
        }
        return Validation.ok(false, file);
    }
}
