package com.radiotowers.block;

import com.mojang.serialization.MapCodec;
import com.radiotowers.RadioTowersConfig;
import com.radiotowers.audio.AudioStreamManager;
import com.radiotowers.blockentity.CassetteRecorderBlockEntity;
import com.radiotowers.item.CassetteTapeItem;
import com.radiotowers.radio.RadioNetworkManager;
import com.radiotowers.radio.RadioNetworkSavedData;
import com.radiotowers.registry.ModBlockEntities;
import com.radiotowers.util.RadioText;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.BlockHitResult;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;
import java.util.Optional;

/**
 * Deck grabadora de casetes (sin pantalla ni comandos): clic derecho con un casete en la
 * mano empieza a grabar lo que suena en la estación sintonizada (o la más cercana);
 * clic derecho de nuevo con el casete en la mano para y escribe la pista en el casete.
 */
public class CassetteRecorderBlock extends BaseEntityBlock {
    public static final MapCodec<CassetteRecorderBlock> CODEC = simpleCodec(CassetteRecorderBlock::new);
    public static final BooleanProperty RECORDING = BooleanProperty.create("recording");
    private static final double MAX_STATION_DISTANCE = 48.0;

    public CassetteRecorderBlock(Properties properties) {
        super(properties);
        this.registerDefaultState(this.stateDefinition.any().setValue(RECORDING, false));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(RECORDING);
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
        return new CassetteRecorderBlockEntity(pos, state);
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos,
                                              Player player, InteractionHand hand, BlockHitResult hitResult) {
        if (!(stack.getItem() instanceof CassetteTapeItem)) {
            return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        }
        if (level.isClientSide) return ItemInteractionResult.SUCCESS;
        if (!(level.getBlockEntity(pos) instanceof CassetteRecorderBlockEntity recorder)) {
            return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        }
        if (recorder.isRecording()) {
            finishRecording(level, pos, state, recorder, player);
            return ItemInteractionResult.SUCCESS;
        }
        Optional<Double> freqOpt = findStationFrequency(player, level);
        if (freqOpt.isEmpty()) {
            player.displayClientMessage(RadioText.error("message.radiotowers.recorder.no_station"), true);
            return ItemInteractionResult.SUCCESS;
        }
        double freq = freqOpt.get();
        Optional<AudioStreamManager.TrackRequest> current = AudioStreamManager.getCurrentRequest(freq);
        if (current.isEmpty()) {
            player.displayClientMessage(RadioText.error("message.radiotowers.recorder.nothing_playing", freqText(freq)), true);
            return ItemInteractionResult.SUCCESS;
        }
        var track = current.get();
        recorder.startRecording(freq, track.target(), track.label(), AudioStreamManager.sourceOf(track.target()));
        level.setBlock(pos, state.setValue(RECORDING, true), 3);
        playClick(level, pos);
        player.displayClientMessage(RadioText.radio("message.radiotowers.recorder.started",
                track.label(), freqText(freq)), true);
        return ItemInteractionResult.SUCCESS;
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player,
                                               BlockHitResult hitResult) {
        if (level.isClientSide) return InteractionResult.SUCCESS;
        if (!(level.getBlockEntity(pos) instanceof CassetteRecorderBlockEntity recorder)) {
            return InteractionResult.PASS;
        }
        if (!recorder.isRecording()) {
            player.displayClientMessage(RadioText.radio("message.radiotowers.recorder.idle_hint"), true);
            return InteractionResult.SUCCESS;
        }
        ItemStack held = player.getMainHandItem();
        if (!(held.getItem() instanceof CassetteTapeItem)) {
            long elapsed = Math.max(1, (System.currentTimeMillis() - recorder.getStartMillis()) / 1000);
            player.displayClientMessage(RadioText.radio("message.radiotowers.recorder.elapsed",
                    recorder.getLabel(), freqText(recorder.getFrequency()),
                    CassetteTapeItem.formatDuration(elapsed)), true);
            return InteractionResult.SUCCESS;
        }
        finishRecording(level, pos, state, recorder, player);
        return InteractionResult.SUCCESS;
    }

    /** Para la grabación en curso y escribe la pista en el casete de la mano principal. */
    private static void finishRecording(Level level, BlockPos pos, BlockState state,
                                        CassetteRecorderBlockEntity recorder, Player player) {
        ItemStack held = player.getMainHandItem();
        long seconds = Math.max(1, (System.currentTimeMillis() - recorder.getStartMillis()) / 1000);
        long cap = maxRecordingSeconds();
        if (seconds > cap) seconds = cap;
        String label = recorder.getLabel();
        CassetteTapeItem.writeTrackFull(held, recorder.getTarget(), label, seconds, recorder.getSource(), "");
        recorder.stopRecording();
        level.setBlock(pos, state.setValue(RECORDING, false), 3);
        playClick(level, pos);
        player.displayClientMessage(RadioText.radio("message.radiotowers.recorder.stopped",
                CassetteTapeItem.formatDuration(seconds), label), true);
    }

    /** Estación del jugador sintonizado; si no, el transmisor guardado más cercano (≤48 bloques). */
    private static Optional<Double> findStationFrequency(Player player, Level level) {
        Optional<Double> tuned = RadioNetworkManager.getPlayerFrequency(player.getUUID());
        if (tuned.isPresent()) return tuned;
        if (!(level instanceof ServerLevel serverLevel)) return Optional.empty();
        double bestDist = MAX_STATION_DISTANCE;
        Double bestFreq = null;
        for (var node : RadioNetworkSavedData.get(serverLevel.getServer()).transmitters()) {
            double dist = node.distanceTo(level.dimension(), player.blockPosition());
            if (dist < bestDist) {
                bestDist = dist;
                bestFreq = node.frequency();
            }
        }
        return Optional.ofNullable(bestFreq);
    }

    private static long maxRecordingSeconds() {
        int minutes;
        try {
            minutes = RadioTowersConfig.MAX_RECORDING_MINUTES.get();
        } catch (RuntimeException ignored) {
            minutes = 15;
        }
        return Math.max(1, minutes) * 60L;
    }

    private static String freqText(double freq) {
        return String.format(Locale.ROOT, "%.1f MHz", freq);
    }

    private static void playClick(Level level, BlockPos pos) {
        level.playSound(null, pos, SoundEvents.NOTE_BLOCK_PLING.value(), SoundSource.BLOCKS, 0.6F, 1.6F);
    }
}
