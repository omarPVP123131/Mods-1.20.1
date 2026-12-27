package com.radiotowers.item;

import com.radiotowers.audio.AudioStreamManager;
import com.radiotowers.network.ModNetworking;
import com.radiotowers.network.OpenRadioScreenPayload;
import com.radiotowers.radio.RadioNetworkManager;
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
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (!level.isClientSide && player instanceof ServerPlayer serverPlayer) {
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
