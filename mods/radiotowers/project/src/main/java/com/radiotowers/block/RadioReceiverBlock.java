package com.radiotowers.block;

import com.mojang.serialization.MapCodec;
import com.radiotowers.audio.AudioStreamManager;
import com.radiotowers.blockentity.RadioReceiverBlockEntity;
import com.radiotowers.network.ModNetworking;
import com.radiotowers.network.OpenRadioScreenPayload;
import com.radiotowers.radio.RadioNetworkManager;
import com.radiotowers.radio.RadioNetworkSavedData;
import com.radiotowers.radio.Reception;
import com.radiotowers.util.RadioText;
import com.radiotowers.voice.RadioVoicechatPlugin;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Optional;

public class RadioReceiverBlock extends BaseEntityBlock {
    public static final MapCodec<RadioReceiverBlock> CODEC = simpleCodec(RadioReceiverBlock::new);

    public RadioReceiverBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected MapCodec<? extends BaseEntityBlock> codec() {
        return CODEC;
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new RadioReceiverBlockEntity(pos, state);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hitResult) {
        if (!level.isClientSide && player instanceof ServerPlayer serverPlayer
                && level.getBlockEntity(pos) instanceof RadioReceiverBlockEntity receiver) {
            if (receiver.isPowered()) {
                RadioNetworkManager.tunePlayer(serverPlayer.getUUID(), receiver.getFrequency());
                RadioNetworkSavedData.recordTuned(serverPlayer.getServer(), serverPlayer.getUUID(), receiver.getFrequency(), false);
                RadioNetworkManager.setPlayerVolume(serverPlayer.getUUID(), receiver.getVolume());
            } else {
                RadioNetworkManager.untunePlayer(serverPlayer.getUUID());
            }
            RadioVoicechatPlugin.refreshRouting(level.getServer());
            Optional<Reception.Signal> sigOpt =
                    Reception.find(player, level.dimension(), pos, receiver.getFrequency());
            double signal = sigOpt.map(Reception.Signal::quality).orElse(0.0);
            int dist = sigOpt.map(Reception.Signal::distance).orElse(0);
            boolean viaRepeater = sigOpt.map(s -> s.node().isRepeater()).orElse(false);

            PacketDistributor.sendToPlayer(serverPlayer, new OpenRadioScreenPayload(
                    OpenRadioScreenPayload.Mode.RECEIVER,
                    pos,
                    receiver.getFrequency(),
                    receiver.isPowered(),
                    sigOpt.map(s -> s.node().antennaHeight()).orElse(0),
                    sigOpt.map(s -> s.node().hasTip()).orElse(false),
                    sigOpt.map(s -> s.node().range()).orElse(0.0),
                    signal,
                    receiver.getVolume(),
                    0,
                    0,
                    AudioStreamManager.getQueueSize(receiver.getFrequency()),
                    dist,
                    viaRepeater,
                    sigOpt.map(s -> s.node().stationName()).orElseGet(() -> RadioText.str("message.radiotowers.status.no_signal")),
                    AudioStreamManager.getActiveLabel(receiver.getFrequency()),
                    List.of()
            ));
            ModNetworking.trackAndPushScreen(serverPlayer, OpenRadioScreenPayload.Mode.RECEIVER, pos);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}
