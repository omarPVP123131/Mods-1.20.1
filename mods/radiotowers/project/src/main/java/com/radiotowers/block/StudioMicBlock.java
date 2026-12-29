package com.radiotowers.block;

import com.radiotowers.radio.RadioNetworkManager;
import com.radiotowers.blockentity.StudioMicBlockEntity;
import com.radiotowers.registry.ModBlockEntities;
import com.radiotowers.util.RadioText;
import com.radiotowers.voice.RadioVoicechatPlugin;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

public class StudioMicBlock extends BaseEntityBlock {
    public static final MapCodec<StudioMicBlock> CODEC = simpleCodec(StudioMicBlock::new);
    public static final BooleanProperty LIVE = BooleanProperty.create("live");
    private static final VoxelShape SHAPE = Block.box(5.0, 0.0, 5.0, 11.0, 14.0, 11.0);

    public StudioMicBlock(Properties properties) {
        super(properties);
        this.registerDefaultState(this.stateDefinition.any().setValue(LIVE, true));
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
        return new StudioMicBlockEntity(pos, state);
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(LIVE);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hitResult) {
        if (!level.isClientSide) {
            boolean nextLive = !state.getValue(LIVE);
            level.setBlock(pos, state.setValue(LIVE, nextLive), 3);
            if (nextLive) {
                RadioNetworkManager.registerStudioMic(level.dimension(), pos);
            } else {
                RadioNetworkManager.removeStudioMic(level.dimension(), pos);
            }
            RadioVoicechatPlugin.refreshRouting(level.getServer());
            player.displayClientMessage(RadioText.microphone(RadioText.tr(
                    nextLive ? "message.radiotowers.mic.live" : "message.radiotowers.mic.muted")), true);
            if (nextLive) {
                RadioNetworkManager.findStudioTransmitterNear(level.dimension(), pos, 32.0)
                        .ifPresent(node -> player.displayClientMessage(RadioText.microphone(RadioText.tr(
                                "message.radiotowers.meter.mic.state",
                                String.format(java.util.Locale.ROOT, "%.1f MHz", node.frequency()))), false));
            }
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        if (!state.is(newState.getBlock()) && !level.isClientSide) {
            RadioNetworkManager.removeStudioMic(level.dimension(), pos);
            RadioVoicechatPlugin.refreshRouting(level.getServer());
        }
        super.onRemove(state, level, pos, newState, movedByPiston);
    }
}
