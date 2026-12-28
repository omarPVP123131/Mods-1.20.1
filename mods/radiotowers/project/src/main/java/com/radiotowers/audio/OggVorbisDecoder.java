package com.radiotowers.audio;

import com.jcraft.jogg.Page;
import com.jcraft.jogg.Packet;
import com.jcraft.jogg.StreamState;
import com.jcraft.jogg.SyncState;
import com.jcraft.jorbis.Block;
import com.jcraft.jorbis.Comment;
import com.jcraft.jorbis.DspState;
import com.jcraft.jorbis.Info;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;

final class OggVorbisDecoder {
    private static final int MAX_DECODED_BYTES = 256 * 1024 * 1024;

    private OggVorbisDecoder() {}

    static DecodedAudio decode(Path file) throws IOException {
        try (InputStream input = Files.newInputStream(file)) {
            SyncState sync = new SyncState();
            StreamState stream = new StreamState();
            Page page = new Page();
            Packet packet = new Packet();
            Info info = new Info();
            Comment comment = new Comment();
            DspState dsp = new DspState();
            Block block = null;
            ByteArrayOutputStream decoded = new ByteArrayOutputStream();
            sync.init();
            info.init();
            comment.init();
            boolean streamInitialized = false;
            int headers = 0;
            boolean eos = false;

            try {
                byte[] chunk = new byte[8192];
                while (!eos) {
                    int offset = sync.buffer(chunk.length);
                    int read = input.read(sync.data, offset, chunk.length);
                    if (read < 0) break;
                    sync.wrote(read);

                    while (sync.pageout(page) == 1) {
                        if (!streamInitialized) {
                            stream.init(page.serialno());
                            streamInitialized = true;
                        }
                        if (stream.pagein(page) < 0) throw new IOException("Flujo OGG inválido.");
                        while (stream.packetout(packet) == 1) {
                            if (headers < 3) {
                                if (info.synthesis_headerin(comment, packet) < 0) {
                                    throw new IOException("Cabecera OGG/Vorbis inválida.");
                                }
                                headers++;
                                if (headers == 3) {
                                    if (info.channels < 1 || info.rate < 1 || dsp.synthesis_init(info) != 0) {
                                        throw new IOException("Formato OGG/Vorbis no compatible.");
                                    }
                                    block = new Block(dsp);
                                }
                                continue;
                            }
                            if (block.synthesis(packet) == 0) {
                                dsp.synthesis_blockin(block);
                                float[][][] pcm = new float[1][][];
                                int[] index = new int[info.channels];
                                int samples;
                                while ((samples = dsp.synthesis_pcmout(pcm, index)) > 0) {
                                    appendPcm(decoded, pcm[0], index, samples, info.channels);
                                    if (decoded.size() > MAX_DECODED_BYTES) {
                                        throw new IOException("El audio OGG decodificado supera el límite de 256 MB.");
                                    }
                                    dsp.synthesis_read(samples);
                                }
                            }
                        }
                        eos = page.eos() != 0;
                    }
                }
                if (headers < 3 || decoded.size() == 0) throw new IOException("El archivo OGG está vacío o corrupto.");
                byte[] raw = decoded.toByteArray();
                short[] samples = new short[raw.length / 2];
                for (int i = 0; i < samples.length; i++) {
                    samples[i] = (short) ((raw[i * 2] & 0xff) | (raw[i * 2 + 1] << 8));
                }
                return new DecodedAudio(info.rate, info.channels, samples);
            } finally {
                if (streamInitialized) stream.clear();
                sync.clear();
                if (block != null) block.clear();
                dsp.clear();
                info.clear();
            }
        }
    }

    private static void appendPcm(ByteArrayOutputStream out, float[][] pcm, int[] index, int samples, int channels) {
        byte[] buffer = new byte[samples * channels * 2];
        int pos = 0;
        for (int i = 0; i < samples; i++) {
            for (int channel = 0; channel < channels; channel++) {
                float value = pcm[channel][index[channel] + i];
                int sample = Math.max(Short.MIN_VALUE, Math.min(Short.MAX_VALUE, (int) (value * 32767.0f)));
                buffer[pos++] = (byte) (sample & 0xff);
                buffer[pos++] = (byte) ((sample >>> 8) & 0xff);
            }
        }
        out.write(buffer, 0, pos);
    }
}
