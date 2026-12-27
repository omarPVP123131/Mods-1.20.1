package com.radiotowers.blockentity;

import com.radiotowers.block.StudioMicBlock;
import com.radiotowers.radio.RadioNetworkManager;
import com.radiotowers.registry.ModBlockEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

public class StudioMicBlockEntity extends BlockEntity {
    public StudioMicBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntities.STUDIO_MIC.get(), pos, state);
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (this.level != null && !this.level.isClientSide
                && getBlockState().getValue(StudioMicBlock.LIVE)) {
            RadioNetworkManager.registerStudioMic(this.level.dimension(), this.worldPosition);
        }
    }

}
