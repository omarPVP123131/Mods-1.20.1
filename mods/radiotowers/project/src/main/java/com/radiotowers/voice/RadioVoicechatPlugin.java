package com.radiotowers.voice;

import com.radiotowers.RadioTowersConfig;
import com.radiotowers.RadioTowersMod;
import com.radiotowers.audio.AudioStreamManager;
import com.radiotowers.radio.RadioNetworkManager;
import com.radiotowers.radio.Reception;
import de.maxhenkel.voicechat.api.ForgeVoicechatPlugin;
import de.maxhenkel.voicechat.api.Position;
import de.maxhenkel.voicechat.api.ServerLevel;
import de.maxhenkel.voicechat.api.VoicechatApi;
import de.maxhenkel.voicechat.api.VoicechatConnection;
import de.maxhenkel.voicechat.api.VoicechatPlugin;
import de.maxhenkel.voicechat.api.VoicechatServerApi;
import de.maxhenkel.voicechat.api.VolumeCategory;
import de.maxhenkel.voicechat.api.audiochannel.AudioChannel;
import de.maxhenkel.voicechat.api.audiochannel.LocationalAudioChannel;
import de.maxhenkel.voicechat.api.audiochannel.StaticAudioChannel;
import de.maxhenkel.voicechat.api.events.EventRegistration;
import de.maxhenkel.voicechat.api.events.MicrophonePacketEvent;
import de.maxhenkel.voicechat.api.events.VoicechatServerStartedEvent;
import de.maxhenkel.voicechat.api.events.VoicechatServerStoppedEvent;
import de.maxhenkel.voicechat.api.opus.OpusEncoder;
import de.maxhenkel.voicechat.api.opus.OpusEncoderMode;
import de.maxhenkel.voicechat.api.packets.MicrophonePacket;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

@ForgeVoicechatPlugin
public class RadioVoicechatPlugin implements VoicechatPlugin {
    private static volatile VoicechatApi voicechatApi;
    private static volatile VoicechatServerApi serverApi;
    private static volatile VolumeCategory volumeCategory;
    private static volatile boolean routingInitialized;

    private static final Map<UUID, TrackedStaticChannel> RADIO_CHANNELS = new ConcurrentHashMap<>();
    private static final Map<UUID, TrackedSpeakerChannel> SPEAKER_CHANNELS = new ConcurrentHashMap<>();
    private static final Map<Double, FrequencyRoute> ROUTES = new ConcurrentHashMap<>();

    private record SpeakerRoute(
            RadioNetworkManager.SpeakerNode node,
            Position position,
            boolean hasNearbyPlayers
    ) {}

    private record FrequencyRoute(
            Map<UUID, VoicechatConnection> radioTargets,
            Set<UUID> radioListenerIds,
            List<SpeakerRoute> speakers,
            double speakerRadius,
            double speakerRadiusSq
    ) {}

    private static final class TrackedStaticChannel {
        private final StaticAudioChannel channel;
        private final Map<UUID, VoicechatConnection> activeConnections = new HashMap<>();

        private TrackedStaticChannel(StaticAudioChannel channel) {
            this.channel = channel;
        }

        private boolean syncTargets(Map<UUID, VoicechatConnection> desired, UUID excludePlayer) {
            boolean hadTargets = !activeConnections.isEmpty();

            if (excludePlayer == null && activeConnections.equals(desired)) {
                return hadTargets;
            }

            Iterator<Map.Entry<UUID, VoicechatConnection>> it = activeConnections.entrySet().iterator();
            while (it.hasNext()) {
                Map.Entry<UUID, VoicechatConnection> entry = it.next();
                UUID id = entry.getKey();
                VoicechatConnection next = id.equals(excludePlayer) ? null : desired.get(id);
                if (next == null || next != entry.getValue()) {
                    channel.removeTarget(entry.getValue());
                    it.remove();
                }
            }

            for (Map.Entry<UUID, VoicechatConnection> entry : desired.entrySet()) {
                UUID id = entry.getKey();
                if (id.equals(excludePlayer)) continue;
                VoicechatConnection conn = entry.getValue();
                if (activeConnections.get(id) != conn) {
                    channel.addTarget(conn);
                    activeConnections.put(id, conn);
                }
            }

            if (activeConnections.isEmpty()) {
                if (hadTargets) {
                    channel.flush();
                }
                return false;
            }
            return true;
        }
    }

