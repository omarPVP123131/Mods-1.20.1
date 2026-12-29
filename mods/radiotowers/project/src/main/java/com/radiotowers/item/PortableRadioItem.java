package com.radiotowers.item;

import com.radiotowers.audio.AudioStreamManager;
import com.radiotowers.network.ModNetworking;
import com.radiotowers.network.OpenRadioScreenPayload;
import com.radiotowers.radio.RadioNetworkManager;
import com.radiotowers.radio.RadioNetworkSavedData;
import com.radiotowers.util.RadioText;
import com.radiotowers.voice.RadioVoicechatPlugin;
import com.radiotowers.radio.Reception;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.List;
import java.util.Optional;

public class PortableRadioItem extends Item {
    public PortableRadioItem(Properties properties) {
        super(properties);
    }

    @Override
    /** Mayus+clic derecho: sintoniza la emisora activa mas cercana (sin comandos).
     *  Con el sintetizador (dimensional=true) tambien valen las de otras dimensiones. */
    static void seekNearest(ServerPlayer player, boolean dimensional) {
        var dim = player.level().dimension();
        var pos = player.blockPosition();
        RadioNetworkManager.TransmitterNode best = null;
        double bestScore = Double.MAX_VALUE;
        for (var node : RadioNetworkManager.getActiveTransmitters()) {
            boolean local = node.inRange(dim, pos);
            if (!local && !dimensional) continue;
            if (!local && node.isRepeater()) continue;
            double score = local ? node.distanceTo(dim, pos) : 1.0E9 + Math.abs(node.frequency());
            if (score < bestScore) {
                bestScore = score;
                best = node;
            }
        }
        if (best == null) {
            player.displayClientMessage(RadioText.tr("command.radiotowers.tuned_none"), true);
            return;
        }
        double freq = best.frequency();
        RadioNetworkManager.tunePlayer(player.getUUID(), freq);
        RadioNetworkSavedData.recordTuned(player.getServer(), player.getUUID(), freq, true);
        RadioVoicechatPlugin.refreshRouting(player.getServer());
        String freqText = String.format(java.util.Locale.ROOT, "%.1f MHz", freq);
        String playing = AudioStreamManager.getActiveLabel(freq);
        player.displayClientMessage(playing.isEmpty()
                ? RadioText.tr("command.radiotowers.tuned_station", freqText, best.stationName())
                : RadioText.tr("command.radiotowers.tuned_playing", freqText, best.stationName(), playing), false);
    }

    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (!level.isClientSide && player instanceof ServerPlayer serverPlayer) {
            if (player.isShiftKeyDown()) {
                seekNearest(serverPlayer, false);
                return InteractionResultHolder.sidedSuccess(stack, level.isClientSide());
            }
            Optional<Double> currentFreq = RadioNetworkManager.getPlayerFrequency(player.getUUID());
            double freq = currentFreq.orElse(98.5);
            boolean powered = currentFreq.isPresent();
            int vol = RadioNetworkManager.getPlayerVolume(player.getUUID());
            Optional<Reception.Signal> sigOpt =
                    Reception.find(player, level.dimension(), player.blockPosition(), freq);

            double signal = sigOpt.map(Reception.Signal::quality).orElse(0.0);
            int dist = sigOpt.map(Reception.Signal::distance).orElse(0);
            boolean viaRepeater = sigOpt.map(s -> s.node().isRepeater()).orElse(false);

            PacketDistributor.sendToPlayer(serverPlayer, new OpenRadioScreenPayload(
                    OpenRadioScreenPayload.Mode.PORTABLE,
                    BlockPos.ZERO,
                    freq,
                    powered,
                    sigOpt.map(s -> s.node().antennaHeight()).orElse(0),
                    sigOpt.map(s -> s.node().hasTip()).orElse(false),
                    sigOpt.map(s -> s.node().range()).orElse(0.0),
                    signal,
                    vol,
                    0,
                    0,
                    AudioStreamManager.getQueueSize(freq),
                    dist,
                    viaRepeater,
                    sigOpt.map(s -> s.node().stationName()).orElseGet(() -> com.radiotowers.util.RadioText.str("message.radiotowers.status.no_signal")),
                    AudioStreamManager.getActiveLabel(freq),
                    List.of()
            ));
            ModNetworking.trackAndPushScreen(serverPlayer, OpenRadioScreenPayload.Mode.PORTABLE, BlockPos.ZERO);
        }
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide());
    }
}
