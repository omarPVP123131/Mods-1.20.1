package com.radiotowers.audio;

/**
 * Fundido de entrada/salida por frame (960 muestras @ 48 kHz) aplicado al PCM antes
 * de codificar a Opus. Suaviza el corte entre pistas sin solaparlas: el primer frame
 * entra desde ~0 y el último se apaga hacia 0 cuando se conoce la duración total.
 * Es pura (sin Minecraft) para poder probarla de forma aislada.
 */
public final class FadeEnvelope {

    private FadeEnvelope() {}

    /**
     * Aplica la rampa a {@code frame} in situ.
     *
     * @param frame       muestras del frame (se modifica)
     * @param frameIndex  índice del frame dentro de la pista (0-based)
     * @param totalFrames frames totales de la pista, o &lt;= 0 si no se conoce (sin fundido de salida)
     * @param fadeFrames  frames de fundido; &lt;= 0 desactiva el efecto
     */
    public static void apply(short[] frame, long frameIndex, long totalFrames, long fadeFrames) {
        if (frame == null || fadeFrames <= 0) return;
        double gain = 1.0;
        if (frameIndex < fadeFrames) {
            gain = Math.min(gain, Math.max(0.0, (frameIndex + 1) / (double) fadeFrames));
        }
        if (totalFrames > 0) {
            long remaining = totalFrames - frameIndex;
            if (remaining <= fadeFrames) {
                gain = Math.min(gain, Math.max(0.0, remaining / (double) fadeFrames));
            }
        }
        if (gain >= 1.0) return;
        for (int i = 0; i < frame.length; i++) {
            int value = (int) Math.round(frame[i] * gain);
            frame[i] = (short) Math.max(Short.MIN_VALUE, Math.min(Short.MAX_VALUE, value));
        }
    }
}
