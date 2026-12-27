package com.radiotowers.block;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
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
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }
}
