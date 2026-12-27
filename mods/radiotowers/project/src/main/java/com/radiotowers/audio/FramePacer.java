package com.radiotowers.audio;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;
import java.util.function.LongSupplier;

public final class FramePacer {
    public static final long FRAME_NANOS = TimeUnit.MILLISECONDS.toNanos(20);
    private static final long MAX_LAG_NANOS = FRAME_NANOS * 3;
    private static final long SPIN_RESERVE_NANOS = TimeUnit.MILLISECONDS.toNanos(2);

    @FunctionalInterface
    public interface Sleeper {
        void sleep(long millis, int nanos) throws InterruptedException;
    }

    private final LongSupplier clock;
    private final Sleeper sleeper;
    private long nextFrame;

    public FramePacer() {
        this(System::nanoTime, FramePacer::sleepPrecisely);
    }

    public FramePacer(LongSupplier clock, Sleeper sleeper) {
        this.clock = clock;
        this.sleeper = sleeper;
        this.nextFrame = clock.getAsLong();
    }

    public void reset() {
        this.nextFrame = clock.getAsLong();
    }

    public void pace() throws InterruptedException {
        nextFrame += FRAME_NANOS;
        long now = clock.getAsLong();
        long remaining = nextFrame - now;
        if (remaining > 0) {
            long millis = TimeUnit.NANOSECONDS.toMillis(remaining);
            int nanos = (int) (remaining - TimeUnit.MILLISECONDS.toNanos(millis));
            sleeper.sleep(millis, nanos);
        } else if (remaining < -MAX_LAG_NANOS) {
            nextFrame = now;
        }
    }

    private static void sleepPrecisely(long millis, int nanos) throws InterruptedException {
        long totalNanos = TimeUnit.MILLISECONDS.toNanos(millis) + nanos;
        if (totalNanos <= 0L) return;
        long deadline = System.nanoTime() + totalNanos;
        while (true) {
            if (Thread.interrupted()) {
                throw new InterruptedException();
            }
            long remaining = deadline - System.nanoTime();
            if (remaining <= 0L) {
                return;
            }
            if (remaining > SPIN_RESERVE_NANOS) {
                LockSupport.parkNanos(remaining - SPIN_RESERVE_NANOS);
            } else if (remaining > 250_000L) {
                LockSupport.parkNanos(100_000L);
            } else {
                Thread.onSpinWait();
            }
        }
    }
}
