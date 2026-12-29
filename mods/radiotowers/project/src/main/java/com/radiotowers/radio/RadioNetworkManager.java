package com.radiotowers.radio;

import com.radiotowers.RadioTowersConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public final class RadioNetworkManager {
    public record TransmitterNode(
            ResourceKey<Level> dimension,
            BlockPos pos,
            double frequency,
            double range,
            int antennaHeight,
            boolean hasTip,
            String stationName,
            boolean isRepeater,
            UUID ownerId
    ) {
        public double distanceTo(ResourceKey<Level> otherDim, BlockPos otherPos) {
            if (!dimension.equals(otherDim)) return Double.POSITIVE_INFINITY;
            return Math.sqrt(pos.distSqr(otherPos));
        }

        public boolean inRange(ResourceKey<Level> otherDim, BlockPos otherPos) {
            return distanceTo(otherDim, otherPos) <= range;
        }

        public double signalQuality(ResourceKey<Level> otherDim, BlockPos otherPos) {
            double dist = distanceTo(otherDim, otherPos);
            if (dist > range || range <= 0.0) return 0.0;
            double cleanThreshold = range * RadioTowersConfig.CLEAN_SIGNAL_RATIO.get();
            if (dist <= cleanThreshold) return 1.0;
            return Math.max(0.0, 1.0 - ((dist - cleanThreshold) / Math.max(1.0, range - cleanThreshold)));
        }
    }

    public record SpeakerNode(ResourceKey<Level> dimension, BlockPos pos, double frequency) {
        public UUID channelUuid() {
            return UUID.nameUUIDFromBytes(("rt_spk:" + dimension.location() + ":" + pos.asLong()).getBytes(StandardCharsets.UTF_8));
        }

        public UUID microphoneChannelUuid(UUID speakerId) {
            return UUID.nameUUIDFromBytes(
                    ("rt_mic_spk:" + dimension.location() + ":" + pos.asLong() + ":" + speakerId)
                            .getBytes(StandardCharsets.UTF_8));
        }
    }

    public record MicNode(ResourceKey<Level> dimension, BlockPos pos) {}

    private static final Map<String, TransmitterNode> TRANSMITTERS = new ConcurrentHashMap<>();
    private static final Map<String, java.util.Set<TransmitterNode>> BY_FREQ = new ConcurrentHashMap<>();

    private static String freqBucket(double frequency) {
        return RadioNetworkSavedData.freqKey(frequency);
    }

    private static void indexAdd(TransmitterNode node) {
        BY_FREQ.computeIfAbsent(freqBucket(node.frequency()), k -> ConcurrentHashMap.newKeySet()).add(node);
    }

    private static void indexRemove(TransmitterNode node) {
        String bucket = freqBucket(node.frequency());
        var set = BY_FREQ.get(bucket);
        if (set != null) {
            set.remove(node);
            if (set.isEmpty()) BY_FREQ.remove(bucket, set);
        }
    }
    private static final Map<String, SpeakerNode> SPEAKERS = new ConcurrentHashMap<>();
    private static final Map<String, MicNode> STUDIO_MICS = new ConcurrentHashMap<>();
    private static final Map<UUID, Double> PLAYER_FREQUENCIES = new ConcurrentHashMap<>();
    private static final Map<UUID, Integer> PLAYER_VOLUMES = new ConcurrentHashMap<>();
    private static volatile RadioNetworkSavedData storage;

    private RadioNetworkManager() {}

    static String key(ResourceKey<Level> dim, BlockPos pos) {
        return dim.location() + "@" + pos.asLong();
    }

    /** Loads persisted stations from the overworld SavedData and writes future changes through to it. */
    public static void bindStorage(RadioNetworkSavedData data) {
        if (data == null) return;
        TRANSMITTERS.clear();
        BY_FREQ.clear();
        SPEAKERS.clear();
        STUDIO_MICS.clear();
        for (TransmitterNode node : data.transmitters()) {
            TRANSMITTERS.put(key(node.dimension(), node.pos()), node);
            indexAdd(node);
        }
        for (SpeakerNode node : data.speakers()) {
            SPEAKERS.put(key(node.dimension(), node.pos()), node);
        }
        for (MicNode node : data.studioMics()) {
            STUDIO_MICS.put(key(node.dimension(), node.pos()), node);
        }
        storage = data;
    }

    public static void unbindStorage() {
        storage = null;
    }

    /** UUID determinista por frecuencia para evitar colisiones de flujo Opus en multijugador. */
    public static UUID frequencyChannelUuid(double frequency) {
        return UUID.nameUUIDFromBytes(("rt_freq:" + normalizeFreq(frequency)).getBytes(StandardCharsets.UTF_8));
    }

    public static UUID microphoneChannelUuid(UUID speakerId) {
        return UUID.nameUUIDFromBytes(
                ("rt_mic:" + speakerId).getBytes(StandardCharsets.UTF_8));
    }

    public static void registerOrUpdateTransmitter(
            ResourceKey<Level> dim, BlockPos pos, double frequency,
            double range, int antennaHeight, boolean hasTip, String stationName, boolean isRepeater, UUID ownerId
    ) {
        TransmitterNode node = new TransmitterNode(
                dim, pos.immutable(), normalizeFreq(frequency), range, antennaHeight, hasTip, stationName, isRepeater, ownerId
        );
        TransmitterNode previous = TRANSMITTERS.put(key(dim, pos), node);
        if (previous != null) indexRemove(previous);
        indexAdd(node);
        RadioNetworkSavedData data = storage;
        if (data != null) data.putTransmitter(node);
    }

    public static void removeTransmitter(ResourceKey<Level> dim, BlockPos pos) {
        TransmitterNode removed = TRANSMITTERS.remove(key(dim, pos));
        if (removed != null) indexRemove(removed);
        RadioNetworkSavedData data = storage;
        if (data != null) data.removeTransmitter(dim, pos);
    }

    /** Verifica si una frecuencia ya esta reclamada por otro transmisor distinto (evita secuestro en MP). */
    public static boolean canClaimFrequency(ResourceKey<Level> dim, BlockPos selfPos, double frequency, UUID actorId, boolean isOp) {
        if (isOp) return true;
        double freq = normalizeFreq(frequency);
        for (TransmitterNode node : BY_FREQ.getOrDefault(freqBucket(freq), java.util.Set.of())) {
            if (node.isRepeater()) continue;
            if (node.dimension().equals(dim) && node.pos().equals(selfPos)) continue;
            if (Math.abs(node.frequency() - freq) < 0.05) {
                if (node.ownerId() != null && actorId != null && !node.ownerId().equals(actorId)) {
                    return false;
                }
            }
        }
        return true;
    }

    /** Altavoz registrado mas cercano a una posicion (para el HUD de jugadores no sintonizados). */
    public static Optional<SpeakerNode> findSpeakerNear(ResourceKey<Level> dim, BlockPos pos, double maxDistance) {
        SpeakerNode best = null;
        double bestDistSq = maxDistance * maxDistance;
        for (SpeakerNode node : SPEAKERS.values()) {
            if (!node.dimension().equals(dim)) continue;
            double dSq = node.pos().distSqr(pos);
            if (dSq <= bestDistSq) {
                bestDistSq = dSq;
                best = node;
            }
        }
        return Optional.ofNullable(best);
    }

    public static void registerSpeaker(ResourceKey<Level> dim, BlockPos pos, double frequency) {
        SpeakerNode node = new SpeakerNode(dim, pos.immutable(), normalizeFreq(frequency));
        SPEAKERS.put(key(dim, pos), node);
        RadioNetworkSavedData data = storage;
        if (data != null) data.putSpeaker(node);
    }

    public static void removeSpeaker(ResourceKey<Level> dim, BlockPos pos) {
        SPEAKERS.remove(key(dim, pos));
        RadioNetworkSavedData data = storage;
        if (data != null) data.removeSpeaker(dim, pos);
    }

    public static Collection<SpeakerNode> getAllSpeakers() {
        return SPEAKERS.values();
    }

    public static Collection<SpeakerNode> getSpeakersForFrequency(double frequency) {
        double freq = normalizeFreq(frequency);
        List<SpeakerNode> result = new ArrayList<>();
        for (SpeakerNode s : SPEAKERS.values()) {
            if (Math.abs(s.frequency() - freq) < 0.05) result.add(s);
        }
        result.sort(Comparator.comparing((SpeakerNode s) -> s.dimension().location().toString())
                .thenComparingLong(s -> s.pos().asLong()));
        return result;
    }

    public static void registerStudioMic(ResourceKey<Level> dim, BlockPos pos) {
        MicNode node = new MicNode(dim, pos.immutable());
        STUDIO_MICS.put(key(dim, pos), node);
        RadioNetworkSavedData data = storage;
        if (data != null) data.putStudioMic(node);
    }

    public static void removeStudioMic(ResourceKey<Level> dim, BlockPos pos) {
        STUDIO_MICS.remove(key(dim, pos));
        RadioNetworkSavedData data = storage;
        if (data != null) data.removeStudioMic(dim, pos);
    }

    public static boolean isNearLiveMic(ResourceKey<Level> dim, BlockPos pos, double maxDistance) {
        if (STUDIO_MICS.isEmpty()) return false;
        double maxSq = maxDistance * maxDistance;
        for (MicNode mic : STUDIO_MICS.values()) {
            if (mic.dimension().equals(dim) && mic.pos().distSqr(pos) <= maxSq) {
                return true;
            }
        }
        return false;
    }

    public static Collection<TransmitterNode> getActiveTransmitters() {
        List<TransmitterNode> result = new ArrayList<>(TRANSMITTERS.values());
        result.sort(Comparator.comparing((TransmitterNode n) -> n.dimension().location().toString())
                .thenComparingLong(n -> n.pos().asLong())
                .thenComparingDouble(TransmitterNode::frequency));
        return Collections.unmodifiableList(result);
    }

    public static Optional<TransmitterNode> findParentTransmitter(ResourceKey<Level> dim, BlockPos pos, double frequency) {
        return findParentNode(dim, pos, frequency, null);
    }

    public static Optional<TransmitterNode> findParentNode(
            ResourceKey<Level> dim, BlockPos pos, double frequency, BlockPos excludedPos
    ) {
        double freq = normalizeFreq(frequency);
        TransmitterNode best = null;
        double bestDist = Double.POSITIVE_INFINITY;
        for (TransmitterNode node : BY_FREQ.getOrDefault(freqBucket(freq), java.util.Set.of())) {
            if ((excludedPos == null || !node.pos().equals(excludedPos))
                    && Math.abs(node.frequency() - freq) < 0.05 && node.inRange(dim, pos)) {
                double d = node.distanceTo(dim, pos);
                if (d < bestDist || (d == bestDist && best != null && node.pos().asLong() < best.pos().asLong())) {
                    bestDist = d;
                    best = node;
                }
            }
        }
        return Optional.ofNullable(best);
    }

    public static Optional<TransmitterNode> findNearestTransmitterInRange(ResourceKey<Level> dim, BlockPos pos, double frequency) {
        double freq = normalizeFreq(frequency);
        TransmitterNode best = null;
        double bestDistSq = Double.POSITIVE_INFINITY;
        for (TransmitterNode node : BY_FREQ.getOrDefault(freqBucket(freq), java.util.Set.of())) {
            if (!node.dimension().equals(dim)) continue;
            if (Math.abs(node.frequency() - freq) >= 0.05) continue;
            double distSq = node.pos().distSqr(pos);
            double range = node.range();
            if (distSq <= range * range && (distSq < bestDistSq || (distSq == bestDistSq && best != null && node.pos().asLong() < best.pos().asLong()))) {
                bestDistSq = distSq;
                best = node;
            }
        }
        return Optional.ofNullable(best);
    }

    public static Optional<TransmitterNode> findStudioTransmitterNear(ResourceKey<Level> dim, BlockPos pos, double maxDistance) {
        if (TRANSMITTERS.isEmpty()) return Optional.empty();
        TransmitterNode best = null;
        double bestDistSq = maxDistance * maxDistance;
        for (TransmitterNode node : TRANSMITTERS.values()) {
            if (node.isRepeater() || !node.dimension().equals(dim)) continue;
            double dSq = node.pos().distSqr(pos);
            if (dSq < bestDistSq || (dSq == bestDistSq && best != null && node.pos().asLong() < best.pos().asLong())) {
                bestDistSq = dSq;
                best = node;
            }
        }
        return Optional.ofNullable(best);
    }

    public static boolean hasAnyListenersOrSpeakers() {
        return !PLAYER_FREQUENCIES.isEmpty() || !SPEAKERS.isEmpty();
    }

    public static void tunePlayer(UUID playerId, double frequency) {
        PLAYER_FREQUENCIES.put(playerId, normalizeFreq(frequency));
    }

    public static void untunePlayer(UUID playerId) {
        PLAYER_FREQUENCIES.remove(playerId);
    }

    public static void onPlayerDisconnect(UUID playerId) {
        PLAYER_FREQUENCIES.remove(playerId);
        PLAYER_VOLUMES.remove(playerId);
    }

    public static Optional<Double> getPlayerFrequency(UUID playerId) {
        return Optional.ofNullable(PLAYER_FREQUENCIES.get(playerId));
    }

    public static void setPlayerVolume(UUID playerId, int volume) {
        PLAYER_VOLUMES.put(playerId, Math.max(0, Math.min(100, volume)));
    }

    public static int getPlayerVolume(UUID playerId) {
        return PLAYER_VOLUMES.getOrDefault(playerId, 100);
    }

    public static Map<UUID, Double> getAllTunedPlayers() {
        return Collections.unmodifiableMap(PLAYER_FREQUENCIES);
    }

    public static double normalizeFreq(double frequency) {
        if (!Double.isFinite(frequency)) return 98.5;
        return Math.round(Math.max(88.0, Math.min(108.0, frequency)) * 10.0) / 10.0;
    }

    public static void clear() {
        storage = null;
        TRANSMITTERS.clear();
        BY_FREQ.clear();
        SPEAKERS.clear();
        STUDIO_MICS.clear();
        PLAYER_FREQUENCIES.clear();
        PLAYER_VOLUMES.clear();
    }
}
