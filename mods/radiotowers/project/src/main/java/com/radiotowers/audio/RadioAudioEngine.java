package com.radiotowers.audio;

import com.radiotowers.radio.RadioNetworkManager;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.concurrent.atomic.AtomicLong;
import java.util.random.RandomGenerator;
import java.util.function.BiConsumer;
import java.util.function.Predicate;

public final class RadioAudioEngine<T, C> {
    private static final int MAX_HISTORY = 32;

    public enum LoopMode {
        NONE, QUEUE, TRACK;

        public LoopMode next() {
            return switch (this) {
                case NONE -> QUEUE;
                case QUEUE -> TRACK;
                case TRACK -> NONE;
            };
        }
    }

    public interface PlaybackHandle {
        void stop();

        default boolean pause() {
            return false;
        }

        default boolean resume() {
            return false;
        }

        default boolean seekSeconds(int seconds) {
            return false;
        }

        default boolean isPaused() {
            return false;
        }

        /** Segundos ya reproducidos de la pista actual, o -1 si no se sabe. */
        default long positionSeconds() {
            return -1;
        }

        /** Duración total de la pista actual en segundos, o -1 si no se sabe. */
        default long durationSeconds() {
            return -1;
        }
    }

    @FunctionalInterface
    public interface Launcher<T, C> {
        PlaybackHandle launch(double frequency, T track, C context, long generation) throws Exception;
    }

    private record QueuedTrack<T, C>(T track, C context) {}

    private static final class Slot<T, C> {
        private final List<QueuedTrack<T, C>> queue = new ArrayList<>();
        private final Deque<QueuedTrack<T, C>> history = new ArrayDeque<>();
        private LoopMode loopMode = LoopMode.NONE;
        private boolean shuffle;
        private PlaybackHandle current;
        private T currentTrack;
        private C currentContext;
        private long generation;
    }

    private final Map<Double, Slot<T, C>> slots = new HashMap<>();
    private final AtomicLong nextGeneration = new AtomicLong();
    private final Launcher<T, C> launcher;
    private final BiConsumer<T, Exception> launchFailure;
    private final RandomGenerator random;

    public RadioAudioEngine(Launcher<T, C> launcher, BiConsumer<T, Exception> launchFailure) {
        this(launcher, launchFailure, new Random());
    }

    public RadioAudioEngine(Launcher<T, C> launcher, BiConsumer<T, Exception> launchFailure, RandomGenerator random) {
        this.launcher = launcher;
        this.launchFailure = launchFailure;
        this.random = random == null ? new Random() : random;
    }

    public synchronized void enqueue(double frequency, T track, C context) {
        Slot<T, C> slot = slot(frequency);
        slot.queue.add(new QueuedTrack<>(track, context));
        if (slot.current == null) launchNext(frequency, slot);
    }

    /** Inserta la pista al frente de la cola (suena a continuación). Si no hay nada, suena ya. */
    public synchronized void enqueueNext(double frequency, T track, C context) {
        Slot<T, C> slot = slot(frequency);
        slot.queue.add(0, new QueuedTrack<>(track, context));
        if (slot.current == null) launchNext(frequency, slot);
    }

    public synchronized void playNow(double frequency, T track, C context) {
        Slot<T, C> slot = slot(frequency);
        if (slot.currentTrack != null) {
            pushHistory(slot, new QueuedTrack<>(slot.currentTrack, slot.currentContext));
        }
        stopCurrent(slot);
        slot.queue.clear();
        slot.generation = nextGeneration.incrementAndGet();
        launch(frequency, slot, new QueuedTrack<>(track, context));
    }

    public synchronized boolean playQueuedAt(double frequency, int index) {
        double freq = normalize(frequency);
        Slot<T, C> slot = slots.get(freq);
        if (slot == null || index < 0 || index >= slot.queue.size()) return false;
        QueuedTrack<T, C> target = slot.queue.remove(index);
        if (slot.currentTrack != null) {
            QueuedTrack<T, C> previous = new QueuedTrack<>(slot.currentTrack, slot.currentContext);
            pushHistory(slot, previous);
            if (slot.loopMode == LoopMode.QUEUE) {
                slot.queue.add(previous);
            }
        }
        stopCurrent(slot);
        slot.generation = nextGeneration.incrementAndGet();
        return launch(freq, slot, target);
    }

    public synchronized boolean previous(double frequency) {
        double freq = normalize(frequency);
        Slot<T, C> slot = slots.get(freq);
        if (slot == null || slot.history.isEmpty()) return false;
        QueuedTrack<T, C> prev = slot.history.pop();
        if (slot.currentTrack != null) {
            slot.queue.add(0, new QueuedTrack<>(slot.currentTrack, slot.currentContext));
        }
        stopCurrent(slot);
        slot.generation = nextGeneration.incrementAndGet();
        return launch(freq, slot, prev);
    }

