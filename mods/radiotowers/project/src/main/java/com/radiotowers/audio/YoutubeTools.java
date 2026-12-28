package com.radiotowers.audio;

import com.radiotowers.RadioTowersConfig;
import com.radiotowers.RadioTowersMod;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.tukaani.xz.XZInputStream;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermission;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.EnumSet;
import java.util.HexFormat;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

public final class YoutubeTools {
    private static final Path TOOLS_DIR = Path.of("config", "radiotowers", "bin");
    private static final URI YT_DLP_RELEASE = URI.create("https://api.github.com/repos/yt-dlp/yt-dlp/releases/latest");
    /** Pinned FFmpeg-Builds release (autobuild) instead of the moving master-latest tag. */
    static final String FFMPEG_RELEASE_TAG = "autobuild-2026-12-26-12-40";
    static final String FFMPEG_WINDOWS_ASSET = "ffmpeg-N-130956-g65a7c554fe-win64-gpl.zip";
    static final String FFMPEG_LINUX_ASSET = "ffmpeg-N-130956-g65a7c554fe-linux64-gpl.tar.xz";
    static final String FFMPEG_WINDOWS_SHA256 = "08ce3754a89c717da68ac1e74020b7655f2f0b612378745e800f9fd4f60c29f7";
    static final String FFMPEG_LINUX_SHA256 = "124cf54afdc99f6d3fdda77e7fa4a0023e3800c8cf4189cacc889847d265579b";
    private static final URI FFMPEG_RELEASE = URI.create(
            "https://api.github.com/repos/FFmpeg-Builds/FFmpeg-Builds/releases/tags/" + FFMPEG_RELEASE_TAG);
    private static final long MAX_DOWNLOAD_BYTES = 256L * 1024 * 1024;
    private static final long MAX_TOOL_BYTES = 200L * 1024 * 1024;
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(20))
            .followRedirects(HttpClient.Redirect.ALWAYS)
            .build();

    record Executables(String ytDlp, String ffmpeg) {}

    private record Platform(boolean windows, String ytDlpAsset, String ffmpegAsset) {}

    private record Asset(URI url, String sha256, String version) {}

    private record ExecutableCheck(boolean usable, String output) {}

    private static volatile Executables cachedExecutables;
    private static volatile String cachedFfmpeg;
    private static volatile long lastCheckMillis;

    private YoutubeTools() {}

    static synchronized Executables ensureAvailable() throws IOException, InterruptedException {
        if (!youtubeAllowed()) {
            throw new IOException("YouTube is disabled (allowYoutube=false).");
        }
        if (cachedExecutables != null) return cachedExecutables;

        Platform platform = platform(System.getProperty("os.name"), System.getProperty("os.arch"));
        Files.createDirectories(TOOLS_DIR);

        Path ytDlpPath = TOOLS_DIR.resolve(platform.windows() ? "yt-dlp.exe" : "yt-dlp");
        Path ffmpegPath = TOOLS_DIR.resolve(platform.windows() ? "ffmpeg.exe" : "ffmpeg");
        String ytDlp = findUsable(ytDlpPath, "--version");
        if (ytDlp == null && executableWorks("yt-dlp", "--version")) ytDlp = "yt-dlp";

        boolean autoDownload = autoDownloadAllowed();
        if (!autoDownload) {
            if (ytDlp == null) {
                throw new IOException("yt-dlp no está instalado y la descarga automática está desactivada (allowAutoDownloadTools=false).");
            }
        } else {
            Asset latestYtDlp;
            try {
                latestYtDlp = findAsset(YT_DLP_RELEASE, platform.ytDlpAsset());
            } catch (IOException e) {
                if (ytDlp == null) throw e;
                RadioTowersMod.LOGGER.warn("No se pudo comprobar la última versión de yt-dlp; se usará la disponible.", e);
                latestYtDlp = null;
            }
            if (ytDlp == null || (latestYtDlp != null
                    && !isSameVersion(executableVersion(ytDlp, "--version"), latestYtDlp.version()))) {
                if (latestYtDlp == null) {
                    throw new IOException("No se pudo obtener información de la versión actual de yt-dlp.");
                }
                installYtDlp(latestYtDlp, ytDlpPath);
                ytDlp = ytDlpPath.toAbsolutePath().toString();
            }
        }

        String ffmpeg = ensureFfmpegAvailable(platform, ffmpegPath);
        cachedExecutables = new Executables(ytDlp, ffmpeg);
        lastCheckMillis = System.currentTimeMillis();
        return cachedExecutables;
    }

    private static boolean autoDownloadAllowed() {
        try {
            return RadioTowersConfig.ALLOW_AUTO_DOWNLOAD_TOOLS.get();
        } catch (RuntimeException ignored) {
            // Unit tests run without a loaded ModConfigSpec.
            return false;
        }
    }

    private static boolean youtubeAllowed() {
        try {
            return RadioTowersConfig.ALLOW_YOUTUBE.get();
        } catch (RuntimeException ignored) {
            // Unit tests run without a loaded ModConfigSpec.
            return true;
        }
    }

    static synchronized String ensureFfmpegAvailable() throws IOException, InterruptedException {
        if (cachedFfmpeg != null) return cachedFfmpeg;
        Platform platform = platform(System.getProperty("os.name"), System.getProperty("os.arch"));
        Files.createDirectories(TOOLS_DIR);
        Path ffmpegPath = TOOLS_DIR.resolve(platform.windows() ? "ffmpeg.exe" : "ffmpeg");
        return ensureFfmpegAvailable(platform, ffmpegPath);
    }

    private static String ensureFfmpegAvailable(Platform platform, Path ffmpegPath)
            throws IOException, InterruptedException {
        if (cachedFfmpeg != null) return cachedFfmpeg;
        String ffmpeg = findUsable(ffmpegPath, "-version");
        if (ffmpeg == null && executableWorks("ffmpeg", "-version")) ffmpeg = "ffmpeg";
        if (ffmpeg == null) {
            if (!autoDownloadAllowed()) {
                throw new IOException("FFmpeg no está instalado y la descarga automática está desactivada (allowAutoDownloadTools=false).");
            }
            installFfmpeg(platform, ffmpegPath);
            ffmpeg = ffmpegPath.toAbsolutePath().toString();
        }
        cachedFfmpeg = ffmpeg;
        lastCheckMillis = System.currentTimeMillis();
        return ffmpeg;
    }

    /** Snapshot para /radio tools: rutas, versiones, autodescarga y último chequeo. */
    public record ToolsInfo(String ytDlpPath, String ytDlpVersion, String ffmpegPath,
                            String ffmpegVersion, boolean autoDownload, long lastCheckMillis) {}

    public static ToolsInfo diagnose() throws IOException, InterruptedException {
        Executables tools = ensureAvailable();
        String ytDlpVersion = executableVersion(tools.ytDlp(), "--version");
        String ffmpegVersion = null;
        String ffmpegRaw = executableVersion(tools.ffmpeg(), "-version");
        if (ffmpegRaw != null && !ffmpegRaw.isBlank()) {
            ffmpegVersion = ffmpegRaw.lines().findFirst().map(String::strip).orElse(ffmpegRaw.strip());
        }
        return new ToolsInfo(
                tools.ytDlp(),
                ytDlpVersion == null ? "?" : ytDlpVersion.strip(),
                tools.ffmpeg(),
                ffmpegVersion == null ? "?" : ffmpegVersion,
                autoDownloadAllowed(),
                lastCheckMillis);
    }

    /** Último chequeo exitoso de herramientas (0 = nunca en esta sesión). */
    public static long lastCheckMillis() {
        return lastCheckMillis;
    }

    static boolean isSameVersion(String installedVersion, String releaseVersion) {
        return installedVersion != null && releaseVersion != null
                && installedVersion.strip().equalsIgnoreCase(releaseVersion.strip());
    }

    static boolean supportsPlatform(String osName, String architecture) {
        if (osName == null || architecture == null) return false;
        String os = osName.toLowerCase(Locale.ROOT);
        String arch = architecture.toLowerCase(Locale.ROOT);
        boolean x64 = arch.equals("amd64") || arch.equals("x86_64") || arch.equals("x64");
        return x64 && (os.startsWith("windows") || os.startsWith("linux"));
    }

    private static Platform platform(String osName, String architecture) throws IOException {
        if (!supportsPlatform(osName, architecture)) {
            throw new IOException("La descarga automática de yt-dlp y FFmpeg requiere Windows o Linux x64.");
        }
        boolean windows = osName.toLowerCase(Locale.ROOT).startsWith("windows");
        return windows
                ? new Platform(true, "yt-dlp.exe", FFMPEG_WINDOWS_ASSET)
                : new Platform(false, "yt-dlp_linux", FFMPEG_LINUX_ASSET);
    }

    private static String findUsable(Path localPath, String versionArgument) throws InterruptedException {
        String local = localPath.toAbsolutePath().toString();
        if (Files.isRegularFile(localPath) && executableWorks(local, versionArgument)) return local;
        return null;
    }

    private static boolean executableWorks(String executable, String versionArgument) throws InterruptedException {
        return checkExecutable(executable, versionArgument).usable();
    }

    private static String executableVersion(String executable, String versionArgument) throws InterruptedException {
        ExecutableCheck check = checkExecutable(executable, versionArgument);
        return check.usable() ? check.output().strip() : null;
    }

    private static ExecutableCheck checkExecutable(String executable, String versionArgument)
            throws InterruptedException {
        Process process;
        try {
            process = new ProcessBuilder(executable, versionArgument)
                    .redirectErrorStream(true)
                    .start();
        } catch (IOException e) {
            return new ExecutableCheck(false, e.getMessage());
        }
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        AtomicReference<IOException> outputFailure = new AtomicReference<>();
        Thread outputReader = new Thread(() -> {
            try (InputStream input = process.getInputStream()) {
                input.transferTo(output);
            } catch (IOException e) {
                outputFailure.set(e);
            }
        }, "RadioTowers-Tool-Check");
        outputReader.setDaemon(true);
        outputReader.start();
        if (!process.waitFor(10, TimeUnit.SECONDS)) {
            process.destroyForcibly();
            outputReader.join(1_000);
            return new ExecutableCheck(false, "la comprobación excedió el tiempo límite");
        }
        outputReader.join(1_000);
        String details = output.toString(StandardCharsets.UTF_8).strip();
        IOException readError = outputFailure.get();
        if (readError != null) details = (details.isEmpty() ? "" : details + "; ")
                + "no se pudo leer la salida: " + readError.getMessage();
        if (process.exitValue() == 0) return new ExecutableCheck(true, details);
        if (details.isEmpty()) details = "código de salida " + process.exitValue();
        return new ExecutableCheck(false, details);
    }

    private static void installYtDlp(Asset asset, Path destination)
            throws IOException, InterruptedException {
        Path temporary = Files.createTempFile(TOOLS_DIR, "yt-dlp-", ".part");
        try {
            downloadVerified(asset, temporary, MAX_DOWNLOAD_BYTES);
            if (!System.getProperty("os.name").toLowerCase(Locale.ROOT).startsWith("windows")) {
                makeExecutable(temporary);
            }
            moveIntoPlace(temporary, destination);
            ExecutableCheck check = checkExecutable(destination.toAbsolutePath().toString(), "--version");
            if (!check.usable()) {
                Files.deleteIfExists(destination);
                throw new IOException("El binario descargado de yt-dlp no se pudo ejecutar: " + check.output());
            }
            if (!isSameVersion(check.output(), asset.version())) {
                Files.deleteIfExists(destination);
                throw new IOException("La versión descargada de yt-dlp no coincide con la versión publicada.");
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    private static void installFfmpeg(Platform platform, Path destination)
            throws IOException, InterruptedException {
        Asset asset = findAsset(FFMPEG_RELEASE, platform.ffmpegAsset());
        String expectedSha256 = platform.windows() ? FFMPEG_WINDOWS_SHA256 : FFMPEG_LINUX_SHA256;
        if (!expectedSha256.equalsIgnoreCase(asset.sha256())) {
            throw new IOException("El SHA-256 publicado para FFmpeg no coincide con el de la versión fijada "
                    + FFMPEG_RELEASE_TAG + ".");
        }
        String suffix = platform.windows() ? ".zip" : ".tar.xz";
        Path archive = Files.createTempFile(TOOLS_DIR, "ffmpeg-", suffix);
        Path executable = Files.createTempFile(TOOLS_DIR, "ffmpeg-", ".part");
        try {
            downloadVerified(asset, archive, MAX_DOWNLOAD_BYTES);
            if (platform.windows()) extractZipExecutable(archive, executable);
            else extractTarXzExecutable(archive, executable);
            if (!platform.windows()) makeExecutable(executable);
            moveIntoPlace(executable, destination);
            ExecutableCheck check = checkExecutable(destination.toAbsolutePath().toString(), "-version");
            if (!check.usable()) {
                Files.deleteIfExists(destination);
                throw new IOException("El binario descargado de FFmpeg no se pudo ejecutar: " + check.output());
            }
        } finally {
            Files.deleteIfExists(archive);
            Files.deleteIfExists(executable);
        }
    }

    private static Asset findAsset(URI releaseUri, String assetName) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(releaseUri)
                .timeout(Duration.ofMinutes(2))
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "RadioTowers")
                .GET()
                .build();
        HttpResponse<String> response = HTTP.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (response.statusCode() != 200) {
            throw new IOException("No se pudo consultar la versión de " + assetName + " (HTTP " + response.statusCode() + ").");
        }
        JsonObject release;
        try {
            release = JsonParser.parseString(response.body()).getAsJsonObject();
            JsonArray assets = release.getAsJsonArray("assets");
            String releaseVersion = release.get("tag_name").getAsString();
            for (JsonElement element : assets) {
                JsonObject candidate = element.getAsJsonObject();
                if (!assetName.equals(candidate.get("name").getAsString())) continue;
                String digest = candidate.get("digest").getAsString();
                if (!digest.matches("sha256:[a-fA-F0-9]{64}")) {
                    throw new IOException("GitHub no proporcionó un SHA-256 válido para " + assetName + ".");
                }
                URI url = URI.create(candidate.get("browser_download_url").getAsString());
                if (!"https".equalsIgnoreCase(url.getScheme()) || !"github.com".equalsIgnoreCase(url.getHost())) {
                    throw new IOException("La URL de descarga de " + assetName + " no es confiable.");
                }
                return new Asset(url, digest.substring("sha256:".length()).toLowerCase(Locale.ROOT), releaseVersion);
            }
        } catch (IllegalStateException | NullPointerException | IllegalArgumentException e) {
            throw new IOException("La respuesta de GitHub no contenía información válida para " + assetName + ".", e);
        }
        throw new IOException("No se encontró el binario compatible " + assetName + " en GitHub.");
    }

    private static void downloadVerified(Asset asset, Path destination, long maxBytes)
            throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(asset.url())
                .timeout(Duration.ofMinutes(10))
                .header("User-Agent", "RadioTowers")
                .GET()
                .build();
        HttpResponse<InputStream> response = HTTP.send(request, HttpResponse.BodyHandlers.ofInputStream());
        if (response.statusCode() != 200) {
            response.body().close();
            throw new IOException("La descarga del binario falló (HTTP " + response.statusCode() + ").");
        }
        MessageDigest digest = sha256();
        long total = 0;
        try (InputStream input = response.body(); OutputStream output = new BufferedOutputStream(Files.newOutputStream(destination))) {
            byte[] buffer = new byte[64 * 1024];
            int read;
            while ((read = input.read(buffer)) != -1) {
                total += read;
                if (total > maxBytes) throw new IOException("La descarga supera el tamaño máximo permitido.");
                digest.update(buffer, 0, read);
                output.write(buffer, 0, read);
            }
        }
        if (!HexFormat.of().formatHex(digest.digest()).equals(asset.sha256())) {
            Files.deleteIfExists(destination);
            throw new IOException("La verificación SHA-256 del binario descargado falló.");
        }
    }

    static void extractZipExecutable(Path archive, Path destination) throws IOException {
        try (ZipInputStream zip = new ZipInputStream(new BufferedInputStream(Files.newInputStream(archive)))) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                String name = entry.getName().replace('\\', '/');
                if (!entry.isDirectory() && safeArchivePath(name)
                        && name.endsWith("/bin/ffmpeg.exe")) {
                    copyLimited(zip, destination, MAX_TOOL_BYTES);
                    return;
                }
            }
        }
        throw new IOException("No se encontró ffmpeg.exe en el paquete descargado.");
    }

    static void extractTarXzExecutable(Path archive, Path destination) throws IOException {
        try (InputStream xz = new XZInputStream(new BufferedInputStream(Files.newInputStream(archive)))) {
            byte[] header = new byte[512];
            while (readBlock(xz, header)) {
                if (isZeroBlock(header)) break;
                String name = tarString(header, 0, 100);
                String prefix = tarString(header, 345, 155);
                if (!prefix.isEmpty()) name = prefix + "/" + name;
                long size = parseTarSize(header, 124, 12);
                int type = header[156] & 0xff;
                boolean regularFile = type == 0 || type == '0';
                if (regularFile && safeArchivePath(name)
                        && (name.equals("bin/ffmpeg") || name.endsWith("/bin/ffmpeg"))) {
                    if (size <= 0 || size > MAX_TOOL_BYTES) {
                        throw new IOException("El tamaño del binario FFmpeg no es válido.");
                    }
                    copyExactly(xz, destination, size);
                    return;
                }
                long paddedSize = Math.addExact(size, (512 - size % 512) % 512);
                skipExactly(xz, paddedSize);
            }
        } catch (ArithmeticException e) {
            throw new IOException("El archivo TAR de FFmpeg tiene un tamaño inválido.", e);
        }
        throw new IOException("No se encontró ffmpeg en el paquete descargado.");
    }

    private static void copyLimited(InputStream input, Path destination, long maxBytes) throws IOException {
        long total = 0;
        try (OutputStream output = new BufferedOutputStream(Files.newOutputStream(destination))) {
            byte[] buffer = new byte[64 * 1024];
            int read;
            while ((read = input.read(buffer)) != -1) {
                total += read;
                if (total > maxBytes) throw new IOException("El binario FFmpeg supera el tamaño máximo permitido.");
                output.write(buffer, 0, read);
            }
        }
        if (total == 0) throw new IOException("El paquete descargado contiene un binario FFmpeg vacío.");
    }

    private static void copyExactly(InputStream input, Path destination, long size) throws IOException {
        try (OutputStream output = new BufferedOutputStream(Files.newOutputStream(destination))) {
            byte[] buffer = new byte[64 * 1024];
            long remaining = size;
            while (remaining > 0) {
                int read = input.read(buffer, 0, (int) Math.min(buffer.length, remaining));
                if (read < 0) throw new IOException("El archivo TAR de FFmpeg está truncado.");
                output.write(buffer, 0, read);
                remaining -= read;
            }
        }
    }

    private static boolean readBlock(InputStream input, byte[] block) throws IOException {
        int total = 0;
        while (total < block.length) {
            int read = input.read(block, total, block.length - total);
            if (read < 0) {
                if (total == 0) return false;
                throw new IOException("El archivo TAR de FFmpeg está truncado.");
            }
            total += read;
        }
        return true;
    }

    private static void skipExactly(InputStream input, long count) throws IOException {
        long remaining = count;
        byte[] buffer = new byte[8192];
        while (remaining > 0) {
            long skipped = input.skip(remaining);
            if (skipped > 0) {
                remaining -= skipped;
            } else {
                int read = input.read(buffer, 0, (int) Math.min(buffer.length, remaining));
                if (read < 0) throw new IOException("El archivo TAR de FFmpeg está truncado.");
                remaining -= read;
            }
        }
    }

    private static String tarString(byte[] header, int offset, int length) {
        int end = offset;
        while (end < offset + length && header[end] != 0) end++;
        return new String(header, offset, end - offset, StandardCharsets.UTF_8);
    }

    private static long parseTarSize(byte[] header, int offset, int length) throws IOException {
        int end = offset + length;
        while (offset < end && (header[offset] == 0 || header[offset] == ' ')) offset++;
        long value = 0;
        boolean foundDigit = false;
        while (offset < end && header[offset] != 0 && header[offset] != ' ') {
            int digit = header[offset++] - '0';
            if (digit < 0 || digit > 7) throw new IOException("El archivo TAR de FFmpeg tiene un tamaño inválido.");
            foundDigit = true;
            try {
                value = Math.addExact(Math.multiplyExact(value, 8), digit);
            } catch (ArithmeticException ex) {
                throw new IOException("El archivo TAR de FFmpeg tiene un tamaño inválido.", ex);
            }
        }
        return foundDigit ? value : 0;
    }

    private static boolean safeArchivePath(String name) {
        if (name == null || name.isBlank()) return false;
        if (name.startsWith("/") || name.startsWith("\\")) return false;
        if (name.length() > 1 && name.charAt(1) == ':') return false;
        for (String part : name.replace('\\', '/').split("/")) {
            if (part.equals("..")) return false;
        }
        return true;
    }

    private static boolean isZeroBlock(byte[] block) {
        for (byte value : block) {
            if (value != 0) return false;
        }
        return true;
    }

    private static void makeExecutable(Path path) throws IOException {
        try {
            Files.setPosixFilePermissions(path, EnumSet.of(
                    PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE, PosixFilePermission.OWNER_EXECUTE,
                    PosixFilePermission.GROUP_READ, PosixFilePermission.GROUP_EXECUTE,
                    PosixFilePermission.OTHERS_READ, PosixFilePermission.OTHERS_EXECUTE));
        } catch (UnsupportedOperationException e) {
            if (!path.toFile().setExecutable(true)) {
                throw new IOException("No se pudo establecer el permiso de ejecución del binario.", e);
            }
        }
    }

    private static void moveIntoPlace(Path source, Path destination) throws IOException {
        try {
            Files.move(source, destination, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(source, destination, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static MessageDigest sha256() throws IOException {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IOException("SHA-256 no está disponible en esta instalación de Java.", e);
        }
    }
}
