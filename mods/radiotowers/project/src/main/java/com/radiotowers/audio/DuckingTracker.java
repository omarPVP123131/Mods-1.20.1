package com.radiotowers.audio;

import com.radiotowers.radio.RadioNetworkManager;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

public final class DuckingTracker {
    public static final long WINDOW_MILLIS = 700;
    private final Map<Double, Long> lastVoiceMillis = new ConcurrentHashMap<>();
    private final LongSupplier clock;

    public DuckingTracker() {
        this(System::currentTimeMillis);
    }

    public DuckingTracker(LongSupplier clock) {
        this.clock = clock;
    }

    public void notifyVoice(double frequency) {
        long now = clock.getAsLong();
        if (lastVoiceMillis.size() > 256) {
            lastVoiceMillis.entrySet().removeIf(entry -> now - entry.getValue() >= WINDOW_MILLIS);
        }
        lastVoiceMillis.put(RadioNetworkManager.normalizeFreq(frequency), now);
    }

    public boolean isActive(double frequency) {
        Long last = lastVoiceMillis.get(RadioNetworkManager.normalizeFreq(frequency));
        long elapsed = last == null ? Long.MAX_VALUE : clock.getAsLong() - last;
        return elapsed >= 0 && elapsed < WINDOW_MILLIS;
    }

    public void clear() {
        lastVoiceMillis.clear();
    }
}