    public synchronized boolean removeQueuedAt(double frequency, int index) {
        Slot<T, C> slot = slots.get(normalize(frequency));
        if (slot == null || index < 0 || index >= slot.queue.size()) return false;
        slot.queue.remove(index);
        return true;
    }

    public synchronized boolean moveQueued(double frequency, int fromIndex, int toIndex) {
        Slot<T, C> slot = slots.get(normalize(frequency));
        if (slot == null) return false;
        if (fromIndex < 0 || fromIndex >= slot.queue.size() || toIndex < 0 || toIndex >= slot.queue.size()) {
            return false;
        }
        if (fromIndex == toIndex) return true;
        QueuedTrack<T, C> moved = slot.queue.remove(fromIndex);
        slot.queue.add(toIndex, moved);
        return true;
    }

    public synchronized boolean shuffleQueue(double frequency) {
        Slot<T, C> slot = slots.get(normalize(frequency));
        if (slot == null || slot.queue.size() < 2) return false;
        java.util.Collections.shuffle(slot.queue);
        return true;
    }

    public synchronized boolean replaceQueuedTrack(
            double frequency, Predicate<T> matcher, List<T> replacements, C context
    ) {
        Slot<T, C> slot = slots.get(normalize(frequency));
        if (slot == null) return false;
        for (int i = 0; i < slot.queue.size(); i++) {
            if (matcher.test(slot.queue.get(i).track())) {
                slot.queue.remove(i);
                for (int j = 0; j < replacements.size(); j++) {
                    slot.queue.add(i + j, new QueuedTrack<>(replacements.get(j), context));
                }
                return true;
            }
        }
        return false;
    }

    public synchronized boolean updateCurrentTrack(double frequency, long generation, T updatedTrack) {
        Slot<T, C> slot = slots.get(normalize(frequency));
        if (slot == null || slot.generation != generation || slot.current == null) return false;
        slot.currentTrack = updatedTrack;
        return true;
    }

    public synchronized boolean skip(double frequency) {
        double freq = normalize(frequency);
        Slot<T, C> slot = slots.get(freq);
        if (slot == null) return false;
        if (slot.currentTrack != null) {
            QueuedTrack<T, C> skipped = new QueuedTrack<>(slot.currentTrack, slot.currentContext);
            pushHistory(slot, skipped);
            if (slot.loopMode == LoopMode.QUEUE) {
                slot.queue.add(skipped);
            }
        }
        stopCurrent(slot);
        slot.generation = nextGeneration.incrementAndGet();
        return launchNext(freq, slot);
    }

    public synchronized boolean pause(double frequency) {
        Slot<T, C> slot = slots.get(normalize(frequency));
        return slot != null && slot.current != null && slot.current.pause();
    }

    public synchronized boolean resume(double frequency) {
        Slot<T, C> slot = slots.get(normalize(frequency));
        return slot != null && slot.current != null && slot.current.resume();
    }

    public synchronized boolean isPaused(double frequency) {
        Slot<T, C> slot = slots.get(normalize(frequency));
        return slot != null && slot.current != null && slot.current.isPaused();
    }

    public synchronized LoopMode getLoopMode(double frequency) {
        Slot<T, C> slot = slots.get(normalize(frequency));
        return slot == null ? LoopMode.NONE : slot.loopMode;
    }

    public synchronized LoopMode cycleLoopMode(double frequency) {
        Slot<T, C> slot = slot(frequency);
        slot.loopMode = slot.loopMode.next();
        return slot.loopMode;
    }

    public synchronized void setLoopMode(double frequency, LoopMode mode) {
        slot(frequency).loopMode = mode == null ? LoopMode.NONE : mode;
    }

    public synchronized boolean isShuffle(double frequency) {
        Slot<T, C> slot = slots.get(normalize(frequency));
        return slot != null && slot.shuffle;
    }

    public synchronized boolean toggleShuffle(double frequency) {
        Slot<T, C> slot = slot(frequency);
        slot.shuffle = !slot.shuffle;
        return slot.shuffle;
    }

    public synchronized void setShuffle(double frequency, boolean shuffle) {
        slot(frequency).shuffle = shuffle;
    }

    public synchronized long getPositionSeconds(double frequency) {
        Slot<T, C> slot = slots.get(normalize(frequency));
        return slot == null || slot.current == null ? -1 : slot.current.positionSeconds();
    }

    public synchronized long getDurationSeconds(double frequency) {
        Slot<T, C> slot = slots.get(normalize(frequency));
        return slot == null || slot.current == null ? -1 : slot.current.durationSeconds();
    }

