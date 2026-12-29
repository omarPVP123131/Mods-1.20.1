package com.radiotowers.block;

import com.mojang.serialization.MapCodec;
import com.radiotowers.blockentity.SignalRepeaterBlockEntity;
import com.radiotowers.registry.ModBlockEntities;
import com.radiotowers.audio.AudioStreamManager;
import com.radiotowers.radio.RadioNetworkManager;
import com.radiotowers.radio.RadioNetworkSavedData;
import com.radiotowers.radio.Reception;
import com.radiotowers.voice.RadioVoicechatPlugin;
import com.radiotowers.util.RadioText;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.BlockHitResult;
import org.jetbrains.annotations.Nullable;

public class SignalRepeaterBlock extends BaseEntityBlock {
    public static final MapCodec<SignalRepeaterBlock> CODEC = simpleCodec(SignalRepeaterBlock::new);
    public static final BooleanProperty ACTIVE = BooleanProperty.create("active");

    public SignalRepeaterBlock(Properties properties) {
        super(properties);
        this.registerDefaultState(this.stateDefinition.any().setValue(ACTIVE, false));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(ACTIVE);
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
        return new SignalRepeaterBlockEntity(pos, state);
    }

    @Nullable
    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        return level.isClientSide ? null : createTickerHelper(type, ModBlockEntities.SIGNAL_REPEATER.get(),
                SignalRepeaterBlockEntity::serverTick);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hitResult) {
        if (!level.isClientSide && level.getBlockEntity(pos) instanceof SignalRepeaterBlockEntity repeater) {
            if (player.isShiftKeyDown()) {
                repeater.stepFrequency(0.5);
            }
            repeater.refreshLink();
            String freq = String.format(java.util.Locale.ROOT, "%.1f", repeater.getFrequency());
            player.displayClientMessage(RadioText.repeater(RadioText.tr(
                    "message.radiotowers.repeater.status",
                    RadioText.tr(repeater.isLinked()
                            ? "message.radiotowers.repeater.linked"
                            : "message.radiotowers.repeater.searching"),
                    freq, (int) repeater.getRange())), true);
            if (repeater.isLinked() && player instanceof ServerPlayer serverPlayer) {
                double freqValue = repeater.getFrequency();
                RadioNetworkManager.tunePlayer(serverPlayer.getUUID(), freqValue);
                RadioNetworkSavedData.recordTuned(level.getServer(), serverPlayer.getUUID(), freqValue, true);
                RadioVoicechatPlugin.refreshRouting(level.getServer());
                String station = Reception.find(serverPlayer, level.dimension(), pos, freqValue)
                        .map(s -> s.node().stationName())
                        .orElseGet(() -> RadioText.str("message.radiotowers.status.no_signal"));
                String playing = AudioStreamManager.getActiveLabel(freqValue);
                player.displayClientMessage(RadioText.repeater(playing.isEmpty()
                        ? RadioText.tr("command.radiotowers.tuned_station", freq + " MHz", station)
                        : RadioText.tr("command.radiotowers.tuned_playing", freq + " MHz", station, playing)), false);
                player.displayClientMessage(RadioText.repeater(RadioText.tr(
                        "message.radiotowers.meter.queue", AudioStreamManager.getQueueSize(freqValue))), false);
                long listeners = level.getServer().getPlayerList().getPlayers().stream()
                        .filter(p -> RadioNetworkManager.getPlayerFrequency(p.getUUID())
                                .map(fv -> Math.abs(fv - freqValue) < 0.05).orElse(false))
                        .count();
                player.displayClientMessage(RadioText.repeater(RadioText.tr(
                        "message.radiotowers.meter.listeners", listeners)), false);
            }
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        if (!state.is(newState.getBlock()) && level.getBlockEntity(pos) instanceof SignalRepeaterBlockEntity repeater) {
            repeater.unregister();
        }
        super.onRemove(state, level, pos, newState, movedByPiston);
    }
}
