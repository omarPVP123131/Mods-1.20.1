package com.radiotowers.radio;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Persistent station directory stored in the overworld's {@code data/radiotowers_network.dat}.
 * It keeps transmitters, repeaters (registered as transmitter nodes), speaker boxes and studio
 * microphones across server restarts and chunk unloads.
 */
public final class RadioNetworkSavedData extends SavedData {
    public static final String DATA_NAME = "radiotowers_network";
    private static final int FORMAT_VERSION = 2;

    /** Entrada de una playlist guardada por frecuencia (destino + título visible). */
    public record PlaylistEntry(String target, String label) {}

    public static final int MAX_PLAYLIST_TRACKS = 512;

    private final Map<String, RadioNetworkManager.TransmitterNode> transmitters = new ConcurrentHashMap<>();
    private final Map<String, RadioNetworkManager.SpeakerNode> speakers = new ConcurrentHashMap<>();
    private final Map<String, RadioNetworkManager.MicNode> studioMics = new ConcurrentHashMap<>();
    private final Map<String, List<PlaylistEntry>> playlists = new ConcurrentHashMap<>();

    public RadioNetworkSavedData() {
    }

    public static RadioNetworkSavedData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(
                new SavedData.Factory<>(RadioNetworkSavedData::new, RadioNetworkSavedData::load),
                DATA_NAME
        );
    }

    public static RadioNetworkSavedData load(CompoundTag tag, HolderLookup.Provider registries) {
        RadioNetworkSavedData data = new RadioNetworkSavedData();
        if (tag.contains("Transmitters", Tag.TAG_LIST)) {
            ListTag list = tag.getList("Transmitters", Tag.TAG_COMPOUND);
            for (int i = 0; i < list.size(); i++) {
                CompoundTag entry = list.getCompound(i);
                ResourceKey<Level> dimension = readDimension(entry);
                if (dimension == null || !entry.contains("Pos")) continue;
                BlockPos pos = BlockPos.of(entry.getLong("Pos"));
                UUID owner = entry.hasUUID("OwnerId") ? entry.getUUID("OwnerId") : null;
                RadioNetworkManager.TransmitterNode node = new RadioNetworkManager.TransmitterNode(
                        dimension,
                        pos,
                        RadioNetworkManager.normalizeFreq(entry.getDouble("Frequency")),
                        entry.getDouble("Range"),
                        Math.max(0, entry.getInt("AntennaHeight")),
                        entry.getBoolean("HasTip"),
                        entry.getString("StationName"),
                        entry.getBoolean("IsRepeater"),
                        owner
                );
                data.transmitters.put(RadioNetworkManager.key(dimension, pos), node);
            }
        }
        if (tag.contains("Speakers", Tag.TAG_LIST)) {
            ListTag list = tag.getList("Speakers", Tag.TAG_COMPOUND);
            for (int i = 0; i < list.size(); i++) {
                CompoundTag entry = list.getCompound(i);
                ResourceKey<Level> dimension = readDimension(entry);
                if (dimension == null || !entry.contains("Pos")) continue;
                BlockPos pos = BlockPos.of(entry.getLong("Pos"));
                RadioNetworkManager.SpeakerNode node = new RadioNetworkManager.SpeakerNode(
                        dimension,
                        pos,
                        RadioNetworkManager.normalizeFreq(entry.getDouble("Frequency"))
                );
                data.speakers.put(RadioNetworkManager.key(dimension, pos), node);
            }
        }
        if (tag.contains("StudioMics", Tag.TAG_LIST)) {
            ListTag list = tag.getList("StudioMics", Tag.TAG_COMPOUND);
            for (int i = 0; i < list.size(); i++) {
                CompoundTag entry = list.getCompound(i);
                ResourceKey<Level> dimension = readDimension(entry);
                if (dimension == null || !entry.contains("Pos")) continue;
                BlockPos pos = BlockPos.of(entry.getLong("Pos"));
                RadioNetworkManager.MicNode node = new RadioNetworkManager.MicNode(dimension, pos);
                data.studioMics.put(RadioNetworkManager.key(dimension, pos), node);
            }
        }
        if (tag.contains("Playlists", Tag.TAG_LIST)) {
            ListTag list = tag.getList("Playlists", Tag.TAG_COMPOUND);
            for (int i = 0; i < list.size(); i++) {
                CompoundTag entry = list.getCompound(i);
                String key = entry.getString("Key");
                if (key == null || key.isBlank()) continue;
                List<PlaylistEntry> tracks = new ArrayList<>();
                if (entry.contains("Tracks", Tag.TAG_LIST)) {
                    ListTag trackList = entry.getList("Tracks", Tag.TAG_COMPOUND);
                    for (int j = 0; j < trackList.size() && tracks.size() < MAX_PLAYLIST_TRACKS; j++) {
                        CompoundTag track = trackList.getCompound(j);
                        String target = track.getString("Target");
                        if (target == null || target.isBlank()) continue;
                        String label = track.getString("Label");
                        tracks.add(new PlaylistEntry(target, label == null ? "" : label));
                    }
                }
                if (!tracks.isEmpty()) data.playlists.put(key, List.copyOf(tracks));
            }
        }
        return data;
    }

    private static ResourceKey<Level> readDimension(CompoundTag entry) {
        ResourceLocation location = ResourceLocation.tryParse(entry.getString("Dim"));
        if (location == null) return null;
        return ResourceKey.create(Registries.DIMENSION, location);
    }

    public List<RadioNetworkManager.TransmitterNode> transmitters() {
        return sortedValues(transmitters);
    }

    public List<RadioNetworkManager.SpeakerNode> speakers() {
        return sortedValues(speakers);
    }

    public List<RadioNetworkManager.MicNode> studioMics() {
        return sortedValues(studioMics);
    }

    private static <T> List<T> sortedValues(Map<String, T> map) {
        List<String> keys = new ArrayList<>(map.keySet());
        keys.sort(Comparator.naturalOrder());
        List<T> values = new ArrayList<>(keys.size());
        for (String key : keys) {
            T value = map.get(key);
            if (value != null) values.add(value);
        }
        return values;
    }

    public synchronized void putTransmitter(RadioNetworkManager.TransmitterNode node) {
        RadioNetworkManager.TransmitterNode previous =
                transmitters.put(RadioNetworkManager.key(node.dimension(), node.pos()), node);
        if (!node.equals(previous)) setDirty();
    }

    public synchronized void removeTransmitter(ResourceKey<Level> dim, BlockPos pos) {
        if (transmitters.remove(RadioNetworkManager.key(dim, pos)) != null) setDirty();
    }

    public synchronized void putSpeaker(RadioNetworkManager.SpeakerNode node) {
        RadioNetworkManager.SpeakerNode previous =
                speakers.put(RadioNetworkManager.key(node.dimension(), node.pos()), node);
        if (!node.equals(previous)) setDirty();
    }

    public synchronized void removeSpeaker(ResourceKey<Level> dim, BlockPos pos) {
        if (speakers.remove(RadioNetworkManager.key(dim, pos)) != null) setDirty();
    }

    public synchronized void putStudioMic(RadioNetworkManager.MicNode node) {
        RadioNetworkManager.MicNode previous =
                studioMics.put(RadioNetworkManager.key(node.dimension(), node.pos()), node);
        if (!node.equals(previous)) setDirty();
    }

    public synchronized void removeStudioMic(ResourceKey<Level> dim, BlockPos pos) {
        if (studioMics.remove(RadioNetworkManager.key(dim, pos)) != null) setDirty();
    }

    /** Clave de playlist: frecuencia normalizada con un decimal (98.5). */
    public static String playlistKey(double frequency) {
        return String.format(java.util.Locale.ROOT, "%.1f", RadioNetworkManager.normalizeFreq(frequency));
    }

    public synchronized void savePlaylist(double frequency, List<PlaylistEntry> tracks) {
        String key = playlistKey(frequency);
        List<PlaylistEntry> clean = new ArrayList<>();
        if (tracks != null) {
            for (PlaylistEntry track : tracks) {
                if (clean.size() >= MAX_PLAYLIST_TRACKS) break;
                if (track == null || track.target() == null || track.target().isBlank()) continue;
                String label = track.label() == null ? "" : track.label();
                clean.add(new PlaylistEntry(track.target().trim(), label));
            }
        }
        if (clean.isEmpty()) {
            removePlaylistInternal(key);
            return;
        }
        List<PlaylistEntry> previous = playlists.put(key, List.copyOf(clean));
        if (!clean.equals(previous)) setDirty();
    }

    public List<PlaylistEntry> getPlaylist(double frequency) {
        List<PlaylistEntry> saved = playlists.get(playlistKey(frequency));
        return saved == null ? List.of() : saved;
    }

    public synchronized boolean deletePlaylist(double frequency) {
        return removePlaylistInternal(playlistKey(frequency));
    }

    private boolean removePlaylistInternal(String key) {
        if (playlists.remove(key) != null) {
            setDirty();
            return true;
        }
        return false;
    }

    /** Frecuencias con playlist guardada, ordenadas. */
    public List<Double> playlistFrequencies() {
        List<Double> Frequencies = new ArrayList<>();
        for (String key : playlists.keySet()) {
            try {
                Frequencies.add(Double.parseDouble(key));
            } catch (NumberFormatException ignored) {
            }
        }
        Frequencies.sort(Double::compareTo);
        return Frequencies;
    }

    public int playlistSize(double frequency) {
        List<PlaylistEntry> saved = playlists.get(playlistKey(frequency));
        return saved == null ? 0 : saved.size();
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putInt("Version", FORMAT_VERSION);

        ListTag transmitterList = new ListTag();
        for (RadioNetworkManager.TransmitterNode node : transmitters()) {
            CompoundTag entry = new CompoundTag();
            entry.putString("Dim", node.dimension().location().toString());
            entry.putLong("Pos", node.pos().asLong());
            entry.putDouble("Frequency", node.frequency());
            entry.putDouble("Range", node.range());
            entry.putInt("AntennaHeight", node.antennaHeight());
            entry.putBoolean("HasTip", node.hasTip());
            entry.putString("StationName", node.stationName());
            entry.putBoolean("IsRepeater", node.isRepeater());
            if (node.ownerId() != null) entry.putUUID("OwnerId", node.ownerId());
            transmitterList.add(entry);
        }
        tag.put("Transmitters", transmitterList);

        ListTag speakerList = new ListTag();
        for (RadioNetworkManager.SpeakerNode node : speakers()) {
            CompoundTag entry = new CompoundTag();
            entry.putString("Dim", node.dimension().location().toString());
            entry.putLong("Pos", node.pos().asLong());
            entry.putDouble("Frequency", node.frequency());
            speakerList.add(entry);
        }
        tag.put("Speakers", speakerList);

        ListTag micList = new ListTag();
        for (RadioNetworkManager.MicNode node : studioMics()) {
            CompoundTag entry = new CompoundTag();
            entry.putString("Dim", node.dimension().location().toString());
            entry.putLong("Pos", node.pos().asLong());
            micList.add(entry);
        }
        tag.put("StudioMics", micList);

        List<String> playlistKeys = new ArrayList<>(playlists.keySet());
        playlistKeys.sort(String::compareTo);
        ListTag playlistList = new ListTag();
        for (String key : playlistKeys) {
            CompoundTag entry = new CompoundTag();
            entry.putString("Key", key);
            ListTag trackList = new ListTag();
            for (PlaylistEntry track : playlists.getOrDefault(key, List.of())) {
                CompoundTag trackTag = new CompoundTag();
                trackTag.putString("Target", track.target());
                trackTag.putString("Label", track.label());
                trackList.add(trackTag);
            }
            entry.put("Tracks", trackList);
            playlistList.add(entry);
        }
        tag.put("Playlists", playlistList);
        return tag;
    }
}