    public synchronized boolean hasHistory(double frequency) {
        Slot<T, C> slot = slots.get(normalize(frequency));
        return slot != null && !slot.history.isEmpty();
    }

    public synchronized boolean seekSeconds(double frequency, int seconds) {
        if (seconds == 0 || seconds < -600 || seconds > 600) return false;
        Slot<T, C> slot = slots.get(normalize(frequency));
        return slot != null && slot.current != null && slot.current.seekSeconds(seconds);
    }

    public synchronized void clearQueue(double frequency) {
        Slot<T, C> slot = slots.get(normalize(frequency));
        if (slot != null) slot.queue.clear();
    }

    public synchronized boolean stop(double frequency) {
        Slot<T, C> slot = slots.get(normalize(frequency));
        if (slot == null) return false;
        boolean wasPlaying = slot.current != null;
        if (slot.currentTrack != null) {
            pushHistory(slot, new QueuedTrack<>(slot.currentTrack, slot.currentContext));
        }
        stopCurrent(slot);
        slot.queue.clear();
        slot.generation = nextGeneration.incrementAndGet();
        return wasPlaying;
    }

    public synchronized void complete(double frequency, long generation, boolean natural) {
        double freq = normalize(frequency);
        Slot<T, C> slot = slots.get(freq);
        if (slot == null || slot.generation != generation) return;
        QueuedTrack<T, C> finished = slot.currentTrack == null
                ? null : new QueuedTrack<>(slot.currentTrack, slot.currentContext);
        slot.current = null;
        slot.currentTrack = null;
        slot.currentContext = null;
        if (natural) {
            if (slot.loopMode == LoopMode.TRACK && finished != null) {
                launch(freq, slot, finished);
                return;
            }
            if (finished != null) {
                pushHistory(slot, finished);
                if (slot.loopMode == LoopMode.QUEUE) {
                    slot.queue.add(finished);
                }
            }
            launchNext(freq, slot);
        }
    }

    public synchronized Optional<T> getCurrentTrack(double frequency) {
        Slot<T, C> slot = slots.get(normalize(frequency));
        return slot == null ? Optional.empty() : Optional.ofNullable(slot.currentTrack);
    }

    public synchronized int getQueueSize(double frequency) {
        Slot<T, C> slot = slots.get(normalize(frequency));
        return slot == null ? 0 : slot.queue.size();
    }

    public synchronized List<T> getQueueTracks(double frequency) {
        Slot<T, C> slot = slots.get(normalize(frequency));
        if (slot == null || slot.queue.isEmpty()) return List.of();
        List<T> tracks = new ArrayList<>(slot.queue.size());
        for (QueuedTrack<T, C> item : slot.queue) {
            tracks.add(item.track());
        }
        return List.copyOf(tracks);
    }

    public synchronized void stopAll() {
        for (Slot<T, C> slot : slots.values()) {
            stopCurrent(slot);
            slot.queue.clear();
            slot.history.clear();
            slot.generation = nextGeneration.incrementAndGet();
        }
        slots.clear();
    }

    private Slot<T, C> slot(double frequency) {
        return slots.computeIfAbsent(normalize(frequency), ignored -> new Slot<>());
    }

    private static <T, C> void pushHistory(Slot<T, C> slot, QueuedTrack<T, C> item) {
        slot.history.push(item);
        while (slot.history.size() > MAX_HISTORY) {
            slot.history.removeLast();
        }
    }

    private boolean launchNext(double frequency, Slot<T, C> slot) {
        while (!slot.queue.isEmpty()) {
            int index = slot.shuffle && slot.queue.size() > 1 ? random.nextInt(slot.queue.size()) : 0;
            QueuedTrack<T, C> next = slot.queue.remove(index);
            if (launch(frequency, slot, next)) return true;
        }
        return false;
    }

    private boolean launch(double frequency, Slot<T, C> slot, QueuedTrack<T, C> queued) {
        long generation = nextGeneration.incrementAndGet();
        slot.generation = generation;
        try {
            PlaybackHandle handle = launcher.launch(frequency, queued.track(), queued.context(), generation);
            if (handle == null) {
                launchFailure.accept(queued.track(), new IllegalStateException("Audio launch returned no playback handle"));
                return false;
            }
            slot.current = handle;
            slot.currentTrack = queued.track();
            slot.currentContext = queued.context();
            return true;
        } catch (Exception e) {
            launchFailure.accept(queued.track(), e);
            return false;
        }
    }

    private static void stopCurrent(Slot<?, ?> slot) {
        if (slot.current != null) slot.current.stop();
        slot.current = null;
        slot.currentTrack = null;
        slot.currentContext = null;
    }

    private static double normalize(double frequency) {
        return RadioNetworkManager.normalizeFreq(frequency);
    }
}