    private static final class TrackedSpeakerChannel {
        private final LocationalAudioChannel channel;
        private final double frequency;
        private final UUID audioSourceId;
        private final double centerX;
        private final double centerY;
        private final double centerZ;
        private volatile Set<UUID> excludedListeners = Set.of();
        private volatile double radiusSq;
        private volatile float distance;

        private TrackedSpeakerChannel(
                LocationalAudioChannel channel,
                double frequency,
                BlockPos pos,
                UUID audioSourceId,
                double radiusSq,
                float distance
        ) {
            this.channel = channel;
            this.frequency = frequency;
            this.audioSourceId = audioSourceId;
            this.centerX = pos.getX() + 0.5;
            this.centerY = pos.getY() + 0.5;
            this.centerZ = pos.getZ() + 0.5;
            this.radiusSq = radiusSq;
            this.distance = distance;
        }

        private boolean acceptListener(de.maxhenkel.voicechat.api.ServerPlayer vcPlayer) {
            UUID id = vcPlayer.getUuid();
            if (id.equals(audioSourceId) || excludedListeners.contains(id)) return false;
            Position p = vcPlayer.getPosition();
            double dx = p.getX() - centerX;
            double dy = p.getY() - centerY;
            double dz = p.getZ() - centerZ;
            return (dx * dx + dy * dy + dz * dz) <= radiusSq;
        }
    }

    @Override
    public String getPluginId() {
        return RadioTowersMod.MOD_ID;
    }

    @Override
    public void initialize(VoicechatApi api) {
        voicechatApi = api;
        RadioTowersMod.LOGGER.info("Plugin Simple Voice Chat registrado para Radio Towers.");
    }

    @Override
    public void registerEvents(EventRegistration registration) {
        registration.registerEvent(VoicechatServerStartedEvent.class, this::onServerStarted);
        registration.registerEvent(VoicechatServerStoppedEvent.class, this::onServerStopped);
        registration.registerEvent(MicrophonePacketEvent.class, this::onMicrophonePacket);
    }

    private void onServerStarted(VoicechatServerStartedEvent event) {
        clearChannels();
        serverApi = event.getVoicechat();
        voicechatApi = serverApi;
        int[][] icon = new int[16][16];
        volumeCategory = serverApi.volumeCategoryBuilder()
                .setId("radiotowers")
                .setName("Radio Towers")
                .setDescription("Audio transmitido por Radio Towers")
                .setIcon(icon)
                .build();
        serverApi.registerVolumeCategory(volumeCategory);
    }

    private void onServerStopped(VoicechatServerStoppedEvent event) {
        clearChannels();
        VoicechatServerApi api = serverApi;
        if (api != null && volumeCategory != null) api.unregisterVolumeCategory(volumeCategory);
        volumeCategory = null;
        serverApi = null;
    }

    private static void clearChannels() {
        routingInitialized = false;
        ROUTES.clear();
        RADIO_CHANNELS.values().forEach(tracked -> {
            if (tracked != null) {
                synchronized (tracked) {
                    tracked.channel.clearTargets();
                    tracked.channel.flush();
                    tracked.activeConnections.clear();
                }
            }
        });
        RADIO_CHANNELS.clear();
        SPEAKER_CHANNELS.values().forEach(tracked -> {
            if (tracked != null) {
                synchronized (tracked) {
                    tracked.channel.flush();
                }
            }
        });
        SPEAKER_CHANNELS.clear();
    }

