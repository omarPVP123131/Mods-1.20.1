package com.radiotowers.audio;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class FadeEnvelopeTest {

    private static short[] frame(int value) {
        return new short[]{(short) value};
    }

    @Test
    void fadeInRampsFirstFrames() {
        short[] first = frame(1000);
        FadeEnvelope.apply(first, 0, 100, 4);
        assertEquals(250, first[0]);

        short[] mid = frame(1000);
        FadeEnvelope.apply(mid, 1, 100, 4);
        assertEquals(500, mid[0]);

        short[] done = frame(1000);
        FadeEnvelope.apply(done, 3, 100, 4);
        assertEquals(1000, done[0]);
    }

    @Test
    void fadeOutNeedsKnownTotal() {
        short[] last = frame(1000);
        FadeEnvelope.apply(last, 99, 100, 4);
        assertEquals(250, last[0]);

        short[] third = frame(1000);
        FadeEnvelope.apply(third, 97, 100, 4);
        assertEquals(750, third[0]);

        // Sin duración conocida no hay fundido de salida.
        short[] unknown = frame(1000);
        FadeEnvelope.apply(unknown, 999, -1, 4);
        assertEquals(1000, unknown[0]);
    }

    @Test
    void overlapAndDisabledAreSafe() {
        // Pista más corta que el fundido: manda la rampa menor.
        short[] tiny = frame(1000);
        FadeEnvelope.apply(tiny, 0, 2, 4);
        assertEquals(250, tiny[0]);

        // fadeFrames <= 0: sin cambios.
        short[] off = frame(1000);
        FadeEnvelope.apply(off, 0, 100, 0);
        assertEquals(1000, off[0]);
    }
}
