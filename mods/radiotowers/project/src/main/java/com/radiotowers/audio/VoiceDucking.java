package com.radiotowers.audio;

public final class VoiceDucking {
    private VoiceDucking() {}

    public static void apply(short[] samples, double factor) {
        if (samples == null) return;
        double gain = Math.max(0.0, Math.min(1.0, factor));
        for (int i = 0; i < samples.length; i++) {
            samples[i] = (short) Math.max(Short.MIN_VALUE,
                    Math.min(Short.MAX_VALUE, Math.round(samples[i] * gain)));
        }
    }
}