    /** Refreshes the thread-safe radio routing snapshot on the Minecraft server thread. */
    public static void refreshRouting(MinecraftServer server) {
        VoicechatServerApi api = serverApi;
        if (api == null || server == null) return;

        if (!RadioNetworkManager.hasAnyListenersOrSpeakers()) {
            if (!ROUTES.isEmpty()) {
                ROUTES.clear();
                for (TrackedStaticChannel tracked : RADIO_CHANNELS.values()) {
                    synchronized (tracked) {
                        tracked.syncTargets(Map.of(), null);
                    }
                }
            }
            routingInitialized = true;
            return;
        }

        double speakerRadius = RadioTowersConfig.SPEAKER_AUDIO_RADIUS.get();
        double speakerRadiusSq = speakerRadius * speakerRadius;
        double nearbyMarginSq = (speakerRadius + 8.0) * (speakerRadius + 8.0);

        Map<Double, Map<UUID, VoicechatConnection>> targetsByFreq = new HashMap<>();
        for (Map.Entry<UUID, Double> entry : RadioNetworkManager.getAllTunedPlayers().entrySet()) {
            UUID listenerId = entry.getKey();
            if (RadioNetworkManager.getPlayerVolume(listenerId) <= 0) continue;
            double freq = normalize(entry.getValue());
            ServerPlayer listener = server.getPlayerList().getPlayer(listenerId);
            if (listener == null) continue;
            if (Reception.find(listener, listener.level().dimension(), listener.blockPosition(), freq).isEmpty()) continue;
            VoicechatConnection conn = api.getConnectionOf(listenerId);
            if (conn == null || !conn.isConnected()) continue;
            targetsByFreq.computeIfAbsent(freq, ignored -> new HashMap<>()).put(listenerId, conn);
        }

        Map<Double, List<SpeakerRoute>> speakersByFreq = new HashMap<>();
        for (RadioNetworkManager.SpeakerNode speaker : RadioNetworkManager.getAllSpeakers()) {
            if (RadioNetworkManager.findNearestTransmitterInRange(
                    speaker.dimension(), speaker.pos(), speaker.frequency()).isEmpty()) continue;
            net.minecraft.server.level.ServerLevel level = server.getLevel(speaker.dimension());
            if (level == null) continue;
            boolean hasNearby = false;
            for (ServerPlayer player : level.players()) {
                if (player.blockPosition().distSqr(speaker.pos()) <= nearbyMarginSq) {
                    VoicechatConnection conn = api.getConnectionOf(player.getUUID());
                    if (conn != null && conn.isConnected()) {
                        hasNearby = true;
                        break;
                    }
                }
            }
            Position pos = api.createPosition(
                    speaker.pos().getX() + 0.5, speaker.pos().getY() + 0.5, speaker.pos().getZ() + 0.5);
            speakersByFreq.computeIfAbsent(speaker.frequency(), ignored -> new ArrayList<>())
                    .add(new SpeakerRoute(speaker, pos, hasNearby));
        }

        Set<Double> activeFreqs = new HashSet<>(targetsByFreq.keySet());
        activeFreqs.addAll(speakersByFreq.keySet());

        ROUTES.keySet().removeIf(freq -> !activeFreqs.contains(freq));
        for (Double freq : activeFreqs) {
            Map<UUID, VoicechatConnection> targets = Map.copyOf(targetsByFreq.getOrDefault(freq, Map.of()));
            List<SpeakerRoute> speakers = List.copyOf(speakersByFreq.getOrDefault(freq, List.of()));
            ROUTES.put(freq, new FrequencyRoute(targets, targets.keySet(), speakers, speakerRadius, speakerRadiusSq));
        }
        routingInitialized = true;
    }

