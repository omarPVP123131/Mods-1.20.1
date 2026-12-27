package com.radiotowers.blockentity;

import com.radiotowers.radio.RadioNetworkManager;
import com.radiotowers.registry.ModBlockEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

public class RadioSpeakerBlockEntity extends BlockEntity {
    private double frequency = 98.5;
    private boolean powered = true;

    public RadioSpeakerBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntities.RADIO_SPEAKER.get(), pos, state);
    }

    public double getFrequency() { return frequency; }
    public boolean isPowered() { return powered; }

    public void setFrequency(double frequency) {
        this.frequency = RadioNetworkManager.normalizeFreq(frequency);
        setChanged();
        syncRegistry();
    }

    public void stepFrequency(double delta) {
        double next = frequency + delta;
        if (next > 108.0) next = 88.0;
        if (next < 88.0) next = 108.0;
        this.frequency = RadioNetworkManager.normalizeFreq(next);
        setChanged();
        syncRegistry();
    }

    public void togglePower() {
        this.powered = !this.powered;
        setChanged();
        syncRegistry();
    }

    public void syncRegistry() {
        if (this.level == null || this.level.isClientSide) return;
        if (this.powered) {
            RadioNetworkManager.registerSpeaker(this.level.dimension(), this.worldPosition, this.frequency);
        } else {
            RadioNetworkManager.removeSpeaker(this.level.dimension(), this.worldPosition);
        }
    }

    @Override
    public void onLoad() {
        super.onLoad();
        syncRegistry();
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putDouble("Frequency", frequency);
        tag.putBoolean("Powered", powered);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        this.frequency = tag.contains("Frequency") ? tag.getDouble("Frequency") : 98.5;
        this.powered = !tag.contains("Powered") || tag.getBoolean("Powered");
    }
}
