package com.radiotowers.audio;

import java.util.ArrayList;
import java.util.List;

public final class MonoResampler {
    public static final int OUTPUT_RATE = 48_000;

    private MonoResampler() {}

    public static short[] resample(short[] interleaved, int channels, int inputRate) {
        if (channels < 1 || inputRate < 1 || interleaved == null || interleaved.length == 0) return new short[0];
        int frames = interleaved.length / channels;
        if (frames == 0) return new short[0];
        short[] mono = new short[frames];
        for (int frame = 0; frame < frames; frame++) {
            long sum = 0;
            for (int channel = 0; channel < channels; channel++) {
                sum += interleaved[frame * channels + channel];
            }
            mono[frame] = (short) (sum / channels);
        }
        if (inputRate == OUTPUT_RATE) return mono;

        long requestedFrames = Math.round((double) frames * OUTPUT_RATE / inputRate);
        int outputFrames = (int) Math.max(1, Math.min(requestedFrames, 4_194_304L));
        short[] output = new short[outputFrames];
        double step = (double) inputRate / OUTPUT_RATE;
        for (int i = 0; i < outputFrames; i++) {
            double sourcePosition = i * step;
            int left = Math.min((int) sourcePosition, frames - 1);
            int right = Math.min(left + 1, frames - 1);
            double fraction = sourcePosition - left;
            output[i] = (short) Math.round(mono[left] + (mono[right] - mono[left]) * fraction);
        }
        return output;
    }
}
