package com.radiotowers.block;

import com.mojang.serialization.MapCodec;
import com.radiotowers.blockentity.RadioSpeakerBlockEntity;
import com.radiotowers.audio.AudioStreamManager;
import com.radiotowers.radio.RadioNetworkManager;
import com.radiotowers.radio.RadioNetworkSavedData;
import com.radiotowers.voice.RadioVoicechatPlugin;
import com.radiotowers.radio.Reception;
import net.minecraft.server.level.ServerPlayer;
import com.radiotowers.util.RadioText;
import com.radiotowers.voice.RadioVoicechatPlugin;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import org.jetbrains.annotations.Nullable;

public class RadioSpeakerBlock extends BaseEntityBlock {
    public static final MapCodec<RadioSpeakerBlock> CODEC = simpleCodec(RadioSpeakerBlock::new);

    public RadioSpeakerBlock(Properties properties) {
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
        return new RadioSpeakerBlockEntity(pos, state);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hitResult) {
        if (!level.isClientSide && level.getBlockEntity(pos) instanceof RadioSpeakerBlockEntity speaker) {
            if (player.isShiftKeyDown()) {
                speaker.stepFrequency(0.5);
            } else {
                speaker.togglePower();
            }
            RadioVoicechatPlugin.refreshRouting(level.getServer());
            String freq = String.format(java.util.Locale.ROOT, "%.1f", speaker.getFrequency());
            player.displayClientMessage(RadioText.speaker(RadioText.tr(
                    "message.radiotowers.speaker.status",
                    RadioText.tr(speaker.isPowered()
                            ? "message.radiotowers.status.active"
                            : "message.radiotowers.status.inactive"),
                    freq)), true);
            if (speaker.isPowered() && player instanceof ServerPlayer serverPlayer) {
                double freqValue = speaker.getFrequency();
                RadioNetworkManager.tunePlayer(serverPlayer.getUUID(), freqValue);
                RadioNetworkSavedData.recordTuned(level.getServer(), serverPlayer.getUUID(), freqValue, true);
                RadioVoicechatPlugin.refreshRouting(level.getServer());
                String station = Reception.find(serverPlayer, level.dimension(), pos, freqValue)
                        .map(s -> s.node().stationName())
                        .orElseGet(() -> RadioText.str("message.radiotowers.status.no_signal"));
                String playing = AudioStreamManager.getActiveLabel(freqValue);
                player.displayClientMessage(RadioText.speaker(playing.isEmpty()
                        ? RadioText.tr("command.radiotowers.tuned_station", freq + " MHz", station)
                        : RadioText.tr("command.radiotowers.tuned_playing", freq + " MHz", station, playing)), false);
                player.displayClientMessage(RadioText.speaker(RadioText.tr(
                        "message.radiotowers.meter.queue", AudioStreamManager.getQueueSize(freqValue))), false);
                long listeners = level.getServer().getPlayerList().getPlayers().stream()
                        .filter(p -> RadioNetworkManager.getPlayerFrequency(p.getUUID())
                                .map(fv -> Math.abs(fv - freqValue) < 0.05).orElse(false))
                        .count();
                player.displayClientMessage(RadioText.speaker(RadioText.tr(
                        "message.radiotowers.meter.listeners", listeners)), false);
            }
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        if (!state.is(newState.getBlock()) && !level.isClientSide) {
            RadioNetworkManager.removeSpeaker(level.dimension(), pos);
            RadioVoicechatPlugin.refreshRouting(level.getServer());
        }
        super.onRemove(state, level, pos, newState, movedByPiston);
    }
}
