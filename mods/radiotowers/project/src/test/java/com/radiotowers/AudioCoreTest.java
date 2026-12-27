package com.radiotowers;

import com.radiotowers.audio.AudioFileDecoder;
import com.radiotowers.audio.AudioTargetValidator;
import com.radiotowers.audio.LavaPlayerBackend;
import com.radiotowers.audio.DecodedAudio;
import com.radiotowers.audio.DuckingTracker;
import com.radiotowers.audio.FrameAssembler;
import com.radiotowers.audio.FramePacer;
import com.radiotowers.audio.MonoResampler;
import com.radiotowers.audio.VoiceDucking;
import com.radiotowers.audio.YouTubePlaylistResolver;
import de.maxhenkel.voicechat.api.mp3.Mp3Decoder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.sound.sampled.AudioFileFormat;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import java.io.ByteArrayInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class AudioCoreTest {
    @TempDir
    Path tempDir;

    @Test
    void validatorRejectsTraversalAndUnsupportedFormats() throws Exception {
        assertFalse(AudioTargetValidator.validate("../secret.mp3", tempDir, false).valid());
        assertFalse(AudioTargetValidator.validate("music.flac", tempDir, false).valid());
        assertFalse(AudioTargetValidator.validate("missing.wav", tempDir, false).valid());
        assertFalse(AudioTargetValidator.validate("https://example.com/song", tempDir, true).valid());
    }

    @Test
    void validatorAcceptsNonemptyLocalAudioAndValidYoutubeUrl() throws Exception {
        Files.write(tempDir.resolve("sample.OGG"), new byte[]{1, 2, 3});
        Files.write(tempDir.resolve("sample.M4A"), new byte[]{1, 2, 3});
        assertTrue(AudioTargetValidator.validate("sample.OGG", tempDir, false).valid());
        assertTrue(AudioTargetValidator.validate("sample.M4A", tempDir, false).valid());
        assertTrue(AudioTargetValidator.validate("https://youtu.be/abc123", tempDir, true).valid());
    }

    @Test
    void validatorBlocksWebLinksWhenYoutubeIsDisabled() throws Exception {
        AudioTargetValidator.Validation blocked =
                AudioTargetValidator.validate("https://youtu.be/abc123", tempDir, false);
        assertFalse(blocked.valid());
        assertFalse(blocked.youtube());
        assertEquals("message.radiotowers.error.url.youtube_disabled", blocked.error());

        Files.write(tempDir.resolve("sample.ogg"), new byte[]{1, 2, 3});
        assertTrue(AudioTargetValidator.validate("sample.ogg", tempDir, false).valid());
    }

    @Test
    void validatorReportsTranslationKeysForErrors() throws Exception {
        AudioTargetValidator.Validation missing = AudioTargetValidator.validate("missing.mp3", tempDir, false);
        assertFalse(missing.valid());
        assertEquals("message.radiotowers.error.file.not_found", missing.error());
        assertEquals(List.of("missing.mp3"), missing.arguments());

        AudioTargetValidator.Validation invalidYoutube =
                AudioTargetValidator.validate("https://example.com/song", tempDir, true);
        assertFalse(invalidYoutube.valid());
        assertEquals("message.radiotowers.error.url.invalid_youtube", invalidYoutube.error());
    }

    @Test
    void resamplerPreserves48KhzAndDownmixesStereo() {
        short[] mono = {120, -20};
        assertArrayEquals(mono, MonoResampler.resample(mono, 1, 48_000));
        short[] stereo = {100, 300, -100, 0};
        assertArrayEquals(new short[]{200, -50}, MonoResampler.resample(stereo, 2, 48_000));
    }

    @Test
    void resamplerProducesExpectedLengthFor44100Hz() {
        short[] samples = new short[44_100];
        assertEquals(48_000, MonoResampler.resample(samples, 1, 44_100).length);
    }

    @Test
    void frameAssemblerEmitsCompleteAndZeroPaddedFinalFrames() {
        FrameAssembler assembler = new FrameAssembler();
        short[] samples = new short[FrameAssembler.FRAME_SAMPLES + 3];
        samples[0] = 17;
        samples[FrameAssembler.FRAME_SAMPLES] = 42;
        List<short[]> full = assembler.add(samples);
        assertEquals(1, full.size());
        assertEquals(17, full.getFirst()[0]);
        List<short[]> tail = assembler.flush();
        assertEquals(1, tail.size());
        assertEquals(42, tail.getFirst()[0]);
        assertEquals(0, tail.getFirst()[3]);
        assertTrue(assembler.flush().isEmpty());
    }

    @Test
    void framePacerUsesTwentyMillisecondIntervals() throws Exception {
        long[] now = {0};
        FramePacer pacer = new FramePacer(() -> now[0],
                (millis, nanos) -> now[0] += millis * 1_000_000L + nanos);
        pacer.pace();
        pacer.pace();
        assertEquals(40_000_000L, now[0]);
    }

    @Test
    void framePacerResetReanchorsAndCatchesUpSmallLag() throws Exception {
        long[] now = {0};
        long[] slept = {0};
        FramePacer pacer = new FramePacer(() -> now[0], (millis, nanos) -> {
            long delta = millis * 1_000_000L + nanos;
            slept[0] += delta;
            now[0] += delta;
        });

        // Simulate a 25ms stall (within 60ms catch-up window): next frame catches up to 40ms grid
        now[0] = 25_000_000L;
        pacer.pace();
        assertEquals(0L, slept[0]);
        pacer.pace();
        assertEquals(40_000_000L, now[0]);

        // Simulate a huge stall (>60ms): pacer re-anchors without bursting
        now[0] = 200_000_000L;
        pacer.pace();
        assertEquals(200_000_000L, now[0]);
        pacer.pace();
        assertEquals(220_000_000L, now[0]);

        // Explicit reset re-anchors to current clock
        now[0] = 500_000_000L;
        pacer.reset();
        pacer.pace();
        assertEquals(520_000_000L, now[0]);
    }

    @Test
    void duckingUsesA700MillisecondWindowAndClipsGain() {
        long[] now = {1000};
        DuckingTracker tracker = new DuckingTracker(() -> now[0]);
        tracker.notifyVoice(98.5);
        assertTrue(tracker.isActive(98.5));
        now[0] += 700;
        assertFalse(tracker.isActive(98.5));
        short[] samples = {Short.MAX_VALUE, Short.MIN_VALUE};
        VoiceDucking.apply(samples, 2.0);
        assertArrayEquals(new short[]{Short.MAX_VALUE, Short.MIN_VALUE}, samples);
        VoiceDucking.apply(samples, 0.5);
        assertArrayEquals(new short[]{16384, -16384}, samples);
    }

    @Test
    void decodesPcmWavWithoutExternalTools() throws Exception {
        Path wav = tempDir.resolve("tone.wav");
        AudioFormat format = new AudioFormat(48_000, 16, 1, true, false);
        byte[] pcm = new byte[480 * 2];
        pcm[0] = 1;
        try (AudioInputStream input = new AudioInputStream(new ByteArrayInputStream(pcm), format, 480)) {
            AudioSystem.write(input, AudioFileFormat.Type.WAVE, wav.toFile());
        }
        DecodedAudio decoded = AudioFileDecoder.decode(wav);
        assertEquals(48_000, decoded.sampleRate());
        assertEquals(1, decoded.channels());
        assertEquals(480, decoded.samples().length);
    }

    @Test
    void mp3DecoderUsesInjectedSimpleVoiceChatDecoderApi() throws Exception {
        Path mp3 = tempDir.resolve("fixture.mp3");
        Files.write(mp3, new byte[]{1, 2, 3});
        DecodedAudio decoded = AudioFileDecoder.decode(mp3, input -> new Mp3Decoder() {
            @Override
            public short[] decode() {
                return new short[]{11, 12};
            }

            @Override
            public AudioFormat getAudioFormat() {
                return new AudioFormat(44_100, 16, 1, true, false);
            }

            @Override
            public int getBitrate() {
                return 128_000;
            }
        });
        assertEquals(44_100, decoded.sampleRate());
        assertArrayEquals(new short[]{11, 12}, decoded.samples());
    }

    @Test
    void decodesOggVorbisFixture() throws Exception {
        Path fixture = Path.of(getClass().getResource("/audio/tone.ogg").toURI());
        DecodedAudio decoded = AudioFileDecoder.decode(fixture);
        assertEquals(44_100, decoded.sampleRate());
        assertEquals(1, decoded.channels());
        assertTrue(decoded.samples().length > 0);
    }

    @Test
    void recognizesPlaylistLinksAndBuildsSafeVideoEntries() {
        assertTrue(YouTubePlaylistResolver.isPlaylistUrl("https://www.youtube.com/playlist?list=PLabc123"));
        assertTrue(YouTubePlaylistResolver.isPlaylistUrl("https://www.youtube.com/watch?v=Video123&list=PLabc123"));
        assertFalse(YouTubePlaylistResolver.isPlaylistUrl("https://youtu.be/Video123"));
        assertFalse(YouTubePlaylistResolver.isPlaylistUrl("https://youtube.com/playlist"));

        var videos = YouTubePlaylistResolver.parse(List.of(
                "Abcdef12345||Primer video",
                "bad/id||Debe ignorarse",
                "Second_1234||Segundo video"
        ));
        assertEquals(2, videos.size());
        assertEquals("https://www.youtube.com/watch?v=Abcdef12345", videos.getFirst().url());
        assertEquals("Segundo video", videos.getLast().title());
    }

    @Test
    void playlistResolverCapsLongLists() {
        List<String> entries = java.util.stream.IntStream.range(0, YouTubePlaylistResolver.MAX_TRACKS + 10)
                .mapToObj(index -> "Video_" + String.format("%07d", index) + "||Pista " + index)
                .toList();
        assertEquals(YouTubePlaylistResolver.MAX_TRACKS, YouTubePlaylistResolver.parse(entries).size());
    }

    @Test
    void validatorClassifiesStreamsWhenEnabled() {
        var soundcloud = AudioTargetValidator.validate(
                "https://soundcloud.com/artist/track", tempDir, false, true);
        assertTrue(soundcloud.valid());
        assertEquals(AudioTargetValidator.SourceKind.STREAM, soundcloud.kind());
        assertFalse(soundcloud.youtube());
        assertTrue(soundcloud.stream());

        var direct = AudioTargetValidator.validate(
                "https://radio.example.com/live.mp3", tempDir, true, true);
        assertTrue(direct.valid());
        assertEquals(AudioTargetValidator.SourceKind.STREAM, direct.kind());

        // YouTube sigue clasificando como YOUTUBE aunque los streams esten activos.
        var youtube = AudioTargetValidator.validate(
                "https://youtu.be/abc123", tempDir, true, true);
        assertTrue(youtube.valid());
        assertEquals(AudioTargetValidator.SourceKind.YOUTUBE, youtube.kind());
        assertTrue(youtube.youtube());
    }

    @Test
    void validatorBlocksStreamsWhenDisabled() {
        var blocked = AudioTargetValidator.validate(
                "https://soundcloud.com/artist/track", tempDir, true, false);
        assertFalse(blocked.valid());
        assertEquals("message.radiotowers.error.url.stream_disabled", blocked.error());

        // La sobrecarga clasica (sin streams) mantiene el comportamiento previo.
        var legacy = AudioTargetValidator.validate("https://example.com/song", tempDir, true);
        assertFalse(legacy.valid());
        assertEquals("message.radiotowers.error.url.stream_disabled", legacy.error());
    }

    @Test
    void lavaModeNormalization() {
        assertEquals("auto", LavaPlayerBackend.normalizeMode(null));
        assertEquals("auto", LavaPlayerBackend.normalizeMode("  "));
        assertEquals("auto", LavaPlayerBackend.normalizeMode("cualquier-cosa"));
        assertEquals("lavaplayer", LavaPlayerBackend.normalizeMode("LavaPlayer"));
        assertEquals("lavaplayer", LavaPlayerBackend.normalizeMode("lava"));
        assertEquals("ffmpeg", LavaPlayerBackend.normalizeMode("FFMPEG"));
    }
}
