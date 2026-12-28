package com.radiotowers.audio;

import java.util.ArrayList;
import java.util.List;

public final class FrameAssembler {
    public static final int FRAME_SAMPLES = 960;
    private final short[] pending = new short[FRAME_SAMPLES];
    private int size;

    public List<short[]> add(short[] samples) {
        return samples == null ? List.of() : add(samples, 0, samples.length);
    }

    public List<short[]> add(short[] samples, int offset, int length) {
        if (samples == null) {
            if (offset == 0 && length == 0) return List.of();
            throw new IndexOutOfBoundsException("samples is null");
        }
        if (offset < 0 || length < 0 || offset + length > samples.length) {
            throw new IndexOutOfBoundsException("Invalid audio sample range");
        }
        List<short[]> frames = new ArrayList<>();
        int consumed = 0;
        while (consumed < length) {
            int count = Math.min(FRAME_SAMPLES - size, length - consumed);
            System.arraycopy(samples, offset + consumed, pending, size, count);
            size += count;
            consumed += count;
            if (size == FRAME_SAMPLES) {
                frames.add(pending.clone());
                size = 0;
            }
        }
        return frames;
    }

    public List<short[]> flush() {
        if (size == 0) return List.of();
        short[] last = new short[FRAME_SAMPLES];
        System.arraycopy(pending, 0, last, 0, size);
        size = 0;
        return List.of(last);
    }
}
