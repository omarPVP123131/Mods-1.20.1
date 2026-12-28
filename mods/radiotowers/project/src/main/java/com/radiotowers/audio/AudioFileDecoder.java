package com.radiotowers.audio;

import com.radiotowers.voice.RadioVoicechatPlugin;
import de.maxhenkel.voicechat.api.mp3.Mp3Decoder;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.UnsupportedAudioFileException;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeUnit;

public final class AudioFileDecoder {
    @FunctionalInterface
    public interface Mp3DecoderFactory {
        Mp3Decoder create(InputStream input) throws IOException;
    }

    private AudioFileDecoder() {}

    public static DecodedAudio decode(Path file) throws IOException {
        return decode(file, RadioVoicechatPlugin::createMp3Decoder);
    }

    public static DecodedAudio decode(Path file, Mp3DecoderFactory mp3DecoderFactory) throws IOException {
        if (file == null || file.getFileName() == null) throw new IOException("Archivo de audio no válido.");
        String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
        if (name.endsWith(".wav")) return decodeWav(file);
        if (name.endsWith(".mp3")) return decodeMp3(file, mp3DecoderFactory);
        if (name.endsWith(".ogg")) return OggVorbisDecoder.decode(file);
        if (name.endsWith(".m4a")) return decodeM4a(file);
        throw new IOException("Formato no compatible. Usa MP3, WAV, OGG o M4A.");
    }

    private static DecodedAudio decodeM4a(Path file) throws IOException {
        String ffmpeg;
        try {
            ffmpeg = YoutubeTools.ensureFfmpegAvailable();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Se interrumpió la preparación de FFmpeg para decodificar M4A.", e);
        }

        Process process = new ProcessBuilder(ffmpeg, "-nostdin", "-loglevel", "error", "-i",
                file.toAbsolutePath().toString(), "-vn", "-f", "s16le", "-ar", "48000", "-ac", "1", "pipe:1").start();
        CompletableFuture<byte[]> pcm = CompletableFuture.supplyAsync(() -> readPcm(process));
        CompletableFuture<String> errors = collectOutput(process.getErrorStream());
        boolean finished;
        try {
            finished = process.waitFor(2, TimeUnit.MINUTES);
        } catch (InterruptedException e) {
            process.destroyForcibly();
            pcm.cancel(true);
            errors.cancel(true);
            Thread.currentThread().interrupt();
            throw new IOException("Se interrumpió la decodificación del archivo M4A.", e);
        }
        if (!finished) {
            process.destroyForcibly();
            pcm.cancel(true);
            errors.cancel(true);
            throw new IOException("FFmpeg tardó demasiado al decodificar el archivo M4A.");
        }

        try {
            byte[] raw = pcm.join();
            String diagnostic = processDiagnostic(errors.join());
            if (process.exitValue() != 0) {
                throw new IOException("FFmpeg no pudo decodificar el archivo M4A." + diagnostic);
            }
            if (raw.length == 0 || (raw.length & 1) != 0) {
                throw new IOException("El archivo M4A está vacío o no contiene PCM válido.");
            }
            short[] samples = new short[raw.length / Short.BYTES];
            ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(samples);
            return new DecodedAudio(48_000, 1, samples);
        } catch (CompletionException e) {
            if (e.getCause() instanceof IOException ioException) throw ioException;
            throw new IOException("No se pudo leer el audio decodificado desde FFmpeg.", e);
        }
    }

    private static byte[] readPcm(Process process) {
        try (InputStream input = process.getInputStream(); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int read;
            int total = 0;
            while ((read = input.read(buffer)) != -1) {
                total = Math.addExact(total, read);
                if (total > 128 * 1024 * 1024) {
                    process.destroyForcibly();
                    throw new IOException("El audio M4A decodificado supera el límite de 128 MB.");
                }
                output.write(buffer, 0, read);
            }
            return output.toByteArray();
        } catch (IOException | ArithmeticException e) {
            throw new CompletionException(e);
        }
    }

    private static CompletableFuture<String> collectOutput(InputStream input) {
        return CompletableFuture.supplyAsync(() -> {
            try (input) {
                return new String(input.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            } catch (IOException e) {
                throw new CompletionException(e);
            }
        });
    }

    private static String processDiagnostic(String output) {
        String details = output.replaceAll("\\s+", " ").strip();
        if (details.length() > 1_000) details = details.substring(details.length() - 1_000);
        return details.isEmpty() ? "" : " Detalle: " + details;
    }

    private static DecodedAudio decodeMp3(Path file, Mp3DecoderFactory mp3DecoderFactory) throws IOException {
        try (InputStream input = Files.newInputStream(file)) {
            Mp3Decoder decoder = mp3DecoderFactory.create(input);
            if (decoder == null) throw new IOException("El archivo MP3 no se pudo abrir.");
            AudioFormat format = decoder.getAudioFormat();
            short[] samples = decoder.decode();
            if (format == null || samples == null) throw new IOException("El archivo MP3 está vacío o dañado.");
            if (format.getChannels() < 1 || format.getSampleRate() < 1) {
                throw new IOException("El archivo MP3 tiene un formato de audio inválido.");
            }
            return new DecodedAudio(Math.round(format.getSampleRate()), format.getChannels(), samples);
        }
    }

    private static DecodedAudio decodeWav(Path file) throws IOException {
        try (AudioInputStream source = AudioSystem.getAudioInputStream(file.toFile())) {
            AudioFormat sourceFormat = source.getFormat();
            AudioFormat pcmFormat = new AudioFormat(
                    AudioFormat.Encoding.PCM_SIGNED,
                    sourceFormat.getSampleRate(),
                    16,
                    sourceFormat.getChannels(),
                    sourceFormat.getChannels() * 2,
                    sourceFormat.getSampleRate(),
                    false
            );
            try (AudioInputStream pcm = AudioSystem.getAudioInputStream(pcmFormat, source);
                 ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
                pcm.transferTo(bytes);
                byte[] raw = bytes.toByteArray();
                short[] samples = new short[raw.length / 2];
                ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(samples);
                return new DecodedAudio(Math.round(pcmFormat.getSampleRate()), pcmFormat.getChannels(), samples);
            }
        } catch (UnsupportedAudioFileException | IllegalArgumentException e) {
            throw new IOException("No se pudo decodificar el archivo WAV.", e);
        }
    }
}
