package com.radiotowers.network;

import com.radiotowers.RadioTowersConfig;
import com.radiotowers.audio.AudioStreamManager;
import com.radiotowers.audio.RadioAudioEngine;
import com.radiotowers.blockentity.RadioReceiverBlockEntity;
import com.radiotowers.blockentity.RadioTransmitterBlockEntity;
import com.radiotowers.client.ClientScreenOpener;
import com.radiotowers.item.RemoteControlItem;
import com.radiotowers.registry.ModItems;
import com.radiotowers.item.RequestTicketItem;
import com.radiotowers.radio.RadioNetworkManager;
import com.radiotowers.radio.RadioNetworkSavedData;
import com.radiotowers.radio.Reception;
import com.radiotowers.util.RadioText;
import com.radiotowers.voice.RadioVoicechatPlugin;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class ModNetworking {
    private record OpenScreenContext(OpenRadioScreenPayload.Mode mode, BlockPos pos) {}

    private static final Map<UUID, OpenScreenContext> OPEN_SCREENS = new ConcurrentHashMap<>();
    private static int stateTickCounter = 0;

    private ModNetworking() {}

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("6");
        registrar.playToClient(StationDirectoryPayload.TYPE, StationDirectoryPayload.STREAM_CODEC, ModNetworking::handleDirectory);
        registrar.playToClient(OpenRadioScreenPayload.TYPE, OpenRadioScreenPayload.STREAM_CODEC, ModNetworking::handleOpenScreen);
        registrar.playToClient(LocalAudioFilesPayload.TYPE, LocalAudioFilesPayload.STREAM_CODEC, ModNetworking::handleLocalAudioFiles);
        registrar.playToClient(StationStatePayload.TYPE, StationStatePayload.STREAM_CODEC, ModNetworking::handleStationState);
        registrar.playToClient(StationSearchPayload.TYPE, StationSearchPayload.STREAM_CODEC, ModNetworking::handleStationSearch);
        registrar.playToServer(RadioActionPayload.TYPE, RadioActionPayload.STREAM_CODEC, ModNetworking::handleRadioAction);
    }

    public static void trackAndPushScreen(ServerPlayer player, OpenRadioScreenPayload.Mode mode, BlockPos pos) {
        OPEN_SCREENS.put(player.getUUID(), new OpenScreenContext(mode, pos.immutable()));
        pushState(player);
    }

    public static void onPlayerDisconnect(UUID playerId) {
        OPEN_SCREENS.remove(playerId);
        hudSignatures.remove(playerId);
        hudSentMs.remove(playerId);
    }

    public static void clearOpenScreens() {
        OPEN_SCREENS.clear();
    }

    public static void tickOpenScreens(MinecraftServer server) {
        stateTickCounter++;
        if (stateTickCounter < 20) return;
        stateTickCounter = 0;
        if (!OPEN_SCREENS.isEmpty()) {
            for (UUID playerId : List.copyOf(OPEN_SCREENS.keySet())) {
                ServerPlayer player = server.getPlayerList().getPlayer(playerId);
                if (player == null) {
                    OPEN_SCREENS.remove(playerId);
                    continue;
                }
                pushState(player);
            }
        }
        tickHudStates(server);
    }

    private static final Map<UUID, String> hudSignatures = new java.util.HashMap<>();
    private static final Map<UUID, Long> hudSentMs = new java.util.HashMap<>();

    /** Firma barata del estado visible del HUD; si no cambio y paso <3s se salta el envio
     *  (ahorra Reception.find + construir/serializar el payload en reposo/pausa).
     *  Latido a los 3s: el cliente descarta estados de mas de 10s (margen anti-parpadeo con lag). */
    private static boolean hudUnchanged(ServerPlayer player, double freq) {
        long now = System.currentTimeMillis();
        var pos = player.blockPosition();
        String signature = freq + "|" + AudioStreamManager.getActiveLabel(freq)
                + "|" + AudioStreamManager.isPaused(freq)
                + "|" + AudioStreamManager.getQueueSize(freq)
                + "|" + AudioStreamManager.getPositionSeconds(freq)
                + "|" + AudioStreamManager.getDurationSeconds(freq)
                + "|" + RadioNetworkManager.getPlayerVolume(player.getUUID())
                + "|" + player.level().dimension().location()
                + "|" + (pos.getX() >> 4) + "," + (pos.getY() >> 4) + "," + (pos.getZ() >> 4);
        UUID id = player.getUUID();
        Long lastSent = hudSentMs.get(id);
        if (signature.equals(hudSignatures.get(id)) && lastSent != null && now - lastSent < 3000) {
            return true;
        }
        hudSignatures.put(id, signature);
        hudSentMs.put(id, now);
        return false;
    }

    /** Empuja el estado de "ahora suena" a los jugadores sin pantalla abierta (alimenta el HUD):
     *  sintonizados (su emisora), junto a un altavoz (la de ese altavoz) o llevando la radio
     *  portatil/sintetizador encima (tarjeta visible aunque no este sintonizada). */
    private static void tickHudStates(MinecraftServer server) {
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (OPEN_SCREENS.containsKey(player.getUUID())) continue;
            Optional<Double> tuned = RadioNetworkManager.getPlayerFrequency(player.getUUID());
            if (tuned.isPresent()) {
                if (!hudUnchanged(player, tuned.get())) sendHudState(player, tuned.get(), true);
                continue;
            }
            Optional<RadioNetworkManager.SpeakerNode> speaker = RadioNetworkManager.findSpeakerNear(
                    player.level().dimension(), player.blockPosition(), 4.0);
            if (speaker.isPresent()) {
                double freq = speaker.get().frequency();
                if (!hudUnchanged(player, freq)) sendHudState(player, freq, true);
            } else if (player.getInventory().hasAnyMatching(stack -> stack.is(ModItems.PORTABLE_RADIO.get())
                    || stack.is(ModItems.DIMENSIONAL_SYNTHESIZER.get()))) {
                if (!hudUnchanged(player, 98.5)) sendHudState(player, 98.5, false);
            }
        }
    }

    private static long listenersCacheSecond = -1;
    private static final Map<String, Integer> listenersCache = new java.util.HashMap<>();

    /** Oyentes en una frecuencia, cacheado por segundo: el HUD pide el estado cada segundo
     *  para cada jugador sintonizado y sin esto cada llamada recorria a todos los jugadores. */
    private static int countListeners(ServerPlayer viewer, double freq) {
        if (viewer.getServer() == null) return 0;
        String key = RadioNetworkSavedData.freqKey(freq);
        long second = System.currentTimeMillis() / 1000;
        synchronized (listenersCache) {
            if (second != listenersCacheSecond) {
                listenersCacheSecond = second;
                listenersCache.clear();
            }
            Integer cached = listenersCache.get(key);
            if (cached != null) return cached;
        }
        long n = viewer.getServer().getPlayerList().getPlayers().stream()
                .filter(p -> RadioNetworkManager.getPlayerFrequency(p.getUUID())
                        .map(f2 -> Math.abs(f2 - freq) < 0.05).orElse(false))
                .count();
        synchronized (listenersCache) {
            listenersCache.put(key, (int) n);
        }
        return (int) n;
    }

    private static void sendHudState(ServerPlayer player, double freq, boolean powered) {
        var sigOpt = powered
                ? Reception.find(player, player.level().dimension(), player.blockPosition(), freq)
                : Optional.<Reception.Signal>empty();
        StationStatePayload.Link link = sigOpt.map(sig -> {
            if (sig.dimensional()) return StationStatePayload.Link.DIMENSIONAL;
            return sig.node().isRepeater() ? StationStatePayload.Link.REPEATER : StationStatePayload.Link.TOWER;
        }).orElse(StationStatePayload.Link.NONE);
        PacketDistributor.sendToPlayer(player, new StationStatePayload(
                freq,
                powered,
                sigOpt.map(s -> s.node().stationName()).orElseGet(() -> RadioText.str("message.radiotowers.status.no_signal")),
                sigOpt.isPresent() ? AudioStreamManager.getActiveLabel(freq) : "",
                sigOpt.isPresent() && AudioStreamManager.isPaused(freq),
                sigOpt.isPresent() ? java.util.Collections.nCopies(AudioStreamManager.getQueueSize(freq), "") : List.of(),
                sigOpt.map(Reception.Signal::quality).orElse(0.0),
                sigOpt.map(Reception.Signal::distance).orElse(0),
                link,
                0,
                sigOpt.map(s -> s.node().antennaHeight()).orElse(0),
                sigOpt.map(s -> s.node().hasTip()).orElse(false),
                sigOpt.map(s -> s.node().range()).orElse(0.0),
                AudioStreamManager.getLoopMode(freq).ordinal(),
                AudioStreamManager.hasHistory(freq),
                false,
                sigOpt.isPresent() ? AudioStreamManager.getLastError(freq) : "",
                sigOpt.isPresent() ? (int) Math.max(0, AudioStreamManager.getPositionSeconds(freq)) : 0,
                sigOpt.isPresent() ? (int) AudioStreamManager.getDurationSeconds(freq) : -1,
                AudioStreamManager.isShuffle(freq),
                List.of(),
                RadioNetworkManager.getPlayerVolume(player.getUUID()),
                List.of(),
                countListeners(player, freq)
        ));
    }

    /** Recientes codificados como destino + \u0001 + etiqueta para viajar en el estado. */
    private static List<String> recentLabels(ServerPlayer player, double freq) {
        try {
            return RadioNetworkSavedData.get(player.getServer()).getRecent(freq).stream()
                    .map(e -> e.target() + "\u0001" + e.label()).toList();
        } catch (RuntimeException ignored) {
            return List.of();
        }
    }

    /** Avisa a DJ/operadores cuando llega una petición nueva a una estación. */
    public static void notifyRequestArrived(MinecraftServer server, double freq, String playerName, String target) {
        if (server == null) return;
        double nf = RadioNetworkManager.normalizeFreq(freq);
        java.util.Set<UUID> notified = new java.util.HashSet<>();
        try {
            for (var node : RadioNetworkSavedData.get(server).transmitters()) {
                if (node.ownerId() != null && RadioNetworkManager.normalizeFreq(node.frequency()) == nf) {
                    notified.add(node.ownerId());
                }
            }
        } catch (RuntimeException ignored) {
        }
        for (ServerPlayer online : server.getPlayerList().getPlayers()) {
            if (online.hasPermissions(2)) notified.add(online.getUUID());
        }
        Component msg = RadioText.radio("message.radiotowers.request.dj_notice", playerName, target);
        for (UUID id : notified) {
            ServerPlayer targetPlayer = server.getPlayerList().getPlayer(id);
            if (targetPlayer == null) continue;
            targetPlayer.displayClientMessage(msg, true);
            targetPlayer.playNotifySound(SoundEvents.NOTE_BLOCK_PLING.value(), SoundSource.MASTER, 0.8F, 1.8F);
        }
    }

    public static void pushState(ServerPlayer player) {
        OpenScreenContext ctx = OPEN_SCREENS.get(player.getUUID());
        if (ctx == null) return;

        if (ctx.mode() == OpenRadioScreenPayload.Mode.TRANSMITTER) {
            Optional<RadioTransmitterBlockEntity> txOpt = resolveControllableTransmitter(player, ctx.pos());
            if (txOpt.isEmpty()) {
                OPEN_SCREENS.remove(player.getUUID());
                return;
            }
            RadioTransmitterBlockEntity tx = txOpt.get();
            double freq = tx.getFrequency();
            int energyPct = (int) Math.round(tx.getEnergyStored() * 100.0 / Math.max(1, tx.getMaxEnergyStored()));
            boolean isRemote = !withinReach(player, ctx.pos())
                    || !tx.getLevel().dimension().equals(player.level().dimension());
            StationStatePayload.Link link = !tx.getLevel().dimension().equals(player.level().dimension())
                    ? StationStatePayload.Link.DIMENSIONAL
                    : StationStatePayload.Link.TOWER;

            PacketDistributor.sendToPlayer(player, new StationStatePayload(
                    freq,
                    tx.isPowered(),
                    tx.getStationName(),
                    AudioStreamManager.getActiveLabel(freq),
                    AudioStreamManager.isPaused(freq),
                    AudioStreamManager.getQueueLabels(freq),
                    1.0,
                    isRemote && tx.getLevel().dimension().equals(player.level().dimension())
                            ? (int) Math.round(Math.sqrt(player.blockPosition().distSqr(tx.getBlockPos())))
                            : (link == StationStatePayload.Link.DIMENSIONAL ? -1 : 0),
                    link,
                    energyPct,
                    tx.getAntennaHeight(),
                    tx.hasTip(),
                    tx.getRange(),
                    AudioStreamManager.getLoopMode(freq).ordinal(),
                    AudioStreamManager.hasHistory(freq),
                    isRemote,
                    AudioStreamManager.getLastError(freq),
                    (int) Math.max(0, AudioStreamManager.getPositionSeconds(freq)),
                    (int) AudioStreamManager.getDurationSeconds(freq),
                    AudioStreamManager.isShuffle(freq),
                    AudioStreamManager.getPendingRequestLabels(freq),
                    100,
                    recentLabels(player, freq),
                    countListeners(player, freq)
            ));
            return;
        }

        double freq;
        boolean powered;
        BlockPos checkPos;
        if (ctx.mode() == OpenRadioScreenPayload.Mode.RECEIVER
                && withinReach(player, ctx.pos())
                && player.level().getBlockEntity(ctx.pos()) instanceof RadioReceiverBlockEntity rx) {
            freq = rx.getFrequency();
            powered = rx.isPowered();
            checkPos = ctx.pos();
        } else {
            Optional<Double> tuned = RadioNetworkManager.getPlayerFrequency(player.getUUID());
            freq = tuned.orElse(98.5);
            powered = tuned.isPresent();
            checkPos = player.blockPosition();
        }

        Optional<Reception.Signal> sigOpt = Reception.find(player, player.level().dimension(), checkPos, freq);
        StationStatePayload.Link link = sigOpt.map(sig -> {
            if (sig.dimensional()) return StationStatePayload.Link.DIMENSIONAL;
            return sig.node().isRepeater() ? StationStatePayload.Link.REPEATER : StationStatePayload.Link.TOWER;
        }).orElse(StationStatePayload.Link.NONE);

        PacketDistributor.sendToPlayer(player, new StationStatePayload(
                freq,
                powered,
                sigOpt.map(s -> s.node().stationName()).orElseGet(() -> RadioText.str("message.radiotowers.status.no_signal")),
                sigOpt.isPresent() ? AudioStreamManager.getActiveLabel(freq) : "",
                sigOpt.isPresent() && AudioStreamManager.isPaused(freq),
                sigOpt.isPresent() ? AudioStreamManager.getQueueLabels(freq) : List.of(),
                sigOpt.map(Reception.Signal::quality).orElse(0.0),
                sigOpt.map(Reception.Signal::distance).orElse(0),
                link,
                0,
                sigOpt.map(s -> s.node().antennaHeight()).orElse(0),
                sigOpt.map(s -> s.node().hasTip()).orElse(false),
                sigOpt.map(s -> s.node().range()).orElse(0.0),
                AudioStreamManager.getLoopMode(freq).ordinal(),
                AudioStreamManager.hasHistory(freq),
                false,
                sigOpt.isPresent() ? AudioStreamManager.getLastError(freq) : "",
                sigOpt.isPresent() ? (int) Math.max(0, AudioStreamManager.getPositionSeconds(freq)) : 0,
                sigOpt.isPresent() ? (int) AudioStreamManager.getDurationSeconds(freq) : -1,
                AudioStreamManager.isShuffle(freq),
                List.of(),
                RadioNetworkManager.getPlayerVolume(player.getUUID()),
                List.of(),
                countListeners(player, freq)
        ));
    }

    private static void handleDirectory(StationDirectoryPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (FMLEnvironment.dist == Dist.CLIENT) {
                ClientScreenOpener.openDirectory(payload);
            }
        });
    }

    private static void handleOpenScreen(OpenRadioScreenPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (FMLEnvironment.dist == Dist.CLIENT) {
                ClientScreenOpener.open(payload);
            }
        });
    }

    private static void handleLocalAudioFiles(LocalAudioFilesPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (FMLEnvironment.dist == Dist.CLIENT) {
                ClientScreenOpener.updateLocalAudio(payload.pos(), payload.files());
            }
        });
    }

    private static void handleStationSearch(StationSearchPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (FMLEnvironment.dist == Dist.CLIENT) {
                ClientScreenOpener.showSearchResults(payload);
            }
        });
    }

    private static String truncateText(String text, int max) {
        if (text == null) return "";
        return text.length() > max ? text.substring(0, max) : text;
    }

    private static void handleStationState(StationStatePayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (FMLEnvironment.dist == Dist.CLIENT) {
                ClientScreenOpener.updateStationState(payload);
            }
        });
    }

    private static void sendMediaFeedback(ServerPlayer player, Component message) {
        player.displayClientMessage(RadioText.radio(message), true);
    }

    private static void sendMediaFeedback(ServerPlayer player, String key, Object... args) {
        player.displayClientMessage(RadioText.radio(key, args), true);
    }

    private static void handleRadioAction(RadioActionPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)) return;

            switch (payload.action()) {
                case SCREEN_CLOSED -> {
                    OPEN_SCREENS.remove(player.getUUID());
                }
                case OPEN_REQUEST_TICKET -> {
                    RequestTicketItem.openForPlayer(player);
                }
                case OPEN_REMOTE_CONSOLE -> {
                    RemoteControlItem.openFirstLinkedConsole(player);
                }
                case OPEN_PORTABLE -> {
                    var openMode = Reception.hasSynthesizer(player)
                            ? OpenRadioScreenPayload.Mode.DIMENSIONAL
                            : OpenRadioScreenPayload.Mode.PORTABLE;
                    Optional<Double> currentFreq = RadioNetworkManager.getPlayerFrequency(player.getUUID());
                    double openFreq = currentFreq.orElse(98.5);
                    boolean openPowered = currentFreq.isPresent();
                    int openVol = RadioNetworkManager.getPlayerVolume(player.getUUID());
                    Optional<Reception.Signal> openSig = Reception.find(
                            player, player.level().dimension(), player.blockPosition(), openFreq);
                    PacketDistributor.sendToPlayer(player, new OpenRadioScreenPayload(
                            openMode,
                            BlockPos.ZERO,
                            openFreq,
                            openPowered,
                            openSig.map(s -> s.node().antennaHeight()).orElse(0),
                            openSig.map(s -> s.node().hasTip()).orElse(false),
                            openSig.map(s -> s.node().range()).orElse(0.0),
                            openSig.map(s -> s.quality()).orElse(0.0),
                            openVol,
                            0,
                            0,
                            AudioStreamManager.getQueueSize(openFreq),
                            openSig.map(s -> s.distance()).orElse(0),
                            openSig.map(s -> s.node().isRepeater()).orElse(false),
                            openSig.map(s -> s.node().stationName())
                                    .orElseGet(() -> RadioText.str("message.radiotowers.status.no_signal")),
                            AudioStreamManager.getActiveLabel(openFreq),
                            List.of()
                    ));
                    trackAndPushScreen(player, openMode, BlockPos.ZERO);
                }
                case UPDATE_TRANSMITTER -> {
                    Optional<RadioTransmitterBlockEntity> txOpt = resolveControllableTransmitter(player, payload.pos());
                    if (txOpt.isPresent()) {
                        RadioTransmitterBlockEntity tx = txOpt.get();
                        boolean isOp = player.hasPermissions(2);
                        tx.setOwnerIdIfAbsent(player.getUUID());
                        if (!RadioPolicy.canEditTransmitter(tx.getOwnerId(), player.getUUID(), isOp)) {
                            player.displayClientMessage(RadioText.error("message.radiotowers.error.not_owner"), true);
                            return;
                        }
                        double frequency = RadioNetworkManager.normalizeFreq(payload.frequency());
                        if (!RadioPolicy.canUseFrequency(frequency, RadioTowersConfig.EMERGENCY_FREQUENCY.get(), isOp)) {
                            player.displayClientMessage(RadioText.error("message.radiotowers.error.emergency_only"), true);
                            return;
                        }
                        if (tx.getLevel() != null && !RadioNetworkManager.canClaimFrequency(
                                tx.getLevel().dimension(), payload.pos(), frequency, player.getUUID(), isOp)) {
                            player.displayClientMessage(RadioText.error("message.radiotowers.error.frequency_occupied"), true);
                            return;
                        }
                        tx.setFrequency(frequency);
                        tx.setStationName(payload.text());
                        tx.setPowered(payload.powered());
                        RadioVoicechatPlugin.refreshRouting(player.getServer());
                        pushState(player);
                    }
                }
                case UPDATE_RECEIVER -> {
                    if (withinReach(player, payload.pos())
                            && player.level().getBlockEntity(payload.pos()) instanceof RadioReceiverBlockEntity rx) {
                        rx.setFrequency(payload.frequency());
                        rx.setVolume(payload.volume());
                        rx.setPowered(payload.powered());
                        if (payload.powered()) {
                            RadioNetworkManager.tunePlayer(player.getUUID(), rx.getFrequency());
                            RadioNetworkSavedData.recordTuned(player.getServer(), player.getUUID(), rx.getFrequency(), false);
                            RadioNetworkManager.setPlayerVolume(player.getUUID(), rx.getVolume());
                        } else {
                            RadioNetworkManager.untunePlayer(player.getUUID());
                        }
                        RadioVoicechatPlugin.refreshRouting(player.getServer());
                        pushState(player);
                    }
                }
                case SET_VOLUME -> {
                    if (payload.volume() >= 0) RadioNetworkManager.setPlayerVolume(player.getUUID(), payload.volume());
                    RadioNetworkSavedData.recordVolume(player.getServer(), player.getUUID(), payload.volume());
                    RadioVoicechatPlugin.refreshRouting(player.getServer());
                    pushState(player);
                }
                case UPDATE_PORTABLE -> {
                    if (payload.volume() >= 0) RadioNetworkManager.setPlayerVolume(player.getUUID(), payload.volume());
                    if (payload.powered()) {
                        RadioNetworkManager.tunePlayer(player.getUUID(), payload.frequency());
                        RadioNetworkSavedData.recordTuned(player.getServer(), player.getUUID(), payload.frequency(), payload.volume() < 0);
                        if (payload.volume() >= 0) {
                            RadioNetworkSavedData.recordVolume(player.getServer(), player.getUUID(), payload.volume());
                        }
                    } else {
                        RadioNetworkManager.untunePlayer(player.getUUID());
                    }
                    RadioVoicechatPlugin.refreshRouting(player.getServer());
                    pushState(player);
                }
                case PLAY_LOCAL -> {
                    RadioTransmitterBlockEntity tx = authorizedMediaTransmitter(player, payload);
                    if (tx == null) return;
                    sendMediaFeedback(player, AudioStreamManager.startImmediate(player.getServer(), tx.getFrequency(), false, payload.text()));
                    pushState(player);
                }
                case STREAM_YOUTUBE -> {
                    RadioTransmitterBlockEntity tx = authorizedMediaTransmitter(player, payload);
                    if (tx == null) return;
                    sendMediaFeedback(player, AudioStreamManager.startImmediate(player.getServer(), tx.getFrequency(), true, payload.text()));
                    pushState(player);
                }
                case ENQUEUE_MEDIA -> {
                    RadioTransmitterBlockEntity tx = authorizedMediaTransmitter(player, payload);
                    if (tx == null) return;
                    sendMediaFeedback(player, AudioStreamManager.enqueue(player.getServer(), tx.getFrequency(), payload.text()));
                    pushState(player);
                }
                case ENQUEUE_ALL_LOCAL -> {
                    RadioTransmitterBlockEntity tx = authorizedMediaTransmitter(player, payload);
                    if (tx == null) return;
                    String rawFilter = payload.text() == null ? "" : payload.text();
                    int folderSep = rawFilter.indexOf('\u0001');
                    String folderFilter = folderSep >= 0 ? rawFilter.substring(0, folderSep) : null;
                    String filter = (folderSep >= 0 ? rawFilter.substring(folderSep + 1) : rawFilter)
                            .trim().toLowerCase(Locale.ROOT);
                    List<String> files = AudioStreamManager.listLocalAudioFiles().stream()
                            .filter(f -> {
                                int slash = f.lastIndexOf('/');
                                String parent = slash > 0 ? f.substring(0, slash) : "";
                                return (folderFilter == null || parent.equalsIgnoreCase(folderFilter))
                                        && (filter.isEmpty() || f.toLowerCase(Locale.ROOT).contains(filter));
                            })
                            .toList();
                    sendMediaFeedback(player, AudioStreamManager.enqueueAllLocal(player.getServer(), tx.getFrequency(), files));
                    pushState(player);
                }
                case PLAY_QUEUE_INDEX -> {
                    RadioTransmitterBlockEntity tx = authorizedMediaTransmitter(player, payload);
                    if (tx == null) return;
                    boolean ok = AudioStreamManager.playQueuedAt(player.getServer(), tx.getFrequency(), payload.volume());
                    if (ok) {
                        String current = AudioStreamManager.getActiveLabel(tx.getFrequency());
                        player.displayClientMessage(RadioText.radio("message.radiotowers.status.playing", current, formatFrequency(tx.getFrequency())), true);
                    } else {
                        player.displayClientMessage(RadioText.error("message.radiotowers.error.queue_track_unavailable"), true);
                    }
                    pushState(player);
                }
                case REMOVE_QUEUE_INDEX -> {
                    RadioTransmitterBlockEntity tx = authorizedMediaTransmitter(player, payload);
                    if (tx == null) return;
                    boolean removed = AudioStreamManager.removeQueuedAt(tx.getFrequency(), payload.volume());
                    player.displayClientMessage(removed
                            ? RadioText.radio("message.radiotowers.status.queue_removed")
                            : RadioText.error("message.radiotowers.error.queue_remove_failed"), true);
                    pushState(player);
                }
                case MOVE_QUEUE_UP -> {
                    RadioTransmitterBlockEntity tx = authorizedMediaTransmitter(player, payload);
                    if (tx == null) return;
                    int idx = payload.volume();
                    AudioStreamManager.moveQueued(tx.getFrequency(), idx, idx - 1);
                    pushState(player);
                }
                case MOVE_QUEUE_DOWN -> {
                    RadioTransmitterBlockEntity tx = authorizedMediaTransmitter(player, payload);
                    if (tx == null) return;
                    int idx = payload.volume();
                    AudioStreamManager.moveQueued(tx.getFrequency(), idx, idx + 1);
                    pushState(player);
                }
                case PREVIOUS_MEDIA -> {
                    RadioTransmitterBlockEntity tx = authorizedMediaTransmitter(player, payload);
                    if (tx == null) return;
                    boolean ok = AudioStreamManager.previous(player.getServer(), tx.getFrequency());
                    player.displayClientMessage(ok
                            ? RadioText.radio("message.radiotowers.status.previous_track")
                            : RadioText.radio("message.radiotowers.status.no_history"), true);
                    pushState(player);
                }
                case CYCLE_LOOP -> {
                    RadioTransmitterBlockEntity tx = authorizedMediaTransmitter(player, payload);
                    if (tx == null) return;
                    RadioAudioEngine.LoopMode mode = AudioStreamManager.cycleLoopMode(tx.getFrequency());
                    String key = switch (mode) {
                        case NONE -> "message.radiotowers.status.loop_off";
                        case QUEUE -> "message.radiotowers.status.loop_queue";
                        case TRACK -> "message.radiotowers.status.loop_track";
                    };
                    player.displayClientMessage(RadioText.radio(key), true);
                    pushState(player);
                }
                case TOGGLE_SHUFFLE -> {
                    RadioTransmitterBlockEntity tx = authorizedMediaTransmitter(player, payload);
                    if (tx == null) return;
                    boolean shuffle = AudioStreamManager.toggleShuffle(tx.getFrequency());
                    player.displayClientMessage(RadioText.radio(shuffle
                            ? "message.radiotowers.status.shuffle_on"
                            : "message.radiotowers.status.shuffle_off"), true);
                    pushState(player);
                }
                case SEARCH_VIDEOS -> {
                    RadioTransmitterBlockEntity tx = authorizedMediaTransmitter(player, payload);
                    if (tx == null) return;
                    String query = payload.text() == null ? "" : payload.text().trim();
                    if (query.isEmpty()) return;
                    BlockPos searchPos = tx.getBlockPos();
                    var searchServer = player.getServer();
                    java.util.concurrent.CompletableFuture.supplyAsync(() -> {
                                try {
                                    return AudioStreamManager.resolveSearchResults(query);
                                } catch (Exception e) {
                                    throw new java.util.concurrent.CompletionException(e);
                                }
                            })
                            .whenComplete((entries, failure) -> searchServer.execute(() -> {
                                if (failure != null) {
                                    Throwable cause = failure.getCause();
                                    String detail = cause == null ? "?" : String.valueOf(cause.getMessage());
                                    player.displayClientMessage(RadioText.error("message.radiotowers.error.search_failed", detail), true);
                                    return;
                                }
                                if (entries == null || entries.isEmpty()) {
                                    player.displayClientMessage(RadioText.error("message.radiotowers.error.search_none", query), true);
                                    return;
                                }
                                List<StationSearchPayload.SearchEntry> results = new ArrayList<>();
                                for (var entry : entries) {
                                    if (results.size() >= StationSearchPayload.MAX_RESULTS) break;
                                    results.add(new StationSearchPayload.SearchEntry(
                                            truncateText(entry.url(), 256),
                                            truncateText(entry.title(), 128),
                                            (int) Math.max(-1, Math.min(Integer.MAX_VALUE, entry.durationSeconds())),
                                            truncateText(entry.uploader(), 128)));
                                }
                                PacketDistributor.sendToPlayer(player,
                                        new StationSearchPayload(searchPos, truncateText(query, 200), results));
                            }));
                }
                case PLAY_NEXT_MEDIA -> {
                    RadioTransmitterBlockEntity tx = authorizedMediaTransmitter(player, payload);
                    if (tx == null) return;
                    sendMediaFeedback(player, AudioStreamManager.enqueueNext(player.getServer(), tx.getFrequency(), payload.text()));
                    pushState(player);
                }
                case SEARCH_YOUTUBE -> {
                    RadioTransmitterBlockEntity tx = authorizedMediaTransmitter(player, payload);
                    if (tx == null) return;
                    String query = payload.text() == null ? "" : payload.text().trim();
                    sendMediaFeedback(player, AudioStreamManager.startImmediate(
                            player.getServer(), tx.getFrequency(), true, "ytsearch5:" + query));
                    pushState(player);
                }
                case APPROVE_REQUEST -> {
                    RadioTransmitterBlockEntity tx = authorizedMediaTransmitter(player, payload);
                    if (tx == null) return;
                    var approved = AudioStreamManager.approveRequestAt(player.getServer(), tx.getFrequency(), 1);
                    if (approved.isPresent()) {
                        player.displayClientMessage(RadioText.radio(
                                "command.radiotowers.request.approved", 1, approved.get()), true);
                    } else {
                        player.displayClientMessage(RadioText.error(
                                "command.radiotowers.requests.empty", formatFrequency(tx.getFrequency())), true);
                    }
                    pushState(player);
                }
                case DENY_REQUEST -> {
                    RadioTransmitterBlockEntity tx = authorizedMediaTransmitter(player, payload);
                    if (tx == null) return;
                    var denied = AudioStreamManager.denyRequestAt(tx.getFrequency(), 1);
                    if (denied.isPresent()) {
                        player.displayClientMessage(RadioText.radio(
                                "command.radiotowers.request.denied", 1, denied.get()), true);
                    } else {
                        player.displayClientMessage(RadioText.error(
                                "command.radiotowers.requests.empty", formatFrequency(tx.getFrequency())), true);
                    }
                    pushState(player);
                }
                case SUBMIT_REQUEST -> {
                    var tuned = RadioNetworkManager.getPlayerFrequency(player.getUUID());
                    if (tuned.isEmpty()) {
                        player.displayClientMessage(RadioText.error(
                                "command.radiotowers.request.need_tuned"), true);
                        return;
                    }
                    var result = AudioStreamManager.submitRequest(
                            player.getServer(), player.getName().getString(), tuned.get(), payload.text());
                    player.displayClientMessage(result.ok()
                            ? RadioText.radio(result.message())
                            : RadioText.error(result.message()), true);
                    if (result.ok() && !result.autoAccepted()) {
                        notifyRequestArrived(player.getServer(), tuned.get(),
                                player.getName().getString(), payload.text());
                    }
                }
                case CLEAR_QUEUE -> {
                    RadioTransmitterBlockEntity tx = authorizedMediaTransmitter(player, payload);
                    if (tx == null) return;
                    AudioStreamManager.clearQueue(tx.getFrequency());
                    player.displayClientMessage(RadioText.radio("message.radiotowers.status.queue_cleared"), true);
                    pushState(player);
                }
                case SKIP_MEDIA -> {
                    RadioTransmitterBlockEntity tx = authorizedMediaTransmitter(player, payload);
                    if (tx == null) return;
                    boolean skipped = AudioStreamManager.skip(player.getServer(), tx.getFrequency());
                    player.displayClientMessage(RadioText.radio(skipped
                            ? "message.radiotowers.status.skipped"
                            : "message.radiotowers.status.no_more_tracks"), true);
                    pushState(player);
                }
                case STOP_MEDIA -> {
                    RadioTransmitterBlockEntity tx = authorizedMediaTransmitter(player, payload);
                    if (tx == null) return;
                    boolean stopped = AudioStreamManager.stop(tx.getFrequency());
                    player.displayClientMessage(stopped
                            ? RadioText.radio("message.radiotowers.status.stopped")
                            : RadioText.radio("message.radiotowers.error.no_active_audio"), true);
                    pushState(player);
                }
                case PAUSE_MEDIA -> {
                    RadioTransmitterBlockEntity tx = authorizedMediaTransmitter(player, payload);
                    if (tx == null) return;
                    boolean paused = AudioStreamManager.pause(tx.getFrequency());
                    player.displayClientMessage(paused
                            ? RadioText.radio("message.radiotowers.status.paused")
                            : RadioText.radio("message.radiotowers.error.nothing_to_pause"), true);
                    pushState(player);
                }
                case RESUME_MEDIA -> {
                    RadioTransmitterBlockEntity tx = authorizedMediaTransmitter(player, payload);
                    if (tx == null) return;
                    boolean resumed = AudioStreamManager.resume(tx.getFrequency());
                    player.displayClientMessage(resumed
                            ? RadioText.radio("message.radiotowers.status.resumed")
                            : RadioText.radio("message.radiotowers.error.not_paused"), true);
                    pushState(player);
                }
                case REWIND_MEDIA, FORWARD_MEDIA -> {
                    RadioTransmitterBlockEntity tx = authorizedMediaTransmitter(player, payload);
                    if (tx == null) return;
                    boolean back = payload.action() == RadioActionPayload.Action.REWIND_MEDIA;
                    int seconds = back ? -10 : 10;
                    boolean sought = AudioStreamManager.seek(tx.getFrequency(), seconds);
                    player.displayClientMessage(RadioText.radio(sought
                            ? (back ? "message.radiotowers.status.seek_back" : "message.radiotowers.status.seek_forward")
                            : "message.radiotowers.error.no_active_seek"), true);
                    pushState(player);
                }
                case OPEN_DIRECTORY -> {
                    double emergencyFreq = RadioTowersConfig.EMERGENCY_FREQUENCY.get();
                    boolean hasSynth = Reception.hasSynthesizer(player);
                    ResourceKey<Level> playerDim = player.level().dimension();
                    List<StationDirectoryPayload.Entry> entries = new ArrayList<>();
                    for (RadioNetworkManager.TransmitterNode node : RadioNetworkManager.getActiveTransmitters()) {
                        boolean inLocalRange = node.inRange(playerDim, player.blockPosition());
                        if (!inLocalRange && !hasSynth) continue;
                        if (!inLocalRange && node.isRepeater()) continue; // Evitar ruido de repetidores lejanos con sintetizador
                        boolean isCrossDim = !node.dimension().equals(playerDim);
                        int dist = isCrossDim ? -1 : (int) Math.round(node.distanceTo(playerDim, player.blockPosition()));
                        int bars = inLocalRange
                                ? (int) Math.round(node.signalQuality(playerDim, player.blockPosition()) * 5.0)
                                : 5;
                        boolean isEmerg = Math.abs(node.frequency() - emergencyFreq) < 0.05;
                        String dimLabel = isCrossDim ? formatDimension(node.dimension()) : "";
                        entries.add(new StationDirectoryPayload.Entry(
                                node.frequency(), node.stationName(), dist, bars, node.isRepeater(),
                                isEmerg, !inLocalRange, dimLabel, countListeners(player, node.frequency())
                        ));
                    }
                    entries.sort(Comparator.comparing((StationDirectoryPayload.Entry e) -> e.dimensional())
                            .thenComparingInt(e -> e.distance() < 0 ? Integer.MAX_VALUE : e.distance())
                            .thenComparingDouble(StationDirectoryPayload.Entry::frequency));
                    PacketDistributor.sendToPlayer(player,
                            new StationDirectoryPayload(hasSynth, entries.stream().limit(64).toList()));
                }
                case REFRESH_LOCAL_AUDIO -> {
                    if (resolveControllableTransmitter(player, payload.pos()).isEmpty()) {
                        player.displayClientMessage(RadioText.error("message.radiotowers.error.need_near_or_remote"), true);
                        return;
                    }
                    PacketDistributor.sendToPlayer(player, new LocalAudioFilesPayload(
                            payload.pos(), AudioStreamManager.listLocalAudioFiles()));
                }
            }
        });
    }

    private static String formatFrequency(double frequency) {
        return String.format(Locale.ROOT, "%.1f MHz", frequency);
    }

    private static String formatDimension(ResourceKey<Level> dim) {
        ResourceLocation dimId = dim.location();
        String key = "dimension." + dimId.getNamespace() + "." + dimId.getPath();
        return Component.translatable(key).getString();
    }

    private static boolean withinReach(ServerPlayer player, BlockPos pos) {
        return player.level().hasChunkAt(pos) && player.blockPosition().distSqr(pos) <= 64.0 * 64.0;
    }

    private static Optional<RadioTransmitterBlockEntity> resolveControllableTransmitter(ServerPlayer player, BlockPos pos) {
        if (withinReach(player, pos)
                && player.level().getBlockEntity(pos) instanceof RadioTransmitterBlockEntity tx) {
            return Optional.of(tx);
        }
        return RemoteControlItem.findLinkedTransmitter(player, pos);
    }

    private static RadioTransmitterBlockEntity authorizedMediaTransmitter(ServerPlayer player, RadioActionPayload payload) {
        boolean isOp = player.hasPermissions(2);
        Optional<RadioTransmitterBlockEntity> txOpt = resolveControllableTransmitter(player, payload.pos());
        if (txOpt.isEmpty()) {
            player.displayClientMessage(RadioText.error("message.radiotowers.error.need_near_or_remote"), true);
            return null;
        }
        RadioTransmitterBlockEntity tx = txOpt.get();
        if (!RadioPolicy.canControlMedia(isOp, RadioTowersConfig.REQUIRE_OP_FOR_MEDIA.get())) {
            player.displayClientMessage(RadioText.error("message.radiotowers.error.op_required"), true);
            return null;
        }
        if (!RadioPolicy.canEditTransmitter(tx.getOwnerId(), player.getUUID(), isOp)) {
            player.displayClientMessage(RadioText.error("message.radiotowers.error.not_owner"), true);
            return null;
        }
        if (!RadioPolicy.canUseFrequency(tx.getFrequency(), RadioTowersConfig.EMERGENCY_FREQUENCY.get(), isOp)) {
            player.displayClientMessage(RadioText.error("message.radiotowers.error.emergency_media_only"), true);
            return null;
        }
        return tx;
    }
}
