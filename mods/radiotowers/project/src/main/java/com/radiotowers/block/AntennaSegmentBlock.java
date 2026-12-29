package com.radiotowers.block;

import com.radiotowers.RadioTowersConfig;
import com.radiotowers.blockentity.RadioTransmitterBlockEntity;
import com.radiotowers.blockentity.SignalRepeaterBlockEntity;
import com.radiotowers.registry.ModBlocks;
import com.radiotowers.util.RadioText;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

public class AntennaSegmentBlock extends Block {
    private static final VoxelShape MAST = Block.box(6.0, 0.0, 6.0, 10.0, 16.0, 10.0);
    private static final VoxelShape X_LOWER = Block.box(1.0, 3.0, 7.0, 15.0, 5.0, 9.0);
    private static final VoxelShape Z_LOWER = Block.box(7.0, 3.0, 1.0, 9.0, 5.0, 15.0);
    private static final VoxelShape X_UPPER = Block.box(1.0, 11.0, 7.0, 15.0, 13.0, 9.0);
    private static final VoxelShape Z_UPPER = Block.box(7.0, 11.0, 1.0, 9.0, 13.0, 15.0);
    private static final VoxelShape SHAPE = Shapes.or(MAST, X_LOWER, Z_LOWER, X_UPPER, Z_UPPER);

    public AntennaSegmentBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hitResult) {
        if (!level.isClientSide) report(level, pos, player);
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    private static boolean isAntennaPiece(BlockState state) {
        return state.is(ModBlocks.ANTENNA_SEGMENT.get()) || state.is(ModBlocks.ANTENNA_TIP.get());
    }

    /** Informa de la antena clicada: segmentos, punta y alcance (real si hay base TX/repetidor debajo). */
    static void report(Level level, BlockPos clicked, Player player) {
        BlockPos base = clicked;
        int guard = 0;
        while (isAntennaPiece(level.getBlockState(base.below())) && ++guard <= RadioTowersConfig.MAX_ANTENNA_HEIGHT.get() + 2) {
            base = base.below();
        }
        int height = 0;
        boolean tip = false;
        BlockPos cursor = base;
        while (height <= RadioTowersConfig.MAX_ANTENNA_HEIGHT.get()) {
            BlockState piece = level.getBlockState(cursor);
            if (piece.is(ModBlocks.ANTENNA_SEGMENT.get())) {
                height++;
                cursor = cursor.above();
            } else if (piece.is(ModBlocks.ANTENNA_TIP.get())) {
                tip = true;
                break;
            } else {
                break;
            }
        }
        BlockEntity below = level.getBlockEntity(base.below());
        double range;
        boolean connected = true;
        if (below instanceof RadioTransmitterBlockEntity transmitter) {
            transmitter.recalculateAntenna();
            height = transmitter.getAntennaHeight();
            tip = transmitter.hasTip();
            range = transmitter.getRange();
        } else if (below instanceof SignalRepeaterBlockEntity repeater) {
            range = repeater.getRange();
        } else {
            connected = false;
            range = RadioTowersConfig.BASE_RANGE.get() + height * RadioTowersConfig.RANGE_PER_SEGMENT.get();
            if (tip) range *= RadioTowersConfig.TIP_MULTIPLIER.get();
        }
        player.displayClientMessage(RadioText.radio(RadioText.tr(
                "message.radiotowers.meter.range", (int) range, height, tip ? "+P" : "")), true);
        if (!connected) {
            player.displayClientMessage(RadioText.radio(RadioText.tr(
                    "message.radiotowers.meter.no_tower")), false);
        }
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }
}
