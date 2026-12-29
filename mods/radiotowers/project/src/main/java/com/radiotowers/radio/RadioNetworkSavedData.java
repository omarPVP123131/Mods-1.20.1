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
import java.util.Collections;
import java.util.LinkedHashMap;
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
    private static final int FORMAT_VERSION = 5;

    /** Entrada de una playlist guardada por frecuencia (destino + título visible). */
    public record PlaylistEntry(String target, String label) {}

    public static final int MAX_PLAYLIST_TRACKS = 512;
    public static final int MAX_RECENT_TRACKS = 8;

    private final Map<String, RadioNetworkManager.TransmitterNode> transmitters = new ConcurrentHashMap<>();
    private final Map<String, RadioNetworkManager.SpeakerNode> speakers = new ConcurrentHashMap<>();
    private final Map<String, RadioNetworkManager.MicNode> studioMics = new ConcurrentHashMap<>();
    private final Map<String, List<PlaylistEntry>> playlists = new ConcurrentHashMap<>();
    private final Map<String, String> playlistNames = new ConcurrentHashMap<>();
    private final Map<String, List<PlaylistEntry>> recents = new ConcurrentHashMap<>();
    private final Map<String, List<Double>> recentStations = new ConcurrentHashMap<>();
    private final Map<String, Map<String, Integer>> stationVolumes = new ConcurrentHashMap<>();

    public RadioNetworkSavedData() {
    }

    public List<Double> getRecentStations(UUID playerId) {
        return recentStations.getOrDefault(playerId.toString(), List.of());
    }

    /** Memoria de escucha: registra la sintonia reciente (max 8, sin duplicados) y, si
     *  applyStoredVolume, reaplica el volumen guardado para esa emisora. Nunca lanza. */
    public static void recordTuned(MinecraftServer server, UUID playerId, double frequency, boolean applyStoredVolume) {
        try {
            RadioNetworkSavedData data = get(server);
            double freq = RadioNetworkManager.normalizeFreq(frequency);
            String key = playerId.toString();
            List<Double> current = new ArrayList<>(data.recentStations.getOrDefault(key, List.of()));
            current.removeIf(fv -> Math.abs(fv - freq) < 0.05);
            current.add(0, freq);
            while (current.size() > 8) current.remove(current.size() - 1);
            data.recentStations.put(key, List.copyOf(current));
            if (applyStoredVolume) {
                Integer stored = data.stationVolumes.getOrDefault(key, Map.of()).get(freqKey(freq));
                if (stored != null) RadioNetworkManager.setPlayerVolume(playerId, stored);
            }
            data.setDirty();
        } catch (RuntimeException ignored) {
        }
    }

    /** Guarda el volumen (>0) asociado a la frecuencia actual del jugador. El 0 (mute) no se guarda. */
    public static void recordVolume(MinecraftServer server, UUID playerId, int volume) {
        if (volume <= 0) return;
        try {
            var tuned = RadioNetworkManager.getPlayerFrequency(playerId);
            if (tuned.isEmpty()) return;
            RadioNetworkSavedData data = get(server);
            Map<String, Integer> inner = data.stationVolumes.computeIfAbsent(playerId.toString(),
                    k -> Collections.synchronizedMap(new LinkedHashMap<>()));
            synchronized (inner) {
                inner.put(freqKey(tuned.get()), volume);
                while (inner.size() > 24) {
                    var it = inner.keySet().iterator();
                    if (!it.hasNext()) break;
                    it.next();
                    it.remove();
                }
            }
            data.setDirty();
        } catch (RuntimeException ignored) {
        }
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
                String rawKey = entry.getString("Key");
                if (rawKey == null || rawKey.isBlank()) continue;
                double freq;
                try {
                    freq = Double.parseDouble(rawKey.trim());
                } catch (NumberFormatException ignored) {
                    continue;
                }
                String display = sanitizePlaylistName(entry.getString("Name"));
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
                if (!tracks.isEmpty()) {
                    String mapKey = playlistMapKey(freqKey(freq), display);
                    data.playlists.put(mapKey, List.copyOf(tracks));
                    data.playlistNames.put(mapKey, display);
                }
            }
        }
        if (tag.contains("Recents", Tag.TAG_LIST)) {
            ListTag list = tag.getList("Recents", Tag.TAG_COMPOUND);
            for (int i = 0; i < list.size(); i++) {
                CompoundTag entry = list.getCompound(i);
                String freqRaw = entry.getString("Freq");
                if (freqRaw == null || freqRaw.isBlank()) continue;
                double freq;
                try {
                    freq = Double.parseDouble(freqRaw.trim());
                } catch (NumberFormatException ignored) {
                    continue;
                }
                List<PlaylistEntry> tracks = new ArrayList<>();
                if (entry.contains("Tracks", Tag.TAG_LIST)) {
                    ListTag trackList = entry.getList("Tracks", Tag.TAG_COMPOUND);
                    for (int j = 0; j < trackList.size() && tracks.size() < MAX_RECENT_TRACKS; j++) {
                        CompoundTag track = trackList.getCompound(j);
                        String target = track.getString("Target");
                        if (target == null || target.isBlank()) continue;
                        String label = track.getString("Label");
                        tracks.add(new PlaylistEntry(target, label == null ? "" : label));
                    }
                }
                if (!tracks.isEmpty()) {
                    data.recents.put(freqKey(freq), List.copyOf(tracks));
                }
            }
        }
        if (tag.contains("RecentStations", Tag.TAG_LIST)) {
            ListTag list = tag.getList("RecentStations", Tag.TAG_COMPOUND);
            for (int i = 0; i < list.size(); i++) {
                CompoundTag entry = list.getCompound(i);
                String player = entry.getString("Player");
                ListTag freqs = entry.getList("Freqs", Tag.TAG_DOUBLE);
                List<Double> values = new ArrayList<>();
                for (int j = 0; j < freqs.size() && values.size() < 8; j++) {
                    values.add(freqs.getDouble(j));
                }
                if (player != null && !player.isBlank() && !values.isEmpty()) {
                    data.recentStations.put(player, List.copyOf(values));
                }
            }
        }
        if (tag.contains("StationVolumes", Tag.TAG_LIST)) {
            ListTag list = tag.getList("StationVolumes", Tag.TAG_COMPOUND);
            for (int i = 0; i < list.size(); i++) {
                CompoundTag entry = list.getCompound(i);
                String player = entry.getString("Player");
                CompoundTag vols = entry.getCompound("Volumes");
                Map<String, Integer> inner = new ConcurrentHashMap<>();
                for (String freq : vols.getAllKeys()) {
                    inner.put(freq, vols.getInt(freq));
                }
                if (player != null && !player.isBlank() && !inner.isEmpty()) {
                    data.stationVolumes.put(player, inner);
                }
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

    /** Frecuencia normalizada con un decimal (98.5): clave base de las playlists. */
    public static String freqKey(double frequency) {
        return String.format(java.util.Locale.ROOT, "%.1f", RadioNetworkManager.normalizeFreq(frequency));
    }

    /** Nombre visible válido para una playlist: recortado, saneado y máximo 24 caracteres. */
    public static String sanitizePlaylistName(String raw) {
        if (raw == null) return "";
        String cleaned = raw.strip()
                .replaceAll("[^\\p{L}\\p{N} _-]", "_")
                .replaceAll("\\s+", " ")
                .strip();
        if (cleaned.length() > 24) cleaned = cleaned.substring(0, 24).strip();
        return cleaned;
    }

    private static String playlistMapKey(String freqKey, String displayName) {
        return freqKey + "|" + (displayName == null ? "" : displayName.toLowerCase(java.util.Locale.ROOT));
    }

    public synchronized void savePlaylist(double frequency, String name, List<PlaylistEntry> tracks) {
        String display = sanitizePlaylistName(name);
        String key = playlistMapKey(freqKey(frequency), display);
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
        playlistNames.put(key, display);
        if (!clean.equals(previous)) setDirty();
    }

    public List<PlaylistEntry> getPlaylist(double frequency, String name) {
        String key = playlistMapKey(freqKey(frequency), sanitizePlaylistName(name));
        List<PlaylistEntry> saved = playlists.get(key);
        return saved == null ? List.of() : saved;
    }

    public synchronized boolean deletePlaylist(double frequency, String name) {
        return removePlaylistInternal(playlistMapKey(freqKey(frequency), sanitizePlaylistName(name)));
    }

    private boolean removePlaylistInternal(String key) {
        boolean removed = playlists.remove(key) != null;
        playlistNames.remove(key);
        if (removed) setDirty();
        return removed;
    }

    /** Resumen de una playlist guardada (frecuencia, nombre visible y tamaño). */
    public record PlaylistInfo(double frequency, String name, int size) {}

    /** Todas las playlists guardadas, ordenadas por frecuencia y nombre (la predeterminada primero). */
    public List<PlaylistInfo> listPlaylists() {
        List<PlaylistInfo> result = new ArrayList<>();
        for (String key : playlists.keySet()) {
            int sep = key.indexOf('|');
            if (sep < 0) continue;
            try {
                double freq = Double.parseDouble(key.substring(0, sep));
                String display = playlistNames.getOrDefault(key, "");
                result.add(new PlaylistInfo(freq, display, playlists.getOrDefault(key, List.of()).size()));
            } catch (NumberFormatException ignored) {
            }
        }
        result.sort(java.util.Comparator.comparingDouble(PlaylistInfo::frequency)
                .thenComparing(info -> info.name().toLowerCase(java.util.Locale.ROOT)));
        return result;
    }

    /** Recientes de una frecuencia (más reciente primero). */
    public List<PlaylistEntry> getRecent(double frequency) {
        return recents.getOrDefault(freqKey(frequency), List.of());
    }

    /** Registra una reproducción en los recientes (deduplicado, tope MAX_RECENT_TRACKS). */
    public synchronized void addRecent(double frequency, String target, String label) {
        if (target == null || target.isBlank()) return;
        String clean = target.trim();
        List<PlaylistEntry> current = new ArrayList<>(getRecent(frequency));
        current.removeIf(entry -> entry.target().equals(clean));
        current.add(0, new PlaylistEntry(clean, label == null ? "" : label.trim()));
        while (current.size() > MAX_RECENT_TRACKS) current.remove(current.size() - 1);
        recents.put(freqKey(frequency), List.copyOf(current));
        setDirty();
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
            int sep = key.indexOf('|');
            if (sep < 0) continue;
            CompoundTag entry = new CompoundTag();
            entry.putString("Key", key.substring(0, sep));
            entry.putString("Name", playlistNames.getOrDefault(key, ""));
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

        ListTag recentList = new ListTag();
        for (Map.Entry<String, List<PlaylistEntry>> recentEntry : recents.entrySet()) {
            CompoundTag entry = new CompoundTag();
            entry.putString("Freq", recentEntry.getKey());
            ListTag trackList = new ListTag();
            for (PlaylistEntry track : recentEntry.getValue()) {
                CompoundTag trackTag = new CompoundTag();
                trackTag.putString("Target", track.target());
                trackTag.putString("Label", track.label());
                trackList.add(trackTag);
            }
            entry.put("Tracks", trackList);
            recentList.add(entry);
        }
        tag.put("Recents", recentList);

        ListTag recentStationsList = new ListTag();
        for (Map.Entry<String, List<Double>> recentStationEntry : recentStations.entrySet()) {
            CompoundTag entry = new CompoundTag();
            entry.putString("Player", recentStationEntry.getKey());
            ListTag freqs = new ListTag();
            for (Double freqValue : recentStationEntry.getValue()) {
                freqs.add(net.minecraft.nbt.DoubleTag.valueOf(freqValue));
            }
            entry.put("Freqs", freqs);
            recentStationsList.add(entry);
        }
        tag.put("RecentStations", recentStationsList);

        ListTag stationVolumesList = new ListTag();
        for (Map.Entry<String, Map<String, Integer>> volumeEntry : stationVolumes.entrySet()) {
            CompoundTag entry = new CompoundTag();
            entry.putString("Player", volumeEntry.getKey());
            CompoundTag vols = new CompoundTag();
            for (Map.Entry<String, Integer> stationVolume : volumeEntry.getValue().entrySet()) {
                vols.putInt(stationVolume.getKey(), stationVolume.getValue());
            }
            entry.put("Volumes", vols);
            stationVolumesList.add(entry);
        }
        tag.put("StationVolumes", stationVolumesList);
        return tag;
    }
}
