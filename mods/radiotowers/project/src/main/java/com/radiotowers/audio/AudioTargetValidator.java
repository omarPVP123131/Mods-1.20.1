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
        while (lower.endsWith(".")) lower = lower.substring(0, lower.length() - 1);
        return lower.equals("youtu.be")
                || lower.equals("youtube.com")
                || lower.endsWith(".youtube.com");
    }

    /**
     * URL canonica de YouTube para resolver y etiquetar: anade https:// a destinos sin
     * esquema (youtube.com/..., youtu.be/..., music.youtube.com/...) y reescribe el host
     * de YouTube Music (music.youtube.com / www.music.youtube.com) a youtube.com y,
     * si hay ID de video, devuelve la forma canonica watch?v=ID sin parametros de
     * lista/radio/tracking: yt-dlp siempre recibe la misma URL simple y estable.
     * El resto de destinos se devuelve intacto.
     */
    public static String normalizeYouTubeUrl(String input) {
        if (input == null) return "";
        String target = input.trim();
        if (!looksLikeHttpUrl(target) && isBareYouTubeTarget(target)) {
            target = "https://" + target;
        }
        if (!looksLikeHttpUrl(target)) return target;
        int authStart = target.indexOf("://") + 3;
        int authEnd = target.length();
        for (int i = authStart; i < target.length(); i++) {
            char c = target.charAt(i);
            if (c == '/' || c == '?' || c == '#') {
                authEnd = i;
                break;
            }
        }
        String authority = target.substring(authStart, authEnd);
        String lower = authority.toLowerCase(Locale.ROOT);
        int at = lower.lastIndexOf('@');
        String hostPort = at >= 0 ? authority.substring(at + 1) : authority;
        int colon = hostPort.indexOf(':');
        String host = colon >= 0 ? hostPort.substring(0, colon) : hostPort;
        String suffix = colon >= 0 ? hostPort.substring(colon) : "";
        String pureHost = host.toLowerCase(Locale.ROOT);
        while (pureHost.endsWith(".")) pureHost = pureHost.substring(0, pureHost.length() - 1);
        if (isYouTubeHost(pureHost)) {
            // Forma canonica estable de un video: watch?v=ID sin lista, radio ni
            // parametros de tracking, venga de youtube.com, music.youtube.com,
            // youtu.be o shorts. La URL que ve yt-dlp deja de cambiar con el tiempo.
            String videoId = youTubeVideoId(target);
            if (videoId != null) return "https://www.youtube.com/watch?v=" + videoId;
        }
        if (pureHost.equals("music.youtube.com") || pureHost.equals("www.music.youtube.com")) {
            int hostStart = authStart + (at >= 0 ? at + 1 : 0);
            return target.substring(0, hostStart) + "youtube.com" + suffix + target.substring(authEnd);
        }
        return target;
    }

    /** ID del video en URLs watch/youtu.be/shorts/embed/live/v (busqueda en minusculas, extraccion del original). */
    private static String youTubeVideoId(String url) {
        String lower = url.toLowerCase(Locale.ROOT);
        String id = null;
        int shortStart = lower.indexOf("youtu.be/");
        if (shortStart >= 0) {
            id = urlSegment(url, shortStart + "youtu.be/".length());
        } else {
            int v = lower.indexOf("?v=");
            if (v < 0) v = lower.indexOf("&v=");
            if (v >= 0) {
                id = urlSegment(url, v + 3);
            } else {
                for (String marker : new String[]{"/shorts/", "/embed/", "/live/", "/v/"}) {
                    int at = lower.indexOf(marker);
                    if (at >= 0) {
                        id = urlSegment(url, at + marker.length());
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

    private static String urlSegment(String url, int from) {
        int end = from;
        while (end < url.length()) {
            char c = url.charAt(end);
            if (c == '&' || c == '?' || c == '#' || c == '/' || c == ' ') break;
            end++;
        }
        return url.substring(from, end);
    }

    private static boolean isBareYouTubeTarget(String target) {
        if (target.isEmpty() || target.contains(" ") || target.contains("\\")) return false;
        int end = target.length();
        for (int i = 0; i < target.length(); i++) {
            char c = target.charAt(i);
            if (c == '/' || c == '?' || c == '#') {
                end = i;
                break;
            }
        }
        String host = target.substring(0, end);
        int colon = host.indexOf(':');
        if (colon >= 0) host = host.substring(0, colon);
        return isYouTubeHost(host);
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
        while (lower.endsWith(".")) lower = lower.substring(0, lower.length() - 1);
        if (lower.equals("localhost") || lower.endsWith(".localhost") || lower.endsWith(".local")) return true;
        if (lower.equals("::1") || lower.equals("::")) return true;
        if (lower.contains(":")) {
            // Prefijos ULA/link-local solo para literales IPv6 (no dominios tipo fdroid.org).
            if (lower.startsWith("fc") || lower.startsWith("fd") || lower.startsWith("fe8") || lower.startsWith("fe9")
                    || lower.startsWith("fea") || lower.startsWith("feb")) return true;
            int[] embedded = embeddedIpv4(lower);
            if (embedded != null && isPrivateIpv4(embedded)) return true;
            if (looksLikeIpLiteral(lower)) {
                try {
                    var addr = java.net.InetAddress.getByName(lower);
                    if (addr.isLoopbackAddress() || addr.isLinkLocalAddress() || addr.isSiteLocalAddress()) return true;
                } catch (Exception ignored) {
                    // Literal no parseable: lo bloqueable ya quedo cubierto arriba.
                }
            }
            return false;
        }
        int[] ipv4 = parseIpv4Literal(lower);
        return ipv4 != null && isPrivateIpv4(ipv4);
    }

    private static boolean isPrivateIpv4(int[] ipv4) {
        int a = ipv4[0], b = ipv4[1];
        if (a == 0 || a == 10 || a == 127) return true;
        if (a == 172 && b >= 16 && b <= 31) return true;
        if (a == 192 && b == 168) return true;
        if (a == 169 && b == 254) return true;
        return a == 100 && b >= 64 && b <= 127;
    }

    /** IPv4 embebido en literales mapeados/compatibles (::ffff:a.b.c.d, ::ffff:7f00:1, ::a.b.c.d). */
    private static int[] embeddedIpv4(String ipv6) {
        if (!ipv6.startsWith("::ffff:") && !ipv6.startsWith("::")) return null;
        int lastColon = ipv6.lastIndexOf(':');
        String tail = ipv6.substring(lastColon + 1);
        int[] dotted = parseIpv4Literal(tail);
        if (dotted != null) return dotted;
        int prevColon = ipv6.lastIndexOf(':', lastColon - 1);
        if (prevColon < 0) return null;
        String hi = ipv6.substring(prevColon + 1, lastColon);
        try {
            int h = Integer.parseInt(hi, 16);
            int l = Integer.parseInt(tail, 16);
            if (h < 0 || h > 0xFFFF || l < 0 || l > 0xFFFF) return null;
            return new int[]{h >> 8, h & 0xFF, l >> 8, l & 0xFF};
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private static boolean looksLikeIpLiteral(String host) {
        for (int i = 0; i < host.length(); i++) {
            char c = host.charAt(i);
            boolean ok = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || c == ':' || c == '.' || c == '%';
            if (!ok) return false;
        }
        return true;
    }

    /**
     * Parsea un literal IPv4 estilo inet_aton: 1-4 partes (decimal, octal con 0 inicial
     * o hex con 0x) para bloquear tambien 127.1, 2130706433 y 0x7f000001.
     */
    private static int[] parseIpv4Literal(String host) {
        String[] parts = host.split("\\.", -1);
        if (parts.length > 4) return null;
        long[] values = new long[parts.length];
        for (int i = 0; i < parts.length; i++) {
            values[i] = parseIpv4Part(parts[i]);
            if (values[i] < 0) return null;
        }
        long address;
        switch (parts.length) {
            case 1 -> {
                if (values[0] > 0xFFFF_FFFFL) return null;
                address = values[0];
            }
            case 2 -> {
                if (values[0] > 255 || values[1] > 0xFF_FFFFL) return null;
                address = (values[0] << 24) | values[1];
            }
            case 3 -> {
                if (values[0] > 255 || values[1] > 255 || values[2] > 0xFFFFL) return null;
                address = (values[0] << 24) | (values[1] << 16) | values[2];
            }
            default -> {
                for (long v : values) if (v > 255) return null;
                address = (values[0] << 24) | (values[1] << 16) | (values[2] << 8) | values[3];
            }
        }
        return new int[]{(int) (address >> 24) & 0xFF, (int) (address >> 16) & 0xFF,
                (int) (address >> 8) & 0xFF, (int) address & 0xFF};
    }

    private static long parseIpv4Part(String part) {
        if (part.isEmpty() || part.length() > 12) return -1;
        try {
            if (part.length() > 2 && (part.startsWith("0x") || part.startsWith("0X"))) {
                return Long.parseLong(part.substring(2), 16);
            }
            if (part.length() > 1 && part.charAt(0) == '0') {
                return Long.parseLong(part, 8);
            }
            for (int i = 0; i < part.length(); i++) {
                if (!Character.isDigit(part.charAt(i))) return -1;
            }
            return Long.parseLong(part, 10);
        } catch (NumberFormatException ex) {
            return -1;
        }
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

        if (!looksLikeHttpUrl(target) && isBareYouTubeTarget(target)) {
            target = "https://" + target;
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
