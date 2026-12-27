package com.radiotowers;

import com.radiotowers.audio.RadioAudioEngine;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class RadioAudioEngineTest {
    @Test
    void naturalCompletionAdvancesAndStaleGenerationIsIgnored() {
        List<String> launched = new ArrayList<>();
        Map<String, Long> generations = new ConcurrentHashMap<>();
        List<FakeHandle> handles = new ArrayList<>();
        RadioAudioEngine<String, String> engine = new RadioAudioEngine<>((frequency, track, context, generation) -> {
            launched.add(track);
            generations.put(track, generation);
            FakeHandle handle = new FakeHandle();
            handles.add(handle);
            return handle;
        }, (track, error) -> fail(error));

        engine.enqueue(98.5, "one", "ctx");
        engine.enqueue(98.5, "two", "ctx");
        assertEquals(1, engine.getQueueSize(98.5));
        engine.complete(98.5, generations.get("one"), true);
        assertEquals("two", engine.getCurrentTrack(98.5).orElseThrow());
        engine.complete(98.5, generations.get("one"), true);
        assertEquals("two", engine.getCurrentTrack(98.5).orElseThrow());
        assertEquals(List.of("one", "two"), launched);
    }

    @Test
    void skipStopAndPlayNowClearOrAdvanceQueue() {
        List<String> launched = new ArrayList<>();
        List<FakeHandle> handles = new ArrayList<>();
        RadioAudioEngine<String, String> engine = new RadioAudioEngine<>((frequency, track, context, generation) -> {
            launched.add(track);
            FakeHandle handle = new FakeHandle();
            handles.add(handle);
            return handle;
        }, (track, error) -> fail(error));

        engine.enqueue(98.5, "one", "");
        engine.enqueue(98.5, "two", "");
        engine.enqueue(98.5, "three", "");
        assertTrue(engine.skip(98.5));
        assertTrue(handles.getFirst().stopped);
        assertEquals("two", engine.getCurrentTrack(98.5).orElseThrow());
        engine.playNow(98.5, "immediate", "");
        assertTrue(handles.get(1).stopped);
        assertEquals("immediate", engine.getCurrentTrack(98.5).orElseThrow());
        assertEquals(0, engine.getQueueSize(98.5));
        assertTrue(engine.stop(98.5));
        assertTrue(handles.get(2).stopped);
        assertTrue(engine.getCurrentTrack(98.5).isEmpty());
    }

    @Test
    void failedLaunchDoesNotBlockLaterQueuedTracks() {
        AtomicInteger failures = new AtomicInteger();
        RadioAudioEngine<String, String> engine = new RadioAudioEngine<>((frequency, track, context, generation) -> {
            if (track.equals("bad")) throw new Exception("decode failed");
            return new FakeHandle();
        }, (track, error) -> failures.incrementAndGet());

        engine.enqueue(98.5, "active", "");
        engine.enqueue(98.5, "bad", "");
        engine.enqueue(98.5, "next", "");
        long activeGeneration = 1;
        engine.complete(98.5, activeGeneration, true);
        assertEquals(1, failures.get());
        assertEquals("next", engine.getCurrentTrack(98.5).orElseThrow());
    }

    @Test
    void pauseResumeAndSeekControlOnlyTheCurrentStationPlayback() {
        Map<Double, FakeHandle> handles = new ConcurrentHashMap<>();
        RadioAudioEngine<String, String> engine = new RadioAudioEngine<>((frequency, track, context, generation) -> {
            FakeHandle handle = new FakeHandle();
            handles.put(frequency, handle);
            return handle;
        }, (track, error) -> fail(error));

        engine.enqueue(98.5, "station-one", "");
        engine.enqueue(99.5, "station-two", "");

        assertTrue(engine.pause(98.5));
        assertFalse(engine.pause(98.5));
        assertTrue(engine.seekSeconds(98.5, -10));
        assertFalse(engine.seekSeconds(98.5, 601));
        assertFalse(engine.pause(100.5));
        assertTrue(engine.resume(98.5));
        assertFalse(handles.get(98.5).paused);
        assertEquals(-10, handles.get(98.5).seekedSeconds);
        assertFalse(handles.get(99.5).paused);
        assertEquals(0, handles.get(99.5).seekedSeconds);
    }

    @Test
    void jumpToQueuedSongReorderRemoveAndHistoryWorkAtWill() {
        List<String> launched = new ArrayList<>();
        RadioAudioEngine<String, String> engine = new RadioAudioEngine<>((frequency, track, context, generation) -> {
            launched.add(track);
            return new FakeHandle();
        }, (track, error) -> fail(error));

        engine.enqueue(98.5, "song-1", "");
        engine.enqueue(98.5, "song-2", "");
        engine.enqueue(98.5, "song-3", "");
        engine.enqueue(98.5, "song-4", "");

        assertEquals(List.of("song-2", "song-3", "song-4"), engine.getQueueTracks(98.5));
        assertTrue(engine.moveQueued(98.5, 2, 0));
        assertEquals(List.of("song-4", "song-2", "song-3"), engine.getQueueTracks(98.5));

        // Saltar directo a song-3 (indice 2) sin pasar por las demas
        assertTrue(engine.playQueuedAt(98.5, 2));
        assertEquals("song-3", engine.getCurrentTrack(98.5).orElseThrow());
        assertEquals(List.of("song-4", "song-2"), engine.getQueueTracks(98.5));
        assertTrue(engine.hasHistory(98.5));

        // Volver a la pista anterior (song-1) pone song-3 al principio de la cola
        assertTrue(engine.previous(98.5));
        assertEquals("song-1", engine.getCurrentTrack(98.5).orElseThrow());
        assertEquals(List.of("song-3", "song-4", "song-2"), engine.getQueueTracks(98.5));

        assertTrue(engine.removeQueuedAt(98.5, 1));
        assertEquals(List.of("song-3", "song-2"), engine.getQueueTracks(98.5));
    }

    @Test
    void loopModesRepeatTrackOrQueueOnNaturalCompletion() {
        Map<String, Long> generations = new ConcurrentHashMap<>();
        RadioAudioEngine<String, String> engine = new RadioAudioEngine<>((frequency, track, context, generation) -> {
            generations.put(track + "#" + generation, generation);
            return new FakeHandle();
        }, (track, error) -> fail(error));

        engine.enqueue(101.1, "alpha", "");
        engine.enqueue(101.1, "beta", "");

        assertEquals(RadioAudioEngine.LoopMode.QUEUE, engine.cycleLoopMode(101.1));
        engine.complete(101.1, 1L, true);
        assertEquals("beta", engine.getCurrentTrack(101.1).orElseThrow());
        assertEquals(List.of("alpha"), engine.getQueueTracks(101.1));

        assertEquals(RadioAudioEngine.LoopMode.TRACK, engine.cycleLoopMode(101.1));
        engine.complete(101.1, 2L, true);
        assertEquals("beta", engine.getCurrentTrack(101.1).orElseThrow());
        assertEquals(List.of("alpha"), engine.getQueueTracks(101.1));
    }

    private static RadioAudioEngine<String, String> seededEngine(Map<String, Long> generations) {
        return new RadioAudioEngine<>((frequency, track, context, generation) -> {
            generations.put(track, generation);
            return new FakeHandle();
        }, (track, error) -> fail(error), new java.util.Random(42));
    }

    @Test
    void shufflePicksQueuedTracksRandomlyButDeterministically() {
        Map<String, Long> genA = new ConcurrentHashMap<>();
        RadioAudioEngine<String, String> a = seededEngine(genA);
        assertFalse(a.isShuffle(98.5));
        a.enqueue(98.5, "now", "");
        for (String track : List.of("q1", "q2", "q3", "q4", "q5")) a.enqueue(98.5, track, "");
        assertTrue(a.toggleShuffle(98.5));
        assertTrue(a.isShuffle(98.5));
        a.complete(98.5, genA.get("now"), true);
        String first = a.getCurrentTrack(98.5).orElseThrow();
        assertTrue(List.of("q1", "q2", "q3", "q4", "q5").contains(first));
        assertEquals(4, a.getQueueSize(98.5));

        // Misma semilla -> misma elección.
        Map<String, Long> genB = new ConcurrentHashMap<>();
        RadioAudioEngine<String, String> b = seededEngine(genB);
        b.enqueue(98.5, "now", "");
        for (String track : List.of("q1", "q2", "q3", "q4", "q5")) b.enqueue(98.5, track, "");
        b.toggleShuffle(98.5);
        b.complete(98.5, genB.get("now"), true);
        assertEquals(first, b.getCurrentTrack(98.5).orElseThrow());

        // Sin shuffle, orden FIFO estricto.
        Map<String, Long> genC = new ConcurrentHashMap<>();
        RadioAudioEngine<String, String> c = seededEngine(genC);
        c.enqueue(98.5, "now", "");
        c.enqueue(98.5, "q1", "");
        c.enqueue(98.5, "q2", "");
        c.complete(98.5, genC.get("now"), true);
        assertEquals("q1", c.getCurrentTrack(98.5).orElseThrow());
    }

    @Test
    void enqueueNextInsertsAtFrontAndPlaysImmediatelyWhenIdle() {
        Map<String, Long> generations = new ConcurrentHashMap<>();
        RadioAudioEngine<String, String> engine = new RadioAudioEngine<>((frequency, track, context, generation) -> {
            generations.put(track, generation);
            return new FakeHandle();
        }, (track, error) -> fail(error));

        engine.enqueueNext(98.5, "first", "");
        assertEquals("first", engine.getCurrentTrack(98.5).orElseThrow());
        engine.enqueue(98.5, "queued-a", "");
        engine.enqueue(98.5, "queued-b", "");
        engine.enqueueNext(98.5, "urgent", "");
        assertEquals(List.of("urgent", "queued-a", "queued-b"),
                engine.getQueueTracks(98.5));
        engine.complete(98.5, generations.get("first"), true);
        assertEquals("urgent", engine.getCurrentTrack(98.5).orElseThrow());
    }

    private static final class FakeHandle implements RadioAudioEngine.PlaybackHandle {
        private boolean stopped;
        private boolean paused;
        private int seekedSeconds;

        @Override
        public void stop() {
            stopped = true;
        }

        @Override
        public boolean pause() {
            if (paused) return false;
            paused = true;
            return true;
        }

        @Override
        public boolean resume() {
            if (!paused) return false;
            paused = false;
            return true;
        }

        @Override
        public boolean seekSeconds(int seconds) {
            seekedSeconds += seconds;
            return true;
        }
    }
}
