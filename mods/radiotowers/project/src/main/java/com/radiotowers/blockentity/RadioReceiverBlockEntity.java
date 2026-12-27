package com.radiotowers.blockentity;

import com.radiotowers.radio.RadioNetworkManager;
import com.radiotowers.registry.ModBlockEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

public class RadioReceiverBlockEntity extends BlockEntity {
    private double frequency = 98.5;
    private boolean powered = true;
    private int volume = 100;

    public RadioReceiverBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntities.RADIO_RECEIVER.get(), pos, state);
    }

    public double getFrequency() { return frequency; }
    public void setFrequency(double frequency) {
        this.frequency = RadioNetworkManager.normalizeFreq(frequency);
        setChanged();
    }

    public boolean isPowered() { return powered; }
    public void setPowered(boolean powered) {
        this.powered = powered;
        setChanged();
    }

    public int getVolume() { return volume; }
    public void setVolume(int volume) {
        this.volume = Math.max(0, Math.min(100, volume));
        setChanged();
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putDouble("Frequency", frequency);
        tag.putBoolean("Powered", powered);
        tag.putInt("Volume", volume);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        this.frequency = tag.contains("Frequency") ? tag.getDouble("Frequency") : 98.5;
        this.powered = !tag.contains("Powered") || tag.getBoolean("Powered");
        this.volume = tag.contains("Volume") ? tag.getInt("Volume") : 100;
    }
}