    /** Flushes buffered audio on all channels associated with a frequency after pause/seek/stop. */
    public static void flushFrequency(double frequency) {
        double freq = normalize(frequency);
        TrackedStaticChannel radio = RADIO_CHANNELS.get(RadioNetworkManager.frequencyChannelUuid(freq));
        if (radio != null) {
            synchronized (radio) {
                radio.channel.flush();
            }
        }
        for (TrackedSpeakerChannel speaker : SPEAKER_CHANNELS.values()) {
            if (speaker.audioSourceId == null && Math.abs(speaker.frequency - freq) < 0.05) {
                synchronized (speaker) {
                    speaker.channel.flush();
                }
            }
        }
    }

    private void onMicrophonePacket(MicrophonePacketEvent event) {
        VoicechatServerApi api = serverApi;
        if (api == null) return;
        VoicechatConnection senderConnection = event.getSenderConnection();
        if (senderConnection == null || senderConnection.getPlayer() == null) return;
        if (!(senderConnection.getPlayer().getPlayer() instanceof ServerPlayer sender)) return;

        double micRadius = RadioTowersConfig.STUDIO_MIC_RADIUS.get();
        boolean nearMic = RadioNetworkManager.isNearLiveMic(sender.level().dimension(), sender.blockPosition(), micRadius);
        Optional<RadioNetworkManager.TransmitterNode> studioOpt =
                RadioNetworkManager.findStudioTransmitterNear(sender.level().dimension(), sender.blockPosition(), nearMic ? micRadius * 3.0 : micRadius);
        if (studioOpt.isEmpty()) return;

        RadioNetworkManager.TransmitterNode transmitter = studioOpt.get();
        MicrophonePacket packet = event.getPacket();
        byte[] opusData = packet.getOpusEncodedData();
        if (opusData == null || opusData.length == 0) return;

        MinecraftServer server = sender.getServer();
        if (server == null) return;

        UUID senderId = sender.getUUID();
        AudioStreamManager.notifyVoiceActivity(transmitter.frequency());
        broadcastToListeners(api, server, transmitter.frequency(), senderId, senderId, channel -> channel.send(packet));
    }

    /** Called by the audio stream worker to broadcast one Opus frame on a frequency. */
    public static void broadcastOpusFrame(MinecraftServer server, double frequency, byte[] opusFrame) {
        VoicechatServerApi api = serverApi;
        if (api == null || opusFrame == null || opusFrame.length == 0) return;
        broadcastToListeners(api, server, frequency, null, null, channel -> channel.send(opusFrame));
    }

    private static double normalize(double frequency) {
        return RadioNetworkManager.normalizeFreq(frequency);
    }

    private static TrackedStaticChannel getOrCreateRadioChannel(
            VoicechatServerApi api, double freq, UUID audioSourceId
    ) {
        UUID id = audioSourceId == null
                ? RadioNetworkManager.frequencyChannelUuid(freq)
                : RadioNetworkManager.microphoneChannelUuid(audioSourceId);
        TrackedStaticChannel tracked = RADIO_CHANNELS.compute(id, (key, existing) -> {
            if (existing != null && !existing.channel.isClosed()) {
                return existing;
            }
            StaticAudioChannel channel = api.createStaticAudioChannel(id);
            if (channel == null) return null;
            channel.setBypassGroupIsolation(true);
            channel.setCategory("radiotowers");
            return new TrackedStaticChannel(channel);
        });
        if (tracked != null && RADIO_CHANNELS.size() > 32) {
            RADIO_CHANNELS.entrySet().removeIf(e -> e.getValue() == null || e.getValue().channel.isClosed());
        }
        return tracked;
    }

    private static TrackedSpeakerChannel getOrCreateSpeakerChannel(
            VoicechatServerApi api, MinecraftServer server, double freq, SpeakerRoute speakerRoute,
            UUID audioSourceId, double radius, double radiusSq
    ) {
        RadioNetworkManager.SpeakerNode speaker = speakerRoute.node();
        UUID id = audioSourceId == null ? speaker.channelUuid() : speaker.microphoneChannelUuid(audioSourceId);
        TrackedSpeakerChannel tracked = SPEAKER_CHANNELS.compute(id, (key, existing) -> {
            if (existing != null && !existing.channel.isClosed()) {
                return existing;
            }
            var rawLevel = server.getLevel(speaker.dimension());
            if (rawLevel == null) return null;
            ServerLevel level = api.fromServerLevel(rawLevel);
            if (level == null) return null;
            LocationalAudioChannel channel = api.createLocationalAudioChannel(id, level, speakerRoute.position());
            if (channel == null) return null;
            channel.setCategory("radiotowers");
            float dist = (float) radius;
            channel.setDistance(dist);
            TrackedSpeakerChannel created = new TrackedSpeakerChannel(
                    channel, freq, speaker.pos(), audioSourceId, radiusSq, dist);
            channel.setFilter(created::acceptListener);
            return created;
        });
        if (tracked != null && SPEAKER_CHANNELS.size() > 64) {
            SPEAKER_CHANNELS.entrySet().removeIf(e -> e.getValue() == null || e.getValue().channel.isClosed());
        }
        return tracked;
    }

    private static void broadcastToListeners(
            VoicechatServerApi api, MinecraftServer server, double frequency, UUID excludePlayer, UUID audioSourceId,
            Consumer<AudioChannel> sendAudio
    ) {
        double freq = normalize(frequency);
        FrequencyRoute route = ROUTES.get(freq);
        if (route == null) {
            if (!routingInitialized && server != null) {
                refreshRouting(server);
                route = ROUTES.get(freq);
            }
            if (route == null) return;
        }

        UUID radioChannelId = audioSourceId == null
                ? RadioNetworkManager.frequencyChannelUuid(freq)
                : RadioNetworkManager.microphoneChannelUuid(audioSourceId);

        if (!route.radioTargets().isEmpty() || RADIO_CHANNELS.containsKey(radioChannelId)) {
            TrackedStaticChannel radioChannel = getOrCreateRadioChannel(api, freq, audioSourceId);
            if (radioChannel != null) {
                synchronized (radioChannel) {
                    if (radioChannel.syncTargets(route.radioTargets(), excludePlayer)) {
                        sendAudio.accept(radioChannel.channel);
                    }
                }
            }
        }

        Set<UUID> delivered = route.radioListenerIds();
        for (SpeakerRoute speakerRoute : route.speakers()) {
            if (!speakerRoute.hasNearbyPlayers()) continue;

            TrackedSpeakerChannel speakerChannel = getOrCreateSpeakerChannel(
                    api, server, freq, speakerRoute, audioSourceId, route.speakerRadius(), route.speakerRadiusSq());
            if (speakerChannel == null) continue;

            speakerChannel.excludedListeners = delivered;
            speakerChannel.radiusSq = route.speakerRadiusSq();
            float desiredDistance = (float) route.speakerRadius();
            synchronized (speakerChannel) {
                if (Float.compare(speakerChannel.distance, desiredDistance) != 0) {
                    speakerChannel.distance = desiredDistance;
                    speakerChannel.channel.setDistance(desiredDistance);
                }
                sendAudio.accept(speakerChannel.channel);
            }
        }
    }

    public static OpusEncoder createEncoder() {
        VoicechatServerApi api = serverApi;
        if (api == null) return null;
        OpusEncoder encoder = api.createEncoder(OpusEncoderMode.AUDIO);
        return encoder != null ? encoder : api.createEncoder();
    }

    public static boolean isAvailable() {
        return serverApi != null && voicechatApi != null;
    }

    public static de.maxhenkel.voicechat.api.mp3.Mp3Decoder createMp3Decoder(java.io.InputStream input) throws java.io.IOException {
        VoicechatApi api = voicechatApi;
        if (api == null) throw new java.io.IOException("Simple Voice Chat no está disponible.");
        return api.createMp3Decoder(input);
    }
}
